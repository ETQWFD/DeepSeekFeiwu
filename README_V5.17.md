# DeepSeek 飞物 V5.17

- 版本：V5.17（versionCode 23）
- APK：`deepseek_feiwu_V5.17.apk`
- MD5：`faf97cd5cede2ca062e7a2f336a7949e`
- SHA-256：`bf5f39ecf9bb6a0df723ec6726c1599c3181c09f353e990a4e2467a6645ac21f`
- 官网：https://etqwfd.github.io/DeepSeekFeiwu/
- 公开仓库：https://github.com/ETQWFD/DeepSeekFeiwu
- 私有数据仓库：https://github.com/ETQWFD/DeepSeekFeiwu-Cloud
- Release：https://github.com/ETQWFD/DeepSeekFeiwu/releases/tag/v5.17

## 本轮完成

1. 固定开发者身份为「deepseek废物团队策划，ETC」，移除设置中的个性化入口，旧自定义提示词不再生效。
2. 设置新增「账户与订阅」：默认普通账户；白银 / 黄金 / 至尊（终身）仅展示，点击弹出 iOS 风格“开发者未开启此功能，只能使用普通账户”，不扣费。
3. 关于页新增「开源许可」，同时展示本项目 MIT 与 StRCode MIT。
4. 检查更新改为只检查 `ETQWFD/DeepSeekFeiwu` 的 GitHub Releases。
5. 生图：无用户接口时走免费 Flux；用户接口失败时兼容 `/v1/images/generations`、`/sdapi/v1/txt2img`、`/generate`；8K 级输出前加 USM 锐化。
6. 图片上传：长边 1600、质量 90、EXIF 自动转正；用户上传图片可点击全屏预览。
7. 内置 AI：默认 `https://api.hcnsec.cn/v1` + `DeepSeek-V4.1-Flash`，开箱可聊；密钥只从 `local.properties` 注入，未进入公开源码。
8. 官网：四张宣传图、完整录屏视频、完整 GIF、只保留一个 APK 下载按钮。
9. 私有仓库已建 `user/_template/ai.json` 与目录规范；公开仓库已上传源码、双 MIT、官网。

## 仍未启用（必须说明）

- 云端账号/跨设备同步：私有仓库已建，但 App 直连私有仓库必须内置仓库 Token；Token 可被逆向提取，等于所有用户聊天和内置密钥都可能被读/删。当前没有安全后端，所以没有把“登录/注册/跨设备”做成假功能。
- 邮箱+密码自动注册/登录、滑块验证：没有云端后端时只能做本机账户，不能跨设备，未接入。
- 视频生成/本地视频模型：没有找到稳定可用的免密钥视频 API；未用图片冒充视频。
- 视频上传预览：当前聊天链路只支持图片，视频未接入。

## 安全说明

内置 AI 密钥不在公开仓库/README/官网中，但为了“开箱即用”必须随 APK 下发，逆向 APK 仍可提取。要彻底隐藏密钥，必须改为服务端代理；这也会同时解决云端账号与跨设备同步。
