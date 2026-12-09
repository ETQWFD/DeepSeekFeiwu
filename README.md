# QISAI V5.36

Android AI 工作台：对话、真实生图、视频、终端、插件、公共聊天与本地 GGUF 模型。

- 应用名：**QISAI**
- package：`com.shuochen`（保持升级兼容）
- versionName：`QISAI_V5.36` / versionCode `42`
- 最新 APK：`QISAI_V5.36.apk`（198,376,653 字节，约 189 MB）
- Release：https://github.com/ETQWFD/QISAI/releases/latest
- 官网：https://etqwfd.github.io/QISAI/
- 云仓库：https://github.com/ETQWFD/QISAI-Cloud
- 社区仓库：https://github.com/ETQWFD/QISAI-Community
- 媒体仓库：https://github.com/ETQWFD/QISAI-Media

## V5.36 模型市场显示修复

- 模型市场：未下载的文字模型与图片模型不再显示红色“删除”按钮，只有本地存在文件时才显示；已存在合法文字模型按钮显示“使用”，损坏文件显示“重新下载”。

## V5.35 生图限流 / 模型下载 / 聊天室修复

- 免费生图限流：遇到 402/429 读取 `Retry-After`，自动冷却一次（最多约 45 秒）后重试，不再让用户反复发“帮我生成一张”；多张请求串行化，避免自己触发限流。
- 生图错误提示：限流返回二进制/JPEG 时不再把乱码塞进聊天，改为简洁可读提示；免费通道全部失败时保留“稍后重试/配置自己接口”的明确说明。
- 本地模型下载：多镜像自动切换；下载中断保留 `.part` 断点续传；完成后校验 GGUF 魔数和文件大小，半截文件/网页错误页不会导入；旧损坏文件点下载会自动重下。
- 模型加载：本地运行时先校验 GGUF，损坏文件给出“重新下载”提示，不再把 native 的模糊报错直接抛给用户。
- 公共聊天：GitHub Contents API 读取增加 no-cache 与时间戳，避免“消息已发但聊天室不刷新”；断线后 8–15 秒自动重连，首屏失败可点击重试。

## V5.34 全量换标 / 崩溃日志闭环 / 字体切换

- 全量换标：启动器、圆形图标、登录页、侧栏、启动图、关于页、模型列表、官网 header、favicon、apple-touch-icon 全部使用新 QISAI 标志，旧 DeepSeek 鲸鱼图标不再出现在软件内。
- 崩溃日志：未捕获异常时立即写入应用私有 `crash/`、公共 `Download/QISAI_crash/`，并自动复制完整堆栈到剪贴板；已登录时自动上传到私有云仓库 `user/<账号哈希>/log/`，文件名格式为 `yyyy-MM-dd_HH-mm-ss-SSS.log`（年-月-日_时-分-秒-毫秒）。
- 断网补传：上传失败保留本地 `.log` 与待传标记，下次启动约 2.5 秒后自动补传，成功后写 `.uploaded` 标记避免重复。
- 字体切换：设置 → 字体，可选「系统字体」或「内置网页字体（QISAI 同款）」；内置官网书法字体 `qisai_web.ttf`，首帧与页面恢复时统一应用，代码/终端等等宽区域保持等宽。
- 稳定性：保留 V5.32 的 `TaskRunService` 前台服务启动/停止状态机修复，避免 `RemoteServiceException: did not then call Service.startForeground()` 闪退；图片接口失败继续自动回退免费通道。

## V5.31 新图标 / V5.30 修复

- 品牌图标：换用全新 QISAI 图标，应用启动器、圆形图标、登录页、侧栏、启动图、关于页、官网 header、favicon、apple-touch-icon 全部替换。

- 数据管理：概览延迟到首帧后后台扫描；会话消息数改为一条 GROUP BY 查询；文件递归增加数量上限并跳过 `.git` / `node_modules`，解决打开黑屏、22 秒卡顿。
- 模型市场：卡片延迟到页面显示后构建，避免进入页面 8 秒无响应；本地模型加载线程降为后台优先级。
- 本地模型：启动自动恢复上次模型，路径失效时自动选 `models` 里最新 GGUF；设置页与模型市场新增显式“删除”按钮，删除后 unload 并清空配置。
- 公共聊天：发送改为本地乐观渲染，文字立即上屏；失败自动恢复输入；轮询在发送期间不覆盖本地气泡。
- 录音：输入栏与录音浮层改用自绘麦克风矢量图标，不再用 emoji。
- 生图：内置 Flux / Turbo / GPT Image 免费通道池，一个不可用自动换下一个；用户配置自己的图片接口后优先使用用户接口。
- 接口配置：图片、视频配置弹窗新增“删除此接口配置”，一键清空 URL/Key/模型并回到免费通道。
- 移除生图接口的“拉取模型列表”，模型名由用户手动填写，避免暴露提供商模型清单。
- 视频：未配置视频接口时用免费画面池生成关键帧 + 本地 H.264 编码；配置后优先用户接口；修复深色主题下输入框配色。
- 品牌：应用名、官网、Release、APK 文件名、GitHub 仓库统一为 QISAI；存储目录迁移到 `/storage/emulated/0/QISAI`，旧目录自动改名迁移。

## 构建

```bash
export JAVA_HOME=/path/to/jdk17
./gradlew :app:assembleRelease
```

签名沿用 debug keystore，便于直接安装升级。Release 关闭 R8 与资源缩减，避免 Gson 泛型签名和动态图标被裁掉。

## License

MIT · Copyright (c) 2026 QISAI 团队 / ETC
