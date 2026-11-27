import request from '@/utils/request'
import type { PermissionDTO, PermissionVO } from '@/types'

export const addPermission = (data: PermissionDTO) => {
  return request<void>({
    url: '/user/permission/add',
    method: 'POST',
    data
  })
}

export const updatePermission = (data: PermissionDTO) => {
  return request<void>({
    url: '/user/permission/update',
    method: 'POST',
    data
  })
}

export const deletePermission = (id: number) => {
  return request<void>({
    url: `/user/permission/${id}`,
    method: 'DELETE'
  })
}

export const listPermissions = () => {
  return request<PermissionVO[]>({
    url: '/user/permission/list',
    method: 'GET'
  })
}
