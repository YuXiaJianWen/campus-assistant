import { base64ToBytes, maskAccount, rsaEncryptPkcs1, userKey } from '../core/util';
import { PeriodTime, parseSections, parseWeeks } from '../core/time';
import { CookieJar, httpRequest } from './http';
import { KeychainStore, UserStore } from './storage';

export const EDU_BASE = 'http://221.233.125.126:8094';

export interface Term {
  xnm: string;
  xqm: string;
  label: string;
}

export function termKey(t: Pick<Term, 'xnm' | 'xqm'>): string {
  return `${t.xnm}_${t.xqm}`;
}

export function termLabel(xnm: string, xqm: string): string {
  const y = parseInt(xnm, 10);
  const next = Number.isNaN(y) ? '' : `-${y + 1}`;
  let name: string;
  switch (xqm) {
    case '3':
      name = '第1学期';
      break;
    case '12':
      name = '第2学期';
      break;
    case '16':
      name = '第3学期';
      break;
    default:
      name = `第${xqm}学期`;
  }
  return Number.isNaN(y) ? `${xnm} 学年${name}` : `${xnm}${next} 学年${name}`;
}

export interface Course {
  key: string;
  name: string;
  teacher: string;
  room: string;
  campus: string;
  building: string;
  day: number;
  sections: number[];
  weeks: number[];
  weekText: string;
  sectionText: string;
  credits: string;
  hours: string;
  teachingClass: string;
}

export interface TimetableData {
  xnm: string;
  xqm: string;
  yearName: string;
  termName: string;
  entryYear?: number | null;
  fetchedAt: number;
  courses: Course[];
}

export interface EduMeta {
  lastTermKey?: string;
  semesterStartByTerm?: Record<string, number>; // epoch day
  entryYear?: number;
}

export interface ScheduleEdits {
  hidden: string[];
  overrides: Course[];
  manual: Course[];
}

export const MANUAL_PREFIX = 'manual-';

export function manualKey(): string {
  return `${MANUAL_PREFIX}${Date.now().toString(36)}${Math.random().toString(36).slice(2, 8)}`;
}

export function effectiveCourses(raw: Course[], edits: ScheduleEdits): Course[] {
  const hidden = new Set(edits.hidden);
  const overrideKeys = new Set(edits.overrides.map((c) => c.key));
  const base = raw.filter((c) => !hidden.has(c.key) && !overrideKeys.has(c.key));
  return [...base, ...edits.overrides, ...edits.manual];
}

export function saveCourseEdit(rawKeys: Set<string>, edits: ScheduleEdits, course: Course): ScheduleEdits {
  const isRaw = rawKeys.has(course.key) && !course.key.startsWith(MANUAL_PREFIX);
  if (isRaw) {
    const overrides = edits.overrides.filter((c) => c.key !== course.key).concat(course);
    return { hidden: edits.hidden.filter((k) => k !== course.key), overrides, manual: edits.manual };
  }
  const exists = edits.manual.some((c) => c.key === course.key);
  const manual = exists ? edits.manual.map((c) => (c.key === course.key ? course : c)) : [...edits.manual, course];
  return { hidden: edits.hidden, overrides: edits.overrides, manual };
}

export function deleteCourse(rawKeys: Set<string>, edits: ScheduleEdits, course: Course): ScheduleEdits {
  const isRaw = rawKeys.has(course.key) && !course.key.startsWith(MANUAL_PREFIX);
  if (isRaw) {
    return {
      hidden: edits.hidden.includes(course.key) ? edits.hidden : [...edits.hidden, course.key],
      overrides: edits.overrides.filter((c) => c.key !== course.key),
      manual: edits.manual,
    };
  }
  return { hidden: edits.hidden, overrides: edits.overrides, manual: edits.manual.filter((c) => c.key !== course.key) };
}

export function activeOn(courses: Course[], week: number, day: number | null): Course[] {
  return courses
    .filter((c) => c.weeks.includes(week) && (day == null || c.day === day))
    .sort(
      (a, b) =>
        Math.min(...a.sections) - Math.min(...b.sections) ||
        Math.max(...a.sections) - Math.max(...b.sections) ||
        a.name.localeCompare(b.name, 'zh-CN'),
    );
}

export function maxWeek(courses: Course[]): number {
  let m = 20;
  for (const c of courses) for (const w of c.weeks) if (w > m) m = w;
  return m;
}

// ───────────────────────── 待办 ─────────────────────────

export interface TodoItem {
  id: string;
  date: string;
  text: string;
  done: boolean;
  createdAt: number;
}

export const TODO_MAX_TEXT = 60;

export function addTodo(items: TodoItem[], rawText: string, date: string, now = Date.now(), id?: string): TodoItem[] {
  const text = rawText.trim().slice(0, TODO_MAX_TEXT);
  if (!text) return items;
  const item: TodoItem = {
    id: id ?? `t${now.toString(36)}${Math.random().toString(36).slice(2, 7)}`,
    date,
    text,
    done: false,
    createdAt: now,
  };
  return [...items, item];
}

export function toggleTodo(items: TodoItem[], id: string): TodoItem[] {
  return items.map((t) => (t.id === id ? { ...t, done: !t.done } : t));
}

export function removeTodo(items: TodoItem[], id: string): TodoItem[] {
  return items.filter((t) => t.id !== id);
}

export function todosForDate(items: TodoItem[], date: string): TodoItem[] {
  return items
    .filter((t) => t.date === date)
    .sort((a, b) => Number(a.done) - Number(b.done) || a.createdAt - b.createdAt);
}

// ───────────────────────── 登录 / 课表客户端 ─────────────────────────

export class EduException extends Error {}
export class EduSessionExpiredException extends EduException {}
export class EduAuthException extends EduException {}

export type EduLoginResult =
  | { kind: 'success' }
  | { kind: 'captcha'; image?: Uint8Array }
  | { kind: 'failure'; message: string; captchaRequired?: boolean; image?: Uint8Array };

const CAPTCHA_FIELD = /name=["']yzm["']|id=["']yzm["']/;

function parseCsrf(html: string): string | null {
  const patterns = [
    /id=["']csrftoken["'][^>]*value=["']([^"']+)["']/,
    /name=["']csrftoken["'][^>]*value=["']([^"']+)["']/,
    /value=["']([^"']+)["'][^>]*(?:id|name)=["']csrftoken["']/,
  ];
  for (const p of patterns) {
    const m = p.exec(html);
    if (m && m[1] && m[1].trim()) return m[1];
  }
  return null;
}

function parseTips(html: string): string | null {
  const m = /<span[^>]*id=["']tips["'][^>]*>([\s\S]*?)<\/span>/.exec(html);
  if (!m) return null;
  const text = m[1]
    .replace(/<[^>]+>/g, '')
    .replace(/&nbsp;/g, ' ')
    .replace(/&amp;/g, '&')
    .trim();
  return text.length > 0 && text.length <= 200 ? text : null;
}

function str(obj: Record<string, unknown>, name: string): string {
  const v = obj?.[name];
  if (typeof v === 'string') return v;
  if (typeof v === 'number' || typeof v === 'boolean') return String(v);
  return '';
}

export class EduClient {
  private jar = new CookieJar();
  private csrfToken: string | null = null;
  private loggedIn = false;

  hasSession(): boolean {
    return this.loggedIn;
  }

  reset(): void {
    this.csrfToken = null;
    this.loggedIn = false;
    this.jar.clear();
  }

  private mapError(e: unknown): never {
    if (e instanceof EduException) throw e;
    throw new EduException('网络连接失败，请检查网络后重试');
  }

  private checkNetwork(r: { networkError?: string; timedOut?: boolean }): void {
    if (r.networkError) {
      if (r.timedOut) throw new EduException('请求超时，请检查网络后重试');
      throw new EduException('网络连接失败，请检查网络后重试');
    }
  }

  private async loadLoginPage(): Promise<boolean> {
    const r = await httpRequest({
      method: 'GET',
      url: `${EDU_BASE}/jwglxt/xtgl/login_slogin.html?time=${Date.now()}`,
      jar: this.jar,
    });
    this.checkNetwork(r);
    this.csrfToken = parseCsrf(r.text);
    return r.status >= 200 && r.status < 300 && !!this.csrfToken;
  }

  private async fetchPublicKey(): Promise<{ modulus: string; exponent: string } | null> {
    const r = await httpRequest({
      method: 'GET',
      url: `${EDU_BASE}/jwglxt/xtgl/login_getPublicKey.html?time=${Date.now()}`,
      headers: { Accept: 'application/json, text/javascript, */*; q=0.01' },
      jar: this.jar,
    });
    this.checkNetwork(r);
    if (r.status < 200 || r.status >= 300) return null;
    try {
      const obj = JSON.parse(r.text) as Record<string, unknown>;
      const modulus = str(obj, 'modulus');
      const exponent = str(obj, 'exponent') || 'AQAB';
      if (!modulus) return null;
      return { modulus, exponent };
    } catch {
      return null;
    }
  }

  async fetchCaptcha(): Promise<Uint8Array | null> {
    try {
      const r = await httpRequest({
        method: 'GET',
        url: `${EDU_BASE}/jwglxt/kaptcha?time=${Date.now()}`,
        headers: { Accept: 'image/avif,image/webp,image/*,*/*;q=0.8' },
        jar: this.jar,
      });
      if (r.networkError || r.status < 200 || r.status >= 300) return null;
      if (r.bytes.length < 64) return null;
      return r.bytes;
    } catch {
      return null;
    }
  }

  async login(username: string, password: string, captcha?: string): Promise<EduLoginResult> {
    const user = username.trim();
    try {
      if (!this.csrfToken && !(await this.loadLoginPage())) {
        return { kind: 'failure', message: '教务系统页面异常，请稍后重试' };
      }
      const key = await this.fetchPublicKey();
      if (!key) return { kind: 'failure', message: '获取登录公钥失败，请稍后重试' };
      let encrypted: string;
      try {
        encrypted = rsaEncryptPkcs1(password, key.modulus, key.exponent);
      } catch {
        return { kind: 'failure', message: '登录失败，请稍后重试' };
      }
      const form: Record<string, string> = {
        csrftoken: this.csrfToken ?? '',
        language: 'zh_CN',
        yhm: user,
        mm: encrypted,
      };
      if (captcha && captcha.trim()) form.yzm = captcha.trim();

      // 教务登录成功时不直接进 index_initMenu，而是：POST → 302 login_slogin 并轮换出新的 JSESSIONID，
      // 再用新会话 GET login_slogin → 302 index_initMenu。必须关闭自动重定向、手动跟进，
      // 否则旧会话把重定向链带回登录页（表现为“失败 0 次/密码错误”）。
      const r = await httpRequest({
        method: 'POST',
        url: `${EDU_BASE}/jwglxt/xtgl/login_slogin.html?time=${Date.now()}`,
        form,
        jar: this.jar,
        timeoutMs: 20000,
        followRedirects: false,
      });
      this.checkNetwork(r);
      const location = (r.headers.location ?? r.headers.Location ?? '').trim();
      const finalUrl = r.finalUrl;
      if (r.status >= 300 && r.status < 400 && location) {
        // 确认是否真的登录成功：用已轮换的新会话再 GET 一次 Location
        const target = new URL(location, finalUrl).toString();
        const verify = await httpRequest({ method: 'GET', url: target, jar: this.jar });
        const verifyLoc = (verify.headers.location ?? '').trim();
        if (
          location.includes('index_initMenu') ||
          finalUrl.includes('index_initMenu') ||
          verify.finalUrl.includes('index_initMenu') ||
          verifyLoc.includes('index_initMenu')
        ) {
          this.loggedIn = true;
          this.csrfToken = null;
          return { kind: 'success' };
        }
      }
      if (finalUrl.includes('index_initMenu') || !finalUrl.includes('login_slogin')) {
        this.loggedIn = true;
        this.csrfToken = null;
        return { kind: 'success' };
      }
      this.csrfToken = parseCsrf(r.text) ?? this.csrfToken;
      if (CAPTCHA_FIELD.test(r.text)) {
        const image = await this.fetchCaptcha();
        if (!captcha || !captcha.trim()) {
          return { kind: 'captcha', image: image ?? undefined };
        }
        return {
          kind: 'failure',
          message: '验证码错误或已过期，请点击图片刷新后重试',
          captchaRequired: true,
          image: image ?? undefined,
        };
      }
      const message = parseTips(r.text) ?? (await this.failedCountMessage(user));
      return { kind: 'failure', message };
    } catch (e) {
      if (e instanceof EduException) return { kind: 'failure', message: e.message };
      return { kind: 'failure', message: '登录失败，请稍后重试' };
    }
  }

  private async failedCountMessage(user: string): Promise<string> {
    try {
      const r = await httpRequest({
        method: 'POST',
        url: `${EDU_BASE}/jwglxt/xtgl/login_cxDlxgxx.html?time=${Date.now()}`,
        headers: { 'X-Requested-With': 'XMLHttpRequest' },
        form: { yhm: user },
        jar: this.jar,
      });
      if (r.networkError) return '账号或密码错误，请检查后重新输入';
      const body = r.text.trim();
      if (body === '0' || body === '') return '账号或密码错误，请检查后重新输入';
      const m = /(\d+)_(\d+)/.exec(body);
      if (m) {
        const count = parseInt(m[1], 10) || 0;
        const ts = parseInt(m[2], 10) || 0;
        const lockMs = 3 * 60_000;
        if (count >= 3 && Date.now() - ts < lockMs) {
          const remain = Math.max(1, Math.floor((ts + lockMs - Date.now()) / 1000));
          return `连续失败次数过多，请在 ${remain} 秒后重试`;
        }
        return `账号或密码错误（已失败 ${count} 次，连续失败 3 次将锁定 3 分钟）`;
      }
      return '账号或密码错误，请检查后重新输入';
    } catch {
      return '账号或密码错误，请检查后重新输入';
    }
  }

  async fetchTimetable(xnm: string, xqm: string): Promise<TimetableData> {
    if (!this.loggedIn) throw new EduSessionExpiredException('登录状态已过期，请重新登录');
    const r = await httpRequest({
      method: 'POST',
      url: `${EDU_BASE}/jwglxt/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151`,
      headers: {
        'X-Requested-With': 'XMLHttpRequest',
        Accept: 'application/json, text/javascript, */*; q=0.01',
        Referer: `${EDU_BASE}/jwglxt/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151`,
      },
      form: { xnm, xqm, kzlx: 'ck', xsdm: '', kclbdm: '' },
      jar: this.jar,
    });
    this.checkNetwork(r);
    if (r.finalUrl.includes('login_slogin')) throw new EduSessionExpiredException('登录状态已过期，请重新登录');
    if (r.status < 200 || r.status >= 300) {
      throw new EduException(`教务系统返回异常（HTTP ${r.status}），请稍后重试`);
    }
    if (r.text.trimStart().startsWith('<')) throw new EduSessionExpiredException('登录状态已过期，请重新登录');
    return parseTimetable(r.text, xnm, xqm);
  }
}

export function parseTimetable(body: string, xnm: string, xqm: string): TimetableData {
  let root: Record<string, unknown>;
  try {
    root = JSON.parse(body) as Record<string, unknown>;
  } catch {
    throw new EduException('课表数据解析失败，请稍后重试');
  }
  const xsxx = (root.xsxx && typeof root.xsxx === 'object' ? root.xsxx : null) as Record<string, unknown> | null;
  const kb = root.kbList;
  if (!Array.isArray(kb)) throw new EduException('课表数据格式异常，请稍后重试');
  const courses: Course[] = [];
  for (const el of kb) {
    if (!el || typeof el !== 'object') continue;
    const c = parseCourse(el as Record<string, unknown>);
    if (c) courses.push(c);
  }
  const yearName = str(xsxx ?? {}, 'XNMC').trim() || '—';
  const termName = str(xsxx ?? {}, 'XQMMC').trim() || '—';
  const entry = parseInt(str(xsxx ?? {}, 'NJDM_ID'), 10);
  return {
    xnm,
    xqm,
    yearName,
    termName,
    entryYear: Number.isNaN(entry) ? null : entry,
    fetchedAt: Date.now(),
    courses,
  };
}

function parseCourse(obj: Record<string, unknown>): Course | null {
  const day = parseInt(str(obj, 'xqj'), 10);
  if (Number.isNaN(day) || day < 1 || day > 7) return null;
  const sectionRaw = str(obj, 'jcs') || str(obj, 'jcor');
  const sections = parseSections(sectionRaw);
  if (!sections.length) return null;
  const weekText = str(obj, 'zcd');
  const weeks = parseWeeks(weekText);
  const name = str(obj, 'kcmc').trim();
  if (!name) return null;
  return {
    key: `${str(obj, 'jxb_id')}|${day}|${sectionRaw}|${weekText}|${name}`,
    name,
    teacher: str(obj, 'xm').trim(),
    room: str(obj, 'cdmc').trim(),
    campus: str(obj, 'xqmc').trim(),
    building: str(obj, 'lh').trim(),
    day,
    sections,
    weeks,
    weekText,
    sectionText: str(obj, 'jc') || sectionRaw,
    credits: str(obj, 'xf').trim(),
    hours: str(obj, 'zxs').trim(),
    teachingClass: str(obj, 'jxbmc').trim(),
  };
}

// ───────────────────────── 教务仓库（凭据 + 本地缓存） ─────────────────────────

const EDU_ACTIVE_USER = 'edu_active_user';
const eduPwdKey = (user: string) => `edu_pwd_${userKey('edu', user)}`;

export class EduRepository {
  private client = new EduClient();

  constructor(private secure: KeychainStore, private users: UserStore) {}

  async activeUser(): Promise<string | null> {
    return this.secure.get(EDU_ACTIVE_USER);
  }

  private keyFor(user: string): string {
    return userKey('edu', user.trim());
  }

  async login(user: string, password: string, captcha?: string): Promise<EduLoginResult> {
    const u = user.trim();
    const res = await this.client.login(u, password, captcha);
    if (res.kind === 'success') {
      await this.secure.set(EDU_ACTIVE_USER, u);
      await this.secure.set(eduPwdKey(u), password);
    }
    return res;
  }

  async fetchCaptcha(): Promise<Uint8Array | null> {
    return this.client.fetchCaptcha();
  }

  private async ensureSession(user: string): Promise<void> {
    if (this.client.hasSession()) return;
    const pwd = await this.secure.get(eduPwdKey(user));
    if (!pwd) throw new EduAuthException('登录已过期，请重新登录');
    const res = await this.client.login(user, pwd);
    if (res.kind === 'captcha') throw new EduAuthException('登录已过期，请重新登录并输入图形验证码');
    if (res.kind === 'failure') throw new EduAuthException(`登录已过期：${res.message}`);
  }

  async fetchAndCache(user: string, xnm: string, xqm: string): Promise<TimetableData> {
    try {
      await this.ensureSession(user);
      let data: TimetableData;
      try {
        data = await this.client.fetchTimetable(xnm, xqm);
      } catch (e) {
        if (e instanceof EduSessionExpiredException) {
          this.client.reset();
          await this.ensureSession(user);
          data = await this.client.fetchTimetable(xnm, xqm);
        } else {
          throw e;
        }
      }
      const k = this.keyFor(user);
      this.users.saveJson(k, `timetable_${xnm}_${xqm}.json`, data);
      const meta = this.meta(user);
      this.saveMeta(user, {
        ...meta,
        lastTermKey: `${xnm}_${xqm}`,
        entryYear: data.entryYear ?? meta.entryYear,
      });
      return data;
    } catch (e) {
      if (e instanceof EduAuthException) throw e;
      if (e instanceof EduSessionExpiredException) throw new EduAuthException(e.message);
      if (e instanceof EduException) throw new EduException(e.message || '加载课表失败，请稍后重试');
      throw new EduException('加载课表失败，请稍后重试');
    }
  }

  cached(user: string, xnm: string, xqm: string): TimetableData | null {
    const k = this.keyFor(user);
    const data = this.users.loadJson<TimetableData | null>(k, `timetable_${xnm}_${xqm}.json`, null);
    if (!data || !Array.isArray(data.courses)) return null;
    return data;
  }

  meta(user: string): EduMeta {
    return this.users.loadJson<EduMeta>(this.keyFor(user), 'meta.json', {});
  }

  saveMeta(user: string, meta: EduMeta): void {
    this.users.saveJson(this.keyFor(user), 'meta.json', meta);
  }

  edits(user: string, xnm: string, xqm: string): ScheduleEdits {
    return this.users.loadJson<ScheduleEdits>(this.keyFor(user), `edits_${xnm}_${xqm}.json`, {
      hidden: [],
      overrides: [],
      manual: [],
    });
  }

  saveEdits(user: string, xnm: string, xqm: string, edits: ScheduleEdits): void {
    this.users.saveJson(this.keyFor(user), `edits_${xnm}_${xqm}.json`, edits);
  }

  periodTimes(user: string): PeriodTime[] | null {
    const cfg = this.users.loadJson<{ times?: PeriodTime[] } | null>(this.keyFor(user), 'period_times.json', null);
    return cfg?.times && cfg.times.length ? cfg.times : null;
  }

  savePeriodTimes(user: string, times: PeriodTime[]): void {
    this.users.saveJson(this.keyFor(user), 'period_times.json', { times });
  }

  todos(user: string): TodoItem[] {
    const list = this.users.loadJson<{ items?: TodoItem[] } | null>(this.keyFor(user), 'todos.json', null);
    return list?.items ?? [];
  }

  saveTodos(user: string, items: TodoItem[]): void {
    this.users.saveJson(this.keyFor(user), 'todos.json', { items });
  }

  /** 主动退出：清除凭据并删除该账号全部本机数据。 */
  async logout(user: string): Promise<void> {
    this.client.reset();
    await this.secure.remove(EDU_ACTIVE_USER);
    await this.secure.remove(eduPwdKey(user));
    this.users.clearUser(this.keyFor(user));
  }
}

export { maskAccount, base64ToBytes };
