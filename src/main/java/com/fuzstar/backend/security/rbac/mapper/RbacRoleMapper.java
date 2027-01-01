package com.fuzstar.backend.security.rbac.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.security.rbac.model.RbacRole;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface RbacRoleMapper extends BaseMapper<RbacRole> {

    @Select("SELECT perm_key FROM rbac_role_permissions WHERE role_id = #{roleId} ORDER BY perm_key")
    List<String> findPermissionKeysByRoleId(@Param("roleId") Long roleId);

    @Select("SELECT role_id AS roleId, perm_key AS permKey FROM rbac_role_permissions ORDER BY role_id, perm_key")
    List<RolePermRow> findAllRolePermissions();

    record RolePermRow(Long roleId, String permKey) {}

    @Delete("DELETE FROM rbac_role_permissions WHERE role_id = #{roleId}")
    int deleteRolePermissions(@Param("roleId") Long roleId);

    @Insert("INSERT INTO rbac_role_permissions (role_id, perm_key) VALUES (#{roleId}, #{permKey}) ON CONFLICT DO NOTHING")
    int insertRolePermission(@Param("roleId") Long roleId, @Param("permKey") String permKey);

    @Insert("INSERT INTO rbac_user_roles (user_id, role_id, assigned_by) VALUES (#{userId}, #{roleId}, #{assignedBy}) ON CONFLICT DO NOTHING")
    int assignUserRole(@Param("userId") Long userId, @Param("roleId") Long roleId, @Param("assignedBy") Long assignedBy);

    @Delete("DELETE FROM rbac_user_roles WHERE user_id = #{userId} AND role_id = #{roleId}")
    int revokeUserRole(@Param("userId") Long userId, @Param("roleId") Long roleId);

    @Select("""
            SELECT r.id, r.role_key, r.display_name, r.description, r.is_system, r.enabled, r.created_at, r.updated_at
            FROM rbac_roles r
            JOIN rbac_user_roles ur ON ur.role_id = r.id
            WHERE ur.user_id = #{userId} AND r.enabled = TRUE
            ORDER BY r.role_key
            """)
    List<RbacRole> findActiveRolesByUserId(@Param("userId") Long userId);

    @Select("""
            SELECT DISTINCT rp.perm_key
            FROM rbac_user_roles ur
            JOIN rbac_roles r ON r.id = ur.role_id AND r.enabled = TRUE
            JOIN rbac_role_permissions rp ON rp.role_id = r.id
            WHERE ur.user_id = #{userId}
            ORDER BY rp.perm_key
            """)
    List<String> findEffectivePermissionsByUserId(@Param("userId") Long userId);

    @Select("""
            SELECT DISTINCT rp.perm_key
            FROM rbac_roles r
            JOIN rbac_role_permissions rp ON rp.role_id = r.id
            WHERE r.role_key = #{roleKey} AND r.enabled = TRUE
            ORDER BY rp.perm_key
            """)
    List<String> findPermissionsByRoleKey(@Param("roleKey") String roleKey);
}
