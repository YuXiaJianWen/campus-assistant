# 校园 App 第 1 步：参考项目与本校系统分析、技术方案、待确认问题

> 本文件不包含任何真实账号、密码、姓名、学号、Cookie 或设备绑定信息。测试阶段仅做只读联调（登录 + 读课表），网页/JSON 中间产物均已删除。

## 0. 已完成验证（结论先行）

| 验证项 | 结果 |
| --- | --- |
| 本校教务系统可访问 | 是，`http://221.233.125.126:8094`，Server: `ZFSOFT.Inc`，正方教学管理信息服务平台 V-9.0 |
| 教务账号密码登录 | 通过（RSA 加密密码 + csrftoken → 302 跳转链 → `index_initMenu.html?jsdm=xs`） |
| 课表真实数据 | 通过：`POST /jwglxt/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151` 返回 JSON，2026-2027 学年第 1 学期共 14 条课程 |
| 学期切换 | 通过：2026-2027-2、2025-2026-1、2025-2026-2 均返回 200 JSON（测试账号这些学期为 0 条） |
| 图形验证码 | 初始登录页不含验证码字段；`/jwglxt/kaptcha` 返回 JPEG；页面 JS 中可见 `yzcskz=3`（最大失败次数）与 `dlsbsdsj=3`（锁定 3 分钟）的锁定逻辑。失败达到阈值后是否强制图形验证码未实测（按页面脚本推断为失败 2 次后提示，本次未触发失败） |
| 周次基准 | 教务课表接口**不返回**当前周次/开学日期；`/jwglxt/xtgl/index_cxXl.html` 返回 200 空响应 → 需用户设置“第 1 教学周周一”或提供校历 |
| 趣智校园 API 存活 | 通过匿名探测：`/account/wallet` 返回 `errorCode=8, "未获取到用户信息，请重新登录"`；`GET /user/login` 返回 `errorCode=5, "请求方式错误"` |
| 趣智校园登录/下单 | 未验证（需要真实趣智账号在 App 内联调；未使用用户的趣智凭据） |

## 1. 参考项目 A（newclass-main.zip）

- 技术栈：Flutter 3.50.1 / Dart `^3.14.0`；`name: newclass`，版本 `1.10.1+41`，定位为另一所学校（NUSTTI）的课表 + 宿舍电费 App。
- 结构：`lib/core/{schedule,models,storage,ui,widgets}`、`lib/data/*`、`lib/features/{schedule,academic,briefing,calendar,campus,classrooms,electricity,friends,pickup,report,search,settings,setup,study,tasks,update,wallpaper,weather}`、`lib/theme/*`。
- 底栏为 5 个入口：今日课表 / 课表 / 学习 / 校园 / 设置。
- 课表链路：`lib/data/schedule_api.dart` + `schedule_service.dart` 负责 CAS 登录（`cas_crypto.dart`）、图形验证码 OCR（`captcha_ocr.dart`，ddddocr ONNX）、Cookie 会话（`cookie_session.dart`）；`lib/core/schedule/schedule_parser.dart` 解析 HTML 的 `table#kbtable`（因此**不宜**直接用于本校 JSON 接口）。
- 周次逻辑：`lib/core/models/schedule_data.dart` 的 `SemesterCalendar` 按“用户设置的开学第一周周一”计算周次（`mondayOf` / `startOfWeek` / `weekForDate`）；`schedule_parser.dart` 支持 `单周/双周` 奇偶周过滤与区间展开。
- 课表功能模块（可借鉴交互，不搬代码）：`week_grid.dart`（周视图网格）、`day_agenda.dart`（按天列表）、`home_layout.dart`、`course_sheets.dart`、`schedule_conflicts.dart`、`schedule_edits.dart`、`schedule_preferences.dart`、`schedule_sync_review.dart`、`insights.dart`、`today_agenda.dart`。
- 超出本次需求的功能（不迁移）：电费、空闲教室、考试、成绩、待办/学习、拾物、天气、壁纸、好友、学期报告长图、备份、自动更新、小组件。
- 必须清除的隐私/合规项：
  - 作者信息：`settings_screen.dart:255` 的 `作者 · adnogpu`、`about_page.dart` 的作者项；
  - 使用统计默认开启（1.9.0 起）：`lib/core/usage_tracker.dart`、`lib/features/settings/usage_preferences.dart`，向 newclass 官网 EdgeOne 云函数 `POST /api/usage` 上报日期/随机标识/前台时长，含“首次提示、默认开启”逻辑 → 一律不引入；
  - 自动更新（gh-proxy 下载安装包）、好友/云备份、天气/壁纸等外部请求 → 不引入。

**可借鉴**：信息架构与视觉语言（`theme/liquid_glass.dart`、`liquid_navigation.dart`、`palette.dart`、`app_theme.dart`）、周视图 + 日视图双模式、周次切换、课程详情底部弹层、冲突/调休提示、同步预览、离线缓存 + 手动刷新、缓存管理。

## 2. 参考项目 B（QuZhiXiaoYuan-master.zip）

- 技术栈：原生 Android Kotlin + Jetpack Compose（Material3）；包名 `com.hualala.linyu`，版本 3.0.2，minSdk 26 / compileSdk 36 / targetSdk 36；47 个 `.kt` 文件。
- 依赖：Compose BOM、Retrofit + Gson、OkHttp、Eclipse Paho MQTT + mqtt-android、`androidx.security:security-crypto`（`EncryptedSharedPreferences` + `MasterKey` AES256_GCM）、CameraX + ML Kit 条码扫描、BLE 扫描。
- 文档：项目根目录 `API-qzxy.md`（1191 行，含认证、钱包、设备、开/关阀、MQTT、流程图、踩坑）、`PROJECT.md`、`开发者指南.md`、`SECURITY.md`。
- 关键代码：`data/QzxyService.kt`、`api/NetworkModule.kt`、`data/AuthRepository.kt`、`data/ShowerController.kt`、`data/BalanceEstimator.kt`、`service/ShowerWatchService.kt`、`utils/{PrefsHelper,MqttManager,BluetoothScanner,MD5Utils}.kt`、`ui/{LoginScreen,MainScreen,ShowerScreen,WalletScreen,DeviceDetailDialog,DeductConfirmDialog}.kt`、`model/{LoginModels,DeviceModels,ActiveOrder,MqttModels}.kt`、`QrScanActivity.kt`。

### 趣智校园接口要点（来自 B 文档 + 源码 + 本次存活探测）

- Base：`https://v3-api.china-qzxy.cn`；GET 参数在 query，POST 为 `application/x-www-form-urlencoded`；响应统一 `{success, errorCode, errorMessage, data}`，**以 body 的 success/errorCode 为准，HTTP 200 不代表成功**。
- 登录：`POST /user/login`，参数 `telephone`、`password`（明文密码 MD5 后取**后 10 位并转大写**）、`phoneSystem=android`、`type=0`、`version=6.5.24`；返回 `userId / telephone / loginCode / hasPassword / userAccount{projectId, accountId, userId, name, accountRealMoney}`。
- 后续请求认证参数（GET 与 POST 都带）：`loginCode, userId, accountId, projectId, telephone, telPhone`（`telPhone` 须与 `telephone` 相同，缺失时服务端报手机号必填错误）、`phoneSystem=android, version=6.5.24`。
- 主要接口：
  - `GET /account/wallet` 余额
  - `GET /device/info/mac?macAddress=` 设备信息（deviceId, deviceName, snCode, macAddress, withholdMoney, onlineStatusId, bigTypeId/Name）
  - `POST /order/tcpDevice/downRate/rateOrder`（`xfModel=0&snCode=`）开阀
  - `POST /order/tcpDevice/query/rateOrder/using`（`xfModel=0&snCode=`）查进行中订单，拿 `orderNo`
  - `POST /order/tcpDevice/closeOrder`（`snCode&orderNo`）关阀
  - `POST /order/tcpDevice/query/downRateResult`、`/order/tcpDevice/closeOrder/result/query`、`/order/consumeOrder/result/query` 结果查询
  - `GET /order/query/account/bill/list?month=yyyy-MM&billRequestType=2`、`/order/query/account/bill/detail` 账单
  - 另有短信注册/登录（secret = MD5(前3位+后4位+`klcx`)）、找回密码、一卡通、使用码等接口。
- 设备类型：热水器 / 洗手台 / 饮水机；饮水机 = `bigTypeId == 5`，或设备名含“饮水/直饮/冷水”等；冷/热水由名称中的“热/开水”或 `bigTypeName` 判断。B 的设备类型判断、图标、显示名逻辑在 `model/DeviceModels.kt`。
- 二维码：`KLCXKJ-Water,M,<MAC>`（`QrScanActivity.kt`），BLE 扫描名包含 `KLCXKJ-Water`（不区分大小写）。
- MQTT：`tcp://47.107.37.60:1883`（匿名、随机 ClientId），主题 `app_downRate_{phone}`、`app_shutdownOrder_{phone}`、`app_uploadData_{phone}`，用于实时拿 `orderNo`/消费金额；HTTP 轮询 `queryUsing` 兜底。
- 错误语义：`1` 参数缺失（HTTP 200）、`12` 账号或密码错误、`29` 验证码过期、`39` 手机号已被绑定、`46` 验证码错误、`53` 操作频繁、`307` 设备正在使用、`4004` 设备不存在；登录失效可由 `errorCode=8` / message 含“登录/token/失效/过期/认证/未登录”或 HTTP 401/403 判定。
- 稳定性设计（B 已实现，保留并加强）：按钮防重 → 加强为互斥锁 + 状态机；超时/网络失败先 `queryUsing` 查真实状态，不盲目重试；订单存在时恢复状态（`isOwner`）；前台服务定时查询。

### B 中必须清理的内容

- 作者信息：`ui/UserScreen.kt:1461` 的 `制作者：yehu-imei`；
- 自更新：Gitee 下载地址 `https://gitee.com/yehu-imei/linyu/releases/download/v2.2.2/linyu-v2.2.2.apk`、`api.github.com` 更新检查、`REQUEST_INSTALL_PACKAGES` 权限；
- 源码检索未发现第三方统计/广告 SDK（未见 umeng/bugly/admob 等），但需在最终 APK 依赖树复核；
- 首页小组件、主题背景自定义、使用码、短信登录/注册、找回密码、账单页等超出需求的功能不迁移（如需另行确认）；
- 权限收敛：保留 INTERNET / CAMERA / BLE 扫描 / 前台服务 / 通知，去掉安装包权限；位置权限按 Android 版本最小化（BLE 扫描在 Android 12+ 不需要定位）。

## 3. 本校教务系统分析（实测）

### 3.1 基本信息

- 地址：`http://221.233.125.126:8094`，仅 HTTP（明文）；Server `ZFSOFT.Inc`，正方 V-9.0；根路径 `/` 404，所有接口前缀 `/jwglxt`。
- 登录页：`GET /jwglxt/xtgl/login_slogin.html` → 200，写 `JSESSIONID`（Path=/jwglxt，HttpOnly）。
- 隐藏参数：`csrftoken`（每页不同，形如 `uuid,uuid去横线`）、`language=zh_CN`、`xxdm=13256`、`mmsfjm=1`（密码加密开关）、`yzcskz=3`（最大失败次数）、`dlsbsdsj=3`（锁定时长，分钟）、`mmsrddcshkzfs=0`。
- 页面另有二维码登录 tab 与短信登录弹窗，本次均未使用、未验证。

### 3.2 密码加密与登录流程（已跑通）

1. `GET /jwglxt/xtgl/login_getPublicKey.html?time=<ms>` → JSON `{ "modulus": "<base64>", "exponent": "AQAB" }`；`modulus` base64 解码为 129 字节（首个字节 0x00），即 1024 位 RSA 公钥。
2. 客户端用 RSA/ECB/PKCS1Padding 加密明文密码并 Base64 编码，放入 `mm`。
3. `POST /jwglxt/xtgl/login_slogin.html?time=<ms>`，`application/x-www-form-urlencoded`：`csrftoken`、`language=zh_CN`、`yhm`、`mm`；验证码出现时加 `yzm`。
4. 成功：302 → `/jwglxt/xtgl/login_slogin.html` → 302 → `/jwglxt/xtgl/index_initMenu.html?jsdm=xs&_t=...` → 200。**成功判定须跟完重定向链**，第一跳 302 不代表成功。
5. 失败：200 返回登录页，提示 `用户名或密码不正确，请重新输入！`。失败计数查询：`POST /jwglxt/xtgl/login_cxDlxgxx.html`（`yhm=账号`）→ `0` 表示用户不存在，否则返回 `失败次数_时间戳`；页面 JS 规则：失败次数 ≥ 3 且距上次失败 < 3 分钟 → “您已超过最大登录失败次数，请在N秒后再登”；锁定时间过期后调用 `POST /jwglxt/xtgl/login_cxUpdateDlsbcs.html` 重置。
6. 图形验证码：`GET /jwglxt/kaptcha?time=<ms>` → JPEG；登录页初始不含 `yzm` 输入框与验证码图，页内 JS 留有 `dlcount >= yzcskz-1` 时显示 `#yzmDiv` 的逻辑（该段被注释，实际由服务端在失败后返回带验证码的页面/字段）；提交字段 `yzm`。失败阈值与验证码触发条件本次未实测（避免触发账号锁定）。本 App 只做账号密码 + 图形验证码（用户手动输入），不做 OCR、不做自动重试。

### 3.3 课表 URL 与请求

- 课表页：`GET /jwglxt/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default&su=<账号>`（200，页面内 `xnm` 默认 2026，`xqm` 默认 3；学年选项 1999–2026，学期取值 `3`=第1学期、`12`=第2学期、`16`=第3学期；页面加载 `/jwglxt/js/comp/jwglxt/pkgl/kbcx/xskbcx.js`）。
- 数据接口：`POST /jwglxt/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151`
  - Header：`Content-Type: application/x-www-form-urlencoded; charset=UTF-8`，`X-Requested-With: XMLHttpRequest`（实测可无 csrftoken；实现时若遇 403 再从课表页取 `csrftoken`）
  - Body：`xnm=2026&xqm=3&kzlx=ck&xsdm=&kclbdm=`
  - 返回：`application/json;charset=UTF-8`（2026-2027-1 共 20756 字节、14 条 `kbList`）。

### 3.4 课表 JSON 结构（实测字段）

- 顶层：`qsxqj, xsxx, sjkList, sjfwkg, xqjmcMap, xskbsfxstkzt, rqazcList, kbList, xsbjList, zckbsfxssj, djdzList, kblx, sfxsd, jfckbkg, xqbzxxszList, xkkg, sxgykbbz, jxhjkcList, xnxqsfkz`。
- `xsxx`（学生信息，属于敏感数据，仅存本机缓存）：`XNMC, XQMMC, XNM, XQM, XH, XH_ID, XM, BJMC, ZYMC, NJDM_ID, KCMS, KXKXXQ, XKKGXQ, XKKG, JFZT, ZYH_ID`。
- `kbList[]` 关键字段：
  - 时间：`xqj`（星期 1–7）、`xqjmc`、`jcs`（如 `1-2`、`1-3`、`6-8`）、`jc`（如 `1-2节`）、`jcor`（如 `1-3`）、`zcd`（周次表达式）、`oldjc`、`oldzc`
  - 课程：`kcmc, kch, kch_id, jxb_id, jxbmc, jxbzc, xm`（教师）, `xf, zxs, zhxs, kcxz, kcbj, kclb, skfsmc, khfsmc, ksfsmc, xslxbj, zyhxkcbj, bklxdjmc`
  - 地点：`xqmc`（校区名）、`cdmc`（教室）、`lh`（楼号）、`cdbh, cdlbmc, xqh_id, xqdm`
  - 状态：`sxbj`（页面 JS 中为 1 时按正常蓝色显示，非 1 红色斜体，语义未在页面说明）、`cxbj`（重修标记）、`sfjf`（是否缴费）、`kkzt, sfkckkb` 等
  - 噪声字段（前端分页/框架用，可忽略）：`listnav, pageable, queryModel, userModel, totalResult, localeKey, rangeable, date/dateDigit/dateDigitSeparator/year/month/day`（这些是今天日期，不是上课日期）。
- **周次表达式实测样例**：`1-16周`、`4-17周`、`9-16周`、`10-11周`、`10周`、`16周`、`4-6周(双),7-17周`、`4-6周,9-15周`。解析器必须支持：单周、区间、逗号多段、每段可带 `(单)/(双)`、可选“周”字与括号，全角/半角空格。
- **节次形态**：`1-2`、`1-3`、`6-8`（连堂 3 节）、`7-8` 等；`jcs` 为展示/主节次，`jcor` 在个别条目不等于 `jcs`（如 `16周` 的条目 `jcs=1-2`、`jcor=1-3`）→ 以 `jcs` 为准并对 `jcor` 做一致性校验。
- **同一时段多门课**：接口按“课程-时间批次”逐条返回，同一星期几 + 节次存在多条时不会合并；测试账号当前 14 条中未出现“周次重叠”的冲突，但存在“同一天、节次部分重叠、周次不相交”的例子（周四 `1-2节 第16周` 与 `1-3节 第4-6、9-15周`）→ 渲染与冲突判定须按“节次重叠 AND 周次相交”计算。
- `xqjmcMap`：`1..7 → 星期一..星期日`；`sjkList`（实践课）、`jxhjkcList`（计划课）、`rqazcList` 本次均为空，实现时保留空数组容错。

### 3.5 其他实测

- `GET /jwglxt/xtgl/index_cxXl.html` → 200 但 0 字节（无校历数据）。
- 切换学期：`xnm=2026&xqm=12`、`xnm=2025&xqm=12`、`xnm=2025&xqm=3` 均 200 JSON，`kbList=[]`。
- 菜单中确认的 gnmkdm：`N2151`/`N253508` 个人课表、`N214505` 班级课表、`N253512` 自主选课、`N358105` 考试查询、`N305005` 成绩查询、`N2158` 选课情况确认、`N100801` 个人信息。本 App 只使用 `N2151` 课表与登录相关接口。

### 3.6 未验证/风险点

- 教务会话超时时间与过期后的具体响应（302 到登录页 / 返回登录 HTML / JSON 错误）未实测 → 实现中按“请求被 302 到 login_slogin.html 或返回内容含登录表单”判定过期并提示重新登录。
- 学生手机网络（移动/WiFi）能否访问 `221.233.125.126:8094` 未验证。
- 教务系统仅在 HTTP 上提供服务 → Android 需在 `network_security_config` 中仅对该域名放行明文，其它域名保持 HTTPS。
- 测试账号历史学期无课表数据，未验证历史课表渲染差异。

## 4. 技术方案

### 4.1 技术栈建议（待确认）

**推荐：原生 Android，Kotlin 2.x + Jetpack Compose + Material 3 + Coroutines/Flow。**

理由：
1. 洗澡/饮水机是涉及扣费的关键链路，B 的 Kotlin 实现（OkHttp/Retrofit、Paho MQTT、BLE、前台服务、EncryptedSharedPreferences、防重与状态恢复）已在原生侧验证，直接沿用/重写最稳；
2. A 的登录（CAS + 验证码 OCR）、课表（HTML 解析）都是另一套系统，需重写；可复用的是交互和视觉，而 Compose 可以完整复刻（周网格、日列表、底部弹层、周次/学期切换）；
3. 单模块原生工程依赖少、构建快、无 Flutter 与原生 BLE/MQTT/前台服务桥接风险。

备选：Flutter（若更看重复用 A 的课表 UI 代码，则需重写登录和课表数据源，并用插件/平台通道重做 BLE+MQTT+前台服务）。

### 4.2 模块划分（单 `:app`，包名待定，建议 `cn.edu.<school>.campus` 占位）

- `core/network`：两个 OkHttp 客户端（教务、趣智），超时、错误映射、脱敏日志、明文白名单。
- `core/security`：Android Keystore 主密钥 + EncryptedSharedPreferences（凭据、loginCode）；每用户隔离键 = HMAC(provider + 账号标识)；退出登录清除该用户全部本地数据。
- `data/edu`：RSA 登录（PKCS#1 v1.5）、CookieJar、登录失败/验证码判定、课表 API、周次解析器（纯 Kotlin，可单测）。
- `data/qzxy`：登录、钱包、设备、开/关阀、订单状态、MQTT 监听（失败降级轮询）。
- `domain/schedule`：学期、周次基准、日/周视图模型、冲突计算。
- `feature/schedule`、`feature/shower`、`feature/water`、`feature/account`（登录/账号管理/设置）。
- 本地缓存：Room（或每用户 JSON 文件）+ EncryptedSharedPreferences；缓存按用户分区，登出即删。

### 4.3 稳定性与交互规则（实现约定）

- 开始前必须弹确认框：设备名、类型（热水器/洗手台/饮水机/冷热水）、位置、押金/余额、在线状态；离线/余额不足直接中文提示且禁止开始。
- 开始/结束按钮：单飞（Mutex）+ 状态机（Idle → Starting → Running → Stopping → Idle）；按钮在请求中禁用，防重复点击；`downRate` 超时或未返回 orderNo 时，只查询 `queryUsing`，确认无订单后才允许重试；`closeOrder` 同理。
- 订单恢复：进入页面查 `queryUsing`，若本人在用则恢复计时与状态，否则提示“设备正在使用中”。
- 会话过期：教务按 302/登录页判定；趣智按 `errorCode=8`/401/403/关键词判定；过期后提示重新登录，不自动重放扣费请求。
- 所有错误码映射为固定中文文案（登录过期、验证码错误、设备离线、余额不足、设备占用 307、操作频繁 53、参数错误 1 等）。
- 日志：Release 关闭网络日志与堆栈外传；任何日志不打印账号、密码、Token、Cookie、手机号。

### 4.4 隐私与合规

- 不引入任何统计/广告/崩溃上报 SDK；不请求更新检查；不请求与功能无关的权限。
- 凭据仅在本机加密保存；退出登录删除：凭据、Cookie、课表缓存、周次基准、设备收藏/绑定、最近订单、余额缓存。
- 代码、配置、测试数据、日志、截图、APK 中不出现真实账号/密码/姓名/学号/设备 MAC；测试用占位符与脱敏 fixture。
- 本次联调产物已清理；联调脚本只从环境变量读凭据，不落盘。

### 4.5 开发与交付节奏（确认后执行）

1. 模块 0：工程骨架（Gradle、Compose、明暗主题、底部导航四栏：课表 / 洗澡 / 饮水 / 我的）+ 账号与加密存储基础。
2. 模块 1：课表（登录、验证码、学期/周次切换、周/日视图、单双周、连堂、同一时段多课、离线缓存、手动刷新、登出清理）+ 单元测试（周次解析、冲突、今日课表）。
3. 模块 2：洗澡（扫码/常用设备、确认弹层、开/关水、余额/状态/本次消费、超时查询、MQTT + 轮询）。
4. 模块 3：饮水机（复用链路，区分 `bigTypeId=5` 与冷/热显示）。
5. 打包与使用说明（签名、APK 产出、隐私说明、测试清单）。

每模块交付：可编译的完整文件 + 测试步骤 + 验收清单。

## 5. 待确认问题（请逐条回复；未回复项按“默认”执行）

1. **技术栈**：原生 Kotlin + Compose（推荐）还是 Flutter？默认：原生 Kotlin + Compose。
2. **周次基准与作息时间**：请提供本学期“第 1 教学周周一”的日期（或校历截图/校历链接），以及作息时间表（第 1–N 节课的起止时间，或截图）。默认：App 内让用户首次设置“第 1 周周一”，作息按常见 8:00 起每节 45 分钟占位（需你后续校正）。
3. **教务登录**：是否接受“账号密码 + 失败 2 次后出现图形验证码，用户手动输入”的方案？默认接受；不做短信/统一身份认证/二维码登录。
4. **网络可达性**：学生手机在校园 WiFi 与移动网络下都能访问 `http://221.233.125.126:8094` 吗？
5. **趣智校园联调**：是否可提供一个趣智校园测试账号（联调后清除本地产物），或由你在 App 内完成登录/开阀验证？另请确认饮水机二维码样例格式（脱敏，如 `KLCXKJ-Water,M,<MAC>`）与是否区分冷/热水选择。
6. **发布信息**：App 名称、包名、图标、分发方式（校内分发还是应用商店）、目标 Android 版本（建议 minSdk 26 / Android 8.0 起）、是否需要深色模式/平板适配。
7. **范围确认**：除课表、洗澡、饮水机外的功能（如账单、使用码、小组件、短信登录、找回密码）默认不做；需要的话请明确列出。
