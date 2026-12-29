# 模块一：课表（已完成，可编译）

> 本模块为「校园助手」Android App 的第一个模块，已在本机完成编译、单元测试并产出调试 APK。
> 技术栈：Kotlin + Jetpack Compose + Material3 + OkHttp + Gson，包名 `com.campus.assistant`，minSdk 26 / targetSdk 35。

## 1. 交付物

| 交付物 | 路径 |
| --- | --- |
| 完整工程源码 | `campus-app/` |
| 调试 APK | `campus-app/dist/campus-assistant-module1-debug.apk` |
| 源码压缩包 | `campus-app/dist/campus-app-module1-src.zip` |
| 本说明 | `campus-app/docs/module1-课表.md` |

### 源码文件清单

| 文件 | 职责 |
| --- | --- |
| `app/src/main/java/com/campus/assistant/core/util/ScheduleParsing.kt` | 教学周字符串解析（单双周/不连续区间）、节次解析、同格多课分栏 `ScheduleLanes`、账号掩码 `Hashing` |
| `app/src/main/java/com/campus/assistant/core/security/SecureStore.kt` | Android Keystore + EncryptedSharedPreferences，保存教务密码/会话与趣智会话（加密） |
| `app/src/main/java/com/campus/assistant/core/security/UserStore.kt` | 按用户哈希目录 `files/users/<hash>/` 保存课表 JSON 与元数据，退出登录整目录删除 |
| `app/src/main/java/com/campus/assistant/data/edu/EduModels.kt` | 教务数据模型：`Course`、`TimetableData`、`Term`、`EduLoginResult`、`TimetableFilter` |
| `app/src/main/java/com/campus/assistant/data/edu/EduClient.kt` | 本校教务（正方 v9）客户端：登录页/csrfToken、公钥 RSA 加密、验证码、课表查询、错误映射 |
| `app/src/main/java/com/campus/assistant/data/edu/EduRepository.kt` | 业务入口：登录保存凭据、拉取并缓存课表、会话过期用本机密码自动重登一次、退出清理 |
| `app/src/main/java/com/campus/assistant/CampusApp.kt` | `Application` 与应用级容器（依赖注入） |
| `app/src/main/java/com/campus/assistant/MainActivity.kt` | 入口 Activity（edge-to-edge + Compose） |
| `app/src/main/java/com/campus/assistant/ui/theme/Theme.kt` | Material3 浅/深色主题 |
| `app/src/main/java/com/campus/assistant/ui/AppRoot.kt` | 底部导航（课表 / 洗澡 / 饮水 / 我的），洗澡与饮水为占位页，我的页含掩码账号与退出登录 |
| `app/src/main/java/com/campus/assistant/ui/schedule/ScheduleViewModel.kt` | 登录、学期/周次/周-日视图状态、刷新、设置第 1 周、退出 |
| `app/src/main/java/com/campus/assistant/ui/schedule/ScheduleScreen.kt` | 登录页（含验证码图片）、周视图网格、日视图、课程详情、设置学期起始周对话框 |
| `app/src/test/java/com/campus/assistant/ScheduleParsingTest.kt` | 15 个单元测试（解析、分栏、过滤、哈希掩码） |

## 2. 已实现功能

- 登录本校教务系统（`http://221.233.125.126:8094/`），自动完成 csrfToken、RSA 公钥加密（PKCS#1 v1.5，Base64）、302 跳转判断；
- 教务要求验证码时展示图形验证码并支持点击刷新；
- 学期切换：根据入学年份（学号前 4 位）生成 3 个学期选项，并自动定位当前学期；
- 周次切换（上一周/下一周/下拉选择/回到本周），**周视图**与**日视图**切换；
- 正确处理单双周（`第4-6周(双)`、`1-15(单)` 等）、连堂（一次显示 2~4 节）、同一时段多门课（自动分栏并排显示）；
- 课表按学期本地缓存（`files/users/<哈希>/timetable_<xnm>_<xqm>.json`），断网可看；支持手动刷新；
- 「设置第 1 周周一」：按学期记录起始周一，推导当前周次（教务接口不返回当前周）；
- 退出登录：删除该用户本地缓存目录与该用户的加密教务凭据；
- 界面只显示掩码学号（如 `202****001`），不显示完整学号。

## 3. 编译方法（已在本机验证通过）

### 环境要求

- JDK 17
- Android SDK：`platforms;android-35`、`build-tools;35.0.0`、`platform-tools`
- Gradle 8.9（工程自带 wrapper，分发地址为腾讯云镜像）

### 命令行编译（Windows）

```bat
set JAVA_HOME=C:\Users\admin\campus-toolchain\jdk\jdk-17.0.2
cd campus-app
gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

- 本机 `local.properties` 已写入 `sdk.dir=C:\Users\admin\campus-toolchain\android-sdk`；
  换机器时请改成自己的 SDK 路径（`local.properties` 不随源码包分发）。
- 产物：`app/build/outputs/apk/debug/app-debug.apk`。

### Android Studio

直接 `Open` 选择 `campus-app` 目录，等待 Gradle 同步后运行 `app` 配置即可。

## 4. 测试步骤

### 4.1 自动测试（已通过）

```bat
gradlew.bat :app:testDebugUnitTest
```

共 15 个用例，覆盖：单双周解析、不连续周区间、节次解析、三课同格分栏、周/日过滤、最大周次、哈希隔离与账号掩码。本机结果：`BUILD SUCCESSFUL`，15/15 通过。

### 4.2 真机 / 模拟器手工测试清单

1. 安装：`adb install -r app\build\outputs\apk\debug\app-debug.apk`。
2. 首次进入「课表」页显示登录页：输入本人学号与密码，点击「登录」。
   - 预期：成功进入课表页并自动拉取当前学期课表；失败时显示中文原因（密码错误/需要验证码/网络异常）。
3. 若服务器要求验证码：登录页出现验证码图片，点击图片可刷新，填对后登录成功；填错提示「验证码错误或已过期」。
4. 学期切换：点击当前学期名，切换不同学期；有缓存直接显示，无缓存自动请求。
5. 周次切换：用 ◀ ▶ 或下拉选择周次；周视图显示 7 列 × 12 节网格，课程块按节次跨越连堂。
6. 单双周：找到一门「(单)」「(双)」课程，切换到不匹配的周次应消失，匹配时出现。
7. 同格多课：同一格多门课以多列并排显示，点击任意课程块弹出课程详情（名称/教师/教室/周次/节次/学分/教学班等）。
8. 日视图：切换到「日」，按当天显示课程列表。
9. 离线：打开飞行模式冷启动 App，已缓存学期仍可浏览；点击右上角「刷新课表」显示网络错误提示与「重试」。
10. 设置第 1 周：右上角菜单 →「设置第 1 周周一」，输入/选择该学期第 1 周周一日期后，「本周」高亮应正确。
11. 退出登录：我的 →「退出登录」后返回登录页；再次进入课表需重新登录；「我的」页不再显示旧账号。
12. 隐私检查：`adb shell run-as com.campus.assistant ls -R files` 仅见哈希目录，无学号/姓名；应用无第三方统计/广告 SDK。

## 5. 安全与隐私实现

- 凭据只存在 `EncryptedSharedPreferences`（Android Keystore 主密钥，AES256-GCM 值加密 / AES256-SIV 键加密）；
- 课表缓存按 `sha256("edu:" + 账号)` 前 16 位分目录，不出现原始学号；
- 退出登录删除该用户全部缓存目录与加密凭据；卸载应用即全部清除；
- 未接入任何第三方统计、广告、云服务；网络请求仅直连本校教务地址；
- 明文 HTTP 仅对 `221.233.125.126` 放行（`network_security_config.xml`），其余域名禁止明文；
- 单元测试数据全部为合成数据，仓库中无真实账号、密码、Cookie、Token。

## 6. 已知说明与限制

- **第 1 周**：正方教务不提供“当前第几周”接口，需要每个学期首次使用时由用户设置该学期第 1 周周一（之后自动按日期推算）；
- **验证码**：仅在教务返回验证码页面时触发；目前登录失败策略里“密码错误”与“验证码错误”通过页面是否含验证码字段区分；
- **学期起始年**：取学号前 4 位作为入学年份（成教/专升本/留学生等非标准学号可能需要手动调整，请告知）；当前学期按 8 月–次年 1 月为第 1 学期、2–7 月为第 2 学期粗略判断；
- **接口验证范围**：已用测试账号实际验证本校 `login_getPublicKey.html`、`login_slogin.html`、`kbcx_cxXsKb.html?gnmkdm=N2151`；接口只适配本校正方 v9，其他学校不适用；
- 已知 2026 年第 3 学期的课表有 14 门课，其余学期为空（教务未发布或该账号无课）。

## 7. 下一模块

模块二「快捷洗澡」（趣智校园）：登录、常用设备/扫码、设备确认、一键开启/结束、余额与本次消费、幂等与超时状态核对。确认本模块后再继续。

---

## 9. v0.2 课表体验更新（按用户反馈）

- **今日课表 / 总课表**：原“周 / 日”切换改为“今日课表 / 总课表”，默认进入今日课表。
  - 今日课表按节次顺序列出当天课程，显示开始/结束时间、第 X-Y 节、教室、教师、周次；当天无课给出提示；尚未校准第 1 周时给出校准按钮。
  - 总课表网格课程卡片新增 `HH:mm-HH:mm` 时间、教室、教师；表头显示每一天日期；节次列按 `PeriodTimes.defaultSections`（10 节）与课程最大节次动态扩展。
- **滚轮校准第 1 周周一**：设置对话框由手输日期改为年/月/日滚轮（`rememberSnapFlingBehavior` 吸附），带“今天 / 本周一”快捷按钮；保存时自动归到当周周一；ViewModel 新入口 `ScheduleViewModel.setSemesterStart(LocalDate)`。
- **作息时间**：新增 `core/util/PeriodTimes.kt`，默认节次时间参考湖北师范大学教务处公开作息表（第 1–10 节 08:00–20:35，见文件内注释）。**该表并非文理学院独立发文，需校方确认**；如不同只需改 `PeriodTimes.TIMES` 一处，课表卡片、详情与今日课表自动生效。
- **品牌**：应用名改为「湖师大文理助手」；图标换为校徽自适应图标（`res/mipmap-anydpi-v26/ic_launcher*.xml` + 各密度 PNG + `res/drawable-xxxhdpi/ic_launcher_foreground.png`；来源为公开校徽图片 `analysis/school_badge_urongda.webp`，生成脚本 `analysis/make_icons.py`）。
- **趣智合并**：底部标签改为「课表 / 趣智校园 / 我的」；洗澡与饮水合并在「趣智校园」页，顶部「洗澡 / 饮水」切换，共用一次登录；详见 `module3-饮水.md` 的 v0.2 说明。
- 原有 49 例单元测试保持通过；`assembleDebug` 构建成功。

---

## 10. v0.3 课表更新：作息时间可调 + 课程手动增删改（按用户反馈）

> 用户需求：“作息时间，这个应该是可以自己调的，课表可以自己修改，新增减少都可以”。

### 10.1 调整作息时间（每个用户独立保存）

- **入口**：课表页右上角菜单「⋮」→「调整作息时间」。
- **内容**：弹窗列出第 1–10 节的「开始时间–结束时间」输入框（如 `08:00`–`09:35`）；可任意修改每节上下课时间，点「恢复默认」回到内置的湖北师范大学公开作息表。
- **校验**（`PeriodTimes.validate`，中文错误提示）：
  - 时间格式必须为 `HH:mm`（输入 `8:05`、`8：05` 会自动规范成 `08:05`）；
  - 每节结束时间必须晚于开始时间；
  - 后一节开始时间不能早于前一节结束时间（不允许重叠/倒序）。
- **生效范围**：保存到本机 `period_times.json`（按用户加密存储目录隔离）；总课表网格的节次时间轴、课程卡片时间 `HH:mm-HH:mm`、课程详情、今日课表的时间区间均实时使用新作息；退出登录时随该用户目录一并清除。
- **数据类**：`core/util/PeriodTimes.kt` 新增 `PeriodTime(start, end)`、`PeriodTimesConfig(times)`；`PeriodTimes` 新增 `defaults / start() / end() / range() / normalize() / validate() / normalized()`，原单参重载保留。

### 10.2 手动新增 / 修改 / 删除课程

- **新增入口**：
  - 课表页右上角「＋」按钮；
  - 顶栏菜单「⋮」→「添加课程」；
  - 课表为空（或未拉取到课表）时页面中央的「手动添加课程」按钮。
- **编辑入口**：点击任意课程卡片/今日课程行 → 详情弹窗底部「编辑课程」；详情弹窗同时提供「删除课程」。
- **表单字段**：课程名（必填）、教师、教室、星期（周一–周日）、开始节/结束节（1–12 节，结束不早于开始）、周次（必填，支持 `1-16周`、`1-16周(单)`、`1-16周(双)`、`1-8,10-16周` 等写法，复用 `WeekParser.parse`，单双周与多段区间都正确）。
- **保存逻辑**（`data/edu/ScheduleEdits.kt`、`ScheduleEditOps`）：
  - 教务拉取的课程（原始 key）被编辑 → 存为“覆盖项”（`overrides`），原课程被替换；
  - 手动新增的课程 key 为 `manual-<时间戳>-<随机>`，存为 `manual` 列表；再次编辑则原地替换；
  - 删除教务课程 → 记入 `hidden`（隐藏名单）并移除其覆盖；删除手动课程 → 从 `manual` 移除；
  - 对已隐藏的原始课程再次“新增/保存”同一 key → 自动移出 `hidden` 恢复显示。
- **持久化与隔离**：修改保存在本机 `edits_<学期_代码>.json`（每个用户目录下单独文件），按学期区分；**刷新教务课表 / 重新登录 / 切换学期再切回都不会覆盖手动修改**；退出登录清除该用户全部本地数据时一并删除。
- **详情提示**：课程详情弹窗底部注明“修改只保存在本机，刷新教务课表不会覆盖。”
- **ViewModel 新接口**：`openAddCourse(prefillDay)`、`openEditCourse(course)`、`dismissCourseEditor()`、`saveCourseEdit(name, teacher, room, day, startSection, endSection, weekText): String?`（成功返回 null，失败返回中文原因）、`deleteCourse(course)`、`openPeriodDialog()`、`dismissPeriodDialog()`、`savePeriodTimes(times): String?`；`ScheduleUiState` 新增 `edits`、`periodTimes`、`showPeriodDialog`、`courseEditor`。
- **Repository 新接口**：`EduRepository.edits(user, xnm, xqm)`、`saveEdits(...)`、`periodTimes(user)`、`savePeriodTimes(user, times)`。

### 10.3 单元测试

新增 `app/src/test/java/com/campus/assistant/ScheduleEditOpsTest.kt`（15 例，纯合成数据）：覆盖隐藏/覆盖/新增/删除/恢复/按周过滤，以及作息时间默认值、格式规范、倒序/重叠/格式错误校验、自定义作息驱动时间区间显示。全工程单元测试合计 **64 例全部通过**。

### 10.4 验证步骤

1. 课表页 →「⋮」→「调整作息时间」→ 把第 1 节开始改为 `08:10` → 保存 → 总课表与今日课表的时间随之更新；把第 2 节开始改成早于第 1 节结束 → 应提示重叠且不保存。
2. 点「＋」添加一门课：课程名“测试课”、星期“周三”、第 3–4 节、周次 `1-16周(单)` → 保存 → 总课表第 3–4 节周三列出现该课，单周可见、双周不可见。
3. 点击该手动课程 →「编辑课程」改教室 → 保存；再点「删除课程」→ 卡片消失。
4. 点一门教务课程 →「编辑课程」改教室或时间 → 保存；点右上角刷新 → 修改仍保留（刷新只更新原始数据，不覆盖手动修改）。删除一门教务课程后刷新，该课仍保持隐藏。
5. 退出登录再登录同一账号 → 手动修改与作息设置仍在（未退出时）；「退出登录」后该账号目录被删除，再登录恢复为教务原始课表与默认作息。

## 11. v0.6.0 课表更新（按用户反馈）

1. **课表节次扩展到 1–16 节**：`ScheduleParsing.MAX_SECTION` 调整为 16，网格默认仍显示 `PeriodTimes.defaultSections`（10 节，与教务默认一致），当有课程或作息设置落在第 11–16 节时自动向下扩展行数；手动添加/编辑课程的开始、结束节次下拉选项均为 1–16。
2. **点击空白格直接添加课程**：在总课表网格中，点击任意一天（周一至周日）任意节次的空白位置，即可弹出「添加课程」对话框，并自动预填该星期与开始节次（结束节次默认为开始节次 + 1，最大 16）；顶部「＋」与菜单「添加课程」仍可用。这样早自习、晚自习等教务课表里没有的课都可以直接写到对应位置。
3. **作息时间可增删节次**：在「调整作息时间」对话框中，每行末尾有「删」按钮（至少保留 1 节），底部有「＋ 添加一节（第N节，可用于晚自习等）」按钮（最多 16 节）；新增节次默认开始时间为上一节结束时间 + 10 分钟（若超过 23:59 则回退为 19:00），默认时长 45 分钟。教程时间校验（格式、结束晚于开始、相邻不重叠）对新增节次同样生效；「恢复默认」回到内置作息表并恢复为 10 节。
4. **课程卡片与详情**：显示节次与作息时间（按用户调整后的时间显示），第 11–16 节的课程在今日课表、总课表、详情中都能正常展示与编辑、删除。

### 11.1 验证步骤

1. 总课表空白处（例如周日第 11 节附近若无课程，先把作息时间加到 11 节）点击 → 弹出添加对话框，星期与开始节次已预填 → 填课程名保存 → 网格对应位置出现课程。
2. 右上角「⋮」→「调整作息时间」→ 点「＋ 添加一节」→ 出现第 11 节输入框 → 填 `19:00`–`19:45` → 保存 → 课表时间轴出现第 11 节。
3. 添加一门第 11–12 节的手动课程 → 今日课表/总课表/课程详情显示 19:00–20:40（按所填作息）→ 编辑/删除均可正常工作。
4. 在对话框里点「恢复默认」→ 节次回到 10 节、时间为默认值。

## 12. v0.7.2 更新：课表界面细节优化（按用户反馈）

1. **统一页头**：课表页顶部改用 `PageHeader`，标题“课表”与刷新等按钮的顶部间距、左右边距与其它三页一致；右上角「＋ / 刷新 / ⋮」三个圆按钮统一间距 8dp，右边缘与左边距对齐，不再挤在一起或贴边。
2. **副标题只保留同步时间**：原来“学期名 · 同步时间”会被截断且与下方学期选择器重复，现在只显示“已同步 MM-dd HH:mm”或“尚未同步”，单行不截断。
3. **总课表格子精简**：每个课程格子只显示课名和教室（`@教室`），不再显示上课时间与教师；左侧节次栏显示节次号及对应作息时间（如 `1 08:00 08:45`），时间信息集中到左侧，格子更清爽。教师、周次、时间等完整信息点开课程详情查看。
4. **周末没课自动隐藏**：根据当前选中周次的课程判断，如果周六（6）和周日（7）都没有课，总课表只显示周一至周五，列宽更大；周末有任意一门课则照常显示周六周日。
5. **去掉重复的“回到本周”按钮**：当查看的不是当前周时，只保留顶部提示条“当前为第 X 周，点击回到本周 ›”，点击提示条即可回到本周；周次选择行不再重复放“回到本周”按钮。
6. 以上改动已通过全部 116 例单元测试与 `assembleDebug` 编译验证。

---

## 附录：v0.7.4 新增（今日课表倒计时 + 今日计划）

- **今日课表倒计时**（`ui/schedule/ScheduleScreen.kt` 的 `TodayAgenda` / `TodayCourseRow`，纯逻辑在 `core/util/TodayCountdown.kt`）：
  - 页面每秒刷新当前时间，每门今日课程显示状态胶囊：未上课 → `还有 X 分钟上课`；上课中 → `正在上课 · 还有 X 分钟下课`；下课后 → `已下课`。
  - 时间来自课表页“更多 → 作息时间”（`PeriodTimes`），剩余时间向上取整到分钟，超过 60 分钟显示为 `H 小时 M 分钟`。
  - 测试：`TodayCountdownTest`（8 例）。
- **今日计划（自定义待办）**（`ui/schedule/ScheduleScreen.kt` 的 `TodayTodoSection`，模型与纯函数在 `data/edu/TodoModels.kt`）：
  - 在今日课表页底部添加当天要做的事（最多 60 字），可勾选完成、删除；未完成在前、已完成在后；“还有 N 项未完成”。
  - 只保存本机当前用户目录 `files/users/<userKey>/todos.json`（`EduRepository.todos/saveTodos`），退出登录时随用户目录一并清除；不上传服务器。
  - 测试：`TodoOpsTest`（7 例）。
- 版本 0.7.4（versionCode 14），单测总数 134 例全部通过。
