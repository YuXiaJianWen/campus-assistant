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
            ]
        )
    ]
)
