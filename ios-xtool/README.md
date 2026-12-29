# ios-xtool — 用 xtool 在 WSL 里构建 iOS 版（无需 Mac）

这是给 [xtool](https://github.com/xtool-org/xtool) 用的 SwiftPM 工程，产出未签名 IPA。界面和功能与 `../ios/`（Capacitor + Xcode 工程）完全相同，只是构建方式不同。

## 与 `ios/` 的关系

| 文件 | 说明 |
| --- | --- |
| `Sources/CampusAssistant/*.swift` | 与 `ios/ios/App/App/*.swift` 一一对应（`App.swift`、`AppDelegate.swift`、`SceneDelegate.swift`、`CapacitorView.swift`、`CampusNativePlugin.swift`），改一边要同步另一边 |
| `Info.plist` | 与 `ios/ios/App/App/Info.plist` 相同内容，版本号写死为 0.8.2 / 22（xtool 不解析 `$(MARKETING_VERSION)`） |
| `icon.png` | 来自 `ios/ios/App/App/AppIcon-512@2x.png` |
| `xtool.yml` | bundleID `com.campus.assistant`，产品名 `CampusAssistant`，资源指向 `../ios/ios/App/App/public` 与 `../ios/ios/App/App/capacitor.config.json` |
| `Package.swift` | 依赖本地 `../ios/node_modules/@capacitor/ios`（需先在 `ios/` 里 `npm install`） |

## 构建（详见 `docs/ios-build.md` 第八节）

```bash
# WSL2 Ubuntu 24.04，Swift 6.4.4 在 /opt/swift，xtool 1.27.0
export PATH=/opt/swift/usr/bin:$PATH
# 1) 首次：安装 Darwin SDK（需要 Xcode 27.3.xip）
xtool sdk install /mnt/e/ios-toolchain/Xcode_27.3.xip
# 2) 把工程和资源复制到 ext4 盘再编（不要在 /mnt/c 里直接编）
SRC=/mnt/c/Users/admin/Documents/deepseek-harness/default-workspace/campus-app
cp -r "$SRC/ios-xtool" /home/admin/work/ios-xtool && rm -rf /home/admin/work/ios-xtool/.build
mkdir -p /home/admin/work/ios/node_modules/@capacitor /home/admin/work/ios/ios/App/App
cp -r "$SRC/ios/node_modules/@capacitor/ios" /home/admin/work/ios/node_modules/@capacitor/ios
cp -r "$SRC/ios/ios/App/App/public" /home/admin/work/ios/ios/App/App/public
cp "$SRC/ios/ios/App/App/capacitor.config.json" /home/admin/work/ios/ios/App/App/
cd /home/admin/work/ios-xtool && xtool dev build --ipa
# 产物：/home/admin/work/ios-xtool/xtool/CampusAssistant.ipa（未签名，arm64）
```

## 已验证的产物（v0.8.2）

- 文件：`campus-assistant-ios-v0.8.2-unsigned.ipa`（3,078,889 字节）
- SHA-256：`996d5352e1dae83144db35411af12afe782ccc79d430339c875b2b93ddd15c71`
- Bundle：`com.campus.assistant` · 版本 0.8.2 (22) · 最低 iOS 16.0 · 显示名「湖师大文理助手」
- 无 `_CodeSignature`，需用 Sideloadly / AltStore（自备 Apple ID）或 TrollStore 安装
