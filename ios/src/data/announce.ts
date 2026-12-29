/**
 * 应用公告（与 Android 版保持同一格式与安全规则）。
 *
 * - 公告 JSON 来自仓库 docs/announcements.json，并附带 docs/announcements.sig（RSA-2048 + SHA256withRSA 的 Base64 签名）。
 * - 验签公钥内置在 App 中，私钥只保存在 GitHub Actions Secret，篡改过的公告会被整份丢弃。
 * - RSA 验签与 SHA-256 使用纯 JS 实现，避免 WKWebView 自定义 scheme 下 WebCrypto 不可用的问题。
 */

export interface Announcement {
  id: string
  title: string
  body: string
  time: string
  level: 'info' | 'important' | 'warning'
  pinned: boolean
  expiresAt: number
  link: string | null
}

export interface AnnouncementDoc {
  version: number
  updatedAt: string
  items: Announcement[]
}

export const ANNOUNCE_PUBLIC_KEY_PEM = `-----BEGIN PUBLIC KEY-----
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAo1/wMlR7tQGZdwipQ5gE
zEcmjFXCUw8cBcgD3PamTTH+rMBGStKZgLIzey0Wg1i0qhBgZxIu2hTCSSra5x3d
/iuuvpHErwDBt/CyqJyB6PoADm4QtjF2YUDoEX0NmiGeV3m3GX1RuVIFnAoG3uTj
3so6rg8yjpMZUkIUTzZMURPcI/ZO0JahewI2nAj7YluQkFvT0HVF2/j53e9HMotd
bXLEh0WfqOJ2tK2yv/kEUt9Hmf+tGoj0Si/kd3Aiu3tbLYNrAgu68TM3Xn0Y1iJl
p5o9DmaCba44QL5Pk+xvGXpBbBePyUKkhh+V6QcQh5rPVqvRzygTJ7DbH295aFa2
zwIDAQAB
-----END PUBLIC KEY-----`

export const AnnouncementRules = {
  MAX_ITEMS: 20,
  MAX_ID: 48,
  MAX_TITLE: 80,
  MAX_BODY: 2000,
  MAX_TIME: 40,
  MAX_UPDATED_AT: 40,
  MAX_DOC_BYTES: 256 * 1024,
  LEVELS: ['info', 'important', 'warning'] as const,
  /** 公告里允许打开的链接域名，防止被写入钓鱼/下载站点。 */
  ALLOWED_LINK_HOSTS: ['github.com', 'www.github.com', 'yuxiajianwen.github.io'],
}

/** 只接受 https 且域名在白名单内的链接；其余（http、javascript、数据地址、未知域名）一律返回 null。 */
export function safeLink(raw: unknown): string | null {
  const text = typeof raw === 'string' ? raw.trim() : ''
  if (!text || text.length > 300) return null
  if (!/^https:\/\//i.test(text)) return null
  const rest = text.slice('https://'.length)
  if (/[\s@\\]/.test(rest)) return null
  const host = rest
    .split('/')[0]
    .split('?')[0]
    .split('#')[0]
    .split(':')[0]
    .toLowerCase()
  if (!AnnouncementRules.ALLOWED_LINK_HOSTS.includes(host)) return null
  return text
}

export function isExpired(item: Announcement, nowMillis: number): boolean {
  return item.expiresAt > 0 && item.expiresAt <= nowMillis
}

/** 过滤已过期公告，置顶的排在前面，其余保持文档中的顺序。 */
export function visibleAnnouncements(items: Announcement[], nowMillis: number): Announcement[] {
  return items
    .filter((it) => !isExpired(it, nowMillis))
    .map((it, index) => ({ it, index }))
    .sort((a, b) => Number(b.it.pinned) - Number(a.it.pinned) || a.index - b.index)
    .map((entry) => entry.it)
}

export function unreadAnnouncements(items: Announcement[], readIds: Set<string>): Announcement[] {
  return items.filter((it) => !readIds.has(it.id))
}

/** 解析公告 JSON。任何一条记录字段不合法都整体拒绝（失败关闭），必须在校验签名通过后调用。 */
export function parseAnnouncementDoc(json: string): AnnouncementDoc | null {
  if (!json || new TextEncoder().encode(json).length > AnnouncementRules.MAX_DOC_BYTES) return null
  let root: unknown
  try {
    root = JSON.parse(json)
  } catch {
    return null
  }
  if (!root || typeof root !== 'object' || Array.isArray(root)) return null
  const obj = root as Record<string, unknown>
  const version = obj.version
  if (typeof version !== 'number' || !Number.isInteger(version) || version !== 1) return null
  const updatedAt = typeof obj.updatedAt === 'string' ? obj.updatedAt.trim() : ''
  if (updatedAt.length > AnnouncementRules.MAX_UPDATED_AT) return null
  if (!Array.isArray(obj.items) || obj.items.length > AnnouncementRules.MAX_ITEMS) return null

  const items: Announcement[] = []
  const seen = new Set<string>()
  for (const el of obj.items) {
    if (!el || typeof el !== 'object' || Array.isArray(el)) return null
    const o = el as Record<string, unknown>
    const str = (key: string): string | null => (typeof o[key] === 'string' ? (o[key] as string) : null)
    const rawId = str('id')
    const rawTitle = str('title')
    const rawBody = str('body')
    const rawTime = str('time')
    if (rawId === null || rawTitle === null || rawBody === null || rawTime === null) return null
    const id = rawId.trim()
    const title = rawTitle.trim()
    const body = rawBody.trim()
    const time = rawTime.trim()
    const level = (str('level') ?? 'info').trim().toLowerCase()
    if (!id || id.length > AnnouncementRules.MAX_ID || seen.has(id)) return null
    seen.add(id)
    if (!title || title.length > AnnouncementRules.MAX_TITLE) return null
    if (!body || body.length > AnnouncementRules.MAX_BODY) return null
    if (time.length > AnnouncementRules.MAX_TIME) return null
    if (!(AnnouncementRules.LEVELS as readonly string[]).includes(level)) return null
    const pinned = typeof o.pinned === 'boolean' ? o.pinned : false
    const expiresAt = typeof o.expiresAt === 'number' && Number.isFinite(o.expiresAt) ? Math.trunc(o.expiresAt) : 0
    if (expiresAt < 0) return null
    // 非法链接只丢弃链接，不影响公告正文展示
    const link = safeLink(o.link)
    items.push({
      id,
      title,
      body,
      time,
      level: level as Announcement['level'],
      pinned,
      expiresAt,
      link,
    })
  }
  return { version, updatedAt, items }
}

// ---------------------------------------------------------------------------
// 纯 JS：SHA-256、Base64、PKCS#1 v1.5 RSA 验签
// ---------------------------------------------------------------------------

const K256 = new Uint32Array([
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
  0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
  0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
  0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
  0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
  0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
])

const rotr = (x: number, n: number): number => (x >>> n) | (x << (32 - n))

export function sha256(data: Uint8Array): Uint8Array {
  const bitLen = data.length * 8
  const paddedLen = Math.ceil((data.length + 9) / 64) * 64
  const padded = new Uint8Array(paddedLen)
  padded.set(data)
  padded[data.length] = 0x80
  const view = new DataView(padded.buffer)
  view.setUint32(paddedLen - 8, Math.floor(bitLen / 0x100000000), false)
  view.setUint32(paddedLen - 4, bitLen >>> 0, false)

  const H = new Uint32Array([
    0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19,
  ])
  const W = new Uint32Array(64)
  for (let off = 0; off < paddedLen; off += 64) {
    for (let i = 0; i < 16; i++) W[i] = view.getUint32(off + i * 4, false)
    for (let i = 16; i < 64; i++) {
      const s0 = rotr(W[i - 15], 7) ^ rotr(W[i - 15], 18) ^ (W[i - 15] >>> 3)
      const s1 = rotr(W[i - 2], 17) ^ rotr(W[i - 2], 19) ^ (W[i - 2] >>> 10)
      W[i] = (W[i - 16] + s0 + W[i - 7] + s1) >>> 0
    }
    let a = H[0], b = H[1], c = H[2], d = H[3], e = H[4], f = H[5], g = H[6], h = H[7]
    for (let i = 0; i < 64; i++) {
      const S1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25)
      const ch = (e & f) ^ (~e & g)
      const t1 = (h + S1 + ch + K256[i] + W[i]) >>> 0
      const S0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22)
      const maj = (a & b) ^ (a & c) ^ (b & c)
      const t2 = (S0 + maj) >>> 0
      h = g; g = f; f = e; e = (d + t1) >>> 0
      d = c; c = b; b = a; a = (t1 + t2) >>> 0
    }
    H[0] = (H[0] + a) >>> 0; H[1] = (H[1] + b) >>> 0; H[2] = (H[2] + c) >>> 0; H[3] = (H[3] + d) >>> 0
    H[4] = (H[4] + e) >>> 0; H[5] = (H[5] + f) >>> 0; H[6] = (H[6] + g) >>> 0; H[7] = (H[7] + h) >>> 0
  }
  const out = new Uint8Array(32)
  const outView = new DataView(out.buffer)
  for (let i = 0; i < 8; i++) outView.setUint32(i * 4, H[i], false)
  return out
}

export function base64Decode(text: string): Uint8Array | null {
  try {
    const clean = text.replace(/\s+/g, '')
    if (!clean || !/^[A-Za-z0-9+/]+={0,2}$/.test(clean) || clean.length % 4 === 1) return null
    const bin = atob(clean)
    const out = new Uint8Array(bin.length)
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i)
    return out
  } catch {
    return null
  }
}

function readDerLength(bytes: Uint8Array, pos: number): { length: number; next: number } | null {
  if (pos >= bytes.length) return null
  const first = bytes[pos]
  if (first < 0x80) return { length: first, next: pos + 1 }
  const count = first & 0x7f
  if (count === 0 || count > 4 || pos + 1 + count > bytes.length) return null
  let len = 0
  for (let i = 0; i < count; i++) len = len * 256 + bytes[pos + 1 + i]
  return { length: len, next: pos + 1 + count }
}

interface DerNode {
  tag: number
  start: number
  end: number
  bodyStart: number
}

function readDer(bytes: Uint8Array, pos: number): DerNode | null {
  if (pos >= bytes.length) return null
  const tag = bytes[pos]
  const len = readDerLength(bytes, pos + 1)
  if (!len) return null
  const bodyStart = len.next
  const end = bodyStart + len.length
  if (end > bytes.length) return null
  return { tag, start: pos, end, bodyStart }
}

function bytesToBigInt(bytes: Uint8Array): bigint {
  let hex = ''
  for (const b of bytes) hex += b.toString(16).padStart(2, '0')
  return hex ? BigInt('0x' + hex) : 0n
}

function bigIntToBytes(value: bigint, length: number): Uint8Array | null {
  let hex = value.toString(16)
  if (hex.length > length * 2) return null
  hex = hex.padStart(length * 2, '0')
  const out = new Uint8Array(length)
  for (let i = 0; i < length; i++) out[i] = parseInt(hex.slice(i * 2, i * 2 + 2), 16)
  return out
}

function modPow(base: bigint, exp: bigint, mod: bigint): bigint {
  let result = 1n
  let b = base % mod
  let e = exp
  while (e > 0n) {
    if (e & 1n) result = (result * b) % mod
    b = (b * b) % mod
    e >>= 1n
  }
  return result
}

interface RsaPublicKey {
  n: bigint
  e: bigint
  size: number
}

function parsePublicKey(pem: string): RsaPublicKey | null {
  const body = pem.replace(/-----[^-]+-----/g, '').replace(/\s+/g, '')
  const der = base64Decode(body)
  if (!der) return null
  const outer = readDer(der, 0)
  if (!outer || outer.tag !== 0x30) return null
  const alg = readDer(der, outer.bodyStart)
  if (!alg || alg.tag !== 0x30) return null
  const bitString = readDer(der, alg.end)
  if (!bitString || bitString.tag !== 0x03) return null
  // BIT STRING 首字节是未使用位数（应为 0）
  if (bitString.bodyStart >= bitString.end || der[bitString.bodyStart] !== 0) return null
  const rsaSeq = readDer(der, bitString.bodyStart + 1)
  if (!rsaSeq || rsaSeq.tag !== 0x30) return null
  const nNode = readDer(der, rsaSeq.bodyStart)
  if (!nNode || nNode.tag !== 0x02) return null
  const eNode = readDer(der, nNode.end)
  if (!eNode || eNode.tag !== 0x02) return null
  const n = bytesToBigInt(der.slice(nNode.bodyStart, nNode.end))
  const e = bytesToBigInt(der.slice(eNode.bodyStart, eNode.end))
  if (n <= 0n || e <= 0n) return null
  const size = Math.ceil(n.toString(16).length / 2)
  return { n, e, size }
}

const SHA256_DIGEST_INFO_PREFIX = [
  0x30, 0x31, 0x30, 0x0d, 0x06, 0x09, 0x60, 0x86, 0x48, 0x01, 0x65, 0x03, 0x04, 0x02, 0x01, 0x05, 0x00, 0x04, 0x20,
]

/** SHA256withRSA（PKCS#1 v1.5）验签。 */
export function rsaVerifySha256(
  content: Uint8Array,
  signatureBase64: string,
  publicKeyPem: string = ANNOUNCE_PUBLIC_KEY_PEM,
): boolean {
  try {
    const sigText = signatureBase64.trim()
    if (!sigText || sigText.length > 8192) return false
    const key = parsePublicKey(publicKeyPem)
    if (!key) return false
    const sigBytes = base64Decode(sigText)
    if (!sigBytes || sigBytes.length !== key.size) return false
    const s = bytesToBigInt(sigBytes)
    if (s >= key.n) return false
    const em = bigIntToBytes(modPow(s, key.e, key.n), key.size)
    if (!em) return false

    // EM = 0x00 || 0x01 || 0xFF...0xFF || 0x00 || DigestInfo
    const digestInfoLen = SHA256_DIGEST_INFO_PREFIX.length + 32
    const psLen = key.size - 3 - digestInfoLen
    if (psLen < 8) return false
    if (em[0] !== 0x00 || em[1] !== 0x01) return false
    for (let i = 2; i < 2 + psLen; i++) if (em[i] !== 0xff) return false
    if (em[2 + psLen] !== 0x00) return false
    const digestInfo = em.slice(3 + psLen)
    for (let i = 0; i < SHA256_DIGEST_INFO_PREFIX.length; i++) {
      if (digestInfo[i] !== SHA256_DIGEST_INFO_PREFIX[i]) return false
    }
    const digest = sha256(content)
    for (let i = 0; i < 32; i++) if (digestInfo[SHA256_DIGEST_INFO_PREFIX.length + i] !== digest[i]) return false
    return true
  } catch {
    return false
  }
}

// ---------------------------------------------------------------------------
// 公告读取
// ---------------------------------------------------------------------------

export type AnnouncementResult =
  | { kind: 'success'; doc: AnnouncementDoc }
  | { kind: 'empty' }
  | { kind: 'failed'; message: string }

export const ANNOUNCE_BASE_URLS = [
  'https://raw.githubusercontent.com/YuXiaJianWen/campus-assistant/main/docs',
  'https://cdn.jsdelivr.net/gh/YuXiaJianWen/campus-assistant@main/docs',
]

const fetchWithTimeout = async (url: string, ms: number): Promise<Response> => {
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), ms)
  try {
    return await fetch(url, {
      signal: controller.signal,
      headers: { Accept: 'application/json, text/plain, */*' },
      cache: 'no-store',
    })
  } finally {
    clearTimeout(timer)
  }
}

export async function fetchAnnouncements(
  nowMillis: number = Date.now(),
  baseUrls: string[] = ANNOUNCE_BASE_URLS,
): Promise<AnnouncementResult> {
  const bust = Math.floor(nowMillis / 1000)
  let lastError: string | null = null
  let sawNotFound = false

  for (const base of baseUrls) {
    const root = base.replace(/\/+$/, '')
    let jsonBytes: Uint8Array | null = null
    try {
      const resp = await fetchWithTimeout(`${root}/announcements.json?t=${bust}`, 15000)
      if (resp.status === 404) {
        sawNotFound = true
      } else if (!resp.ok) {
        lastError = `获取公告失败（HTTP ${resp.status}）`
      } else {
        jsonBytes = new Uint8Array(await resp.arrayBuffer())
      }
    } catch {
      lastError = '网络异常，请稍后重试'
    }
    if (!jsonBytes) continue
    if (jsonBytes.length === 0 || jsonBytes.length > AnnouncementRules.MAX_DOC_BYTES) {
      lastError = '公告内容大小异常'
      continue
    }

    let sigText = ''
    try {
      const resp = await fetchWithTimeout(`${root}/announcements.sig?t=${bust}`, 15000)
      if (resp.ok) sigText = await resp.text()
    } catch {
      sigText = ''
    }
    if (!sigText.trim()) {
      lastError = '公告签名缺失，已忽略'
      continue
    }
    if (!rsaVerifySha256(jsonBytes, sigText)) {
      lastError = '公告签名校验失败，已忽略不可信内容'
      continue
    }
    let text = ''
    try {
      text = new TextDecoder('utf-8', { fatal: false }).decode(jsonBytes)
    } catch {
      lastError = '公告格式不正确'
      continue
    }
    const doc = parseAnnouncementDoc(text)
    if (!doc) {
      lastError = '公告格式不正确'
      continue
    }
    return { kind: 'success', doc }
  }

  if (lastError) return { kind: 'failed', message: lastError }
  if (sawNotFound) return { kind: 'empty' }
  return { kind: 'failed', message: '获取公告失败' }
}

const READ_KEY = 'campus_announcements_read_ids'
const MAX_KEEP = 200

export function readAnnouncementIds(): Set<string> {
  try {
    const raw = localStorage.getItem(READ_KEY)
    if (!raw) return new Set()
    const arr = JSON.parse(raw)
    return new Set(Array.isArray(arr) ? arr.filter((x): x is string => typeof x === 'string') : [])
  } catch {
    return new Set()
  }
}

export function markAnnouncementsRead(ids: string[]): void {
  if (ids.length === 0) return
  try {
    const merged = Array.from(readAnnouncementIds())
    for (const id of ids) merged.push(id)
    const unique = Array.from(new Set(merged))
    const trimmed = unique.length > MAX_KEEP ? unique.slice(unique.length - MAX_KEEP) : unique
    localStorage.setItem(READ_KEY, JSON.stringify(trimmed))
  } catch {
    /* ignore */
  }
}
