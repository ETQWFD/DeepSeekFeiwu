# QISAI V5.31

Android AI 工作台：对话、真实生图、视频、终端、插件、公共聊天与本地 GGUF 模型。

- 应用名：**QISAI**
- package：`com.shuochen`（保持升级兼容）
- versionName：`QISAI_V5.31` / versionCode `37`
- 最新 APK：`QISAI_V5.31.apk`（198,302,517 字节，约 189 MB）
- Release：https://github.com/ETQWFD/QISAI/releases/latest
- 官网：https://etqwfd.github.io/QISAI/
- 云仓库：https://github.com/ETQWFD/QISAI-Cloud
- 社区仓库：https://github.com/ETQWFD/QISAI-Community
- 媒体仓库：https://github.com/ETQWFD/QISAI-Media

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
