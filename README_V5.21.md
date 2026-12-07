# DeepSeek 飞物 V5.21

V5.21 重点修复“聊天支持文件太少”，同时保留 V5.20 的强制登录、许可协议、注销冷静期、自动同步和卡顿修复。

## 文件支持扩展

现在聊天输入栏的“文件”按钮支持：

- **PDF**：直接提取 PDF 正文文字（扫描件/纯图片 PDF 会提示无法提取）。
- **Office 新格式**：`pptx`、`docx`、`xlsx`。
- **Office 旧格式**：`doc`、`ppt`、`xls`、`wps`、`et`、`dps`（二进制格式，尽力提取文字，可能不完整）。
- **开放文档**：`odt`、`ods`、`odp`。
- **电子书**：`epub`。
- **压缩包**：`zip`、`tar`、`tar.gz`、`tgz`、`gz`。
- **富文本**：`rtf`。
- **图片**：从文件按钮选到 JPG/PNG/WebP/GIF/BMP/HEIC 时，会直接走图片发送流程。
- **文本/代码**：`txt`、`md`、`csv`、`tsv`、`json`、`xml`、`html`、`eml`、`vcf`、字幕、日志、常见编程语言等。
- **明确拒绝**：`.apk`、`.exe`、`.ipa`、`.app`、`.dmg`、`.msi` 等安装包。
- **暂不支持**：`.rar`、`.7z`（会提示先转成 ZIP）。

文件读取全部在后台线程进行，单个文件最大 30MB，提取文字会截断到约 2 万字符，避免卡死和无响应。

## 保留的账号能力

- 首次使用许可协议；必须登录/注册才能进入主界面。
- 新账号默认名称 `deepseek废物_第N个用户`，默认系统用户图标头像；名称可在设置里修改并同步云端。
- AI 会用账号名称称呼用户。
- 注销 7 天冷静期，确认按钮 6 秒倒计时；冷静期不能使用 AI，可在设置点“取消注销”恢复。
- 退出登录只退出本机，云端保留；换机登录同一账号恢复历史，不会误注册新号。
- 登录云请求放宽超时并自动重试，减少登录超时失败。

## 构建信息

- 包名：`com.shuochen`
- versionCode：`27`
- versionName：`deepseek_feiwu_V5.21`
- APK：`deepseek_feiwu_V5.21.apk`
- 大小：`180369673` 字节（约 172 MB）
- MD5：`a5f6f60bbe3369572c265bf520608a57`
- SHA-256：`e3f391566f3b895e4d54fdb62f8a2893609dc7c12184fa8052e9f787533f73b6`
- 签名：Android debug keystore，`apksigner verify` 通过
- 单元测试：111 个，0 失败

## 已知限制

- RAR/7Z 暂不解压。
- 旧版 `.doc/.ppt/.xls` 是二进制格式，文字提取可能不完整，建议另存为新格式。
- 扫描版 PDF 没有文字层时无法提取正文。
- GitHub Contents API 对超大聊天快照仍有单文件上限。
- 7 天注销到期删除依赖打开 App 或再次登录触发。

## 许可

- 本项目：Copyright (c) 2026 deepseek废物团队 / ETC，MIT
- 上游 StRCode：Copyright (c) 2026 StRYINL，MIT
