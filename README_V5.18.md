# DeepSeek 飞物 V5.18

- 版本：V5.18（versionCode 24）
- 包名：`com.shuochen`
- 开发者：deepseek废物团队策划，ETC
- 官网：https://etqwfd.github.io/DeepSeekFeiwu/
- 公开仓库：https://github.com/ETQWFD/DeepSeekFeiwu
- 云同步私有仓库：https://github.com/ETQWFD/DeepSeekFeiwu-Cloud
- QQ 群：1078799843

## 本版新增

1. **云同步（方案 A）**：邮箱 + 密码自动注册/登录，提交前必须完成滑块验证。
2. 登录后聊天记录、AI 接口配置加密上传到 GitHub 私有仓库；换设备登录同一邮箱可恢复。
3. 密码只在本机用于 PBKDF2WithHmacSHA256（120000 次）派生 256 位密钥；云端只保存 salt 与校验值，聊天和 AI 配置使用 AES/GCM/NoPadding 加密。
4. 首次启动展示云同步登录页，可直接“暂不登录，先离线使用”。
5. 设置页新增加入群聊、云同步入口；关于页新增 QQ 群与双 MIT 许可。
6. 官网顶部新增 GitHub 图标；hero 下载按钮旁新增“加入 QQ 群”。

## 云同步边界

- 同步内容：会话、消息文本、工具段、用户上传图片的 data URL、AI Base/Key/模型。
- 不同步：头像、已生成图片文件、导入原始 ZIP、视频文件；生成图片的本地路径换机后无效。
- 冲突策略：登录时以云端快照覆盖本地；暂不做双设备冲突合并。
- 仓库 Token 为账号级 OAuth Token，能访问该账号下仓库；泄露最坏可删除云端数据，但无法读取 AES-GCM 加密内容。

## 构建与校验

- APK：`deepseek_feiwu_V5.18.apk`
- 大小：约 164 MB
- MD5：`2aa312749638bd74feb1cc051bf05ed3`
- SHA-256：`510f06f90203d51e4659beca0a616264e6afa53db23b97eb5df06dc32026e847`
- 单测：111 tests / 0 failures
- 签名：Android debug keystore（可直接安装）
