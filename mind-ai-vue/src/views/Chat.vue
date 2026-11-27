<template>
  <div class="chat-shell">
    <aside class="chat-rail">
      <div class="rail-head">
        <div>
          <span class="rail-eyebrow">Conversations</span>
          <h2>对话</h2>
        </div>
        <button class="rail-new" title="新建对话" @click="createNewChat">
          <el-icon><Plus /></el-icon>
        </button>
      </div>

      <div class="chat-list" v-loading="listLoading">
        <button
          v-for="chat in chatList"
          :key="chat.windowsId"
          class="chat-item"
          :class="{ active: currentWindowsId === chat.windowsId }"
          @click="selectChat(chat.windowsId)"
        >
          <span class="chat-item-icon"><el-icon><ChatLineSquare /></el-icon></span>
          <span class="chat-title">{{ chat.content || '新对话' }}</span>
          <span class="chat-delete" @click.stop="handleDeleteChat(chat.windowsId)">
            <el-icon><Delete /></el-icon>
          </span>
        </button>

        <div v-if="!listLoading && chatList.length === 0" class="rail-empty">
          <p>还没有对话</p>
          <small>点击右上角 + 开始</small>
        </div>
      </div>

      <div class="rail-foot">
        <span class="foot-dot"></span>
        {{ chatList.length }} 个对话
      </div>
    </aside>

    <section class="chat-stage">
      <header class="chat-top">
        <div class="top-left">
          <div class="copilot">
            <span class="copilot-orb"><el-icon><Cpu /></el-icon></span>
            <div class="copilot-copy">
              <strong>Mind AI</strong>
              <small>knowledge copilot</small>
            </div>
            <span class="online-pill"><i></i> online</span>
          </div>
          <button class="top-new" @click="createNewChat">
            <el-icon><Plus /></el-icon>
            新对话
          </button>
          <div class="top-context">
            <span class="context-dot"></span>
            基于已解析文档
          </div>
        </div>
      </header>

      <div class="messages-container" ref="messagesRef">
        <div v-if="messages.length === 0 && !loading" class="welcome-section">
          <div class="welcome-orb">
            <span class="orb-core"><el-icon><Cpu /></el-icon></span>
            <span class="orb-ring ring-one"></span>
            <span class="orb-ring ring-two"></span>
          </div>
          <span class="welcome-eyebrow">Ask your knowledge</span>
          <h2>今天想从文档里<br />找到什么？</h2>
          <p>我可以在你的知识库中检索、归纳并给出带出处的回答。</p>

          <div class="prompt-chips">
            <button
              v-for="prompt in prompts"
              :key="prompt"
              class="prompt-chip"
              @click="applyPrompt(prompt)"
            >{{ prompt }}</button>
          </div>
        </div>

        <div
          v-for="(msg, index) in messages"
          :key="index"
          :class="['message-item', msg.messageType === 'USER' ? 'user-message' : 'ai-message']"
        >
          <div class="message-avatar">
            <el-avatar
              :size="36"
              :src="userStore.userInfo?.avatar || undefined"
              fit="cover"
              v-if="msg.messageType === 'USER'"
              class="user-avatar"
            >
              <el-icon v-if="!userStore.userInfo?.avatar"><User /></el-icon>
            </el-avatar>
            <span v-else class="ai-avatar"><el-icon><Cpu /></el-icon></span>
          </div>
          <div class="message-content">
            <div v-if="isThinking(index, msg)" class="message-bubble thinking">
              <span class="dot"></span>
              <span class="dot"></span>
              <span class="dot"></span>
            </div>
            <div v-else class="message-bubble" v-html="renderMessage(msg.content)"></div>
            <div class="message-time">{{ formatTime(msg.createTimeTimestamp) }}</div>
          </div>
        </div>
      </div>

      <footer class="composer">
        <div class="composer-box">
          <el-input
            v-model="inputMessage"
            type="textarea"
            :rows="2"
            placeholder="向你的知识库提问…"
            resize="none"
            @keydown.enter.exact.prevent="sendMessage"
            :disabled="loading"
          />
          <button class="send-btn" :disabled="loading || !inputMessage.trim()" @click="sendMessage">
            <el-icon v-if="!loading"><Promotion /></el-icon>
            <span v-else class="send-loading"></span>
          </button>
        </div>
        <p class="composer-hint">Enter 发送 · Shift + Enter 换行 · 回答基于已解析文档</p>
      </footer>
    </section>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted, nextTick } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Delete, ChatLineSquare, Cpu, Promotion, User } from '@element-plus/icons-vue'
import { getChatHistory, getChatHistoryList, createNewChatWindow, deleteChatWindow } from '@/api/chat'
import { createSSEConnection } from '@/utils/request'
import { useUserStore } from '@/stores/user'
import type { ChatHistoryVO, ChatHistoryListVO } from '@/types'

const userStore = useUserStore()

const messagesRef = ref<HTMLElement>()
const listLoading = ref(false)
const loading = ref(false)
const chatList = ref<ChatHistoryListVO[]>([])
const messages = ref<ChatHistoryVO[]>([])
const currentWindowsId = ref('')
const inputMessage = ref('')

const prompts = [
  '总结这份文档的核心观点',
  '帮我找到关于接口定义的段落',
  '对比两份报告的差异',
  '列出所有验收未通过项'
]

const generateWindowsId = () => {
  return 'win_' + Date.now() + '_' + Math.random().toString(36).substr(2, 9)
}

const scrollToBottom = () => {
  nextTick(() => {
    if (messagesRef.value) {
      messagesRef.value.scrollTop = messagesRef.value.scrollHeight
    }
  })
}

const formatTime = (timestamp: number) => {
  const date = new Date(timestamp)
  return date.toLocaleString('zh-CN', {
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit'
  })
}

const renderMessage = (content: string) => {
  return content.replace(/\n/g, '<br>')
}

const isThinking = (index: number, msg: ChatHistoryVO) => {
  return (
    loading.value &&
    index === messages.value.length - 1 &&
    msg.messageType === 'AI' &&
    !msg.content
  )
}

const applyPrompt = (prompt: string) => {
  inputMessage.value = prompt
  sendMessage()
}

const fetchChatList = async () => {
  listLoading.value = true
  try {
    const list = await getChatHistoryList()
    chatList.value = list
    if (list.length > 0 && !currentWindowsId.value) {
      selectChat(list[0].windowsId)
    } else if (!currentWindowsId.value) {
      createNewChat()
    }
  } catch (error) {
    console.error('获取会话列表失败:', error)
  } finally {
    listLoading.value = false
  }
}

const selectChat = async (windowsId: string) => {
  currentWindowsId.value = windowsId
  try {
    const history = await getChatHistory(windowsId)
    messages.value = history
    scrollToBottom()
  } catch (error) {
    console.error('获取聊天历史失败:', error)
  }
}

const createNewChat = async () => {
  const newId = generateWindowsId()
  try {
    await createNewChatWindow(newId)
    currentWindowsId.value = newId
    messages.value = []
    await fetchChatList()
  } catch (error) {
    console.error('创建新会话失败:', error)
  }
}

const handleDeleteChat = async (windowsId: string) => {
  try {
    await ElMessageBox.confirm('确定要删除这个对话吗？', '删除对话', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning'
    })
    await deleteChatWindow(windowsId)
    ElMessage.success('删除成功')
    if (currentWindowsId.value === windowsId) {
      currentWindowsId.value = ''
      messages.value = []
    }
    await fetchChatList()
  } catch {
    // 取消操作
  }
}

const sendMessage = () => {
  const content = inputMessage.value.trim()
  if (!content || loading.value) return
  if (!currentWindowsId.value) {
    createNewChat()
    return
  }

  const userMsg: ChatHistoryVO = {
    id: Date.now(),
    memoryId: '',
    messageType: 'USER',
    content: content,
    createTime: new Date().toISOString(),
    createTimeTimestamp: Date.now()
  }
  messages.value.push(userMsg)
  inputMessage.value = ''
  loading.value = true
  scrollToBottom()

  const aiMsg = reactive<ChatHistoryVO>({
    id: Date.now() + 1,
    memoryId: '',
    messageType: 'AI',
    content: '',
    createTime: new Date().toISOString(),
    createTimeTimestamp: Date.now()
  })
  messages.value.push(aiMsg)

  createSSEConnection(
    '/ai/chat',
    { windowsId: currentWindowsId.value, ask: content },
    (token) => {
      aiMsg.content += token
      scrollToBottom()
    },
    () => {
      loading.value = false
      fetchChatList()
    },
    (error) => {
      console.error('SSE错误:', error)
      loading.value = false
      const message = error.message || '请求出错，请稍后重试'
      aiMsg.content += `\n\n[${message}]`
      ElMessage.error(message)
    }
  )
}

onMounted(async () => {
  if (userStore.isLoggedIn && !userStore.userInfo) {
    try {
      await userStore.fetchUserInfo()
    } catch {
      // 头像拉取失败时退回昵称首字
    }
  }
  fetchChatList()
})
</script>

<style scoped lang="scss">
.chat-shell {
  display: flex;
  gap: 18px;
  height: calc(100vh - 138px);
  min-height: 540px;
  padding-top: 6px;
}

.chat-rail {
  width: 246px;
  flex-shrink: 0;
  align-self: flex-start;
  height: auto;
  max-height: 100%;
  display: flex;
  flex-direction: column;
  border-radius: 26px;
  border: 1px solid rgba(255, 255, 255, 0.7);
  background: rgba(255, 253, 250, 0.6);
  box-shadow: var(--shadow-sm);
  overflow: hidden;

  .rail-head {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    padding: 22px 18px 14px;

    .rail-eyebrow {
      color: var(--ink-3);
      font-size: 9px;
      font-weight: 700;
      letter-spacing: 0.18em;
      text-transform: uppercase;
    }

    h2 {
      margin-top: 6px;
      font-size: 22px;
      letter-spacing: -0.04em;
    }

    .rail-new {
      width: 34px;
      height: 34px;
      display: grid;
      place-items: center;
      border: none;
      border-radius: 11px;
      background: var(--ink);
      color: #fff;
      cursor: pointer;
      box-shadow: 0 10px 22px rgba(27, 26, 32, 0.18);

      &:hover {
        transform: translateY(-1px);
      }
    }
  }

  .chat-list {
    flex: 0 1 auto;
    min-height: 0;
    display: flex;
    flex-direction: column;
    overflow-y: auto;
    padding: 4px 10px;
    max-height: calc(100vh - 310px);

    .chat-item {
      width: 100%;
      display: flex;
      align-items: center;
      gap: 9px;
      padding: 10px 10px;
      margin-bottom: 4px;
      border: none;
      border-radius: 13px;
      background: transparent;
      color: var(--ink-2);
      cursor: pointer;
      text-align: left;
      transition: all 0.2s ease;

      &:hover {
        background: rgba(27, 26, 32, 0.045);

        .chat-delete {
          opacity: 1;
        }
      }

      &.active {
        background: rgba(91, 87, 255, 0.09);

        .chat-item-icon {
          background: var(--violet);
          color: #fff;
        }

        .chat-title {
          color: var(--ink);
          font-weight: 600;
        }
      }

      .chat-item-icon {
        width: 27px;
        height: 27px;
        display: grid;
        place-items: center;
        border-radius: 9px;
        background: rgba(27, 26, 32, 0.05);
        color: var(--ink-3);
        font-size: 13px;
        flex-shrink: 0;
      }

      .chat-title {
        flex: 1;
        min-width: 0;
        font-size: 11.5px;
        white-space: nowrap;
        overflow: hidden;
        text-overflow: ellipsis;
      }

      .chat-delete {
        flex-shrink: 0;
        color: var(--ink-3);
        opacity: 0;
        font-size: 13px;
        transition: all 0.2s ease;

        &:hover {
          color: var(--coral);
        }
      }
    }

    .rail-empty {
      padding: 40px 14px;
      text-align: center;
      color: var(--ink-3);

      p {
        font-size: 12px;
      }

      small {
        display: block;
        margin-top: 4px;
        font-size: 10px;
      }
    }
  }

  .rail-foot {
    display: flex;
    align-items: center;
    gap: 6px;
    padding: 12px 16px;
    border-top: 1px solid var(--line);
    color: var(--ink-3);
    font-size: 9.5px;

    .foot-dot {
      width: 5px;
      height: 5px;
      border-radius: 50%;
      background: var(--mint);
    }
  }
}

.chat-stage {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  border-radius: 28px;
  border: 1px solid rgba(255, 255, 255, 0.75);
  background: rgba(255, 253, 250, 0.7);
  box-shadow: var(--shadow-sm);
  overflow: hidden;
}

.chat-top {
  display: flex;
  align-items: center;
  justify-content: flex-start;
  gap: 14px;
  padding: 14px 20px;
  border-bottom: 1px solid var(--line);

  .top-left {
    display: flex;
    align-items: center;
    gap: 14px;
    min-width: 0;
    flex-wrap: wrap;
  }

  .top-context {
    display: flex;
    align-items: center;
    gap: 6px;
    color: var(--ink-3);
    font-size: 9.5px;
    white-space: nowrap;

    .context-dot {
      width: 5px;
      height: 5px;
      border-radius: 50%;
      background: var(--mint);
    }
  }

  .copilot {
    display: flex;
    align-items: center;
    gap: 10px;

    .copilot-orb {
      width: 34px;
      height: 34px;
      display: grid;
      place-items: center;
      border-radius: 11px;
      background: linear-gradient(135deg, #5b57ff, #b06dff);
      color: #fff;
      font-size: 16px;
      box-shadow: 0 8px 18px rgba(91, 87, 255, 0.26);
    }

    .copilot-copy {
      display: flex;
      flex-direction: column;

      strong {
        font-size: 13px;
        letter-spacing: -0.01em;
      }

      small {
        margin-top: 1px;
        color: var(--ink-3);
        font-size: 9px;
        letter-spacing: 0.08em;
        text-transform: uppercase;
      }
    }

    .online-pill {
      display: flex;
      align-items: center;
      gap: 5px;
      margin-left: 6px;
      padding: 4px 8px;
      border-radius: 999px;
      background: rgba(47, 191, 160, 0.09);
      color: #168f76;
      font-size: 8.5px;
      font-weight: 700;
      letter-spacing: 0.06em;

      i {
        width: 4px;
        height: 4px;
        border-radius: 50%;
        background: var(--mint);
      }
    }
  }

  .top-new {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    height: 32px;
    padding: 0 11px;
    border: 1px solid var(--line);
    border-radius: 10px;
    background: rgba(255, 255, 255, 0.5);
    color: var(--ink-2);
    font-size: 10.5px;
    font-weight: 600;
    cursor: pointer;

    &:hover {
      background: #fff;
      color: var(--ink);
    }
  }
}

.messages-container {
  flex: 1;
  overflow-y: auto;
  padding: 28px 28px 16px;

  .welcome-section {
    height: 100%;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    text-align: center;

    .welcome-orb {
      position: relative;
      width: 96px;
      height: 96px;
      display: grid;
      place-items: center;
      margin-bottom: 24px;

      .orb-core {
        position: relative;
        z-index: 2;
        width: 62px;
        height: 62px;
        display: grid;
        place-items: center;
        border-radius: 22px;
        background: linear-gradient(135deg, #5b57ff, #a970ff 60%, #ff8f7a);
        color: #fff;
        font-size: 26px;
        box-shadow: 0 18px 50px rgba(91, 87, 255, 0.34);
        animation: soft-float 6s ease-in-out infinite;
      }

      .orb-ring {
        position: absolute;
        border: 1px solid rgba(91, 87, 255, 0.18);
        border-radius: 50%;
      }

      .ring-one {
        inset: 0;
        animation: breathe 5s ease-in-out infinite;
      }

      .ring-two {
        inset: 12px;
        border-style: dashed;
        animation: spin 16s linear infinite;
      }
    }

    .welcome-eyebrow {
      color: var(--ink-3);
      font-size: 9.5px;
      font-weight: 700;
      letter-spacing: 0.18em;
      text-transform: uppercase;
    }

    h2 {
      margin: 12px 0 0;
      color: var(--ink);
      font-size: 36px;
      line-height: 1.08;
      letter-spacing: -0.05em;
    }

    p {
      max-width: 440px;
      margin-top: 14px;
      color: var(--ink-2);
      font-size: 12.5px;
      line-height: 1.7;
    }

    .prompt-chips {
      display: flex;
      flex-wrap: wrap;
      justify-content: center;
      gap: 8px;
      margin-top: 28px;
      max-width: 620px;

      .prompt-chip {
        padding: 8px 12px;
        border: 1px solid var(--line);
        border-radius: 12px;
        background: rgba(255, 255, 255, 0.5);
        color: var(--ink-2);
        font-size: 10.5px;
        cursor: pointer;
        transition: all 0.2s ease;

        &:hover {
          border-color: rgba(91, 87, 255, 0.3);
          color: var(--violet);
          background: rgba(255, 255, 255, 0.9);
          transform: translateY(-2px);
        }
      }
    }
  }

  .message-item {
    display: flex;
    gap: 11px;
    margin-bottom: 22px;
    animation: rise-in 0.35s ease both;

    &.user-message {
      flex-direction: row-reverse;

      .message-content {
        align-items: flex-end;
      }

      .message-bubble {
        background: var(--ink);
        color: #fff;
        border-radius: 18px 18px 4px 18px;
        box-shadow: 0 12px 30px rgba(27, 26, 32, 0.16);
      }

      .message-time {
        text-align: right;
      }
    }

    .message-avatar {
      flex-shrink: 0;

      .user-avatar {
        background: linear-gradient(135deg, #5b57ff, #ff8f7a);
        color: #fff;
        font-size: 13px;
        font-weight: 700;
      }

      .ai-avatar {
        width: 36px;
        height: 36px;
        display: grid;
        place-items: center;
        border-radius: 12px;
        background: linear-gradient(135deg, #5b57ff, #b06dff);
        color: #fff;
        font-size: 17px;
        box-shadow: 0 8px 20px rgba(91, 87, 255, 0.22);
      }
    }

    .message-content {
      display: flex;
      flex-direction: column;
      max-width: min(74%, 720px);

      .message-bubble {
        padding: 12px 16px;
        border-radius: 18px 18px 18px 4px;
        background: rgba(255, 255, 255, 0.62);
        border: 1px solid rgba(255, 255, 255, 0.7);
        color: var(--ink);
        font-size: 13px;
        line-height: 1.75;
        word-break: break-word;
        box-shadow: 0 8px 26px rgba(27, 26, 32, 0.05);

        &.thinking {
          display: flex;
          align-items: center;
          gap: 5px;
          padding: 16px 18px;

          .dot {
            width: 6px;
            height: 6px;
            border-radius: 50%;
            background: var(--violet-2);
            animation: bounce 1.4s infinite ease-in-out both;

            &:nth-child(1) {
              animation-delay: -0.32s;
            }

            &:nth-child(2) {
              animation-delay: -0.16s;
            }
          }
        }
      }

      .message-time {
        margin-top: 5px;
        padding: 0 4px;
        color: var(--ink-3);
        font-size: 9.5px;
      }
    }
  }
}

.composer {
  padding: 12px 20px 14px;
  border-top: 1px solid var(--line);
  background: rgba(255, 253, 250, 0.6);

  .composer-box {
    display: flex;
    align-items: flex-end;
    gap: 10px;
    padding: 7px 7px 7px 12px;
    border-radius: 18px;
    border: 1px solid var(--line);
    background: rgba(255, 255, 255, 0.65);
    transition: all 0.2s ease;

    &:focus-within {
      border-color: rgba(91, 87, 255, 0.35);
      background: #fff;
      box-shadow: 0 0 0 4px rgba(91, 87, 255, 0.08);
    }

    :deep(.el-textarea__inner) {
      min-height: 44px !important;
      max-height: 140px;
      padding: 10px 6px;
      border: none;
      background: transparent;
      box-shadow: none;
      font-family: inherit;
      font-size: 13px;
      color: var(--ink);

      &::placeholder {
        color: var(--ink-3);
      }
    }

    .send-btn {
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
      box-shadow: 0 10px 24px rgba(91, 87, 255, 0.26);
      transition: transform 0.2s ease, opacity 0.2s ease;

      &:hover:not(:disabled) {
        transform: translateY(-1px);
      }

      &:disabled {
        opacity: 0.45;
        cursor: not-allowed;
        box-shadow: none;
      }

      .send-loading {
        width: 14px;
        height: 14px;
        border: 2px solid rgba(255, 255, 255, 0.35);
        border-top-color: #fff;
        border-radius: 50%;
        animation: spin 0.7s linear infinite;
      }
    }
  }

  .composer-hint {
    margin-top: 8px;
    text-align: center;
    color: var(--ink-3);
    font-size: 9px;
    letter-spacing: 0.03em;
  }
}

@keyframes bounce {
  0%, 80%, 100% {
    transform: scale(0);
  }
  40% {
    transform: scale(1);
  }
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

@media (max-width: 900px) {
  .chat-rail {
    display: none;
  }

  .chat-shell {
    height: calc(100vh - 120px);
  }

  .messages-container {
    padding: 20px 16px 12px;
  }

  .chat-top {
    padding: 12px 16px;
  }
}

@media (max-width: 640px) {
  .chat-top .top-context {
    display: none;
  }

  .chat-top .top-left {
    gap: 8px;
  }
}
</style>
