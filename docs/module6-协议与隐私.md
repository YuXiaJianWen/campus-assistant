# 模块六：用户协议与隐私政策（首次启动同意页）

对应版本：v0.7.3（versionCode 13）

## 1. 功能

- 首次打开 App（或已同意版本低于当前 `LegalInfo.LEGAL_VERSION`）时，全屏显示同意页，未同意不能进入主界面。
- 同意页包含两个标签：
  - **用户协议与免责声明**（九个章节：应用性质 / 账号与安全 / 数据准确性 / 设备使用与费用 / 权限与个人信息 / 用户行为规范 / 服务变更与责任限制 / 协议更新与终止 / 法律适用与联系方式）
  - **隐私政策**（七个章节：各功能处理的信息 / 设备权限 / 保存与保护 / 第三方服务与 SDK / 您的权利 / 未成年人保护 / 政策更新与联系我们）
- 协议全文可上下滚动、长按选择复制；点击标签可切换，切换后滚动位置回到顶部。
- 底部勾选「我已阅读并同意《用户协议与免责声明》和《隐私政策》」后「同意并继续」才可点击；点击「不同意并退出」会二次确认后退出应用。
- 同意前不初始化任何业务 ViewModel，不会发起任何网络请求。
- 同意记录写入 SharedPreferences `campus_legal`（字段 `accepted_version`、`accepted_at`），仅存版本与时间，不含个人信息；退出登录不清除该记录；协议版本升级后会重新弹出同意页。
- 「我的」页 →「隐私说明」卡片下方新增「用户协议与隐私政策」卡片，点击进入只读查看页（带返回按钮）。

## 2. 代码位置

| 文件 | 职责 |
| --- | --- |
| `app/src/main/java/com/campus/assistant/ui/legal/LegalContent.kt` | `LegalInfo` 可配置常量（应用名、开发者、协议版本、生效日期、联系方式）+ `LegalDocs` 两份协议全文（章节、段落、加粗标记） |
| `app/src/main/java/com/campus/assistant/ui/legal/AgreementStore.kt` | 读取/保存已同意版本（SharedPreferences `campus_legal`） |
| `app/src/main/java/com/campus/assistant/ui/legal/LegalScreen.kt` | `LegalGate`（首次启动同意页）、`LegalViewer`（只读查看页）、标签栏、协议文档卡片 |
| `app/src/main/java/com/campus/assistant/MainActivity.kt` | 启动时判断 `AgreementStore.isAccepted`，未同意显示 `LegalGate`，同意后才组合 `AppRoot`；管理 `showLegal` 查看页 |
| `app/src/main/java/com/campus/assistant/ui/AppRoot.kt` | `AppRoot(onOpenLegal)` 参数透传到「我的」页的查看入口 |
| `app/src/test/java/com/campus/assistant/ui/legal/LegalDocsTest.kt` | 3 例单测：协议章节与关键条款、隐私政策覆盖范围、模板占位符替换检查 |

## 3. 可配置项（发布前必看）

在 `LegalContent.kt` 顶部：

```kotlin
object LegalInfo {
    const val APP_NAME = "湖师大文理助手"
    const val DEVELOPER = "湖师大文理助手开发团队"
    const val LEGAL_VERSION = "1.0"        // 协议有重大变更时改为 "1.1" 等，App 会重新弹窗
    const val EFFECTIVE_DATE = "2026-12-29"
    const val CONTACT_EMAIL = "2070171673@qq.com"          // ← 替换为真实邮箱
    const val FEEDBACK_CHANNEL = "2070171673@qq.com（邮箱）" // ← 替换为真实反馈渠道
}
```

## 4. 隐私合规一致性

- 应用内实际收集与处理的信息与《隐私政策》一致：教务凭据、趣智手机号与凭据、易校园凭据、寝室绑定与电费历史均用 Android Keystore 加密保存在本机；应用未集成广告、统计或第三方统计 SDK；拼多多入口仅跳转官方 App，不收集信息。
- 权限与隐私政策“二、设备权限”一致：网络（必需）、相机（扫码）、蓝牙/附近设备（搜索用水设备）、位置（Android 11 及以下蓝牙扫描需要）。
- 退出登录清除本机该账号全部业务数据（协议同意记录为应用级状态，予以保留）。

## 5. 测试步骤

1. 全新安装（或清除应用数据后）打开 App：应先看到「欢迎使用湖师大文理助手」同意页，而不是主界面；此时点「同意并继续」应为禁用状态。
2. 切换两个标签，滑动协议到底部确认文字完整、可长按选择复制；屏幕旋转后已选标签与滚动内容保持正常。
3. 不勾选直接点「不同意并退出」→ 出现二次确认弹窗；确认后应用退出。
4. 勾选「我已阅读并同意…」→「同意并继续」变亮；点击后进入主界面，退出应用再打开不再弹同意页。
5. 进入「我的」→ 底部「用户协议与隐私政策」→ 打开只读查看页，可切换两个标签并返回。
6. 清除应用数据（或卸载重装）后再次打开，同意页重新出现。
7. 自动化验证：`gradlew.bat :app:testDebugUnitTest` 全部 119 例通过（其中 `LegalDocsTest` 3 例）。
