# 湖师大文理助手（CampusAssistant）

面向本校全体学生的原生 Android 校园 App（Kotlin + Jetpack Compose）。当前包含四个模块：

| 模块 | 状态 | 说明 |
| --- | --- | --- |
| 课表 | ✅ 已完成 | 登录本校教务系统（正方 V-9.0，`http://221.233.125.126:8094/`）获取课表；**今日课表 / 总课表**、今日与总课表均显示时间/教室/教师、滚轮校准第 1 周周一、**作息时间可自行调整并可增删节次（最多 16 节，适配早/晚自习）**、**课程可手动新增/修改/删除（点击空白格即可在该星期/节次添加，本地保存，刷新不覆盖）**、按周切换学期与周次、单双周、连堂、同时段多门课分栏、本地离线缓存、手动刷新 |
| 趣智校园 · 洗澡 | ✅ 已完成 | 登录趣智校园（接口基于参考项目 B 核实）；扫码/常用设备、一键开启/结束用水、余额、进行中状态、本次消费；确认弹窗、防重复点击、超时先查状态 |
| 趣智校园 · 饮水机 | ✅ 已完成 | 学校饮水机扫码/蓝牙后在支付宝「趣智校园」小程序使用：应用内「趣智校园 → 饮水」提供说明与「打开支付宝扫一扫」快捷入口（v0.8.1 起不再调用 HTTP 开关接口、不保存饮水订单） |
| 寝室电费（易校园） | ✅ 已完成 | 易校园扫码授权登录（仅此一种方式）；选择校区→楼栋→楼层→房间；显示剩余电量、金额余额、更新时间；**记录历史读数并绘制电费变化曲线**；历史按账号与寝室隔离保存在本机；趣智校园余额改为 `money` 优先（缺失时充值+赠送合计）并在缺失/失败时显示「¥—」 |
| 界面重做（v0.5.0） | ✅ 已完成 | iOS 风格视觉：浅色/深色跟随系统、全屏渐层背景、半透明玻璃卡片、悬浮玻璃底部导航栏（胶囊指示器弹簧滑动）、胶囊按钮与分段控件；全部四个页面与扫码页同步更新 |
| 取件码快捷入口（v0.5.0，v0.6.0 精简） | ✅ 已完成 | 「我的」页取件码卡片只保留拼多多的 2 个快捷按钮（身份码 / 待取快递），调用官方 App 公开深链跳转，未安装时回退官方网页；不联网、不采集信息 |
| 反馈修订（v0.6.0） | ✅ 已完成 | 课表支持 1–16 节、点击空白格添加课程、作息时间可增删节次（可写晚自习）；趣智校园新增「蓝牙搜索附近设备」（扫描名称含 KLCXKJ-Water 的设备，8 秒超时）；余额卡不再展示充值/赠送明细；取件码只保留拼多多；易校园只保留扫码登录，修复「rows 在 data 内」时的解析错误 |
| 稳定性与隐私修补（v0.5.1） | ✅ 已完成 | Android Lint 0 错误；补齐 `<queries>`（修复 Android 11+ 取件码深链无法解析到官方 App 的问题）；显式关闭云备份/设备迁移（`dataExtractionRules` + `backup_rules`）；启动图标增加单色版本并移除旧 PNG；扫码页关闭图标改矢量、文案入资源；移除未使用的 `ScreenTitle` 组件与扫码页横竖屏锁定 |

> 未添加任何未经确认的功能（无广告、无统计上报、无后台自动任务、无推送）。

## 文档

- [第一步分析报告](docs/step1-analysis.md)：参考项目 A/B 核对结果、本校教务系统实际接口分析、技术方案与确认项
- [模块一：课表](docs/module1-课表.md)
- [模块二：洗澡](docs/module2-洗澡.md)
- [模块三：饮水机](docs/module3-饮水.md)
- [模块四：寝室电费 + 余额修复](docs/module4-电费.md)
- [模块五：界面重做 + 取件码快捷入口（v0.5.0）](docs/module5-ui-pickup.md)
- [打包 APK 方法与使用说明](docs/packaging-and-usage.md)
- [iOS 版构建与运行说明（Capacitor，v0.8.0）](docs/ios-build.md)

## iOS 版（Capacitor，v0.8.0）

同一套功能已提供 iOS 版，源码位于 `ios/`：React 19 + Vite 实现页面与数据层，Capacitor 9 封装为 Xcode 工程（`ios/ios/App/App.xcodeproj`），原生能力由 `CampusNativePlugin.swift` 提供（Keychain 安全存储、URLSession 网络、扫码、蓝牙搜索、易校园扫码回调、外链 / 版本 / 常亮）。与 Android 版互不影响，Android 构建流程保持不变。

```bash
cd ios
npm ci
npm run build
node scripts/web-smoke.mjs dist      # 可选：Headless Chrome 冒烟
npx cap copy ios                     # Windows 可执行；macOS 用 npx cap sync ios
```

在 macOS 上用 Xcode 打开 `ios/ios/App/App.xcodeproj`、设置签名 Team 与唯一 Bundle ID 后即可在真机运行；完整步骤、权限说明与已验证 / 未验证范围见 [iOS 版构建与运行说明](docs/ios-build.md)。

没有 Mac 时，可以用 `ios-xtool/`（给 [xtool](https://github.com/xtool-org/xtool) 用的 SwiftPM 工程）在 Windows 的 WSL2 里构建未签名 IPA，步骤见 [iOS 版构建与运行说明](docs/ios-build.md) 第八节。v0.8.2 已用这种方式产出并随 GitHub Release 发布：`campus-assistant-ios-v0.8.2-unsigned.ipa`（未签名，需用 Sideloadly / AltStore 自签后安装）。

## 快速编译

环境：JDK 17、Android SDK Platform 35、Gradle 8.9（工程自带 wrapper）。依赖仓库已配置阿里云 Maven 镜像。

```bat
set JAVA_HOME=C:\Users\admin\campus-toolchain\jdk\jdk-17.0.2
set ANDROID_HOME=C:\Users\admin\campus-toolchain\android-sdk
cd campus-app
gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

- 单元测试共 **99 例**（课表解析 15、课表手动修改/作息校验 15、趣智加密 3、趣智网络 10、洗澡/饮水控制器 14、设备分类 5、文案 2、余额解析 3、电费解析 11、电费网络 11、扫码回调服务 8、蓝牙扫描规则 2），`gradlew.bat :app:testDebugUnitTest` 可单独运行。
- 调试包产物：`app/build/outputs/apk/debug/app-debug.apk`。
- 发布签名打包步骤见 [打包 APK 方法与使用说明](docs/packaging-and-usage.md)。

> `local.properties` 仅记录本机 Android SDK 路径，不随源码包分发；换机器时删除或重新生成即可。

## 目录结构

```
campus-app/
├── app/src/main/java/com/campus/assistant/
│   ├── CampusApp.kt                 应用入口（初始化加密存储与仓库容器）
│   ├── MainActivity.kt
│   ├── core/
│   │   ├── security/                SecureStore（EncryptedSharedPreferences）、UserStore（按用户隔离目录）
│   │   └── util/                    ScheduleParsing.kt（周次/节次解析、网格布局）、PeriodTimes.kt（节次作息时间）
│   ├── data/
│   │   ├── edu/                     EduClient / EduModels / EduRepository（本校教务接口）
│   │   └── qzxy/                    QzxyApi / QzxyClient / QzxyCrypto / QzxyModels / QzxyRepository /
│   │   │                            ShowerController（状态机）/ DeviceKind（洗澡·饮水分类）
│   │   └── electricity/             ElectricityClient / Models / Parsing / QrAuth / QrServer / Repository（易校园电费）
│   └── ui/
│       ├── AppRoot.kt               底部导航（课表/趣智校园/电费/我的）
│       ├── schedule/                课表界面与 ViewModel（今日课表 / 总课表 / 滚轮校准）
│       ├── qzxy/                    趣智校园合并页（一次登录，洗澡/饮水切换）、BleScanner（蓝牙搜索附近设备）
│       ├── usage/                   洗澡+饮水共用控制层（UsageViewModel / UsageScreen / UsageStrings）
│       ├── shower/、water/          两个模块的薄封装
│       ├── scan/                    CameraX + ML Kit 扫码页（玻璃风格取景框）
│       ├── electricity/             电费页（登录、寝室选择、余额卡、历史折线图）
│       ├── components/CampusUi.kt   通用玻璃 UI 组件（GlassCard / PillButton / GlassBottomBar 等）
│       ├── pickup/PickupLauncher.kt 取件码官方 App 深链快捷打开
│       └── theme/                   主题（iOS 风格浅色/深色色板、字体、圆角）
├── app/src/test/                    单元测试（MockWebServer、纯逻辑）
├── docs/                            各阶段文档
├── dist/                            交付物（源码压缩包、调试 APK）
└── analysis/                        第一步分析用的参考项目解压与验证脚本（不进入源码分发包）
```

## 隐私设计

- 教务、趣智校园与易校园账号凭据/会话（含 `shiroJID`）仅存于 Android Keystore 加密的 `EncryptedSharedPreferences`，只在本机；不向任何第三方上传。
- 每个用户的数据（课表缓存、常用设备、进行中订单、电费寝室选择与历史读数）保存在 `files/users/<账号 SHA-256>/`，互相隔离；退出登录清除该用户全部数据。
- 源码、测试、文档中不含真实账号、密码、Token、Cookie、姓名、学号、设备绑定信息；测试使用构造数据。
- 网络：仅允许 HTTPS；仅对本校教务 IP `221.233.125.126` 放行明文 HTTP（见 `res/xml/network_security_config.xml`）。不接入广告、统计、崩溃上报等第三方 SDK。

## 已验证的接口（摘要）

- **教务（正方 V-9.0）**：`POST /jwglxt/xtgl/login_slogin.html`（`csrftoken` + RSA PKCS#1 v1.5 加密后的 `mm`）；验证码接口 `/jwglxt/kaptcha`（失败后要求）；课表接口 `POST /jwglxt/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151`（`xnm` 学年、`xqm` 学期）。实测账号：2026-2027 学年第 1 学期 14 门课程。
- **趣智校园**：`POST /user/login`（密码 MD5 后 10 位大写）、`/account/wallet`（余额优先 `money`，缺失时 `accountRealMoney + accountGivenMoney`）、`/device/info/mac`、`/order/tcpDevice/downRate/rateOrder`、`/order/query/downRateResult`、`/order/tcpDevice/closeOrder`、`/order/closeOrder/result/query`、`/order/consumeOrder/result/query`、`/order/tcpDevice/query/rateOrder/using`、账单列表。详见 `docs/module2-洗澡.md`、`docs/module3-饮水.md`。
- **易校园（电费）**：`POST /app/electric/queryArea|queryBuilding|queryFloor|queryRoom`、`queryRoomSurplus`（标准）、`queryISIMSRoomSurplus`（表计结构）、扫码换码 `GET /app/login/getUser4Authorize` + 本机一次性回调 `127.0.0.1:6190/electricity-monitor/qr/callback/<token>`。依据参考项目实现，未用真实账号联调，详见 `docs/module4-电费.md`。

## 待真机确认项（不阻断编译）

- 趣智校园真实登录与开/关阀：开发环境未登录真实账号，仅按项目 B 源码及文档实现并用 MockWebServer 验证；首次真机联调若遇业务提示，按 `docs/module2-洗澡.md`、`docs/module3-饮水.md` 的“已知限制”提供脱敏返回记录即可适配。
- 饮水机自 v0.8.1 起改为打开支付宝扫一扫（`alipays://platformapi/startapp?saId=10000007`），由官方「趣智校园」小程序完成出水与计费；若后续确认小程序 appId，可使用已保留的 `AlipayLauncher.openMiniProgram` 直接跳转。
- 易校园扫码授权与电费接口按参考项目实现、仅通过 MockWebServer 单测，待真机确认；扫码授权需在同一台手机上用易校园扫码（回调在本机回环地址）。
- 教务系统访问受校园网/外网策略影响，如学校关闭外网访问需在校园网内使用。

## 发布到 GitHub 与在线更新（v0.7.6）

- 仓库：<https://github.com/YuXiaJianWen/campus-assistant>；已发布版本：<https://github.com/YuXiaJianWen/campus-assistant/releases/tag/v0.7.6>（release APK 已签名，SHA-256 随 Release 附 `SHA256SUMS.txt`）。
- 工程已包含 `.github/workflows/ci.yml`（push / PR 自动跑单测并构建 debug APK）与 `.github/workflows/release.yml`（推送 `v*` tag 自动签名构建 release APK、生成 `SHA256SUMS.txt` 并创建 GitHub Release）。
- App 启动时静默检查 GitHub 最新 Release，发现新版本弹窗提示；「我的」页可手动「检查更新」；下载后校验 SHA-256 与签名，再调用系统安装器。
- 一次性配置已完成：`gradle.properties` 已填 `UPDATE_GITHUB_OWNER=YuXiaJianWen`、`UPDATE_GITHUB_REPO=campus-assistant`；仓库 Secrets 已配置 `KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`（签名密钥仅保存在发布者本机 `C:/Users/admin/campus-release/`，勿提交到仓库）。
- 完整步骤见 `docs/github-release-and-update.md`。

## 下载页面

- 在线下载页（含真实下载次数统计）：<https://yuxiajianwen.github.io/campus-assistant/>（源码 `docs/index.html`，GitHub Pages 发布）。
- 下载方式：主下载为蓝奏云 <https://wwayw.lanzoub.com/ihRKc4l5pjvg>（密码 `6666`）；GitHub Releases 作为备用下载。

## 自动更新与公告（v0.8.0）

- **每次打开自动检测更新**：启动 / 回到前台触发一次检查（60 秒节流），发现新版本弹窗；「我的 → 检查更新」可手动触发。
- **应用公告**：启动时读取 `docs/announcements.json` 并校验 `docs/announcements.sig`（RSA-2048 + SHA-256，App 只内置公钥），未读公告弹窗，也可从「我的 → 公告」查看全部。
- **发布公告**：先配置仓库 Secret `ANNOUNCE_PRIVATE_KEY`（私钥内容，仅保存在发布者本机与 Actions Secret），再到仓库 Actions → **Publish announcement** → Run workflow 填写标题/正文/级别/置顶/有效天数即可；本地也可用 `python3 tools/announce.py add --title ... --body ... --key <private.pem>` 后提交。详见 `docs/github-release-and-update.md` 第七节。
- 自动更新与公告的隐私说明已同步到用户协议/隐私政策（GitHub 仅用于检查更新、读取公告与下载安装包，不携带账号或个人信息）。
