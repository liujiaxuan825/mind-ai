import request from '@/utils/request'
import type { DocumentVO, PageRequestDTO, PageResultVO } from '@/types'

/**
 * 添加文档（上传文件）
 * POST /document/add/{klId}
 */
export const addDocument = (klId: string | number, file: File) => {
  const formData = new FormData()
  formData.append('file', file)
  return request<string>({
    url: `/document/add/${klId}`,
    method: 'POST',
    data: formData,
    headers: {
      'Content-Type': 'multipart/form-data'
    }
  })
}

/**
 * 分页查询指定知识库中的文档
 * POST /document/list/{kbId}
 */
export const pageSelectDoc = (kbId: string | number, page: PageRequestDTO) => {
  return request<PageResultVO<DocumentVO>>({
    url: `/document/list/${kbId}`,
    method: 'POST',
    data: page
  })
}

/**
 * 获取文档详情
 * GET /document/{docId}
 */
export const getDocument = (docId: string | number) => {
  return request<DocumentVO>({
    url: `/document/${docId}`,
    method: 'GET'
  })
}

/**
 * 删除文档
 * DELETE /document/{docId}
 */
export const deleteDocument = (docId: string | number) => {
  return request<void>({
    url: `/document/${docId}`,
    method: 'DELETE'
  })
}

/**
 * 统计文档数量
 * GET /document/count
 */
export const countDocumentNum = () => {
  return request<number>({
    url: '/document/count',
    method: 'GET'
  })
}

/**
 * 重新解析文档
 * POST /document/reparse/{docId}
 */
export const reParseDocument = (docId: string | number) => {
  return request<string>({
    url: `/document/reparse/${docId}`,
    method: 'POST'
  })
}

