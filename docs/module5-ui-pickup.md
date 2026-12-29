# 模块五（v0.5.0）：全应用界面重做 + 取件码快捷入口

> 本版本不新增任何联网功能或数据采集；只做界面风格升级与一个纯本机跳转入口（取件码）。

## 1. 界面重做（iOS 风格）

### 1.1 设计目标与做法

- **设计语言**：参考 macOS / iOS 26 的「液态玻璃」与 iOS 系统设置页风格，但**不引入第三方液态玻璃库**（经核实 `io.github.kyant0:backdrop:2.0.2` 需要 Kotlin 2.4.21 + Compose 1.13.0，与本项目 Kotlin 2.0.21 + Compose BOM 2024.12.01 不兼容，升级风险大）。全部用 Compose 原生绘制实现：
  - 顶部/底部渐变亮边的半透明卡片（`GlassCard`）：半透明 `surface` 填充 + `Brush.verticalGradient` 高光描边 + 柔和阴影；
  - 悬浮式底部导航栏（`GlassBottomBar`）：68dp 高胶囊、半透明渐变底板 + 白色细描边 + 阴影；选中项用 Compose `Animatable` 弹簧（阻尼比 0.78 / 刚度 420）滑动一个水滴形胶囊指示器，按压时有 0.58/480 的弹性缩放与速度拉伸；图标在 21dp/23dp 间平滑过渡（`AnimatedContent`）；导航栏外侧内容会透出背景，形成玻璃层次。
  - 胶囊按钮（`PillButton`，52dp 高、全圆角、带 loading 圆环）、圆形玻璃图标按钮（`GlassIconButton`）。
- **颜色**：浅色模式 `primary #0A84FF`、`secondary #34C759`、`tertiary #FF9F0A`；深色模式 `primary #0A84FF`、`secondary #30D158`、`tertiary #FF9F0A`；背景采用系统分组色（浅 `#F2F2F7`，深 `#000000`）。外观自动跟随系统深浅色。
- **字体与圆角**：`CampusTypography` 自定义字号/字重（大标题 28sp Bold、页面标题 24sp Bold 等）；`CampusShapes` 统一圆角（卡片 24dp、按钮 52dp 胶囊等）。
- **背景**：每个页面根布局都包在 `CampusBackdrop` 中（浅色 `#F9FAFD → background → #EDF1FA`，深色 `#0B0E14 → #12141A → background` 的柔和渐变），让玻璃卡片的半透明层次可见。
- **覆盖页面**：课表（登录页、今日课表、总课表、确认弹窗按钮）、趣智校园（登录页、洗澡/饮水切换胶囊、余额卡、常用设备、进行中卡片、结果卡片）、寝室电费（登录卡片、余额卡、曲线卡、房间选择对话框）、我的（账号卡、取件码卡、隐私说明、退出按钮）、扫码页（圆角取景框 + 胶囊提示与按钮）。

### 1.2 涉及文件

| 文件 | 变更 |
| --- | --- |
| `ui/theme/Theme.kt` | 重写为 iOS 风格浅色/深色色板 + 自定义 Typography / Shapes |
| `ui/components/CampusUi.kt` | **新增**：`CampusBackdrop`、`GlassCard`、`PillButton`、`GlassIconButton`、`GlassBottomBar`、`GlassNavItem`、`ScreenTitle`、`SectionLabel`、`Motion` 等 |
| `ui/AppRoot.kt` | 重写布局：背景 + 4 个标签页 + 悬浮玻璃底栏；「我的」页改用玻璃卡片并新增取件码卡片 |
| `ui/schedule/ScheduleScreen.kt` | 登录页、标题、按钮、分段控件、课表提示条与课程卡片圆角/配色更新 |
| `ui/usage/UsageScreen.kt` | 登录表单、余额/设备/进行中/结果卡片、扫码与结束按钮统一为玻璃风格 |
| `ui/qzxy/QzxyScreen.kt` | 标题、刷新按钮、洗澡/饮水切换改为胶囊样式，切换带淡入淡出动画 |
| `ui/electricity/ElectricityScreen.kt` | 所有卡片改 `GlassCard`，标题、刷新、按钮统一风格 |
| `res/layout/activity_scan.xml` + `res/drawable/bg_scan_*.xml` | 扫码页取景框与提示/按钮改为圆角胶囊玻璃风格 |
| `ui/pickup/PickupLauncher.kt` | **新增**：取件码深链跳转 |

> 说明：`ActivityResultContracts` 与页面逻辑、ViewModel、数据层均未改变，本次仅涉及 UI 层与导航栏。

## 2. 取件码快捷入口

### 2.1 功能

在底部「我的」页的“取件码快捷打开”卡片中提供 7 个按钮：

| 按钮 | 目标 App | 说明 |
| --- | --- | --- |
| 拼多多身份码 | 拼多多 | 打开拼多多取件身份码页 |
| 拼多多待取快递 | 拼多多 | 打开拼多多待取快递列表 |
| 菜鸟身份码 | 菜鸟 | 打开菜鸟取件身份码页；支持在 App 未安装时尝试直接打开菜鸟 App 或有公开直达链接时跳转 |
| 淘宝取件码 | 淘宝 | 打开淘宝取件码页 |
| 淘宝待取快递 | 淘宝 | 打开淘宝待取快递列表 |
| 京东待取快递 | 京东 | 打开京东待取快递列表 |
| 小红书待取快递 | 小红书 | 打开小红书待取快递列表 |

### 2.2 实现方式

- 参考 `campus-app/analysis/pickup/pickup-code-launcher-main`（仅用作学习跳转 URI；其作者信息、应用名、图标等均未带入本工程）。
- `PickupLauncher.open(context, destination)`：
  1. 用 `Intent(ACTION_VIEW, uri).setPackage(packageName)` + `FLAG_ACTIVITY_CLEAR_TOP or SINGLE_TOP`（非 Activity 上下文加 `NEW_TASK`）尝试直达官方 App 对应页面；
  2. 若设备无该 App 或深链无响应：菜鸟等支持「未安装则尝试打开官方 App」的目的地会尝试 `getLaunchIntentForPackage` 打开官方 App 首页并提示“没有公开直达链接，已打开官方 App”；
  3. 再尝试带包名和不带包名的官方网页地址，由系统浏览器打开；
  4. 全部失败则提示“未找到可打开的 App 或页面，请先安装对应官方 App”。
- **完全本机**：不联网、不读取剪贴板/短信/通知、不申请额外权限、不采集任何取件信息。

### 2.3 已知限制

- 各电商 App 的深链并非公开稳定协议，官方 App 升级后可能改动或失效；此时会回退到官方网页版或提示手动打开官方 App 查看取件码。
- 若手机未安装对应 App，只能回退网页版（部分取件码需登录后才可见，网页版可能要求登录）。
- 拼多多/淘宝/京东/小红书的“待取快递”与“取件码”页面可能因账号状态、版本或地区不同而跳转到首页，这属于官方 App 行为，本 App 只负责转发跳转。

## 3. 测试步骤

### 3.1 自动化（已验证）

```bat
cd campus-app
set JAVA_HOME=C:\Users\admin\campus-toolchain\jdk\jdk-17.0.2
set ANDROID_HOME=C:\Users\admin\campus-toolchain\android-sdk
gradlew.bat :app:testDebugUnitTest :app:assembleDebug --offline
```

- 结果：`BUILD SUCCESSFUL`，单元测试 96 例全部通过（数据层/网络层/解析层逻辑未变，UI 改动不涉及断言）。
- 产出：`app/build/outputs/apk/debug/app-debug.apk`（约 43 MB）。

### 3.2 手工（建议在真机走一遍）

1. 安装 `dist/campus-assistant-v0.5-debug.apk`，首次打开观察底部悬浮导航栏、背景与卡片玻璃层次；切换系统深色模式确认颜色正常。
2. 依次进入四个标签页，确认标题、卡片、按钮、开关均正常显示，无文字截断或重叠（尤其是小屏手机与大字模式）。
3. 课表登录页输入框可正常弹出键盘，登录后总课表/今日课表滚动流畅，点课程弹详情正常。
4. 趣智校园页「洗澡 / 饮水」切换动画正常，登录表单可输入；余额、常用设备、进行中卡片显示正常。
5. 电费页选择寝室弹窗、余额卡、曲线卡显示正常。
6. 「我的」页点击每个取件码按钮：
   - 已安装对应官方 App 并登录：应跳到对应页面（若跳到首页属官方深链失效，见 2.3）。
   - 未安装对应 App：应弹出提示或打开官方网页。
7. 用 `adb logcat | grep -i campus` 观察无崩溃日志。

## 4. v0.6.0 更新：取件码只保留拼多多

- 因学校只用拼多多驿站，`PickupDestination` 精简为 `PINDUODUO`（一键打开拼多多身份码）与 `PINDUODUO_PENDING`（一键打开拼多多待取快递）两个入口，删除菜鸟、淘宝、京东、小红书入口；「我的」页取件码卡片现在只有两个按钮（拼多多身份码 / 拼多多待取快递）。
- `AndroidManifest.xml` 的 `<queries>` 只保留 `com.xunmeng.pinduoduo` 包名与 `pinduoduo` scheme（以及原有的浏览器/相机查询），不再查询其他电商 App。

## 5. v0.7.2 更新：统一页头与底栏留白

- 新增 `PageHeader` 统一四页（课表 / 趣智校园 / 电费 / 我的）标题的顶部间距、左右边距与右侧操作按钮位置（按钮间距 8dp、右边缘 16dp 与左边对齐）。
- `AppRoot` 内容区底部预留 `92.dp + navigationBars inset`，修复内容被悬浮底栏裁切的问题；`QzxyScreen` 的 Scaffold 内容内边距置零，避免标题偏低。
- 详见 `packaging-and-usage.md` 第六节。
