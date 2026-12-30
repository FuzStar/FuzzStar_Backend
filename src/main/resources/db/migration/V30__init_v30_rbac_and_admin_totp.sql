-- V30: Configurable Admin TOTP Step-Up Guard & Dynamic Custom Roles/Permissions (RBAC)

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public, updated_at) VALUES
  ('security.admin.require_totp', 'false', 'BOOLEAN', 'SECURITY', 'Require recent TOTP step-up verification for sensitive admin actions', true, NOW()),
  ('security.admin.require_totp_for_writes_only', 'true', 'BOOLEAN', 'SECURITY', 'When true, only mutating HTTP methods (POST/PUT/PATCH/DELETE) require admin TOTP step-up', false, NOW()),
  ('security.admin.require_totp_for_prefixes', '/api/v1/admin/configs,/api/v1/admin/mail,/api/v1/admin/sms,/api/v1/admin/roles,/api/v1/admin/memorials,/api/v1/admin/oidc,/api/v1/admin/webhooks', 'STRING', 'SECURITY', 'CSV list of admin URL prefixes requiring TOTP step-up when security.admin.require_totp=true', false, NOW())
ON CONFLICT (config_key) DO NOTHING;

CREATE TABLE IF NOT EXISTS rbac_roles (
    id BIGINT PRIMARY KEY,
    role_key VARCHAR(64) NOT NULL UNIQUE,
    display_name VARCHAR(128) NOT NULL,
    description VARCHAR(500) NOT NULL DEFAULT '',
    is_system BOOLEAN NOT NULL DEFAULT FALSE,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS rbac_permissions (
    perm_key VARCHAR(128) PRIMARY KEY,
    module VARCHAR(64) NOT NULL,
    description VARCHAR(500) NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS rbac_role_permissions (
    role_id BIGINT NOT NULL REFERENCES rbac_roles(id) ON DELETE CASCADE,
    perm_key VARCHAR(128) NOT NULL REFERENCES rbac_permissions(perm_key) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (role_id, perm_key)
);

CREATE TABLE IF NOT EXISTS rbac_user_roles (
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role_id BIGINT NOT NULL REFERENCES rbac_roles(id) ON DELETE CASCADE,
    assigned_by BIGINT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, role_id)
);

CREATE INDEX IF NOT EXISTS idx_rbac_user_roles_user ON rbac_user_roles (user_id);
CREATE INDEX IF NOT EXISTS idx_rbac_user_roles_role ON rbac_user_roles (role_id);

-- Seed baseline system roles
INSERT INTO rbac_roles (id, role_key, display_name, description, is_system, enabled) VALUES
  (1, 'ADMIN', 'Administrator', 'Built-in super administrator role', TRUE, TRUE),
  (2, 'MODERATOR', 'Moderator', 'Built-in community moderator role', TRUE, TRUE),
  (3, 'USER', 'User', 'Built-in standard community member role', TRUE, TRUE)
ON CONFLICT (role_key) DO NOTHING;

-- Seed baseline fine-grained permissions
INSERT INTO rbac_permissions (perm_key, module, description) VALUES
  ('analytics:read', 'ADMIN', 'View platform analytics overview'),
  ('audit:read', 'AUDIT', 'Read hash-chained audit logs'),
  ('config:read', 'CONFIG', 'Read dynamic system configurations'),
  ('config:write', 'CONFIG', 'Update dynamic system configurations'),
  ('mail:write', 'MAIL', 'Manage SMTP config and email templates'),
  ('sms:write', 'SMS', 'Manage SMS provider configuration'),
  ('oidc:manage', 'SECURITY', 'Manage OAuth2/OIDC clients'),
  ('webhook:manage', 'OPS', 'Manage Ops webhooks and deliveries'),
  ('role:manage', 'RBAC', 'Create/update/delete custom roles and assign permissions'),
  ('moderation:review', 'MODERATION', 'Review moderation tasks, reports, and appeals'),
  ('penalty:manage', 'MODERATION', 'Issue and lift user penalties'),
  ('forum:admin', 'FORUM', 'Manage forum boards, pins, locks, and trust levels'),
  ('convention:review', 'CONVENTION', 'Review convention submissions and organizer claims'),
  ('verification:review', 'VERIFICATION', 'Review creator verification tickets'),
  ('memorial:approve', 'MEMORIAL', 'Approve or reject memorial account requests'),
  ('badge:grant', 'GROWTH', 'Manage and grant community badges'),
  ('taxonomy:manage', 'TAXONOMY', 'Manage species, tag aliases, and guidelines')
ON CONFLICT (perm_key) DO NOTHING;

-- Grant MODERATOR baseline permissions
INSERT INTO rbac_role_permissions (role_id, perm_key) VALUES
  (2, 'analytics:read'),
  (2, 'moderation:review'),
  (2, 'penalty:manage'),
  (2, 'forum:admin'),
  (2, 'convention:review'),
  (2, 'verification:review')
ON CONFLICT (role_id, perm_key) DO NOTHING;
