<template>
  <div class="page-container">
    <div class="page-header">
      <div>
        <h2 class="page-title">比对审核</h2>
        <p class="page-subtitle">逐条复核模型给出的重复候选，确认是否合并为同一 SKU</p>
      </div>
    </div>

    <el-card shadow="never" class="filter-card">
      <div class="toolbar">
        <el-select v-model="statusFilter" class="filter-select" @change="search">
          <el-option label="待人工审核" value="MANUAL_REVIEW" />
          <el-option label="识别失败待处理" value="FAILED" />
          <el-option label="全部记录" value="ALL" />
        </el-select>
        <el-button :loading="loading" @click="load">
          <el-icon><Refresh /></el-icon>
          刷新
        </el-button>
        <span class="count-badge">
          当前筛选共 <b>{{ total }}</b> 条
        </span>
      </div>
    </el-card>

    <el-alert v-if="error" :title="error" type="error" :closable="false" class="mock-banner" />
    <el-alert
      v-if="!auth.canReview"
      type="info"
      :closable="false"
      class="mock-banner"
      title="当前角色仅可查看，审核操作需要审核人员或管理员权限"
    />

    <div v-loading="loading" class="review-list">
      <el-empty v-if="!loading && candidates.length === 0" description="暂无待处理候选" class="empty-block" />

      <el-card v-for="item in candidates" :key="item.id" class="review-card" shadow="never">
        <div class="review-head">
          <div class="review-head-left">
            <span class="candidate-no">候选 #{{ item.id }}</span>
            <el-tag size="small" :type="statusMeta(item.status).type" effect="light">
              {{ statusMeta(item.status).label }}
            </el-tag>
            <el-tag v-if="item.mock" size="small" type="warning" effect="plain">MOCK 结果</el-tag>
            <span class="muted head-meta">
              批次 {{ item.batchNo ?? '-' }} · {{ formatDateTime(item.createdAt) }}
            </span>
          </div>
          <div class="score-group">
            <div class="score-item">
              <span class="score-label">相似度</span>
              <el-progress
                :percentage="toPercent(item.similarity)"
                :stroke-width="6"
                :show-text="false"
                class="score-bar"
              />
              <span class="score-value">{{ formatPercent(item.similarity) }}</span>
            </div>
            <div class="score-item">
              <span class="score-label">置信度</span>
              <el-progress
                :percentage="toPercent(item.confidence)"
                :stroke-width="6"
                :show-text="false"
                class="score-bar"
              />
              <span class="score-value">{{ formatPercent(item.confidence) }}</span>
            </div>
          </div>
        </div>

        <div class="compare-grid">
          <div class="product-panel">
            <div class="panel-head">
              <span class="panel-title">来源商品</span>
              <span class="panel-id">#{{ item.source?.id ?? '-' }}</span>
            </div>
            <div class="product-image">
              <el-image
                v-if="item.source?.imageUrl"
                :src="item.source.imageUrl"
                :preview-src-list="[item.source.imageUrl]"
                preview-teleported
                fit="contain"
                class="product-image-inner"
              />
              <div v-else class="image-empty">
                <el-icon><Picture /></el-icon>
                <span>无主图</span>
              </div>
            </div>
            <div class="product-name">{{ item.source?.name ?? '-' }}</div>
            <div class="tag-row">
              <el-tag size="small" effect="plain" type="info">条码 {{ item.source?.barcode || '缺失' }}</el-tag>
              <el-tag size="small" effect="plain" type="info">SKU {{ item.source?.skuCode || '缺失' }}</el-tag>
              <el-tag v-if="item.source?.category" size="small" effect="plain">{{ item.source.category }}</el-tag>
            </div>
            <dl class="attr-list">
              <div v-for="(value, key) in item.source?.attributes ?? {}" :key="key" class="attr-item">
                <dt>{{ key }}</dt>
                <dd>{{ value }}</dd>
              </div>
              <div v-if="isEmptyAttrs(item.source?.attributes)" class="attr-empty muted">无属性数据</div>
            </dl>
            <div class="panel-foot">
              <span>库存 <b>{{ item.source?.totalStock ?? 0 }}</b></span>
              <span class="muted">创建 {{ formatDateTime(item.source?.createdAt) }}</span>
            </div>
          </div>

          <div class="vs-cell">
            <span class="vs-badge">VS</span>
          </div>

          <div class="product-panel">
            <div class="panel-head">
              <span class="panel-title">候选商品</span>
              <span class="panel-id">{{ item.candidate ? `#${item.candidate.id}` : '（未识别到）' }}</span>
            </div>
            <div class="product-image">
              <el-image
                v-if="item.candidate?.imageUrl"
                :src="item.candidate.imageUrl"
                :preview-src-list="[item.candidate.imageUrl]"
                preview-teleported
                fit="contain"
                class="product-image-inner"
              />
              <div v-else class="image-empty">
                <el-icon><Picture /></el-icon>
                <span>无主图</span>
              </div>
            </div>
            <div class="product-name">{{ item.candidate?.name ?? '-' }}</div>
            <div class="tag-row">
              <el-tag size="small" effect="plain" type="info">条码 {{ item.candidate?.barcode || '缺失' }}</el-tag>
              <el-tag size="small" effect="plain" type="info">SKU {{ item.candidate?.skuCode || '缺失' }}</el-tag>
              <el-tag v-if="item.candidate?.category" size="small" effect="plain">{{ item.candidate.category }}</el-tag>
            </div>
            <dl class="attr-list">
              <div v-for="(value, key) in item.candidate?.attributes ?? {}" :key="key" class="attr-item">
                <dt>{{ key }}</dt>
                <dd>{{ value }}</dd>
              </div>
              <div v-if="isEmptyAttrs(item.candidate?.attributes)" class="attr-empty muted">无属性数据</div>
            </dl>
            <div class="panel-foot">
              <span>库存 <b>{{ item.candidate?.totalStock ?? 0 }}</b></span>
              <span class="muted">创建 {{ formatDateTime(item.candidate?.createdAt) }}</span>
            </div>
          </div>
        </div>

        <div class="judgement">
          <div class="judgement-row">
            <span class="judgement-label">模型建议</span>
            <el-tag size="small" :type="decisionMeta(item.suggestedDecision).type" effect="light">
              {{ decisionMeta(item.suggestedDecision).label }}
            </el-tag>
            <span class="judgement-label">模型版本</span>
            <span class="muted">{{ item.provider ?? '-' }} / {{ item.modelVersion ?? '-' }}</span>
          </div>

          <div v-if="attributeDiffs(item).length" class="judgement-row">
            <span class="judgement-label">属性对比</span>
            <el-tag
              v-for="diff in attributeDiffs(item)"
              :key="diff.key"
              size="small"
              :type="diff.conflict ? 'danger' : 'success'"
              effect="plain"
            >
              {{ diff.key }} · {{ diff.conflict ? '冲突' : '一致' }}
            </el-tag>
          </div>

          <div v-if="!item.failureReason" class="judgement-row">
            <span class="judgement-label">判断依据</span>
            <el-tag
              v-for="reason in item.reasonCodes"
              :key="reason"
              size="small"
              :type="reason.startsWith('AUTO') ? 'success' : 'warning'"
              effect="plain"
            >
              {{ reasonLabel(reason) }}
            </el-tag>
            <span v-if="item.reasonCodes.length === 0" class="muted">暂无</span>
          </div>

          <el-alert
            v-if="item.failureReason"
            type="error"
            :closable="false"
            class="fail-alert"
            :title="`识别服务未返回可用结果：${item.failureReason}`"
          />
        </div>

        <div class="actions">
          <el-tooltip
            :disabled="auth.canReview"
            content="当前角色仅可查看，审核操作需要审核人员或管理员权限"
            placement="top"
          >
            <div class="action-buttons">
              <el-button
                type="primary"
                :disabled="!auth.canReview || !item.candidate || actionLoadingId === item.id"
                :loading="actionLoadingId === item.id"
                @click="decide(item, 'SAME_SKU')"
              >
                同一 SKU
              </el-button>
              <el-button
                type="danger"
                plain
                :disabled="!auth.canReview || actionLoadingId === item.id"
                :loading="actionLoadingId === item.id"
                @click="decide(item, 'DIFFERENT')"
              >
                不同商品
              </el-button>
              <el-button
                plain
                :disabled="!auth.canReview || actionLoadingId === item.id"
                :loading="actionLoadingId === item.id"
                @click="decide(item, 'SKIP')"
              >
                暂不处理
              </el-button>
            </div>
          </el-tooltip>
          <span class="action-hint muted">合并时以创建时间最早的条目为主商品，库存归并到主商品</span>
        </div>
      </el-card>

      <el-pagination
        v-if="total > 0"
        layout="prev, pager, next, total"
        :current-page="page"
        :page-size="size"
        :total="total"
        @current-change="handlePageChange"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, apiErrorMessage } from '@/api/client'
import { useAuthStore } from '@/store/auth'
import type { PageResponse, ReviewCandidate } from '@/api/types'
import { formatDateTime, formatPercent } from '@/utils/format'
import { reasonLabel, type TagType } from '@/utils/status'

const auth = useAuthStore()

const candidates = ref<ReviewCandidate[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(5)
const statusFilter = ref('MANUAL_REVIEW')
const loading = ref(false)
const error = ref('')
const actionLoadingId = ref<number | null>(null)

const reviewStatusMeta: Record<string, { label: string; type: TagType }> = {
  MANUAL_REVIEW: { label: '待人工审核', type: 'warning' },
  FAILED: { label: '识别失败', type: 'danger' },
  AUTO_MERGED: { label: '已自动合并', type: 'success' },
  MANUALLY_MERGED: { label: '已人工合并', type: 'success' },
  REJECTED: { label: '已判定不同', type: 'info' },
  SKIPPED: { label: '已跳过', type: 'info' }
}

const decisionMetaMap: Record<string, { label: string; type: TagType }> = {
  SAME_SKU: { label: '建议判为同一 SKU', type: 'success' },
  DIFFERENT: { label: '建议判为不同商品', type: 'danger' },
  UNCERTAIN: { label: '模型不确定，需人工判断', type: 'warning' }
}

interface AttrDiff {
  key: string
  conflict: boolean
}

function statusMeta(status: string) {
  return reviewStatusMeta[status] ?? { label: '其他状态', type: 'info' as TagType }
}

function decisionMeta(decision: string | null) {
  if (!decision) {
    return { label: '暂无模型建议', type: 'info' as TagType }
  }
  return decisionMetaMap[decision] ?? { label: '暂无模型建议', type: 'info' as TagType }
}

function toPercent(value: number | null | undefined): number {
  if (value === null || value === undefined) {
    return 0
  }
  return Math.min(100, Math.max(0, Math.round(value * 100)))
}

function isEmptyAttrs(attributes: Record<string, unknown> | null | undefined): boolean {
  return Object.keys(attributes ?? {}).length === 0
}

function attributeDiffs(item: ReviewCandidate): AttrDiff[] {
  const sourceAttrs: Record<string, unknown> = item.source?.attributes ?? {}
  const candidateAttrs: Record<string, unknown> = item.candidate?.attributes ?? {}
  const keys = Array.from(new Set([...Object.keys(sourceAttrs), ...Object.keys(candidateAttrs)]))
  return keys.map((key) => {
    const sourceValue = sourceAttrs[key]
    const candidateValue = candidateAttrs[key]
    const left = sourceValue === undefined || sourceValue === null ? '缺失' : String(sourceValue)
    const right = candidateValue === undefined || candidateValue === null ? '缺失' : String(candidateValue)
    return { key, conflict: left !== right }
  })
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const { data } = await api.get<PageResponse<ReviewCandidate>>('/api/review/candidates', {
      params: { status: statusFilter.value, page: page.value, size: size.value }
    })
    candidates.value = data.items
    total.value = data.total
  } catch (e) {
    error.value = apiErrorMessage(e)
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  void load()
}

function handlePageChange(nextPage: number) {
  page.value = nextPage
  void load()
}

async function decide(item: ReviewCandidate, decision: 'SAME_SKU' | 'DIFFERENT' | 'SKIP') {
  let note = ''
  if (decision === 'SAME_SKU') {
    try {
      const result = await ElMessageBox.prompt(
        '确认合并为同一 SKU？如两侧 SKU 编码不一致或缺失，必须填写合并理由。',
        '确认合并',
        {
          confirmButtonText: '确认合并',
          cancelButtonText: '取消',
          inputPlaceholder: '合并理由（SKU 不一致时必填）',
          inputValue: ''
        }
      )
      note = result.value ?? ''
    } catch {
      return
    }
  }

  actionLoadingId.value = item.id
  try {
    await api.post(`/api/review/candidates/${item.id}/decision`, { decision, note })
    ElMessage.success('处理完成')
    await load()
  } catch (e) {
    ElMessage.error(apiErrorMessage(e))
  } finally {
    actionLoadingId.value = null
  }
}

onMounted(() => load())
</script>

<style scoped>
.filter-card {
  margin-bottom: 16px;
}

.filter-card :deep(.el-card__body) {
  padding: 16px 20px;
}

.toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.filter-select {
  width: 170px;
}

.count-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px;
  border-radius: 999px;
  background: var(--app-primary-soft);
  color: var(--app-text-secondary);
  font-size: 12px;
}

.count-badge b {
  color: var(--app-primary);
  font-size: 14px;
}

.review-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.review-card {
  margin: 0;
}

.review-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  padding-bottom: 14px;
  border-bottom: 1px dashed var(--app-border);
}

.review-head-left {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.candidate-no {
  font-size: 15px;
  font-weight: 600;
  color: var(--app-text);
}

.head-meta {
  font-size: 12px;
}

.score-group {
  display: flex;
  align-items: center;
  gap: 20px;
  flex-wrap: wrap;
}

.score-item {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--app-text-muted);
}

.score-bar {
  width: 80px;
}

.score-value {
  font-weight: 600;
  color: var(--app-text);
  font-size: 13px;
  min-width: 44px;
  text-align: right;
}

.compare-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 44px minmax(0, 1fr);
  gap: 16px;
  margin-top: 16px;
  align-items: stretch;
}

.product-panel {
  display: flex;
  flex-direction: column;
  border: 1px solid var(--app-border);
  border-radius: 10px;
  background: #fbfcfe;
  padding: 14px;
  min-width: 0;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 10px;
}

.panel-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--app-text-secondary);
}

.panel-id {
  font-size: 12px;
  color: var(--app-text-muted);
}

.product-image {
  height: 200px;
  border-radius: 8px;
  background: #fff;
  border: 1px solid var(--app-border);
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}

.product-image-inner {
  width: 100%;
  height: 100%;
}

.image-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  color: #c3cbd9;
  font-size: 12px;
}

.image-empty .el-icon {
  font-size: 22px;
}

.product-name {
  margin-top: 12px;
  font-size: 14px;
  font-weight: 600;
  color: var(--app-text);
  line-height: 1.5;
}

.tag-row {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  margin-top: 8px;
}

.attr-list {
  margin: 12px 0 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-height: 24px;
}

.attr-item {
  display: flex;
  align-items: baseline;
  gap: 8px;
  font-size: 12px;
}

.attr-item dt {
  flex: none;
  min-width: 56px;
  color: var(--app-text-muted);
}

.attr-item dd {
  margin: 0;
  color: var(--app-text-secondary);
  word-break: break-all;
}

.attr-empty {
  font-size: 12px;
}

.panel-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-top: auto;
  padding-top: 12px;
  border-top: 1px dashed var(--app-border);
  font-size: 12px;
  color: var(--app-text-muted);
}

.panel-foot b {
  color: var(--app-text);
  font-weight: 600;
}

.vs-cell {
  display: flex;
  align-items: center;
  justify-content: center;
}

.vs-badge {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.5px;
  color: var(--app-primary);
  background: var(--app-primary-soft);
  border: 1px solid #d3e2fb;
}

.judgement {
  margin-top: 16px;
  padding: 14px 16px;
  border-radius: 10px;
  background: #f8fafc;
  border: 1px solid var(--app-border);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.judgement-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 12px;
}

.judgement-label {
  color: var(--app-text-muted);
  min-width: 56px;
}

.fail-alert {
  margin-top: 2px;
}

.actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-top: 16px;
  padding-top: 16px;
  border-top: 1px dashed var(--app-border);
}

.action-buttons {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.action-hint {
  font-size: 12px;
}

@media (max-width: 900px) {
  .compare-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .vs-cell {
    padding: 4px 0;
  }

  .filter-select {
    width: 100%;
  }
}
</style>
