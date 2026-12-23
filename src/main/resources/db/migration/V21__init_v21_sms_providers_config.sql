-- V21: Multi-provider SMS integration configs (Aliyun SMS, Aliyun DYPNS, SMSBao, Tencent Cloud SMS)
-- All provider secrets are stored encrypted via PiiProtectionService and never returned in plaintext.

INSERT INTO system_configs (config_key, config_value, value_type, category, description, is_public) VALUES
('sms.dry_run.enabled', 'true', 'BOOLEAN', 'SMS', 'When true, validate configs and log masked sends without calling external SMS APIs', false),

-- Aliyun SMS (Dysmsapi SendSms)
('sms.aliyun.endpoint', 'https://dysmsapi.aliyuncs.com', 'STRING', 'SMS', 'Aliyun Dysmsapi endpoint', false),
('sms.aliyun.access_key_id', '', 'STRING', 'SMS', 'Aliyun SMS AccessKey ID', false),
('sms.aliyun.access_key_secret', '', 'STRING', 'SMS', 'Encrypted Aliyun SMS AccessKey Secret', false),
('sms.aliyun.sign_name', '', 'STRING', 'SMS', 'Aliyun SMS signature name', false),
('sms.aliyun.template_code', '', 'STRING', 'SMS', 'Aliyun SMS template code', false),
('sms.aliyun.template_param_key', 'code', 'STRING', 'SMS', 'Template JSON variable key for OTP code', false),

-- Aliyun DYPNS (Phone Number Verification Service / 短信认证)
('sms.aliyun_dypns.endpoint', 'https://dypnsapi.aliyuncs.com', 'STRING', 'SMS', 'Aliyun DYPNS endpoint', false),
('sms.aliyun_dypns.access_key_id', '', 'STRING', 'SMS', 'Aliyun DYPNS AccessKey ID', false),
('sms.aliyun_dypns.access_key_secret', '', 'STRING', 'SMS', 'Encrypted Aliyun DYPNS AccessKey Secret', false),
('sms.aliyun_dypns.scheme_name', 'default', 'STRING', 'SMS', 'Aliyun DYPNS verification scheme name', false),
('sms.aliyun_dypns.sign_name', '', 'STRING', 'SMS', 'Aliyun DYPNS SMS signature name', false),
('sms.aliyun_dypns.template_code', '', 'STRING', 'SMS', 'Aliyun DYPNS template code', false),
('sms.aliyun_dypns.code_length', '6', 'INTEGER', 'SMS', 'OTP code length for DYPNS', false),
('sms.aliyun_dypns.valid_time_seconds', '300', 'INTEGER', 'SMS', 'OTP validity seconds for DYPNS', false),

-- SMSBao (短信宝)
('sms.smsbao.endpoint', 'https://api.smsbao.com/sms', 'STRING', 'SMS', 'SMSBao API endpoint', false),
('sms.smsbao.username', '', 'STRING', 'SMS', 'SMSBao account username', false),
('sms.smsbao.api_key', '', 'STRING', 'SMS', 'Encrypted SMSBao API Key or MD5 password', false),
('sms.smsbao.content_template', '【星绒社区】您的验证码是{{code}}，5分钟内有效。', 'STRING', 'SMS', 'SMSBao message template containing {{code}}', false),

-- Tencent Cloud SMS (腾讯云短信)
('sms.tencent.endpoint', 'https://sms.tencentcloudapi.com', 'STRING', 'SMS', 'Tencent Cloud SMS API endpoint', false),
('sms.tencent.region', 'ap-guangzhou', 'STRING', 'SMS', 'Tencent Cloud SMS region', false),
('sms.tencent.secret_id', '', 'STRING', 'SMS', 'Tencent Cloud SecretId', false),
('sms.tencent.secret_key', '', 'STRING', 'SMS', 'Encrypted Tencent Cloud SecretKey', false),
('sms.tencent.sdk_app_id', '', 'STRING', 'SMS', 'Tencent Cloud SMS SdkAppId', false),
('sms.tencent.sign_name', '', 'STRING', 'SMS', 'Tencent Cloud SMS signature name', false),
('sms.tencent.template_id', '', 'STRING', 'SMS', 'Tencent Cloud SMS template ID', false)
ON CONFLICT (config_key) DO NOTHING;
