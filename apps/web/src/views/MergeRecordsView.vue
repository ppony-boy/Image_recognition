<template>
  <div class="page-container">
    <div class="page-header">
      <div>
        <h2 class="page-title">合并记录</h2>
        <p class="page-subtitle">记录每一次合并的主商品、被合并商品与库存归并结果</p>
      </div>
      <div class="page-actions">
        <el-button :loading="loading" @click="load">
          <el-icon><Refresh /></el-icon>
          刷新
        </el-button>
      </div>
    </div>

    <el-alert v-if="error" :title="error" type="error" :closable="false" class="mock-banner" />
    <el-alert
      v-if="hasMockRecord"
      type="warning"
      :closable="false"
      class="mock-banner"
      title="部分合并记录由 mock 识别结果触发（仅开发/演示用途）"
    />

    <div class="overview-grid">
      <el-card shadow="never" class="overview-card">
        <div class="overview-icon">
          <el-icon><Connection /></el-icon>
        </div>
        <div class="overview-body">
          <div class="overview-label">累计合并次数</div>
          <div class="overview-value">{{ total }}</div>
          <div class="overview-hint">共 {{ total }} 条合并记录</div>
        </div>
      </el-card>

      <el-card shadow="never" class="overview-card">
        <div class="overview-icon overview-icon-amber">
          <el-icon><Clock /></el-icon>
        </div>
        <div class="overview-body">
          <div class="overview-label">最近合并时间</div>
          <div class="overview-value overview-value-sm">{{ latestTime }}</div>
          <div class="overview-hint">按合并时间倒序展示</div>
        </div>
      </el-card>
    </div>

    <el-card shadow="never" class="table-card">
      <el-table v-loading="loading" :data="records" row-key="id">
        <el-table-column type="expand">
          <template #default="{ row }">
            <div class="expand-block">
              <el-descriptions :column="3" size="small" border>
                <el-descriptions-item label="库存归并总数">{{ row.totalStockMoved }}</el-descriptions-item>
                <el-descriptions-item label="合并时间">{{ formatDateTime(row.createdAt) }}</el-descriptions-item>
                <el-descriptions-item label="来源批次">{{ row.batchId ?? '-' }}</el-descriptions-item>
                <el-descriptions-item label="模型">
                  {{ row.provider ?? '-' }} / {{ row.modelVersion ?? '-' }}
                </el-descriptions-item>
                <el-descriptions-item label="触发来源">
                  {{ triggerSourceMap[row.triggerSource] ?? row.triggerSource }}
                </el-descriptions-item>
                <el-descriptions-item label="备注">{{ row.note || '-' }}</el-descriptions-item>
              </el-descriptions>

              <div class="stock-detail-title">库存前后变化明细</div>
              <el-table :data="row.stockSummary" size="small" class="stock-detail-table">
                <el-table-column prop="warehouseCode" label="仓库" width="140" />
                <el-table-column prop="moved" label="归并数量" width="120" />
                <el-table-column prop="masterBefore" label="主商品归并前" width="140" />
                <el-table-column prop="masterAfter" label="主商品归并后" width="140" />
                <template #empty>
                  <span class="muted">本次合并不涉及库存变更</span>
                </template>
              </el-table>

              <p class="muted expand-note">
                被合并商品未物理删除，保留原记录与原图，状态标记为已合并并指向主商品。
              </p>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="主商品" min-width="220">
          <template #default="{ row }">
            <div class="product-cell">
              <el-image
                v-if="row.master?.imageUrl"
                :src="row.master.imageUrl"
                :preview-src-list="[row.master.imageUrl]"
                preview-teleported
                fit="cover"
                class="cell-thumb"
              />
              <div v-else class="cell-thumb cell-thumb-empty">
                <el-icon><Picture /></el-icon>
              </div>
              <div class="cell-text">
                <div class="cell-name">
                  {{ row.master?.name ?? '-' }}
                  <span class="cell-id">#{{ row.masterProductId }}</span>
                </div>
                <div class="cell-sub">SKU {{ row.master?.skuCode || '缺失' }} · 库存 {{ row.master?.totalStock ?? 0 }}</div>
              </div>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="被合并商品" min-width="220">
          <template #default="{ row }">
            <div class="product-cell">
              <el-image
                v-if="row.merged?.imageUrl"
                :src="row.merged.imageUrl"
                :preview-src-list="[row.merged.imageUrl]"
                preview-teleported
                fit="cover"
                class="cell-thumb"
              />
              <div v-else class="cell-thumb cell-thumb-empty">
                <el-icon><Picture /></el-icon>
              </div>
              <div class="cell-text">
                <div class="cell-name">
                  {{ row.merged?.name ?? '-' }}
                  <span class="cell-id">#{{ row.mergedProductId }}</span>
                </div>
                <div class="cell-sub">SKU {{ row.merged?.skuCode || '缺失' }}</div>
              </div>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="库存变更" min-width="170">
          <template #default="{ row }">
            <div v-if="row.stockSummary.length === 0" class="muted">无库存变更</div>
            <div v-else class="stock-tags">
              <el-tag v-for="s in row.stockSummary" :key="s.warehouseCode" size="small" effect="plain" type="success">
                {{ s.warehouseCode }} +{{ s.moved }}
              </el-tag>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="触发来源" width="150">
          <template #default="{ row }">
            <div class="source-cell">
              <span>{{ triggerSourceMap[row.triggerSource] ?? row.triggerSource }}</span>
              <el-tag v-if="row.mock" size="small" type="warning" effect="plain">MOCK</el-tag>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="操作者" width="150">
          <template #default="{ row }">
            <span v-if="row.operator">{{ row.operator }}</span>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>

        <el-table-column label="时间" width="170">
          <template #default="{ row }">
            <span class="muted">{{ formatDateTime(row.createdAt) }}</span>
          </template>
        </el-table-column>

        <template #empty>
          <el-empty description="暂无合并记录" :image-size="96" class="empty-block" />
        </template>
      </el-table>

      <el-pagination
        v-if="total > 0"
        layout="prev, pager, next, total"
        :current-page="page"
        :page-size="size"
        :total="total"
        @current-change="handlePageChange"
      />
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { api, apiErrorMessage } from '@/api/client'
import type { MergeRecord, PageResponse } from '@/api/types'
import { formatDateTime } from '@/utils/format'
import { triggerSourceMap } from '@/utils/status'

const records = ref<MergeRecord[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const loading = ref(false)
const error = ref('')

const hasMockRecord = computed(() => records.value.some((record) => record.mock))
const latestTime = computed(() => formatDateTime(records.value[0]?.createdAt))

async function load() {
  loading.value = true
  error.value = ''
  try {
    const { data } = await api.get<PageResponse<MergeRecord>>('/api/merge-records', {
      params: { page: page.value, size: size.value }
    })
    records.value = data.items
    total.value = data.total
  } catch (e) {
    error.value = apiErrorMessage(e)
  } finally {
    loading.value = false
  }
}

function handlePageChange(nextPage: number) {
  page.value = nextPage
  void load()
}

onMounted(() => load())
</script>

<style scoped>
.overview-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(260px, 1fr));
  gap: 16px;
  margin-bottom: 16px;
}

.overview-card :deep(.el-card__body) {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 18px 20px;
}

.overview-icon {
  width: 42px;
  height: 42px;
  flex: none;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 19px;
  color: #1f6feb;
  background: #eaf1fd;
}

.overview-icon-amber {
  color: #dc8a00;
  background: #fef4e6;
}

.overview-body {
  min-width: 0;
}

.overview-label {
  font-size: 13px;
  color: var(--app-text-muted);
}

.overview-value {
  margin-top: 4px;
  font-size: 26px;
  font-weight: 700;
  line-height: 1.2;
  color: var(--app-text);
}

.overview-value-sm {
  font-size: 17px;
  font-weight: 600;
}

.overview-hint {
  margin-top: 4px;
  font-size: 12px;
  color: var(--app-text-muted);
}

.table-card :deep(.el-card__body) {
  padding: 8px 20px 20px;
}

.product-cell {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.cell-thumb {
  width: 44px;
  height: 44px;
  flex: none;
  border-radius: 8px;
  border: 1px solid var(--app-border);
  background: #f8fafc;
}

.cell-thumb-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  color: #c3cbd9;
}

.cell-text {
  min-width: 0;
}

.cell-name {
  font-weight: 600;
  color: var(--app-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cell-id {
  margin-left: 4px;
  font-size: 12px;
  font-weight: 500;
  color: var(--app-text-muted);
}

.cell-sub {
  margin-top: 2px;
  font-size: 12px;
  color: var(--app-text-muted);
}

.stock-tags {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.source-cell {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.expand-block {
  padding: 12px 20px 16px 48px;
  background: #fbfcfe;
}

.stock-detail-title {
  margin: 16px 0 8px;
  font-size: 13px;
  font-weight: 600;
  color: var(--app-text-secondary);
}

.stock-detail-table {
  border-radius: 8px;
  overflow: hidden;
}

.expand-note {
  margin: 10px 0 0;
  font-size: 12px;
}

@media (max-width: 900px) {
  .expand-block {
    padding: 12px 12px 16px;
  }
}
</style>
