import request from '@/utils/request'
import type { RoleDTO, RoleVO } from '@/types'

export const addRole = (data: RoleDTO) => {
  return request<void>({
    url: '/user/role/add',
    method: 'POST',
    data
  })
}

export const updateRole = (data: RoleDTO) => {
  return request<void>({
    url: '/user/role/update',
    method: 'POST',
    data
  })
}

export const deleteRole = (id: number) => {
  return request<void>({
    url: `/user/role/${id}`,
    method: 'DELETE'
  })
}

export const listRoles = () => {
  return request<RoleVO[]>({
    url: '/user/role/list',
    method: 'GET'
  })
}
