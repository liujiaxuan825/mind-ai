package com.liu.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.liu.user.domain.entity.RolePermission;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface MindRolePermissionMapper extends BaseMapper<RolePermission> {

    /**
     * 查询拥有该权限的角色 id，用于权限删除后失效缓存
     */
    @Select("SELECT DISTINCT role_id FROM mind_role_permission WHERE permission_id = #{permissionId}")
    List<Long> selectRoleIdsByPermissionId(@Param("permissionId") Long permissionId);
}
