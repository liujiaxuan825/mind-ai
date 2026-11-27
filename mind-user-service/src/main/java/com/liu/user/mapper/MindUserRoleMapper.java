package com.liu.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.liu.user.domain.entity.UserRole;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface MindUserRoleMapper extends BaseMapper<UserRole> {

    /**
     * 查询拥有该角色的所有用户 id，用于授权变更后批量失效 RBAC 缓存
     */
    @Select("SELECT DISTINCT user_id FROM mind_user_role WHERE role_id = #{roleId}")
    List<Long> selectUserIdsByRoleId(@Param("roleId") Long roleId);
}
