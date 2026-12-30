// swift-tools-version: 5.9
import PackageDescription

// xtool 版 iOS 工程：SwiftPM 库 + 根目录 xtool.yml，用 `xtool dev build --ipa` 编译打包。
// 源码与 ios/ios/App/App 下的 Capacitor 工程保持一致（修改时两边同步）。
let package = Package(
    name: "CampusAssistant",
    platforms: [.iOS(.v16)],
    products: [
        .library(
            name: "CampusAssistant",
            targets: ["CampusAssistant"]
        )
    ],
    dependencies: [
        .package(name: "capacitor-ios", path: "../ios/node_modules/@capacitor/ios")
    ],
    targets: [
        .target(
            name: "CampusAssistant",
            dependencies: [
                .product(name: "Capacitor", package: "capacitor-ios")
            ],
            // 必须带 -ObjC：Capacitor 的 @objc 扩展（如 CAPInstanceConfiguration.getPluginConfig）
            // 存放在静态库的 category 里；debug 构建若不整体加载成员会被链接器丢弃，
            // 运行时触发 unrecognized selector（exportCoreJS 崩溃）。
            linkerSettings: [
                .unsafeFlags(["-Xlinker", "-ObjC"])
            ]
        )
    ]
)
