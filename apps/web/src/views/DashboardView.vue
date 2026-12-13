<template>
  <div v-loading="loading" class="page-container">
    <div class="page-header">
      <div>
        <h2 class="page-title">管理首页</h2>
        <p class="page-subtitle">
          欢迎回来，{{ auth.user?.displayName ?? '-' }} · 当前角色 {{ auth.user?.roleLabel ?? '-' }}
        </p>
      </div>
      <div class="page-actions">
        <el-button :disabled="loading" @click="load">
          <el-icon><Refresh /></el-icon>
          刷新数据
        </el-button>
      </div>
    </div>

    <el-alert v-if="error" :title="error" type="error" :closable="false" class="mock-banner" />
    <el-alert
      v-else-if="isMockMode"
      type="warning"
      :closable="false"
      class="mock-banner"
      title="当前识别结果来自 mock provider（仅开发/演示用途），不代表真实 VLM 识别精度"
    />

    <div class="stat-grid">
      <el-card shadow="never" class="stat-card stat-card-link" @click="goReview">
        <div class="stat-icon icon-blue">
          <el-icon><Bell /></el-icon>
        </div>
        <div class="stat-body">
          <div class="stat-label">待审核数</div>
          <div class="stat-number">{{ summary?.pendingReview ?? 0 }}</div>
          <div class="stat-hint">低置信 / 识别失败等待人工处理</div>
        </div>
        <el-icon class="stat-arrow"><ArrowRight /></el-icon>
      </el-card>

      <el-card shadow="never" class="stat-card">
        <div class="stat-icon icon-amber">
          <el-icon><Odometer /></el-icon>
        </div>
        <div class="stat-body">
          <div class="stat-label">最近一次任务状态</div>
          <div class="stat-value-row">
            <el-tag v-if="lastBatch" :type="lastStatus.type" effect="light">{{ lastStatus.label }}</el-tag>
            <span v-else class="stat-number stat-number-sm muted">暂无任务</span>
          </div>
          <div class="stat-hint">{{ lastBatch ? lastBatch.batchNo : '可手动触发验证' }}</div>
        </div>
      </el-card>

      <el-card shadow="never" class="stat-card">
        <div class="stat-icon icon-green">
          <el-icon><CircleCheck /></el-icon>
        </div>
        <div class="stat-body">
          <div class="stat-label">本次任务处理成功数</div>
          <div class="stat-number">{{ lastBatch?.autoMergedCount ?? 0 }}</div>
          <div class="stat-hint">累计合并记录 {{ summary?.totalMerged ?? 0 }} 条</div>
        </div>
      </el-card>

      <el-card shadow="never" class="stat-card">
        <div class="stat-icon icon-red">
          <el-icon><WarningFilled /></el-icon>
        </div>
        <div class="stat-body">
          <div class="stat-label">本次任务失败数</div>
          <div class="stat-number">{{ lastBatch?.failedCount ?? 0 }}</div>
          <div class="stat-hint">累计识别失败 {{ summary?.totalFailed ?? 0 }} 条</div>
        </div>
      </el-card>
    </div>

    <el-card shadow="never" class="batch-card">
      <template #header>
        <div class="card-header">
          <div class="card-header-left">
            <span class="card-title">最近一次月度任务</span>
            <el-tag v-if="lastBatch" :type="lastStatus.type" size="small" effect="light">
              {{ lastStatus.label }}
            </el-tag>
            <el-tag v-if="isMockMode" size="small" type="warning" effect="plain">MOCK 结果</el-tag>
          </div>
          <div class="card-header-actions">
            <el-button
              size="small"
              :loading="addingDemo"
              :disabled="!auth.canOperate || isRunning"
              @click="addDemoData"
            >
              <el-icon><Plus /></el-icon>
              添加模拟数据
            </el-button>
            <el-button
              size="small"
              type="warning"
              plain
              :loading="resettingDemo"
              :disabled="auth.user?.role !== 'ADMIN' || isRunning"
              @click="resetDemoData"
            >
              <el-icon><RefreshLeft /></el-icon>
              还原数据
            </el-button>
            <el-button
              type="primary"
              size="small"
              :loading="triggering"
              :disabled="!auth.canOperate"
              @click="triggerBatch"
            >
              <el-icon><Promotion /></el-icon>
              手动触发
            </el-button>
          </div>
        </div>
      </template>

      <el-empty v-if="!lastBatch" description="暂无比对任务，点击右上角“手动触发”开始验证" class="empty-block" />

      <template v-else>
        <div class="batch-meta">
          <span class="meta-item">
            <span class="meta-label">批次号</span>
            <span class="meta-value">{{ lastBatch.batchNo }}</span>
          </span>
          <span class="meta-item">
            <span class="meta-label">触发方式</span>
            <span class="meta-value">{{ triggerTypeMap[lastBatch.triggerType] ?? lastBatch.triggerType }}</span>
          </span>
          <span class="meta-item">
            <span class="meta-label">触发人</span>
            <span class="meta-value">{{ lastBatch.triggeredBy ?? '-' }}</span>
          </span>
          <span class="meta-item">
            <span class="meta-label">开始时间</span>
            <span class="meta-value">{{ formatDateTime(lastBatch.startedAt) }}</span>
          </span>
          <span class="meta-item">
            <span class="meta-label">结束时间</span>
            <span class="meta-value">{{ formatDateTime(lastBatch.finishedAt) }}</span>
          </span>
          <span class="meta-item">
            <span class="meta-label">增量检查点</span>
            <span class="meta-value">{{ lastBatch.checkpointProductId ?? '-' }}</span>
          </span>
        </div>

        <div class="batch-progress">
          <div class="progress-head">
            <span class="progress-title">处理进度</span>
            <span class="muted">
              {{ isRunning
                ? `已扫描 ${lastBatch.scannedCount} / ${lastBatch.totalProducts || '?'}（${runPercent}%），页面每 2.5 秒自动刷新`
                : `已扫描 ${lastBatch.scannedCount} / ${lastBatch.totalProducts || '-'}，已处理 ${processedCount}` }}
            </span>
          </div>
          <el-progress
            :percentage="isRunning ? runPercent : progressPercent"
            :indeterminate="isRunning && !lastBatch.totalProducts"
            :status="progressStatus"
            :stroke-width="8"
            :show-text="false"
          />
          <div v-if="isRunning" class="progress-percent">{{ runPercent }}%</div>
        </div>

        <div class="metric-grid">
          <div class="metric">
            <span class="metric-label">扫描商品</span>
            <span class="metric-value">{{ lastBatch.scannedCount }}</span>
          </div>
          <div class="metric">
            <span class="metric-label">候选对数</span>
            <span class="metric-value">{{ lastBatch.candidateCount }}</span>
          </div>
          <div class="metric">
            <span class="metric-label">自动合并</span>
            <span class="metric-value">{{ lastBatch.autoMergedCount }}</span>
          </div>
          <div class="metric">
            <span class="metric-label">转人工审核</span>
            <span class="metric-value">{{ lastBatch.manualReviewCount }}</span>
          </div>
          <div class="metric">
            <span class="metric-label">失败</span>
            <span class="metric-value">{{ lastBatch.failedCount }}</span>
          </div>
        </div>

        <div class="batch-footer">
          <span class="footer-item">
            模型版本
            <el-tag size="small" effect="plain" class="model-tag">{{ lastBatch.modelVersion ?? '-' }}</el-tag>
          </span>
          <span class="footer-item">
            自动合并阈值
            <b>{{ formatPercent(summary?.confidenceThreshold) }}</b>
          </span>
        </div>
        <p class="muted footer-note">
          阈值由后端 APP_MERGE_CONFIDENCE_THRESHOLD 配置，接入真实模型后需用标注数据重新评估。
        </p>

        <el-alert
          v-if="lastBatch.errorMessage"
          style="margin-top: 12px"
          type="error"
          :closable="false"
          :title="lastBatch.errorMessage"
        />
      </template>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, apiErrorMessage } from '@/api/client'
import { useAuthStore } from '@/store/auth'
import type { Batch, DashboardSummary } from '@/api/types'
import { formatDateTime, formatPercent } from '@/utils/format'
import { batchStatusMap, triggerTypeMap } from '@/utils/status'

const auth = useAuthStore()
const router = useRouter()
const summary = ref<DashboardSummary | null>(null)
const loading = ref(false)
const triggering = ref(false)
const addingDemo = ref(false)
const resettingDemo = ref(false)
const error = ref('')
let timer: number | undefined

const lastBatch = computed<Batch | null>(() => summary.value?.lastBatch ?? null)
const lastStatus = computed(() => batchStatusMap[lastBatch.value?.status ?? ''] ?? { label: '-', type: 'info' as const })
const isMockMode = computed(() => (lastBatch.value?.modelVersion ?? '').toLowerCase().includes('mock'))
const isRunning = computed(() => {
  const status = lastBatch.value?.status
  return status === 'RUNNING' || status === 'PENDING'
})
const processedCount = computed(() => {
  const batch = lastBatch.value
  if (!batch) {
    return 0
  }
  return batch.autoMergedCount + batch.manualReviewCount + batch.failedCount
})
const runPercent = computed(() => {
  const batch = lastBatch.value
  if (!batch) {
    return 0
  }
  if (batch.progressPercent != null) {
    return batch.progressPercent
  }
  if (batch.totalProducts > 0) {
    return Math.min(100, Math.floor((batch.scannedCount / batch.totalProducts) * 100))
  }
  return 0
})
const progressPercent = computed(() => {
  const batch = lastBatch.value
  if (!batch) {
    return 0
  }
  if (isRunning.value) {
    return 0
  }
  if (batch.scannedCount > 0) {
    return Math.min(100, Math.round((processedCount.value / batch.scannedCount) * 100))
  }
  return batch.status === 'SUCCEEDED' || batch.status === 'PARTIAL_FAILED' ? 100 : 0
})
const progressStatus = computed<'success' | 'warning' | 'exception' | undefined>(() => {
  switch (lastBatch.value?.status) {
    case 'SUCCEEDED':
      return 'success'
    case 'PARTIAL_FAILED':
      return 'warning'
    case 'FAILED':
      return 'exception'
    default:
      return undefined
  }
})

function goReview() {
  void router.push('/review')
}

async function load(showSpinner = true) {
  if (showSpinner) {
    loading.value = true
  }
  error.value = ''
  try {
    const { data } = await api.get<DashboardSummary>('/api/dashboard/summary')
    summary.value = data
    if (data.lastBatch && (data.lastBatch.status === 'RUNNING' || data.lastBatch.status === 'PENDING')) {
      startPolling()
    } else {
      stopPolling()
    }
  } catch (e) {
    error.value = apiErrorMessage(e)
  } finally {
    if (showSpinner) {
      loading.value = false
    }
  }
}

function startPolling() {
  if (timer !== undefined) {
    return
  }
  timer = window.setInterval(async () => {
    try {
      const { data } = await api.get<DashboardSummary>('/api/dashboard/summary')
      summary.value = data
      if (!data.lastBatch || (data.lastBatch.status !== 'RUNNING' && data.lastBatch.status !== 'PENDING')) {
        stopPolling()
        ElMessage.success('比对任务已结束')
      }
    } catch {
      stopPolling()
    }
  }, 2500)
}

function stopPolling() {
  if (timer !== undefined) {
    window.clearInterval(timer)
    timer = undefined
  }
}

async function triggerBatch() {
  triggering.value = true
  try {
    const { data } = await api.post<Batch>('/api/batches/trigger')
    ElMessage.success(`已创建比对任务 ${data.batchNo}`)
    await load()
  } catch (e) {
    ElMessage.error(apiErrorMessage(e))
  } finally {
    triggering.value = false
  }
}

async function addDemoData() {
  addingDemo.value = true
  try {
    const { data } = await api.post<{ created: number; autoEligible: number; manualReview: number; message: string }>(
      '/api/demo/similar',
      null,
      { params: { count: 12 }, timeout: 300000 }
    )
    ElMessage.success(data.message)
    await load(false)
  } catch (e) {
    ElMessage.error(apiErrorMessage(e))
  } finally {
    addingDemo.value = false
  }
}

async function resetDemoData() {
  try {
    await ElMessageBox.confirm(
      '将清空所有商品、候选、批次与合并记录，并重建基础演示商品（约 100 条）。该操作不可撤销，确定继续？',
      '还原演示数据',
      { type: 'warning', confirmButtonText: '确认还原', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  resettingDemo.value = true
  try {
    const { data } = await api.post<{ created: number; message: string }>('/api/demo/reset', null, { timeout: 300000 })
    ElMessage.success(data.message)
    await load(false)
  } catch (e) {
    ElMessage.error(apiErrorMessage(e))
  } finally {
    resettingDemo.value = false
  }
}

onMounted(() => load())
onUnmounted(() => stopPolling())
</script>

<style scoped>
.stat-card {
  position: relative;
  display: flex;
  align-items: flex-start;
  gap: 14px;
  transition: box-shadow 0.2s ease, transform 0.2s ease;
}

.stat-card :deep(.el-card__body) {
  display: flex;
  align-items: flex-start;
  gap: 14px;
  width: 100%;
  padding: 18px 20px;
}

.stat-card-link {
  cursor: pointer;
}

.stat-card-link:hover {
  box-shadow: var(--app-shadow-hover);
  transform: translateY(-1px);
}

.stat-icon {
  width: 42px;
  height: 42px;
  flex: none;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 19px;
}

.icon-blue {
  background: #eaf1fd;
  color: #1f6feb;
}

.icon-amber {
  background: #fef4e6;
  color: #dc8a00;
}

.icon-green {
  background: #e7f7ef;
  color: #12a05c;
}

.icon-red {
  background: #fdecec;
  color: #d92d20;
}

.stat-body {
  min-width: 0;
  flex: 1;
}

.stat-label {
  font-size: 13px;
  color: var(--app-text-muted);
}

.stat-number {
  margin-top: 6px;
  font-size: 28px;
  font-weight: 700;
  line-height: 1.2;
  color: var(--app-text);
}

.stat-number-sm {
  font-size: 18px;
  font-weight: 600;
}

.stat-value-row {
  margin-top: 8px;
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 30px;
}

.stat-hint {
  margin-top: 6px;
  font-size: 12px;
  color: var(--app-text-muted);
  line-height: 1.5;
}

.stat-arrow {
  position: absolute;
  right: 16px;
  top: 50%;
  transform: translateY(-50%);
  color: #c3cbd9;
  font-size: 14px;
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.card-header-left {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.card-header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.card-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--app-text);
}

.batch-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 28px;
  padding-bottom: 16px;
  border-bottom: 1px dashed var(--app-border);
}

.meta-item {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}

.meta-label {
  color: var(--app-text-muted);
}

.meta-value {
  color: var(--app-text-secondary);
  font-weight: 500;
}

.batch-progress {
  margin-top: 18px;
}

.progress-percent {
  margin-top: 6px;
  font-size: 18px;
  font-weight: 700;
  color: var(--app-primary);
  font-variant-numeric: tabular-nums;
}

.progress-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 8px;
}

.progress-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--app-text-secondary);
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(140px, 1fr));
  gap: 12px;
  margin-top: 18px;
}

.metric {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 14px 16px;
  border-radius: 10px;
  background: #f8fafc;
  border: 1px solid var(--app-border);
}

.metric-label {
  font-size: 12px;
  color: var(--app-text-muted);
}

.metric-value {
  font-size: 22px;
  font-weight: 700;
  line-height: 1.2;
  color: var(--app-text);
}

.batch-footer {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px 28px;
  margin-top: 18px;
  font-size: 13px;
  color: var(--app-text-muted);
}

.footer-item {
  display: flex;
  align-items: center;
  gap: 8px;
}

.footer-item b {
  color: var(--app-text);
  font-weight: 600;
}

.model-tag {
  font-family: 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, monospace;
  font-size: 11px;
}

.footer-note {
  margin: 8px 0 0;
  line-height: 1.6;
}
</style>
