// UIKit 生命周期入口：@main 在 AppDelegate.swift。
// 这里刻意不导入 SwiftUI —— 用 SwiftUI App 入口会让二进制强链接 iOS 18+ 才有的
// SwiftUICore.framework，在 iOS 16/17 上启动即闪退（dyld: Library not loaded）。
