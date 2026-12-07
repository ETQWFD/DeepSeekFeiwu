# deepseek_废物 V5.24

一个把 AI 对话、生图、视频、终端、插件与本地工具装进手机的 Android 客户端。

## 下载

- 最新 APK：`deepseek_feiwu_V5.24.apk`（201,824,769 字节，约 192 MB）
- Release：https://github.com/ETQWFD/DeepSeekFeiwu/releases/latest
- 官网：https://etqwfd.github.io/DeepSeekFeiwu/
- 云仓库：https://github.com/ETQWFD/DeepSeekFeiwu-Cloud
- 支持 Android 8.0+，arm64-v8a / armeabi-v7a

## V5.24 新增

- 全量图标换成上传的黑色鲸鱼：桌面图标、圆形图标、启动页、侧栏品牌位、登录页、官网 icon/favicon 全部同步。
- 登录页按 StR AI 的版式重做，顶部只保留鲸鱼图标、`deepseek_废物`、邮箱/密码和黑色登录按钮，不再有返回箭头、加密小字或页面内“登录中”。
- 订阅页按豆包深色订阅页重做：免费/标准/加强/高级四个套餐，连续包月/包年价格卡，额度与权益列表，底部蓝色“立即升级”。支付尚未接入，点击只弹“无法完成购买”，不扣费、不改变账户。
- 模型市场加入“本地图片模型 · Local Dream 格式”：AnythingV5（二次元/插画）与 AbsoluteReality（写实）。下载 zip 后自动解压、校验 SD1.5 MNN 六件套并应用；应用后聊天生图优先在本机离线推理，失败才回退云端/免费通道。
- 本地图片引擎复用 Local Dream 的 `libstable_diffusion_core.so`，64 位默认 512×512，32 位默认 256×256，`sd15cpu`、Euler a、14/10 步、CFG 6.5。模型包约 1.2GB，首次加载需要 10–60 秒，解压需要约 2.5GB 临时空间。
- 文字模型继续直接加载 GGUF，不做 MNN 转码；模型市场原有 Qwen2.5、Qwen2.5-Coder、SmolLM2 保持可用。
- 修复本地图片模型完整性校验：缺少 `tokenizer.json`、`clip_v2/unet/vae_encoder/vae_decoder.mnn`、`pos_emb/token_emb.bin` 或对应 `.mnn.weight` 时不允许“应用”，并提示重新下载。
- 修复订阅页“立即升级”在未勾选协议时只弹 Toast 的死路，现在点击即弹“无法完成购买”说明。
- 保留 V5.23 的视频接口失败回退、权限中心、声音样本、应用日志、电池优化入口。

## V5.23 新增

- 视频接口：设置里可填完整 POST 地址、Key、模型名。兼容直接返回视频地址、返回 task_id 后轮询、直接返回 MP4、base64 视频；接口失败自动回退内置免费视频通道，不会卡住。
- 权限中心：相机、相册、通知、定位集中申请，实时显示已允许/未允许；应用日志和电池优化单独入口。文件继续走系统选择器，不需要存储权限。
- 声音样本：可录 6 秒或导入本地音频，试听、删除，并按样本估算朗读音调。样本只在本机，不上传云端；本机做的是音调适配，不是云端声纹克隆。
- 模型市场扩到 6 个 ≤1GB 模型：魔搭、HuggingFace、HF 镜像三源，新增 SmolLM2-360M；下载完成自动弹出校验并导入本地运行时。
- 模型采用 GGUF 原生加载，内置 llama.cpp 运行时直接读取，不再做 MNN 二次转码，少一层转换和额外内存。
- 自定义视频接口和内置通道共用同一个视频页，生成完成直接播放，视频保存在应用私有目录。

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
- 更新弹窗说明区可滚动，“立即更新”始终可点；GitHub API 限流时改用官网 `version.json`。
- 品牌统一为 `deepseek_废物`；默认新用户名 `deepseek废物_第N个用户`；官网只保留一个演示视频。

## 构建

```bash
./gradlew :app:assembleDebug
```

`local.properties` 需要自行配置 `BUILTIN_AI_*`、`CLOUD_GITHUB_TOKEN`、`CLOUD_REPO_OWNER`、`CLOUD_REPO_NAME`。公开仓库不包含任何令牌。

## 许可

- 本项目：Copyright (c) 2026 deepseek废物团队 / ETC，MIT
- 上游 StRCode：Copyright (c) 2026 StRYINL，MIT
- 本地图片引擎 Local Dream：Copyright (c) 2026 ET，MIT，详见 LICENSE-LocalDream
