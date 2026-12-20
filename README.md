# MoonBazaar for Android

MoonBazaar 非官方 Android 客户端，支持 Android 10（API 29）及以上版本。界面使用 Jetpack Compose 和 Material 3，登录与问卷填写使用内嵌 WebView。

**当前版本以官网直连为主。** 首次使用时，在首页点击登录，通过 [MoonBazaar 官网](https://moonbazaar.xyz/login) 完成登录。日常使用无需自行部署 Cloudflare Worker。项目仍保留部分旧版 Worker 会话逻辑，详见[登录与多账号](#登录与多账号)。

[功能概览](#功能概览) · [登录与多账号](#登录与多账号) · [构建与测试](#构建与测试) · [打包与签名](#打包与签名) · [代码导航](#代码导航) · [常见问题](#常见问题)

## 功能概览

从左侧边栏切换七个页面。侧边栏下方是账号列表，可添加、切换或退出账号。

| 页面 | 当前功能 |
| --- | --- |
| 首页 | 查看可用 GC、账户信息和账号状态。官网返回封禁页时显示原因和时间等信息。 |
| 问卷 | 按提供商筛选，再按推荐、金额、耗时或好评排序。通过内嵌浏览器填写问卷并查看结果。 |
| 交易 | 分页查看交易流水，包括时间、说明及 GC 收支。 |
| 兑换 | 可输入兑换码，实际兑换需在官网完成。 |
| 邀请 | 查看邀请人数、累计佣金和邀请明细，复制邀请链接。 |
| 提现 | 查看提现方式和商品。App 内的表单不会向官网提交提现申请。 |
| 游戏 | 查看抽奖房间、加入房间、手动抽奖，或进入自动抽奖页面查看运行记录。 |

### 兑换、提现与游戏的区别

- **兑换和提现**：点击 App 内的按钮不代表申请已送达。请在官网完成操作，并以官网记录为准。
- **游戏**：房间页面约每 3 秒更新一次状态。加入房间和抽奖会向官网发起实际请求，可能改变账户余额。自动抽奖页支持手动停止、按盈亏条件停止，以及复制、导出和清空日志。页面中的「安全」「危险」是模式名称，两种模式都可能损失 GC。
- **账号被封禁时**：问卷、兑换、邀请、提现和游戏页会显示封禁提示，首页可查看官网返回的原因。

## 登录与多账号

1. 在首页选择登录，或从侧边栏添加账号。App 在 WebView 中打开官网登录页。
2. 登录成功后，App 将官网 Cookie 保存到对应账号，选中该账号并重新加载数据。首页、交易、邀请、提现商品和游戏由 `SiteApi` 访问官网；问卷列表由 `MoonRepository.siteSurveys()` 直接读取官网数据。
3. App 启动及返回前台时会尝试刷新登录状态。进程存活期间，`SiteRefresh` 约每 45 分钟尝试刷新一次。系统结束进程后，定时任务也会停止。
4. 切换账号时，`MainViewModel` 取消旧账号任务、停止自动抽奖并清空页面状态。异步请求返回后会检查账号是否仍然匹配，避免旧结果覆盖新账号的数据。

**本地存储**：`Session` 将账号列表加密后保存到 `SharedPreferences`，加密密钥由 Android Keystore 管理。清除应用数据或密钥失效后需要重新登录。反馈问题时，请遮盖 Cookie、令牌及个人账户信息。

**旧版 Worker 兼容**：代码中仍有 `MoonWorkerApi`、登录回调处理、`fetchMbToken()` 和退出时的 Worker 会话清理逻辑。官网登录状态取决于账号的官网 Cookie，获取 Worker 令牌并非加载上述官网页面的前置步骤。

## 构建与测试

在 Android Studio 中打开包含 [settings.gradle.kts](settings.gradle.kts) 和 Gradle Wrapper 的项目目录，完成 Gradle 同步后选择一个 Debug 变体运行。以下命令均以**本 README 所在目录**为工作目录。

| 项目 | 配置 |
| --- | --- |
| 应用 ID | `top.witzzz.moonbazaar` |
| Android SDK | `minSdk 29`、`compileSdk 37`、`targetSdk 37` |
| 构建环境 | JDK 25（与 CI 一致）、Gradle Wrapper 9.5.0、AGP 9.3.2 |
| 界面与状态 | Kotlin、Jetpack Compose、Material 3、ViewModel、StateFlow |
| 网络与解析 | OkHttp、Android WebView、`org.json` |

依赖版本见 [版本目录](gradle/libs.versions.toml)，SDK、ABI 和签名设置见 [应用构建配置](app/build.gradle.kts)。

以 ARM64 真机为例，在 Windows PowerShell 中执行：

```powershell
# 构建 Debug APK
.\gradlew.bat :app:assembleArm64Debug

# 安装到已连接并开启 USB 调试的设备
.\gradlew.bat :app:installArm64Debug

# 运行该变体的 JVM 单元测试，无需连接设备
.\gradlew.bat :app:testArm64DebugUnitTest
```

Debug APK 位于 `app/build/outputs/apk/arm64/debug/`。使用 x86_64 模拟器时，可将任务名中的 `Arm64` 换成 `X8664`。macOS / Linux 使用 `./gradlew` 调用相同任务。

[单元测试](app/src/test/java/top/witzzz/moonbazaar) 覆盖账号存储、登录与回调规则、问卷筛选、URL 与结果解析，以及官网数据和抽奖结果解析。解析测试使用样例数据，实际页面仍需结合官网返回验证。

## 打包与签名

Windows 下可使用 [build_all.bat](build_all.bat) 交互式选择打包参数，也可以直接运行 Gradle 任务。支持以下四种 ABI 变体：

| 变体 | Release 架构 | APK 构建任务 |
| --- | --- | --- |
| `arm_all` | `arm64-v8a`、`armeabi-v7a` | `assembleArm_allRelease` |
| `arm64` | `arm64-v8a` | `assembleArm64Release` |
| `arm32` | `armeabi-v7a` | `assembleArm32Release` |
| `x8664` | `x86_64` | `assembleX8664Release` |

直接构建示例签名的 ARM64 APK：

```powershell
.\gradlew.bat :app:assembleArm64Release -PsignMode=demo -PversionName=1.1.11 -PversionCode=22
```

- `signMode=demo`：使用公开的示例签名，仅供测试。
- `signMode=custom`：使用自己的签名。通过本地 `keystore.properties` 或 Gradle 属性配置 `storeFile`、`storePassword`、`keyAlias` 和 `keyPassword`。真实签名文件、口令及其 Base64 副本应保留在版本库之外。
- `signMode=none`：直接调用 Gradle 时的默认模式，生成未签名的 Release APK，安装前需签名。

生成 AAB 时使用对应的 `bundle<变体>Release` 任务，例如 `bundleArm64Release`。`collectDist` 会将 `app/build/outputs/` 下已有的 APK 和 AAB 汇总到 `build/dist/`，其中可能包含先前构建的产物。

**版本号**：[本地打包脚本](build_all.bat) 和 CI 会读取 [gradle.properties](gradle.properties) 中的 `VERSION_NAME`、`VERSION_CODE`。直接运行 Gradle 时使用 `-PversionName` 和 `-PversionCode` 指定版本；省略时应用模块默认使用 `1.0` 和 `1`。

### GitHub Actions

[Android 构建工作流](.github/workflows/android-build.yml) 在 `main` / `master` 分支有新提交或收到指向这些分支的 Pull Request 时，默认构建全部四个变体的 Release APK。手动运行时可指定变体、APK/AAB 和版本号。

工作流使用示例签名，校验 APK 签名并上传构建产物到 Actions Artifacts。发布 GitHub Release 需要另行操作。

## 代码导航

主源码位于 [app/src/main/java/top/witzzz/moonbazaar](app/src/main/java/top/witzzz/moonbazaar)。排查页面问题时，可从对应的 Compose 界面开始，沿 `MainViewModel` 的加载函数找到数据来源。

| 关注点 | 入口文件 | 职责 |
| --- | --- | --- |
| 应用启动 | [MoonBazaarApp.kt](app/src/main/java/top/witzzz/moonbazaar/MoonBazaarApp.kt)、[MainActivity.kt](app/src/main/java/top/witzzz/moonbazaar/MainActivity.kt) | 初始化会话、管理生命周期、切换登录页和主界面 |
| 界面与状态 | [MoonApp.kt](app/src/main/java/top/witzzz/moonbazaar/ui/MoonApp.kt)、[MainViewModel.kt](app/src/main/java/top/witzzz/moonbazaar/ui/MainViewModel.kt) | 侧边栏、七个页面、状态更新和账号任务管理 |
| 登录与账号 | [LoginWebView.kt](app/src/main/java/top/witzzz/moonbazaar/ui/LoginWebView.kt)、[AppConfig.kt](app/src/main/java/top/witzzz/moonbazaar/data/AppConfig.kt) | 官网登录、站点地址、账号模型与持久化 |
| 会话刷新 | [SiteCookie.kt](app/src/main/java/top/witzzz/moonbazaar/data/SiteCookie.kt)、[SiteRefresh.kt](app/src/main/java/top/witzzz/moonbazaar/data/SiteRefresh.kt) | WebView Cookie 同步和登录状态刷新 |
| 官网数据 | [SiteApi.kt](app/src/main/java/top/witzzz/moonbazaar/data/SiteApi.kt) | 首页、交易、邀请、提现商品及游戏数据的请求与解析 |
| 问卷 | [MoonRepository.kt](app/src/main/java/top/witzzz/moonbazaar/data/MoonRepository.kt)、[SurveyWebView.kt](app/src/main/java/top/witzzz/moonbazaar/ui/SurveyWebView.kt) | 获取问卷、处理网页跳转及结果 |
| 游戏 | [AutoSpin.kt](app/src/main/java/top/witzzz/moonbazaar/ui/AutoSpin.kt) | 自动抽奖界面与日志管理，运行状态由 `MainViewModel` 管理 |

## 常见问题

**保存了账号，为什么还要求登录？** 本地账号记录可能仍在，但官网会话已经过期。尝试重新登录该账号；若多个页面同时提示封禁，请先查看首页的账号状态。

**为什么只有某个页面加载异常？** 部分数据来自官网 HTML，部分来自 JSON。官网改版后，可先对比对应解析器与最新返回格式，再补充去除个人信息的测试样例。

**为什么找不到通用的 `app-debug.apk`？** 项目按 ABI 划分构建变体，请在 `app/build/outputs/apk/<变体>/debug/` 中查找，或使用对应的 `install<变体>Debug` 任务直接安装。
