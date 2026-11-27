<template>
  <div class="library-page">
    <!-- 页首：杂志式标题，而不是后台页头 -->
    <header class="library-hero">
      <div class="hero-copy">
        <span class="eyebrow">Knowledge universe</span>
        <h1 class="display-title">知识库<span class="accent">.</span></h1>
        <p class="lede">
          把散落的文档整理成可以被检索、被引用、被对话的知识空间。
          每个知识库都是一条独立的上下文。
        </p>
      </div>

      <div class="hero-aside">
        <div class="mini-stats">
          <div class="stat">
            <strong>{{ knowledgeCount }}</strong>
            <span>个空间</span>
          </div>
          <div class="stat-line"></div>
          <div class="stat">
            <strong>{{ documentCount }}</strong>
            <span>份文档</span>
          </div>
        </div>
        <button class="create-btn" @click="handleAdd">
          <span class="create-icon"><el-icon><Plus /></el-icon></span>
          新建知识库
        </button>
      </div>
    </header>

    <!-- 工具条：轻量筛选，不做成表格筛选器 -->
    <div class="library-toolbar">
      <label class="library-search">
        <el-icon><Search /></el-icon>
        <input v-model="localKeyword" placeholder="在当前页中搜索知识库…" />
        <kbd>filter</kbd>
      </label>
      <div class="toolbar-meta">
        <span>{{ filteredKnowledge.length }} 个空间</span>
        <span class="meta-dot"></span>
        <span>{{ total }} 个已加载</span>
      </div>
    </div>

    <!-- 知识库画廊 -->
    <div v-loading="loading" class="library-grid" v-if="filteredKnowledge.length > 0">
      <article
        v-for="(item, index) in filteredKnowledge"
        :key="item.id"
        class="library-card"
        :style="{ '--hue': cardHue(item), '--delay': `${index * 55}ms` }"
        @click="goToDetail(item.id)"
      >
        <div class="card-visual">
          <el-image v-if="item.coverUrl" :src="item.coverUrl" fit="cover" class="cover-image" />
          <div v-else class="card-art">
            <span class="art-initial">{{ initialOf(item.name) }}</span>
            <span class="art-ring ring-a"></span>
            <span class="art-ring ring-b"></span>
            <span class="art-grid"></span>
          </div>
          <span class="doc-count">{{ item.documentCount || 0 }} docs</span>

          <div class="card-actions" @click.stop>
            <button class="ghost-action" title="更新知识库" @click="handleEdit(item)">
              <el-icon><Edit /></el-icon>
              <span>更新</span>
            </button>
            <button class="ghost-action danger" title="删除知识库" @click="handleDelete(item)">
              <el-icon><Delete /></el-icon>
              <span>删除</span>
            </button>
          </div>
          <span class="visual-glow"></span>
        </div>

        <div class="card-body">
          <div class="card-heading">
            <h3>{{ item.name }}</h3>
            <el-icon class="open-arrow"><ArrowRight /></el-icon>
          </div>
          <p class="card-desc">{{ item.description || '还没有描述，打开后开始整理这份知识。' }}</p>
          <div class="card-foot">
            <span>{{ formatDate(item.updatedAt) }}</span>
            <span class="open-label">打开知识库</span>
          </div>
        </div>
      </article>
    </div>

    <div v-if="!loading && filteredKnowledge.length === 0" class="library-empty">
      <div class="empty-orb"><el-icon><Folder /></el-icon></div>
      <h3>{{ total === 0 ? '还没有知识库' : '没有匹配的知识库' }}</h3>
      <p>{{ total === 0 ? '创建第一个空间，把文档变成可检索的知识。' : '换一个关键词，或者创建新的知识库。' }}</p>
      <button class="create-btn" @click="emptyAction">
        <span class="create-icon"><el-icon><Plus /></el-icon></span>
        {{ total === 0 || !localKeyword ? '创建知识库' : '清除筛选' }}
      </button>
    </div>

    <div class="pagination-wrapper" v-if="total > 0">
      <el-pagination
        v-model:current-page="pageNum"
        v-model:page-size="pageSize"
        :total="total"
        :page-sizes="[6, 12, 24, 48]"
        layout="prev, pager, next"
        @size-change="fetchData"
        @current-change="fetchData"
      />
    </div>

    <!-- 创建/编辑弹窗 -->
    <el-dialog
      v-model="dialogVisible"
      :title="isEdit ? '编辑知识库' : '新建知识库'"
      width="540px"
      class="library-dialog"
      @close="resetForm"
    >
      <p class="dialog-lede">给这个知识空间一个名字，之后可以随时补充文档。</p>
      <el-form
        ref="formRef"
        :model="formData"
        :rules="formRules"
        label-position="top"
        class="library-form"
      >
        <el-form-item label="名称" prop="name">
          <el-input v-model="formData.name" size="large" placeholder="例如：产品手册 / 论文库 / 个人笔记" />
        </el-form-item>
        <el-form-item label="描述" prop="description">
          <el-input
            v-model="formData.description"
            type="textarea"
            :rows="3"
            placeholder="它主要收录什么？适合回答哪类问题？"
          />
        </el-form-item>
        <el-form-item label="封面">
          <el-upload
            class="cover-uploader"
            :show-file-list="false"
            :before-upload="beforeCoverUpload"
            :http-request="handleCoverUpload"
            accept="image/*"
          >
            <div v-if="formData.coverUrl" class="cover-preview-wrap">
              <el-image :src="formData.coverUrl" class="cover-preview" fit="cover" />
              <span class="cover-replace">更换封面</span>
            </div>
            <div v-else class="cover-uploader-empty">
              <el-icon><Plus /></el-icon>
              <span>上传封面</span>
            </div>
          </el-upload>
        </el-form-item>
      </el-form>
      <template #footer>
        <button class="dialog-ghost" @click="dialogVisible = false">取消</button>
        <button class="dialog-primary" :disabled="submitLoading" @click="handleSubmit">
          {{ submitLoading ? '保存中…' : (isEdit ? '保存修改' : '创建空间') }}
        </button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Folder, Edit, Delete, Search, ArrowRight } from '@element-plus/icons-vue'
import { pageKnowledge, createKnowledge, updateKnowledge, deleteKnowledge, countKnowledgeNum } from '@/api/knowledge'
import { countDocumentNum } from '@/api/document'
import { uploadImage } from '@/api/upload'
import type { KnowledgeVO, KnowledgeDTO } from '@/types'

const router = useRouter()

const loading = ref(false)
const submitLoading = ref(false)
const dialogVisible = ref(false)
const isEdit = ref(false)
const formRef = ref<FormInstance>()
const pageNum = ref(1)
const pageSize = ref(12)
const total = ref(0)
const knowledgeCount = ref(0)
const documentCount = ref(0)
const knowledgeList = ref<KnowledgeVO[]>([])
const currentEditId = ref<number | null>(null)
const localKeyword = ref('')

const formData = reactive<KnowledgeDTO>({
  name: '',
  description: '',
  coverUrl: '',
  filter: 'private'
})

const formRules: FormRules = {
  name: [
    { required: true, message: '请输入知识库名称', trigger: 'blur' }
  ]
}

const filteredKnowledge = computed(() => {
  const q = localKeyword.value.trim().toLowerCase()
  if (!q) return knowledgeList.value
  return knowledgeList.value.filter(item =>
    item.name.toLowerCase().includes(q) ||
    (item.description || '').toLowerCase().includes(q)
  )
})

/** 用名称/id 生成稳定的色相，让每个知识库都有独立的封面气质 */
const cardHue = (item: KnowledgeVO) => {
  const seed = [...String(item.name || '')].reduce((sum, ch) => sum + ch.charCodeAt(0), 0)
    + (Number(String(item.id).slice(-4)) || 0)
  return seed % 360
}

const initialOf = (name: string) => (name || 'K').trim().slice(0, 1).toUpperCase()

const formatDate = (dateStr: string) => {
  if (!dateStr) return '刚刚更新'
  const date = new Date(dateStr)
  if (Number.isNaN(date.getTime())) return '刚刚更新'
  return `更新于 ${date.getMonth() + 1}/${date.getDate()}`
}

const fetchData = async () => {
  loading.value = true
  try {
    const res = await pageKnowledge({
      pageNum: pageNum.value,
      pageSize: pageSize.value
    })
    knowledgeList.value = res.list
    total.value = res.total
  } catch (error) {
    console.error('获取知识库列表失败:', error)
  } finally {
    loading.value = false
  }
}

const fetchStats = async () => {
  try {
    const [kbCount, docCount] = await Promise.all([
      countKnowledgeNum(),
      countDocumentNum()
    ])
    knowledgeCount.value = kbCount
    documentCount.value = docCount
  } catch (error) {
    console.error('获取统计数据失败:', error)
  }
}

const goToDetail = (kbId: number | string) => {
  router.push(`/knowledge/${kbId}`)
}

const handleAdd = () => {
  isEdit.value = false
  currentEditId.value = null
  dialogVisible.value = true
}

const emptyAction = () => {
  if (total.value === 0 || !localKeyword.value) {
    handleAdd()
  } else {
    localKeyword.value = ''
  }
}

const handleEdit = (item: KnowledgeVO) => {
  isEdit.value = true
  currentEditId.value = item.id
  formData.id = item.id
  formData.name = item.name
  formData.description = item.description
  formData.coverUrl = item.coverUrl
  dialogVisible.value = true
}

const handleDelete = async (item: KnowledgeVO) => {
  const docCount = item.documentCount || 0
  const message = docCount > 0
    ? `知识库“${item.name}”中有 ${docCount} 份文档。删除知识库会同时清空其中所有文档，且不可恢复。是否确认删除？`
    : `确定要删除知识库“${item.name}”吗？删除后不可恢复。`

  try {
    await ElMessageBox.confirm(message, '删除知识库', {
      confirmButtonText: '确认删除',
      cancelButtonText: '取消',
      type: 'warning',
      distinguishCancelAndClose: true
    })
    await deleteKnowledge([item.id])
    ElMessage.success('删除成功')
    fetchData()
    fetchStats()
  } catch {
    // 取消操作
  }
}

const beforeCoverUpload = (file: File) => {
  const isImage = file.type.startsWith('image/')
  const isLt2M = file.size / 1024 / 1024 < 2
  if (!isImage) {
    ElMessage.error('只能上传图片文件!')
    return false
  }
  if (!isLt2M) {
    ElMessage.error('图片大小不能超过 2MB!')
    return false
  }
  return true
}

const handleCoverUpload = async (options: any) => {
  try {
    const url = await uploadImage(options.file)
    formData.coverUrl = url
    ElMessage.success('封面上传成功')
  } catch (error) {
    console.error('封面上传失败:', error)
    // 错误提示由 request 拦截器统一处理
  }
}

const handleSubmit = async () => {
  if (!formRef.value) return
  await formRef.value.validate(async (valid) => {
    if (valid) {
      submitLoading.value = true
      try {
        if (isEdit.value && currentEditId.value) {
          await updateKnowledge(formData)
          ElMessage.success('更新成功')
        } else {
          await createKnowledge(formData)
          ElMessage.success('创建成功')
        }
        dialogVisible.value = false
        fetchData()
        fetchStats()
      } catch (error) {
        console.error('提交失败:', error)
      } finally {
        submitLoading.value = false
      }
    }
  })
}

const resetForm = () => {
  formData.id = undefined
  formData.name = ''
  formData.description = ''
  formData.coverUrl = ''
  formRef.value?.resetFields()
}

onMounted(() => {
  fetchData()
  fetchStats()
})
</script>

<style scoped lang="scss">
.library-page {
  padding-top: 8px;
}

.library-hero {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 32px;
  padding: 20px 4px 36px;

  .hero-copy {
    max-width: 640px;
  }

  .hero-aside {
    display: flex;
    flex-direction: column;
    align-items: flex-end;
    gap: 22px;
    padding-bottom: 4px;

    .mini-stats {
      display: flex;
      align-items: center;
      gap: 20px;

      .stat {
        display: flex;
        flex-direction: column;
        align-items: flex-end;

        strong {
          font-size: 28px;
          line-height: 1;
          letter-spacing: -0.04em;
          font-weight: 700;
        }

        span {
          margin-top: 5px;
          color: var(--ink-3);
          font-size: 11px;
          letter-spacing: 0.04em;
        }
      }

      .stat-line {
        width: 1px;
        height: 26px;
        background: var(--line-strong);
      }
    }

    .create-btn {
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
      transition: transform 0.2s ease, box-shadow 0.2s ease;

      &:hover {
        transform: translateY(-2px);
        box-shadow: 0 18px 38px rgba(27, 26, 32, 0.28);
      }

      .create-icon {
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

.library-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  padding: 0 4px 20px;

  .library-search {
    display: flex;
    align-items: center;
    gap: 10px;
    width: min(360px, 100%);
    height: 42px;
    padding: 0 12px;
    border-radius: 13px;
    border: 1px solid var(--line);
    background: rgba(255, 255, 255, 0.55);
    color: var(--ink-3);
    transition: all 0.2s ease;

    &:focus-within {
      border-color: rgba(91, 87, 255, 0.35);
      background: rgba(255, 255, 255, 0.88);
      box-shadow: 0 0 0 4px rgba(91, 87, 255, 0.08);
    }

    input {
      flex: 1;
      border: none;
      outline: none;
      background: transparent;
      color: var(--ink);
      font-family: inherit;
      font-size: 13px;

      &::placeholder {
        color: var(--ink-3);
      }
    }

    kbd {
      padding: 2px 6px;
      border-radius: 6px;
      background: rgba(27, 26, 32, 0.06);
      color: var(--ink-3);
      font-family: inherit;
      font-size: 9px;
    }
  }

  .toolbar-meta {
    display: flex;
    align-items: center;
    gap: 8px;
    color: var(--ink-3);
    font-size: 11px;

    .meta-dot {
      width: 3px;
      height: 3px;
      border-radius: 50%;
      background: var(--line-strong);
    }
  }
}

.library-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(300px, 1fr));
  gap: 24px;
  min-height: 260px;
}

.library-card {
  position: relative;
  border-radius: 24px;
  overflow: hidden;
  background: rgba(255, 253, 250, 0.72);
  border: 1px solid rgba(255, 255, 255, 0.7);
  box-shadow: var(--shadow-sm);
  cursor: pointer;
  transition: transform 0.38s cubic-bezier(0.22, 1, 0.36, 1), box-shadow 0.38s ease;

  animation-delay: var(--delay);

  &:hover {
    transform: translateY(-7px);
    box-shadow: var(--shadow);

    .open-arrow {
      transform: translateX(4px);
      color: var(--violet);
    }

    .card-actions {
      opacity: 1;
      transform: translateY(0);
    }

    .visual-glow {
      opacity: 0.9;
    }
  }

  .card-visual {
    position: relative;
    height: 176px;
    overflow: hidden;

    .cover-image {
      width: 100%;
      height: 100%;
      display: block;
      transform: scale(1.02);
      transition: transform 0.6s ease;

      .library-card:hover & {
        transform: scale(1.07);
      }
    }

    .card-art {
      position: relative;
      width: 100%;
      height: 100%;
      display: grid;
      place-items: center;
      background:
        radial-gradient(90% 100% at 12% 0%, hsl(var(--hue) 82% 78% / 0.9), transparent 62%),
        linear-gradient(135deg,
          hsl(var(--hue) 72% 62%),
          hsl(calc(var(--hue) + 38) 82% 68%) 55%,
          hsl(calc(var(--hue) + 80) 85% 74%));

      .art-initial {
        position: relative;
        z-index: 2;
        color: rgba(255, 255, 255, 0.92);
        font-size: 58px;
        font-weight: 700;
        letter-spacing: -0.06em;
        text-shadow: 0 10px 40px rgba(30, 20, 70, 0.24);
      }

      .art-ring {
        position: absolute;
        border: 1px solid rgba(255, 255, 255, 0.28);
        border-radius: 50%;
      }

      .ring-a {
        width: 160px;
        height: 160px;
        left: -30px;
        bottom: -60px;
      }

      .ring-b {
        width: 110px;
        height: 110px;
        right: -20px;
        top: -30px;
      }

      .art-grid {
        position: absolute;
        inset: 0;
        opacity: 0.35;
        background-image:
          linear-gradient(rgba(255, 255, 255, 0.14) 1px, transparent 1px),
          linear-gradient(90deg, rgba(255, 255, 255, 0.14) 1px, transparent 1px);
        background-size: 28px 28px;
        mask-image: radial-gradient(circle at 70% 20%, black, transparent 72%);
      }
    }

    .doc-count {
      position: absolute;
      left: 14px;
      bottom: 14px;
      z-index: 3;
      padding: 5px 9px;
      border-radius: 999px;
      background: rgba(20, 18, 28, 0.34);
      border: 1px solid rgba(255, 255, 255, 0.22);
      color: rgba(255, 255, 255, 0.9);
      font-size: 10px;
      font-weight: 600;
    }

    .card-actions {
      position: absolute;
      top: 12px;
      right: 12px;
      z-index: 4;
      display: flex;
      gap: 7px;
      opacity: 1;
      transform: none;
      transition: all 0.25s ease;

      .ghost-action {
        width: auto;
        height: 30px;
        padding: 0 10px;
        display: inline-flex;
        align-items: center;
        gap: 4px;
        border: 1px solid rgba(255, 255, 255, 0.35);
        border-radius: 9px;
        background: rgba(20, 18, 28, 0.45);
        color: #fff;
        font-size: 10.5px;
        font-weight: 600;
        cursor: pointer;
        backdrop-filter: blur(8px);
        transition: all 0.2s ease;

        .el-icon {
          font-size: 13px;
        }

        &:hover {
          background: rgba(255, 255, 255, 0.95);
          color: var(--ink);
        }

        &.danger:hover {
          color: var(--coral);
        }
      }
    }

    .visual-glow {
      position: absolute;
      inset: auto -20% -60% -20%;
      height: 120px;
      background: radial-gradient(ellipse, rgba(255, 255, 255, 0.55), transparent 70%);
      opacity: 0;
      transition: opacity 0.4s ease;
      pointer-events: none;
    }
  }

  .card-body {
    padding: 16px 18px 17px;

    .card-heading {
      display: flex;
      align-items: center;
      gap: 10px;

      h3 {
        flex: 1;
        margin: 0;
        color: var(--ink);
        font-size: 17px;
        font-weight: 650;
        letter-spacing: -0.02em;
        white-space: nowrap;
        overflow: hidden;
        text-overflow: ellipsis;
      }

      .open-arrow {
        color: var(--ink-3);
        transition: all 0.25s ease;
      }
    }

    .card-desc {
      margin: 8px 0 16px;
      min-height: 38px;
      color: var(--ink-2);
      font-size: 12.5px;
      line-height: 1.6;
      display: -webkit-box;
      -webkit-line-clamp: 2;
      -webkit-box-orient: vertical;
      overflow: hidden;
    }

    .card-foot {
      display: flex;
      justify-content: space-between;
      align-items: center;
      color: var(--ink-3);
      font-size: 10.5px;

      .open-label {
        color: var(--violet);
        font-weight: 650;
        opacity: 0;
        transition: opacity 0.25s ease;

        .library-card:hover & {
          opacity: 1;
        }
      }
    }
  }
}

.library-empty {
  padding: 80px 20px;
  text-align: center;

  .empty-orb {
    width: 74px;
    height: 74px;
    margin: 0 auto 20px;
    display: grid;
    place-items: center;
    border-radius: 24px;
    background: linear-gradient(135deg, rgba(139, 92, 246, 0.16), rgba(91, 87, 255, 0.06));
    color: var(--violet);
    font-size: 28px;
  }

  h3 {
    font-size: 20px;
    letter-spacing: -0.02em;
  }

  p {
    margin: 8px 0 22px;
    color: var(--ink-3);
    font-size: 13px;
  }
}

.pagination-wrapper {
  margin-top: 34px;
  display: flex;
  justify-content: center;
}

/* 弹窗与上传 */
.library-form {
  margin-top: 4px;
}

.dialog-lede {
  margin: -8px 0 18px;
  color: var(--ink-3);
  font-size: 12.5px;
  line-height: 1.6;
}

.dialog-ghost,
.dialog-primary {
  height: 42px;
  padding: 0 20px;
  border-radius: 12px;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}

.dialog-ghost {
  border: 1px solid var(--line);
  background: transparent;
  color: var(--ink-2);

  &:hover {
    background: rgba(27, 26, 32, 0.04);
  }
}

.dialog-primary {
  margin-left: 10px;
  border: none;
  background: linear-gradient(135deg, #5b57ff, #8b5cf6);
  color: #fff;
  box-shadow: 0 10px 24px rgba(91, 87, 255, 0.24);

  &:hover {
    transform: translateY(-1px);
  }
}

.cover-uploader {
  :deep(.el-upload) {
    width: 150px;
    height: 100px;
    border-radius: 14px;
    overflow: hidden;
    cursor: pointer;
  }

  .cover-uploader-empty {
    width: 150px;
    height: 100px;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 6px;
    border: 1px dashed rgba(27, 26, 32, 0.16);
    border-radius: 14px;
    color: var(--ink-3);
    font-size: 11px;
    background: rgba(255, 255, 255, 0.45);
    transition: all 0.2s ease;

    &:hover {
      border-color: rgba(91, 87, 255, 0.45);
      color: var(--violet);
      background: rgba(91, 87, 255, 0.04);
    }

    .el-icon {
      font-size: 20px;
    }
  }

  .cover-preview-wrap {
    position: relative;
    width: 150px;
    height: 100px;
    border-radius: 14px;
    overflow: hidden;

    .cover-preview {
      width: 100%;
      height: 100%;
      object-fit: cover;
    }

    .cover-replace {
      position: absolute;
      inset: auto 0 0;
      padding: 5px;
      text-align: center;
      color: #fff;
      font-size: 10px;
      background: rgba(20, 18, 28, 0.5);
    }
  }
}

@media (max-width: 820px) {
  .library-hero {
    flex-direction: column;
    align-items: flex-start;

    .hero-aside {
      width: 100%;
      flex-direction: row;
      align-items: center;
      justify-content: space-between;
    }
  }

  .library-toolbar {
    flex-direction: column;
    align-items: flex-start;

    .library-search {
      width: 100%;
    }
  }
}
</style>
