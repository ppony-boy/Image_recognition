<template>
  <div class="page-container">
    <div class="page-header">
      <div>
        <h2 class="page-title">商品管理</h2>
        <p class="page-subtitle">维护商品基础信息与主图，已合并商品会标注其指向的主商品</p>
      </div>
    </div>

    <el-card shadow="never" class="toolbar-card">
      <div class="toolbar">
        <el-input
          v-model="keyword"
          placeholder="搜索商品名称 / SKU"
          clearable
          class="search-input"
          @keyup.enter="search"
          @clear="search"
        >
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
        <el-select v-model="statusFilter" placeholder="状态" clearable class="status-select" @change="search">
          <el-option label="全部" value="" />
          <el-option label="正常" value="ACTIVE" />
          <el-option label="已合并" value="MERGED" />
        </el-select>
        <el-button :loading="loading" @click="search">
          <el-icon><Search /></el-icon>
          查询
        </el-button>
        <el-button :loading="loading" class="refresh-btn" @click="load">
          <el-icon><Refresh /></el-icon>
        </el-button>
        <span class="toolbar-divider" />
        <span class="muted">共 <b class="text-strong">{{ total }}</b> 个商品</span>
        <div class="toolbar-right">
          <el-button type="primary" :disabled="!auth.canOperate" @click="openCreateDialog">
            <el-icon><Plus /></el-icon>
            新建商品
          </el-button>
        </div>
      </div>
    </el-card>

    <el-alert v-if="error" :title="error" type="error" :closable="false" class="mock-banner table-alert" />

    <el-card shadow="never" class="table-card">
      <el-table v-loading="loading" :data="products" row-key="id">
        <el-table-column label="主图" width="92">
          <template #default="{ row }">
            <el-image
              v-if="row.imageUrl"
              :src="row.imageUrl"
              :preview-src-list="[row.imageUrl]"
              preview-teleported
              fit="cover"
              class="thumb"
            />
            <div v-else class="thumb thumb-empty">
              <el-icon><Picture /></el-icon>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="商品信息" min-width="240">
          <template #default="{ row }">
            <div class="name-cell">
              <span class="product-name">{{ row.name }}</span>
              <span class="product-sku">SKU {{ row.skuCode || '缺失' }}</span>
              <span class="product-barcode">条码 {{ row.barcode || '缺失' }}</span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="分类" width="110">
          <template #default="{ row }">
            <span v-if="row.category">{{ row.category }}</span>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>

        <el-table-column label="属性" min-width="200">
          <template #default="{ row }">
            <div v-if="attrTags(row.attributes).length" class="attr-tags">
              <el-tag
                v-for="tag in attrTags(row.attributes).slice(0, 2)"
                :key="tag"
                size="small"
                effect="plain"
                class="attr-tag"
              >
                {{ tag }}
              </el-tag>
              <el-tag v-if="attrTags(row.attributes).length > 2" size="small" type="info" effect="plain" class="attr-tag">
                +{{ attrTags(row.attributes).length - 2 }}
              </el-tag>
            </div>
            <span v-else class="muted">无属性</span>
          </template>
        </el-table-column>

        <el-table-column label="总库存" width="120">
          <template #default="{ row }">
            <div class="stock-cell">
              <span class="stock-value">{{ row.totalStock }}</span>
              <span class="muted">{{ row.stocks?.length ?? 0 }} 个仓</span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="状态" width="104">
          <template #default="{ row }">
            <el-tag :type="productStatusMap[row.status]?.type ?? 'info'" effect="light">
              {{ productStatusMap[row.status]?.label ?? row.status }}
            </el-tag>
          </template>
        </el-table-column>

        <el-table-column label="主商品" width="110">
          <template #default="{ row }">
            <span v-if="row.canonicalProductId" class="link-text">主商品 #{{ row.canonicalProductId }}</span>
            <span v-else class="muted">自身</span>
          </template>
        </el-table-column>

        <el-table-column label="创建时间" width="170">
          <template #default="{ row }">
            <span class="muted">{{ formatDateTime(row.createdAt) }}</span>
          </template>
        </el-table-column>

        <template #empty>
          <el-empty description="暂无商品数据" :image-size="96" class="empty-block" />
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

    <el-dialog v-model="dialogVisible" title="新建商品" width="620px" :close-on-click-modal="false">
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <p class="form-section">基础信息</p>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="商品名称" prop="name">
              <el-input v-model="form.name" maxlength="200" placeholder="例如：无线蓝牙耳机 Pro" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="SKU / 编码" prop="skuCode">
              <el-input v-model="form.skuCode" maxlength="100" placeholder="例如：SKU-EAR-001（每条记录唯一）" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="商品条码" prop="barcode">
              <el-input v-model="form.barcode" maxlength="64" placeholder="例如：6901234567890（同一实物共用）" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="分类">
              <el-input v-model="form.category" maxlength="100" placeholder="例如：音频" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="商品属性">
              <el-input
                v-model="form.attributes"
                type="textarea"
                :rows="3"
                placeholder='JSON 对象，例如 {"color":"黑色","capacity":"500mAh"}'
              />
              <span class="field-hint">需为标准 JSON 对象，用于后续属性比对</span>
            </el-form-item>
          </el-col>
        </el-row>

        <p class="form-section">库存</p>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="仓库编码">
              <el-input v-model="form.warehouseCode" placeholder="默认 WH-SH" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="初始库存">
              <el-input-number v-model="form.stockQuantity" :min="0" :max="1000000" style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>

        <p class="form-section">主图</p>
        <el-form-item label="商品主图">
          <div class="upload-block">
            <el-upload
              ref="uploadRef"
              :auto-upload="false"
              :limit="1"
              accept="image/png,image/jpeg,image/webp"
              list-type="picture-card"
              :on-change="onFileChange"
              :on-remove="onFileRemove"
            >
              <span class="upload-trigger">
                <el-icon><Plus /></el-icon>
                上传
              </span>
            </el-upload>
            <div class="upload-tip">
              <span class="muted">支持 JPEG / PNG / WEBP，单张不超过 5MB</span>
              <span class="muted">主图用于重复识别比对，建议使用白底商品图</span>
            </div>
          </div>
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submit">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, type FormInstance, type FormRules, type UploadFile, type UploadInstance } from 'element-plus'
import { api, apiErrorMessage } from '@/api/client'
import { useAuthStore } from '@/store/auth'
import type { PageResponse, Product } from '@/api/types'
import { formatDateTime } from '@/utils/format'
import { productStatusMap } from '@/utils/status'

const auth = useAuthStore()

const products = ref<Product[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const keyword = ref('')
const statusFilter = ref('')
const loading = ref(false)
const error = ref('')

const dialogVisible = ref(false)
const submitting = ref(false)
const formRef = ref<FormInstance>()
const uploadRef = ref<UploadInstance>()
const selectedFile = ref<File | null>(null)

const form = reactive({
  name: '',
  skuCode: '',
  barcode: '',
  category: '',
  attributes: '',
  warehouseCode: 'WH-SH',
  stockQuantity: 0
})

const rules: FormRules = {
  name: [{ required: true, message: '请输入商品名称', trigger: 'blur' }],
  skuCode: [{ required: true, message: '请输入 SKU / 业务编码', trigger: 'blur' }],
  barcode: [{ required: true, message: '请输入商品条码（用于判定同一 SKU）', trigger: 'blur' }]
}

function attrTags(attributes: Record<string, unknown> | null | undefined): string[] {
  return Object.entries(attributes ?? {}).map(([key, value]) => `${key}：${String(value)}`)
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const params: Record<string, string | number> = { page: page.value, size: size.value }
    if (keyword.value.trim()) {
      params.keyword = keyword.value.trim()
    }
    if (statusFilter.value) {
      params.status = statusFilter.value
    }
    const { data } = await api.get<PageResponse<Product>>('/api/products', { params })
    products.value = data.items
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

function openCreateDialog() {
  dialogVisible.value = true
  selectedFile.value = null
  uploadRef.value?.clearFiles()
  form.name = ''
  form.skuCode = ''
  form.barcode = ''
  form.category = ''
  form.attributes = ''
  form.warehouseCode = 'WH-SH'
  form.stockQuantity = 0
}

function onFileChange(file: UploadFile) {
  selectedFile.value = file.raw ?? null
}

function onFileRemove() {
  selectedFile.value = null
}

async function submit() {
  if (!formRef.value) {
    return
  }
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  if (form.attributes.trim()) {
    try {
      const parsed = JSON.parse(form.attributes)
      if (typeof parsed !== 'object' || parsed === null || Array.isArray(parsed)) {
        throw new Error('not object')
      }
    } catch {
      ElMessage.error('商品属性必须是 JSON 对象，例如 {"color":"黑色"}')
      return
    }
  }

  const payload = new FormData()
  payload.append('name', form.name.trim())
  if (form.skuCode.trim()) {
    payload.append('skuCode', form.skuCode.trim())
  }
  if (form.barcode.trim()) {
    payload.append('barcode', form.barcode.trim())
  }
  if (form.category.trim()) {
    payload.append('category', form.category.trim())
  }
  if (form.attributes.trim()) {
    payload.append('attributes', form.attributes.trim())
  }
  if (form.warehouseCode.trim()) {
    payload.append('warehouseCode', form.warehouseCode.trim())
  }
  payload.append('stockQuantity', String(form.stockQuantity))
  if (selectedFile.value) {
    payload.append('image', selectedFile.value)
  }

  submitting.value = true
  try {
    await api.post('/api/products', payload)
    ElMessage.success('商品创建成功')
    dialogVisible.value = false
    page.value = 1
    await load()
  } catch (e) {
    ElMessage.error(apiErrorMessage(e))
  } finally {
    submitting.value = false
  }
}

onMounted(() => load())
</script>

<style scoped>
.toolbar-card {
  margin-bottom: 16px;
}

.toolbar-card :deep(.el-card__body) {
  padding: 16px 20px;
}

.toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.search-input {
  width: 260px;
}

.status-select {
  width: 140px;
}

.refresh-btn {
  padding-left: 10px;
  padding-right: 10px;
}

.toolbar-divider {
  width: 1px;
  height: 18px;
  background: var(--app-border-strong);
}

.toolbar-right {
  margin-left: auto;
}

.table-alert {
  margin-bottom: 16px;
}

.table-card :deep(.el-card__body) {
  padding: 8px 20px 20px;
}

.thumb {
  width: 60px;
  height: 60px;
  border-radius: 10px;
  border: 1px solid var(--app-border);
  background: #f8fafc;
  display: block;
}

.thumb :deep(img) {
  border-radius: 10px;
}

.thumb-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  color: #c3cbd9;
  font-size: 18px;
}

.name-cell {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.product-name {
  font-weight: 600;
  color: var(--app-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.product-sku {
  font-size: 12px;
  color: var(--app-text-muted);
  font-family: 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, monospace;
}

.product-barcode {
  font-size: 12px;
  color: var(--app-text-muted);
  font-family: 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, monospace;
}

.attr-tags {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.attr-tag {
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.stock-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.stock-value {
  font-weight: 600;
  color: var(--app-text);
}

.form-section {
  margin: 4px 0 14px;
  padding-bottom: 8px;
  font-size: 13px;
  font-weight: 600;
  color: var(--app-text-secondary);
  border-bottom: 1px solid var(--app-border);
}

.form-section:not(:first-child) {
  margin-top: 8px;
}

.field-hint {
  display: block;
  margin-top: 4px;
  font-size: 12px;
  color: var(--app-text-muted);
  line-height: 1.5;
}

.upload-block {
  display: flex;
  gap: 16px;
  align-items: flex-start;
  flex-wrap: wrap;
}

.upload-trigger {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  color: var(--app-text-muted);
}

.upload-tip {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding-top: 6px;
}

@media (max-width: 900px) {
  .search-input,
  .status-select {
    width: 100%;
  }

  .toolbar-right {
    margin-left: 0;
    width: 100%;
  }
}
</style>
