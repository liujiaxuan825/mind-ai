import request from '@/utils/request'
import type { ChatHistoryVO, ChatHistoryListVO } from '@/types'

/**
 * 获取聊天历史记录
 * POST /ai/history
 */
export const getChatHistory = (windowsId: string) => {
  return request<ChatHistoryVO[]>({
    url: '/ai/history',
    method: 'POST',
    params: { windowsId }
  })
}

/**
 * 获取聊天会话列表
 * POST /ai/history/list
 */
export const getChatHistoryList = () => {
  return request<ChatHistoryListVO[]>({
    url: '/ai/history/list',
    method: 'POST'
  })
}

/**
 * 创建新聊天窗口
 * POST /ai/create/newChatWindow/{windowsId}
 */
export const createNewChatWindow = (windowsId: string) => {
  return request<void>({
    url: `/ai/create/newChatWindow/${windowsId}`,
    method: 'POST'
  })
}

/**
 * 删除聊天窗口
 * DELETE /ai/deleteChatWindow/{windowsId}
 */
export const deleteChatWindow = (windowsId: string) => {
  return request<void>({
    url: `/ai/deleteChatWindow/${windowsId}`,
    method: 'DELETE'
  })
}
