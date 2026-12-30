import { sha256Hex, userKey } from '../core/util';
import { CookieJar, httpRequest } from './http';
import { KeychainStore, UserStore } from './storage';

export const ELEC_BASE_URL = 'https://application.xiaofubao.com';
export const ELEC_UA_APP = 'YUNMA_APP';
export const ELEC_UA_BROWSER =
  'Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36 YUNMA_APP';

// ───────────────────────── 模型 ─────────────────────────

export interface ElecCredential {
  shiroJid: string;
  ymId: string;
}

export interface ElecOption {
  code: string;
  name: string;
}

export interface ElecRoom {
  areaId: string;
  areaName: string;
  buildingCode: string;
  buildingName: string;
  floorCode: string;
  floorName: string;
  roomCode: string;
  roomName: string;
  /** 本地目录/历史使用的稳定标识（只用于本机隔离，不用于任何接口）。 */
  key: string;
}

export function makeRoom(r: Omit<ElecRoom, 'key' | 'displayName' | 'areaName' | 'buildingName' | 'floorName' | 'roomName'> & Partial<ElecRoom>): ElecRoom {
  const base = {
    areaName: '', buildingName: '', floorName: '', roomName: '', ...r,
  };
  base.key = sha256Hex([base.areaId, base.buildingCode, base.floorCode, base.roomCode].join('|')).slice(0, 32);
  return base as ElecRoom;
}

export function roomDisplayName(room: ElecRoom): string {
  const parts = [room.areaName, room.buildingName, room.floorName, room.roomName]
    .map((x) => (x ?? '').trim())
    .filter((x) => x.length > 0);
  if (parts.length) return parts.join(' / ');
  return room.roomName.trim() || room.roomCode;
}

export interface ElecRoomSurplus {
  value: string;
  balance: string | null;
  roomName: string;
}

export interface ElecReading {
  value: string;
  balance: string | null;
  roomName: string;
  capturedAt: number;
}

export type ElecResult<T> =
  | { ok: true; data: T }
  | { ok: false; message: string; authExpired: boolean; network: boolean };

export function elecOk<T>(data: T): ElecResult<T> {
  return { ok: true, data };
}

export function elecErr<T = never>(message: string, authExpired = false, network = false): ElecResult<T> {
  return { ok: false, message, authExpired, network };
}

/** 严格解析十进制数并规范化（去掉多余的 0）；非法或缺失返回 null。 */
export function normalizeDecimal(raw: unknown): string | null {
  if (raw == null) return null;
  const t = String(raw).trim();
  if (!/^[+-]?(\d+(\.\d*)?|\.\d+)$/.test(t)) return null;
  let neg = false;
  let s = t;
  if (s[0] === '+') s = s.slice(1);
  else if (s[0] === '-') {
    neg = true;
    s = s.slice(1);
  }
  const [intPartRaw, fracRaw = ''] = s.split('.');
  let intPart = intPartRaw.replace(/^0+/, '') || '0';
  const frac = fracRaw.replace(/0+$/, '');
  let out = frac ? `${intPart}.${frac}` : intPart;
  if (out === '0') neg = false;
  return (neg ? '-' : '') + out;
}

// ───────────────────────── 响应解析 ─────────────────────────

type Json = Record<string, unknown>;

function str(obj: Json | null | undefined, key: string): string | null {
  if (!obj) return null;
  const v = obj[key];
  if (v == null) return null;
  if (typeof v !== 'string' && typeof v !== 'number' && typeof v !== 'boolean') return null;
  const t = String(v).trim();
  return t ? t : null;
}

function jsonObject(v: unknown): Json | null {
  return v && typeof v === 'object' && !Array.isArray(v) ? (v as Json) : null;
}

function firstStr(obj: Json, keys: string[]): string | null {
  for (const k of keys) {
    const v = str(obj, k);
    if (v != null) return v;
  }
  return null;
}

/**
 * 解析列表接口的 rows：兼容顶层 {rows:[...]} 与 {data:{rows:[...]}} 两种结构。
 */
export function parseOptions(payload: unknown, codeKeys: string[], nameKeys: string[]): ElecOption[] | null {
  const p = jsonObject(payload);
  if (!p) return null;
  let holder: Json | null = null;
  if (Array.isArray(p.rows)) holder = p;
  else if (jsonObject(p.data) && Array.isArray((p.data as Json).rows)) holder = p.data as Json;
  if (!holder) return null;
  const rows = holder.rows as unknown[];
  const out: ElecOption[] = [];
  for (const el of rows) {
    const o = jsonObject(el);
    if (!o) continue;
    const code = firstStr(o, codeKeys);
    if (!code) continue;
    const name = firstStr(o, [...nameKeys, 'name', 'displayName']) ?? code;
    out.push({ code, name });
  }
  return out;
}

export const AREA_CODE_KEYS = ['id', 'areaId', 'areaCode', 'code'];
export const AREA_NAME_KEYS = ['areaName'];
export const BUILDING_CODE_KEYS = ['buildingCode', 'buildingId', 'id', 'code'];
export const BUILDING_NAME_KEYS = ['buildingName'];
export const FLOOR_CODE_KEYS = ['floorCode', 'floorId', 'id', 'code'];
export const FLOOR_NAME_KEYS = ['floorName'];
export const ROOM_CODE_KEYS = ['roomCode', 'roomId', 'id', 'code'];
export const ROOM_NAME_KEYS = ['roomName', 'displayRoomName'];

/**
 * 解析 queryRoomSurplus / queryISIMSRoomSurplus 的 data（与 Android ElectricityParsing 一致）。
 */
export function parseSurplus(data: Json | null, fallbackRoomName = ''): ElecResult<ElecRoomSurplus> {
  if (!data) return elecErr('电费接口返回数据为空');
  const displayName = str(data, 'displayRoomName') ?? fallbackRoomName;
  if (Array.isArray(data.surplusList)) {
    const meters = (data.surplusList as unknown[])
      .map(jsonObject)
      .filter((x): x is Json => x != null)
      .filter((m) => str(m, 'surplus') != null || str(m, 'totalSurplus') != null);
    const meter =
      meters.find((m) => (str(m, 'mdname') ?? str(m, 'mdName') ?? '').includes('电')) ?? meters[0];
    if (!meter) return elecErr('该寝室暂无电费数据');
    const value = normalizeDecimal(str(data, 'soc') ?? str(meter, 'surplus') ?? str(meter, 'totalSurplus'));
    if (value == null) return elecErr('电费数据格式异常');
    const balance = normalizeDecimal(str(data, 'totalSocAmount') ?? str(data, 'amount') ?? str(meter, 'amount'));
    return elecOk({ value, balance, roomName: displayName });
  }
  const surplusRaw = str(data, 'surplus');
  const amountRaw = str(data, 'amount');
  const valueRaw = surplusRaw ?? amountRaw;
  if (valueRaw == null) return elecErr('电费接口响应缺少 surplus/amount 字段');
  const value = normalizeDecimal(valueRaw);
  if (value == null) return elecErr('电费数据格式异常');
  const balance = surplusRaw != null && amountRaw != null ? normalizeDecimal(amountRaw) : null;
  return elecOk({ value, balance, roomName: displayName });
}

// ───────────────────────── 扫码授权 URL ─────────────────────────

const AUTH_ENDPOINT = 'https://auth.xiaofubao.com/authoriz/getCodeV2';
const YM_APP_ID = '1810181825222034';
export const ELEC_CALLBACK_PATH = '/electricity-monitor/qr/callback';

/** 32 字节随机数 → 无填充 URL-safe Base64（等价参考实现 secrets.token_urlsafe(32)）。 */
export function newQrToken(): string {
  const bytes = new Uint8Array(32);
  if (typeof crypto !== 'undefined' && typeof crypto.getRandomValues === 'function') {
    crypto.getRandomValues(bytes);
  } else {
    for (let i = 0; i < bytes.length; i++) bytes[i] = Math.floor(Math.random() * 256);
  }
  let bin = '';
  for (const b of bytes) bin += String.fromCharCode(b);
  return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

export function elecCallbackUrl(port: number, token: string): string {
  return `http://127.0.0.1:${port}${ELEC_CALLBACK_PATH}/${encodeURIComponent(token)}`;
}

export function elecAuthorizeUrl(callbackUrl: string): string {
  const q = [
    ['bindSkip', '1'],
    ['authType', '2'],
    ['ymAppId', YM_APP_ID],
    ['callbackUrl', callbackUrl],
  ]
    .map(([k, v]) => `${k}=${encodeURIComponent(v)}`)
    .join('&');
  return `${AUTH_ENDPOINT}?${q}`;
}

// ───────────────────────── HTTP 客户端 ─────────────────────────

function extractCookieFromHeaders(setCookies: string[], name: string): string | null {
  for (const h of setCookies) {
    const first = h.split(';')[0] ?? '';
    const i = first.indexOf('=');
    if (i <= 0) continue;
    if (first.slice(0, i).trim().toLowerCase() === name.toLowerCase()) {
      const v = first.slice(i + 1).trim().replace(/^"|"$/g, '');
      if (v) return v;
    }
  }
  return null;
}

export class ElectricityClient {
  private cred: ElecCredential | null = null;
  onCredentialRefreshed: ((shiroJid: string) => void) | null = null;

  constructor(private baseUrl: string = ELEC_BASE_URL) {}

  setCredential(c: ElecCredential | null): void {
    this.cred = c;
  }

  credential(): ElecCredential | null {
    return this.cred;
  }

  /** 用同一逻辑创建持有指定凭据的独立客户端（用于登录校验，不影响当前会话）。 */
  copyFor(c: ElecCredential): ElectricityClient {
    const copy = new ElectricityClient(this.baseUrl);
    copy.setCredential(c);
    return copy;
  }

  // ── 业务接口 ──

  async queryAreas(): Promise<ElecResult<ElecOption[]>> {
    return this.options('queryArea', { type: 1 }, AREA_CODE_KEYS, AREA_NAME_KEYS);
  }

  async queryBuildings(areaId: string): Promise<ElecResult<ElecOption[]>> {
    return this.options('queryBuilding', { areaId }, BUILDING_CODE_KEYS, BUILDING_NAME_KEYS);
  }

  async queryFloors(areaId: string, buildingCode: string): Promise<ElecResult<ElecOption[]>> {
    return this.options('queryFloor', { areaId, buildingCode }, FLOOR_CODE_KEYS, FLOOR_NAME_KEYS);
  }

  async queryRooms(areaId: string, buildingCode: string, floorCode: string): Promise<ElecResult<ElecOption[]>> {
    return this.options('queryRoom', { areaId, buildingCode, floorCode }, ROOM_CODE_KEYS, ROOM_NAME_KEYS);
  }

  async querySurplus(room: ElecRoom): Promise<ElecResult<ElecRoomSurplus>> {
    const params = {
      areaId: room.areaId,
      buildingCode: room.buildingCode,
      floorCode: room.floorCode,
      roomCode: room.roomCode,
    };
    let r = await this.apiCall('queryRoomSurplus', params, false);
    if (!r.ok && !r.authExpired && !r.network && (r.message.includes('房间信息不存在') || r.message.includes('房间不存在'))) {
      r = await this.apiCall('queryISIMSRoomSurplus', params, true);
    }
    if (!r.ok) return r;
    // apiCall 的 r.data.data 是完整响应体（{success, data:{...}}）；余量与余额字段在内层 data 里。
    const payload = jsonObject(r.data.data);
    const data = jsonObject(payload ? payload.data : null);
    if (!data) return elecErr('电费接口返回数据为空');
    return parseSurplus(data, room.roomName);
  }

  private async options(
    endpoint: string,
    params: Record<string, string | number | null | undefined>,
    codeKeys: string[],
    nameKeys: string[],
  ): Promise<ElecResult<ElecOption[]>> {
    const r = await this.apiCall(endpoint, params, false);
    if (!r.ok) return r;
    const list = parseOptions(r.data.data, codeKeys, nameKeys);
    if (!list) return elecErr('易校园位置接口响应缺少 rows 列表。');
    return elecOk(list);
  }

  /**
   * 扫码回调拿到授权 code 后换取会话：
   * 1. GET {base}/app（手动跟随重定向收集 Cookie）；
   * 2. POST {base}/app/login/getUser4Authorize 表单 code/userId/schoolCode/authType/platform；
   * 3. 取 Cookie shiroJID 与 data.ymId（或 data.id）。
   */
  async exchangeAuthorizationCode(
    code: string,
    authType = '2',
    platform = '',
    schoolCode = '',
  ): Promise<ElecResult<ElecCredential>> {
    const base = this.baseUrl.replace(/\/+$/, '');
    const jar = new CookieJar();
    let url = `${base}/app`;
    let last: Awaited<ReturnType<typeof httpRequest>> | null = null;
    for (let i = 0; i < 6; i++) {
      const r = await httpRequest({
        method: 'GET',
        url,
        headers: {
          'User-Agent': ELEC_UA_BROWSER,
          Accept: 'application/json',
          ...(jar.header(url) ? { Cookie: jar.header(url) as string } : {}),
        },
        followRedirects: false,
        timeoutMs: 15000,
      });
      if (r.networkError) return elecErr('网络异常，请检查网络后重试', false, true);
      if (r.setCookies.length) jar.save(url, r.setCookies);
      last = r;
      const location = r.headers.location;
      if (r.status >= 300 && r.status < 400 && location) {
        try {
          url = new URL(location, url).toString();
        } catch {
          break;
        }
      } else {
        break;
      }
    }
    if (!last) return elecErr('易校园登录服务无响应，请稍后重试', false, true);
    if (last.status >= 400) return elecErr(`易校园登录服务暂时不可用（HTTP ${last.status}）`);

    const authUrl = `${base}/app/login/getUser4Authorize`;
    const headers: Record<string, string> = {
      'User-Agent': ELEC_UA_BROWSER,
      Accept: 'application/json',
      'X-Requested-With': 'XMLHttpRequest',
    };
    const cookie = jar.header(authUrl);
    if (cookie) headers.Cookie = cookie;
    const raw = await httpRequest({
      method: 'POST',
      url: authUrl,
      headers,
      form: { code, userId: '', schoolCode, authType, platform },
      timeoutMs: 15000,
    });
    if (raw.networkError) return elecErr('网络异常，请检查网络后重试', false, true);
    if (raw.setCookies.length) jar.save(authUrl, raw.setCookies);
    if (raw.status === 401 || raw.status === 403) return elecErr('易校园授权已失效，请刷新二维码重试');
    if (raw.status >= 400) return elecErr(`易校园授权失败（HTTP ${raw.status}）`);
    let obj: Json | null = null;
    try {
      obj = jsonObject(JSON.parse(raw.text));
    } catch {
      obj = null;
    }
    if (!obj) return elecErr('易校园授权响应解析失败');
    if (obj.success !== true) {
      const msg = str(obj, 'message') ?? str(obj, 'msg') ?? '授权失败';
      return elecErr(`易校园授权失败：${msg}`);
    }
    const data = jsonObject(obj.data);
    const ymId = str(data, 'ymId') ?? str(data, 'id') ?? '';
    const shiro = jar.get(authUrl, 'shiroJID') ?? extractCookieFromHeaders(raw.setCookies, 'shiroJID');
    if (!shiro) return elecErr('扫码授权成功，但未建立 shiroJID 会话，请刷新二维码重试');
    return elecOk({ shiroJid: shiro, ymId });
  }

  // ── 通用请求 ──

  private async apiCall(
    endpoint: string,
    params: Record<string, string | number | null | undefined>,
    isims: boolean,
  ): Promise<ElecResult<{ data: unknown }>> {
    const cred = this.cred;
    if (!cred) return elecErr('易校园未登录，请先登录', true);
    if (!cred.shiroJid.trim()) return elecErr('易校园登录状态缺失，请重新登录', true);
    const base = this.baseUrl.replace(/\/+$/, '');
    const entries: [string, string][] = [['platform', 'YUNMA_APP']];
    for (const [k, v] of Object.entries(params)) if (v != null) entries.push([k, String(v)]);
    if (cred.ymId.trim()) entries.push(['ymId', cred.ymId]);
    const target = new URL(`${base}/app/electric/${endpoint}`);
    let form: Record<string, string> | undefined;
    if (isims) {
      form = Object.fromEntries(entries);
    } else {
      for (const [k, v] of entries) target.searchParams.append(k, v);
    }
    const r = await httpRequest({
      method: 'POST',
      url: target.toString(),
      headers: {
        Cookie: `shiroJID=${cred.shiroJid}`,
        'User-Agent': ELEC_UA_APP,
        Accept: 'application/json',
        ...(form ? { 'Content-Type': 'application/x-www-form-urlencoded; charset=UTF-8' } : {}),
      },
      body: form ? new URLSearchParams(form).toString() : '',
      timeoutMs: 15000,
    });
    if (r.networkError) return elecErr('网络异常，请检查网络后重试', false, true);

    const newShiro = extractCookieFromHeaders(r.setCookies, 'shiroJID');
    if (newShiro && newShiro !== cred.shiroJid) {
      const updated = { ...cred, shiroJid: newShiro };
      this.cred = updated;
      this.onCredentialRefreshed?.(newShiro);
    }

    if (r.status === 401 || r.status === 403) return elecErr('易校园登录已过期，请重新登录', true);
    let obj: Json | null = null;
    try {
      obj = jsonObject(JSON.parse(r.text));
    } catch {
      obj = null;
    }
    if (r.status >= 400) {
      const msg = str(obj, 'message') ?? str(obj, 'msg');
      return elecErr(`易校园接口调用失败：${msg ?? `HTTP ${r.status}`}`);
    }
    if (!obj) return elecErr('易校园接口响应解析失败');
    if (obj.success !== true) {
      const message = str(obj, 'message') ?? str(obj, 'msg') ?? '请求失败';
      const statusCode = Number(str(obj, 'statusCode') ?? NaN);
      if (statusCode === 204 || message.includes('重新登录')) return elecErr('易校园登录已过期，请重新登录', true);
      return elecErr(`易校园接口调用失败：${message}`);
    }
    return elecOk({ data: obj });
  }
}

// ───────────────────────── 趋势规则（完整移植 ElecTrendRules / ElectricityTrend） ─────────────────────────

export type TrendMode = 'day' | 'month' | 'year';

export const TREND_MODE_LABEL: Record<TrendMode, string> = { day: '日', month: '月', year: '年' };
export const TREND_MODE_AGG: Record<TrendMode, string> = {
  day: '当天每次记录',
  month: '每天最后一次记录',
  year: '每月最后一次记录',
};

export const ELEC_MIN_RECORD_INTERVAL_MS = 60_000;
export const ELEC_WARNING_BALANCE = 50.0;
const Y_PADDING_RATIO = 0.25;
const MIN_Y_SPAN = 1.0;
const Y_TICK_TARGET = 5.0;

export interface TrendSample {
  capturedAt: number;
  balance: number;
}

export interface TrendBucket {
  label: string;
  balance: number | null;
  capturedAt: number | null;
}

export interface TrendSeries {
  mode: TrendMode;
  subtitle: string;
  buckets: TrendBucket[];
}

export interface TrendYAxis {
  min: number;
  max: number;
  step: number;
  warningVisible: boolean;
}

export function yAxisTicks(axis: TrendYAxis): number[] {
  const span = axis.max - axis.min;
  if (axis.step <= 0 || span <= 0) return [axis.min, axis.max];
  const count = Math.round(span / axis.step);
  const out: number[] = [];
  for (let i = 0; i <= count; i++) out.push(axis.min + axis.step * i);
  return out;
}

export function shouldRecordReading(latestCapturedAt: number | null, newCapturedAt: number): boolean {
  if (latestCapturedAt == null) return true;
  return newCapturedAt - latestCapturedAt >= ELEC_MIN_RECORD_INTERVAL_MS;
}

export function niceStep(raw: number): number {
  if (!(raw > 0) || !Number.isFinite(raw)) return 1.0;
  const exponent = Math.floor(Math.log10(raw));
  const base = 10 ** exponent;
  const fraction = raw / base;
  const nice = fraction <= 1 ? 1 : fraction <= 2 ? 2 : fraction <= 2.5 ? 2.5 : fraction <= 5 ? 5 : 10;
  return nice * base;
}

function niceAxis(lower: number, upper: number, warning: number): TrendYAxis {
  const step = niceStep((upper - lower) / Y_TICK_TARGET);
  let axisMin = Math.floor(lower / step) * step;
  let axisMax = Math.ceil(upper / step) * step;
  if (axisMin < 0 || Math.abs(axisMin) < 1e-9) axisMin = 0;
  if (axisMax - axisMin < step) axisMax = axisMin + step;
  return {
    min: axisMin,
    max: axisMax,
    step,
    warningVisible: warning >= axisMin - 1e-9 && warning <= axisMax + 1e-9,
  };
}

export function adaptiveYAxis(
  minValue: number,
  maxValue: number,
  paddingRatio = Y_PADDING_RATIO,
  minSpan = MIN_Y_SPAN,
  warning = ELEC_WARNING_BALANCE,
): TrendYAxis {
  const lo = Math.min(minValue, maxValue);
  const hi = Math.max(minValue, maxValue);
  const dataSpan = Math.max(hi - lo, 0);
  const paddedSpan = Math.max(dataSpan * (1 + 2 * paddingRatio), minSpan);
  const mid = (lo + hi) / 2;
  let lower = mid - paddedSpan / 2;
  let upper = mid + paddedSpan / 2;
  if (lower < 0) {
    upper -= lower;
    lower = 0;
  }
  if (upper - lower < minSpan) upper = lower + minSpan;
  return niceAxis(lower, upper, warning);
}

export function fixedYAxis(maxValue: number, warning = ELEC_WARNING_BALANCE): TrendYAxis {
  const upper = Math.max(maxValue, warning) * 1.05;
  const step = niceStep(upper / Y_TICK_TARGET);
  const axisMax = Math.ceil(upper / step) * step;
  return {
    min: 0,
    max: axisMax,
    step,
    warningVisible: warning >= 0 && warning <= axisMax + 1e-9,
  };
}

function pad2(n: number): string {
  return String(n).padStart(2, '0');
}

function localDateKey(ts: number): { y: number; m: number; d: number } {
  const d = new Date(ts);
  return { y: d.getFullYear(), m: d.getMonth() + 1, d: d.getDate() };
}

function daysInMonth(year: number, month: number): number {
  return new Date(year, month, 0).getDate();
}

/** 解析历史采样：余额优先 balance，旧数据没有 balance 时回退 value；非法记录丢弃。 */
export function trendSamples(readings: ElecReading[]): TrendSample[] {
  const out: TrendSample[] = [];
  for (const r of readings) {
    const raw = r.balance && r.balance.trim() ? r.balance : r.value;
    const n = Number(raw);
    if (!Number.isFinite(n) || !(r.capturedAt > 0)) continue;
    out.push({ capturedAt: r.capturedAt, balance: n });
  }
  return out.sort((a, b) => a.capturedAt - b.capturedAt);
}

export function latestSampleDate(samples: TrendSample[]): { y: number; m: number; d: number } | null {
  if (!samples.length) return null;
  let latest = samples[0];
  for (const s of samples) if (s.capturedAt > latest.capturedAt) latest = s;
  return localDateKey(latest.capturedAt);
}

/** 日视图：某一天的全部记录，按时分升序；60 秒内的重复记录合并为最后一条。 */
export function daySeries(samples: TrendSample[], y: number, m: number, d: number): TrendSeries {
  const merged: TrendSample[] = [];
  const day = samples
    .filter((s) => {
      const t = localDateKey(s.capturedAt);
      return t.y === y && t.m === m && t.d === d;
    })
    .sort((a, b) => a.capturedAt - b.capturedAt);
  for (const s of day) {
    const last = merged[merged.length - 1];
    if (last && s.capturedAt - last.capturedAt < ELEC_MIN_RECORD_INTERVAL_MS) merged[merged.length - 1] = s;
    else merged.push(s);
  }
  return {
    mode: 'day',
    subtitle: `${y}年${m}月${d}日 · ${TREND_MODE_AGG.day}`,
    buckets: merged.map((s) => {
      const t = new Date(s.capturedAt);
      return { label: `${pad2(t.getHours())}:${pad2(t.getMinutes())}`, balance: s.balance, capturedAt: s.capturedAt };
    }),
  };
}

/** 月视图：按天聚合，每天取当天最后一条记录；无记录的天为 null。 */
export function monthSeries(samples: TrendSample[], y: number, m: number): TrendSeries {
  const lastOfDay = new Map<number, TrendSample>();
  for (const s of samples) {
    const t = localDateKey(s.capturedAt);
    if (t.y !== y || t.m !== m) continue;
    const prev = lastOfDay.get(t.d);
    if (!prev || s.capturedAt > prev.capturedAt) lastOfDay.set(t.d, s);
  }
  const buckets: TrendBucket[] = [];
  for (let day = 1; day <= daysInMonth(y, m); day++) {
    const s = lastOfDay.get(day);
    buckets.push({ label: `${day}日`, balance: s ? s.balance : null, capturedAt: s ? s.capturedAt : null });
  }
  return { mode: 'month', subtitle: `${y}年${m}月 · ${TREND_MODE_AGG.month}`, buckets };
}

/** 年视图：按月聚合，每月取该月最后一条记录；无记录的月为 null。 */
export function yearSeries(samples: TrendSample[], y: number): TrendSeries {
  const lastOfMonth = new Map<number, TrendSample>();
  for (const s of samples) {
    const t = localDateKey(s.capturedAt);
    if (t.y !== y) continue;
    const prev = lastOfMonth.get(t.m);
    if (!prev || s.capturedAt > prev.capturedAt) lastOfMonth.set(t.m, s);
  }
  const buckets: TrendBucket[] = [];
  for (let m = 1; m <= 12; m++) {
    const s = lastOfMonth.get(m);
    buckets.push({ label: `${m}月`, balance: s ? s.balance : null, capturedAt: s ? s.capturedAt : null });
  }
  return { mode: 'year', subtitle: `${y}年 · ${TREND_MODE_AGG.year}`, buckets };
}

export function seriesMaxIndex(s: TrendSeries): number | null {
  let idx: number | null = null;
  for (let i = 0; i < s.buckets.length; i++) {
    const b = s.buckets[i].balance;
    if (b == null) continue;
    if (idx == null || b > (s.buckets[idx].balance as number)) idx = i;
  }
  return idx;
}

export function seriesMinIndex(s: TrendSeries): number | null {
  let idx: number | null = null;
  for (let i = 0; i < s.buckets.length; i++) {
    const b = s.buckets[i].balance;
    if (b == null) continue;
    if (idx == null || b < (s.buckets[idx].balance as number)) idx = i;
  }
  return idx;
}

// ───────────────────────── 仓库（凭据 + 本机数据） ─────────────────────────

const CRED_KEY = 'elec_cred';
const ROOM_FILE = 'elec_room.json';
const WARNING_FILE = 'elec_warning.json';
const KEEP_MILLIS = 1100 * 24 * 60 * 60 * 1000;
const MAX_POINTS = 20000;

export function mergeReadings(existing: ElecReading[], incoming: ElecReading): ElecReading[] {
  const byTime = new Map<number, ElecReading>();
  const all = [...existing, incoming]
    .filter((r) => r.capturedAt > 0 && (!!r.value.trim() || !!(r.balance && r.balance.trim())))
    .sort((a, b) => a.capturedAt - b.capturedAt);
  for (const r of all) byTime.set(r.capturedAt, r);
  const list = Array.from(byTime.values());
  let newest = incoming.capturedAt;
  for (const r of list) if (r.capturedAt > newest) newest = r.capturedAt;
  const cutoff = newest - KEEP_MILLIS;
  const pruned = list.filter((r) => r.capturedAt >= cutoff);
  while (pruned.length > MAX_POINTS) pruned.shift();
  return pruned;
}

export interface QrCallbackData {
  code: string;
  authType?: string;
  platform?: string;
  schoolCode?: string;
}

export class ElectricityRepository {
  private client = new ElectricityClient();
  private credCache: ElecCredential | null = null;

  constructor(private secure: KeychainStore, private users: UserStore) {
    this.client.onCredentialRefreshed = (newShiro) => {
      if (this.credCache && this.credCache.shiroJid !== newShiro) {
        const updated = { ...this.credCache, shiroJid: newShiro };
        this.credCache = updated;
        void this.secure.setJson(CRED_KEY, updated);
      }
    };
  }

  async restore(): Promise<void> {
    const c = await this.secure.getJson<ElecCredential>(CRED_KEY);
    this.credCache = c && c.shiroJid ? c : null;
    if (this.credCache) this.client.setCredential(this.credCache);
  }

  credential(): ElecCredential | null {
    return this.credCache;
  }

  isLoggedIn(): boolean {
    return this.credCache != null;
  }

  private currentUserKey(): string | null {
    const c = this.credCache;
    if (!c) return null;
    const identity = c.ymId.trim() || c.shiroJid.trim();
    return identity ? userKey('elec', identity) : null;
  }

  activeRoom(): ElecRoom | null {
    const k = this.currentUserKey();
    if (!k) return null;
    const r = this.users.loadJson<ElecRoom | null>(k, ROOM_FILE, null);
    if (!r || !r.key) return null;
    return r;
  }

  saveRoom(room: ElecRoom): void {
    const k = this.currentUserKey();
    if (!k) return;
    this.users.saveJson(k, ROOM_FILE, room);
  }

  private readingsFile(room: ElecRoom): string {
    return `elec_readings_${room.key}.json`;
  }

  readings(room: ElecRoom | null = this.activeRoom()): ElecReading[] {
    const k = this.currentUserKey();
    if (!k || !room) return [];
    const list = this.users.loadJson<ElecReading[] | null>(k, this.readingsFile(room), null);
    return Array.isArray(list) ? list : [];
  }

  warningBalance(): number {
    const k = this.currentUserKey();
    if (!k) return ELEC_WARNING_BALANCE;
    const v = this.users.loadJson<number | null>(k, WARNING_FILE, null);
    return typeof v === 'number' && Number.isFinite(v) && v >= 0 ? v : ELEC_WARNING_BALANCE;
  }

  saveWarningBalance(value: number): void {
    const k = this.currentUserKey();
    if (!k) return;
    const clamped = Math.min(Math.max(value, 0), 100000);
    this.users.saveJson(k, WARNING_FILE, clamped);
  }

  appendReading(reading: ElecReading, room: ElecRoom | null = this.activeRoom()): void {
    const k = this.currentUserKey();
    if (!k || !room) return;
    const existing = this.readings(room);
    let latest: number | null = null;
    for (const r of existing) if (latest == null || r.capturedAt > latest) latest = r.capturedAt;
    if (!shouldRecordReading(latest, reading.capturedAt)) return;
    this.users.saveJson(k, this.readingsFile(room), mergeReadings(existing, reading));
  }

  private async saveCredential(cred: ElecCredential): Promise<void> {
    const previous = this.credCache;
    const oldKey = previous
      ? userKey('elec', previous.ymId.trim() || previous.shiroJid.trim())
      : null;
    const newKey = userKey('elec', cred.ymId.trim() || cred.shiroJid.trim());
    if (oldKey && oldKey !== newKey) this.users.clearUser(oldKey);
    this.credCache = cred;
    this.client.setCredential(cred);
    await this.secure.setJson(CRED_KEY, cred);
  }

  private async validateAndSave(cred: ElecCredential): Promise<ElecResult<void>> {
    const temp = this.client.copyFor(cred);
    const r = await temp.queryAreas();
    if (!r.ok) return r;
    const refreshed = temp.credential() ?? cred;
    await this.saveCredential(refreshed);
    return elecOk(undefined);
  }

  async verifySession(): Promise<ElecResult<void>> {
    const cred = this.credCache;
    if (!cred) return elecErr('易校园未登录', true);
    const temp = this.client.copyFor(cred);
    const r = await temp.queryAreas();
    if (!r.ok) return r;
    const refreshed = temp.credential();
    if (refreshed && refreshed.shiroJid !== cred.shiroJid) await this.saveCredential(refreshed);
    return elecOk(undefined);
  }

  async loginByCallback(callback: QrCallbackData): Promise<ElecResult<void>> {
    const exchanged = await this.client.exchangeAuthorizationCode(
      callback.code,
      callback.authType || '2',
      callback.platform ?? '',
      callback.schoolCode ?? '',
    );
    if (!exchanged.ok) return exchanged;
    return this.validateAndSave(exchanged.data);
  }

  /** 登录态过期：只清除凭据（历史保留，重新登录同账号后可继续查看）。 */
  async expireSession(): Promise<void> {
    this.client.setCredential(null);
    this.credCache = null;
    await this.secure.remove(CRED_KEY);
  }

  /** 主动退出登录：清除凭据并删除该账号的本机目录。 */
  async logout(): Promise<void> {
    const k = this.currentUserKey();
    await this.expireSession();
    if (k) this.users.clearUser(k);
  }

  private async authed<T>(block: () => Promise<ElecResult<T>>): Promise<ElecResult<T>> {
    const r = await block();
    if (!r.ok && r.authExpired) await this.expireSession();
    return r;
  }

  areas(): Promise<ElecResult<ElecOption[]>> {
    return this.authed(() => this.client.queryAreas());
  }

  buildings(areaId: string): Promise<ElecResult<ElecOption[]>> {
    return this.authed(() => this.client.queryBuildings(areaId));
  }

  floors(areaId: string, buildingCode: string): Promise<ElecResult<ElecOption[]>> {
    return this.authed(() => this.client.queryFloors(areaId, buildingCode));
  }

  rooms(areaId: string, buildingCode: string, floorCode: string): Promise<ElecResult<ElecOption[]>> {
    return this.authed(() => this.client.queryRooms(areaId, buildingCode, floorCode));
  }

  queryBoundRoom(): Promise<ElecResult<ElecRoomSurplus>> {
    const room = this.activeRoom();
    if (!room) return Promise.resolve(elecErr('尚未选择寝室，请先选择并确认寝室'));
    return this.authed(() => this.client.querySurplus(room));
  }

  fetchSurplus(room: ElecRoom): Promise<ElecResult<ElecRoomSurplus>> {
    return this.authed(() => this.client.querySurplus(room));
  }
}
