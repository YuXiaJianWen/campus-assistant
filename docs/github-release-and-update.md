# 发布到 GitHub 与在线版本更新（v0.7.6）

> **当前状态（已上线）**：仓库 <https://github.com/YuXiaJianWen/campus-assistant> 已发布，`v0.7.6` Release 已构建完成：
> <https://github.com/YuXiaJianWen/campus-assistant/releases/tag/v0.7.6>（签名 release APK + `SHA256SUMS.txt`）。
> 下一版的发布步骤直接看「五、发布新版本」即可，下文的一次性准备已全部完成。
> 签名密钥（`release.keystore`、密码、`keystore.properties`）只保存在发布者本机 `C:/Users/admin/campus-release/`，已加密上传为仓库 Secrets，不要提交到仓库。

本文说明两件事：

1. 如何把工程发布到 GitHub，并用 GitHub Actions 自动构建签名 APK、创建 Release；
2. App 内的「在线更新」如何工作，以及需要你在仓库里做哪些一次性配置。

---

## 一、一次性准备

### 1.1 创建 GitHub 仓库

在 GitHub 上新建一个仓库（建议私有或公开均可，名称例如 `campus-assistant`，**不要**勾选自动生成 README / .gitignore，避免与本地冲突）。

### 1.2 配置更新仓库地址

打开 `campus-app/gradle.properties`，把下面两项改成你的 GitHub 用户名和仓库名（**必须是真实值，否则 App 检查更新时会提示「尚未配置更新仓库」**）：

```properties
UPDATE_GITHUB_OWNER=你的GitHub用户名
UPDATE_GITHUB_REPO=campus-assistant
```

> 这两个值会编译进 App 的 `BuildConfig`：检查更新时请求
> `https://api.github.com/repos/<OWNER>/<REPO>/releases/latest`。

### 1.3 生成签名密钥（只做一次，务必备份）

在线更新要求**新旧版本使用同一个签名**，否则系统拒绝覆盖安装、App 内的签名校验也会失败。

在工程根目录（`campus-app/`）用 JDK 17 的 keytool 生成（Git Bash 示例）：

```bash
export JAVA_HOME="C:/Users/admin/campus-toolchain/jdk/jdk-17.0.2"
"$JAVA_HOME/bin/keytool" -genkeypair -v \
  -keystore release.keystore \
  -alias campus \
  -keyalg RSA -keysize 2048 -validity 10000
```

- 会要求设置密钥库密码、密钥密码（可相同）、姓名/组织等信息。
- 生成后把 `release.keystore` 放到安全位置备份（网盘、密码管理器）。**丢失后无法再给已安装用户推送更新**。
- `.gitignore` 已忽略 `*.keystore`、`*.jks`、`keystore.properties`、`dist/`，请不要把密钥提交到仓库。

### 1.4 把密钥转成 Base64（填到 GitHub Secrets）

Git Bash：

```bash
base64 -w0 release.keystore > /tmp/keystore.b64
cat /tmp/keystore.b64
```

PowerShell（可选）：

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("release.keystore")) | Set-Clipboard
```

### 1.5 配置 GitHub Actions Secrets

打开 GitHub 仓库页面 → **Settings → Secrets and variables → Actions → New repository secret**，添加 4 个 Secret：

| Secret 名称 | 值 |
| --- | --- |
| `KEYSTORE_BASE64` | 上一步得到的整段 Base64（不要换行） |
| `KEYSTORE_PASSWORD` | 密钥库密码（storePassword） |
| `KEY_ALIAS` | `campus`（你的别名） |
| `KEY_PASSWORD` | 密钥密码（keyPassword） |

> 工作流会把它们还原为 `release.keystore` 与 `keystore.properties`，`app/build.gradle.kts` 检测到 `keystore.properties` 后即使用它给 release 包签名。

---

## 二、把工程推到 GitHub

在 `campus-app/` 目录下执行（Git Bash）：

```bash
git init -b main
git add .
git status          # 确认没有 local.properties / release.keystore / keystore.properties / 真实凭据被加入
git commit -m "chore: campus assistant v0.7.6"
git remote add origin https://github.com/YuXiaJianWen/campus-assistant.git
git push -u origin main
```

- 推送后会自动触发 `.github/workflows/ci.yml`：跑全部单元测试并构建 debug APK（可在仓库 **Actions** 页查看结果）。
- 若 `git push` 要求账号密码，请使用 GitHub 的 Personal Access Token（或配置 SSH key），不要用登录密码。
- `dist/` 里是本地交付的 APK 与源码压缩包，不参与 Git 构建，建议不要入库（`.gitignore` 已忽略）。

---

## 三、每次发新版本（自动打包 + 创建 Release）

1. 修改 `campus-app/app/build.gradle.kts`：
   - `versionCode` 加 1（例如 16 → 17），**必须递增**；
   - `versionName` 改为新版本号（例如 `"0.7.7"`）。
2. 新建更新说明 `campus-app/docs/release-notes/v0.7.7.md`（内容为 Markdown 列表，会被放进 Release 正文展示给用户）。
3. 提交并打 tag（tag 必须与 `versionName` 完全一致，带 `v` 前缀）：

```bash
git add -A
git commit -m "release: v0.7.7"
git tag v0.7.7
git push origin main
git push origin v0.7.7
```

4. 推送 tag 后，`.github/workflows/release.yml` 自动执行：
   - 校验 tag 与 `versionName` 是否一致（不一致直接失败，避免发错包）；
   - 还原签名密钥，跑单测，构建 **release APK**；
   - 把 APK 重命名为 `campus-assistant-v0.7.7.apk`，生成 `SHA256SUMS.txt`；
   - 创建 GitHub Release（标题 `v0.7.7`，正文首行为 `versionCode: 17`，后接 `docs/release-notes/v0.7.7.md` 的内容），并上传 APK 与 `SHA256SUMS.txt`。
5. 在仓库 **Actions** 页确认 `Release APK` 成功，或在 **Releases** 页看到新版本与附件。

> 也可以在 Actions 页手动运行 `Release APK` 工作流并填写已存在的 tag。

---

## 四、App 内的在线更新如何工作

| 步骤 | 行为 |
| --- | --- |
| 启动检查 | `AppRoot` 启动时调用 `UpdateViewModel.autoCheck()`，静默请求最新 Release，只有发现新版本才弹窗；失败不打扰用户 |
| 手动检查 | 「我的」页 →「检查更新」，提示「已是最新版本」或给出失败原因 |
| 发现新版本 | 弹窗显示版本号、当前版本、安装包大小、更新说明 |
| 版本判断 | Release 正文首行 `versionCode: N` 优先（N 必须大于当前 `BuildConfig.VERSION_CODE`）；没有该行时按 `versionName` 数字比较 |
| 下载 | 下载到 `cacheDir/updates/update.apk`，显示进度；中断不会影响正在使用的版本 |
| 完整性校验 | 若 Release 带 `SHA256SUMS.txt`，下载后比对 APK 的 SHA-256；不一致则删除并提示 |
| 签名校验 | 校验下载的 APK 包名与签名证书是否与当前 App 一致，不一致则不提供安装 |
| 安装 | 若未授权「安装未知应用」，跳转系统设置页并提示返回后再次点击「立即安装」；通过 FileProvider 交给系统安装器 |
| 失败提示 | 网络异常、HTTP 错误、仓库暂无 Release、安装包缺失、签名不一致等均有中文提示 |

代码位置：

- `app/src/main/java/com/campus/assistant/data/update/UpdateModels.kt`（版本比较、Release JSON 解析、SHA-256）
- `app/src/main/java/com/campus/assistant/data/update/UpdateRepository.kt`（检查、下载、校验、安装）
- `app/src/main/java/com/campus/assistant/ui/update/UpdateViewModel.kt` 与 `UpdateDialog.kt`

---

## 五、注意事项与常见问题

1. **签名必须一致**：本地 `dist/` 里的 `-debug.apk` 是调试签名，无法覆盖安装 Release 签名的包（App 内签名校验也会拒绝）。要验证在线更新，请先卸载调试版，再从 GitHub Releases 安装一次正式版（例如 v0.7.6），之后发 v0.7.7 即可在 App 内收到更新。
2. **GitHub API 限流**：未登录调用 `api.github.com` 每个 IP 每小时约 60 次，正常使用（每次启动 1 次）足够；若多人共用出口 IP 且频繁测试，可能临时返回 403 限流提示，稍后重试即可。
3. **国内访问速度**：下载走 `github.com` 的 Release 附件，部分地区可能较慢或失败，App 会提示网络异常，稍后重试即可。
4. **仓库私有**：私有仓库的 Release 下载需要登录，App 未携带 token，因此**要支持在线更新，仓库应为 Public**；或把 APK 放到公开可达的地址（当前实现固定走 GitHub Releases，未做自定义源）。
5. **未配置仓库**：`gradle.properties` 里仍是 `YOUR_GITHUB_USERNAME` 时，检查更新提示「尚未配置更新仓库」，不会发起网络请求。
6. **发布说明正文**：无需手动写 `versionCode` 行，工作流会自动加在正文第一行。
7. **v0.7.6 本地验证**：本机已完成 149 例单元测试与 debug 构建；release 签名构建在 GitHub Actions 上进行（本地如配置了 `keystore.properties` 也可执行 `./gradlew :app:assembleRelease`）。


---

## 六、下载页面与下载次数统计（GitHub Pages）

下载页地址：<https://yuxiajianwen.github.io/campus-assistant/>（源码 `docs/index.html`，由 GitHub Pages 从 `main` 分支 `/docs` 目录发布）。

- 页面实时读取 `GET https://api.github.com/repos/YuXiaJianWen/campus-assistant/releases?per_page=100`，展示最新版本号、发布时间、APK 大小、更新说明、下载按钮、`SHA256SUMS.txt` 链接与历史版本列表。
- **下载次数来源**：每个 Release 附件的 `assets[].download_count`，这是 GitHub 自己统计的真实下载次数（APK 每下载一次 +1，API 数据有几分钟到几小时延迟）。页面上的「本版本下载」= 最新版 APK 的 `download_count`；「累计下载」= 所有 Release 的 APK 附件 `download_count` 之和；历史版本列表逐条显示各自的下载次数。
- 页面做了 5 分钟 `sessionStorage` 缓存，避免频繁请求触发 GitHub 未登录 API 限流（60 次/小时/IP）；取不到数据时会提示并给出 GitHub Releases 兜底链接，不影响下载。
- 启用方式（已完成）：仓库 Settings → Pages → Source 选 `Deploy from a branch`，分支 `main`、目录 `/docs`，保存即可。`docs/.nojekyll` 用于跳过 Jekyll 处理。
- 如果你想要**不依赖 GitHub 的独立计数**（比如以后加国内镜像下载、精确统计“点击下载”次数），可以在 Cloudflare Workers + KV 或 Vercel 上放一个 `/api/count` 接口：下载链接先请求 `POST /api/count?file=v0.7.8` 计数并返回 302 到真实 APK 地址，页面再从该接口读计数。目前先用 GitHub 自带统计，零成本、无需服务器。

---

## 七、应用公告（安全发布，v0.8.0）

App 每次打开 / 回到前台时（与检查更新一样有 60 秒节流）会读取 `docs/announcements.json`，发现未读公告就弹窗，并在「我的 → 公告」里可查看全部。

**安全机制**

- 公告文件必须带 `docs/announcements.sig`（`announcements.json` 原始字节的 RSA-2048 + SHA-256 PKCS#1 v1.5 签名，Base64）。App 只内置公钥（`data/announce/AnnouncementCrypto.kt`，与 `docs/announcements.pub.pem` 一致），签名校验失败或缺失时整份公告丢弃，因此只改仓库文件或 CDN 缓存无法伪造公告。
- 公告字段严格校验（最长条数/字数、级别、`expiresAt` 自动过期、链接只允许 `https://github.com`、`https://www.github.com`、`https://yuxiajianwen.github.io`），任何一条不合法整份忽略。
- 私钥只在发布者的电脑和仓库 Actions Secret `ANNOUNCE_PRIVATE_KEY` 中，不进入仓库、App、APK。

**一次性配置：把私钥加入仓库 Secret**

1. 本机私钥位于 `C:/Users/admin/ego/announce-key-gen/private.pem`（请备份到安全位置，**丢失后将无法再验证新公告**；如泄露，需要重新生成密钥并随新版本 App 内置新公钥）。
2. 打开仓库 <https://github.com/YuXiaJianWen/campus-assistant> → **Settings → Secrets and variables → Actions → New repository secret**。
3. Name 填 `ANNOUNCE_PRIVATE_KEY`，Secret 填 `private.pem` 的全部内容（含 `-----BEGIN PRIVATE KEY-----` 与 `-----END PRIVATE KEY-----` 两行），保存。

**发布公告（两种方式，任选其一）**

方式 A：GitHub 网页（推荐，无需本地环境）

1. 打开仓库 **Actions → Publish announcement → Run workflow**。
2. 填写：标题（≤80 字）、正文（≤2000 字）、级别（`info` 通知 / `important` 重要 / `warning` 提醒）、是否置顶、有效天数（默认 7，`0` 为永久）、可选链接（只在白名单域名内有效）、可选 `id`（填已有 id 即覆盖该条，留空自动生成）。
3. 点击 **Run workflow**。工作流会运行 `tools/announce.py add` 写入 `docs/announcements.json`、生成 `docs/announcements.sig`、用 `verify` 自检，并提交到 `main`。
4. 约 1–2 分钟后 App 打开即可收到公告（GitHub raw 有缓存，通常很快生效）；如果刚发完没看到，等一两分钟再打开一次。

方式 B：本机命令行（有私钥文件时）

```bash
cd campus-app
python3 tools/announce.py add --title "标题" --body "正文" --level important --days 7 \
  --key C:/Users/admin/ego/announce-key-gen/private.pem
python3 tools/announce.py verify
git add docs/announcements.json docs/announcements.sig && git commit -m "chore(announce): 发布公告" && git push
```

其它命令：`python3 tools/announce.py list` 查看现有公告，`python3 tools/announce.py sign --key <私钥>` 仅为现有 JSON 重新签名。

**说明**

- 工作流 `Publish announcement` 使用 `contents: write` 权限和内置 `GITHUB_TOKEN` 提交，无需额外 PAT；但仓库 Secret `ANNOUNCE_PRIVATE_KEY` 必须先配置，否则工作流会给出明确报错。
- App 不会把公告展示与否上报给任何服务器；已读状态只保存在本机 `SharedPreferences`（按设备记录）。
- 公告文件读取地址：`https://raw.githubusercontent.com/YuXiaJianWen/campus-assistant/main/docs/announcements.json`（失败时自动回退 jsDelivr），无需登录、不携带任何用户凭据。
