package com.fuzzstar.backend.common.access;

/**
 * 操作级权限点目录。权限点即角色 permissions 字段里的最小授权单位，
 * 命名约定 资源:动作，新增权限点只需在此登记并在 t_role.permissions 里引用。
 */
public final class Permissions {

    private Permissions() {
    }

    /** 版区创建/编辑/停用，仅全局有效 */
    public static final String FORUM_SECTION_MANAGE = "forum:section:manage";
    /** 主题置顶，可授予版区作用域（版主管自己版区） */
    public static final String FORUM_TOPIC_PIN = "forum:topic:pin";
    /** 主题锁定，可授予版区作用域 */
    public static final String FORUM_TOPIC_LOCK = "forum:topic:lock";
    /** 删除他人的主题/回复/动态/评论，可授予版区作用域 */
    public static final String MODERATION_CONTENT_DELETE = "moderation:content:delete";
    /** 编辑他人的主题/回复或代为采纳答案，可授予版区作用域 */
    public static final String MODERATION_CONTENT_MANAGE = "moderation:content:manage";
    /** 举报处理，仅全局有效 */
    public static final String MODERATION_REPORT_HANDLE = "moderation:report:handle";
    /** 申诉处理，仅全局有效 */
    public static final String MODERATION_APPEAL_HANDLE = "moderation:appeal:handle";
    /** 封禁用户，仅全局有效 */
    public static final String MODERATION_USER_BAN = "moderation:user:ban";
    /** 禁言用户：全局授权可全站禁言，版区授权可禁言本版区 */
    public static final String MODERATION_USER_MUTE = "moderation:user:mute";
    /** 角色分配与撤销，仅全局有效 */
    public static final String ROLE_ASSIGN = "role:assign";
    /** 开放平台客户端管理（创建/停用/重置密钥），仅全局有效 */
    public static final String CLIENT_MANAGE = "client:manage";

    /** 操作级权限点全集：管理台概览与权限自检使用 */
    public static final java.util.List<String> ALL = java.util.List.of(
            FORUM_SECTION_MANAGE, FORUM_TOPIC_PIN, FORUM_TOPIC_LOCK,
            MODERATION_CONTENT_DELETE, MODERATION_CONTENT_MANAGE,
            MODERATION_REPORT_HANDLE, MODERATION_APPEAL_HANDLE,
            MODERATION_USER_BAN, MODERATION_USER_MUTE, ROLE_ASSIGN, CLIENT_MANAGE);
}
