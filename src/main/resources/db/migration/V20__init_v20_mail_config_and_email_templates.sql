-- V20: Dynamic SMTP mail configuration & database-backed custom email templates

CREATE TABLE email_templates (
    template_code    VARCHAR(64)  PRIMARY KEY,
    name             VARCHAR(120) NOT NULL,
    subject_template VARCHAR(240) NOT NULL,
    html_template    TEXT         NOT NULL DEFAULT '',
    text_template    TEXT         NOT NULL DEFAULT '',
    variables_hint   VARCHAR(300) NOT NULL DEFAULT '',
    enabled          BOOLEAN      NOT NULL DEFAULT TRUE,
    updated_by       BIGINT       REFERENCES users(id),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

INSERT INTO email_templates (template_code, name, subject_template, html_template, text_template, variables_hint, enabled) VALUES
('OTP_REGISTER', '注册验证码', '{{brand}} · 欢迎加入，请验证邮箱', '<h1>欢迎加入{{brand}}</h1><p>你的注册验证码：<strong>{{code}}</strong>（{{minutes}} 分钟内有效）。</p><p><a href="{{site}}">访问{{brand}}</a></p>', '{{brand}}\n\n注册验证码：{{code}}\n有效期：{{minutes}} 分钟\n{{site}}', 'brand,code,minutes,site', true),
('OTP_LOGIN', '登录验证码', '{{brand}} · 免密登录验证码', '<h1>登录{{brand}}</h1><p>你的登录验证码：<strong>{{code}}</strong>（{{minutes}} 分钟内有效）。</p><p><a href="{{site}}">前往登录</a></p>', '{{brand}}\n\n登录验证码：{{code}}\n有效期：{{minutes}} 分钟\n{{site}}', 'brand,code,minutes,site', true),
('OTP_DELETE_ACCOUNT', '注销账号验证码', '{{brand}} · 确认注销账号', '<h1>确认注销账号</h1><p>验证码：<strong>{{code}}</strong>（{{minutes}} 分钟内有效）。如非本人操作请忽略。</p>', '{{brand}}\n\n注销账号验证码：{{code}}\n有效期：{{minutes}} 分钟\n{{site}}', 'brand,code,minutes,site', true),
('OTP_UNBAN_VERIFY', '解封验证验证码', '{{brand}} · 解除账号限制验证', '<h1>解除账号限制</h1><p>你的验证解封码：<strong>{{code}}</strong>（{{minutes}} 分钟内有效）。</p>', '{{brand}}\n\n解封验证码：{{code}}\n有效期：{{minutes}} 分钟\n{{site}}', 'brand,code,minutes,site', true),
('OTP_PASSWORD_RESET', '重置密码验证码', '{{brand}} · 重置登录密码', '<h1>重置登录密码</h1><p>你的密码重置验证码：<strong>{{code}}</strong>（{{minutes}} 分钟内有效）。</p>', '{{brand}}\n\n密码重置验证码：{{code}}\n有效期：{{minutes}} 分钟\n{{site}}', 'brand,code,minutes,site', true),
('NEW_DEVICE_ALERT', '新设备登录提醒', '{{brand}} · 检测到新设备登录', '<h1>安全提醒</h1><p>你的账号在设备 <strong>{{device}}</strong> 上登录。如非本人操作请立即修改密码。</p>', '{{brand}}\n\n检测到新设备登录：{{device}}\n如非本人操作请立即修改密码。\n{{site}}', 'brand,device,site', true),
('WELCOME', '欢迎邮件', '欢迎来到{{brand}}！', '<h1>你好，{{username}}</h1><p>欢迎加入全年龄原创兽圈社区{{brand}}！</p><p><a href="{{site}}">开始探索</a></p>', '你好，{{username}}！\n欢迎加入{{brand}}。\n{{site}}', 'brand,username,site', true)
ON CONFLICT (template_code) DO NOTHING;

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('mail.dynamic.enabled', 'false', 'BOOLEAN', 'MAIL', 'Use database SMTP settings instead of static Spring Mail bootstrap properties', false),
('mail.smtp.host', 'localhost', 'STRING', 'MAIL', 'SMTP server hostname', false),
('mail.smtp.port', '1025', 'INTEGER', 'MAIL', 'SMTP server port', false),
('mail.smtp.username', '', 'STRING', 'MAIL', 'SMTP username', false),
('mail.smtp.password', '', 'STRING', 'MAIL', 'Encrypted SMTP password (write-only via admin mail API)', false),
('mail.smtp.auth', 'false', 'BOOLEAN', 'MAIL', 'Enable SMTP authentication', false),
('mail.smtp.starttls', 'false', 'BOOLEAN', 'MAIL', 'Enable SMTP STARTTLS', false),
('mail.smtp.ssl', 'false', 'BOOLEAN', 'MAIL', 'Enable SMTP SSL/TLS', false),
('mail.from.address', 'noreply@fuzzstar.local', 'STRING', 'MAIL', 'Default sender email address', false),
('mail.from.name', 'FuzzStar', 'STRING', 'MAIL', 'Default sender display name', true),
('mail.brand.name', '星绒社区', 'STRING', 'MAIL', 'Brand display name used in email templates', true)
ON CONFLICT (config_key) DO NOTHING;
