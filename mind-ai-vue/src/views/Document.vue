<template>
  <div class="document-page">
    <!-- 返回 + 知识库上下文 -->
    <button class="back-pill" @click="goBack">
      <el-icon><ArrowLeft /></el-icon>
      <span>知识库</span>
    </button>

    <header class="document-hero">
      <div class="hero-copy">
        <span class="eyebrow">Library / {{ knowledgeName || 'Documents' }}</span>
        <h1 class="display-title">文档<span class="accent">.</span></h1>
        <p class="lede">
          共 {{ total }} 份文档，{{ completedCount }} 份已进入检索索引。
          点击任意文档可以查看解析后的全文。
        </p>

        <div class="keyword-chip" v-if="highlightKeyword">
          <span class="chip-dot"></span>
          检索关键词 · {{ highlightKeyword }}
          <button @click="clearKeyword"><el-icon><Close /></el-icon></button>
        </div>
      </div>

      <div class="hero-actions">
        <div class="doc-insight">
          <span class="insight-num">{{ completedCount }}</span>
          <span class="insight-label">indexed</span>
          <span class="insight-bar">
            <i :style="{ width: indexPercent + '%' }"></i>
          </span>
        </div>
        <el-upload
          :show-file-list="false"
          :before-upload="beforeUpload"
          :http-request="handleUpload"
          :accept="acceptTypes"
          :disabled="uploading"
        >
          <button class="upload-btn" :disabled="uploading">
            <span class="upload-orb"><el-icon><Upload /></el-icon></span>
            {{ uploading ? '正在上传…' : '上传文档' }}
          </button>
        </el-upload>
      </div>
    </header>

    <!-- 筛选条：像内容库，而不是数据表 -->
    <div class="doc-toolbar">
      <label class="doc-search">
        <el-icon><Search /></el-icon>
        <input v-model="docKeyword" placeholder="在当前页搜索文件名或正文…" />
        <kbd>{{ filteredDocuments.length }}/{{ documentList.length }}</kbd>
      </label>

      <div class="status-tabs">
        <button
          v-for="tab in statusTabs"
          :key="tab.key"
          class="status-tab"
          :class="{ active: statusFilter === tab.key }"
          @click="statusFilter = tab.key"
        >
          {{ tab.label }}
          <span>{{ tab.count }}</span>
        </button>
      </div>
    </div>

    <!-- 文档列表 -->
    <div class="doc-list" v-loading="loading">
      <article
        v-for="(row, index) in filteredDocuments"
        :key="row.id"
        class="doc-row"
        :class="[statusGroup(row.status), { parsing: statusGroup(row.status) === 'processing' }]"
        :style="{ '--delay': `${index * 40}ms` }"
        @click="openDetail(row)"
      >
        <div class="doc-glyph">
          <span class="glyph-ext">{{ fileExt(row.name) }}</span>
          <span class="glyph-glow"></span>
        </div>

        <div class="doc-main">
          <div class="doc-line">
            <h3 v-html="highlightText(row.name, highlightKeyword)"></h3>
            <el-tag :type="getStatusType(row.status)" size="small">{{ getStatusText(row.status) }}</el-tag>
          </div>

          <p
            v-if="normalizeStatus(row.status) === DocumentStatus.FAILED"
            class="doc-excerpt error"
          >{{ row.parseErrorMessage || '解析失败，请重新解析或检查文件格式' }}</p>
          <p
            v-else
            class="doc-excerpt"
            v-html="highlightText(row.contentText, highlightKeyword, 180) || '等待解析内容…'"
          ></p>

          <div class="doc-meta">
            <span>{{ fileExt(row.name) }}</span>
            <span v-if="row.pageCount">{{ row.pageCount }} 页</span>
            <span>{{ formatFileSize(row.fileSize) }}</span>
            <span class="meta-status">{{ statusTip(row.status) }}</span>
          </div>
          <div v-if="statusGroup(row.status) === 'processing'" class="parsing-line"></div>
        </div>

        <div class="doc-actions" @click.stop>
          <button class="round-action" title="查看全文" @click="openDetail(row)">
            <el-icon><View /></el-icon>
          </button>
          <button
            class="round-action"
            title="重新解析"
            :disabled="normalizeStatus(row.status) === DocumentStatus.PARSING"
            @click="handleReparse(row)"
          >
            <el-icon><Refresh /></el-icon>
          </button>
          <button class="round-action danger" title="删除" @click="handleDelete(row)">
            <el-icon><Delete /></el-icon>
          </button>
        </div>
      </article>

      <div v-if="!loading && filteredDocuments.length === 0" class="doc-empty">
        <div class="empty-glyph"><el-icon><Document /></el-icon></div>
        <h3>{{ documentList.length === 0 ? '还没有文档' : '没有匹配的文档' }}</h3>
        <p>
          {{ documentList.length === 0
            ? '上传 PDF、Word 或 Markdown，解析完成后就可以被检索。'
            : '试试清空关键词或切换状态筛选。' }}
        </p>
        <button v-if="documentList.length === 0" class="upload-btn" @click="triggerUpload">
          <span class="upload-orb"><el-icon><Upload /></el-icon></span>
          上传第一份文档
        </button>
      </div>
    </div>

    <div class="pagination-wrapper" v-if="total > 0">
      <el-pagination
        v-model:current-page="pageNum"
        v-model:page-size="pageSize"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="prev, pager, next"
        @size-change="fetchData"
        @current-change="fetchData"
      />
    </div>

    <!-- 文档详情抽屉：先读标题与元信息，再进入正文 -->
    <el-drawer
      v-model="detailVisible"
      :with-header="false"
      size="72%"
      :destroy-on-close="true"
      @close="handleDetailClose"
    >
      <div v-loading="detailLoading" class="detail-shell">
        <template v-if="detail">
          <div class="detail-top">
            <button class="detail-close" @click="detailVisible = false">
              <el-icon><Close /></el-icon>
            </button>
            <span class="eyebrow">{{ fileExt(detail.name) }} · {{ knowledgeName || 'Knowledge library' }}</span>
            <h2 v-html="highlightText(detail.name, highlightKeyword)"></h2>
            <div class="detail-pills">
              <span class="pill status" :class="statusGroup(detail.status)">{{ getStatusText(detail.status) }}</span>
              <span class="pill">{{ detail.pageCount || 1 }} 页</span>
              <span class="pill">{{ formatFileSize(detail.fileSize) }}</span>
              <span class="pill">{{ detail.contentText?.length || 0 }} 字符</span>
              <span class="pill highlight" v-if="highlightKeyword">命中「{{ highlightKeyword }}」</span>
            </div>
          </div>

          <el-alert
            v-if="normalizeStatus(detail.status) === DocumentStatus.FAILED"
            type="error"
            :closable="false"
            show-icon
            class="detail-alert"
            :title="detail.parseErrorMessage || '文档解析失败'"
          />
          <el-alert
            v-else-if="normalizeStatus(detail.status) !== DocumentStatus.COMPLETED"
            type="warning"
            :closable="false"
            show-icon
            class="detail-alert"
            title="文档尚未解析完成，正文可能为空或仍在更新"
          />

          <div class="content-head">
            <span>解析全文</span>
            <small v-if="highlightKeyword">关键词已高亮</small>
          </div>

          <div
            v-if="detail.contentText"
            class="doc-content"
            v-html="highlightedContent"
          ></div>
          <div v-else class="content-empty">
            <el-icon><Document /></el-icon>
            <p>暂无解析内容</p>
          </div>
        </template>
        <div v-else-if="!detailLoading" class="content-empty">
          <el-icon><Document /></el-icon>
          <p>文档不存在或已删除</p>
        </div>

        <div class="detail-bottom-actions" v-if="detail">
          <button class="dialog-ghost" @click="detailVisible = false">关闭</button>
          <button class="dialog-primary" @click="handleReparse(detail)">重新解析</button>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted, onUnmounted, computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  ArrowLeft,
  Upload,
  Document,
  Refresh,
  Delete,
  View,
  Search,
  Close
} from '@element-plus/icons-vue'
import { pageSelectDoc, addDocument, deleteDocument, reParseDocument, getDocument } from '@/api/document'
import { listKnowledgeByIds } from '@/api/knowledge'
import { DocumentStatus, type DocumentVO } from '@/types'

const route = useRoute()
const router = useRouter()

// 知识库 id 是 19 位雪花 ID，超出 JS Number 安全整数范围，必须全程按字符串传递
const kbId = ref(String(route.params.kbId))
const knowledgeName = ref('')
const loading = ref(false)
const uploading = ref(false)
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const documentList = ref<DocumentVO[]>([])

const docKeyword = ref('')
const statusFilter = ref<'all' | 'completed' | 'processing' | 'failed'>('all')
const acceptTypes = '.pdf,.doc,.docx,.txt,.md,.xls,.xlsx,.ppt,.pptx'

const formatFileSize = (bytes: number) => {
  if (!bytes) return '0 B'
  const units = ['B', 'KB', 'MB', 'GB']
  const i = Math.floor(Math.log(Number(bytes)) / Math.log(1024))
  return (Number(bytes) / Math.pow(1024, i)).toFixed(i > 0 ? 1 : 0) + ' ' + units[i]
}

const fileExt = (name?: string) => {
  const ext = String(name || '').split('.').pop() || ''
  return ext && ext !== name ? ext.toUpperCase().slice(0, 4) : 'DOC'
}

// ==================== 关键词高亮（检索跳转联动） ====================

const highlightKeyword = ref(String(route.query.keyword || '').trim())

const escapeHtml = (value: string) => value
  .replace(/&/g, '&amp;')
  .replace(/</g, '&lt;')
  .replace(/>/g, '&gt;')
  .replace(/"/g, '&quot;')
  .replace(/'/g, '&#39;')

const escapeRegExp = (value: string) => value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')

const highlightText = (text?: string | null, keyword?: string, limit?: number) => {
  let raw = String(text ?? '')
  if (limit && raw.length > limit) {
    raw = raw.slice(0, limit) + '…'
  }
  const escaped = escapeHtml(raw)
  const kw = String(keyword ?? '').trim()
  if (!kw) return escaped
  const tokens = Array.from(new Set(kw.split(/\s+/).filter(Boolean)))
    .map(token => escapeHtml(token))
    .sort((a, b) => b.length - a.length)
  if (tokens.length === 0) return escaped
  const pattern = tokens.map(escapeRegExp).join('|')
  return escaped.replace(new RegExp(`(${pattern})`, 'gi'), '<mark class="doc-highlight">$1</mark>')
}

// ==================== 状态映射 ====================

const STATUS_BY_NAME: Record<string, string> = {
  PENDING: '0',
  UPLOADED: '1',
  PARSING: '2',
  COMPLETED: '3',
  FAILED: '4'
}

const normalizeStatus = (status: DocumentStatus | string | number): string => {
  const raw = String(status ?? '').trim()
  if (!raw) return ''
  return STATUS_BY_NAME[raw.toUpperCase()] ?? raw
}

const getStatusType = (status: DocumentStatus): any => {
  const map: Record<string, string> = {
    [DocumentStatus.PENDING]: 'info',
    [DocumentStatus.UPLOADED]: 'warning',
    [DocumentStatus.PARSING]: 'warning',
    [DocumentStatus.COMPLETED]: 'success',
    [DocumentStatus.FAILED]: 'danger'
  }
  return map[normalizeStatus(status)] || 'info'
}

const getStatusText = (status: DocumentStatus) => {
  const map: Record<string, string> = {
    [DocumentStatus.PENDING]: '等待上传',
    [DocumentStatus.UPLOADED]: '已上传',
    [DocumentStatus.PARSING]: '解析中',
    [DocumentStatus.COMPLETED]: '解析完成',
    [DocumentStatus.FAILED]: '解析失败'
  }
  return map[normalizeStatus(status)] || '未知状态'
}

const statusGroup = (status: DocumentStatus | string | number) => {
  const code = normalizeStatus(status)
  if (code === DocumentStatus.COMPLETED) return 'completed'
  if (code === DocumentStatus.UPLOADED || code === DocumentStatus.PARSING) return 'processing'
  if (code === DocumentStatus.FAILED) return 'failed'
  return 'other'
}

const statusTip = (status: DocumentStatus) => {
  const group = statusGroup(status)
  if (group === 'completed') return '已写入检索索引'
  if (group === 'processing') return '解析中，页面会自动刷新'
  if (group === 'failed') return '可重新解析'
  return '等待处理'
}

const completedCount = computed(() =>
  documentList.value.filter(item => statusGroup(item.status) === 'completed').length
)
const processingCount = computed(() =>
  documentList.value.filter(item => statusGroup(item.status) === 'processing').length
)
const failedCount = computed(() =>
  documentList.value.filter(item => statusGroup(item.status) === 'failed').length
)

const indexPercent = computed(() => {
  if (!documentList.value.length) return 0
  return Math.round((completedCount.value / documentList.value.length) * 100)
})

const statusTabs = computed(() => [
  { key: 'all' as const, label: '全部', count: documentList.value.length },
  { key: 'completed' as const, label: '已完成', count: completedCount.value },
  { key: 'processing' as const, label: '处理中', count: processingCount.value },
  { key: 'failed' as const, label: '失败', count: failedCount.value }
])

const filteredDocuments = computed(() => {
  const q = docKeyword.value.trim().toLowerCase()
  return documentList.value.filter(row => {
    if (statusFilter.value !== 'all' && statusGroup(row.status) !== statusFilter.value) return false
    if (!q) return true
    return String(row.name || '').toLowerCase().includes(q)
      || String(row.contentText || '').toLowerCase().includes(q)
      || String(row.parseErrorMessage || '').toLowerCase().includes(q)
  })
})

// ==================== 文档详情抽屉 ====================

const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<DocumentVO | null>(null)

const highlightedContent = computed(() => highlightText(detail.value?.contentText, highlightKeyword.value))

const loadDetail = async (docId: string | number) => {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  try {
    const vo = await getDocument(docId)
    detail.value = vo || null
  } catch (error: any) {
    console.error('获取文档详情失败:', error)
    // 错误提示由 request 拦截器统一处理
  } finally {
    detailLoading.value = false
  }
}

const openDetail = (row: DocumentVO) => loadDetail(row.id)

const handleDetailClose = () => {
  detail.value = null
  if (route.query.docId) {
    router.replace({ query: { ...route.query, docId: undefined } })
  }
}

const clearKeyword = () => {
  highlightKeyword.value = ''
  router.replace({ query: { ...route.query, keyword: undefined } })
}

const syncKeywordFromRoute = () => {
  highlightKeyword.value = String(route.query.keyword || '').trim()
}

const openDetailFromRoute = () => {
  const docId = route.query.docId
  if (docId) {
    loadDetail(String(docId))
  }
}

// ==================== 列表与操作 ====================

const goBack = () => {
  router.push('/knowledge')
}

const fetchData = async () => {
  loading.value = true
  try {
    const res = await pageSelectDoc(kbId.value, {
      pageNum: pageNum.value,
      pageSize: pageSize.value
    })
    documentList.value = res.list || []
    total.value = Number(res.total) || 0
  } catch (error) {
    console.error('获取文档列表失败:', error)
  } finally {
    loading.value = false
    syncPolling()
  }
}

// 解析是异步的：列表里只要还有「已上传/解析中」就轮询，最多 10 分钟
const pollTimer = ref<number | null>(null)
const pollTicks = ref(0)
const MAX_POLL_TICKS = 150

const isPendingStatus = (status: DocumentStatus | string | number) => statusGroup(status) === 'processing'

const syncPolling = () => {
  const pending = documentList.value.some(item => isPendingStatus(item.status))
  if (pending && pollTimer.value === null) {
    pollTicks.value = 0
    pollTimer.value = window.setInterval(() => {
      pollTicks.value += 1
      if (pollTicks.value > MAX_POLL_TICKS) {
        stopPolling()
        return
      }
      fetchData()
    }, 4000)
  } else if (!pending && pollTimer.value !== null) {
    stopPolling()
  }
}

const stopPolling = () => {
  if (pollTimer.value !== null) {
    window.clearInterval(pollTimer.value)
    pollTimer.value = null
  }
}

const fetchKnowledgeInfo = async () => {
  try {
    const list = await listKnowledgeByIds([kbId.value])
    if (list && list.length > 0) {
      knowledgeName.value = list[0].name
    }
  } catch (error) {
    console.error('获取知识库信息失败:', error)
  }
}

const triggerUpload = () => {
  const input = document.querySelector('.document-page input[type="file"]') as HTMLInputElement | null
  input?.click()
}

const beforeUpload = (file: File) => {
  const allowedExtensions = ['.pdf', '.doc', '.docx', '.txt', '.md', '.xls', '.xlsx', '.ppt', '.pptx']
  const fileName = file.name.toLowerCase()
  const isValid = allowedExtensions.some(ext => fileName.endsWith(ext))
  if (!isValid) {
    ElMessage.error('不支持的文件格式!')
    return false
  }
  const isLt50M = file.size / 1024 / 1024 < 50
  if (!isLt50M) {
    ElMessage.error('文件大小不能超过 50MB!')
    return false
  }
  return true
}

const handleUpload = async (options: any) => {
  uploading.value = true
  try {
    await addDocument(kbId.value, options.file)
    ElMessage.success('上传成功，正在解析文档...')
    fetchData()
  } catch (error: any) {
    console.error('上传失败:', error)
    // 错误提示由 request 拦截器统一处理
  } finally {
    uploading.value = false
  }
}

const handleReparse = async (row: DocumentVO) => {
  try {
    await ElMessageBox.confirm(`确定要重新解析文档"${row.name}"吗？`, '重新解析', {
      confirmButtonText: '重新解析',
      cancelButtonText: '取消',
      type: 'warning'
    })
    await reParseDocument(row.id)
    ElMessage.success('已提交重新解析请求')
    fetchData()
  } catch {
    // 取消操作
  }
}

const handleDelete = async (row: DocumentVO) => {
  try {
    await ElMessageBox.confirm(`确定要删除文档"${row.name}"吗？删除后不可恢复。`, '删除文档', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning'
    })
    await deleteDocument(row.id)
    ElMessage.success('删除成功')
    fetchData()
  } catch {
    // 取消操作
  }
}

// 路由联动：从检索页跳转 / 同组件内切换知识库时，不整页刷新
watch(() => route.query.keyword, () => syncKeywordFromRoute())
watch(() => route.query.docId, (docId) => {
  if (docId) {
    loadDetail(String(docId))
  }
})
watch(() => route.params.kbId, (newKbId) => {
  if (!newKbId || String(newKbId) === kbId.value) return
  kbId.value = String(newKbId)
  pageNum.value = 1
  if (!route.query.docId) {
    detail.value = null
    detailVisible.value = false
  }
  fetchKnowledgeInfo()
  fetchData()
})

onMounted(() => {
  fetchKnowledgeInfo()
  fetchData()
  openDetailFromRoute()
})

onUnmounted(stopPolling)
</script>

<style scoped lang="scss">
.document-page {
  padding-top: 8px;
}

.back-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 34px;
  padding: 0 13px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.55);
  color: var(--ink-2);
  font-size: 12px;
  cursor: pointer;
  transition: all 0.2s ease;

  &:hover {
    background: #fff;
    border-color: rgba(91, 87, 255, 0.28);
    color: var(--violet);
  }
}

.document-hero {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 30px;
  padding: 18px 4px 30px;

  .hero-copy {
    max-width: 640px;
  }

  .keyword-chip {
    display: inline-flex;
    align-items: center;
    gap: 8px;
    margin-top: 16px;
    padding: 7px 9px 7px 12px;
    border-radius: 999px;
    background: rgba(233, 162, 59, 0.12);
    color: #98651a;
    font-size: 11px;
    font-weight: 600;

    .chip-dot {
      width: 6px;
      height: 6px;
      border-radius: 50%;
      background: var(--amber);
    }

    button {
      width: 22px;
      height: 22px;
      display: grid;
      place-items: center;
      border: none;
      border-radius: 50%;
      background: rgba(255, 255, 255, 0.55);
      color: inherit;
      cursor: pointer;
    }
  }

  .hero-actions {
    display: flex;
    align-items: center;
    gap: 22px;

    .doc-insight {
      display: flex;
      flex-direction: column;
      align-items: flex-end;

      .insight-num {
        font-size: 30px;
        font-weight: 700;
        line-height: 1;
        letter-spacing: -0.04em;
      }

      .insight-label {
        margin: 4px 0 7px;
        color: var(--ink-3);
        font-size: 9px;
        letter-spacing: 0.14em;
        text-transform: uppercase;
      }

      .insight-bar {
        width: 96px;
        height: 4px;
        border-radius: 999px;
        background: rgba(27, 26, 32, 0.08);
        overflow: hidden;

        i {
          display: block;
          height: 100%;
          border-radius: inherit;
          background: linear-gradient(90deg, #5b57ff, #9a6bff);
          transition: width 0.6s ease;
        }
      }
    }

    .upload-btn {
      display: inline-flex;
      align-items: center;
      gap: 10px;
      height: 46px;
      padding: 0 18px 0 8px;
      border: none;
      border-radius: 15px;
      background: var(--ink);
      color: #fff;
      font-size: 13px;
      font-weight: 600;
      cursor: pointer;
      box-shadow: 0 14px 30px rgba(27, 26, 32, 0.2);
      transition: all 0.2s ease;

      &:hover:not(:disabled) {
        transform: translateY(-2px);
        box-shadow: 0 18px 38px rgba(27, 26, 32, 0.28);
      }

      &:disabled {
        opacity: 0.65;
        cursor: wait;
      }

      .upload-orb {
        width: 32px;
        height: 32px;
        display: grid;
        place-items: center;
        border-radius: 10px;
        background: linear-gradient(135deg, #6d5bff, #b06dff);
      }
    }
  }
}

.doc-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  padding: 0 4px 16px;

  .doc-search {
    display: flex;
    align-items: center;
    gap: 9px;
    width: min(340px, 100%);
    height: 40px;
    padding: 0 11px;
    border-radius: 13px;
    border: 1px solid var(--line);
    background: rgba(255, 255, 255, 0.55);
    color: var(--ink-3);
    transition: all 0.2s ease;

    &:focus-within {
      border-color: rgba(91, 87, 255, 0.35);
      background: #fff;
      box-shadow: 0 0 0 4px rgba(91, 87, 255, 0.08);
    }

    input {
      flex: 1;
      border: none;
      outline: none;
      background: transparent;
      color: var(--ink);
      font-family: inherit;
      font-size: 12.5px;

      &::placeholder {
        color: var(--ink-3);
      }
    }

    kbd {
      padding: 2px 5px;
      border-radius: 5px;
      background: rgba(27, 26, 32, 0.06);
      color: var(--ink-3);
      font-family: inherit;
      font-size: 9px;
    }
  }

  .status-tabs {
    display: flex;
    align-items: center;
    gap: 4px;
    padding: 3px;
    border-radius: 12px;
    background: rgba(255, 255, 255, 0.45);
    border: 1px solid var(--line);

    .status-tab {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      height: 32px;
      padding: 0 11px;
      border: none;
      border-radius: 9px;
      background: transparent;
      color: var(--ink-3);
      font-size: 11.5px;
      font-weight: 600;
      cursor: pointer;
      transition: all 0.2s ease;

      span {
        min-width: 16px;
        padding: 1px 4px;
        border-radius: 999px;
        background: rgba(27, 26, 32, 0.06);
        font-size: 9px;
      }

      &:hover {
        color: var(--ink);
      }

      &.active {
        background: var(--ink);
        color: #fff;
        box-shadow: 0 6px 16px rgba(27, 26, 32, 0.16);

        span {
          background: rgba(255, 255, 255, 0.16);
        }
      }
    }
  }
}

.doc-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-height: 220px;
}

.doc-row {
  position: relative;
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 16px 16px 16px 14px;
  border-radius: 20px;
  border: 1px solid rgba(255, 255, 255, 0.72);
  background: rgba(255, 253, 250, 0.64);
  box-shadow: var(--shadow-sm);
  cursor: pointer;
  transition: all 0.32s cubic-bezier(0.22, 1, 0.36, 1);

  animation-delay: var(--delay);
  overflow: hidden;

  &:hover {
    transform: translateY(-3px);
    background: rgba(255, 253, 250, 0.92);
    box-shadow: var(--shadow);
    border-color: rgba(91, 87, 255, 0.16);

    .doc-actions {
      opacity: 1;
      transform: translateX(0);
    }
  }

  &.failed {
    .doc-glyph {
      background: linear-gradient(150deg, rgba(239, 107, 98, 0.18), rgba(255, 122, 102, 0.04));
      color: #d24d44;
    }
  }

  &.processing {
    .doc-glyph {
      background: linear-gradient(150deg, rgba(233, 162, 59, 0.2), rgba(233, 162, 59, 0.04));
      color: #a36a13;
    }
  }

  .doc-glyph {
    position: relative;
    width: 56px;
    height: 64px;
    flex-shrink: 0;
    display: grid;
    place-items: center;
    border-radius: 15px;
    background: linear-gradient(150deg, rgba(91, 87, 255, 0.14), rgba(154, 107, 255, 0.03));
    color: var(--violet);
    overflow: hidden;

    .glyph-ext {
      position: relative;
      z-index: 2;
      font-size: 10px;
      font-weight: 800;
      letter-spacing: 0.08em;
    }

    .glyph-glow {
      position: absolute;
      width: 42px;
      height: 42px;
      right: -16px;
      top: -16px;
      border-radius: 50%;
      background: rgba(255, 255, 255, 0.5);
      filter: blur(10px);
    }
  }

  .doc-main {
    flex: 1;
    min-width: 0;

    .doc-line {
      display: flex;
      align-items: center;
      gap: 9px;

      h3 {
        margin: 0;
        color: var(--ink);
        font-size: 14.5px;
        font-weight: 650;
        letter-spacing: -0.01em;
        white-space: nowrap;
        overflow: hidden;
        text-overflow: ellipsis;
      }
    }

    .doc-excerpt {
      margin: 6px 0 8px;
      color: var(--ink-2);
      font-size: 11.5px;
      line-height: 1.55;
      display: -webkit-box;
      -webkit-line-clamp: 1;
      -webkit-box-orient: vertical;
      overflow: hidden;

      &.error {
        color: #c94b44;
      }
    }

    .doc-meta {
      display: flex;
      align-items: center;
      gap: 10px;
      color: var(--ink-3);
      font-size: 9.5px;
      letter-spacing: 0.03em;

      span {
        position: relative;

        &:not(:last-child)::after {
          content: "";
          position: absolute;
          right: -5px;
          top: 50%;
          width: 2px;
          height: 2px;
          border-radius: 50%;
          background: var(--line-strong);
        }
      }

      .meta-status {
        color: var(--ink-3);
        font-weight: 500;
      }
    }

    .parsing-line {
      position: absolute;
      left: 0;
      right: 0;
      bottom: 0;
      height: 2px;
      overflow: hidden;
      background: rgba(233, 162, 59, 0.12);

      &::after {
        content: "";
        position: absolute;
        inset: 0;
        width: 40%;
        background: linear-gradient(90deg, transparent, var(--amber), transparent);
        animation: parsing-scan 1.8s ease-in-out infinite;
      }
    }
  }

  .doc-actions {
    display: flex;
    gap: 6px;
    flex-shrink: 0;
    opacity: 0;
    transform: translateX(6px);
    transition: all 0.25s ease;

    .round-action {
      width: 34px;
      height: 34px;
      display: grid;
      place-items: center;
      border: 1px solid var(--line);
      border-radius: 11px;
      background: rgba(255, 255, 255, 0.8);
      color: var(--ink-2);
      cursor: pointer;
      transition: all 0.2s ease;

      &:hover:not(:disabled) {
        background: var(--ink);
        color: #fff;
        border-color: var(--ink);
      }

      &:disabled {
        opacity: 0.35;
        cursor: not-allowed;
      }

      &.danger:hover {
        background: rgba(239, 107, 98, 0.1);
        border-color: rgba(239, 107, 98, 0.3);
        color: var(--coral);
      }
    }
  }
}

@keyframes parsing-scan {
  0% {
    transform: translateX(-120%);
  }
  100% {
    transform: translateX(320%);
  }
}

.doc-empty {
  padding: 76px 20px;
  text-align: center;

  .empty-glyph {
    width: 72px;
    height: 72px;
    margin: 0 auto 18px;
    display: grid;
    place-items: center;
    border-radius: 22px;
    background: linear-gradient(135deg, rgba(91, 87, 255, 0.12), rgba(154, 107, 255, 0.03));
    color: var(--violet);
    font-size: 26px;
  }

  h3 {
    font-size: 19px;
    letter-spacing: -0.02em;
  }

  p {
    margin: 8px 0 22px;
    color: var(--ink-3);
    font-size: 12.5px;
  }

  .upload-btn {
    display: inline-flex;
    align-items: center;
    gap: 9px;
    height: 42px;
    padding: 0 16px 0 7px;
    border: none;
    border-radius: 13px;
    background: var(--ink);
    color: #fff;
    font-size: 12px;
    font-weight: 600;
    cursor: pointer;

    .upload-orb {
      width: 28px;
      height: 28px;
      display: grid;
      place-items: center;
      border-radius: 9px;
      background: linear-gradient(135deg, #6d5bff, #b06dff);
    }
  }
}

.pagination-wrapper {
  margin-top: 30px;
  display: flex;
  justify-content: center;
}

/* ---------- 详情抽屉 ---------- */
.detail-shell {
  min-height: 100%;
  padding: 34px 40px 28px;
  display: flex;
  flex-direction: column;
}

.detail-top {
  position: relative;
  padding-bottom: 22px;
  border-bottom: 1px solid var(--line);

  .detail-close {
    position: absolute;
    right: 0;
    top: 0;
    width: 36px;
    height: 36px;
    display: grid;
    place-items: center;
    border: 1px solid var(--line);
    border-radius: 50%;
    background: rgba(255, 255, 255, 0.65);
    color: var(--ink-2);
    cursor: pointer;
    transition: all 0.2s ease;

    &:hover {
      background: var(--ink);
      color: #fff;
    }
  }

  h2 {
    margin: 10px 40px 0 0;
    color: var(--ink);
    font-size: 32px;
    line-height: 1.12;
    letter-spacing: -0.04em;
    word-break: break-word;
  }

  .detail-pills {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    margin-top: 16px;

    .pill {
      padding: 5px 10px;
      border-radius: 999px;
      border: 1px solid var(--line);
      color: var(--ink-2);
      font-size: 10.5px;
      font-weight: 600;
      background: rgba(255, 255, 255, 0.55);

      &.status.completed {
        background: rgba(47, 191, 160, 0.1);
        border-color: rgba(47, 191, 160, 0.2);
        color: #168f76;
      }

      &.status.processing {
        background: rgba(233, 162, 59, 0.1);
        border-color: rgba(233, 162, 59, 0.2);
        color: #98651a;
      }

      &.status.failed {
        background: rgba(239, 107, 98, 0.1);
        border-color: rgba(239, 107, 98, 0.2);
        color: #c94b44;
      }

      &.highlight {
        background: rgba(91, 87, 255, 0.08);
        border-color: rgba(91, 87, 255, 0.16);
        color: var(--violet);
      }
    }
  }
}

.detail-alert {
  margin-top: 18px;
  border-radius: 12px;
}

.content-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 24px 0 10px;
  color: var(--ink);
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.08em;
  text-transform: uppercase;

  small {
    color: var(--amber);
    font-size: 10px;
    letter-spacing: 0;
    text-transform: none;
  }
}

.content-empty {
  flex: 1;
  min-height: 220px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: var(--ink-3);

  .el-icon {
    font-size: 32px;
    opacity: 0.4;
  }

  p {
    font-size: 12px;
  }
}

.detail-bottom-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  padding-top: 22px;
  margin-top: 24px;
  border-top: 1px solid var(--line);

  .dialog-ghost,
  .dialog-primary {
    height: 40px;
    padding: 0 18px;
    border-radius: 12px;
    font-size: 12px;
    font-weight: 600;
    cursor: pointer;
  }

  .dialog-ghost {
    border: 1px solid var(--line);
    background: transparent;
    color: var(--ink-2);
  }

  .dialog-primary {
    border: none;
    background: linear-gradient(135deg, #5b57ff, #8b5cf6);
    color: #fff;
    box-shadow: 0 10px 24px rgba(91, 87, 255, 0.22);
  }
}

@media (max-width: 820px) {
  .document-hero {
    flex-direction: column;
    align-items: flex-start;

    .hero-actions {
      width: 100%;
      justify-content: space-between;
    }
  }

  .doc-toolbar {
    flex-direction: column;
    align-items: flex-start;

    .doc-search {
      width: 100%;
    }
  }

.doc-row {

    .doc-actions {
      opacity: 1;
      transform: none;
    }
  }

  .detail-shell {
    padding: 24px 20px;
  }
}
</style>

<!-- Drawer 默认 teleport 到 body，scoped 样式够不到它的内部正文 -->
<style lang="scss">
.doc-content {
  max-height: calc(100vh - 330px);
  overflow-y: auto;
  padding: 22px 24px;
  background: rgba(255, 255, 255, 0.55);
  border: 1px solid rgba(255, 255, 255, 0.8);
  border-radius: 18px;
  color: var(--ink);
  font-size: 14px;
  line-height: 1.9;
  white-space: pre-wrap;
  word-break: break-word;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.7);
}

.doc-content .doc-highlight {
  background: linear-gradient(180deg, transparent 58%, rgba(233, 162, 59, 0.38) 58%);
  color: #7a4b0c;
  font-style: normal;
  font-weight: 700;
  padding: 0 1px;
  border-radius: 2px;
}
</style>
