import { httpRequest } from './http';
import { KeychainStore, UserStore } from './storage';
import { md5Hex, userKey } from '../core/util';

export const QZXY_BASE_URL = 'https://v3-api.china-qzxy.cn';
export const QZXY_APP_VERSION = '6.5.24';

export type DeviceKind = 'shower' | 'water';

export function deviceKindOf(value: string | null | undefined): DeviceKind {
  return value === 'water' ? 'water' : 'shower';
}

/** 登录密码口径（来自参考项目 B 的 MD5Utils.encryptPassword）：MD5 后 10 位大写。 */
export function encryptQzxyPassword(raw: string): string {
  return md5Hex(raw).slice(-10).toUpperCase();
}

const SN_PATTERN = /^[0-9A-F]{12}$/;

/**
 * 解析趣智校园设备二维码：内容形如 "KLCXKJ-Water,M,C47F0EDA85D8"。
 * 取最后一个逗号后的片段、去掉冒号并转大写，结果为 12 位十六进制序列号。
 */
export function parseSnCode(raw: string | null | undefined): string | null {
  if (!raw) return null;
  const parts = raw.split(',');
  const last = (parts[parts.length - 1] ?? '').trim();
  const sn = last.replace(/:/g, '').trim().toUpperCase();
  return SN_PATTERN.test(sn) ? sn : null;
}

/**
 * iOS 不提供蓝牙 MAC 地址（peripheral.identifier 为每台手机不同的随机 UUID），
 * 只能尽力从 BLE 广播的厂商/服务数据里提取设备编号（6 字节 MAC → 12 位大写十六进制）。
 * 厂商数据常见布局：[2 字节公司 ID][6 字节 MAC]，部分设备按小端倒序。
 * 这是启发式解析，结果需在真机核对；识别不到返回 null（界面引导用户改用扫码）。
 */
export function extractMacFromAdvertisement(adv: {
  manufacturerData?: string | null;
  serviceData?: string | null;
}): string | null {
  const clean = (s?: string | null) => (s ?? '').replace(/[^0-9A-Fa-f]/g, '').toUpperCase();
  const valid = (mac: string) =>
    /^[0-9A-F]{12}$/.test(mac) && mac !== '000000000000' && mac !== 'FFFFFFFFFFFF';
  // 服务数据通常无公司 ID 前缀：直接取前 6 字节，正序/倒序都试
  const sd = clean(adv?.serviceData);
  if (sd.length >= 12) {
    const forward = sd.slice(0, 12);
    if (valid(forward)) return forward;
    const rev = (forward.match(/.{2}/g) ?? []).reverse().join('');
    if (valid(rev)) return rev;
  }
  // 厂商数据 = [2 字节公司 ID][6 字节 MAC]：跳过公司 ID 后取 6 字节，正序/倒序都试
  const mfr = clean(adv?.manufacturerData);
  if (mfr.length >= 16) {
    const forward = mfr.slice(4, 16);
    if (valid(forward)) return forward;
    const rev = (forward.match(/.{2}/g) ?? []).reverse().join('');
    if (valid(rev)) return rev;
  }
  return null;
}

// ───────────────────────── 设备分类 ─────────────────────────

const WATER_KEYWORDS = ['饮水', '直饮', '开水', '冷水', '温水', '净水', '净饮'];
const SHOWER_KEYWORDS = ['热水表', '热水器', '淋浴', '浴室', '洗手台', '水控'];

export function classifyDeviceName(raw: string | null | undefined): DeviceKind | null {
  const name = (raw ?? '').trim();
  if (!name) return null;
  if (WATER_KEYWORDS.some((k) => name.includes(k))) return 'water';
  if (SHOWER_KEYWORDS.some((k) => name.includes(k))) return 'shower';
  if (name.includes('热水') && !name.startsWith('热水器') && !name.startsWith('热水表')) return 'water';
  return null;
}

export function kindOfDeviceInfo(info: DeviceInfo | null | undefined): DeviceKind | null {
  if (!info) return null;
  if (info.bigTypeId === 5) return 'water';
  return classifyDeviceName(info.bigTypeName) ?? classifyDeviceName(info.deviceName);
}

// ───────────────────────── 数据模型 ─────────────────────────

export interface QzxyEnvelope<T> {
  success?: boolean;
  errorCode?: number;
  errorMessage?: string | null;
  msg?: string | null;
  data?: T | null;
}

export type ApiResult<T> =
  | { ok: true; data: T | null; code: number; message: string | null }
  | { ok: false; message: string; code: number; authExpired: boolean; network: boolean };

export function apiOk<T>(data: T | null, code = 0, message: string | null = null): ApiResult<T> {
  return { ok: true, data, code, message };
}

export function apiErr<T = never>(
  message: string,
  opts: { code?: number; authExpired?: boolean; network?: boolean } = {},
): ApiResult<T> {
  return {
    ok: false,
    message,
    code: opts.code ?? -1,
    authExpired: opts.authExpired ?? false,
    network: opts.network ?? false,
  };
}

const AUTH_KEYWORDS = ['登录', 'token', '失效', '过期', '认证', '未登录', '请重新'];

export function isAuthErrorMessage(httpCode: number, message: string | null | undefined): boolean {
  if (httpCode === 401 || httpCode === 403) return true;
  const m = (message ?? '').toLowerCase();
  if (!m) return false;
  return AUTH_KEYWORDS.some((k) => m.includes(k.toLowerCase()));
}

export interface QzxyAuth {
  loginCode: string;
  userId: string;
  accountId: string;
  projectId: string;
  telephone: string;
}

export interface QzxyUserAccount {
  projectId?: number | string;
  accountId?: number | string;
  userId?: number | string;
  name?: string | null;
  accountRealMoney?: number | null;
}

export interface QzxyLoginData {
  userId?: number | string;
  telephone?: string | null;
  loginCode?: string | null;
  userAccount?: QzxyUserAccount | null;
}

export interface WalletData {
  accountRealMoney?: number | string | null;
  accountGivenMoney?: number | string | null;
  money?: string | number | null;
}

function toNum(v: unknown): number | null {
  if (v == null || v === '') return null;
  const n = typeof v === 'number' ? v : Number(v);
  return Number.isFinite(n) ? n : null;
}

/**
 * 账户总余额：优先 money；否则“真实充值金额 + 赠送金额”；都缺失返回 null（界面显示 ¥—）。
 */
export function walletTotal(w: WalletData | null | undefined): number | null {
  if (!w) return null;
  const raw = typeof w.money === 'string' ? w.money.trim() : w.money;
  if (raw != null && raw !== '') {
    const n = Number(raw);
    if (Number.isFinite(n)) return n;
  }
  const parts = [toNum(w.accountRealMoney), toNum(w.accountGivenMoney)].filter((x): x is number => x != null);
  return parts.length ? parts.reduce((a, b) => a + b, 0) : null;
}

export interface DeviceInfo {
  deviceId?: number;
  deviceName?: string | null;
  snCode?: string | null;
  macAddress?: string | null;
  withholdMoney?: number | string | null;
  onlineStatusId?: number;
  bigTypeId?: number | null;
  bigTypeName?: string | null;
}

export function isDeviceOnline(info: DeviceInfo | null | undefined): boolean {
  return info?.onlineStatusId === 1;
}

export interface OrderStatus {
  orderNo?: string | null;
  state?: number | null;
  snCode?: string | null;
  isOwner?: boolean | null;
}

export interface DownRateResult {
  orderNo?: string | null;
  autoDisConTime?: number | null;
  state?: number | null;
  result?: number | null;
  status?: number | null;
  preDeductMoney?: number | null;
  preDeductMoneySend?: number | null;
  rate?: number | null;
  consumeMoney?: number | null;
}

export interface BillDTO {
  orderId?: string | null;
  consumeDate?: string | null;
  consumeMoney?: string | null;
  description?: string | null;
}

export interface BillItem {
  consumeBillDTO?: BillDTO | null;
}

export interface QzxyFavorite {
  snCode: string;
  name?: string | null;
  withholdMoney?: number;
  addedAt?: number;
  kind?: string | null;
}

export interface ActiveOrder {
  snCode: string;
  orderNo: string;
  deviceName?: string | null;
  withholdMoney?: number;
  startedAt: number;
  autoDisconRemainSec?: number;
  kind?: string | null;
}

export function favoriteDisplayName(f: QzxyFavorite): string {
  return f.name && f.name.trim() ? f.name : `设备 ${f.snCode}`;
}

export function deviceDisplayName(name: string | null | undefined, snCode: string): string {
  return name && name.trim() ? name : `设备 ${snCode}`;
}

// ───────────────────────── 常用设备 / 订单（按类别隔离） ─────────────────────────

export function favoritesOfKind(all: QzxyFavorite[], kind: DeviceKind): QzxyFavorite[] {
  return all.filter((f) => deviceKindOf(f.kind) === kind);
}

export function mergeFavorite(all: QzxyFavorite[], favorite: QzxyFavorite, kind: DeviceKind): QzxyFavorite[] {
  const tagged = { ...favorite, kind };
  const rest = all.filter((f) => f.snCode !== favorite.snCode);
  return [...rest, tagged].sort((a, b) => (b.addedAt ?? 0) - (a.addedAt ?? 0));
}

export function removeFavorite(all: QzxyFavorite[], snCode: string): QzxyFavorite[] {
  return all.filter((f) => f.snCode !== snCode);
}

export function ordersOfKind(all: ActiveOrder[], kind: DeviceKind): ActiveOrder[] {
  return all.filter((o) => deviceKindOf(o.kind) === kind);
}

export function mergeOrders(all: ActiveOrder[], kind: DeviceKind, orders: ActiveOrder[]): ActiveOrder[] {
  const rest = all.filter((o) => deviceKindOf(o.kind) !== kind);
  return [...rest, ...orders.map((o) => ({ ...o, kind }))];
}

// ───────────────────────── HTTP 客户端 ─────────────────────────

const METHOD_GET = 'GET';
const METHOD_POST = 'POST';

export class QzxyClient {
  private auth: QzxyAuth | null = null;

  constructor(private baseUrl: string = QZXY_BASE_URL) {}

  setAuth(auth: QzxyAuth | null): void {
    this.auth = auth;
  }

  clearAuth(): void {
    this.auth = null;
  }

  async login(telephone: string, passwordRaw: string): Promise<ApiResult<QzxyLoginData>> {
    return this.request<QzxyLoginData>(METHOD_POST, 'user/login', {
      telephone,
      password: encryptQzxyPassword(passwordRaw),
      phoneSystem: 'android',
      type: '0',
      version: QZXY_APP_VERSION,
    }, false);
  }

  wallet(): Promise<ApiResult<WalletData>> {
    return this.request<WalletData>(METHOD_GET, 'account/wallet', {}, true);
  }

  deviceInfo(macOrSn: string): Promise<ApiResult<DeviceInfo>> {
    return this.request<DeviceInfo>(METHOD_GET, 'device/info/mac', { macAddress: macOrSn }, true);
  }

  downRate(snCode: string): Promise<ApiResult<DownRateResult>> {
    return this.request<DownRateResult>(
      METHOD_POST,
      'order/tcpDevice/downRate/rateOrder',
      { xfModel: '0', snCode },
      true,
    );
  }

  downRateResult(snCode: string): Promise<ApiResult<DownRateResult>> {
    return this.request<DownRateResult>(
      METHOD_POST,
      'order/tcpDevice/query/downRateResult',
      { snCode },
      true,
    );
  }

  queryUsing(snCode: string): Promise<ApiResult<OrderStatus>> {
    return this.request<OrderStatus>(
      METHOD_POST,
      'order/tcpDevice/query/rateOrder/using',
      { xfModel: '0', snCode },
      true,
    );
  }

  closeOrder(snCode: string, orderNo: string): Promise<ApiResult<DownRateResult>> {
    return this.request<DownRateResult>(
      METHOD_POST,
      'order/tcpDevice/closeOrder',
      { snCode, orderNo },
      true,
    );
  }

  closeOrderResult(snCode: string, orderNo: string): Promise<ApiResult<DownRateResult>> {
    return this.request<DownRateResult>(
      METHOD_POST,
      'order/tcpDevice/closeOrder/result/query',
      { snCode, orderNo },
      true,
    );
  }

  billList(month: string): Promise<ApiResult<BillItem[]>> {
    return this.request<BillItem[]>(
      METHOD_GET,
      'order/query/account/bill/list',
      { month, billRequestType: '2' },
      true,
    );
  }

  private async request<T>(
    method: string,
    path: string,
    fields: Record<string, string>,
    withAuth: boolean,
  ): Promise<ApiResult<T>> {
    const a = this.auth;
    if (withAuth && (!a || !a.loginCode.trim())) {
      return apiErr('趣智校园登录状态缺失，请重新登录', { authExpired: true });
    }
    const url = `${this.baseUrl.replace(/\/+$/, '')}/${path}`;
    const all: Record<string, string> = { ...fields };
    if (withAuth && a) {
      all.loginCode = a.loginCode;
      all.userId = a.userId;
      all.accountId = a.accountId;
      all.projectId = a.projectId;
      all.telephone = a.telephone;
      all.telPhone = a.telephone;
      all.phoneSystem = 'android';
      all.version = QZXY_APP_VERSION;
    }
    let r;
    if (method === METHOD_GET) {
      const qs = Object.entries(all)
        .map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(v)}`)
        .join('&');
      r = await httpRequest({ method: 'GET', url: qs ? `${url}?${qs}` : url, timeoutMs: 15000 });
    } else {
      r = await httpRequest({ method: 'POST', url, form: all, timeoutMs: 15000 });
    }
    if (r.networkError) return apiErr('网络异常，请检查网络后重试', { network: true });

    let env: QzxyEnvelope<T> | null = null;
    try {
      env = JSON.parse(r.text) as QzxyEnvelope<T>;
    } catch {
      env = null;
    }
    if (!env || typeof env !== 'object') {
      return apiErr(`服务器返回数据格式异常（HTTP ${r.status}），请稍后重试`, { code: r.status });
    }
    const message = (env.errorMessage && env.errorMessage.trim()) || (env.msg && env.msg.trim()) || null;
    const code = Number(env.errorCode ?? 0) || 0;
    if (isAuthErrorMessage(r.status, message)) {
      return apiErr(message || '趣智校园登录已过期，请重新登录', { code, authExpired: true });
    }
    if (r.status < 200 || r.status >= 300) {
      return apiErr(message || `服务器异常（HTTP ${r.status}），请稍后重试`, { code });
    }
    if (env.success) return apiOk(env.data ?? null, code, message);
    if (env.errorCode === 307 && env.data != null) return apiOk(env.data, 307, message);
    return apiErr(message || `请求失败（错误码 ${code}）`, { code });
  }
}

// ───────────────────────── 仓库（凭据 + 本机数据） ─────────────────────────

const SESSION_KEY = 'qzxy_session';
const FILE_FAVORITES = 'qzxy_favorites.json';
const FILE_ACTIVE = 'qzxy_active_orders.json';
const PHONE_PATTERN = /^1\d{10}$/;

interface QzxySession extends QzxyAuth {
  password: string;
}

export interface ShowerLocal {
  activeOrders(): ActiveOrder[];
  saveActiveOrders(list: ActiveOrder[]): void;
}

export class QzxyRepository {
  private client: QzxyClient;
  private sessionCache: QzxySession | null = null;

  constructor(private secure: KeychainStore, private users: UserStore, baseUrl: string = QZXY_BASE_URL) {
    this.client = new QzxyClient(baseUrl);
  }

  /** 从 Keychain 加载会话（异步）；App 启动时调用一次。 */
  async restore(): Promise<void> {
    const s = await this.secure.getJson<QzxySession>(SESSION_KEY);
    this.sessionCache = s && s.loginCode ? s : null;
    if (this.sessionCache) this.client.setAuth(this.sessionCache);
  }

  session(): QzxySession | null {
    return this.sessionCache;
  }

  isLoggedIn(): boolean {
    return this.sessionCache != null;
  }

  telephone(): string | null {
    return this.sessionCache?.telephone ?? null;
  }

  private key(): string | null {
    const t = this.sessionCache?.telephone;
    return t && t.trim() ? userKey('qzxy', t) : null;
  }

  async login(telephone: string, passwordRaw: string): Promise<ApiResult<void>> {
    const phone = telephone.trim();
    if (!PHONE_PATTERN.test(phone)) return apiErr('请输入 11 位手机号');
    if (!passwordRaw.trim()) return apiErr('请输入趣智校园登录密码');
    const previousPhone = this.sessionCache?.telephone;
    const r = await this.client.login(phone, passwordRaw);
    if (!r.ok) return r;
    const d = r.data;
    const code = d?.loginCode;
    if (!d || !code || !code.trim()) return apiErr('登录返回数据异常，请稍后重试');
    if (previousPhone && previousPhone !== phone) this.users.clearUser(userKey('qzxy', previousPhone));
    const session: QzxySession = {
      telephone: d.telephone && d.telephone.trim() ? d.telephone : phone,
      password: passwordRaw,
      loginCode: code,
      userId: String(d.userId ?? ''),
      accountId: String(d.userAccount?.accountId ?? ''),
      projectId: String(d.userAccount?.projectId ?? ''),
    };
    this.sessionCache = session;
    await this.secure.setJson(SESSION_KEY, session);
    this.client.setAuth(session);
    return apiOk(null);
  }

  /** 登录态失效：只清除会话与凭据，保留本机收藏。 */
  async expireSession(): Promise<void> {
    this.client.clearAuth();
    this.sessionCache = null;
    await this.secure.remove(SESSION_KEY);
  }

  /** 主动退出登录：清除凭据与该账号全部本机数据。 */
  async logout(): Promise<void> {
    const k = this.key();
    await this.expireSession();
    if (k) this.users.clearUser(k);
  }

  private async withAuth<T>(block: () => Promise<ApiResult<T>>): Promise<ApiResult<T>> {
    const first = await block();
    if (first.ok || !first.authExpired) return first;
    const session = this.sessionCache;
    if (!session || !session.password) return apiErr('趣智校园登录已过期，请重新登录', { authExpired: true });
    const relogin = await this.client.login(session.telephone, session.password);
    if (!relogin.ok) return apiErr('趣智校园登录已过期，请重新登录', { authExpired: true });
    const d = relogin.data;
    const newCode = d?.loginCode;
    if (!d || !newCode) return apiErr('趣智校园登录已过期，请重新登录', { authExpired: true });
    const renewed: QzxySession = {
      ...session,
      telephone: d.telephone && d.telephone.trim() ? d.telephone : session.telephone,
      loginCode: newCode,
      userId: String(d.userId ?? ''),
      accountId: String(d.userAccount?.accountId ?? ''),
      projectId: String(d.userAccount?.projectId ?? ''),
    };
    this.sessionCache = renewed;
    await this.secure.setJson(SESSION_KEY, renewed);
    this.client.setAuth(renewed);
    return block();
  }

  wallet(): Promise<ApiResult<WalletData>> {
    return this.withAuth(() => this.client.wallet());
  }

  queryUsing(snCode: string): Promise<ApiResult<OrderStatus>> {
    return this.withAuth(() => this.client.queryUsing(snCode));
  }

  downRate(snCode: string): Promise<ApiResult<DownRateResult>> {
    return this.withAuth(() => this.client.downRate(snCode));
  }

  downRateResult(snCode: string): Promise<ApiResult<DownRateResult>> {
    return this.withAuth(() => this.client.downRateResult(snCode));
  }

  closeOrder(snCode: string, orderNo: string): Promise<ApiResult<DownRateResult>> {
    return this.withAuth(() => this.client.closeOrder(snCode, orderNo));
  }

  closeOrderResult(snCode: string, orderNo: string): Promise<ApiResult<DownRateResult>> {
    return this.withAuth(() => this.client.closeOrderResult(snCode, orderNo));
  }

  billList(month: string): Promise<ApiResult<BillItem[]>> {
    return this.withAuth(() => this.client.billList(month));
  }

  /** 设备信息：参考项目 B 既传过序列号也传过 MAC，参数统一叫 macAddress（兼容两者）。 */
  deviceInfo(snOrMac: string): Promise<ApiResult<DeviceInfo>> {
    return this.withAuth(() => this.client.deviceInfo(snOrMac));
  }

  // ── 本机数据 ──

  private allFavorites(): QzxyFavorite[] {
    const k = this.key();
    if (!k) return [];
    const v = this.users.loadJson<QzxyFavorite[] | null>(k, FILE_FAVORITES, null);
    return Array.isArray(v) ? v : [];
  }

  private allActiveOrders(): ActiveOrder[] {
    const k = this.key();
    if (!k) return [];
    const v = this.users.loadJson<ActiveOrder[] | null>(k, FILE_ACTIVE, null);
    return Array.isArray(v) ? v : [];
  }

  favorites(kind: DeviceKind = 'shower'): QzxyFavorite[] {
    return favoritesOfKind(this.allFavorites(), kind);
  }

  addFavorite(favorite: QzxyFavorite, kind: DeviceKind = 'shower'): void {
    const k = this.key();
    if (!k) return;
    const addedAt = favorite.addedAt && favorite.addedAt > 0 ? favorite.addedAt : Date.now();
    const merged = mergeFavorite(this.allFavorites(), { ...favorite, addedAt }, kind);
    this.users.saveJson(k, FILE_FAVORITES, merged);
  }

  removeFavorite(snCode: string): void {
    const k = this.key();
    if (!k) return;
    this.users.saveJson(k, FILE_FAVORITES, removeFavorite(this.allFavorites(), snCode));
  }

  activeOrders(kind: DeviceKind = 'shower'): ActiveOrder[] {
    return ordersOfKind(this.allActiveOrders(), kind);
  }

  saveActiveOrdersFor(kind: DeviceKind, list: ActiveOrder[]): void {
    const k = this.key();
    if (!k) return;
    this.users.saveJson(k, FILE_ACTIVE, mergeOrders(this.allActiveOrders(), kind, list));
  }

  /** 供 ShowerController 使用的某类设备本地订单存储适配器（均自动补上 kind）。 */
  localFor(kind: DeviceKind): ShowerLocal {
    return {
      activeOrders: () => this.activeOrders(kind).map((o) => ({ ...o, kind })),
      saveActiveOrders: (list: ActiveOrder[]) => this.saveActiveOrdersFor(kind, list),
    };
  }
}

// ───────────────────────── 开关水流程控制 ─────────────────────────

export type OpenOutcome =
  | { kind: 'opened'; orderNo: string; autoDisconSec: number }
  | { kind: 'resumed'; orderNo: string }
  | { kind: 'inUseByOthers'; message: string }
  | { kind: 'failed'; message: string }
  | { kind: 'unknown' }
  | { kind: 'authExpired' };

export type CloseOutcome =
  | { kind: 'closed'; startTimeMs: number; amount: number | null }
  | { kind: 'failed'; message: string }
  | { kind: 'unknown' }
  | { kind: 'authExpired' };

export interface QzxyApi {
  queryUsing(snCode: string): Promise<ApiResult<OrderStatus>>;
  downRate(snCode: string): Promise<ApiResult<DownRateResult>>;
  downRateResult(snCode: string): Promise<ApiResult<DownRateResult>>;
  closeOrder(snCode: string, orderNo: string): Promise<ApiResult<DownRateResult>>;
  closeOrderResult(snCode: string, orderNo: string): Promise<ApiResult<DownRateResult>>;
  billList(month: string): Promise<ApiResult<BillItem[]>>;
}

export interface ControllerClock {
  now(): number;
  sleep(ms: number): Promise<void>;
}

const defaultClock: ControllerClock = {
  now: () => Date.now(),
  sleep: (ms) => new Promise((resolve) => setTimeout(resolve, ms)),
};

function pad2(n: number): string {
  return String(n).padStart(2, '0');
}

function formatDate(ts: number, withTime: boolean): string {
  const d = new Date(ts);
  const date = `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`;
  return withTime ? `${date} ${pad2(d.getHours())}:${pad2(d.getMinutes())}:${pad2(d.getSeconds())}` : date.slice(0, 7);
}

function parseDateTime(text: string | null | undefined): number | null {
  if (!text) return null;
  const m = /^(\d{4})-(\d{2})-(\d{2})[ T](\d{2}):(\d{2}):(\d{2})/.exec(text.trim());
  if (!m) return null;
  const d = new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]), Number(m[4]), Number(m[5]), Number(m[6]));
  const t = d.getTime();
  return Number.isFinite(t) ? t : null;
}

/**
 * 洗澡 / 饮水机开关流程（逐条对应 Android ShowerController 与参考项目 B 的处理口径）：
 * - 开启：queryUsing → 无订单才下发一次 downRate → 轮询 downRateResult（最多 9 次 × 700ms，预算 6s）；
 * - 结束：closeOrder 一次 → 轮询 closeOrderResult（最多 5 次 × 1s，预算 5s）→ 清理本地 → 查账单结算（最多 6 次 × 1.2s）；
 * - 任何网络异常都不自动重发指令，返回 unknown 由界面调用 reconcile 核对。
 */
export class ShowerController {
  static readonly OPEN_POLL_BUDGET_MS = 6000;
  static readonly CLOSE_POLL_BUDGET_MS = 5000;
  static readonly POLL_INTERVAL_OPEN_MS = 700;
  static readonly POLL_INTERVAL_CLOSE_MS = 1000;
  static readonly BILL_POLL_INTERVAL_MS = 1200;

  constructor(
    private api: QzxyApi,
    private local: ShowerLocal,
    private clock: ControllerClock = defaultClock,
    private nameOf: (snCode: string) => string | null = () => null,
    private withholdOf: (snCode: string) => number = () => 0,
  ) {}

  activeOrder(snCode: string): ActiveOrder | null {
    return this.local.activeOrders().find((o) => o.snCode === snCode) ?? null;
  }

  async open(snCode: string, budgetMs: number = ShowerController.OPEN_POLL_BUDGET_MS): Promise<OpenOutcome> {
    if (!snCode.trim()) return { kind: 'failed', message: '设备序列号为空，请重新扫码' };

    const status = await this.api.queryUsing(snCode);
    if (!status.ok) {
      if (status.authExpired) return { kind: 'authExpired' };
      if (status.network) return { kind: 'failed', message: '网络异常，未能确认设备状态，请检查网络后重试' };
      return { kind: 'failed', message: status.message };
    }
    const orderOnServer = status.data?.orderNo && status.data.orderNo.trim() ? status.data.orderNo : null;
    const inUse = status.code === 307 || orderOnServer != null;
    if (inUse) {
      if (!orderOnServer || status.data?.isOwner === false) {
        return { kind: 'inUseByOthers', message: '该设备正在被他人使用' };
      }
      this.ensureActiveOrder(snCode, orderOnServer, 0);
      return { kind: 'resumed', orderNo: orderOnServer };
    }

    let autoDiscon = 0;
    const resp = await this.api.downRate(snCode);
    if (!resp.ok) {
      if (resp.authExpired) return { kind: 'authExpired' };
      if (resp.network) return { kind: 'unknown' };
      return { kind: 'failed', message: resp.message };
    }
    const directOrderNo = resp.data?.orderNo && resp.data.orderNo.trim() ? resp.data.orderNo : null;
    if (directOrderNo) {
      autoDiscon = resp.data?.autoDisConTime ?? 0;
      this.ensureActiveOrder(snCode, directOrderNo, autoDiscon);
      return { kind: 'opened', orderNo: directOrderNo, autoDisconSec: autoDiscon };
    }

    const deadline = this.clock.now() + budgetMs;
    for (let i = 0; i < 9; i++) {
      if (i > 0 && this.clock.now() >= deadline) return { kind: 'unknown' };
      await this.clock.sleep(ShowerController.POLL_INTERVAL_OPEN_MS);
      const r = await this.api.downRateResult(snCode);
      if (r.ok) {
        const d = r.data;
        const opened = r.code === 0 && (d?.state === 0 || d?.result === 0 || !!(d?.orderNo && d.orderNo.trim()));
        if (opened) {
          autoDiscon = d?.autoDisConTime && d.autoDisConTime > 0 ? d.autoDisConTime : autoDiscon;
          const orderNo = d?.orderNo ?? '';
          this.ensureActiveOrder(snCode, orderNo, autoDiscon);
          return { kind: 'opened', orderNo, autoDisconSec: autoDiscon };
        }
      }
    }
    return { kind: 'unknown' };
  }

  async close(snCode: string, orderNoArg = ''): Promise<CloseOutcome> {
    if (!snCode.trim()) return { kind: 'failed', message: '设备信息不完整，请重新扫码' };
    const localOrder = this.activeOrder(snCode);
    let orderNo = orderNoArg.trim() ? orderNoArg.trim() : localOrder?.orderNo ?? '';
    const startTime = localOrder?.startedAt ?? 0;

    if (!orderNo) {
      const status = await this.api.queryUsing(snCode);
      if (!status.ok) {
        if (status.authExpired) return { kind: 'authExpired' };
        if (status.network) return { kind: 'unknown' };
        return { kind: 'failed', message: status.message };
      }
      const serverOrder = status.data?.orderNo && status.data.orderNo.trim() ? status.data.orderNo : null;
      if (status.code === 307 && !serverOrder) return { kind: 'failed', message: '该设备正在被他人使用' };
      if (!serverOrder) {
        this.clearOrder(snCode);
        return { kind: 'closed', startTimeMs: startTime, amount: null };
      }
      if (status.data?.isOwner === false) return { kind: 'failed', message: '该设备当前订单不是你的，无法结束' };
      orderNo = serverOrder;
    }

    const resp = await this.api.closeOrder(snCode, orderNo);
    if (!resp.ok) {
      if (resp.authExpired) return { kind: 'authExpired' };
      if (resp.network) return { kind: 'unknown' };
      const msg = resp.message ?? '';
      const alreadyClosed = resp.code === 307 || msg.includes('已在') || msg.includes('已关');
      if (!alreadyClosed) {
        const p = await this.api.queryUsing(snCode);
        const noActive = p.ok && p.code !== 307 && !(p.data?.orderNo && p.data.orderNo.trim());
        if (!noActive) return { kind: 'failed', message: resp.message };
      }
    }

    const deadline = this.clock.now() + ShowerController.CLOSE_POLL_BUDGET_MS;
    for (let i = 0; i < 5; i++) {
      if (i > 0 && this.clock.now() >= deadline) break;
      await this.clock.sleep(ShowerController.POLL_INTERVAL_CLOSE_MS);
      const r = await this.api.closeOrderResult(snCode, orderNo);
      if (r.ok) {
        const d = r.data;
        const closed = d == null || d.state === 0 || d.status === 0 || !(d.orderNo && d.orderNo.trim());
        if (closed) break;
      }
    }
    this.clearOrder(snCode);
    const amount = await this.settleAmount(orderNo, startTime, snCode);
    return { kind: 'closed', startTimeMs: startTime, amount };
  }

  /** 查询服务端实际状态并同步本机记录；返回该设备是否仍有（本人的）进行中订单。 */
  async reconcile(snCode: string): Promise<boolean> {
    const r = await this.api.queryUsing(snCode);
    if (!r.ok) return this.local.activeOrders().some((o) => o.snCode === snCode);
    const orderNo = r.data?.orderNo && r.data.orderNo.trim() ? r.data.orderNo : null;
    const active = r.code === 307 || orderNo != null;
    if (active) {
      if (orderNo && r.data?.isOwner !== false) {
        this.ensureActiveOrder(snCode, orderNo, 0);
        return true;
      }
      return this.local.activeOrders().some((o) => o.snCode === snCode);
    }
    this.clearOrder(snCode);
    return false;
  }

  /** 查账单结算本次消费：先按订单号匹配，匹配不到取“消费时间 >= 开始时间”的最新一笔。 */
  async settleAmount(orderNo: string, startTimeMs: number, _snCode: string): Promise<number | null> {
    for (let i = 0; i < 6; i++) {
      await this.clock.sleep(ShowerController.BILL_POLL_INTERVAL_MS);
      const month = formatDate(this.clock.now(), false);
      const r = await this.api.billList(month);
      if (!r.ok) continue;
      const bills = r.data;
      if (!bills) return null;
      const matched = bills.find((item) => {
        const dto = item.consumeBillDTO;
        return dto?.orderId === orderNo && (Number(dto?.consumeMoney) || 0) > 0;
      });
      if (matched) {
        const v = Number(matched.consumeBillDTO?.consumeMoney);
        return Number.isFinite(v) ? v : null;
      }
      if (startTimeMs > 0) {
        let best: { ts: number; money: number } | null = null;
        for (const item of bills) {
          const dto = item.consumeBillDTO;
          if (!dto) continue;
          const ts = parseDateTime(dto.consumeDate);
          if (ts == null) continue;
          const money = Number(dto.consumeMoney) || 0;
          if (ts >= startTimeMs && money > 0) {
            if (!best || ts > best.ts) best = { ts, money };
          }
        }
        if (best) return best.money;
      }
    }
    return null;
  }

  private ensureActiveOrder(snCode: string, orderNo: string, autoDisconSec: number): void {
    const list = this.local.activeOrders().slice();
    const idx = list.findIndex((o) => o.snCode === snCode);
    if (idx < 0) {
      list.push({
        snCode,
        orderNo,
        deviceName: this.nameOf(snCode),
        withholdMoney: this.withholdOf(snCode),
        startedAt: this.clock.now(),
        autoDisconRemainSec: autoDisconSec,
      });
    } else {
      const cur = list[idx];
      list[idx] = {
        ...cur,
        orderNo: cur.orderNo || orderNo,
        deviceName: cur.deviceName ?? this.nameOf(snCode),
        withholdMoney: cur.withholdMoney && cur.withholdMoney > 0 ? cur.withholdMoney : this.withholdOf(snCode),
        startedAt: cur.startedAt > 0 ? cur.startedAt : this.clock.now(),
        autoDisconRemainSec: autoDisconSec > 0 ? autoDisconSec : cur.autoDisconRemainSec ?? 0,
      };
    }
    this.local.saveActiveOrders(list);
  }

  private clearOrder(snCode: string): void {
    this.local.saveActiveOrders(this.local.activeOrders().filter((o) => o.snCode !== snCode));
  }
}
