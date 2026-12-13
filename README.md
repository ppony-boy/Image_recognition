# 重复商品识别与合并（电商后台 · 第一轮 MVP）

运营创建商品后，系统按月增量扫描新增/更新的商品，用图片向量召回 + 视觉模型判断找出「同一 SKU」的重复条目：

- 高置信度且通过 Java 业务校验 → **自动合并**（以最早创建的商品为主商品，库存归并、原记录保留）；
- 低置信度 / 模型不可用 / SKU 缺失或冲突 / 规格冲突 → **人工审核**；
- 每次合并都留下可审计的合并记录与操作日志，不物理删除任何商品。

> ⚠️ 本地开发默认使用 **mock provider**，它是确定性的启发式打分，**不是真实 VLM 识别结果**，不代表任何生产准确率。真实模型通过配置接入，未配置时任务自动转人工审核。

---

## 1. 架构

```
┌──────────────────────────┐
│ apps/web                 │  Vue 3 + TypeScript + Element Plus
│ 登录/首页/商品/审核/合并记录 │  JWT 认证，连接真实后端接口
└────────────┬─────────────┘
             │ REST (JSON / multipart)
┌────────────▼─────────────┐      ┌──────────────┐
│ services/api             │─────▶│ MinIO / 本地  │  商品主图存储（预签名或本地文件）
│ Spring Boot 中台          │      └──────────────┘
│ 认证/商品/任务/审核/合并    │
└──────┬──────────────┬────┘
       │ JDBC         │ HTTP (结构化候选)
┌──────▼──────┐  ┌────▼─────────────────┐      ┌──────────────┐
│ MySQL 8     │  │ services/vision      │─────▶│ Milvus       │
│ Flyway 迁移  │  │ Chinese-CLIP 图片向量 │      │ Lite / 独立实例│
└─────────────┘  └──────────────────────┘      └──────────────┘
```

职责边界（重要）：

| 组件 | 可以做 | 绝对不做 |
| --- | --- | --- |
| Python 识别服务 | 图片向量化、候选召回、VLM 判断、属性对比建议 | 不连接商品主数据表、不写库存、不执行合并 |
| Java 中台 | 业务校验、事务内合并、库存归并、审计、幂等 | 不信任模型输出直接落库；模型不可用时不得自动合并 |
| 前端 | 展示候选与模型依据、发起人工决策 | 不做合并规则判定 |

## 2. 目录结构

```
.
├─ apps/web/                 # Vue 3 + TS + Element Plus 前端
├─ services/api/             # Spring Boot 中台（Maven）
│  └─ src/main/resources/db/migration/  # Flyway 迁移（不依赖启动自动改表）
├─ services/vision/          # FastAPI 识别服务（pytest）
├─ docs/                     # 合并规则、API 说明
├─ docker-compose.yml        # MySQL + MinIO + Milvus + vision + api + web
├─ .env.example              # 环境变量示例（不含真实密钥）
└─ README.md
```

## 3. 快速启动

### 3.1 Docker Compose（推荐）

```bash
cp .env.example .env        # 按需修改开发密码
docker compose up -d --build
```

| 服务 | 地址 |
| --- | --- |
| 前端 | http://localhost:5173 |
| Java API | http://localhost:8080 |
| Python 识别服务 | http://localhost:8000/docs |
| MinIO 控制台 | http://localhost:9001 |
| MySQL | localhost:3306 |

首次构建需要下载依赖，耗时较长。默认启动 MySQL、MinIO、识别服务、Java 中台与前端。

Milvus（及其依赖 etcd）放在 `milvus` profile 中，第一轮**不需要**它即可完整演示；需要时单独启动：

```bash
docker compose --profile milvus up -d
```

启用后把识别服务的 `MILVUS_ENABLED` 设为 `true` 并安装 `pymilvus`，`MILVUS_URI=http://localhost:19530`（本地文件型 Milvus Lite 用 `VISION_MILVUS_URI`）。未启用时后端仍保留 Milvus 接口实现边界（`MilvusVectorStore`），不会用 MySQL 冒充向量库。

### 3.2 零依赖模拟启动（H2 + mock，无需 Docker / MySQL）

只想看界面和两条演示链路时用这个方式，三个终端分别执行：

```bash
# 1) 识别服务（mock，页面会明确显示 MOCK 结果）
cd services/vision && pip install -r requirements-dev.txt
uvicorn app.main:app --port 8000

# 2) Java 中台（local profile：H2 文件库 + 本地磁盘存图 + 自动 seed 演示数据）
cd services/api && mvn spring-boot:run -Dspring-boot.run.profiles=local

# 3) 前端
cd apps/web && npm install && npm run dev
```

打开 http://localhost:5173 ，用 `admin/admin123` 登录，在首页点「手动触发」即可看到 mock 批次产出（1 条自动合并 + 6 条待审核）。

说明：`application-local.yml` 使用 H2 文件库（`services/api/target/local-dedupe.mv.db`）并开启 `ddl-auto=update`，**仅用于模拟演示**；生产/预发仍由 Flyway + MySQL 管理结构，`ddl-auto=none`。

### 3.3 本地开发（不使用 Docker）

前置：JDK 17、Maven 3.9、Node 20+、Python 3.10+、本地 MySQL 8。

```bash
# 1) 数据库：创建库与账号（与 .env.example 一致即可）
mysql -uroot -p -e "CREATE DATABASE dedupe DEFAULT CHARACTER SET utf8mb4;"

# 2) 识别服务
cd services/vision
python -m venv .venv && . .venv/bin/activate      # Windows: .venv\Scripts\activate
pip install -r requirements-dev.txt
uvicorn app.main:app --port 8000 --reload

# 3) Java 中台（默认本地磁盘存图，无需 MinIO）
cd services/api
mvn spring-boot:run

# 4) 前端
cd apps/web
npm install
npm run dev
```

说明：

- 本地默认 `APP_STORAGE_PROVIDER=local`，主图写入 `./.data/product-images`，通过 `GET /api/files/**` 访问；设为 `minio` 时走 MinIO 上传 + 预签名 URL（7 天有效）。
- 数据库结构由 Flyway 在启动时执行 `src/main/resources/db/migration`，应用本身 `ddl-auto=none`。
- 前端 dev 服务器已配置 `/api` 代理到 `http://localhost:8080`，因此 `VITE_API_BASE` 可留空。

### 3.4 连接已有的 MySQL / MinIO / Milvus

如果本机已有 MySQL、MinIO、Milvus（例如公司内网已有独立实例），可以不用 Compose，直接用环境变量覆盖：

```bash
# 1) 建库（首次）
mysql -uroot -p -e "CREATE DATABASE IF NOT EXISTS dedupe DEFAULT CHARACTER SET utf8mb4;"

# 2) 启动 Java 中台：Flyway 自动建表，seed 写入演示数据并上传主图到 MinIO
cd services/api
export DB_USERNAME=root DB_PASSWORD='<你的密码>'
export APP_STORAGE_PROVIDER=minio
export MINIO_ENDPOINT=http://<minio-host>:9000
export MINIO_ACCESS_KEY='<access-key>' MINIO_SECRET_KEY='<secret-key>'
export MILVUS_URI=http://<milvus-host>:19530
mvn spring-boot:run
```

说明：

- MinIO 桶 `product-images` 会在首次上传时自动创建；商品主图返回预签名 URL，浏览器可直接加载。
- 演示主图位于 `services/api/demo-images/*.jpg`（AI 生成的商品图），由 `APP_SEED_IMAGE_DIR` 指定；文件缺失时自动退化为代码绘制的占位图。
- 图片向量召回已接入：`services/vision` 用 Chinese-CLIP 编码主图并写入 Milvus（`EMBEDDING_ENABLED=true`），Java 侧在规则召回的候选之外追加向量命中候选，最终仍由 VLM + 业务校验判定；未启用时自动退回纯规则召回。
  - 本地文件型 Milvus（Milvus Lite）请用 `VISION_MILVUS_URI=/opt/dedupe/data/milvus.db`；`MILVUS_URI` 会被 pymilvus 在 import 时读取并强制按 http(s) 解析，只能放网络地址。
  - 启用前需在识别服务环境安装图片向量依赖：`pip install -r services/vision/requirements-embedding.txt`（torch 用 CPU 轮子，首次运行会下载 Chinese-CLIP 权重，约 700MB）；模型已缓存时建议设 `HF_HUB_OFFLINE=1`，避免离线主机反复重试 HuggingFace。
- 切换存储后端不会迁移历史图片：本地目录与 MinIO 是两套对象，演示环境建议重置数据后重新 seed。

## 4. 默认开发账号

首次启动时由 `AppDataSeeder` 依据环境变量创建（不存在才创建，密码经 BCrypt 存储）：

| 账号 | 密码（默认，见 `.env.example`） | 角色 | 权限 |
| --- | --- | --- | --- |
| `admin` | `admin123` | 管理员 | 全部 |
| `operator` | `operator123` | 运营人员 | 商品创建、触发比对任务 |
| `reviewer` | `reviewer123` | 审核人员 | 人工审核决策 |

生产环境请设置强密码并关闭 seed：`APP_SEED_ENABLED=false`。基础目录由 `APP_SEED_DEMO_DATA` 控制（默认开启；商品表非空时跳过，不会覆盖已有数据）。

**基础目录约 100 条商品**（21 个商品型号 × 5 种规格），每条记录 **SKU 唯一**、**条码唯一**，因此首次比对不会产生任何自动合并——这是符合现实的初始状态：重复只可能来自后续的重复录入。

主图按**型号**配置（`services/api/demo-images/<型号>.jpg`），商品名称与图片内容一一对应；同一型号的不同规格共用该型号主图（同一实物的不同版本，属正常），不再按品类循环复用无关图片。

重复数据通过首页按钮生成，不预置：

| 按钮 | 行为 | 预期结果 |
| --- | --- | --- |
| **添加模拟数据** | 随机挑 12 个基础商品，各生成一条**重复录入副本**（新 SKU、同条码、同规格占多数；少量为条码冲突/条码缺失/规格冲突） | 触发任务后：约 5~8 条**自动合并**（主商品为最早创建者），其余进入**人工审核** |
| **还原数据** | 清空商品、库存、候选、批次、合并记录与审计，重建 100 条基础目录，并把扫描检查点复位到 1970 | 回到“写入相似数据之前”的初始状态 |
| **手动触发** | 立即执行一次增量比对（只扫检查点之后新增/更新的商品） | 无新增时 `scanned=0`，不产生候选 |

## 5. mock 演示路径（两条链路）

1. 登录后进入「管理首页」，先点 **添加模拟数据**（写入 12 条重复录入副本）；
2. 再点 **手动触发**：共享条码且属性一致的副本（置信度约 0.96~0.98）→ **自动合并**；
3. 条码冲突、条码缺失、容量/颜色冲突的副本 → **进入人工审核**；
4. 页面会显示 **MOCK 结果** 标识，提示当前不是真实模型输出；
5. 进入「比对审核」可执行「同一 SKU / 不同商品 / 暂不处理」；两侧记录的 **SKU 不同、条码相同**（重复录入产生的唯一 SKU），「同一 SKU」会以最早创建者为主商品合并；
6. 在「合并记录」查看主商品、被合并商品、库存变更摘要、触发来源与时间；
7. 演示结束点 **还原数据**，会话回到初始 100 条基础商品；
8. **失败路径**：把 `VISION_FORCE_FAILURE=true` 传给识别服务并重启，再次触发任务 → 该商品生成「识别失败」待处理记录，批次标记为部分失败，**不会自动合并**。

## 6. 合并规则

- **主商品**：参与合并的商品中 `created_at` 最早者；时间相同时取 `id` 较小者。
- **同一 SKU 判定**：SKU 编码一致是自动合并的必要条件；SKU 缺失或冲突一律转人工。商品名称相同只能作为辅助信息。
- **规格保护**：颜色、容量、尺寸、规格、型号、套装、版本等属性不一致时，即使置信度很高也不自动合并。
- **阈值**：`APP_MERGE_CONFIDENCE_THRESHOLD`（默认 0.92）仅用于 mock/演示；接入真实模型后必须用标注数据重新评估后调整。
- **召回下限**：`APP_MERGE_RECALL_THRESHOLD`（默认 0.7），低于该相似度的候选直接丢弃，不进审核队列；同一商品对的双向候选只保留一条待审核记录。
- **库存**：按 `(商品, 仓库编码)` 维度逐仓库累加，写入合并记录的 `stockSummary`（含归并前/后数量），不静默覆盖；被合并商品的库存行置 0 并记录 `movedToProductId`。
- **逻辑合并**：被合并商品保留原记录、原图与审计历史，`status=MERGED`、`canonicalProductId` 指向主商品。
- **事务与幂等**：商品状态、库存、合并记录、审计日志在同一个事务内；`merge_record.merged_product_id` 唯一约束 + 事务前后幂等检查，重复处理只返回既有记录，库存只归并一次。

更细的假设与边界见 [docs/merge-rules.md](docs/merge-rules.md)。

## 7. 增量任务与检查点

- 调度：`APP_BATCH_CRON`（Spring 6 段 cron，默认每月 1 日 03:00）；也可 `POST /api/batches/trigger` 手动触发，便于验证。
- 游标：`scan_checkpoint` 保存 `(last_updated_at, last_product_id)`；新增商品 `updated_at = created_at`，更新商品 `updated_at` 前移，因此「上次检查点之后新增或更新的商品」都会被扫描。
- 批次内逐个商品持久化进度游标；批次失败/中断后可用 `POST /api/batches/{id}/retry` 从该批次起始检查点重试。
- 同一时刻只允许一个批次处于 `RUNNING`。
- 识别超时、HTTP 异常、响应结构非法、模型未配置：计入 `failedCount` 并生成待人工处理记录，**绝不自动合并**。

## 8. 测试

```bash
cd services/api && mvn test          # Java：合并/幂等/回滚/批次/契约/权限
cd services/vision && python -m pytest
cd apps/web && npm run build         # 含 vue-tsc 类型检查
```

覆盖的验收点：

| 验收项 | 测试 |
| --- | --- |
| 最早创建商品作为主商品 | `MergeServiceTest#earliestCreatedProductBecomesMasterEvenWithLargerId` |
| 合并幂等、库存不重复归并 | `MergeServiceTest#repeatedMergeDoesNotDoubleStock` |
| 校验失败/后续异常事务回滚 | `MergeServiceTest#skuMismatchWithoutNoteIsRejectedAndNothingChanges`、`#downstreamFailureRollsBackStockAndProductStatus` |
| 低置信度/规格冲突转人工 | `BatchRunnerTest#lowConfidenceCandidateGoesToManualReview`、`#attributeConflictCandidateGoesToManualReviewEvenWithHighConfidence` |
| 识别失败不自动合并 | `BatchRunnerTest#visionFailureCreatesFailedCandidateAndNeverAutoMerges` |
| 检查点与失败重试 | `BatchRunnerTest#checkpointIsPersistedAndPreventsRescanning`、`#retryReprocessesProductsFromOriginalStartCheckpoint` |
| Python 响应结构校验 | `VisionResponseValidatorTest`、`VisionContractTest`（样本取自真实 mock 输出）、`tests/test_vision_service.py` |
| 前端可构建 | `npm run build` |

## 9. 主要环境变量

| 变量 | 说明 | 默认 |
| --- | --- | --- |
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | MySQL 连接 | 本地 dedupe 库 |
| `APP_JWT_SECRET` | JWT 密钥（≥32 字节，生产必须替换） | 开发值 |
| `APP_MERGE_CONFIDENCE_THRESHOLD` | 自动合并置信度阈值 | `0.92` |
| `APP_MERGE_RECALL_THRESHOLD` | 召回下限（低于此相似度不生成审核候选） | `0.7` |
| `APP_BATCH_CRON` | 月度任务 cron | `0 0 3 1 * ?` |
| `APP_STORAGE_PROVIDER` | `local` / `minio` | `local` |
| `MINIO_*` | MinIO 端点、账号、桶 | 见 `.env.example` |
| `VISION_BASE_URL` | 识别服务地址 | `http://localhost:8000` |
| `VISION_PROVIDER` | `mock` / `real` | `mock` |
| `VISION_FORCE_FAILURE` | 强制模型不可用（验证转人工路径） | `false` |
| `MILVUS_ENABLED` / `MILVUS_URI` | Milvus 检索开关与地址（网络型，http(s)） | `false` |
| `EMBEDDING_ENABLED` / `EMBEDDING_MODEL` / `EMBEDDING_DIM` | 图片向量（Chinese-CLIP）开关、模型与维度 | `false` / `OFA-Sys/chinese-clip-vit-base-patch16` / `512` |
| `VISION_MILVUS_URI` | Milvus Lite 本地文件路径（如 `/opt/dedupe/data/milvus.db`） | 空 |
| `APP_SEED_*` | 开发账号与演示数据 | 见 `.env.example` |

完整列表见 `.env.example`。

## 10. 替换真实模型（VLM / embedding / Milvus）

1. 识别服务的 provider 抽象在 `services/vision/app/providers/base.py`（`EmbeddingProvider` / `VectorStore` / `VlmJudge`），当前提供：
   - `MockVisionProvider`：确定性 mock，仅开发测试；
   - `GlmVisionProvider`：**智谱 GLM-4V-Flash 真实图片识别**（条码/名称启发式召回 → GLM 看图判定，含离线单测，已在本地用真实 API 跑通）；
   - `RealVisionProvider`：BGE-M3 文本召回 + OpenAI 兼容 VLM 判断（代码已实现并有离线单测，未在本环境用真实权重联调）。
2. **GLM-4V-Flash（推荐给无 GPU 环境）**：

```bash
export VISION_PROVIDER=glm
export GLM_API_KEY=<你的 key>          # 只放环境变量，禁止提交到仓库
export GLM_MODEL=glm-4v-flash
export GLM_BASE_URL=https://open.bigmodel.cn/api/paas/v4
export GLM_TIMEOUT_SECONDS=30
# Java 侧真实模型单次耗时较长，需放宽调用超时
export VISION_TIMEOUT_MS=120000
```

   - 召回：条码一致（1.0）或名称完全一致（0.85）才进入 GLM 判定，避免对同型号不同规格的常规商品做无意义比对；
   - 图片：识别服务下载商品主图并转 base64 传给 GLM（支持 MinIO 预签名地址与本地 `/api/files` 地址）；
   - 失败：缺 key / HTTP 错误 / 超时 / 返回非 JSON → `MODEL_UNAVAILABLE`，Java 记识别失败并转人工，绝不自动合并；
   - 模型输出只作建议，**Java 仍会独立校验条码、置信度与阻塞型属性**（本地 attributes 比对）：条码一致且置信度达标即自动合并，属性文本差异只写入 `ATTRIBUTE_NOTE:<key>` 留痕；条码缺失/冲突时属性冲突才作为转人工依据。
3. 已用真实 key 验证：一次增量任务 `scanned=105 / 候选 12 / 自动合并 9 / 人工 3 / 失败 0`，批次 `modelVersion=glm-4v-flash`、页面不再显示 MOCK 标识。
4. 文本 embedding 用 BGE-M3：设置 `BGE_M3_BASE_URL`（OpenAI 兼容 `/v1/embeddings`）、`BGE_M3_MODEL=bge-m3`、`BGE_M3_DIM=1024`。
   - **注意：BGE-M3 是纯文本 embedding，不能编码图片。** `real` 链路是「文本召回 + VLM 判断」，返回的 reasons 会标注「图片向量未启用」。
   - 图片向量召回由独立的 Chinese-CLIP 能力提供（`EMBEDDING_ENABLED=true`），与 BGE-M3 文本 embedding 互不影响；两者维度/集合不同，不要混用同一 collection。
5. 通用 VLM（OpenAI 兼容）：设置 `VLM_API_BASE`、`VLM_API_KEY`、`VLM_MODEL`，并把 `VISION_PROVIDER=real`。
   - VLM 只需按系统提示返回 JSON（`confidence`、`suggestedDecision`、`attributeComparisons`、`reasons`），解析失败按识别失败转人工。
6. 缺任一配置或调用失败时 provider 抛 `ModelUnavailableError`，接口返回 `MODEL_UNAVAILABLE`，Java 侧转人工审核，不会自动合并。
7. 启用 Milvus：`MILVUS_ENABLED=true`，安装 `pymilvus`，用 `docker compose --profile milvus up -d` 或独立实例；无独立实例时可用 Milvus Lite：`EMBEDDING_ENABLED=true` + `VISION_MILVUS_URI=/opt/dedupe/data/milvus.db`（本地文件，无需 etcd/MinIO）。未启用时不会用 MySQL 假冒向量库。
8. **阈值评估**：先用人工标注的重复/非重复商品对跑离线评测，依据 precision/recall 曲线选择阈值，再写入 `APP_MERGE_CONFIDENCE_THRESHOLD`。当前 0.92 是演示默认值，GLM 路径不宣称任何准确率。
9. Java 侧只需保持 `VisionDtos` 与 `schemas.py` 字段一致（已有契约测试）；合并规则与事务保持不变。

## 11. 尚未接入 / 已知限制

- **真实模型**：GLM-4V-Flash 已用真实 API 联调通过（`VISION_PROVIDER=glm`）；BGE-M3 文本 embedding 与通用 VLM 的代码路径已实现但未在本环境用真实权重联调；不宣称任何准确率结论。
- **识别耗时**：GLM-4V-Flash 单候选约 7~20s，一次月度任务会按候选数线性增加耗时（12 条模拟数据约 3 分钟），生产需并发化或异步队列。
- **图片向量**：已接入 Chinese-CLIP（`OFA-Sys/chinese-clip-vit-base-patch16`，512 维、L2 归一化、COSINE）写入 Milvus Lite，作为候选召回的一路补充；向量相似度**不参与**自动合并判定。
- **向量同步**：演示环境在「还原数据 / 添加模拟数据」后全量重建向量索引（112 条主图约需 2 分钟）；生产应由商品事件增量同步。
- **外部订单/库存系统**：库存目前是本系统内的简单表，没有跨服务事务；若库存属于外部服务，应改为「建单 + 事件驱动归并」，需要幂等消费与对账。当前仅在文档中定义边界。
- **多实例调度**：调度为单实例内存 cron，没有分布式锁；多副本部署需外部调度或抢占式锁。
- **认证**：仅 access token，无刷新/吊销；无用户管理界面。
- **图片访问**：`/api/files/**` 不做鉴权（仅商品主图），如需私有化应改为带签名的短期 URL。
- **库位/批次维度**：库存只有 `(商品, 仓库)` 维度，没有库位、批次、锁定库存。
- **审计查询**：审计日志已落库，但未提供独立查询页面。
- 未实现商品编辑（除主图替换）、合并撤销。

## 12. 关键假设

1. SKU 编码是当前唯一可靠的业务标识；缺失或冲突时人工判断优先。
2. 主图每商品一张，图片向量只用于召回，不直接决定合并。
3. 库存只做数量归并，不处理批次/库位/在途库存。
4. 自动合并的判定全部在 Java 中完成，模型只提供候选与依据。
5. 第一轮不引入消息队列、注册中心、Agent 等额外组件。
