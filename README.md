# AtelierP

> **v1.2.0** · 原生 Kotlin + Jetpack Compose + Material 3 安卓 AI 绘画提示词图库、5 模式 ComfyUI 移动工作台、全量工作流依赖自动同步与动态可配置社区发现客户端。
>
> **Native Android Offline-First Prompt Library, 5-Mode ComfyUI Studio, Full Workflow Dependency Auto-Sync & Dynamic Configurable Discovery Client — Zero Hardcoding, ARM-Only Splits.**

- **项目主页 / Project Homepage**：<https://mokidor.github.io/AtelierP/>（Editorial `genesis-docs` 风格双明暗主题站点）
- **安装包下载 / Releases**：<https://github.com/Mokidor/AtelierP/releases>
- **开源协议 / License**：[MIT + NO CLAUDE License (MITNC-1.0)](./LICENSE)（`SPDX-License-Identifier: LicenseRef-MITNC-1.0`）

---

## 核心特性 / Core Features

### 1. 离线提示词图库、工作流原生存储、精细化删除与双引擎 PNG 解析（Library）
- **离线优先与轻量列表投影（Room v1→v2 无损迁移）**：基于 Room 原生持久化提示词、标签、基础模型、LoRA 权重、`workflowApiJson`、`workflowUiJson`、结构化 `resourcesJson` 以及去重索引列（`canonicalSourceKey` / `workflowFingerprint`，通过 `MIGRATION_1_2` 无损升级）；列表查询使用 SQL 轻量投影（`hasWorkflow` / `resourceCount`），超大工作流 JSON 绝不进入列表内存，滚动检索始终流畅。
- **多选批量删除与精细化清理**：图库支持长按卡片或顶栏「多选」进入批量管理模式（全选 / 取消全选 / 批量删除并同步清理本地图片），单卡提供快捷菜单；详情页支持**「仅删除附带工作流（可选同时清空依赖清单）」**、逐条移除工作流依赖以及单图删除（自动切换剩余可用封面图）。
- **一词多图与封面切换**：单条提示词关联多张本地作品图，支持设置封面、全屏缩放查看、对比参数及导出至系统相册（MediaStore）。
- **纯二进制 PNG 元数据解析**：内置零第三方依赖的纯 Kotlin PNG 块解析器，提取 `tEXt`、`iTXt`（支持未压缩与 zlib 压缩）与 `zTXt`，同时兼容 **A1111 参数文本块**与 **ComfyUI 节点图（`prompt` / `workflow`）**；64 位 Seed 以字符串高精度保留。
- **详情页原图工作流卡片与实时依赖状态**：展示完整的原始 ComfyUI 工作流卡片（支持直接按原工作流生图、推送至 ComfyUI 侧边栏 `/api/userdata/workflows%2F...`、预览 / 复制 / 导出 `.json`），并实时比对 ComfyUI 全部模型目录，按 **`已安装` / `下载中` / `缺失` / `未知来源`** 标注 8 大类依赖，支持**「一键检测并下载全部缺失模型/编码器」**与未知来源**「手动粘贴下载链接」**直推。
- **系统分享直达与新建防重**：支持从相册或其他应用直接将单图、多图或文本分享导入到 AtelierP；手动新建保存前自动执行 4 级重复检测并弹出 4 项冲突处理对话框。

### 2. 5 模式原生 ComfyUI 工作台、全量 8 大类依赖自动同步与云端工作流管理（Studio）
- **五种内置管线 & 新架构智能路由**：
  1. `Z_IMAGE_TURBO`：`UNETLoader` + `CLIPLoader (lumina2)` + `VAELoader` + `ModelSamplingAuraFlow` + `ConditioningZeroOut` + 锁定 `CFG = 1.0`。
  2. `FLUX_KREA`：`UNETLoader` + `DualCLIPLoader (flux)` + `VAELoader` + `FluxGuidance` + `ConditioningZeroOut`。
  3. `ANIME_SDXL_CHECKPOINT`：`CheckpointLoaderSimple` + `CLIPSetLastLayer (clipSkip)` + 正负提示词 + 多 LoRA 串联。
  4. `GENERIC_DIT`：`UNETLoader` + 单/双 `CLIP`（读取服务端实时 `clipType`）+ `VAELoader` + 可选 `shift` / `guidance` / 负向提示词开关；内置新架构路由支持 **`MOSS`、`Anima`、`Chroma`、`HiDream`、`Lumina`、`LTXV`、`MiniMax`、`Ernie`** 等最新开源 DiT/视频底模。
  5. `CUSTOM_TEMPLATE`：导入自定义 ComfyUI **API 格式** JSON 模板，安全替换 12 项占位符（`{{POSITIVE}}`、`{{NEGATIVE}}`、`{{SEED}}`、`{{WIDTH}}`、`{{HEIGHT}}`、`{{STEPS}}`、`{{CFG}}`、`{{BATCH_SIZE}}`、`{{SAMPLER}}`、`{{SCHEDULER}}`、`{{IMAGE}}`、`{{DENOISE}}`），自动拦截含 `nodes`/`links` 的 UI 导出格式并基于 `contentFingerprint` 禁止重复保存相同内容模板。
- **全量 ComfyUI 工作流依赖自动提取（8 大类）**：联合解析 API 节点图、UI 工作流 `node.properties.models` 与 PNG 二进制兜底，全面识别**底模（`checkpoints`）、扩散模型（`diffusion_models`）、文本编码器（`text_encoders` / `clip`）、`VAE`、`LoRA`、`ControlNet`、放大模型（`upscale_models`）与 `CLIP Vision`（及 `embeddings`）**。
- **四级直链解析 + 全目录自动比对同步 + 远程下载插件深度适配**：
  1. **Tier 1**：直接保留工作流节点内置下载链接（如 `properties.models[].url`）；
  2. **Tier 2**：匹配内置开放权重标准目录（可在设置中自定义 Hub 地址及新增/覆盖任意条目）；
  3. **Tier 3**：通过用户自配发现站点并发反查版本 ID / 哈希；
  4. **Tier 4**：发现站点文件名反查 + 可配置公开权重索引源（`/api/models?search=...&expand[]=siblings` 精确文件名匹配）。
  与 ComfyUI 全目录（`/api/models/*` + `/api/object_info/*` 兜底）及活跃下载任务实时比对，完整对齐 `colab_model_downloader` 的 `subdir` 协议字段、中文状态进度解析（如 `45%` / `下载完成` / `已存在`）以及独立的提交失败展示与一键重试（不再将服务端提交失败误归类为「未解析」）；ComfyUI 离线或鉴权失败时优雅降级，绝不阻断本地收录。
- **原图工作流自动载入与修补开关**：从带有原始工作流的提示词跳转生图时自动载入工作流 JSON，提供**「套用本次提示词 / 随机 Seed / 尺寸 / 图生图参考图」**开关——开启时自动修补关键节点，关闭时 **100% 原样复刻运行原始工作流**。
- **ComfyUI 管理面板（三 Tab 控制台）**：支持**「状态与显存」**（GPU VRAM / 队列监控 / 释放显存 / 中断任务）、**「工作流管理」**（搜索并删除远端 ComfyUI `workflows/*.json` 与本地自定义模板）以及**「远程下载」**（按服务端能力动态显示）。
- **文生图与图生图 + 后台续跑**：全模式支持图生图（`LoadImage` + `VAEEncode`，多 Batch 自动插入 `RepeatLatentBatch`）及多 LoRA 链式叠加；WebSocket 实时追踪执行节点与采样步数，WorkManager 驱动后台生图与依赖同步任务。

### 3. 动态可配置多站点发现榜、精准检索、跨 Tab 联动与全链路防重（Discover）
- **完全用户自定义源 & 动态目录缓存（v1.2.0）**：不内置任何社区固定域名，用户可在设置页自由添加任意兼容开放社区 v1 接口规范的发现站点与可选密钥；自动拉取站点实时 `/api/v1/enums` 与 `/api/v1/tags?limit=40` 并通过 Jetpack DataStore 缓存 30 分钟，在「热门图片 / 模型推荐 / 工作流」三大 Tab 提供统一的三分区底模选择器（主流 / 热门社区 / 站点完整列表）。
- **全场景精准检索与类型双查询（v1.2.0）**：
  - 热门图片支持按 `baseModels` 筛选、`@author` / `#modelId` / `model:id` 精准语法检索，以及 5×100 多页游标题材/关键词智能扫描。
  - 工作流 Tab 采用 `Workflows` + `ComfyWorkflows` 双类型并发聚合查询，支持直接读取 `.json` 工作流并一键收录入本地图库或直推 ComfyUI。
  - 支持跨 Tab「查看示例图」、可点击底模/标签/作者筛选联动，以及「仅看未收录」一键过滤开关。
- **全链路 4 级防重复校验 & 4 项冲突弹窗**：
  - 严格按优先级比对 ① 跨镜像/NSFW 域名的规范来源键 `canonicalSourceKey` → ② 规范化 `sourceUrl` → ③ 忽略 `extra.ds` 视口坐标的 SHA-256 `workflowFingerprint` → ④ 规范化 `title + positive`。
  - 发现重复时弹出 4 项操作弹窗：**「打开已有条目」 / 「覆盖更新已有条目并补全工作流与依赖」 / 「删除已有条目」 / 「仍要作为新条目收录」**。
  - 收录带工作流作品后按开关自动触发后台 WorkManager 依赖同步，并在发现页实时弹出中文汇总提示。
- **实时「已收录 / 已导入 ComfyUI」徽标、快捷删与云端 `overwrite=false` 防冲突**：
  - 卡片与详情页实时标注**「已收录」**与**「已导入 ComfyUI」**徽标，并支持一键快捷删除已收录条目或直接删除 ComfyUI 云端工作流。
  - 推送工作流至 ComfyUI 时默认采用规范文件名 `source_<id>_<slug>.json` 并以 `?overwrite=false` 校验冲突（含 HTTP 409 拦截），冲突时提示**「强制覆盖重导」**或**「从 ComfyUI 删除该工作流」**。
- **四维内容筛选 + 多页游标智能回填补齐 + 7 源全通道提取**：媒体类型与「有工作流 / 有提示词 / 有 LoRA」自由组合并经 Jetpack DataStore 持久化；内置多页游标回填补齐引擎、非标准 `meta.comfy` 自动清洗、`postId` 双态兜底及 PNG 二进制兜底，并在详情页以中文类型徽标展示全部 8 大类工作流依赖。

### 4. 应用内智能自动更新、定制品牌视觉与零硬编码安全（Updater, Brand & Security）
- **定制工作室视觉（v1.2.0）**：全新 Banana 3 摊开画册 + A 字取景器暖象牙白自适应桌面图标（含 Android 13+ Material You `<monochrome>` 矢量图标与全密度 `mdpi`–`xxxhdpi` 圆形/圆角图标），以及配套的 Editorial `genesis-docs` 风格双明暗主题 GitHub Pages 官网（浅色配暖象牙画册图标、深色配暗夜曜石图标）。
- **智能路由应用内自动更新（代理/VPN 直连 + 国内 CDN 加速）**：
  - 自动探测 Android `TRANSPORT_VPN`、`ProxySelector` 与系统代理属性：**检测到代理/VPN 时优先直连 GitHub Releases**，**未检测到代理时自动走国内 CDN 加速前缀**，并支持 8 秒快速多节点故障转移与双向自动回退；用户可在设置中切换「自动 / 直连 / 国内 CDN」模式或填写自定义第一优先级 CDN 前缀。
  - 启动时按 6 小时静默节流检查（支持「跳过此版本」与开关控制），也可随时「立即检查更新」。
  - 按设备 ABI 自动匹配 `arm64-v8a` → `armeabi-v7a` → `universal` APK，流式显示下载进度并强制执行 **SHA-256 完整性校验**（不匹配立即拒绝并清理损坏文件），校验通过后经 `FileProvider` 拉起系统原生安装器（Android 8+ 自动引导「允许安装未知应用」权限）。
- **零硬编码红线**：源码、资源与默认配置中**不包含任何预设 ComfyUI 地址、图床域名、发现站域名或 API Key**（仅引用本应用自身的公开仓库 `Mokidor/AtelierP` 用于自更新），所有回查、索引搜索与远端下载均严格发往用户自配地址。
- **全局 NSFW 隐藏开关 & 本地加密凭据库**：支持自主标记「NSFW 专属站」并全局一键隐藏已标记站点及全部 NSFW 提示词/图片；全部 Token、密码与 API Key 经 Android Keystore（`EncryptedSharedPreferences`）加密存储，`android:allowBackup="false"` 保护密钥库；JSON 脱敏备份同样升级为 4 级防重与模板指纹去重。

---

## 架构与目录结构 / Architecture

AtelierP 采用三层 Clean Architecture 分层，核心领域逻辑完全不依赖 Android Framework，可在 JVM 上快速执行全部单元测试：

```text
AtelierP/
├── app/
│   ├── build.gradle.kts                  # AGP 8.7.3 · Compose · KSP · ARM-only ABI splits · v1.2.0 (versionCode=4)
│   ├── proguard-rules.pro                # R8 keep rules (Room, kotlinx.serialization, OkHttp, Coil 3, WorkManager, Tink)
│   ├── schemas/                          # Exported Room schemas (1.json + 2.json lossless MIGRATION_1_2)
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml       # INTERNET / ACCESS_NETWORK_STATE / POST_NOTIFICATIONS / REQUEST_INSTALL_PACKAGES + FileProvider
│       │   ├── res/                      # Material 3 DayNight base theme, Banana 3 open-book adaptive/monochrome/legacy icons, FileProvider paths
│       │   └── java/com/mokidor/atelierp/
│       │       ├── domain/               # Pure Kotlin: models, repository interfaces, 8-category WorkflowDependencyExtractor, OpenWeightsStandardCatalog, ComfyDependencyComparator, DeduplicationEngine, DiscoveryCatalogModels/ImageSearchSyntaxParser, UpdateUrlRouter, AppUpdateVersionComparator, PNG/A1111/ComfyUI parsers, 5-mode builder/patcher
│       │       ├── data/                 # Room DB v2 (MIGRATION_1_2), DataStore (filter / catalog 30-min cache / dependency sync / app update), OkHttp HTTP/WS + 4-tier ModelDownloadUrlResolver + ComfyModelSyncEngine + ModelSyncWorker + AppUpdateRepositoryImpl/ProxyDetector, WorkManager, EncryptedSharedPreferences
│       │       └── ui/                   # Jetpack Compose + Material 3: theme, library, studio, discover, settings, update (AppUpdateDialogHost & AppUpdateSettingsSection)
│       └── test/                         # JVM unit tests on JUnit 5 + Vintage Engine + MockWebServer
├── docs/                                 # GitHub Pages editorial homepage (https://mokidor.github.io/AtelierP/, light + dark icons)
├── .github/workflows/
│   ├── android-build.yml                 # CI tests, ARM-only debug APKs & signed Release APKs + SHA256SUMS.txt + release-manifest.json
│   └── pages.yml                         # GitHub Pages automatic deployment from docs/
├── gradle/libs.versions.toml             # Gradle Version Catalog
├── keystore.properties.example           # Local release signing template (no secrets)
└── LICENSE                               # MIT + NO CLAUDE License (MITNC-1.0)
```

### 技术栈 / Tech Stack
- **Language & Build**：Kotlin `2.0.21` · Gradle Wrapper `8.10.2` · AGP `8.7.3` · KSP `2.0.21-1.0.28` · JDK 21 (JVM Target 17)
- **UI**：Jetpack Compose (BOM `2025.02.00`) · Material 3 · Navigation Compose `2.8.5` · Coil 3 (`3.0.4`) · **Zero WebView**
- **Data & Background**：Room `2.6.1` (Schema v2 + `MIGRATION_1_2`) · DataStore Preferences `1.1.1` · OkHttp `4.12.0` · `kotlinx.serialization` `1.7.3` · Coroutines `1.9.0` · WorkManager `2.10.0` · Security Crypto `1.1.0-alpha06`
- **Testing**：JUnit 5 (`5.11.3`) + Vintage Engine (`5.11.3`) + JUnit Platform Launcher (`1.11.3`) · Coroutines Test · OkHttp MockWebServer
- **Android SDK**：`minSdk = 26` (Android 8.0) · `compileSdk = 35` · `targetSdk = 35` (Android 15)

---

## ARM 专属三包分发策略 / ARM-Only ABI Splits

AtelierP 明确仅支持 `arm64-v8a` 与 `armeabi-v7a`，并同时通过 `splits.abi`、`packaging.jniLibs.excludes` 及 CI 阶段 `unzip -l` 审计彻底排除 `x86`、`x86_64`、`armeabi`、`mips*`、`riscv64`：

| 产物文件名 | 架构 | 说明 |
| --- | --- | --- |
| `app-arm64-v8a-{debug\|release}.apk` | `arm64-v8a` | **推荐**，适配绝大多数现代 64 位 ARM 安卓设备（应用内自动更新优先匹配） |
| `app-armeabi-v7a-{debug\|release}.apk` | `armeabi-v7a` | 适配 32 位 ARM 设备 |
| `app-universal-{debug\|release}.apk` | `arm64-v8a` + `armeabi-v7a` | 仅包含 ARM 双架构的通用安装包（不含 x86 / x86_64） |

> 如需构建 Android App Bundle（AAB），可关闭 APK 分包开关以启用 `defaultConfig.ndk.abiFilters`：
> ```bash
> ./gradlew bundleRelease -PenableAbiSplits=false
> ```

---

## 本地构建与发布签名 / Local Build & Signing

### 环境要求
- OpenJDK 21
- Android SDK（Platforms API 35，设置 `ANDROID_HOME`）

### 常用命令

```bash
# 运行全部 JVM 单元测试
./gradlew test

# 构建 3 个 Debug APK（arm64-v8a / armeabi-v7a / universal）
./gradlew assembleDebug

# 构建 3 个 Release APK（有密钥时自动签名，无密钥时优雅降级为未签名包）
./gradlew assembleRelease
```

产物目录：
- Debug APKs：`app/build/outputs/apk/debug/`
- Release APKs：`app/build/outputs/apk/release/`

### 方式 A：使用本地 `keystore.properties` 签名（推荐本地开发）

```bash
cp keystore.properties.example keystore.properties
```

编辑 `keystore.properties`（已被 `.gitignore` 忽略，切勿提交到仓库）：

```properties
storeFile=path/to/your-release-keystore.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=YOUR_KEY_ALIAS
keyPassword=YOUR_KEY_PASSWORD
```

### 方式 B：使用环境变量签名

```bash
export KEYSTORE_FILE=/absolute/path/to/your-release-keystore.jks
export KEYSTORE_PASSWORD='YOUR_STORE_PASSWORD'
export KEY_ALIAS='YOUR_KEY_ALIAS'
export KEY_PASSWORD='YOUR_KEY_PASSWORD'

./gradlew assembleRelease
```

---

## GitHub Actions 自动构建、签名发布与 Pages / CI & Pages

### 1. 自动构建与 Release 发布（`.github/workflows/android-build.yml`）
- **Push / PR 到 `main`**：运行 `./gradlew test assembleDebug`，校验 3 个 Debug APK 存在且不含 `x86`/`x86_64` 原生库，并上传构建产物。
- **推送 `v*` 标签** 或 **手动触发 `workflow_dispatch`**（默认 `create_release=true`）：
  1. 检查仓库 Secrets：若已配置 `ANDROID_KEYSTORE_BASE64`，则解码并使用维护者正式密钥签名；若未配置，则自动使用 JDK `keytool` 生成临时 PKCS12 密钥对 APK 进行有效签名，确保产物可直接安装于 Android 设备并在 Release 说明中提示永久签名配置方式。
  2. 运行 `./gradlew test assembleRelease`，校验 3 个签名 Release APK 的存在性、ARM-only ABI 合规性及 `apksigner` 签名有效性。
  3. 自动生成 `SHA256SUMS.txt` 与轻量版 `release-manifest.json`（含 `tagName`、`versionName`、`publishedAt`、`releaseNotes` 与各 ABI APK 的大小、SHA-256 及下载链接，使应用内更新在无代理环境下可直接经国内 CDN 拉取清单与安装包而免受 GitHub API 速率限制），上传 Workflow Artifacts 并自动创建/更新 GitHub Release。

如需配置**永久发布签名**（确保不同版本间支持覆盖安装升级），请在仓库 **Settings → Secrets and variables → Actions** 中添加以下 4 个 Secrets：

| Secret 名称 | 说明 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | 密钥库文件的 Base64 编码（例如 `base64 -w 0 release.keystore`） |
| `KEYSTORE_PASSWORD` | Keystore 密码 |
| `KEY_ALIAS` | 签名 Key 别名 |
| `KEY_PASSWORD` | 签名 Key 密码 |

### 2. GitHub Pages 项目主页（`.github/workflows/pages.yml`）
- 仓库 `docs/` 目录包含无构建依赖的纯静态项目主页，自动部署至 <https://mokidor.github.io/AtelierP/>。
- 页面支持明暗主题切换、四模块交互预览，并自动通过 GitHub Releases API 获取最新版本的 `arm64-v8a` / `armeabi-v7a` / `universal` APK 直链、`SHA256SUMS.txt` 与 `release-manifest.json`。
- 仓库管理员只需在 **Settings → Pages → Build and deployment → Source** 中选择 **GitHub Actions** 即可启用自动部署。

---

## 开源协议 / License

本项目采用 **MIT + NO CLAUDE License (MITNC-1.0)**（`SPDX-License-Identifier: LicenseRef-MITNC-1.0`），`Copyright (c) 2026 Mokidor`。

完整协议条款请参阅仓库根目录下的 [LICENSE](./LICENSE) 文件。
