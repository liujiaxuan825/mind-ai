// ==================== 通用类型 ====================

/**
 * 统一响应结构
 * 对应后端 com.liu.common.common.Result<T>
 */
export interface Result<T = any> {
  code: number
  message: string
  data: T
  timestamp: number
}

/**
 * 分页请求参数
 * 对应后端 PageRequestDTO
 */
export interface PageRequestDTO {
  pageNum?: number
  pageSize?: number
  sortBy?: string
}

/**
 * 分页响应结果
 * 对应后端 PageResultVO<T>
 */
export interface PageResultVO<T> {
  pageNum: number
  pageSize: number
  total: number
  totalPages: number
  list: T[]
  hasPrevious: boolean
  hasNext: boolean
  isFirst: boolean
  isLast: boolean
}

// ==================== 用户模块类型 ====================

/**
 * 用户状态枚举
 * 对应后端 UserStatus
 */
export enum UserStatus {
  DISABLE = 0,
  ENABLE = 1,
  UNACTIVATED = 2,
  LOCKED = 3
}

/**
 * 用户登录请求
 * 对应后端 UserLoginDTO
 */
export interface UserLoginDTO {
  username: string
  password: string
  isRememberMe?: boolean
}

/**
 * 用户注册请求
 * 对应后端 UserRegisterDTO
 */
export interface UserRegisterDTO {
  username: string
  password: string
  passwordAgain: string
  email?: string
  nickname: string
  phone: string
}

/**
 * 用户登录响应
 * 对应后端 UserLoginVO
 */
export interface UserLoginVO {
  token: string
  tokenType: string
  expiresIn: number
  expiresAt: string
  userInfo: UserVO
  firstLogin: boolean
  loginTime: string
  /**
   * 登录即返回动态菜单，也可通过 getMenus 单独拉取
   */
  menus?: MenuVO[]
}

/**
 * 菜单VO（动态侧边栏）
 * 对应后端 MenuVO
 */
export interface MenuVO {
  id: number
  parentId: number
  menuName: string
  /** 路由路径（el-menu index / 路由跳转） */
  path: string
  component?: string
  /** Element Plus 图标组件名 */
  icon?: string
  /** 1 目录 2 叶子 */
  menuType: 1 | 2
  sortOrder: number
  /** 菜单级权限码（可选） */
  permCode?: string
  /** 目录的子菜单 */
  children?: MenuVO[]
}

/**
 * 用户信息
 * 对应后端 UserVO
 */
export interface UserVO {
  id: number
  username: string
  email: string
  nickname: string
  avatar: string
  phone: string
  status: UserStatus
  lastLoginTime: string
  createTime: string
  roleCodes?: string[]
}

/**
 * 更新头像 DTO
 */
export interface UserAvatarDTO {
  avatarUrl: string
}

// ==================== 角色模块类型 ====================

/**
 * 角色DTO
 * 对应后端 RoleDTO
 */
export interface RoleDTO {
  id?: number
  roleCode: string
  roleName: string
  description?: string
  status?: number
}

/**
 * 角色VO
 * 对应后端 RoleVO
 */
export interface RoleVO {
  id: number
  roleCode: string
  roleName: string
  description: string
  status: number
  createTime: string
}

// ==================== 权限模块类型 ====================

/**
 * 权限DTO
 * 对应后端 PermissionDTO
 */
export interface PermissionDTO {
  id?: number
  permCode: string
  permName: string
  description?: string
  status?: number
}

/**
 * 权限VO
 * 对应后端 PermissionVO
 */
export interface PermissionVO {
  id: number
  permCode: string
  permName: string
  description: string
  status: number
  createTime: string
}

// ==================== RBAC模块类型 ====================

/**
 * 分配角色DTO
 * 对应后端 AssignRoleDTO
 */
export interface AssignRoleDTO {
  userId: number
  roleIds: number[]
}

/**
 * 分配权限DTO
 * 对应后端 AssignPermissionDTO
 */
export interface AssignPermissionDTO {
  roleId: number
  permissionIds: number[]
}

// ==================== AI聊天模块类型 ====================

/**
 * 聊天历史VO
 * 对应后端 ChatHistoryVO
 */
export interface ChatHistoryVO {
  id: number
  memoryId: string
  messageType: string
  content: string
  createTime: string
  createTimeTimestamp: number
}

/**
 * 聊天会话列表VO
 * 对应后端 ChatHistoryListVO
 */
export interface ChatHistoryListVO {
  id: number
  windowsId: string
  userId: number
  content: string
  createTimeTimestamp: number
  updateTimeTimestamp: number
}

// ==================== 知识库模块类型 ====================

/**
 * 知识库DTO
 * 对应后端 KnowledgeDTO
 */
export interface KnowledgeDTO {
  id?: number
  name: string
  description?: string
  coverUrl?: string
  filter?: string
}

/**
 * 知识库VO
 * 对应后端 KnowledgeVO / ComKnowledgeVO
 */
export interface KnowledgeVO {
  id: number
  name: string
  coverUrl: string
  description: string
  filter: string
  documentCount: number
  updatedAt: string
}

// ==================== 文档模块类型 ====================

/**
 * 文档状态枚举
 * 对应后端 DocumentStatus
 */
export enum DocumentStatus {
  PENDING = '0',
  UPLOADED = '1',
  PARSING = '2',
  COMPLETED = '3',
  FAILED = '4'
}

/**
 * 文档VO
 * 对应后端 DocumentVO
 */
export interface DocumentVO {
  id: number
  name: string
  fileSize: number
  status: DocumentStatus
  contentText: string
  pageCount?: number
  parseErrorMessage?: string
}

// ==================== 搜索模块类型 ====================

/**
 * 全局搜索DTO
 * 对应后端 GlobalSearchDTO
 */
export interface GlobalSearchDTO {
  keyWord: string
  page: PageRequestDTO
}

/**
 * 文档搜索DTO
 * 对应后端 DocSearchDTO
 */
export interface DocSearchDTO {
  knowledgeId: string | number
  keyWord: string
  page: PageRequestDTO
}

/**
 * 文档级检索结果 VO（后端 SearchResultVO）
 * 一个文档一条，contentHighlights 里是带 <em class="search-highlight"> 的高亮片段
 */
export interface SearchResultVO {
  documentId: string
  documentName: string
  knowledgeId: string
  knowledgeName: string | null
  /** 相关度得分，只用于排序，不代表条数 */
  score: number
  /** 本次实际返回的高亮片段数（最多 3 段） */
  snippetCount: number
  /** ES 命中的切片数，仅用于诊断，不代表文档数 */
  matchedChunkCount: number
  /** 命中字段：title / content */
  matchedFields: string[]
  titleHighlights: string[] | null
  contentHighlights: string[]
  contentPreview: string | null
}

/**
 * 检索分页结果（后端 SearchPageVO）
 * total 是去重后的文档数；fragmentTotal 是命中的内容切片数，不能当文档数用
 */
export interface SearchPageVO {
  pageNum: number
  pageSize: number
  total: number
  totalPages: number
  list: SearchResultVO[]
  hasPrevious: boolean
  hasNext: boolean
  fragmentTotal: number
  tookMs: number
}

// ==================== 上传模块类型 ====================

/**
 * 上传预检查DTO
 * 对应后端 UploadPreCheckDTO
 */
export interface UploadPreCheckDTO {
  identifier: string
  fileName: string
  totalChunks: number
  totalSize: number
}

/**
 * 分片签名DTO
 * 对应后端 ChunkSignDTO
 */
export interface ChunkSignDTO {
  identifier: string
  partNumber: number
}

/**
 * 合并完成DTO
 * 对应后端 MergeCompleteDTO
 */
export interface MergeCompleteDTO {
  identifier: string
  fileName: string
  totalChunks: number
  totalSize: number
}
