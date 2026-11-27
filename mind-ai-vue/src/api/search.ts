import request from '@/utils/request'
import type {
  GlobalSearchDTO,
  DocSearchDTO,
  SearchPageVO
} from '@/types'

/**
 * 全局检索：当前用户全部文档
 * POST /search/global/data
 */
export const globalSearch = (data: GlobalSearchDTO) => {
  return request<SearchPageVO>({
    url: '/search/global/data',
    method: 'POST',
    data
  })
}

/**
 * 指定知识库检索
 * POST /search/document/data
 */
export const docSearch = (data: DocSearchDTO) => {
  return request<SearchPageVO>({
    url: '/search/document/data',
    method: 'POST',
    data
  })
}
