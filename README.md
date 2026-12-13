# 重复商品识别与合并（电商后台 · 第一轮 MVP）

运营录入商品后，系统按月增量扫描新增/更新的商品，用 **Chinese-CLIP 图片向量召回 → GLM-4V-Flash 看图精判 → Java 业务校验** 找出「同一实物」的重复条目：

- 条码一致 + 置信度达标 + Java 校验通过 → **自动合并**（以最早创建的商品为主商品，库存归并、原记录保留）；
- 低置信度 / 模型不可用 / 条码缺失或冲突 / 属性冲突 → **人工审核**；
- 每次合并都留下可审计的合并记录与操作日志，不物理删除任何商品。

> 当前部署为**真实链路**：识别服务使用智谱 GLM-4V-Flash（`VISION_PROVIDER=glm`）+ Chinese-CLIP 图片向量，页面不再出现 MOCK 标识。模型输出只作建议，最终判定与合并全部在 Java 中完成。

## 1. 线上访问

| 项 | 值 |
| --- | --- |
| 地址 | https://xiaowus.dpdns.org/ （Let's Encrypt 证书，HTTP 自动 301 跳转；备用 http://123.57.242.49/） |
| 账号 | `admin / admin123`（管理员）、`operator / operator123`（运营）、`reviewer / reviewer123`（审核） |
| 数据 | 仅演示数据（约 100 条基础目录 + 手动生成的重复条目），请勿录入真实商品/库存 |

演示流程：

1. 登录 → 「管理首页」点击 **还原数据**（清空并重建 100 条基础目录，同时重建图片向量索引，约 2~3 分钟）；
2. 点击 **添加模拟数据**（写入 12 条重复录入副本，同样会刷新向量索引，约 2 分钟）；
3. 点击 **手动触发**，页面每 2.5 秒刷新进度；
4. 到「比对审核」处理转人工的候选，在「合并记录」查看合并与库存归并结果。

## 2. 部署架构（线上）

```
浏览器 ──HTTPS:443──▶ nginx ──静态──▶ /opt/dedupe/web（Vue 构建产物）
   （80 自动 301）    └──/api/──▶ 127.0.0.1:8080  dedupe-api（systemd，Spring Boot）
                                        ├─JDBC──▶ 127.0.0.1:3306  dedupe-mysql（Docker，restart=always）
                                        └─HTTP──▶ 127.0.0.1:8000  dedupe-vision（systemd，FastAPI）
                                                        ├─GLM-4V-Flash（智谱开放平台）
                                                        └─Milvus Lite：/opt/dedupe/data/milvus.db
```

| 组件 | 形态 / 进程 | 端口 | 自启 | 配置 | 数据 |
| --- | --- | --- | --- | --- | --- |
| 前端静态站 | nginx（TLS 终止） | 443 / 80→301 | `systemctl enable nginx` | `/etc/nginx/sites-enabled/dedupe`、`/etc/letsencrypt/live/xiaowus.dpdns.org` | `/opt/dedupe/web` |
| Java 中台 | systemd `dedupe-api` | 8080（仅本机反代） | enabled | `/opt/dedupe/api/api.env` | MySQL / `/opt/dedupe/data/images` |
| 识别服务 | systemd `dedupe-vision` | 8000（仅 127.0.0.1） | enabled | `/opt/dedupe/vision/vision.env` | Milvus Lite `/opt/dedupe/data/milvus.db` |
| MySQL 8 | Docker `dedupe-mysql` | 127.0.0.1:3306 | `restart=always` | 容器环境变量 | `/opt/dedupe/mysql` |
| Milvus | Milvus Lite（库内嵌） | 无独立端口 | 随识别服务 | `VISION_MILVUS_URI` | `/opt/dedupe/data/milvus.db` |

服务器规格：Ubuntu 22.04 / 2 vCPU / 3.5 GiB。Java 进程限制 `-Xmx900m`，识别服务常驻约 700 MB（Chinese-CLIP CPU 推理）。

## 3. 识别与召回链路

1. **向量召回（Chinese-CLIP）**：`OFA-Sys/chinese-clip-vit-base-patch16` 把商品主图编码为 512 维、L2 归一化向量，写入 Milvus collection `product_image_embeddings`（COSINE）；批次中每个商品会先做一次以图搜图，命中结果作为**补充候选**。
2. **规则召回**：条码一致（1.0）或名称完全一致（0.85）的候选进入精判。
3. **GLM-4V-Flash 精判**：识别服务下载主图转 base64 交给模型，返回 `confidence / suggestedDecision / attributeComparisons / reasons`。
4. **Java 业务校验**：独立校验条码、置信度、阻塞型属性与状态，再决定自动合并或转人工。
5. **降级**：模型不可用（缺 key / 超时 / 非 JSON）→ `MODEL_UNAVAILABLE`，记识别失败并转人工，绝不自动合并；向量库不可用时静默退回纯规则召回。

向量相似度**只用于召回**，不参与自动合并判定。

## 4. 合并规则

- **主商品**：参与合并的商品中 `created_at` 最早者；时间相同时取 `id` 较小者。
- **同一实物的业务依据是商品条码**：`sku_code` 是每条记录唯一的内部编码，重复录入的副本 **SKU 不同、条码相同**，因此 SKU 不参与重复判定（创建时 SKU 重复直接 409）。
- 自动合并必须同时满足：双方 `ACTIVE` 且未被合并、**双方条码存在且一致**、模型置信度 ≥ `APP_MERGE_CONFIDENCE_THRESHOLD`（默认 0.92）、模型未判定为 `DIFFERENT`、合并事务内二次校验通过。
- **条码一致时**：属性文本差异只记录 `ATTRIBUTE_NOTE:<key>` 留痕，不阻止自动合并（条码即同一实物）。
- **条码缺失/冲突时**：阻塞型属性（颜色/容量/尺寸/规格/型号/套装/版本/口味/重量）冲突必须转人工（`BARCODE_MISSING` / `BARCODE_MISMATCH` / `ATTRIBUTE_CONFLICT:<key>`）。
- **库存归并**：按 `(商品, 仓库编码)` 逐仓库累加，合并记录写入归并前后数量；被合并行数量置 0 并记录 `movedToProductId`。
- **逻辑合并**：被合并商品保留记录与原图，`status=MERGED`、`canonicalProductId` 指向主商品。
- **事务与幂等**：商品状态、库存、合并记录、审计同事务；`merge_record.merged_product_id` 唯一约束 + 事务前后幂等检查，重复处理只返回既有记录。

更细的边界见 [docs/merge-rules.md](docs/merge-rules.md)。

## 5. 增量任务与检查点

- 调度：`APP_BATCH_CRON`（Spring 6 段 cron，默认每月 1 日 03:00）；也可页面「手动触发」或 `POST /api/batches/trigger`。
- 游标：`scan_checkpoint(last_updated_at, last_product_id)`，按 `(updated_at, id)` 推进；批次内每个商品处理完即持久化进度。
- 失败/中断可用 `POST /api/batches/{id}/retry` 从该批次**起始检查点**重跑；同一时刻只允许一个 `RUNNING` 批次。
- 识别超时、HTTP 异常、响应结构非法、模型不可用：计入 `failedCount` 并生成待人工处理记录，**绝不自动合并**。

## 6. 演示数据与实测结果

基础目录：21 个商品型号 × 5 种规格 ≈ 100 条，型号与主图一一对应（`services/api/demo-images/*.jpg`），条码互不重复，因此**首次比对不会自动合并**。

| 按钮 | 行为 | 实测结果 |
| --- | --- | --- |
| 添加模拟数据 | 随机挑 12 个基础商品生成重复录入副本（同条码补拍图为主，少量条码冲突/缺失/换款图） | 写入 12 条，其中 6 条同条码、6 条需人工辨别；耗时约 2 分钟（含 112 张主图向量重建） |
| 还原数据 | 清空商品/库存/候选/批次/合并记录/审计，重建 100 条基础目录并复位检查点 | 约 2.5 分钟（含 100 张主图向量重建） |
| 手动触发 | 立即执行一次增量比对 | 实测批次：扫描 103/112、候选 12、**自动合并 9**、转人工 3、失败 0，`modelVersion=glm-4v-flash`，约 3.5 分钟 |

> 数量会随随机场景浮动；耗时取决于 GLM 调用与 CPU 推理速度。

## 7. 部署 / 发布

### 7.1 systemd 单元

`/etc/systemd/system/dedupe-api.service`：

```ini
[Unit]
Description=dedupe api
After=network.target docker.service

[Service]
WorkingDirectory=/opt/dedupe/api
EnvironmentFile=/opt/dedupe/api/api.env
ExecStart=/usr/bin/java -Xmx900m -jar /opt/dedupe/api/dedupe-api-0.1.0.jar
Restart=always
RestartSec=5

[Install]
WantedBy=multi-user.target
```

`/etc/systemd/system/dedupe-vision.service`：

```ini
[Unit]
Description=dedupe vision
After=network.target

[Service]
WorkingDirectory=/opt/dedupe/vision
EnvironmentFile=/opt/dedupe/vision/vision.env
ExecStart=/opt/dedupe/vision/.venv/bin/uvicorn app.main:app --host 127.0.0.1 --port 8000
Restart=always
RestartSec=5

[Install]
WantedBy=multi-user.target
```

### 7.2 nginx（HTTP + HTTPS）

`/etc/nginx/sites-enabled/dedupe`：

```nginx
server {
    listen 443 ssl http2;
    server_name xiaowus.dpdns.org;
    root /opt/dedupe/web;
    index index.html;
    client_max_body_size 20m;

    ssl_certificate     /etc/letsencrypt/live/xiaowus.dpdns.org/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/xiaowus.dpdns.org/privkey.pem;
    ssl_protocols TLSv1.2 TLSv1.3;

    location /api/ {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_read_timeout 300s;
    }

    location / {
        try_files $uri $uri/ /index.html;
    }
}

server {
    listen 80 default_server;
    server_name xiaowus.dpdns.org 123.57.242.49 _;
    root /opt/dedupe/web;
    index index.html;
    client_max_body_size 20m;

    location /.well-known/acme-challenge/ { root /opt/dedupe/web; }

    # 域名访问统一跳 HTTPS；直接用 IP 访问仍走 HTTP
    if ($host = xiaowus.dpdns.org) {
        return 301 https://$host$request_uri;
    }

    location /api/ {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_read_timeout 300s;
    }

    location / {
        try_files $uri $uri/ /index.html;
    }
}
```

### 7.3 HTTPS 证书（Let's Encrypt）

```bash
mkdir -p /opt/dedupe/web/.well-known/acme-challenge
certbot certonly --webroot -w /opt/dedupe/web -d xiaowus.dpdns.org \
  --non-interactive --agree-tos -m <你的邮箱> --keep-until-expiring

# 续期后自动 reload nginx
mkdir -p /etc/letsencrypt/renewal-hooks/deploy
printf '#!/bin/sh\nsystemctl reload nginx\n' > /etc/letsencrypt/renewal-hooks/deploy/reload-nginx.sh
chmod +x /etc/letsencrypt/renewal-hooks/deploy/reload-nginx.sh
```

证书由 `certbot.timer` 自动续期（到期前 30 天重试），无需手动干预；`http://` 访问域名会 301 跳到 `https://`。

### 7.4 MySQL 容器

```bash
docker run -d --name dedupe-mysql --restart always \
  -p 127.0.0.1:3306:3306 \
  -v /opt/dedupe/mysql:/var/lib/mysql \
  -e MYSQL_ROOT_PASSWORD='<DB_PASSWORD>' \
  -e MYSQL_DATABASE=dedupe \
  mysql:8.0 \
  --character-set-server=utf8mb4 --collation-server=utf8mb4_unicode_ci
```

表结构由 Flyway 在 Java 启动时执行 `services/api/src/main/resources/db/migration`，应用本身 `ddl-auto=none`。

### 7.5 发布更新

```bash
# 前端：构建后同步静态文件
cd apps/web && npm ci && npm run build
rsync -az --delete dist/ root@<SERVER_IP>:/opt/dedupe/web/

# Java：打包后替换 jar 并重启
cd services/api && mvn -DskipTests package
scp target/dedupe-api-0.1.0.jar root@<SERVER_IP>:/opt/dedupe/api/
ssh root@<SERVER_IP> 'systemctl restart dedupe-api && systemctl status dedupe-api --no-pager'

# 识别服务：同步代码后重启（依赖安装见 7.6）
rsync -az services/vision/app/ root@<SERVER_IP>:/opt/dedupe/vision/app/
ssh root@<SERVER_IP> 'systemctl restart dedupe-vision'
```

### 7.6 识别服务依赖与模型

```bash
cd /opt/dedupe/vision
python3 -m venv .venv
.venv/bin/pip install -r requirements.txt -r requirements-embedding.txt   # torch 使用 CPU 轮子
```

- 首次运行会下载 Chinese-CLIP 权重（约 700 MB）；国内可设 `HF_ENDPOINT=https://hf-mirror.com`。
- 权重就绪后建议设 `HF_HUB_OFFLINE=1`、`TRANSFORMERS_OFFLINE=1`，避免离线主机反复重试 HuggingFace。
- Milvus Lite 无需 etcd/MinIO，首次检索前会自动建 collection 并 `load`。

## 8. 服务器环境变量

`/opt/dedupe/api/api.env`：

```ini
DB_URL=jdbc:mysql://127.0.0.1:3306/dedupe?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false
DB_USERNAME=root
DB_PASSWORD=<DB_PASSWORD>
APP_STORAGE_PROVIDER=local
APP_STORAGE_LOCAL_DIR=/opt/dedupe/data/images
APP_PUBLIC_BASE_URL=https://xiaowus.dpdns.org
VISION_BASE_URL=http://127.0.0.1:8000
VISION_TIMEOUT_MS=120000
# 浏览器带 Origin 头的请求（含登录 POST）必须命中白名单，否则返回 403 Invalid CORS request
APP_CORS_ALLOWED_ORIGINS=https://xiaowus.dpdns.org,http://xiaowus.dpdns.org,http://123.57.242.49
```

`/opt/dedupe/vision/vision.env`：

```ini
VISION_PROVIDER=glm
GLM_API_KEY=<你的智谱 key>      # 只放环境变量，禁止提交仓库
GLM_MODEL=glm-4v-flash
GLM_BASE_URL=https://open.bigmodel.cn/api/paas/v4
GLM_TIMEOUT_SECONDS=30
EMBEDDING_ENABLED=true
EMBEDDING_MODEL=OFA-Sys/chinese-clip-vit-base-patch16
EMBEDDING_DIM=512
MILVUS_ENABLED=true
MILVUS_COLLECTION=product_image_embeddings
VISION_MILVUS_URI=/opt/dedupe/data/milvus.db
HF_ENDPOINT=https://hf-mirror.com
HF_HUB_OFFLINE=1
TRANSFORMERS_OFFLINE=1
```

> `MILVUS_URI` 会被 pymilvus 在 `import` 时读取并强制按 http(s) 解析，**只能放网络地址**；Milvus Lite 的本地文件路径必须写在 `VISION_MILVUS_URI`，否则向量接口会 500。

主要变量说明：

| 变量 | 说明 | 默认 |
| --- | --- | --- |
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | MySQL 连接 | 见 8 节示例 |
| `APP_JWT_SECRET` | JWT 密钥（≥32 字节，生产必须替换） | 开发值 |
| `APP_MERGE_CONFIDENCE_THRESHOLD` | 自动合并置信度阈值 | `0.92` |
| `APP_MERGE_RECALL_THRESHOLD` | 召回下限（低于此相似度不生成候选） | `0.7` |
| `APP_BATCH_CRON` | 月度任务 cron | `0 0 3 1 * ?` |
| `APP_STORAGE_PROVIDER` | `local` / `minio` | `local` |
| `APP_PUBLIC_BASE_URL` | 图片对外地址前缀（`/api/files/**`） | 空 |
| `APP_CORS_ALLOWED_ORIGINS` | 允许的浏览器来源（逗号分隔，含登录 POST 的 Origin 校验） | 本地开发地址 |
| `VISION_BASE_URL` / `VISION_TIMEOUT_MS` | 识别服务地址与调用超时 | `http://localhost:8000` / `120000` |
| `VISION_PROVIDER` | `glm` / `mock` / `real` | `mock` |
| `GLM_API_KEY` / `GLM_MODEL` | 智谱 GLM-4V-Flash 配置 | 空 / `glm-4v-flash` |
| `EMBEDDING_ENABLED` / `EMBEDDING_MODEL` / `EMBEDDING_DIM` | 图片向量开关、模型与维度 | `false` / Chinese-CLIP base / `512` |
| `MILVUS_ENABLED` / `MILVUS_URI` / `MILVUS_COLLECTION` | Milvus 开关、网络地址、集合名 | `false` / `http://localhost:19530` / `product_image_embeddings` |
| `VISION_MILVUS_URI` | Milvus Lite 本地文件路径 | 空 |
| `APP_SEED_*` | 首次启动创建账号与演示数据 | 见 `.env.example` |

## 9. 常用运维

```bash
systemctl status dedupe-api dedupe-vision nginx
journalctl -u dedupe-api -f
journalctl -u dedupe-vision -f
docker ps --filter name=dedupe-mysql
nginx -t && systemctl reload nginx
curl -s http://127.0.0.1:8000/health      # provider / embedding / milvus 状态
certbot certificates                      # 证书有效期
certbot renew --dry-run                   # 验证自动续期链路（不实际签发）
```

`/health` 正常返回示例：

```json
{"status":"ok","provider":"glm","modelVersion":"glm-4v-flash","mock":false,
 "milvusEnabled":true,"embeddingEnabled":true,"embeddingModel":"OFA-Sys/chinese-clip-vit-base-patch16"}
```

## 10. 仓库结构

```
.
├─ apps/web/                 # Vue 3 + TS + Element Plus 前端
├─ services/api/             # Spring Boot 中台（Maven，Flyway 迁移）
├─ services/vision/          # FastAPI 识别服务（GLM-4V + Chinese-CLIP + Milvus）
├─ docs/                     # 合并规则、API 说明
├─ docker-compose.yml        # 可选：本地全栈编排（线上未使用，线上仅用 MySQL 容器）
├─ .env.example              # 环境变量示例（不含真实密钥）
└─ README.md
```

## 11. 测试与验证

```bash
cd services/api && mvn test          # Java：合并/幂等/回滚/批次/契约/权限，41 个用例
cd services/vision && python -m pytest   # Python：识别契约与降级，21 个用例
cd apps/web && npm run build         # 含 vue-tsc 类型检查
```

线上已实测：

- `POST /api/v1/embed` 返回 512 维归一化向量；
- `POST /api/v1/vectors/sync` 写入 100 / 112 张主图向量；
- `POST /api/v1/vectors/search` 命中自身 1.00、同型号 0.96；
- 完整批次 `SUCCEEDED`：扫描 103、候选 12、自动合并 9、人工 3、失败 0；
- HTTPS：证书校验通过（`ssl_verify_result=0`），`http://` 域名 301 跳 `https://`，`/api/files/**` 与 `/health` 均 200；
- CORS：带 `Origin: https://xiaowus.dpdns.org` 的登录 POST 与 OPTIONS 预检均 200（白名单未命中时会被 Spring 直接 403 `Invalid CORS request`）。

## 12. 已知限制

- **域名与证书**：当前使用 `dpdns.org` 免费子域 + Let's Encrypt，仅对外开放 80/443；换自定义域名需同时改 nginx `server_name`、证书、`APP_PUBLIC_BASE_URL` 与 `APP_CORS_ALLOWED_ORIGINS`。
- **识别耗时**：GLM-4V-Flash 单候选约 7~20 s，月度任务按候选数线性增加；生产需并发化或异步队列。
- **向量同步**：演示环境在「还原数据 / 添加模拟数据」后全量重建索引（112 张约 2 分钟）；生产应由商品事件增量同步。
- **模型精度**：不宣称任何准确率；阈值 0.92 为演示默认值，需用标注数据重新评估。
- **BGE-M3 文本 embedding**：代码路径保留（`VISION_PROVIDER=real`），线上未启用；BGE-M3 只编码文本，不能替代图片向量。
- **外部订单/库存系统**：库存仅本系统内简单表，无跨服务事务；若以外部系统为准，需改为事件驱动 + 幂等对账。
- **多实例调度**：单实例内存 cron，无分布式锁；多副本需外部调度或抢占式锁。
- **认证**：仅 access token，无刷新/吊销；无用户管理界面；演示账号密码为弱口令，公网部署务必替换。
- **图片访问**：`/api/files/**` 不鉴权（仅商品主图），私有化场景应改为短期签名 URL。
- **库存维度**：只有 `(商品, 仓库)`，无库位/批次/锁定库存。
- **未实现**：商品编辑（除主图替换）、合并撤销、审计查询页面。

## 13. 关键假设

1. 商品条码是当前唯一可靠的「同一实物」标识；缺失或冲突时人工判断优先。
2. 主图每商品一张，图片向量只用于召回，不直接决定合并。
3. 库存只做数量归并，不处理批次/库位/在途库存。
4. 自动合并的判定全部在 Java 中完成，模型只提供候选与依据。
5. 第一轮不引入消息队列、注册中心、Agent 等额外组件。
