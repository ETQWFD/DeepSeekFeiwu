# DeepSeek 飞物

把一整个 AI 工作台装进手机。内置 DeepSeek-V4.1-Flash，真实生图、终端、插件与本地工具。

- 官网：[https://etqwfd.github.io/DeepSeekFeiwu/](https://etqwfd.github.io/DeepSeekFeiwu/)
- 最新版：V5.17（versionCode 23）
- 平台：Android 8.0+，armeabi-v7a / arm64-v8a
- 下载：GitHub Releases

## 已实现

- 固定开发者身份：deepseek废物团队策划，ETC
- 账户与订阅页：普通账户默认；白银 / 黄金 / 至尊仅展示，点击提示开发者未开启
- 真实生图：未配置接口走免费 Flux；配置后优先用户接口，兼容 `/v1/images/generations`、`/sdapi/v1/txt2img`、`/generate`
- 8K 级输出：比例裁切、USM 锐化、长边 7680 输出
- 图片上传：1600px 长边、质量 90、EXIF 自动转正，减少模型识别歪图/糊图
- 检查更新：只检查本仓库 GitHub Releases
- 双 MIT：本项目 + StRCode，软件内「关于 → 开源许可」可查看

## 构建

```bash
export JAVA_HOME=/path/to/jdk17
./gradlew :app:assembleDebug
```

## 许可

MIT。详见 LICENSE、LICENSE-StRCode、NOTICE。
