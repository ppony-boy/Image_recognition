export type TagType = 'success' | 'info' | 'warning' | 'danger' | 'primary'

export const batchStatusMap: Record<string, { label: string; type: TagType }> = {
  PENDING: { label: '排队中', type: 'info' },
  RUNNING: { label: '执行中', type: 'warning' },
  SUCCEEDED: { label: '成功', type: 'success' },
  PARTIAL_FAILED: { label: '部分失败', type: 'warning' },
  FAILED: { label: '失败', type: 'danger' }
}

export const productStatusMap: Record<string, { label: string; type: TagType }> = {
  ACTIVE: { label: '正常', type: 'success' },
  MERGED: { label: '已合并', type: 'info' }
}

export const triggerSourceMap: Record<string, string> = {
  AUTO_BATCH: '月度任务自动合并',
  MANUAL_REVIEW: '人工审核合并'
}

export const triggerTypeMap: Record<string, string> = {
  SCHEDULED: '月度调度',
  MANUAL: '手动触发',
  RETRY: '失败重试'
}

export const reasonLabelMap: Record<string, string> = {
  LOW_CONFIDENCE: '置信度不足',
  BARCODE_MISMATCH: '条码不一致',
  BARCODE_MISSING: '条码缺失',
  ATTRIBUTE_CONFLICT: '规格属性冲突',
  CANDIDATE_NOT_ACTIVE: '候选已失效',
  SOURCE_NOT_ACTIVE: '来源商品已失效',
  MERGE_FAILED: '自动合并被拦截',
  VISION_FAILURE: '识别服务失败',
  AUTO_MERGE_PASSED: '自动合并通过',
  MODEL_DIFFERENT: '模型判定为不同商品'
}

export function reasonLabel(reason: string): string {
  if (reason.startsWith('ATTRIBUTE_CONFLICT')) {
    const field = reason.split(':')[1] ?? ''
    return field ? `规格冲突：${field}` : '规格属性冲突'
  }
  if (reason.startsWith('ATTRIBUTE_NOTE')) {
    const field = reason.split(':')[1] ?? ''
    return field ? `属性差异留痕：${field}` : '属性差异留痕'
  }
  return reasonLabelMap[reason] ?? reason
}
