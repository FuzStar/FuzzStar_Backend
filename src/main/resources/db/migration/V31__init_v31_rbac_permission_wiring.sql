-- V31: Complete fine-grained RBAC permission keys for all admin controllers

INSERT INTO rbac_permissions (perm_key, module, description) VALUES
  ('outbox:manage', 'OPS', 'View, retry, and replay domain event outbox and DLQ entries'),
  ('legal:manage', 'COMPLIANCE', 'Manage legal documents and consent versions'),
  ('ops:manage', 'OPS', 'Access admin ops toolkit and four-eyes approvals'),
  ('media:moderate', 'MODERATION', 'Manage media perceptual hash blocklist and scans'),
  ('prompt:manage', 'COMMUNITY', 'Manage community prompts and featured themes'),
  ('guidelines:manage', 'COMMUNITY', 'Update community guidelines and versions'),
  ('community:manage', 'COMMUNITY', 'Manage community engagement settings and curation'),
  ('minor:review', 'COMPLIANCE', 'Review minor protection flags and overrides'),
  ('copyright:review', 'COMPLIANCE', 'Review and process copyright takedown requests'),
  ('user:manage', 'IDENTITY', 'Administer user accounts and status'),
  ('growth:manage', 'GROWTH', 'Manage growth levels, XP rules, and rewards')
ON CONFLICT (perm_key) DO NOTHING;

-- Grant MODERATOR baseline permissions for newly added moderation/community keys
INSERT INTO rbac_role_permissions (role_id, perm_key) VALUES
  (2, 'media:moderate'),
  (2, 'prompt:manage'),
  (2, 'community:manage'),
  (2, 'minor:review'),
  (2, 'copyright:review')
ON CONFLICT (role_id, perm_key) DO NOTHING;
