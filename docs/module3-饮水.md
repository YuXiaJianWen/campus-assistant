# 模块三：快捷饮水（已完成，可编译）

> 「校园助手」第三个模块：在模块二“洗澡”控制流程的基础上，抽象出洗澡/饮水共用的控制层（`ui/usage`），新增“饮水”页面，支持扫码或收藏常用饮水机、一键开启/结束出水、显示余额和本次消费。
> 本机已完成编译与单元测试：`BUILD SUCCESSFUL`，单元测试 **49/49** 通过（课表 15 + 趣智加密 3 + 趣智网络 10 + 洗澡/饮水控制器 14 + 设备分类 5 + 文案 2）。
> 说明：本次开发环境未登录真实趣智账号。饮水机的控制接口与洗澡完全一致（参考项目 B 的 `ShowerController` 不含设备类型分支），B 自身也注明**其所在学校没有直饮水机，饮水机控制流程未实机验证**；因此本模块的接口层未做任何猜测性扩展，仅在“开启前确认弹窗”里增加了可选的设备信息查询（`GET /device/info/mac`，B 的扫码绑定流程中实际调用过），查询失败不阻断开启。真机联调步骤见第 5 节。

## 1. 交付物

| 交付物 | 路径 |
| --- | --- |
| 完整工程源码 | `campus-app/` |
| 调试 APK（含课表+洗澡+饮水） | `campus-app/dist/campus-assistant-module3-debug.apk` |
| 源码压缩包 | `campus-app/dist/campus-app-module3-src.zip` |
| 本说明 | `campus-app/docs/module3-饮水.md` |
| 打包方法与使用说明 | `campus-app/docs/packaging-and-usage.md` |

### 新增 / 修改源码文件

| 文件 | 变更 | 职责 |
| --- | --- | --- |
| `data/qzxy/DeviceKind.kt` | 新增 | 设备类别枚举 `SHOWER / WATER` 与常用设备/进行中订单的按类别合并、过滤逻辑（`DeviceRecords`）；旧数据无类别时按洗澡处理 |
| `data/qzxy/QzxyModels.kt` | 修改 | `QzxyFavorite`、`ActiveOrder` 增加可空字段 `kind` |
| `data/qzxy/QzxyRepository.kt` | 修改 | 本机数据按类别存取：`favorites(kind)`、`addFavorite(fav, kind)`、`activeOrders(kind)`、`localFor(kind)`（返回只看到该类别订单的 `ShowerLocal` 适配器）；新增 `deviceInfo(snCode)` 透传 |
| `ui/usage/UsageStrings.kt` | 新增 | 洗澡/饮水两套文案（标题、扫码按钮、确认弹窗标题、结束按钮、结果标题等） |
| `ui/usage/UsageViewModel.kt` | 新增 | 两个页面共用的控制逻辑（登录、余额、扫码、常用设备、确认开启、结束、状态核对、结果摘要）；新增 `syncSession()` 同步两页会话；扫码/点收藏后向服务器查询设备信息补全弹窗（类型、预扣金额、在线状态），失败不阻断 |
| `ui/usage/UsageScreen.kt` | 新增 | 共用界面：登录页、余额卡（饮水用绿色系 `secondaryContainer`）、扫码按钮、常用设备横滑列表、进行中卡片（计时/预扣/自动关阀倒计时/结束按钮）、本次消费卡片、开启前确认弹窗（设备名称/序列号/类型/预扣/在线状态） |
| `ui/shower/ShowerViewModel.kt`、`ui/shower/ShowerScreen.kt` | 精简 | 改为对共用实现（`DeviceKind.SHOWER`）的薄封装，保留原类型名 `ShowerViewModel`、`ShowerUiState` |
| `ui/water/WaterViewModel.kt`、`ui/water/WaterScreen.kt` | 新增 | 饮水页入口（`DeviceKind.WATER`） |
| `ui/AppRoot.kt` | 修改 | 底部导航「饮水」接入 `WaterScreen`；切到「洗澡 / 饮水 / 我的」时同步趣智校园会话；「我的」页汇总两类设备的常用设备/订单数量并同时退出两个页面 |
| `ui/theme/Theme.kt` | 修改 | 深色主题补充 `secondaryContainer / onSecondaryContainer`（饮水余额卡用色） |
| `AndroidManifest.xml` | 修改 | 移除未使用的蓝牙/唤醒锁权限声明，仅保留网络、网络状态、相机 |
| `app/src/test/.../DeviceRecordsTest.kt`、`UsageStringsTest.kt` | 新增 | 设备分类隔离 5 例、文案 2 例 |

## 2. 已实现功能

1. **饮水机登录**：与模块二的洗澡共用同一个趣智校园登录会话。可在「饮水」页直接登录，也可在「洗澡」页登录后直接进入「饮水」页使用；在任一页面退出或登录过期，切换页面时会同步为未登录状态。
2. **扫码接水**：点击「扫码接水」→ 相机扫码（支持 `KLCXKJ-Water,...` 等设备码，清洗为 12 位十六进制序列号；也可手动输入设备码）→ 弹出确认弹窗。
3. **常用饮水机**：收藏的饮水设备横向列表，点击即进入确认弹窗；弹窗中可勾选/取消“设为常用设备”，卡片可删除。**洗澡设备与饮水设备分开保存**：在饮水页看不到洗澡的收藏，反之亦然。
4. **开启前确认**：弹窗显示设备名称（来自收藏记录或服务器 `deviceName`）、序列号、设备类型（若服务器返回 `bigTypeName`）、预扣金额、在线状态（若返回 `onlineStatusId`）；查询中显示“正在查询设备信息…”，查询失败仅提示原因、仍可继续开启。
5. **一键开启 / 结束出水**：
   - 复用模块二的状态机（`ShowerController`）：开启前先查设备实际状态；本人有进行中订单则恢复显示不重复下发；被他人占用时提示且不扣费；空闲时下发 `downRate` 并轮询 `downRateResult` 确认；
   - 结束调用 `closeOrder` 并轮询 `closeOrderResult`，再查询当月账单得到本次消费金额（查不到显示“账单生成中”，不编造金额）；
   - 进行中订单按类别独立保存：洗澡进行中不会显示在饮水页，反之亦然。
6. **状态展示**：余额（`accountRealMoney`）、进行中卡片（已用时间 `mm:ss`、预扣金额、自动关阀倒计时、结束按钮）、本次出水结果卡片（消费金额、设备、用时）。
7. **稳定性**：操作进行中禁用按钮防重复点击；网络超时先查服务器真实状态再决定提示，不盲目重试；登录过期自动重登一次，失败提示重新登录；设备离线/余额不足等显示后端中文提示；扫码页首次使用申请相机权限，被拒绝时可改用手动输入设备码。
8. **隐私**：趣智账号密码与会话只保存在 `EncryptedSharedPreferences`（Android Keystore 加密）；手机号只显示掩码；常用设备与订单保存在 `files/users/<手机号哈希>/`，不落盘明文手机号；无广告、无统计、无第三方上报；退出登录（「我的」→“退出全部登录并清除本机数据”）清除教务与趣智全部凭据和本机数据。

## 3. 编译方法（已在本机验证通过）

环境要求：JDK 17 + Android SDK（Platform 35）+ 工程自带 Gradle 8.9 wrapper。

```bat
set JAVA_HOME=C:\Users\admin\campus-toolchain\jdk\jdk-17.0.2
set ANDROID_HOME=C:\Users\admin\campus-toolchain\android-sdk
cd campus-app
gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`（本次构建 43,309,038 字节；SHA-256 见 `dist/` 同名文件旁的校验记录/打包时输出）。

## 4. 测试步骤

### 4.1 自动测试（已通过，49 例）

```bat
gradlew.bat :app:testDebugUnitTest
```

- `ScheduleParsingTest`（15）：课表解析、单双周、连堂、同时段多门课、学期/周次等。
- `QzxyCryptoTest`（3）：密码哈希、设备码清洗、非法输入拒绝。
- `QzxyClientTest`（10，MockWebServer）：登录表单与密码哈希、鉴权参数、各接口方法/路径、307 保留 data、业务错误、HTTP 401 → 登录过期、HTML 502 → 数据格式异常、断网 → 网络异常、账单解析、无会话不发请求。
- `ShowerControllerTest`（14）：开启成功、被他人占用、本人订单恢复不重复开启、开启超时先查状态、设备离线、轮询结果、登录过期、结束成功取金额、结束无订单号先查状态、结束超时核对、结束失败保留订单、轮询出金额、历史订单清理、账单匹配失败返回空金额。
- `DeviceRecordsTest`（5）：旧数据无类别按洗澡处理；常用设备按类别隔离；合并去重并标类别；删除收藏；进行中订单按类别隔离与合并、清空一类不影响另一类。
- `UsageStringsTest`（2）：洗澡/饮水文案区分且非空。

### 4.2 真机 / 模拟器手工测试清单

准备：手机联网；一个可用的趣智校园账号（余额足够一次饮水/洗澡预扣）；一台饮水机（或其二维码 `KLCXKJ-Water,...`）。

1. 安装 `campus-assistant-module3-debug.apk`，进入「饮水」页：未登录时显示“趣智校园 · 饮水”登录页。
2. 输入手机号、密码登录 → 显示“趣智校园登录成功”与余额卡；切到「洗澡」页应同样为已登录（共用会话）；在「我的」页查看常用设备/订单数量为两页合计。
3. 点击「扫码接水」→ 扫饮水机二维码（或“手动输入设备码”）→ 弹窗显示设备名称/序列号/类型/预扣金额/在线状态；等待期间显示“正在查询设备信息…”，网络断开时应提示失败原因但仍可点「确认开启」。
4. 确认开启（可连续快速点击）：只应产生一个订单，提示“已开启，正在出水”，出现进行中卡片并显示“已用 mm:ss”。
5. 结束后：点击「结束出水」→ 提示“已结束出水”，出现“本次出水”卡片显示消费金额或“账单生成中”。
6. 断网后结束：提示“结束指令已发出，但网络异常且服务器仍显示使用中…”，恢复网络后点「刷新状态」核对。
7. 在确认弹窗勾选“设为常用设备” → 饮水页“常用设备”出现该设备；**切到「洗澡」页不应出现**；重启 App 后仍在。
8. 在洗澡页收藏一台设备 → 饮水页“常用设备”不应出现。
9. 在「我的」页点“退出全部登录并清除本机数据” → 两页均变为未登录，`files/users/` 下该用户目录被删除。
10. 登录过期场景：在趣智官方 App 修改密码或使会话失效后回到本 App 操作，应提示“趣智校园登录已过期，请重新登录”。

## 5. 已知限制与待真实环境确认项

- **饮水机控制流程沿用洗澡接口**：B 的源码中饮水机与洗澡共用 `downRate / closeOrder / queryUsing`，无额外参数。B 作者注明其学校无直饮水机、未实机验证；若实机出现“设备类型不支持”等业务提示，请把脱敏后的返回记录提供给我，仅需调整请求参数即可。
- **设备信息查询 `GET /device/info/mac?macAddress=<序列号>`**：B 在扫码绑定时把序列号传给该接口（也用于传 MAC），本 App 复用该行为补全弹窗信息；B 的示例文档未列出 `bigTypeName`，若真实接口不返回该字段，弹窗中不显示“设备类型”，其余不受影响。`onlineStatusId == 1` 表示在线为 B 的约定。
- **预扣金额**：`withholdMoney` 来自设备信息或本地收藏记录；接口未返回时为 0，弹窗不显示预扣金额。
- **收藏区分设备类型**：本 App 按页面类别保存收藏与订单；若同一台设备在两个页面都被扫码并开启，请以页面内“进行中”卡片为准（实际设备序列号全校唯一，不会重复扣费——服务器会返回“设备正在被使用”或恢复进行中订单）。
- 同一账号只保存一份趣智会话：在任一台设备（洗澡或饮水）登录后，另一页自动同步。

## 6. 隐私与清理核对

- `app/src/main` 中无真实账号、密码、Token、Cookie、姓名、学号、设备绑定信息；测试数据均为构造数据（如 `C47F0EDA85D8` 为参考项目 B 文档中的示例设备码）。
- 代码中外部地址仅两类：教务系统 `http://221.233.125.126`（明文 HTTP 仅对该地址放开）与趣智校园 `https://v3-api.china-qzxy.cn`；无统计、广告、更新检查等第三方地址。
- `AndroidManifest.xml` 仅申请网络、网络状态、相机权限。

---

## v0.2 更新：趣智校园合并为单一入口

- 底部导航改为三个标签：**课表 / 趣智校园 / 我的**（原「洗澡」「饮水」两个标签合并为「趣智校园」）。
- `ui/qzxy/QzxyScreen.kt`：未登录时只显示一个登录表单（手机号 + 密码，登录一次）；登录后顶部显示「趣智校园 · 洗澡 · 饮水 · 手机号（掩码）已登录」，下方为「洗澡 / 饮水」切换条，切换时分别展示对应类别的余额、常用设备、进行中订单与结果（收藏/订单仍按类别隔离）。
- 两个 `UsageViewModel`（`ShowerViewModel` / `WaterViewModel`）仍分别维护各自类别的控制器、收藏与订单；`QzxyScreen` 通过共享的 `QzxyRepository.session()` 保持会话一致：任一模块登录成功后立即 `syncSession()` 同步另一模块；从「我的」退出登录时同时清理两者。
- `UsageScreen.kt` 中 `UsageContent` 增加 `showHeader: Boolean = true` 参数并改为 `internal`（合并页传入 `showHeader = false`，使用统一头部）；`PendingOpenDialog` 改为 `internal` 供合并页复用。原有 `UsageScreen` / `ShowerScreen` / `WaterScreen` 入口保留不变，便于回归。
- 计时每秒同时驱动两个 ViewModel 的 `tick()`；两个模块的 Snackbar 提示都通过合并页统一的 `SnackbarHostState` 展示。

## 7. v0.6.0 更新

- 饮水页同样提供「蓝牙搜索附近设备」：与洗澡共用一套蓝牙扫描（`ui/qzxy/BleScanner.kt`，设备名包含 `KLCXKJ-Water`，8 秒超时，点击前需授予附近设备/定位权限并开启蓝牙）。扫描到的设备按 MAC 调用设备信息接口换取序列号，并走同一套确认弹窗与开关流程；饮用水设备的收藏与进行中订单仍按类别与洗澡隔离。
- 余额卡只保留账户总余额，移除充值余额/赠送余额明细行。
- 权限声明变化：`AndroidManifest.xml` 现声明 `BLUETOOTH`、`BLUETOOTH_ADMIN`(maxSdk 30)、`ACCESS_FINE_LOCATION`(maxSdk 30)、`BLUETOOTH_SCAN`(neverForLocation)、`BLUETOOTH_CONNECT` 及 `bluetooth_le` feature（非强制）。

## v0.7.0 更新

- 饮水机页签使用「蓝牙搜索附近饮水机」：扫描结果按设备类型过滤，只显示分类为饮水机的设备（`BleDeviceClassifier`，见 `module2-洗澡.md` 第 9 节），热水器/热水表不会出现在饮水机列表中；扫描结束无匹配时提示已过滤的其他类型设备数量。

---

## v0.8.1 更新：饮水机改为支付宝「趣智校园」小程序入口

学校饮水机在扫码或蓝牙连接后，趣智校园会跳转到支付宝「趣智校园」小程序出水，原本的 HTTP 开启接口在本校饮水机上不适用。因此本版把「饮水」从接口开关调整为快捷入口：

- **Android**
  - 新增 `ui/water/AlipayLauncher.kt`：用 `alipays://platformapi/startapp?saId=10000007` 打开支付宝扫一扫（`openScan`），保留 `openMiniProgram(appId)` 以备小程序 appId 确认后使用；通过 `packageManager.resolveActivity` 先判断可处理再启动，失败返回 `false`。
  - 新增 `ui/water/WaterAlipayPanel.kt`：说明卡片 +「打开支付宝扫一扫」按钮 + 三步使用说明 + 不保存饮水订单/扣费的提示；未检测到支付宝时 Toast 提示「未检测到支付宝，请先安装支付宝」。
  - `QzxyScreen.kt`：未登录与已登录两种状态下，「洗澡 / 饮水」切换条均可切换；选中「饮水」时展示 `WaterAlipayPanel`，不再要求登录趣智校园；洗澡仍走原有扫码/蓝牙/常用设备/余额流程。`QzxyScreen(showerVm)` 去掉 `waterVm` 参数，蓝牙搜索只保留热水器/热水表；未登录页文案改为仅说明洗澡。
  - `AppRoot.kt`：「我的」页趣智校园账号标题改为「趣智校园账号（洗澡）」，说明改为「在“趣智校园”页登录后即可使用；饮水机请在“饮水”页走支付宝小程序」。
  - `AndroidManifest.xml` `<queries>` 增加 `com.eg.android.AlipayGphone` 包名与 `alipays`、`alipayqr` scheme（Android 11+ 包可见性）。
  - 协议与隐私政策（`ui/legal/LegalContent.kt`）同步调整：功能描述、信息处理表新增「饮水机入口（不收集信息，仅跳转支付宝）」、第三方列表新增支付宝。
- **iOS**
  - `screens/QzxyScreen.tsx`：新增 `WaterAlipayCard` 组件（`openExternal('alipays://platformapi/startapp?saId=10000007')`），未登录/已登录状态下选「饮水」都直接展示该面板；未登录页增加分段切换并调整文案。
  - `native.ts` 的 `openExternal` 改为返回 `Promise<boolean>`（原生返回 `{ opened }`，Web 端按 `window.open` 是否被拦截返回）；`CampusNativePlugin.swift` 的 `openExternal` 回调改为 `call.resolve(["opened": ok])`。
  - `ios/App/App/Info.plist` 增加 `LSApplicationQueriesSchemes`（`alipays`、`alipayqr`、`pinduoduo`）。
  - `screens/AccountScreen.tsx` 与 `data/legal.ts` 同步上述文案与隐私说明。

> 说明：支付宝小程序的具体页面/参数未在公开渠道核实，本版只打开支付宝扫一扫，由用户扫码进入官方小程序；不在本应用内收集饮水订单或扣费信息。若后续确认了趣智校园小程序的 appId，可用已保留的 `AlipayLauncher.openMiniProgram` 直接跳转。

---

## v0.8.2 更新：直接打开支付宝「趣智校园」小程序

经核实，学校饮水机对应的支付宝小程序 appId 为 `2018090661238647`（第三方实测项目 JUWPHub 文档记录，且与官方趣智校园 APK 内 `assets/mpaas.properties` 的 mPaaS AppId `ALIPUB080DFB9030956` 使用同一个小程序的描述吻合）。原 v0.8.1 打开的是支付宝扫一扫，本版改为直接打开该小程序首页：

- **Android**
  - `ui/water/AlipayLauncher.kt`：新增 `MINI_APP_ID = "2018090661238647"`、`MINI_URI = "alipays://platformapi/startapp?appId=2018090661238647"`、`openMiniProgram(context)`；移除 `SCAN_URI` / `openScan`。小程序内部页面路径未核实，因此不拼 `page` / `query`，只打开小程序首页，由用户在小程序内扫码或连接设备。
  - `ui/water/WaterAlipayPanel.kt`：按钮改为「打开支付宝「趣智校园」小程序」，步骤与说明文案同步更新。
  - `ui/legal/LegalContent.kt`：隐私政策中饮水机入口的用途改为「打开支付宝「趣智校园」小程序」。
  - 新增单测 `ui/water/AlipayLauncherTest.kt`，钉住 appId、深链格式（不含猜测的 `page`）。
- **iOS**
  - `screens/QzxyScreen.tsx`：`ALIPAY_MINI_URI = 'alipays://platformapi/startapp?appId=2018090661238647'`，文案与按钮同步。
  - `data/legal.ts`、`screens/AccountScreen.tsx` 同步文案。
  - `Info.plist` 已声明 `alipays` scheme（`LSApplicationQueriesSchemes`）。
- 版本号：Android `0.8.2` / versionCode `22`，iOS `0.8.2` / build `22`。
- 协议版本仍为 1.0（仅措辞修正，处理目的与信息类型未变，不强制已同意用户重新确认）。

> 仍需在真机上确认：点击按钮能唤起支付宝并进入「趣智校园」小程序首页；若支付宝版本或小程序调整导致唤起失败，请改回支付宝扫一扫（`alipays://platformapi/startapp?saId=10000007`）或由用户手动打开支付宝。
