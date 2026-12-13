# API 说明（第一轮）

统一约定：

- 前缀 `/api`，JSON；除登录与图片访问外都需要 `Authorization: Bearer <token>`。
- 错误响应：`{ "code": "...", "message": "...", "details": [...], "timestamp": "..." }`。
- 分页参数：`page`（从 1 开始）、`size`（最大 100）；响应 `{ items, page, size, total, totalPages }`。
- 角色：`ADMIN` / `OPERATOR` / `REVIEWER`。

## 认证

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| POST | `/api/auth/login` | 公开 | `{username, password}` → `{token, expiresInSeconds, user}` |
| GET | `/api/auth/me` | 登录 | 当前用户信息 |

## 商品

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/products?keyword&status&page&size` | 登录 | 商品列表，`status` 可选 `ACTIVE/MERGED` |
| GET | `/api/products/{id}` | 登录 | 商品详情（含库存明细） |
| POST | `/api/products` | ADMIN / OPERATOR | multipart：`name`、`skuCode`、`category`、`attributes`(JSON 字符串)、`warehouseCode`、`stockQuantity`、`image` |
| POST | `/api/products/{id}/image` | ADMIN / OPERATOR | multipart：`image` 替换主图 |
| GET | `/api/files/{key}` | 公开 | 主图访问（MinIO 模式 302 到预签名 URL） |

商品状态：`ACTIVE`（正常）、`MERGED`（已被合并，`canonicalProductId` 指向主商品）。

## 比对任务

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| POST | `/api/batches/trigger` | ADMIN / OPERATOR | 手动触发月度增量比对，立即返回批次（异步执行） |
| POST | `/api/batches/{id}/retry` | ADMIN / OPERATOR | 重试失败/部分失败批次（从原批次起始检查点重跑） |
| GET | `/api/batches/{id}` | 登录 | 批次进度与结果 |
| GET | `/api/batches?page&size` | 登录 | 批次列表 |

`status`：`PENDING / RUNNING / SUCCEEDED / PARTIAL_FAILED / FAILED`。

## 人工审核

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/review/candidates?status&page&size` | 登录 | `status` 默认 `MANUAL_REVIEW`，可用 `FAILED`、`ALL` |
| POST | `/api/review/candidates/{id}/decision` | ADMIN / REVIEWER | `{decision: SAME_SKU\|DIFFERENT\|SKIP, note}` |

- `SAME_SKU`：进入合并事务，主商品取 `created_at` 最早者；SKU 缺失/冲突必须提供 `note`。
- `DIFFERENT`：候选标记 `REJECTED`，后续审核列表不再展示。
- `SKIP`：候选标记 `SKIPPED`，保留记录。
- 已处理的候选再次决策返回 `409 CANDIDATE_NOT_PENDING`。

候选记录字段要点：`similarity`、`confidence`、`suggestedDecision`、`reasonCodes`、`provider`、`modelVersion`、`mock`（是否 mock 结果）、`failureReason`、两侧商品摘要。

## 合并记录

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/merge-records?page&size&masterProductId` | 登录 | 主商品、被合并商品、库存摘要、触发来源、操作者、时间 |

## 仪表盘

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/dashboard/summary` | 登录 | 待审核数、最近批次、累计合并数、累计失败数、商品数、当前阈值 |

## 演示数据（仅本地演示，生产应关闭或移除）

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| POST | `/api/demo/similar?count=12` | ADMIN / OPERATOR | 随机生成 `count` 条重复录入副本（新 SKU、共享条码，含少量条码/规格冲突），返回 `created / autoEligible / manualReview / message` |
| POST | `/api/demo/reset` | ADMIN | 清空商品、库存、候选、批次、合并记录与审计，重建约 100 条基础目录并复位扫描检查点 |

### 商品条码与 SKU

- `product.barcode`（商品条码）是判定“同一 SKU”的业务依据；`sku_code` 是每条记录唯一的内部编码，重复录入的副本 **SKU 不同、条码相同**。
- `POST /api/products`（multipart）新增可选字段 `barcode`；如 `skuCode` 已存在返回 `409 SKU_ALREADY_EXISTS`。
- 商品列表/详情、审核候选两侧、合并记录均返回 `barcode`。

## 识别服务（Java → Python，内部接口）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `http://vision:8000/health` | provider / 模型版本 / mock 标识 / Milvus 与图片 embedding 开关 |
| POST | `http://vision:8000/api/v1/analyze` | 请求含 `product`、`catalog` 快照、`options.topK`；成功返回候选列表，模型不可用返回 503 + `MODEL_UNAVAILABLE` |
| POST | `http://vision:8000/api/v1/embed` | `{imageUrl}` → 512 维归一化向量（Chinese-CLIP），用于写入/校验向量索引 |
| POST | `http://vision:8000/api/v1/vectors/sync` | `{items:[{productId, imageUrl}]}` → `{indexed, skipped}`，把商品主图向量写入 Milvus |
| POST | `http://vision:8000/api/v1/vectors/search` | `{imageUrl, topK}` → `{items:[{productId, score}]}`，按图搜图召回候选 |

`/embed` 与 `/vectors/*` 在 embedding 未启用或模型不可用时返回 `503 + MODEL_UNAVAILABLE`；Java 侧只把它当作候选召回的补充，向量相似度不参与自动合并判定。

响应示例（mock）：

```json
{
  "requestId": "req-1",
  "status": "OK",
  "provider": "mock",
  "modelVersion": "mock-v1",
  "mock": true,
  "failureReason": null,
  "candidates": [
    {
      "candidateProductId": 2,
      "similarity": 0.9643,
      "confidence": 0.9773,
      "suggestedDecision": "SAME_SKU",
      "suggestedCategory": "音频",
      "attributeComparisons": [
        {"name": "color", "sourceValue": "黑色", "candidateValue": "黑色", "match": true}
      ],
      "reasons": ["mock provider：确定性启发式打分，非真实 VLM 识别结果"],
      "mock": true
    }
  ]
}
```

完整样本见 `services/api/src/test/resources/vision/mock-analyze-response.json`（由 Python 服务真实输出生成，并有契约测试保证字段一致）。
