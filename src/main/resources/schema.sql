-- 星绒社区表结构，全部 IF NOT EXISTS，可重复执行
-- 兼容 MySQL 8 与 MariaDB，只使用两者公共语法

CREATE TABLE IF NOT EXISTS t_user (
    id            BIGINT       NOT NULL PRIMARY KEY,
    username      VARCHAR(32)  NOT NULL,
    email         VARCHAR(128) NULL,
    phone         VARCHAR(20)  NULL,
    password_hash VARCHAR(255) NULL,
    nickname      VARCHAR(32)  NULL,
    status        TINYINT      NOT NULL DEFAULT 0 COMMENT '0 正常 1 封禁',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_user_username (username),
    UNIQUE KEY uk_user_email (email),
    UNIQUE KEY uk_user_phone (phone)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_verify_code (
    id         BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    target     VARCHAR(128) NOT NULL COMMENT '手机号或邮箱',
    scene      VARCHAR(16)  NOT NULL COMMENT 'register / login',
    code_hash  CHAR(64)     NOT NULL,
    attempts   INT          NOT NULL DEFAULT 0,
    expires_at DATETIME     NOT NULL,
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_code_target (target, scene),
    KEY idx_code_expires (expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_refresh_token (
    id         BIGINT   NOT NULL PRIMARY KEY,
    user_id    BIGINT   NOT NULL,
    token_hash CHAR(64) NOT NULL,
    expires_at DATETIME NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_refresh_hash (token_hash),
    KEY idx_refresh_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_fursona_profile (
    id          BIGINT       NOT NULL PRIMARY KEY,
    user_id     BIGINT       NOT NULL,
    species     VARCHAR(32)  NULL COMMENT '物种，自由填写',
    fur_colors  VARCHAR(128) NULL COMMENT '毛色，逗号分隔',
    gender      VARCHAR(16)  NULL,
    backstory   TEXT         NULL COMMENT '设定背景故事',
    avatar_url  VARCHAR(512) NULL COMMENT '头像地址，上传功能落地前允许外链',
    privacy     TINYINT      NOT NULL DEFAULT 0 COMMENT '0 公开 1 登录可见 2 仅自己',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_profile_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_media (
    id           BIGINT       NOT NULL PRIMARY KEY,
    user_id      BIGINT       NOT NULL,
    mime         VARCHAR(32)  NOT NULL,
    ext          VARCHAR(8)   NOT NULL,
    size         BIGINT       NOT NULL,
    width        INT          NOT NULL,
    height       INT          NOT NULL,
    storage_name VARCHAR(64)  NOT NULL COMMENT '相对路径 yyyy/MM/uuid.ext',
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_media_storage (storage_name),
    KEY idx_media_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_post (
    id         BIGINT   NOT NULL PRIMARY KEY,
    user_id    BIGINT   NOT NULL,
    content    TEXT     NULL,
    visibility TINYINT  NOT NULL DEFAULT 0 COMMENT '0 公开 1 仅自己',
    status     TINYINT  NOT NULL DEFAULT 0 COMMENT '0 正常 1 已删除',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_post_feed (status, visibility, id),
    KEY idx_post_user (user_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_post_media (
    post_id  BIGINT NOT NULL,
    media_id BIGINT NOT NULL,
    sort     INT    NOT NULL DEFAULT 0,
    PRIMARY KEY (post_id, media_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_comment (
    id         BIGINT        NOT NULL PRIMARY KEY,
    post_id    BIGINT        NOT NULL,
    user_id    BIGINT        NOT NULL,
    parent_id  BIGINT        NULL COMMENT '父评论，仅支持一层回复',
    content    VARCHAR(1000) NOT NULL,
    status     TINYINT       NOT NULL DEFAULT 0 COMMENT '0 正常 1 已删除',
    created_at DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_comment_post (post_id, id),
    KEY idx_comment_parent (parent_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_like (
    user_id     BIGINT   NOT NULL,
    target_type TINYINT  NOT NULL COMMENT '1 动态 2 评论',
    target_id   BIGINT   NOT NULL,
    created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, target_type, target_id),
    KEY idx_like_target (target_type, target_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_follow (
    follower_id BIGINT   NOT NULL,
    followee_id BIGINT   NOT NULL,
    created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (follower_id, followee_id),
    KEY idx_follow_followee (followee_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_report (
    id          BIGINT        NOT NULL PRIMARY KEY,
    reporter_id BIGINT        NOT NULL,
    target_type TINYINT       NOT NULL COMMENT '1 动态 2 评论 3 用户 4 主题帖 5 主题回复',
    target_id   BIGINT        NOT NULL,
    reason      VARCHAR(32)   NOT NULL COMMENT '分类：垃圾营销/骚扰/违法违规/其他',
    description VARCHAR(500)  NULL,
    status      TINYINT       NOT NULL DEFAULT 0 COMMENT '0 待处理 1 已处理 2 已驳回',
    handler_id  BIGINT        NULL,
    handle_note VARCHAR(500)  NULL,
    handled_at  DATETIME      NULL,
    created_at  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_report_status (status, id),
    KEY idx_report_target (target_type, target_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_appeal (
    id          BIGINT        NOT NULL PRIMARY KEY,
    user_id     BIGINT        NOT NULL,
    description VARCHAR(1000) NOT NULL,
    status      TINYINT       NOT NULL DEFAULT 0 COMMENT '0 待处理 1 已通过 2 已驳回',
    handle_note VARCHAR(500)  NULL,
    handled_at  DATETIME      NULL,
    created_at  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_appeal_user (user_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_notification (
    id         BIGINT       NOT NULL PRIMARY KEY,
    user_id    BIGINT       NOT NULL,
    type       VARCHAR(16)  NOT NULL COMMENT 'like/comment/reply/follow/system/report_result',
    content    VARCHAR(500) NOT NULL,
    link       VARCHAR(255) NULL,
    is_read    TINYINT      NOT NULL DEFAULT 0 COMMENT '0 未读 1 已读',
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_notify_user (user_id, is_read, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 论坛：版区、标签、主题帖与楼层回复，与动态广场并存
-- 主题正文存 Markdown 原文，由前端渲染，服务端不转 HTML

CREATE TABLE IF NOT EXISTS t_forum_section (
    id          BIGINT       NOT NULL PRIMARY KEY,
    name        VARCHAR(32)  NOT NULL,
    description VARCHAR(200) NULL,
    sort_order  INT          NOT NULL DEFAULT 0,
    status      TINYINT      NOT NULL DEFAULT 0 COMMENT '0 正常 1 停用',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_section_name (name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_tag (
    id         BIGINT      NOT NULL PRIMARY KEY,
    name       VARCHAR(32) NOT NULL,
    created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_tag_name (name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_topic_tag (
    topic_id BIGINT NOT NULL,
    tag_id   BIGINT NOT NULL,
    PRIMARY KEY (topic_id, tag_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_forum_topic (
    id            BIGINT       NOT NULL PRIMARY KEY,
    section_id    BIGINT       NOT NULL,
    user_id       BIGINT       NOT NULL,
    title         VARCHAR(150) NOT NULL,
    content_md    MEDIUMTEXT   NULL COMMENT 'Markdown 原文',
    is_pinned     TINYINT      NOT NULL DEFAULT 0,
    is_locked     TINYINT      NOT NULL DEFAULT 0,
    reply_count   INT          NOT NULL DEFAULT 0 COMMENT '含已删除楼层，楼层号留洞符合论坛习惯',
    view_count    BIGINT       NOT NULL DEFAULT 0,
    last_reply_at DATETIME     NULL,
    status        TINYINT      NOT NULL DEFAULT 0 COMMENT '0 正常 1 已删除',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_topic_section (section_id, status, id),
    KEY idx_topic_author (user_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_topic_reply (
    id          BIGINT   NOT NULL PRIMARY KEY,
    topic_id    BIGINT   NOT NULL,
    user_id     BIGINT   NOT NULL,
    reply_to_id BIGINT   NULL COMMENT '引用楼层，仅一层',
    floor_no    INT      NOT NULL,
    content_md  TEXT     NULL COMMENT 'Markdown 原文',
    status      TINYINT  NOT NULL DEFAULT 0 COMMENT '0 正常 1 已删除',
    created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_reply_topic (topic_id, id),
    KEY idx_reply_author (user_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_bookmark (
    id          BIGINT   NOT NULL PRIMARY KEY,
    user_id     BIGINT   NOT NULL,
    target_type TINYINT  NOT NULL DEFAULT 1 COMMENT '1 主题帖',
    target_id   BIGINT   NOT NULL,
    created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_bookmark (user_id, target_type, target_id),
    KEY idx_bookmark_user (user_id, target_type, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 编辑历史：每次修改把改动前的标题/正文存档，超过保留条数删最旧
CREATE TABLE IF NOT EXISTS t_content_revision (
    id          BIGINT       NOT NULL PRIMARY KEY,
    target_type TINYINT      NOT NULL COMMENT '1 主题 2 回复',
    target_id   BIGINT       NOT NULL,
    editor_id   BIGINT       NOT NULL,
    old_title   VARCHAR(150) NULL,
    old_content TEXT         NULL,
    reason      VARCHAR(200) NULL COMMENT '编辑说明',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_revision_target (target_type, target_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 表情反应：每人每目标单条（换表情即覆盖），与点赞并存
CREATE TABLE IF NOT EXISTS t_reaction (
    user_id     BIGINT      NOT NULL,
    target_type TINYINT     NOT NULL COMMENT '1 动态 2 评论 3 主题 4 主题回复',
    target_id   BIGINT      NOT NULL,
    emoji       VARCHAR(16) NOT NULL,
    created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, target_type, target_id),
    KEY idx_reaction_target (target_type, target_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 问答采纳：一题一答，不改动主题表结构，便于已有库平滑升级
CREATE TABLE IF NOT EXISTS t_topic_solution (
    topic_id  BIGINT   NOT NULL PRIMARY KEY,
    reply_id  BIGINT   NOT NULL,
    solved_by BIGINT   NOT NULL,
    solved_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_solution_reply (reply_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 禁言：scope 0=全站（动态/评论/全部版区），1=版区（仅该版区不能发内容）；
-- 到期自动失效，封禁状态的用户无需禁言
CREATE TABLE IF NOT EXISTS t_user_mute (
    id          BIGINT       NOT NULL PRIMARY KEY,
    user_id     BIGINT       NOT NULL,
    scope_type  TINYINT      NOT NULL DEFAULT 0 COMMENT '0 全站 1 版区',
    scope_id    BIGINT       NOT NULL DEFAULT 0 COMMENT '全站为 0，否则为版区 id',
    reason      VARCHAR(200) NOT NULL DEFAULT '',
    operator_id BIGINT       NOT NULL,
    muted_until DATETIME     NOT NULL,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_mute_user (user_id, muted_until)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 以下为 Spring Authorization Server JDBC 持久化表，表名由组件固定

CREATE TABLE IF NOT EXISTS oauth2_registered_client (
    id                            VARCHAR(100)  NOT NULL PRIMARY KEY,
    client_id                     VARCHAR(100)  NOT NULL,
    client_id_issued_at           TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    client_secret                 VARCHAR(200)  NULL,
    client_secret_expires_at      TIMESTAMP     NULL,
    client_name                   VARCHAR(200)  NOT NULL,
    client_authentication_methods VARCHAR(1000) NOT NULL,
    authorization_grant_types     VARCHAR(1000) NOT NULL,
    redirect_uris                 VARCHAR(1000) NULL,
    post_logout_redirect_uris     VARCHAR(1000) NULL,
    scopes                        VARCHAR(1000) NULL,
    client_settings               VARCHAR(2000) NOT NULL,
    token_settings                VARCHAR(2000) NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE UNIQUE INDEX IF NOT EXISTS idx_oauth2_client_id ON oauth2_registered_client (client_id);

CREATE TABLE IF NOT EXISTS oauth2_authorization (
    id                            VARCHAR(100)  NOT NULL PRIMARY KEY,
    registered_client_id          VARCHAR(100)  NOT NULL,
    principal_name                VARCHAR(200)  NOT NULL,
    authorization_grant_type      VARCHAR(100)  NOT NULL,
    authorized_scopes             VARCHAR(1000) NULL,
    attributes                    BLOB          NULL,
    state                         VARCHAR(500)  NULL,
    authorization_code_value      BLOB          NULL,
    authorization_code_issued_at  TIMESTAMP     NULL,
    authorization_code_expires_at TIMESTAMP     NULL,
    authorization_code_metadata   BLOB          NULL,
    access_token_value            BLOB          NULL,
    access_token_issued_at        TIMESTAMP     NULL,
    access_token_expires_at       TIMESTAMP     NULL,
    access_token_metadata         BLOB          NULL,
    access_token_type             VARCHAR(100)  NULL,
    access_token_scopes           VARCHAR(1000) NULL,
    oidc_id_token_value           BLOB          NULL,
    oidc_id_token_issued_at       TIMESTAMP     NULL,
    oidc_id_token_expires_at      TIMESTAMP     NULL,
    oidc_id_token_metadata        BLOB          NULL,
    refresh_token_value           BLOB          NULL,
    refresh_token_issued_at       TIMESTAMP     NULL,
    refresh_token_expires_at      TIMESTAMP     NULL,
    refresh_token_metadata        BLOB          NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE INDEX IF NOT EXISTS idx_oauth2_authorization_client ON oauth2_authorization (registered_client_id);
CREATE INDEX IF NOT EXISTS idx_oauth2_authorization_principal ON oauth2_authorization (principal_name);

CREATE TABLE IF NOT EXISTS oauth2_authorization_consent (
    registered_client_id VARCHAR(100)  NOT NULL,
    principal_name       VARCHAR(200)  NOT NULL,
    authorities          VARCHAR(1000) NOT NULL,
    PRIMARY KEY (registered_client_id, principal_name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 角色定义：permissions 存逗号分隔的权限点，见 AccessControl 常量
CREATE TABLE IF NOT EXISTS t_role (
    id          BIGINT       NOT NULL PRIMARY KEY,
    code        VARCHAR(50)  NOT NULL,
    name        VARCHAR(50)  NOT NULL,
    permissions TEXT         NOT NULL COMMENT '逗号分隔权限点',
    builtin     TINYINT      NOT NULL DEFAULT 1 COMMENT '1 内置角色不可删除',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_role_code (code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 用户角色授权：scope_id=0 表示全局；版区级角色 scope_id=版区 id
CREATE TABLE IF NOT EXISTS t_user_role (
    id         BIGINT      NOT NULL PRIMARY KEY,
    user_id    BIGINT      NOT NULL,
    role_code  VARCHAR(50) NOT NULL,
    scope_type TINYINT     NOT NULL DEFAULT 0 COMMENT '0 全局 1 版区',
    scope_id   BIGINT      NOT NULL DEFAULT 0 COMMENT '0 全局，否则为作用域资源 id',
    granted_by BIGINT      NOT NULL,
    created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_user_role_scope (user_id, role_code, scope_type, scope_id),
    KEY idx_role_scope (role_code, scope_type, scope_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 内置角色种子；INSERT IGNORE 保证重复执行安全
INSERT IGNORE INTO t_role (id, code, name, permissions, builtin) VALUES
    (1, 'admin', '管理员',
     'forum:section:manage,forum:topic:pin,forum:topic:lock,moderation:content:delete,moderation:content:manage,moderation:report:handle,moderation:appeal:handle,moderation:user:ban,moderation:user:mute,role:assign,client:manage', 1);
INSERT IGNORE INTO t_role (id, code, name, permissions, builtin) VALUES
    (2, 'moderator', '版主',
     'forum:topic:pin,forum:topic:lock,moderation:content:delete,moderation:content:manage,moderation:user:mute', 1);
