-- ============================================================
-- RBAC 初始化脚本（PostgreSQL）
-- 适用：mind_ai 库
-- 特性：可重复执行（ON CONFLICT DO NOTHING），已有数据不会被覆盖
-- 说明：ADMIN/USER 的角色编码、菜单 path、权限编码与代码中的注解保持一致
-- ============================================================

-- ---------------- 表结构（库中已存在时自动跳过） ----------------
CREATE TABLE IF NOT EXISTS mind_menu (
    id          BIGINT       NOT NULL,
    parent_id   BIGINT       DEFAULT 0,
    menu_name   VARCHAR(64)  NOT NULL,
    path        VARCHAR(128),
    component   VARCHAR(128),
    icon        VARCHAR(64),
    menu_type   SMALLINT     DEFAULT 2,
    sort_order  INTEGER      DEFAULT 0,
    perm_code   VARCHAR(64),
    status      SMALLINT     DEFAULT 1,
    visible     SMALLINT     DEFAULT 1,
    create_time TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS mind_role (
    id          BIGINT       NOT NULL,
    role_code   VARCHAR(64)  NOT NULL,
    role_name   VARCHAR(64)  NOT NULL,
    description VARCHAR(255),
    status      SMALLINT     DEFAULT 1,
    create_time TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_role_code UNIQUE (role_code)
);

CREATE TABLE IF NOT EXISTS mind_permission (
    id          BIGINT       NOT NULL,
    perm_code   VARCHAR(64)  NOT NULL,
    perm_name   VARCHAR(64)  NOT NULL,
    description VARCHAR(255),
    status      SMALLINT     DEFAULT 1,
    create_time TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_perm_code UNIQUE (perm_code)
);

CREATE TABLE IF NOT EXISTS mind_user_role (
    id          BIGINT    NOT NULL,
    user_id     BIGINT    NOT NULL,
    role_id     BIGINT    NOT NULL,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_user_role UNIQUE (user_id, role_id)
);

CREATE TABLE IF NOT EXISTS mind_role_menu (
    id          BIGINT    NOT NULL,
    role_id     BIGINT    NOT NULL,
    menu_id     BIGINT    NOT NULL,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_role_menu UNIQUE (role_id, menu_id)
);

CREATE TABLE IF NOT EXISTS mind_role_permission (
    id            BIGINT    NOT NULL,
    role_id       BIGINT    NOT NULL,
    permission_id BIGINT    NOT NULL,
    create_time   TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_role_perm UNIQUE (role_id, permission_id)
);

-- ---------------- 角色 ----------------
INSERT INTO mind_role (id, role_code, role_name, description, status) VALUES
    (1, 'ADMIN', '管理员', '拥有全部菜单与权限', 1),
    (2, 'USER',  '用户',   '默认角色，注册时自动分配', 1)
ON CONFLICT DO NOTHING;

-- ---------------- 菜单 ----------------
INSERT INTO mind_menu (id, parent_id, menu_name, path, icon, menu_type, sort_order, perm_code, status, visible) VALUES
    (1,  0,  'AI对话',   'chat',             'ChatDotRound', 2, 10, NULL,             1, 1),
    (2,  0,  '知识库',   'knowledge',        'Folder',       2, 20, 'knowledge:view', 1, 1),
    (3,  0,  '全局搜索', 'search',           'Search',       2, 30, 'search:view',    1, 1),
    (4,  0,  '个人中心', 'profile',          'User',         2, 40, NULL,             1, 1),
    (10, 0,  '系统管理', 'admin',            'Setting',      1, 50, 'admin:view',     1, 1),
    (11, 10, '角色管理', 'admin/role',       'Avatar',       2, 51, 'role:manage',    1, 1),
    (12, 10, '权限管理', 'admin/permission', 'Key',          2, 52, 'permission:manage', 1, 1),
    (13, 10, 'RBAC管理', 'admin/rbac',       'Connection',   2, 53, 'rbac:manage',    1, 1)
ON CONFLICT DO NOTHING;

-- ---------------- 权限点 ----------------
INSERT INTO mind_permission (id, perm_code, perm_name, description, status) VALUES
    (1,  'user:list',          '用户列表',     '', 1),
    (2,  'role:add',           '新增角色',     '', 1),
    (3,  'role:update',        '修改角色',     '', 1),
    (4,  'role:delete',        '删除角色',     '', 1),
    (5,  'role:list',          '角色列表',     '', 1),
    (6,  'permission:add',     '新增权限',     '', 1),
    (7,  'permission:update',  '修改权限',     '', 1),
    (8,  'permission:delete',  '删除权限',     '', 1),
    (9,  'permission:list',    '权限列表',     '', 1),
    (100,'knowledge:view',     '查看知识库',   '知识库列表与详情',           1),
    (101,'knowledge:add',      '新增知识库',   '创建知识库',                 1),
    (102,'knowledge:update',   '修改知识库',   '只能修改自己的知识库',       1),
    (103,'knowledge:delete',   '删除知识库',   '只能删除自己的知识库',       1),
    (104,'document:view',      '查看文档',     '文档列表与详情',             1),
    (105,'document:upload',    '上传文档',     '上传并触发解析',             1),
    (106,'document:delete',    '删除文档',     '只能删除自己的文档',         1),
    (107,'document:reparse',   '重新解析文档', '重新触发解析与向量化',       1),
    (108,'search:global',      '全局检索',     '跨知识库检索',               1),
    (109,'search:doc',         '知识库内检索', '单库文档检索',               1),
    (110,'file:upload',        '上传文件',     '文件直传 OSS',               1),
    (111,'file:image',         '上传图片',     '图片上传',                   1)
ON CONFLICT DO NOTHING;

-- ---------------- 角色-权限 ----------------
-- 管理员：全部权限
INSERT INTO mind_role_permission (id, role_id, permission_id)
SELECT 1000 + p.id, 1, p.id FROM mind_permission p
ON CONFLICT DO NOTHING;

-- 普通用户：只给业务权限，不碰系统管理
INSERT INTO mind_role_permission (id, role_id, permission_id)
SELECT 2000 + p.id, 2, p.id FROM mind_permission p
WHERE p.perm_code IN (
    'knowledge:view','knowledge:add','knowledge:update','knowledge:delete',
    'document:view','document:upload','document:delete','document:reparse',
    'search:global','search:doc','file:upload','file:image'
)
ON CONFLICT DO NOTHING;

-- ---------------- 角色-菜单 ----------------
INSERT INTO mind_role_menu (id, role_id, menu_id) VALUES
    (10001, 1, 1), (10002, 1, 2), (10003, 1, 3), (10004, 1, 4),
    (10010, 1, 10), (10011, 1, 11), (10012, 1, 12), (10013, 1, 13),
    (20001, 2, 1), (20002, 2, 2), (20003, 2, 3), (20004, 2, 4)
ON CONFLICT DO NOTHING;
