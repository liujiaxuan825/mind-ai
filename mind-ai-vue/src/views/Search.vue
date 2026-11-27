<template>
  <div class="search-page">
    <section class="search-hero">
      <span class="eyebrow">Discovery engine</span>
      <h1 class="display-title">找到你记得的那句话<span class="accent">.</span></h1>
      <p class="lede">
        在全部文档或指定知识库中检索。结果按文档聚合，标题命中优先，
        每一篇都会展开命中的正文片段。
      </p>

      <div class="search-console">
        <div class="mode-switch">
          <button
            :class="{ active: activeTab === 'global' }"
            @click="switchTab('global')"
          >
            全局
          </button>
          <button
            :class="{ active: activeTab === 'kb' }"
            @click="switchTab('kb')"
          >
            知识库
          </button>
        </div>

        <el-select
          v-if="activeTab === 'kb'"
          v-model="selectedKb"
          class="kb-picker"
          placeholder="选择空间"
          filterable
          clearable
          :teleported="false"
        >
          <el-option
            v-for="kb in knowledgeList"
            :key="kb.id"
            :label="kb.name"
            :value="kb.id"
          />
        </el-select>

        <div class="console-input">
          <el-icon class="search-icon"><Search /></el-icon>
          <input
            ref="searchInput"
            v-model="searchKeyword"
            :placeholder="activeTab === 'global' ? '搜索全部文档…' : '在这个知识库里搜索…'"
            @keyup.enter="handleSearch"
          />
          <button class="search-go" :disabled="loading" @click="handleSearch">
            <el-icon v-if="!loading"><ArrowRight /></el-icon>
            <span v-else class="go-loading"></span>
          </button>
        </div>
      </div>

      <div class="search-quick">
        <span class="quick-label">{{ recentSearches.length ? '最近搜索' : '试试这些' }}</span>
        <button
          v-for="item in (recentSearches.length ? recentSearches : quickKeywords)"
          :key="item"
          class="quick-chip"
          :class="{ recent: recentSearches.length }"
          @click="applyQuick(item)"
        >{{ item }}</button>
        <button
          v-if="recentSearches.length"
          class="quick-chip clear"
          @click="clearRecent"
        >清除记录</button>
      </div>
    </section>

    <section class="results-area" v-loading="loading">
      <div v-if="hasSearched && resultList.length === 0 && !loading" class="search-empty">
        <div class="empty-orbit">
          <el-icon><Search /></el-icon>
          <span class="orbit-dot"></span>
        </div>
        <h3>没有找到匹配的文档</h3>
        <p>换一个更短的关键词，或者切到另一个知识库再试试。</p>
      </div>

      <template v-if="resultList.length > 0">
        <div class="results-head">
          <div class="results-title">
            <span>找到 <strong>{{ total }}</strong> 篇相关文档</span>
            <small v-if="fragmentTotal > 0">命中片段 {{ fragmentTotal }} 个 · 每篇展示最多 3 段</small>
            <small v-else>标题命中，正文中没有重复片段</small>
          </div>
          <div class="results-aside">
            <span>{{ tookMs }} ms</span>
            <span class="aside-dot"></span>
            <span>按相关度排序</span>
          </div>
        </div>

        <div class="hit-list">
          <article
            v-for="(item, index) in resultList"
            :key="item.documentId"
            class="hit-card"
            :style="{ '--delay': `${index * 45}ms` }"
            @click="goToDocument(item)"
          >
            <div class="hit-top">
              <div class="hit-glyph">
                <el-icon><Document /></el-icon>
              </div>
              <div class="hit-copy">
                <h3 v-html="renderTitle(item)"></h3>
                <div class="hit-meta">
                  <button
                    v-if="item.knowledgeName"
                    class="kb-chip"
                    title="打开该知识库并保留关键词高亮"
                    @click.stop="goToKnowledge(item)"
                  >{{ item.knowledgeName }}</button>
                  <span v-if="item.matchedFields?.includes('title')" class="field-chip title">标题命中</span>
                  <span v-if="item.snippetCount > 0" class="field-chip content">正文 {{ item.snippetCount }} 段</span>
                </div>
              </div>
              <div class="hit-score" :title="'相关度只用于排序，不代表条数'">
                <span>{{ formatScore(item.score) }}</span>
                <small>relevance</small>
              </div>
            </div>

            <div class="hit-snippets" v-if="item.contentHighlights && item.contentHighlights.length">
              <p
                v-for="(snippet, snippetIndex) in item.contentHighlights"
                :key="snippetIndex"
                class="hit-snippet"
                v-html="renderSnippet(snippet)"
              ></p>
            </div>
            <p class="hit-preview" v-else-if="item.contentPreview">{{ item.contentPreview }}</p>

            <div class="hit-foot">
              <span class="open-cue">点击打开全文与高亮位置</span>
              <span class="hit-arrow"><el-icon><ArrowRight /></el-icon></span>
            </div>
          </article>
        </div>

        <div class="pagination-wrapper" v-if="total > pageSize">
          <el-pagination
            v-model:current-page="pageNum"
            v-model:page-size="pageSize"
            :total="total"
            layout="prev, pager, next"
            @current-change="handlePageChange"
          />
        </div>
      </template>
    </section>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Search, Document, ArrowRight } from '@element-plus/icons-vue'
import { globalSearch, docSearch } from '@/api/search'
import { pageKnowledge } from '@/api/knowledge'
import type { KnowledgeVO, SearchResultVO } from '@/types'

const router = useRouter()

const activeTab = ref<'global' | 'kb'>('global')
const searchKeyword = ref('')
const selectedKb = ref<string>('')
const knowledgeList = ref<KnowledgeVO[]>([])
const searchInput = ref<HTMLInputElement>()

const loading = ref(false)
const hasSearched = ref(false)
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const fragmentTotal = ref(0)
const tookMs = ref(0)
const resultList = ref<SearchResultVO[]>([])

const quickKeywords = ['异构解析', 'PDF', '验收', '接口', '知识库']
const recentSearches = ref<string[]>([])

const loadKnowledgeList = async () => {
  try {
    const res = await pageKnowledge({ pageNum: 1, pageSize: 100 })
    knowledgeList.value = res.list || []
  } catch (error) {
    console.warn('加载知识库列表失败', error)
  }
}

const loadRecentSearches = () => {
  try {
    const raw = sessionStorage.getItem('mind-search-recent')
    recentSearches.value = raw ? JSON.parse(raw).slice(0, 4) : []
  } catch {
    recentSearches.value = []
  }
}

const rememberSearch = (keyword: string) => {
  const next = [keyword, ...recentSearches.value.filter(item => item !== keyword)].slice(0, 4)
  recentSearches.value = next
  sessionStorage.setItem('mind-search-recent', JSON.stringify(next))
}

const clearRecent = () => {
  recentSearches.value = []
  sessionStorage.removeItem('mind-search-recent')
}

const switchTab = (tab: 'global' | 'kb') => {
  activeTab.value = tab
  hasSearched.value = false
  resultList.value = []
  total.value = 0
  fragmentTotal.value = 0
  pageNum.value = 1
}

const doSearch = async () => {
  const keyword = searchKeyword.value.trim()
  loading.value = true
  hasSearched.value = true
  try {
    const page = { pageNum: pageNum.value, pageSize: pageSize.value }
    const res = activeTab.value === 'global'
      ? await globalSearch({ keyWord: keyword, page })
      : await docSearch({ knowledgeId: selectedKb.value, keyWord: keyword, page })
    resultList.value = res.list || []
    total.value = Number(res.total) || 0
    fragmentTotal.value = Number(res.fragmentTotal) || 0
    tookMs.value = Number(res.tookMs) || 0
  } catch (error: any) {
    console.error('检索失败:', error)
    // 错误提示由 request 拦截器统一处理
    resultList.value = []
    total.value = 0
    fragmentTotal.value = 0
  } finally {
    loading.value = false
  }
}

const handleSearch = () => {
  const keyword = searchKeyword.value.trim()
  if (!keyword) {
    ElMessage.warning('请输入关键词')
    searchInput.value?.focus()
    return
  }
  if (activeTab.value === 'kb' && !selectedKb.value) {
    ElMessage.warning('请先选择知识库')
    return
  }
  pageNum.value = 1
  rememberSearch(keyword)
  doSearch()
}

const applyQuick = (keyword: string) => {
  searchKeyword.value = keyword
  handleSearch()
}

const handlePageChange = () => {
  doSearch()
}

/** 只保留后端注入的高亮标签，其余 HTML 全部转义，避免文档内容里的标签被当成 DOM 执行 */
const renderSnippet = (snippet: string) => {
  if (!snippet) return ''
  return snippet
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/&lt;em class="search-highlight"&gt;/g, '<em class="search-highlight">')
    .replace(/&lt;\/em&gt;/g, '</em>')
}

const renderTitle = (item: SearchResultVO) => {
  const highlighted = item.titleHighlights && item.titleHighlights.length
    ? item.titleHighlights[0]
    : item.documentName
  return renderSnippet(highlighted || '')
}

const formatScore = (score: number) => {
  if (!score) return '0.0'
  return Number(score).toFixed(1)
}

const currentKeyword = () => searchKeyword.value.trim()

/** 点结果卡片：路由带 docId + keyword，Document 页自动打开详情并高亮，不整页刷新 */
const goToDocument = (item: SearchResultVO) => {
  if (!item.knowledgeId) {
    ElMessage.warning('该文档缺少知识库信息，无法跳转')
    return
  }
  router.push({
    name: 'KnowledgeDetail',
    params: { kbId: String(item.knowledgeId) },
    query: {
      docId: String(item.documentId),
      keyword: currentKeyword()
    }
  })
}

/** 点知识库标签：跳到知识库文档列表，保留关键词 */
const goToKnowledge = (item: SearchResultVO) => {
  if (!item.knowledgeId) return
  router.push({
    name: 'KnowledgeDetail',
    params: { kbId: String(item.knowledgeId) },
    query: { keyword: currentKeyword() }
  })
}

onMounted(() => {
  loadKnowledgeList()
  loadRecentSearches()
  searchInput.value?.focus()
})
</script>

<style scoped lang="scss">
.search-page {
  padding-top: 18px;
}

.search-hero {
  padding: 24px 4px 34px;
  max-width: 900px;
  margin: 0 auto;
  text-align: center;


  .eyebrow {
    justify-content: center;

    &::after {
      content: "";
      width: 18px;
      height: 1px;
      background: currentColor;
      opacity: 0.65;
    }
  }

  .display-title {
    margin-top: 12px;
  }

  .lede {
    margin-left: auto;
    margin-right: auto;
    max-width: 620px;
  }

  .search-console {
    position: relative;
    display: flex;
    align-items: center;
    gap: 10px;
    margin: 30px auto 0;
    padding: 8px 8px 8px 10px;
    max-width: 820px;
    border-radius: 20px;
    background: rgba(255, 253, 250, 0.86);
    border: 1px solid rgba(255, 255, 255, 0.8);
    box-shadow: 0 20px 60px rgba(27, 26, 32, 0.09);
    transition: box-shadow 0.25s ease, border-color 0.25s ease;

    &:focus-within {
      border-color: rgba(91, 87, 255, 0.28);
      box-shadow: 0 24px 70px rgba(91, 87, 255, 0.12);
    }

    .mode-switch {
      display: flex;
      padding: 3px;
      border-radius: 12px;
      background: rgba(27, 26, 32, 0.05);
      flex-shrink: 0;

      button {
        height: 32px;
        padding: 0 12px;
        border: none;
        border-radius: 9px;
        background: transparent;
        color: var(--ink-3);
        font-size: 11.5px;
        font-weight: 600;
        cursor: pointer;
        transition: all 0.2s ease;

        &.active {
          background: var(--ink);
          color: #fff;
          box-shadow: 0 6px 14px rgba(27, 26, 32, 0.18);
        }
      }
    }

    .kb-picker {
      width: 150px;
      flex-shrink: 0;

      :deep(.el-select__wrapper) {
        min-height: 38px;
        border-radius: 11px;
        background: rgba(255, 255, 255, 0.55);
        box-shadow: none;
      }
    }

    .console-input {
      flex: 1;
      min-width: 0;
      display: flex;
      align-items: center;
      gap: 10px;
      height: 46px;
      padding: 0 6px 0 10px;

      .search-icon {
        color: var(--ink-3);
        font-size: 17px;
      }

      input {
        flex: 1;
        min-width: 0;
        border: none;
        outline: none;
        background: transparent;
        color: var(--ink);
        font-family: inherit;
        font-size: 15px;

        &::placeholder {
          color: var(--ink-3);
        }
      }

      .search-go {
        width: 40px;
        height: 40px;
        flex-shrink: 0;
        display: grid;
        place-items: center;
        border: none;
        border-radius: 13px;
        background: linear-gradient(135deg, #5b57ff, #8b5cf6);
        color: #fff;
        cursor: pointer;
        box-shadow: 0 10px 24px rgba(91, 87, 255, 0.28);
        transition: transform 0.2s ease;

        &:hover {
          transform: translateX(2px);
        }

        &:disabled {
          opacity: 0.7;
          cursor: wait;
        }

        .go-loading {
          width: 14px;
          height: 14px;
          border: 2px solid rgba(255, 255, 255, 0.35);
          border-top-color: #fff;
          border-radius: 50%;
          animation: spin 0.7s linear infinite;
        }
      }
    }
  }

  .search-quick {
    display: flex;
    align-items: center;
    justify-content: center;
    flex-wrap: wrap;
    gap: 7px;
    margin-top: 18px;

    .quick-label {
      color: var(--ink-3);
      font-size: 10px;
      letter-spacing: 0.06em;
    }

    .quick-chip {
      padding: 5px 10px;
      border: 1px solid var(--line);
      border-radius: 999px;
      background: rgba(255, 255, 255, 0.45);
      color: var(--ink-2);
      font-size: 10.5px;
      cursor: pointer;
      transition: all 0.2s ease;

      &:hover {
        border-color: rgba(91, 87, 255, 0.28);
        color: var(--violet);
        background: rgba(255, 255, 255, 0.85);
      }

      &.recent {
        color: var(--ink-3);
        border-style: dashed;
      }

      &.clear {
        border-color: transparent;
        background: transparent;
        color: var(--ink-3);
        text-decoration: underline;
        text-underline-offset: 3px;
      }
    }
  }
}

.results-area {
  max-width: 1000px;
  margin: 0 auto;
  min-height: 260px;
}

.results-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  padding: 0 4px 16px;

  .results-title {
    display: flex;
    flex-direction: column;
    gap: 4px;
    color: var(--ink-2);
    font-size: 13px;

    strong {
      color: var(--ink);
      font-size: 18px;
      letter-spacing: -0.02em;
    }

    small {
      color: var(--ink-3);
      font-size: 10.5px;
    }
  }

  .results-aside {
    display: flex;
    align-items: center;
    gap: 8px;
    color: var(--ink-3);
    font-size: 10px;

    .aside-dot {
      width: 3px;
      height: 3px;
      border-radius: 50%;
      background: var(--line-strong);
    }
  }
}

.hit-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.hit-card {
  padding: 18px 20px 14px;
  border-radius: 22px;
  border: 1px solid rgba(255, 255, 255, 0.75);
  background: rgba(255, 253, 250, 0.68);
  box-shadow: var(--shadow-sm);
  cursor: pointer;
  transition: all 0.35s cubic-bezier(0.22, 1, 0.36, 1);
  animation: rise-in 0.5s ease both;
  animation-delay: var(--delay);

  &:hover {
    transform: translateY(-4px);
    background: rgba(255, 253, 250, 0.94);
    box-shadow: var(--shadow);
    border-color: rgba(91, 87, 255, 0.16);

    .hit-arrow {
      background: var(--ink);
      color: #fff;
      transform: translateX(3px);
    }

    .open-cue {
      color: var(--violet);
    }
  }

  .hit-top {
    display: flex;
    align-items: flex-start;
    gap: 13px;

    .hit-glyph {
      width: 42px;
      height: 46px;
      flex-shrink: 0;
      display: grid;
      place-items: center;
      border-radius: 13px;
      background: linear-gradient(150deg, rgba(91, 87, 255, 0.14), rgba(154, 107, 255, 0.03));
      color: var(--violet);
      font-size: 19px;
    }

    .hit-copy {
      flex: 1;
      min-width: 0;

      h3 {
        margin: 0;
        color: var(--ink);
        font-size: 17px;
        font-weight: 650;
        line-height: 1.35;
        letter-spacing: -0.02em;
        word-break: break-word;
      }

      .hit-meta {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: 6px;
        margin-top: 8px;

        .kb-chip {
          padding: 3px 8px;
          border: none;
          border-radius: 999px;
          background: rgba(27, 26, 32, 0.06);
          color: var(--ink-2);
          font-size: 9.5px;
          font-weight: 600;
          cursor: pointer;
          transition: all 0.2s ease;

          &:hover {
            background: rgba(91, 87, 255, 0.1);
            color: var(--violet);
          }
        }

        .field-chip {
          padding: 3px 8px;
          border-radius: 999px;
          font-size: 9.5px;
          font-weight: 600;

          &.title {
            background: rgba(233, 162, 59, 0.12);
            color: #98651a;
          }

          &.content {
            background: rgba(47, 191, 160, 0.1);
            color: #168f76;
          }
        }
      }
    }

    .hit-score {
      flex-shrink: 0;
      display: flex;
      flex-direction: column;
      align-items: flex-end;

      span {
        color: var(--ink);
        font-size: 18px;
        font-weight: 700;
        letter-spacing: -0.03em;
      }

      small {
        margin-top: 2px;
        color: var(--ink-3);
        font-size: 8px;
        letter-spacing: 0.1em;
        text-transform: uppercase;
      }
    }
  }

  .hit-snippets {
    margin: 14px 0 0 55px;
    padding: 11px 14px;
    border-radius: 13px;
    background: rgba(27, 26, 32, 0.035);
    border-left: 2px solid rgba(91, 87, 255, 0.35);

    .hit-snippet {
      margin: 0 0 6px;
      color: var(--ink-2);
      font-size: 11.5px;
      line-height: 1.7;
      word-break: break-word;

      &:last-child {
        margin-bottom: 0;
      }
    }
  }

  .hit-preview {
    margin: 12px 0 0 55px;
    color: var(--ink-3);
    font-size: 11.5px;
    line-height: 1.7;
    display: -webkit-box;
    -webkit-line-clamp: 2;
    -webkit-box-orient: vertical;
    overflow: hidden;
  }

  .hit-foot {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin: 12px 0 0 55px;

    .open-cue {
      color: var(--ink-3);
      font-size: 9.5px;
      transition: color 0.2s ease;
    }

    .hit-arrow {
      width: 26px;
      height: 26px;
      display: grid;
      place-items: center;
      border-radius: 9px;
      background: rgba(27, 26, 32, 0.05);
      color: var(--ink-2);
      font-size: 12px;
      transition: all 0.2s ease;
    }
  }

  :deep(.search-highlight) {
    background: linear-gradient(180deg, transparent 58%, rgba(233, 162, 59, 0.38) 58%);
    color: #7a4b0c;
    font-style: normal;
    font-weight: 700;
    padding: 0 1px;
    border-radius: 2px;
  }
}

.search-empty {
  padding: 74px 20px;
  text-align: center;

  .empty-orbit {
    position: relative;
    width: 76px;
    height: 76px;
    margin: 0 auto 20px;
    display: grid;
    place-items: center;
    border: 1px solid rgba(91, 87, 255, 0.16);
    border-radius: 50%;
    color: var(--violet);
    font-size: 24px;

    &::before {
      content: "";
      position: absolute;
      inset: -10px;
      border: 1px dashed rgba(91, 87, 255, 0.16);
      border-radius: 50%;
      animation: spin 14s linear infinite;
    }

    .orbit-dot {
      position: absolute;
      top: -4px;
      right: 13px;
      width: 6px;
      height: 6px;
      border-radius: 50%;
      background: var(--violet);
      box-shadow: 0 0 10px rgba(91, 87, 255, 0.6);
    }
  }

  h3 {
    font-size: 19px;
    letter-spacing: -0.02em;
  }

  p {
    margin-top: 8px;
    color: var(--ink-3);
    font-size: 12.5px;
  }
}

.pagination-wrapper {
  margin-top: 30px;
  display: flex;
  justify-content: center;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

@media (max-width: 760px) {
  .search-console {
    flex-wrap: wrap;

    .console-input {
      order: 3;
      flex-basis: 100%;
    }

    .kb-picker {
      flex: 1;
    }
  }

  .hit-snippets,
  .hit-preview,
  .hit-foot {
    margin-left: 0 !important;
  }

  .results-aside {
    display: none;
  }
}
</style>
