import request from '@/utils/request'
import type { AssignRoleDTO, AssignPermissionDTO, RoleVO, PermissionVO } from '@/types'

export const assignRoles = (data: AssignRoleDTO) => {
  return request<void>({
    url: '/user/rbac/assign-roles',
    method: 'POST',
    data
  })
}

export const assignPermissions = (data: AssignPermissionDTO) => {
  return request<void>({
    url: '/user/rbac/assign-permissions',
    method: 'POST',
    data
  })
}

export const listRolesByUserId = (userId: number) => {
  return request<RoleVO[]>({
    url: `/user/rbac/user/${userId}/roles`,
    method: 'GET'
  })
}

export const listPermissionsByRoleId = (roleId: number) => {
  return request<PermissionVO[]>({
    url: `/user/rbac/role/${roleId}/permissions`,
    method: 'GET'
  })
}

export const listMyPermissions = () => {
  return request<PermissionVO[]>({
    url: '/user/rbac/me/permissions',
    method: 'GET'
  })
}

/**
 * 当前登录用户的角色（个人中心用）
 * GET /user/rbac/me/roles —— 不需要 role:list 权限，普通用户也能读自己的角色
 */
export const listMyRoles = () => {
  return request<RoleVO[]>({
    url: '/user/rbac/me/roles',
    method: 'GET'
  })
}

export const listRoles = () => {
  return request<RoleVO[]>({
    url: '/user/role/list',
    method: 'GET'
  })
}

export const listPermissions = () => {
  return request<PermissionVO[]>({
    url: '/user/permission/list',
    method: 'GET'
  })
}
