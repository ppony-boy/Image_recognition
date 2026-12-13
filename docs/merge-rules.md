# 合并规则与数据假设（第一轮）

## 1. 主商品选择

- 在参与合并的两个商品中，`created_at` **最早**者为 `master`（主商品）；
- `created_at` 完全相同时以 `id` 较小者为 `master`（兜底规则，保证确定性）；
- 被合并商品置为 `status=MERGED`、`canonical_product_id=master.id`、写入 `merged_at`；
- 不物理删除，主图对象与历史记录保持不变。

## 2. 自动合并的必要条件（全部满足）

| # | 条件 | 不满足时 |
| --- | --- | --- |
| 1 | 双方 `status=ACTIVE` 且都未被合并 | 人工审核 / 跳过 |
| 2 | 双方 **商品条码** 均存在且（忽略大小写/首尾空格）一致 | 转人工审核（`BARCODE_MISSING` / `BARCODE_MISMATCH`） |
| 3 | 模型置信度 ≥ `APP_MERGE_CONFIDENCE_THRESHOLD`（默认 0.92） | 转人工审核 |
| 4 | 模型未明确判定为不同商品（`DIFFERENT`） | 转人工审核（`MODEL_DIFFERENT`） |
| 5 | 条码缺失/冲突时，阻塞型属性（颜色/容量/尺寸/规格/型号/套装/版本/口味/重量）无冲突 | 转人工审核 |
| 6 | 合并事务内二次校验通过（状态、条码、唯一约束） | 转人工审核（`MERGE_FAILED`） |
| 7 | 图片识别服务正常返回结构化结果 | 记为识别失败，人工处理 |

补充：

- **SKU 编码是每条商品记录的唯一编码**，重复录入的副本会有**不同 SKU**，因此 SKU 不参与重复判定，仅用于展示与追溯；创建商品时 SKU 重复会被拒绝（409）。
- 判定“同一 SKU”的业务依据是**商品条码**（EAN/UPC 等）：同一条码代表同一实物。条码缺失或冲突一律转人工，不猜测。
- 阻塞型属性校验做**两遍**：模型返回的属性对比 + Java 基于自身 `attributes` JSON 的本地比对。
  - **条码一致时**：条码即同一实物的强证据，属性差异只记录为 `ATTRIBUTE_NOTE:<key>`（写入候选原因，便于审计追查），**不阻止**自动合并；
  - **条码缺失/冲突时**：属性冲突作为独立证据，必须转人工（`ATTRIBUTE_CONFLICT:<key>`）。
- 因此「相似度 100% + 置信度 100% + 条码一致」的候选一定会自动合并，不会因为属性文本差异（如容量写法不一致）转到人工审核。
- **名称相同不能独立触发合并**，名称只作为提示信息展示。
- 图片向量相似度只用于**召回**候选，不作为「同一 SKU」的判定依据。
- mock provider 的 `suggestedDecision` 仅作展示，Java 不依赖它做决策。
- 人工审核选择「同一 SKU」时，如条码缺失或冲突，必须填写合并理由（`note`），否则拒绝。

## 3. 库存归并

维度：第一轮只有 `(product_id, warehouse_code)`，无库位/批次/在途/锁定库存。

规则：

1. 读取被合并商品所有**未归并**（`moved_to_product_id IS NULL`）的库存行；
2. 对每个仓库：锁定主商品对应库存行（不存在则创建 0），执行 `master.quantity += merged.quantity`；
3. 被合并行 `quantity` 置 0，写 `moved_to_product_id=master.id`、`moved_at`；
4. 在 `merge_record.stock_summary` 记录 `{warehouseCode, moved, masterBefore, masterAfter}`；
5. 主商品原库存不被覆盖，只累加；单仓库同一事务内完成。

未决假设（需业务确认）：

- 若外部库存系统为准，本系统的库存归并只能作为「本地镜像」，必须改为事件驱动的幂等消费 + 对账，且不能假设跨服务事务。
- 负数库存、冻结库存、在途库存未建模；出现负数时仍按数量相加，不做业务拦截。

## 4. 事务与幂等

- `MergeService#merge` 标注 `@Transactional`：商品状态、库存、合并记录、审计日志同进同退。
- 加锁顺序：按 `product.id` 升序 `SELECT ... FOR UPDATE`，库存行 `FOR UPDATE`，降低死锁概率。
- 幂等：
  - `merge_record.merged_product_id` 唯一索引（数据库强约束）；
  - 进入事务前、加锁后各检查一次既有合并记录；
  - 同一对商品重复调用返回既有记录（`idempotentReplay=true`），库存不再变动。
- 若商品已被合并到第三个商品，返回 `PRODUCT_ALREADY_MERGED`，不产生部分写入。

## 5. 识别失败与降级

出现以下情况时，**禁止自动合并**，生成待人工处理记录（`status=FAILED`）并计入批次 `failedCount`：

- 连接超时 / 服务不可用（`VISION_UNAVAILABLE`）；
- 识别服务返回非 2xx（`VISION_HTTP_xxx`）；
- 响应结构非法（缺字段、置信度越界、候选缺少 ID：`VISION_RESPONSE_INVALID`）；
- 识别服务返回 `MODEL_UNAVAILABLE` / `FAILED`（模型未配置、真实 provider 未接入）。

人工可对失败记录执行「不同商品 / 暂不处理」，不能执行合并（没有候选商品）。

## 6. 增量扫描

- 游标：`scan_checkpoint(last_updated_at, last_product_id)`，按 `(updated_at, id)` 升序推进；
- 新增商品 `updated_at = created_at`；更新商品 `updated_at` 前移 → 均会被扫描；
- 批次记录 `start_checkpoint_*` 与实时进度 `checkpoint_*`；重试从 `start_checkpoint_*` 重新开始；
- 批次内每个商品处理完即持久化进度；识别失败也会推进游标（失败对象已落库，避免死循环）；
- 每批最多 `APP_BATCH_SCAN_LIMIT` 个商品（默认 200），剩余商品由后续批次继续。

## 7. 审计

| 动作 | action |
| --- | --- |
| 批次创建 / 结束 | `BATCH_STARTED` / `BATCH_FINISHED` |
| 合并成功 | `PRODUCT_MERGED` |
| 识别失败 | `VISION_FAILED` |
| 人工确认合并 | `REVIEW_MERGE_CONFIRMED` |
| 人工判定不同商品 | `REVIEW_MARKED_DIFFERENT` |
| 人工暂不处理 | `REVIEW_SKIPPED` |

每条审计包含：操作者（人或 `system:batch`）、对象、批次、模型 provider/版本、候选依据、处理结果、时间。

## 8. 第一轮明确未覆盖

- 合并撤销 / 反合并；
- 多主图、图片多版本比对；
- 商品编辑后的自动重新识别（依赖下次增量任务）；
- 分布式调度锁（多副本部署需外部调度）；
- 外部订单/库存系统的接口与事件契约实现（仅保留边界）。
