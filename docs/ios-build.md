# iOS 版（Capacitor）构建与运行说明

本项目原有 Android 原生版（Kotlin + Jetpack Compose）。由于 iOS 需要 Xcode 与 macOS 工具链、不能在本机（Windows）直接编译，这里采用 **Capacitor 9 容器 + 复用网页实现 + 原生能力插件** 的方案，把同样的课表、趣智校园（洗澡 / 饮水）、寝室电费、用户协议与隐私、在线公告 / 更新检查带到 iOS。

目录与 Android 版并列，互不影响：

```
campus-app/
├── app/  ...                Android 原生工程（不变）
└── ios/
    ├── src/                 页面、数据层与原生桥接的 TypeScript 源码（React 19 + Vite）
    ├── scripts/web-smoke.mjs Headless Chrome 冒烟测试脚本
    ├── capacitor.config.ts  Capacitor 配置（appId: com.campus.assistant）
    └── ios/
        ├── App/App.xcodeproj    Xcode 工程（SwiftUI + Capacitor 桥）
        └── App/App/             原生入口与插件：CampusNativePlugin.swift 等
```

## 一、iOS 端实现了什么

| 能力 | iOS 实现 |
| --- | --- |
| 页面与交互 | 与 Android 相同的 4 个底部 Tab（课表 / 趣智校园 / 电费 / 我的），浅色圆角风格，首次启动先同意《用户协议与隐私政策》 |
| 教务课表 | `src/data/edu.ts` 直接请求本校教务系统（`http://221.233.125.126:8094/`）：RSA 加密密码、Cookie 会话保持、课表解析、周次切换、离线缓存、手动增删改课、作息时间调整 |
| 趣智校园 | `src/data/qzxy.ts`：账号密码登录（MD5 后 10 位大写）、余额、设备信息、扫码 / 蓝牙搜索设备、一键开启 / 结束、超时先查状态、余额不足等提示；洗澡与饮水共用登录 |
| 寝室电费 | `src/data/electricity.ts`：易校园扫码授权（本机 `127.0.0.1` 回调）、校区 → 楼栋 → 楼层 → 房间选择、余额 / 更新时间 / 趋势图（年 / 月 / 日）、预警线、历史记录 |
| 安全存储 | `CampusNativePlugin.secureGet/secureSet/secureDelete` → iOS Keychain（`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`） |
| 原生 HTTP | `CampusNativePlugin.httpRequest` → `URLSession`（无 Cookie 自动共享，返回 `setCookies` 由 JS 手动维护，避免 WebView CORS 限制） |
| 扫码 | `CampusNativePlugin.scanQr` → `AVCaptureSession` + `AVCaptureMetadataOutput`（二维码） |
| 蓝牙搜索附近设备 | `CampusNativePlugin.bleScan` → `CBCentralManager`（过滤无名称设备，名称含 `KLCXKJ-Water` 或「热水表 / 饮水」才展示） |
| 易校园扫码登录回调 | `CampusNativePlugin.qrLogin` → `NWListener` 监听 `127.0.0.1:随机端口`，校验 token 后返回 `code/authType/platform/schoolCode` |
| 外链 / 版本 / 屏幕常亮 | `openExternal`、`appInfo`（读取 Info.plist 版本）、`keepAwake` |
| 在线公告与更新检查 | 公告用 RSA 公钥验签（`src/data/announce.ts`，与 Android 相同签名规则），更新检查读取 GitHub Release 并跳转下载页（iOS 不能像 Android 一样安装 APK） |

> 个人隐私数据（教务 / 趣智 / 易校园凭据、会话、课表缓存、设备收藏、订单、电费历史）全部只保存在本机；退出登录会清除对应用户的本地数据。代码与资源中不包含任何真实账号、密码、Token、Cookie、姓名、学号或设备绑定信息。

## 二、构建前准备（macOS）

- macOS 13 及以上
- Xcode 16 及以上（包含 iOS 16+ SDK 与命令行工具）
- Node.js 22 及以上（自带 npm）
- 一个 Apple ID（免费账号可装到自己的设备上，签名 7 天有效；付费开发者账号可上 TestFlight / App Store）

## 三、构建步骤

在 macOS 终端执行：

```bash
cd campus-app/ios
npm ci                 # 或 npm install
npm run build          # tsc 类型检查 + Vite 打包，产物在 dist/
npx cap sync ios       # 复制网页产物并重建 CapApp-SPM 的本地 Swift Package 符号链接
npx cap open ios       # 用 Xcode 打开 ios/ios/App/App.xcodeproj
```

> `npx cap sync ios` 会在 `ios/ios/App/CapApp-SPM/symlinks/` 下创建指向 `node_modules/@capacitor/ios` 等的符号链接；这一步只能在 macOS / Linux 上完成。在 Windows 上只能执行 `npx cap copy ios`（更新网页资源，不改 SPM 符号链接）。

在 Xcode 中：

1. 左侧选中 **App** 工程 → TARGETS 下的 **App**。
2. **Signing & Capabilities** → 勾选 *Automatically manage signing*，Team 选择你的 Apple ID；把 **Bundle Identifier** 改成你唯一的前缀（例如 `com.yourname.campusassistant`，不要与已上架应用冲突）。
3. 顶部运行目标选择一台 **真机 iPhone**（模拟器没有蓝牙，也没有相机扫码，只能看界面）。
4. 点 **Run（▶）**。首次运行需在手机上信任开发者证书：**设置 → 通用 → VPN 与设备管理 → 信任**。

工程内的版本号（`MARKETING_VERSION` / `CURRENT_PROJECT_VERSION`）与 Android 版同步，当前为 `0.8.2 (23)`。发布正式版前请修改为自己的版本号。

## 四、权限说明（Info.plist 已配置）

| Key | 文案用途 |
| --- | --- |
| `NSCameraUsageDescription` | 扫描趣智校园设备二维码和易校园登录二维码 |
| `NSBluetoothAlwaysUsageDescription` | 搜索附近的趣智校园洗澡、饮水设备 |
| `NSAppTransportSecurity` → `NSAllowsArbitraryLoads` | 本校教务系统是 `http://221.233.125.126:8094/` 明文 HTTP，需要放行 |

## 五、本机已验证与未验证的部分

已在 Windows 上完成并验证：

- `npx tsc --noEmit` 通过；`npm run build` 成功（Vite 产出 `dist/index.html`、CSS、JS）。
- `node scripts/web-smoke.mjs dist` 冒烟通过：首次进入显示协议页，同意后 4 个 Tab 均正常渲染、无控制台错误。
- `npx cap copy ios` 成功把网页产物复制到 iOS 工程（`ios/ios/App/App/public`）。
- 已核对 `CampusNativePlugin.swift` 使用到的 Capacitor 9.2.1 API（`CAPBridgeViewController.capacitorDidLoad()`、`bridge?.registerPluginInstance`、`CAPPluginCall`、`CAPPluginMethod`、`CAPBridgedPlugin`）。

**未在本机验证**：Swift 代码的实际编译与真机运行（Windows 没有 Xcode）。如果首次 `xcodebuild` 报个别 API 差异，按 Xcode 提示调整即可；常见位置是 `CampusNativePlugin.swift` 的 `CAPPluginCall` 取值与 `NWListener`/`AVCapture` 相关调用。

## 六、更新机制差异

- **Android**：GitHub Release 内提供 APK，应用内可下载并调用系统安装器（沿用原逻辑）。
- **iOS**：应用内只检查 GitHub Release 版本并展示更新说明、跳转下载页；实际安装需通过 Xcode、TestFlight 或 App Store 重新分发（或由你自己维护的 IPA + 企业签名）。
- **在线公告**：与 Android 共用同一份签名公告文件与 RSA 公钥（`src/data/announce.ts`），iOS 端同样会验签，签名无效的公告不会显示。

## 七、GitHub Actions 自动产出未签名 IPA（无需 Mac）

工作流 [`.github/workflows/ios-unsigned.yml`](../.github/workflows/ios-unsigned.yml) 会在 GitHub 托管的 macOS runner 上自动编译 iOS 工程：

- **触发方式**
  - 推送到 `main` 且改动了 `ios/**` 或工作流文件时自动运行；
  - 或在 GitHub 仓库 **Actions → iOS unsigned IPA → Run workflow** 手动触发。
- **流程**：`npm ci` → `npm run build`（tsc + Vite）→ `npx cap sync ios` → `xcodebuild`（Release，`CODE_SIGNING_ALLOWED=NO` 不签名）→ 打包 `Payload/*.app` 为 `.ipa`。
- **产物**：运行成功后在该次运行页面底部 **Artifacts** 下载 `ios-unsigned-ipa-v<版本>.ipa`（保留 30 天），内含 `campus-assistant-ios-v<版本>-unsigned.ipa` 与 `SHA256SUMS-ios.txt`。
- **用途**：这是**未签名**安装包，不能直接双击安装。需要用自己的 Apple ID 通过 Sideloadly、AltStore、爱思助手等工具自签后安装到 iPhone（免费 Apple ID 签名的应用 7 天后需要重新签名；付费开发者账号签名有效期 1 年）。
- **注意**：
  - 自签前如需修改 Bundle ID，可在 Xcode 中改 `com.campus.assistant` 为自己的唯一前缀；
  - 蓝牙、相机扫码等原生能力需在真机上测试（模拟器没有蓝牙与相机）；
  - 编译失败时，运行页面底部会有 `ios-build-log` 工件，里面是完整的 `xcodebuild.log`。

### 常见问题：macOS runner 排队后自动取消

如果运行记录在排队约 15 分钟后显示 `Failure`，注解里有

```
The job was not acquired by Runner of type hosted even after multiple attempts
Due to capacity constraints, jobs targeting macOS arm64 runners may experience longer queue times.
```

说明**没有拿到 GitHub 的 macOS 机器，任何步骤都还没开始**（不是代码或工程的问题，GitHub 自 2026-11 起在高峰期频繁出现）。处理办法：

1. 等一段时间后在运行页面点 **Re-run all jobs**（或 **Actions → iOS unsigned IPA → Run workflow**）重试；
2. 工作流当前固定使用 `macos-15-intel`（Intel 镜像）；如果仍然长期排队，可以改成 `macos-26` 或 `macos-15` 再试；
3. 也可以在有 Mac 的电脑上按本文档第四、五节本地执行 `xcodebuild` 打包。

## 八、Windows 无 Mac：xtool 本地构建未签名 IPA（已跑通）

在不方便等 macOS runner 时，可以用 [xtool](https://github.com/xtool-org/xtool) 在 Windows 的 WSL2 里直接编译，同样能产出未签名 IPA。仓库里的 `ios-xtool/` 就是给 xtool 用的 SwiftPM 工程（源码/权限说明/图标/网页资源与 `ios/` 那条 Xcode 路线完全一致，改 `ios/ios/App/App` 下的 Swift 插件时记得同步一份到 `ios-xtool/Sources/CampusAssistant/`）。

### 环境（只装一次）

| 组件 | 说明 |
| --- | --- |
| WSL2 + Ubuntu 24.04 | 放在 D/E 盘（`wsl --import Ubuntu-24.04 E:\\WSL\\Ubuntu <rootfs.tar.gz> --version 2`），占用约 6 GB |
| Swift 6.4.4（Linux） | 解压到 `/opt/swift`，`PATH=/opt/swift/usr/bin:$PATH` |
| xtool 1.27.0 | AppImage 放到 `/usr/local/bin/xtool` |
| zip | `sudo apt-get install -y zip`（xtool 打包 IPA 时调用） |
| Xcode 27.3.xip | 从 Apple 开发者页面下载（约 2 GB，放 `E:\ios-toolchain\Xcode_27.3.xip`） |

安装 Darwin SDK（只需一次；若 WSL 里访问 GitHub 慢，可先在 Windows 侧用 curl 预下 `toolset-x86_64.tar.gz` 与 `OpenAppleMacrosServer-x86_64.tar.gz`，再用 `XTL_TOOLSET_TARBALL` / `XTL_OAM_TARBALL` 指向本地文件）：

```bash
export PATH=/opt/swift/usr/bin:$PATH
export XTL_TOOLSET_TARBALL=/mnt/e/ios-toolchain/toolset-x86_64.tar.gz
export XTL_OAM_TARBALL=/mnt/e/ios-toolchain/OpenAppleMacrosServer-x86_64.tar.gz
xtool sdk install /mnt/e/ios-toolchain/Xcode_27.3.xip     # 约 2 分钟，产出 iPhoneOS27.3.sdk 等
xtool sdk status
```

### 构建 IPA

**不要**在 `/mnt/c` 里直接构建：9p 文件系统上 Swift 构建会报 `Failed to query serialized dependencies ... CAPPluginMethod.o.scan`。要把工程复制到 WSL 的 ext4 盘再编：

```bash
export PATH=/opt/swift/usr/bin:$PATH
SRC=/mnt/c/Users/admin/Documents/deepseek-harness/default-workspace/campus-app
cp -r "$SRC/ios-xtool" /home/admin/work/ios-xtool && rm -rf /home/admin/work/ios-xtool/.build
mkdir -p /home/admin/work/ios/node_modules/@capacitor /home/admin/work/ios/ios/App/App
cp -r "$SRC/ios/node_modules/@capacitor/ios" /home/admin/work/ios/node_modules/@capacitor/ios
cp -r "$SRC/ios/ios/App/App/public" /home/admin/work/ios/ios/App/App/public
cp "$SRC/ios/ios/App/App/capacitor.config.json" /home/admin/work/ios/ios/App/App/
cd /home/admin/work/ios-xtool && xtool dev build -c release --ipa
# 产物：/home/admin/work/ios-xtool/xtool/CampusAssistant.ipa
```

首次需要构建约 1 分钟；成功后 `xtool` 生成 `Payload/CampusAssistant.app`（arm64 Mach-O，含 `public/` 网页资源与 Capacitor 资源包）。本机实测产物：

- 文件：`campus-assistant-ios-v0.8.2-unsigned.ipa`，大小 2,442,417 字节
- SHA-256：`caa9d4ec4dbc73c8d1f4f7c5335222044bfee0f61043d1cb22b355c7e6441325`
- Info.plist：`CFBundleIdentifier=com.campus.assistant`，`CFBundleShortVersionString=0.8.2`，`CFBundleVersion=24`，`MinimumOSVersion=16.0`，显示名「湖师大文理助手」
- 无 `_CodeSignature`（未签名），需要用 Sideloadly / AltStore / TrollStore 自签后安装

### 修改版本号时

1. 改 `ios-xtool/Info.plist` 里的 `CFBundleShortVersionString` / `CFBundleVersion`（与 `ios/ios/App/App/Info.plist` 一致）；
2. 改 `ios-xtool/Sources/CampusAssistant/` 下的 Swift 插件（与 `ios/ios/App/App` 保持同步）；
3. 在 `ios/` 执行 `npm run build` 重新生成 `public/`，再重复上面的复制与 `xtool dev build -c release --ipa`。

### 附：首次启动闪退的原因与修复（0.8.2 build 23）

用 SwiftUI 的 `@main struct App` 作为入口时，编译出来的二进制会把
`SwiftUICore.framework`（iOS 18 才引入）作为**强依赖**写进 `LC_LOAD_DYLIB`，在 iOS 16/17
的设备上启动即被 dyld 拒绝（表现为点图标闪退）。
`ios-xtool/Sources/CampusAssistant/` 与 `ios/ios/App/App/` 已改为纯 UIKit 生命周期：

- `AppDelegate.swift`：`@main class AppDelegate: UIResponder, UIApplicationDelegate`，`configurationForConnecting` 指向 `SceneDelegate`；
- `SceneDelegate.swift`：创建 `UIWindow` 并把根控制器设为 `CampusBridgeViewController`，同时把 URL / Universal Link 转给 Capacitor 的 `SceneDelegateProxy`；
- `CapacitorView.swift`：只保留 `CampusBridgeViewController`（注册 `CampusNativePlugin`）；
- `App.swift`：留空（不再 import SwiftUI）。

验证方式（在 Windows 上即可）：解包 IPA 读 `Payload/CampusAssistant.app/CampusAssistant` 的
Mach-O load commands，确认没有 `LC_LOAD_DYLIB .../SwiftUI.framework` 与 `SwiftUICore.framework`。
构建后产物：0.8.2 (23)，3,042,761 字节，SHA-256 `ff5e5a2aa4956f145344c792e43b6d7f5aba7d60401e23aad218813f4c29a801`。

### 附二：安装后启动即闪退的原因与修复（0.8.2 build 24）

现象：爱思助手签名安装成功，点图标闪退；崩溃日志为
`NSInvalidArgumentException: unrecognized selector sent to instance`，调用点在
`CapacitorBridge.exportCoreJS(localUrl:)` → `config.getPluginConfig(...)`（build 22 的 `0x44344`）。

原因：`CAPInstanceConfiguration` 的 `getPluginConfig:` 等 5 个方法是用 Swift `@objc extension`
（ObjC category）挂到类上的。调试构建（`xtool dev build --ipa`，即 `-Onone`）每个 Swift 文件单独
成一个 `.o` 并被静态库按需拉取，没有其它符号引用到该 `.o` 时 category 会被链接器丢掉，运行时
`objc_msgSend` 找不到方法而崩溃。release 构建走整模块优化（WMO）才把 category 带进来。

修复（两处一起做）：

1. `ios-xtool/Package.swift` 的 target 增加 `linkerSettings: [.unsafeFlags(["-Xlinker", "-ObjC"])]`，
   强制链接器整体加载静态库的 ObjC 成员（category 不再丢）；
2. 构建命令统一用 **`xtool dev build -c release --ipa`**（debug 构建仍不建议用于真机）。

验证：`llvm-nm Payload/CampusAssistant.app/CampusAssistant | grep CAPInstanceConfiguration | grep CATEGORY`
应能看到 `__CATEGORY_CAPInstanceConfiguration_$_Capacitor`、
`__CATEGORY_INSTANCE_METHODS_CAPInstanceConfiguration_$_Capacitor`、
`__CATEGORY_PROPERTIES_CAPInstanceConfiguration_$_Capacitor`（build 24 共 39 个 `CATEGORY_` 符号）。
注意：之前 14:27 由 DEBUG 模式编出的 build 23 同样缺 category，不可用；线上三份旧 IPA（含
build 23 debug 的 3,042,761 字节包）均已替换为 build 24 release 包（2,442,417 字节）。

## 九、0.8.7（build 29）：易校园扫码回调参数修复

用户反馈（0.8.6 build 28）在电费页扫码授权后提示「授权参数不完整，请返回应用刷新二维码后再试」。
原因是 iOS 原生插件 `CampusNativePlugin.swift` 的 `handleQrConnection` 只读取回调参数 `code`，
而易校园实际回调携带的参数名是 `ymCode`（安卓端 `ElectricityQrServer.kt` 一直是优先取 `ymCode`，
缺失时回退 `code`）。修复后 iOS 与安卓一致：先取 `ymCode`（去空白），为空再回退 `code`；
`authType` 为空时同样回退默认值 `2`。`ios/ios/App/App/` 与 `ios-xtool/Sources/CampusAssistant/`
两份 Swift 源码均已同步修改。产物：`dist/campus-assistant-ios-v0.8.7-unsigned.ipa`
（2,498,767 字节，SHA-256 `584defd1b557423397fc7e577e0f8ea3aaaee178e733496656b20581601347df`）。

## 十、0.8.8（build 30）：电费寝室查询修复 + 授权二维码不再弹出浏览器

用户反馈两个问题：① 选择寝室后点「确认并查询」提示「电费接口响应缺少 surplus/amount 字段」；
② 生成易校园授权二维码时应用内弹出浏览器，显示 `auth.xiaofubao.com`「容器不存在」。

1. 电费解包修复：`ios/src/data/electricity.ts` 的 `querySurplus` 原先取 `r.data.data`（整个响应
   信封）传给 `parseSurplus`，而 `apiCall` 返回的 `r.data.data` 就是完整响应体
   `{ success, data: { surplus, amount, ... } }`，所以永远找不到 `surplus`/`amount`。
   安卓端 `ElectricityParsing.kt` 逻辑一直正确，本次只改 iOS 的 TS 实现：
   `payload = jsonObject(r.data.data)`，`data = jsonObject(payload.data)` 再解析。
2. 二维码弹浏览器修复：`ios-xtool/Sources/CampusAssistant/CampusNativePlugin.swift` 与
   `ios/ios/App/App/CampusNativePlugin.swift` 同步为同一份「后台任务保活」实现——
   `qrLogin` 只启动 `127.0.0.1` 回调监听，不再用 `SFSafariViewController` 打开授权页
   （易校园授权页只在易校园 App 容器内有效，浏览器里必然显示「容器不存在」）；
   切到后台时申请 `beginBackgroundTask` 让监听短暂存活，回到前台结束。
   二维码由 React 层绘制，用易校园 App 扫码（同一台手机可先截图再从相册识别）。

构建命令（WSL）：`bash analysis/ios-setup/step15-release.sh`（经 `npx cap copy ios` 同步网页产物后）。
产物：`dist/campus-assistant-ios-v0.8.8-unsigned.ipa`（2,504,659 字节，
SHA-256 `255a0662b5847291ad7f91b1c1bebd1bf74466221851d03f672706156014632d`）。
Android 端代码未改动。

## 十一、0.8.9（build 31）：全量审计修复（手动检查更新无反馈、iOS 版号识别、界面回归安卓一致）

用户要求整体检查一遍并把其他问题一起修掉。对照 Android 端与 iOS 端逐页核查后，修了三类问题：

1. **手动点「检查更新」没反应**（`ios/src/app/App.tsx`）：`runUpdateCheck` 只在 `silent`（自动检查）时
   `setUpdateDialog(true)`，手动点击时即使发现新版本也只更新状态、不弹对话框。现改为与安卓一致：
   发现新版本一律弹出更新说明。
2. **iOS 永远提示「已是最新版本」**（`ios/src/data/update.ts`）：Release 的 tag 跟随安卓版号（如
   `v0.8.2`），原逻辑拿 tag 与 iOS 版本（0.8.x）比较，必然不大于当前版本。现新增
   `parseIosVersionFromAssets()`：从 Release 资产名 `campus-assistant-ios-v<版本>-unsigned.ipa`
   解析 iOS 版号（多个取最高），优先取 Release 资产页 `releases/expanded_assets/<tag>`（不占 API 配额），
   没有 iOS 安装包就按无更新处理；更新说明仍取 GitHub API（失败不影响版本判断）。
   新增单元测试 `ios/src/data/update.test.ts`（vitest，5 条）。
3. **两处与安卓布局不一致**：
   - 趣智校园页头：安卓为「洗澡 · 饮水」/「洗澡 · 饮水 · 138****1234 已登录」，只保留刷新按钮；
     退出登录只在「我的 → 退出全部登录并清除本机数据」。iOS 原有多余的退出按钮和不同副标题，已对齐
     （饮水 tab 已登录时同样显示刷新按钮）。
   - 寝室电费页头：安卓副标题为「易校园 · 查询寝室电费余额」，且仅在已绑定寝室时显示刷新按钮；
     iOS 原副标题不同、多了退出按钮，已对齐。Android 代码未改动。

校验：`npx tsc --noEmit`、`npm run build`、`node scripts/web-smoke.mjs dist`（四个 Tab 无控制台错误）、
`npx vitest run`（5/5 通过）。构建（WSL）：`bash analysis/ios-setup/step18-release-089.sh`。
产物：`dist/campus-assistant-ios-v0.8.9-unsigned.ipa`（2,504,912 字节，
SHA-256 `896649cab1b2643df30677d71785a8c5dd7aaccd6e9df3c19412938a8af0403e`），
Info.plist 为 0.8.9 / 31，内嵌网页产物含 0.8.9 与新更新逻辑。

## 十二、0.8.10（build 32）：iOS 代码审计修复（课表并发刷新、外部链接失败提示、扫码相机提示等）

对 iOS 端代码逐文件复查后修复 5 处问题，Android 端未改动：

1. **课表并发刷新与切学期竞态**（`ios/src/screens/ScheduleScreen.tsx`）：新增请求序号 `opSeq` 与
   `busyRef`。`doRefresh` 进行中拒绝重复触发（菜单里的刷新与空态「重新加载」按钮共用同一互斥）；
   `loadTerm` / `doRefresh` 的结果只在仍是最新请求时写入，切换学期、退出登录会作废旧请求，
   避免旧学期课表覆盖新学期、或 loading 状态卡住。
2. **外部链接打开失败无提示**（`ios/src/app/App.tsx`、`ios/src/screens/AccountScreen.tsx`）：
   检查 `openExternal` 返回值，为 `false` 时提示「无法打开链接 / 无法打开下载页 / 无法打开项目主页」；
   取件码入口在未安装拼多多时给出安装提示。
3. **扫码时相机不可用无提示**（`CampusNativePlugin.swift`，`ios/` 与 `ios-xtool/` 两份副本同步修改）：
   `QrScannerViewController` 先建界面后初始化相机，原代码把失败文字写进尚未创建的标签。
   现记录失败原因并在提示标签显示「无法使用相机，请检查相机权限」「无法启动扫码，请稍后重试」。
4. **蓝牙搜索可重入**（`ios/src/screens/QzxyScreen.tsx`）：新增 `bleScanRef` 互斥，扫描中禁用「蓝牙搜索」按钮。
5. **寝室层级加载竞态**（`ios/src/screens/ElectricityScreen.tsx`）：`loadOptions` 加请求序号，
   返回上一步或重新打开弹窗时丢弃旧请求结果，避免旧数据覆盖新层级。

校验：`npx tsc --noEmit`、`npm run build`、`npx vitest run`（5/5 通过）、`node scripts/web-smoke.mjs dist`。
构建（WSL）：`bash analysis/ios-setup/step20-release-0810.sh`。
产物：`dist/campus-assistant-ios-v0.8.10-unsigned.ipa`（2,505,941 字节，
SHA-256 `144ad6403c32e8ef6bb5c49f4210a2421b0b8e0a89aaf7de2489f9a3677ca559`），
Info.plist 为 0.8.10 / 32，内嵌网页产物含 0.8.10 与上述修复。
