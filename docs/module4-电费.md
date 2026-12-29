# 模块四：寝室电费（易校园）+ 趣智校园余额显示修复（v0.4.0，已完成）

> 本版本在 v0.3（课表 / 趣智校园洗澡 / 趣智校园饮水机）基础上新增：
> 1. **寝室电费查询**：顶部底部导航新增「电费」页；通过易校园扫码授权（本机一次性回调）或手动填写 `shiroJID` Cookie 登录；选择校区→楼栋→楼层→房间后查询剩余电量/余额，显示更新时间，并用**折线图展示本寝室电费（剩余电量）随时间的变化曲线**；历史记录按账号、按寝室保存在本机，断网也可回看。
> 2. **趣智校园余额显示修复**：原实现只读 `accountRealMoney` 且请求失败时以 `0.00` 冒充余额。现改为：优先使用接口返回的 `money`（总余额），缺失时按「真实充值余额 + 赠送余额」合计；三者都缺失或余额请求失败时显示「¥—」与失败原因，不再显示错误的 `¥0.00`；同时分别展示充值余额与赠送余额；下方注明“余额变化以服务器为准”。
>
> 编译与测试状态：`BUILD SUCCESSFUL`，单元测试 **96/96** 通过（新增电费解析 10、电费网络 11、扫码回调服务 8、余额解析 3）。

## 1. 交付物

| 交付物 | 路径 |
| --- | --- |
| 完整工程源码 | `campus-app/` |
| 调试 APK（含课表 + 趣智校园 + 电费） | `campus-app/dist/campus-assistant-v0.4-debug.apk` |
| 源码压缩包 | `campus-app/dist/campus-app-v0.4-src.zip` |
| 本说明 | `campus-app/docs/module4-电费.md` |
| 打包方法与使用说明 | `campus-app/docs/packaging-and-usage.md` |

### 新增 / 修改源码文件

| 文件 | 变更 | 职责 |
| --- | --- | --- |
| `data/electricity/ElectricityModels.kt` | 新增 | `ElecCredential`、`ElecCredentialParser`（从 `shiroJID=...` 或完整 Cookie 中提取值）、`ElecOption`、`ElecRoom`（本机隔离 key 为字段 SHA-256 前 32 位）、`ElecRoomSurplus`、`ElecReading`、`ApiEnvelope`、`ElecResult` |
| `data/electricity/ElectricityParsing.kt` | 新增 | 参考 `astrbot_plugin_electricity_monitor/core/client.py` 的解析规则：`data.rows` 列表（校区/楼栋/楼层/房间字段候选、缺编码跳过）、余量解析（标准 `surplus/amount` 与 ISIMS `surplusList` 表计结构，优先 `mdname` 含“电”的表，`soc/totalSocAmount` 与 `meter.surplus/amount` 回退） |
| `data/electricity/ElectricityClient.kt` | 新增 | OkHttp 客户端：表单 `params`（JSON 字符串）+ `platform=YUNMA_APP`、`type` 等参数；Cookie `shiroJID`；`User-Agent: YUNMA_APP`；各接口见第 3 节；401 / `statusCode` 204 判定登录过期，触发一次凭据刷新回调重试；只向同域地址附带 Cookie；区分网络失败与业务失败 |
| `data/electricity/ElectricityQrAuth.kt` | 新增 | 扫码授权：生成一次性 43 字符 URL-safe token；生成回调地址 `http://127.0.0.1:6190/electricity-monitor/qr/callback/<token>`；构造易校园授权 URL（参考 `core/qr_auth.py` 的 `build_authorize_url`） |
| `data/electricity/ElectricityQrServer.kt` | 新增 | 仅监听 `127.0.0.1` 的一次性回调 HTTP 服务：`GET /electricity-monitor/qr/health` 健康检查（不消耗 token）；`GET /electricity-monitor/qr/callback/{token}?ymCode=...`（缺 `ymCode` 时取 `code`），token 不匹配/无等待流程返回 410，成功后返回中文提示页并完成授权结果；绑定端口优先 6190，被占用时退回系统分配端口（二维码使用实际端口） |
| `data/electricity/ElectricityRepository.kt` | 新增 | 凭据本地加密保存；按账号（`ymId` 哈希）与寝室 key 隔离的历史记录 `<user>/electricity.json`；`mergeReadings`：按时间戳去重（保留最新）、以最新采集时间为基准保留 30 天、最多 2000 点；登录/退出清理 |
| `ui/electricity/ElectricityViewModel.kt`、`ElectricityScreen.kt` | 新增 | 电费页：登记状态、登录（扫码 / 手动 Cookie）、寝室选择四级弹窗、查询与下拉/按钮刷新、错误与加载态、余额与剩余电量卡片、更新时间、历史折线图（带坐标轴与刻度、点按查看数值）、退出登录；在页面切到前台或切回「电费」页时自动刷新 |
| `ui/AppRoot.kt` | 修改 | 底部导航改为四个标签：**课表 / 趣智校园 / 电费 / 我的**；「我的」页显示易校园登录状态与退出说明；「退出全部登录并清除本机数据」同时清除易校园凭据与电费历史 |
| `data/qzxy/QzxyModels.kt` | 修改 | `WalletData` 新增 `money`、`totalBalance`、`realMoney`、`givenMoney`（缺失时为 null，不以 0 冒充） |
| `ui/usage/UsageScreen.kt` | 修改 | 余额卡片显示总余额（`money` 优先，否则充值+赠送合计）、分别显示充值/赠送余额；余额加载中/失败/为空时显示「¥—」与中文原因，不再显示错误的 `¥0.00`；成功时显示获取时间 |
| `app/build.gradle.kts` | 修改 | 新增 `com.google.zxing:core:3.5.3`（在手机本地生成易校园授权二维码），`versionCode 4` / `versionName "0.4.0"` |
| 测试（`app/src/test/...`） | 新增 | `data/electricity/ElectricityParsingTest.kt`（10）、`ElectricityClientTest.kt`（11，MockWebServer）、`ElectricityQrServerTest.kt`（8）、`data/qzxy/WalletDataTest.kt`（3） |

## 2. 已实现功能

1. **易校园登录（两种方式）**
   - **扫码授权**（推荐，交互与参考项目一致）：在「电费」页点「生成授权二维码」→ 页面显示二维码与有效期倒计时；用**同一台手机**上的易校园 App 扫码并确认 → 易校园访问本机 `127.0.0.1:端口` 回调地址 → App 收到一次性 `ymCode` → 用 `ymCode` 向易校园换取 `shiroJID` 与 `ymId` → 保存并查询电费。若二维码过期可点「重新生成」（旧 token 立即失效）。**注意：回调地址是本机回环地址，因此必须同一台手机扫码；两台设备扫码收不到回调。**
   - **手动填写 Cookie**：若扫码环境受限，可展开「手动登录」，粘贴易校园网页端/抓包得到的 `shiroJID=...`（或完整 Cookie 文本），App 会提取 `shiroJID` 值并验证。手动方式 `ymId` 可为空，换码接口仅依赖 Cookie。界面会提示该 Cookie 属于敏感凭据，仅保存本机。
2. **查询寝室电费**：登录后点「选择寝室」→ 依次选择校区、楼栋、楼层、房间（每级数据从易校园位置接口实时拉取，选择后自动进入下一级）→ 保存后立即查询当前剩余电量（`surplus`）、金额余额（若接口返回 `amount`）、接口显示房间名（`displayRoomName`）。
3. **更新时间**：余额卡片显示“更新于 YYYY-MM-DD HH:mm:ss”；加载中显示“正在查询…”，失败显示中文原因（如登录已过期、余额不足、网络超时等），且不覆盖上次成功的数据与曲线。
4. **电费变化曲线**：页面底部有「电费变化曲线」卡片，用 Canvas 绘制折线图（横轴时间、纵轴剩余电量/金额，范围自动适配，带刻度与网格），展示本寝室本机保存的历史采集点；点击数据点可查看该次采集的数值与时间。**每次成功查询（含打开页面自动刷新、手动刷新）都会把本次读数追加到曲线**，按时间排序、去重、保留最近 30 天与最多 2000 个点；无历史时显示空态说明。
5. **离线可看**：寝室位置、最近一次查询结果和全部历史曲线保存在本机；断网或接口失败时仍显示上次成功查询的数据与曲线，并标注失败原因。
6. **稳定性**：所有网络请求设置超时；查询/授权进行中禁用重复点击；登录过期（HTTP 401 或业务 `statusCode=204`）会尝试用已保存凭据重试一次，仍失败则清除会话并提示重新登录；易校园二维码 token 一次性、失败返回 410 并给出中文提示；易校园与趣智校园使用各自独立的账号/会话，互不影响；退出登录或「退出全部登录并清除本机数据」会删除该用户的易校园凭据、寝室选择与电费历史。
7. **隐私**：`shiroJID` / `ymId` 仅保存在 Android Keystore 加密的 `EncryptedSharedPreferences`；电费历史按账号哈希与寝室 key 存放在应用私有目录 `files/users/<账号哈希>/electricity.json`；界面与日志不打印 Cookie 值；源码、测试、文档不含真实账号、Cookie、Token、姓名、学号或设备绑定信息。

## 3. 易校园接口（本次实现所依据的接口）

> 说明：以下路径与参数来自对参考项目 `E-Campus-Electricity-main`（易校园小程序抓包记录）与 `astrbot_plugin_electricity_monitor-main`（Python 客户端，`core/client.py`）的核对；本次开发环境未使用真实易校园账号联调，因此**均未在真实服务器上验证**，仅通过本地 MockWebServer 单元测试验证请求构造与响应解析。若真机返回与预期不符，请按第 6 节提供脱敏返回记录。

| 步骤 | 方法与路径 | 关键参数 | 说明 |
| --- | --- | --- | --- |
| 基础地址 | `https://application.xiaofubao.com`（参考） | — | 所有请求表单携带 `params`（JSON 字符串）、`platform=YUNMA_APP` 等 |
| 校区列表 | `POST /app/electric/queryArea` | `params={platform, ymId, type:1}` | 响应 `data.rows`：`id`、`areaName` |
| 楼栋列表 | `POST /app/electric/queryBuilding` | `params={platform, ymId, areaId}` | 响应 `data.rows`：`buildingCode/buildingId/id/code`、`buildingName` |
| 楼层列表 | `POST /app/electric/queryFloor` | `params={platform, ymId, areaId, buildingCode}` | 响应 `data.rows` |
| 房间列表 | `POST /app/electric/queryRoom` | `params={platform, ymId, areaId, buildingCode, floorCode}` | 响应 `data.rows` |
| 查询余量（标准） | `POST /app/electric/queryRoomSurplus` | `params={platform, ymId, areaId, buildingCode, floorCode, roomCode}` | 响应 `data.surplus`（剩余电量）、`data.amount`（余额，仅当与 surplus 同时存在时作为余额）、`displayRoomName` |
| 查询余量（ISIMS 表计） | `POST /app/electric/queryISIMSRoomSurplus` | `params={platform, ymId, areaId, buildingCode, floorCode, roomCode, data}` | 响应 `data.surplusList`：选 `mdname` 含“电”的表；`data.soc` / `meter.surplus` / `meter.totalSurplus` 为剩余量；`data.totalSocAmount` / `data.amount` / `meter.amount` 为余额。标准接口返回 `success=false` 且 message 为“房间信息不存在”等时回退到此接口 |
| 扫码换码 | `GET /app/login/getUser4Authorize`（参考 `qr_auth.py`） | 查询参数 `ymCode`、`authType`、`platform`、`schoolCode` 等 | 响应头 `Set-Cookie: shiroJID=...` 与 `data.ymId`；参考项目先经 `https://application.xiaofubao.com/app` 302 到 `/app/login?redirect=...` 再提交 |
| 授权页地址 | `https://application.xiaofubao.com/app/login?redirect=<URL 编码的 127.0.0.1 回调地址>` | `ymId` 等 | 生成二维码内容；易校园 App 扫码后跳转到本机回调 |

响应包裹：`ApiEnvelope(success, message/msg, data, statusCode)`；HTTP 401 或 `statusCode=204` 视为登录过期。

## 4. 编译方法（已在本机验证通过）

环境要求：JDK 17 + Android SDK（Platform 35）+ 工程自带 Gradle 8.9 wrapper。

```bat
set JAVA_HOME=C:\Users\admin\campus-toolchain\jdk\jdk-17.0.2
set ANDROID_HOME=C:\Users\admin\campus-toolchain\android-sdk
cd campus-app
gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

- 本次产物：`app/build/outputs/apk/debug/app-debug.apk`（43,484,963 字节），已复制为 `dist/campus-assistant-v0.4-debug.apk`。
- 本次构建首次新增 `com.google.zxing:core:3.5.3` 依赖，换机器首次构建需联网下载依赖。

## 5. 测试步骤

### 5.1 自动测试（已通过，96 例）

```bat
gradlew.bat :app:testDebugUnitTest
```

- 课表解析 15、课表手动修改/作息校验 15
- 趣智加密 3、趣智网络 10、洗澡/饮水控制器 14、设备分类 5、文案 2、**余额解析 3**
- **电费解析 10**：列表字段候选、缺编码跳过、区域 id 优先、`rows` 缺失返回 null、余量标准结构、标准结构缺 surplus 用 amount 且无余额、ISIMS `soc/totalSocAmount`、ISIMS 回退电表 `surplus/amount`、缺字段错误文案、`mergeReadings`（30 天裁剪、去重、排序、2000 上限）。
- **电费网络 11**（MockWebServer）：`queryArea` 表单参数（`platform`、`ymId`、`type`、Cookie、UA）与解析；`rows` 缺失错误；标准余量；ISIMS 回退（先 `queryRoomSurplus` 返回 `success=false`，再 `queryISIMSRoomSurplus` 并检查 `data` 字段）；其它错误不回退；401 与 `statusCode=204` 判登录过期；Cookie 轮换回调更新凭据；断网返回网络错误；无凭据返回未登录错误；`exchangeAuthorizationCode` 经 302 → `/app/login?redirect=...` → `POST /app/login/getUser4Authorize` 并取 `Set-Cookie shiroJID` 与 `ymId`；缺少 `shiroJID` 的错误文案。
- **扫码回调服务 8**：临时端口启动；`/health` 返回 200 且不消耗 token；未知路径 404；回调接收 `ymCode/authType/platform/schoolCode`；缺 `ymCode` 回退 `code`；错误 token 返回 410 且不影响等待中的流程；取消后返回 410；无 code 回调页面返回 200 但授权结果失败；授权 URL 编码与 token 长度（43）。

### 5.2 真机 / 模拟器手工测试清单

准备：手机联网；一台已安装并登录**易校园 App** 的手机（用于扫码授权）；或一个有效的易校园 `shiroJID` Cookie（手动方式）。

1. 安装 `campus-assistant-v0.4-debug.apk`，确认底部有四个标签：课表 / 趣智校园 / 电费 / 我的。
2. 进入「电费」页：
   - 无登录态时显示登录引导；点「生成授权二维码」，确认出现二维码和倒计时，点「重新生成」后旧二维码失效并刷新倒计时。
   - 用本机易校园 App 扫码并确认授权（同一台手机），返回 App 应自动完成登录（若未自动完成，点一次刷新；仍失败请记录提示文案）。
   - 展开「手动登录」，粘贴 `shiroJID=...` 或完整 Cookie 提交，确认能登录；粘贴空值/含空格非法值应给出中文提示。
   - 无效/过期 Cookie 应提示“易校园登录已过期/请重新登录”，不能崩溃。
3. 点「选择寝室」：依次选择校区、楼栋、楼层、房间，每级列表应来自接口；取消任意一级不改变已保存寝室。
4. 保存寝室后：余额卡片显示剩余电量（度）与金额余额（如接口返回）、房间名与“更新于 …”时间；点刷新应更新时间与数值。
5. **曲线验证**：连续刷新 2–3 次（数值随时间变化），曲线点数应增加；杀掉 App 重开（不刷新）应仍能看到上次数据与曲线；断网时刷新应提示网络错误但保留已有数据与曲线；点击折线区域查看点数值/时间。
6. 查询多个不同寝室：曲线应各自独立；切回原寝室应恢复原曲线。
7. 退出登录（「我的」→“退出全部登录并清除本机数据”）：重新进入「电费」应为未登录状态，历史曲线应已清空。
8. **趣智校园余额修复验证**：进入「趣智校园」页，余额卡应显示总余额（与趣智官方 App/充值+赠送合计一致）；网络失败时显示「¥—」与原因，而不是 `¥0.00`；刷新成功后显示获取时间。
9. 隐私检查：在 `files/users/` 与 `shared_prefs/` 中确认无明文密码/Cookie（电费与趣智的会话存在加密存储中；本机历史文件只含读数与时间）。

## 6. 已知限制与需要真机确认的事项

1. **易校园接口未实机联调**：上述接口按参考项目实现并通过 MockWebServer 单测；若学校/易校园版本更新导致路径、参数或返回结构变化，会出现“请求失败/解析失败”的中文提示。此时请提供**脱敏后的请求 URL 与返回 JSON**（去掉 Cookie、姓名、学号、房间号等个人信息），即可按真实返回适配。
2. 扫码授权依赖本机回环地址（`127.0.0.1:6190`，被占用时自动换端口），必须**同一台手机上用易校园扫码**；在模拟器或无易校园 App 的环境请使用手动 Cookie 方式。
3. 部分学校易校园可能对扫码授权带额外风控（如 `schoolCode`、`authType` 等参数校验）；如扫码后回跳失败，请提供易校园扫码后打开的完整 URL（脱敏 Cookie）以便核对参数。
4. 电费单位（度/元）与精度以接口返回为准，App 原样显示；`surplus` 为剩余电量，`amount` 为金额余额，两者含义不同，界面分别标注。
5. 曲线只记录使用本 App 期间成功查询到的读数（本机历史），不会从易校园拉取历史账单；首次使用曲线只有一个点，属于正常现象。
6. 趣智校园余额：总余额优先取 `money` 字段，缺失时用“充值+赠送”合计；若接口实际含义与文档不同，请以官方 App 显示为准并提供脱敏返回数据，便于修正字段映射。

## v0.6.0 更新（按用户反馈）

1. **移除「手动填写登录态」**：只保留易校园扫码授权一种登录方式；`ElectricityRepository.loginWithShiroJid` 与界面上的手动 Cookie 入口已删除（扫码回调得到的 `ymCode` → `getUser4Authorize` 换取 `shiroJID` 后仍经 `validateAndSave` 校验并加密保存）。
2. **修复「易校园位置接口响应缺少 rows 列表」**：参考实现 E-Campus 的 `queryArea` 读的是 `data.rows`，而本 App 之前只读响应顶层的 `rows`。现在 `ElectricityParsing.parseOptions` 同时兼容顶层 `rows` 与 `data.rows`（顶层存在时优先），`ElectricityClient.options()` 直接传入完整响应体。新增单元测试覆盖 `data.rows` 结构与二者并存的情况。
3. **趣智校园余额显示**：只展示接口返回的账户总余额；不再显示「充值余额 / 赠送余额」明细（该明细容易与真实到账余额不一致，用户反馈显示 5250 元为错误值）。

## v0.6.1 更新（修复「校区ID不能为空」）

1. **原因**：参考实现 astrbot 的 `session.post(url, params=query)` 实际是把参数放进 **URL 查询串**、请求体为空；只有 ISIMS 回退接口的 `data=query` 才是 `application/x-www-form-urlencoded` 扁平表单。之前 App 误把参数整体写成表单字段 `params=<JSON>`：`queryArea` 因 `type=1` 恰好是默认值仍能返回，但 `queryBuilding` 服务端读不到 `areaId`，报“校区ID不能为空”。
2. **修复**：`ElectricityClient.apiCall` 普通接口改为把 `platform`、`ymId`、`areaId`、`buildingCode`、`floorCode`、`roomCode`、`type` 等放进 URL 查询串（空表单体），`queryISIMSRoomSurplus` 改为扁平表单字段。`ElectricityClientTest` 已同步改为断言查询串参数，并验证 ISIMS 表单字段。
3. **验证**：`gradlew.bat :app:testDebugUnitTest :app:assembleDebug` 通过，99 例单元测试 0 失败。

## v0.7.0 更新：只显示余额 + 年/月/日「电费余额变化趋势」曲线

按用户反馈与需求规格增量修改（未重写整个模块）：

1. **去掉「剩余电量 X 度」**：余额卡只显示电费余额（`¥xx.xx`）、房间名与「最近更新」时间；`ElecRoomSurplus.value` 仍参与解析与历史兼容，但界面不再展示度数。
2. **打开 App 记录一次余额**：`AppRoot` 启动时调用 `ElectricityViewModel.recordOnAppOpen()`——已登录且已绑定寝室时查询一次余额并尝试记录；未登录/未绑寝室直接跳过。仓库 `ElectricityRepository.appendReading` 里做 60 秒去重：距离上一条记录不足 `60_000 ms` 的打开/刷新直接忽略，不新增记录（`ElecTrendRules.shouldRecord`，含系统时间回拨保护）。历史保留策略由 30 天/2000 条扩展为约 1100 天/20000 条，以支持年视图。
3. **新曲线文件**：新增 `data/electricity/ElectricityTrend.kt`（视图模式、聚合、60 秒规则、最高/最低点）与 `ui/electricity/ElectricityTrendChart.kt`（`ElectricityTrendCard` 自绘 Canvas 图表）。图表库选择：**不引入第三方库**，用 Compose `Canvas` 自绘——曲线/预警线/点值标注/45° 标签都需要精确控制且要绘制空槽断线，自绘可避免额外约 1.5 MB 依赖体积，并完全支持离线构建；如以后要加缩放/手势可再换 Vico 等。
4. **视图与聚合**：顶部「日 / 月 / 年」切换 + 左右箭头与日期选择器（默认跟随最新记录）：
   - 日视图：当天全部记录，横轴 `HH:mm`；
   - 月视图：按天聚合，每天取当天最后一条；无记录的天为 `null`；
   - 年视图：按月聚合，每月取该月最后一条；无记录的月为 `null`；空槽位留空不连线、不补值。
5. **图表样式**：平滑曲线（Catmull-Rom 转三次贝塞尔，控制点限制在绘图区）、纵轴从 0 开始、浅色水平网格、曲线下渐变填充、数据点小圆点、50 元红色虚线预警线（低于预警线标红其余标蓝）、标注当前视图最高/最低点（圆角小标签）、标题「电费余额变化趋势」、副标题显示时间范围与聚合方式、时间标签旋转 45°；数据点 ≤10 个时静态标数值，多于 10 个时点击/拖动查看选中点的具体时间与余额。
6. **测试**：新增 `ElectricityTrendTest`（60 秒规则、采样解析、日/月/年聚合与空槽、最高最低点）；更新 `ElectricityParsingTest` 的 `mergeReadings` 断言（1100 天保留）。共 109 例单元测试全部通过。

## v0.7.1 更新：趋势图纵轴自适应缩放

修复“纵轴固定 0~60（为显示 50 元预警线），低余额小幅波动被压成一条直线”的问题：

1. **纵轴默认自适应**（`ElecTrendRules.adaptiveYAxis`）：按当前选中视图（日/月/年）内数据的 min/max 计算——上下各留数据跨度的 25% 作为 padding；最小跨度 1 元（所有值相等时以中点为轴展开，避免纵轴过窄）；余额非负，下限不低于 0 元（触底时整体上移保持跨度）；刻度取 1/2/2.5/5/10×10ⁿ 的“好看”步长并对齐边界。
2. **预警线条件渲染**：50 元预警线仅当 `50 ∈ [axis.min, axis.max]` 时绘制（`TrendYAxis.warningVisible`）；若余额区间远低于 50 元或高于 50 元，则隐藏虚线，并在图表上方显示预警状态文字（“当前余额均低于/高于 50 元预警线（Y 轴自适应，预警线已隐藏）”），不再为画预警线强行拉大纵轴范围。
3. **固定刻度保留为可选**：卡片标题右侧新增「Y轴·自适应 / Y轴·固定」切换按钮，固定模式沿用旧逻辑（下限 0、上限至少包含 50 元预警线，`ElecTrendRules.fixedYAxis`）。
4. **测试**：`ElectricityTrendTest` 新增 6 例（小幅波动缩放、全等值最小跨度、不低于 0、预警线可见性、大跨度 padding 不被预警线拉高、固定模式），共 115 例单元测试全部通过。

## v0.7.2 更新：余额预警、可自设预警线与趋势图细节（按用户反馈）

1. **低余额警示**：余额低于预警线时，余额卡片整体变为警示色（`errorContainer`），金额标红，标题旁显示“余额不足”标签，并提示“余额低于预警线 ¥xx，请及时到‘易校园’官方 App 充值电费。”
2. **预警线可自行设置**：趋势卡片副标题行右侧新增“预警线 ¥xx”按钮，点击弹出设置对话框（输入 0–100000 元，默认 50）；保存后按账号保存在本机 `elec_warning.json`，并立即作用于余额卡片警示、曲线标红和虚线位置。纵轴自适应/固定模式都会参考该预警线。
3. **日视图横轴按真实时间排布**：`ElectricityTrend.daySeries` 仍保留每条记录的真实时间戳；绘图时按时间戳比例计算横坐标（间隔越大点距越大），并在绘图前合并间隔不足 60 秒的相邻记录（只保留最后一条），避免同一分钟内画出很多重复点。
4. **减少圆点与修复重叠**：数据点超过 8 个时不再逐个画圆点并标数值，只绘制最高点、最低点与选中点（最高/最低已有胶囊标签，选中点在图表下方显示数值）；最高与最低为同一点时，最高标签在上、最低标签在下，不再互相重叠；横轴时间标签区加高到 70dp、起点下移，并按旋转 45° 后的实际宽度把标签限制在绘图区内，不再与纵轴“0”刻度重叠。
5. **文案改为用户语言**：趋势图副标题改为“当天每次记录 / 每天最后一次记录 / 每月最后一次记录”；电费说明卡去掉了“接口返回”“按月聚合”等开发者表述，改为“打开 App 或刷新成功时会记录一次余额，用于绘制趋势曲线”等。
6. **测试**：`ElectricityTrendTest` 新增 1 例日视图合并 60 秒内重复记录并保留真实时间戳的用例，共 116 例单元测试全部通过。
