package com.fuzstar.backend.security.rbac.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.security.rbac.model.RbacPermission;
import com.fuzstar.backend.security.rbac.service.RbacService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/roles")
@Tag(name = "Admin - Custom Roles & Permissions (RBAC)")
@PreAuthorize("@rbac.hasPerm('role:manage')")
public class AdminRbacController {

    private final RbacService rbacService;

    public AdminRbacController(RbacService rbacService) {
        this.rbacService = rbacService;
    }

    @GetMapping("/permissions")
    @Operation(summary = "List all registered RBAC permission keys")
    public ApiResponse<List<RbacPermission>> listPermissions() {
        return ApiResponse.ok(rbacService.listPermissions());
    }

    @GetMapping
    @Operation(summary = "List built-in and custom RBAC roles with assigned permissions")
    public ApiResponse<List<RbacService.RoleView>> listRoles() {
        return ApiResponse.ok(rbacService.listRoles());
    }

    @PostMapping
    @Operation(summary = "Create a custom role with optional initial permission keys")
    public ApiResponse<RbacService.RoleView> createRole(
            @Valid @RequestBody CreateRoleRequest req,
            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(rbacService.createRole(
                principal.userId(), req.roleKey(), req.displayName(), req.description(), req.permissions()));
    }

    @PutMapping("/{roleId}")
    @Operation(summary = "Update a custom role display metadata or enabled flag")
    public ApiResponse<RbacService.RoleView> updateRole(
            @PathVariable Long roleId,
            @Valid @RequestBody UpdateRoleRequest req,
            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(rbacService.updateRole(
                principal.userId(), roleId, req.displayName(), req.description(), req.enabled()));
    }

    @PutMapping("/{roleId}/permissions")
    @Operation(summary = "Replace the full permission set of a role")
    public ApiResponse<RbacService.RoleView> replacePermissions(
            @PathVariable Long roleId,
            @Valid @RequestBody ReplacePermissionsRequest req,
            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(rbacService.replaceRolePermissions(principal.userId(), roleId, req.permissions()));
    }

    @DeleteMapping("/{roleId}")
    @Operation(summary = "Delete a custom role (built-in system roles cannot be deleted)")
    public ApiResponse<Void> deleteRole(
            @PathVariable Long roleId,
            @AuthenticationPrincipal AuthPrincipal principal) {
        rbacService.deleteRole(principal.userId(), roleId);
        return ApiResponse.ok();
    }

    @PostMapping("/{roleId}/users/{userId}")
    @Operation(summary = "Assign a role to a user")
    public ApiResponse<RbacService.UserRbacView> assignRole(
            @PathVariable Long roleId,
            @PathVariable Long userId,
            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(rbacService.assignRoleToUser(principal.userId(), userId, roleId));
    }

    @DeleteMapping("/{roleId}/users/{userId}")
    @Operation(summary = "Revoke a role from a user")
    public ApiResponse<RbacService.UserRbacView> revokeRole(
            @PathVariable Long roleId,
            @PathVariable Long userId,
            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(rbacService.revokeRoleFromUser(principal.userId(), userId, roleId));
    }

    @GetMapping("/users/{userId}")
    @Operation(summary = "Inspect a user's custom roles and effective permissions")
    public ApiResponse<RbacService.UserRbacView> getUserRbac(@PathVariable Long userId) {
        return ApiResponse.ok(rbacService.getUserRbac(userId));
    }

    public record CreateRoleRequest(
            @NotBlank @Size(max = 64) String roleKey,
            @NotBlank @Size(max = 128) String displayName,
            @Size(max = 500) String description,
            @Size(max = 100) List<@NotBlank @Size(max = 128) String> permissions
    ) {}

    public record UpdateRoleRequest(
            @Size(max = 128) String displayName,
            @Size(max = 500) String description,
            Boolean enabled
    ) {}

    public record ReplacePermissionsRequest(
            @NotNull @Size(max = 100) List<@NotBlank @Size(max = 128) String> permissions
    ) {}
}
