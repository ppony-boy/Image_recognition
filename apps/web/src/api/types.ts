export interface PageResponse<T> {
  items: T[]
  page: number
  size: number
  total: number
  totalPages: number
}

export interface User {
  id: number
  username: string
  displayName: string
  role: string
  roleLabel: string
}

export interface StockInfo {
  id: number
  warehouseCode: string
  quantity: number
  movedToProductId: number | null
  movedAt: string | null
}

export interface Product {
  id: number
  name: string
  skuCode: string | null
  barcode: string | null
  category: string | null
  attributes: Record<string, unknown>
  imageUrl: string | null
  status: string
  canonicalProductId: number | null
  mergedAt: string | null
  createdBy: string
  createdAt: string
  updatedAt: string
  stocks: StockInfo[]
  totalStock: number
}

export interface ProductSummary {
  id: number
  name: string
  skuCode: string | null
  barcode: string | null
  category: string | null
  attributes: Record<string, unknown>
  imageUrl: string | null
  totalStock: number
  createdAt: string
  status: string
  canonicalProductId: number | null
}

export interface ReviewCandidate {
  id: number
  batchId: number | null
  batchNo: string | null
  source: ProductSummary | null
  candidate: ProductSummary | null
  similarity: number | null
  confidence: number | null
  suggestedDecision: string | null
  status: string
  reasonCodes: string[]
  reasonDetail: string | null
  provider: string | null
  modelVersion: string | null
  mock: boolean
  failureReason: string | null
  reviewedBy: string | null
  reviewedAt: string | null
  reviewNote: string | null
  mergeRecordId: number | null
  createdAt: string
}

export interface StockSummaryEntry {
  warehouseCode: string
  moved: number
  masterBefore: number
  masterAfter: number
}

export interface MergeRecord {
  id: number
  masterProductId: number
  master: ProductSummary | null
  mergedProductId: number
  merged: ProductSummary | null
  batchId: number | null
  candidateId: number | null
  triggerSource: string
  stockSummary: StockSummaryEntry[]
  totalStockMoved: number
  provider: string | null
  modelVersion: string | null
  mock: boolean
  operator: string | null
  note: string | null
  createdAt: string
}

export interface Batch {
  id: number
  batchNo: string
  status: string
  triggerType: string
  retryOfBatchId: number | null
  startCheckpointUpdatedAt: string | null
  startCheckpointProductId: number | null
  checkpointUpdatedAt: string | null
  checkpointProductId: number | null
  scannedCount: number
  totalProducts: number
  progressPercent: number
  candidateCount: number
  autoMergedCount: number
  manualReviewCount: number
  failedCount: number
  modelVersion: string | null
  errorMessage: string | null
  triggeredBy: string | null
  createdAt: string
  startedAt: string | null
  finishedAt: string | null
}

export interface DashboardSummary {
  pendingReview: number
  lastBatch: Batch | null
  totalMerged: number
  totalFailed: number
  activeProducts: number
  mergedProducts: number
  confidenceThreshold: number
}
