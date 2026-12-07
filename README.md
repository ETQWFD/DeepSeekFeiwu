# deepseek_废物 V5.22

一个把 AI 对话、生图、视频、终端、插件与本地工具装进手机的 Android 客户端。

## 下载

- 最新 APK：`deepseek_废物_V5.22.apk`（181,741,627 字节，约 174 MB）
- 支持 Android 8.0+，arm64-v8a / armeabi-v7a
- 官网：https://etqwfd.github.io/DeepSeekFeiwu/
- 云仓库：https://github.com/ETQWFD/DeepSeekFeiwu-Cloud

## V5.22 修复

- 登录页重做：品牌居中、邮箱 + 密码、无返回箭头和加密小字；点击后 iOS 风白色弹窗 + 蓝色 Windows 11 式圆环，老账号“登录中”、新账号“注册中”。
- 登录总超时 55 秒，失败有明确提示，不再永远卡在“登录中”。
- 云端大文件修复：`chats.enc` 超过 GitHub Contents API 1MB 时改走 `download_url` 下载原始字节，换机可恢复历史、图片和头像。
- 用户消息、图片、头像、AI 输出结束后自动同步；不需要手动点“同步”。
- 侧栏真正分组：置顶 / 今天 / 昨天 / 7 天内 / 更早；文件夹独立分组；修复点两次才进会话。
- 聊天代码块增加语言栏、圆角框、横向滚动和“复制”按钮。
- 底部三个按钮（相机/图片/文件）合并为一个圆形“+”，弹窗内选择拍照、上传图片、添加文件。
- 文件支持 PDF、pptx/docx/xlsx、doc/ppt/xls/wps、ODT/ODS/ODP、EPUB、ZIP/TAR/GZ/7Z/RAR、RTF、文本/代码；继续拒绝 APK/EXE/iOS 安装包。
- 终端 UTF-8 字符流读取，正确处理 `\r` 覆盖，修复中文乱码和进度条刷屏。
- 语音增加音调、沙哑程度、语速；QQ 机器人关闭时立即断开 WebSocket 并停止前台服务。
- 更新弹窗说明区可滚动，“立即更新”始终可点。
- 新增视频生成入口：内置免费 Flux 关键画面 + 本地 H.264 编码，生成 5 秒 MP4；用户配置视频接口时优先走用户接口（预留入口）。
- 新增模型市场：精选 ≤1GB GGUF，魔搭 / HuggingFace / 镜像三源，下载后自动导入本地 AI 运行时。
- 品牌统一为 `deepseek_废物`；默认新用户名 `deepseek废物_第N个用户`；官网只保留一个演示视频。

## 构建

```bash
./gradlew :app:assembleDebug
```

`local.properties` 需要自行配置 `BUILTIN_AI_*`、`CLOUD_GITHUB_TOKEN`、`CLOUD_REPO_OWNER`、`CLOUD_REPO_NAME`。公开仓库不包含任何令牌。

## 许可

- 本项目：Copyright (c) 2026 deepseek废物团队 / ETC，MIT
- 上游 StRCode：Copyright (c) 2026 StRYINL，MIT
