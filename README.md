# AtelierP

> 原生 Kotlin + Jetpack Compose + Material 3 安卓 AI 绘画提示词图库、5 模式 ComfyUI 移动工作台与可配置社区发现客户端。
>
> **Native Android Offline-First Prompt Library, 5-Mode ComfyUI Studio & Configurable Discovery Client — Zero Hardcoding, ARM-Only Splits.**

- **项目主页 / Project Homepage**：<https://mokidor.github.io/AtelierP/>
- **安装包下载 / Releases**：<https://github.com/Mokidor/AtelierP/releases>
- **开源协议 / License**：[MIT + NO CLAUDE License (MITNC-1.0)](./LICENSE)（`SPDX-License-Identifier: LicenseRef-MITNC-1.0`）

---

## 核心特性 / Core Features

### 1. 离线提示词图库、工作流原生存储与双引擎 PNG 解析（Library）
- **离线优先与轻量列表投影**：基于 Room 原生持久化提示词、标签、基础模型、LoRA 权重、`workflowApiJson`、`workflowUiJson` 与结构化 `resourcesJson`；列表查询使用 SQL 轻量投影（`hasWorkflow` / `resourceCount`），超大工作流 JSON 绝不进入列表内存，滚动检索始终流畅。
- **一词多图与封面切换**：单条提示词关联多张本地作品图，支持设置封面、全屏缩放查看、对比参数及导出至系统相册（MediaStore）。
- **纯二进制 PNG 元数据解析**：内置零第三方依赖的纯 Kotlin PNG 块解析器，提取 `tEXt`、`iTXt`（支持未压缩与 zlib 压缩）与 `zTXt`，同时兼容 **A1111 参数文本块**与 **ComfyUI 节点图（`prompt` / `workflow`）**；64 位 Seed 以字符串高精度保留。
- **详情页原图工作流卡片与关联资源**：展示完整的原始 ComfyUI 工作流卡片（支持**直接按原工作流生图**、**推送至 ComfyUI 侧边栏** `/api/userdata/workflows%2F...`、以及预览 / 复制 / 导出 `.json`），并列出关联底模与 LoRA 下载卡片。
- **系统分享直达**：支持从相册或其他应用直接将单图、多图或文本分享导入到 AtelierP，并自动去重与解析元信息。

### 2. 5 模式原生 ComfyUI 工作台与原图工作流修补（Studio）
- **五种内置管线**：
  1. `Z_IMAGE_TURBO`：`UNETLoader` + `CLIPLoader (lumina2)` + `VAELoader` + `ModelSamplingAuraFlow` + `ConditioningZeroOut` + 锁定 `CFG = 1.0`。
  2. `FLUX_KREA`：`UNETLoader` + `DualCLIPLoader (flux)` + `VAELoader` + `FluxGuidance` + `ConditioningZeroOut`。
  3. `ANIME_SDXL_CHECKPOINT`：`CheckpointLoaderSimple` + `CLIPSetLastLayer (clipSkip)` + 正负提示词 + 多 LoRA 串联。
  4. `GENERIC_DIT`：`UNETLoader` + 单/双 `CLIP`（读取服务端实时 `clipType`）+ `VAELoader` + 可选 `shift` / `guidance` / 负向提示词开关。
  5. `CUSTOM_TEMPLATE`：导入自定义 ComfyUI **API 格式** JSON 模板，安全替换 12 项占位符（`{{POSITIVE}}`、`{{NEGATIVE}}`、`{{SEED}}`、`{{WIDTH}}`、`{{HEIGHT}}`、`{{STEPS}}`、`{{CFG}}`、`{{BATCH_SIZE}}`、`{{SAMPLER}}`、`{{SCHEDULER}}`、`{{IMAGE}}`、`{{DENOISE}}`），自动检测并拦截含 `nodes`/`links` 的 UI 导出格式并给出中文引导。
- **原图工作流自动载入与修补开关**：从带有原始工作流的提示词跳转生图时自动载入其工作流 JSON，提供**「套用本次提示词 / 随机 Seed / 尺寸 / 图生图参考图」**开关——开启时自动修补 `KSampler` / `RandomNoise` / `CLIPTextEncode` / `Empty*LatentImage` / `LoadImage` 节点，关闭时 **100% 原样复刻运行原始工作流**。
- **在线 LoRA 模糊匹配与缺失一键推送**：拉取服务端 `/api/models/loras` 后自动执行 LoRA 文件名模糊匹配并回填权重（显示 `已自动匹配 X/Y 个在线 LoRA`）；若检测到缺失 LoRA，弹出**「缺失 N 个 LoRA — 一键推送下载」**横幅，支持直推 ComfyUI 远端下载插件或一键复制文件名 / 打开下载链接。
- **文生图与图生图 + 后台续跑**：全模式支持图生图（`LoadImage` + `VAEEncode`，多 Batch 自动插入 `RepeatLatentBatch`）及多 LoRA 链式叠加；WebSocket 实时追踪执行节点与采样步数，WorkManager 驱动后台任务与进度通知，支持中断队列、释放显存与一键将成图及实际 Seed 回写至图库。

### 3. 可配置多站点发现榜、四维筛选与 7 源全通道资源解析（Discover）
- **完全用户自定义源**：不内置任何社区固定域名，用户可在设置页自由添加任意兼容 Civitai v1 接口规范的站点与可选密钥。
- **四维内容筛选 + 多页游标智能回填补齐**：支持媒体类型（全部 / 仅图 / 仅视频，兼容 `.mp4` / `.webm` / `.mov` 及接口 `type` 字段）与「有工作流 / 有提示词 / 有 LoRA」自由组合，并通过 **Jetpack DataStore Preferences** 持久化；内置多页游标智能回填补齐引擎，保证**不丢尾页、去重防死循环、partial failure 优雅降级**，并对模型前 8 张示例图自动优选最匹配条目。
- **7 源全通道 LoRA / 底模提取与并发回查**：从 `civitaiResources`、`additionalResources`、`Lora_N Model name/Strength/hash`、`resources` / `unmatchedResources`、`hashes`（`lora:` 前缀）、`meta.comfy`（涵盖 `Power Lora Loader (rgthree)` / `UNETLoader` / `CheckpointLoaderSimple`）及正文内联 `<lora:...>` 七大通道提取全部关联资源，并针对用户自配站点并发回查 `/api/v1/model-versions/{id}` 与 `/api/v1/model-versions/by-hash/{hash}` 补全模型名与下载信息（**零硬编码域名**）。
- **多层容错解析兜底**：对非标准 `meta.comfy` 自动执行清洗（将 `undefined` / `NaN` / `Infinity` 转为合法 `null`），支持 `postId` 双 `nsfw=true/false` 兜底查询，以及在接口缺失元信息时自动下载原图执行二进制 PNG `tEXt`/`iTXt` 兜底解析。
- **端到端工作流体验**：图片 / 模型 / 工作流三栏浏览，卡片醒目标注**「含工作流」**与**「N LoRA」**徽章；显式 NSFW 开关 + 默认高斯模糊遮罩；支持一键**「收录并用原工作流生图」**、一键收藏至图库或推送模型至 ComfyUI 远端下载插件。

### 4. 多站点管理、零硬编码安全与全局 NSFW 隐藏开关（Settings & Security）
- **零硬编码红线**：源码、资源与默认配置中**不包含任何预设 ComfyUI 地址、图床域名、发现站域名或 API Key**，所有版本/哈希回查与远端下载均严格发往用户自行配置的站点或服务器。
- **全局 NSFW 隐藏开关**：零硬编码任何特定站点域名，支持用户在发现站点配置中自主标记「NSFW 专属站」；开启全局隐藏开关后，自动隐藏标记站点及图库/生图历史中全部已生成、已收录的 NSFW 提示词与图片，关闭开关时完整显示（通过 Jetpack DataStore 持久化）。
- **本地加密凭据库**：所有 Token、账号密码与 API Key 均通过 Android Keystore（`androidx.security:security-crypto` 的 `EncryptedSharedPreferences`）加密存储于本机，且 `AndroidManifest.xml` 显式声明 `android:allowBackup="false"` 防止跨设备恢复破坏密钥库。
- **多鉴权与局域网友好**：支持 `NONE`、`Bearer`、`X-Api-Key`、`Basic`、`Custom Header` 五种鉴权方式，支持自建局域网 HTTP ComfyUI 节点（`usesCleartextTraffic="true"`）与在线能力探测（模型列表、`object_info`、`userdata`、远端下载器目录）。
- **最小权限与脱敏备份**：使用系统 Photo Picker 与 MediaStore，**不申请** `READ_EXTERNAL_STORAGE` / `WRITE_EXTERNAL_STORAGE`；JSON 导入导出备份自动剥离全部密钥与密码。

---

## 架构与目录结构 / Architecture

AtelierP 采用三层 Clean Architecture 分层，核心领域逻辑完全不依赖 Android Framework，可在 JVM 上快速执行全部单元测试：

```text
AtelierP/
├── app/
│   ├── build.gradle.kts                  # AGP 8.7.3 · Compose · KSP · ARM-only ABI splits · Signing
│   ├── proguard-rules.pro                # R8 keep rules (Room, kotlinx.serialization, OkHttp, Coil 3, WorkManager, Tink)
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml       # INTERNET / ACCESS_NETWORK_STATE / POST_NOTIFICATIONS + Share Filters + FileProvider
│       │   ├── res/                      # Material 3 DayNight base theme, adaptive vector icon, FileProvider paths
│       │   └── java/com/mokidor/atelierp/
│       │       ├── domain/               # Pure Kotlin: models, repository interfaces, PNG/A1111/ComfyUI/7-source parsers, 5-mode builder/patcher, 4D filter matcher, NSFW detector, error mapper
│       │       ├── data/                 # Room DB, DataStore Preferences, OkHttp HTTP/WS + multi-page backfill client, WorkManager worker, EncryptedSharedPreferences, MediaStore/File storage, JSON backup
│       │       └── ui/                   # Jetpack Compose + Material 3: theme, library, studio, discover, settings
│       └── test/                         # JVM unit tests on JUnit 5 + Vintage Engine
├── docs/                                 # GitHub Pages static homepage (https://mokidor.github.io/AtelierP/)
├── .github/workflows/
│   ├── android-build.yml                 # CI tests, ARM-only debug APKs & signed Release APKs + GitHub Release
│   └── pages.yml                         # GitHub Pages automatic deployment from docs/
├── gradle/libs.versions.toml             # Gradle Version Catalog
├── keystore.properties.example           # Local release signing template (no secrets)
└── LICENSE                               # MIT + NO CLAUDE License (MITNC-1.0)
```

### 技术栈 / Tech Stack
- **Language & Build**：Kotlin `2.0.21` · Gradle Wrapper `8.10.2` · AGP `8.7.3` · KSP `2.0.21-1.0.28` · JDK 21 (JVM Target 17)
- **UI**：Jetpack Compose (BOM `2025.02.00`) · Material 3 · Navigation Compose `2.8.5` · Coil 3 (`3.0.4`) · **Zero WebView**
- **Data & Background**：Room `2.6.1` · DataStore Preferences `1.1.1` · OkHttp `4.12.0` · `kotlinx.serialization` `1.7.3` · Coroutines `1.9.0` · WorkManager `2.10.0` · Security Crypto `1.1.0-alpha06`
- **Testing**：JUnit 5 (`5.11.3`) + Vintage Engine (`5.11.3`) + JUnit Platform Launcher (`1.11.3`) · Coroutines Test · OkHttp MockWebServer
- **Android SDK**：`minSdk = 26` (Android 8.0) · `compileSdk = 35` · `targetSdk = 35` (Android 15)

---

## ARM 专属三包分发策略 / ARM-Only ABI Splits

AtelierP 明确仅支持 `arm64-v8a` 与 `armeabi-v7a`，并同时通过 `splits.abi`、`packaging.jniLibs.excludes` 及 CI 阶段 `unzip -l` 审计彻底排除 `x86`、`x86_64`、`armeabi`、`mips*`、`riscv64`：

| 产物文件名 | 架构 | 说明 |
| --- | --- | --- |
| `app-arm64-v8a-{debug\|release}.apk` | `arm64-v8a` | **推荐**，适配绝大多数现代 64 位 ARM 安卓设备 |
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
  3. 生成 `SHA256SUMS.txt`，上传 Workflow Artifacts 并自动创建/更新 GitHub Release。

如需配置**永久发布签名**（确保不同版本间支持覆盖安装升级），请在仓库 **Settings → Secrets and variables → Actions** 中添加以下 4 个 Secrets：

| Secret 名称 | 说明 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | 密钥库文件的 Base64 编码（例如 `base64 -w 0 release.keystore`） |
| `KEYSTORE_PASSWORD` | Keystore 密码 |
| `KEY_ALIAS` | 签名 Key 别名 |
| `KEY_PASSWORD` | 签名 Key 密码 |

### 2. GitHub Pages 项目主页（`.github/workflows/pages.yml`）
- 仓库 `docs/` 目录包含无构建依赖的纯静态项目主页，自动部署至 <https://mokidor.github.io/AtelierP/>。
- 页面支持明暗主题切换、四模块交互预览，并自动通过 GitHub Releases API 获取最新版本的 `arm64-v8a` / `armeabi-v7a` / `universal` APK 直链与 `SHA256SUMS.txt`。
- 仓库管理员只需在 **Settings → Pages → Build and deployment → Source** 中选择 **GitHub Actions** 即可启用自动部署。

---

## 开源协议 / License

本项目采用 **MIT + NO CLAUDE License (MITNC-1.0)**（`SPDX-License-Identifier: LicenseRef-MITNC-1.0`），`Copyright (c) 2026 Mokidor`。

完整协议条款请参阅仓库根目录下的 [LICENSE](./LICENSE) 文件。
