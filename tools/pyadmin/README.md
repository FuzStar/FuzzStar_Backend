# PyAdmin 管理员扫码服务（独立测试模块）

本模块只处理项目管理员的通行证和扫码会话。它不签发社区 JWT，不自动授予 Spring 管理接口权限，不包含管理网页或手机端，也不改变主应用的安全配置。

## 本地验证

在本目录使用 Java 21、Maven 和 PowerShell。先运行 `mvn test dependency:copy-dependencies`。LocalTest 在临时目录生成测试身份，验证激活、扫码、双签名、重复提交、浏览器绑定、权限、撤销和退出。

在可信桌面执行 `.\Start.ps1 -Init`，首次签发 ROOT 一次性激活材料。关闭窗口后无法找回，24 小时内限成功激活一次。应用生成设备密钥，服务端保存替换后的公钥。后续登录使用设备签名。启动服务用 `.\Start.ps1`，仅监听本机 HTTPS 3009。测试证书需要客户端单独信任。不要提交 private 目录。

## 调用顺序

所有请求采用 POST /api/{操作}，JSON 请求体，X-Pass 为 FZ1。网页需同源 Origin，部署时需由同源代理提供独立网页。

- 手机调用 activate 获取激活挑战，使用 approve 提交含 next 的签名包。
- 浏览器调用 begin，展示 image 和核对码。owner 仅保留在发起端。手机通过 scan 获取挑战，核对后调用 approve。浏览器通过 wait 携带 id 和 owner 一次性领取会话，也可通过 cancel 放弃。挑战有效期 3 分钟。
- 登录后用 X-Session 传递会话，每次先请求 nonce，再将 nonce 放入操作请求体。会话有效期 15 分钟，重启后失效。
- me、logout、roster 支持已登录人员。ROOT 可用 list、issue、revoke 管理通行证。COMMUNITY 可看自己和 REVIEW，REVIEW 只看自己，AUDIT 可看撤销记录。

该模块使用单机文件和内存状态。上线前还需完成社区身份映射、审计、限流配置、证书管理与多实例状态一致性验证。
