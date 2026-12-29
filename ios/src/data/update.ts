/**
 * 在线更新（iOS 版）：读取 GitHub Release 最新版本并与当前版本比较。
 * iOS 不能像 Android 那样静默安装 APK，因此这里只负责“检查 + 展示更新说明 + 跳转下载页”。
 */

export const GITHUB_OWNER = 'YuXiaJianWen'
export const GITHUB_REPO = 'campus-assistant'

export interface UpdateInfo {
  tagName: string
  versionName: string
  notes: string
  htmlUrl: string
}

export function normalizeVersion(tag: string): string {
  return tag.trim().replace(/^[vV]/, '').trim()
}

function core(v: string): number[] {
  return normalizeVersion(v)
    .split('-')[0]
    .split('+')[0]
    .split('.')
    .map((p) => parseInt(p.trim(), 10) || 0)
}

/** 点分版本号比较：a > b 返回 1，相等 0，小于 -1。 */
export function compareVersions(a: string, b: string): number {
  const pa = core(a)
  const pb = core(b)
  for (let i = 0; i < Math.max(pa.length, pb.length); i++) {
    const x = pa[i] ?? 0
    const y = pb[i] ?? 0
    if (x !== y) return x > y ? 1 : -1
  }
  return 0
}

export function isNewerVersion(remote: string, current: string): boolean {
  return compareVersions(remote, current) > 0
}

/** 从 `/releases/latest` 的最终 URL（…/releases/tag/v1.2.3）解析 tag，失败返回 null。 */
export function parseTagFromReleaseUrl(url: string, owner = GITHUB_OWNER, repo = GITHUB_REPO): string | null {
  try {
    const path = new URL(url).pathname
    const prefix = `/${owner}/${repo}/releases/tag/`
    if (!path.toLowerCase().startsWith(prefix.toLowerCase())) return null
    const tag = decodeURIComponent(path.slice(prefix.length)).replace(/\/+$/, '')
    if (!tag || tag.includes('/')) return null
    return tag
  } catch {
    return null
  }
}

const withTimeout = async (url: string, ms: number): Promise<Response> => {
  const ctrl = new AbortController()
  const timer = setTimeout(() => ctrl.abort(), ms)
  try {
    return await fetch(url, { signal: ctrl.signal, headers: { Accept: 'application/json' }, cache: 'no-store' })
  } finally {
    clearTimeout(timer)
  }
}

export type UpdateCheckResult =
  | { kind: 'update'; info: UpdateInfo }
  | { kind: 'latest' }
  | { kind: 'failed'; message: string }

export async function checkForUpdate(
  currentVersion: string,
  owner: string = GITHUB_OWNER,
  repo: string = GITHUB_REPO,
): Promise<UpdateCheckResult> {
  const htmlBase = `https://github.com/${owner}/${repo}`
  let tag: string | null = null
  try {
    const resp = await withTimeout(`${htmlBase}/releases/latest`, 12000)
    tag = parseTagFromReleaseUrl(resp.url || '', owner, repo)
  } catch {
    tag = null
  }

  if (!tag) {
    // 回退 GitHub API（匿名限流会偶发失败）
    try {
      const resp = await withTimeout(`https://api.github.com/repos/${owner}/${repo}/releases/latest`, 12000)
      if (!resp.ok) return { kind: 'failed', message: `检查更新失败（HTTP ${resp.status}）` }
      const data = (await resp.json()) as { tag_name?: string; draft?: boolean }
      if (data.draft || !data.tag_name) return { kind: 'latest' }
      tag = data.tag_name
    } catch {
      return { kind: 'failed', message: '网络异常，暂时无法检查更新' }
    }
  }

  const versionName = normalizeVersion(tag)
  let notes = ''
  let htmlUrl = `${htmlBase}/releases/tag/${encodeURIComponent(tag)}`
  try {
    const resp = await withTimeout(`https://api.github.com/repos/${owner}/${repo}/releases/tags/${encodeURIComponent(tag)}`, 12000)
    if (resp.ok) {
      const data = (await resp.json()) as { body?: string; html_url?: string; draft?: boolean }
      notes = (data.body ?? '').trim()
      if (data.html_url) htmlUrl = data.html_url
    }
  } catch {
    /* 更新说明获取失败不影响版本比较 */
  }

  if (!isNewerVersion(versionName, currentVersion)) return { kind: 'latest' }
  return { kind: 'update', info: { tagName: tag, versionName, notes, htmlUrl } }
}
