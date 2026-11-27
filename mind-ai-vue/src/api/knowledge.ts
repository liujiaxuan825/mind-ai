import request from '@/utils/request'
import type { KnowledgeDTO, KnowledgeVO, PageRequestDTO, PageResultVO } from '@/types'

/**
 * 创建知识库
 * POST /knowledge/add
 */
export const createKnowledge = (data: KnowledgeDTO) => {
  return request<void>({
    url: '/knowledge/add',
    method: 'POST',
    data
  })
}

/**
 * 分页查询知识库
 * POST /knowledge/page
 */
export const pageKnowledge = (data: PageRequestDTO) => {
  return request<PageResultVO<KnowledgeVO>>({
    url: '/knowledge/page',
    method: 'POST',
    data
  })
}

/**
 * 删除知识库
 * DELETE /knowledge/kbId
 */
export const deleteKnowledge = (kbIds: number[]) => {
  return request<void>({
    url: '/knowledge/kbId',
    method: 'DELETE',
    data: kbIds
  })
}

/**
 * 更新知识库
 * POST /knowledge/update
 */
export const updateKnowledge = (data: KnowledgeDTO) => {
  return request<void>({
    url: '/knowledge/update',
    method: 'POST',
    data
  })
}

/**
 * 统计知识库数量
 * GET /knowledge/count
 */
export const countKnowledgeNum = () => {
  return request<number>({
    url: '/knowledge/count',
    method: 'GET'
  })
}

/**
 * 根据ID列表查询知识库（微服务内部调用，前端也可使用）
 * POST /knowledge/list
 */
export const listKnowledgeByIds = (kbIds: (string | number)[]) => {
  return request<KnowledgeVO[]>({
    url: '/knowledge/list',
    method: 'POST',
    data: kbIds
  })
}

