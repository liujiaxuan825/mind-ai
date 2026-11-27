import request from '@/utils/request'
import type { UploadPreCheckDTO, ChunkSignDTO, MergeCompleteDTO } from '@/types'

/**
 * 普通文件上传
 * POST /upload/file
 */
export const uploadFile = (file: File) => {
  const formData = new FormData()
  formData.append('file', file)
  return request<string>({
    url: '/upload/file',
    method: 'POST',
    data: formData,
    headers: {
      'Content-Type': 'multipart/form-data'
    }
  })
}

/**
 * 图片上传
 * POST /upload/image
 */
export const uploadImage = (file: File) => {
  const formData = new FormData()
  formData.append('file', file)
  return request<string>({
    url: '/upload/image',
    method: 'POST',
    data: formData,
    headers: {
      'Content-Type': 'multipart/form-data'
    }
  })
}

/**
 * 大文件分片上传-预检查
 * POST /upload/check
 */
export const uploadPreCheck = (data: UploadPreCheckDTO) => {
  return request<any>({
    url: '/upload/check',
    method: 'POST',
    data
  })
}

/**
 * 大文件分片上传-获取分片签名
 * POST /upload/chunkSign
 */
export const getChunkUploadSign = (data: ChunkSignDTO) => {
  return request<any>({
    url: '/upload/chunkSign',
    method: 'POST',
    data
  })
}

/**
 * 大文件分片上传-合并完成
 * POST /upload/mergeComplete
 */
export const mergeComplete = (data: MergeCompleteDTO) => {
  return request<any>({
    url: '/upload/mergeComplete',
    method: 'POST',
    data
  })
}
