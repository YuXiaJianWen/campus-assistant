/** 节次、周次、泳道、倒计时等纯逻辑（与 Android 端一致）。 */

export interface PeriodTime {
  start: string;
  end: string;
}

export interface SectionLane {
  lane: number;
  laneCount: number;
  startSection: number;
  endSection: number;
}

export interface Option {
  label: string;
  value: string | number;
}

export const DEFAULT_PERIOD_TIMES: PeriodTime[] = [
  { start: '08:00', end: '08:45' },
  { start: '08:50', end: '09:35' },
  { start: '10:00', end: '10:45' },
  { start: '10:50', end: '11:35' },
  { start: '14:20', end: '15:05' },
  { start: '15:10', end: '15:55' },
  { start: '16:20', end: '17:05' },
  { start: '17:10', end: '17:55' },
  { start: '19:00', end: '19:45' },
  { start: '19:50', end: '20:35' },
];

export const MAX_PERIODS = 16;
export const MIN_PERIODS = 6;

const CLOCK_RE = /^(\d{1,2})[:：.](\d{2})$/;

export function normalizeClock(raw: string): string | null {
  const m = CLOCK_RE.exec(raw.trim());
  if (!m) return null;
  const h = Number(m[1]);
  const min = Number(m[2]);
  if (!(h >= 0 && h <= 23 && min >= 0 && min <= 59)) return null;
  return `${String(h).padStart(2, '0')}:${String(min).padStart(2, '0')}`;
}

function minutesOf(hhmm: string): number | null {
  const n = normalizeClock(hhmm);
  if (!n) return null;
  const [h, m] = n.split(':');
  return Number(h) * 60 + Number(m);
}

/** 校验整张作息表；返回中文错误提示，null 表示通过。 */
export function validatePeriodTimes(times: PeriodTime[]): string | null {
  if (times.length === 0) return '至少需要保留 1 节课的作息时间';
  let prevEnd = -1;
  for (let i = 0; i < times.length; i++) {
    const s = normalizeClock(times[i].start);
    if (!s) return `第 ${i + 1} 节开始时间格式不正确，请按 08:00 的格式输入`;
    const e = normalizeClock(times[i].end);
    if (!e) return `第 ${i + 1} 节结束时间格式不正确，请按 08:45 的格式输入`;
    const sm = minutesOf(s) as number;
    const em = minutesOf(e) as number;
    if (em <= sm) return `第 ${i + 1} 节的结束时间要晚于开始时间`;
    if (prevEnd >= 0 && sm < prevEnd) return `第 ${i + 1} 节的开始时间早于上一节的结束时间`;
    prevEnd = em;
  }
  return null;
}

export function normalizedPeriodTimes(times: PeriodTime[]): PeriodTime[] {
  return times.map((t) => ({ start: normalizeClock(t.start) ?? t.start, end: normalizeClock(t.end) ?? t.end }));
}

export function periodRange(times: PeriodTime[], sections: number[]): string | null {
  if (!sections.length) return null;
  const first = Math.min(...sections);
  const last = Math.max(...sections);
  const s = times[first - 1]?.start;
  const e = times[last - 1]?.end;
  if (!s || !e) return null;
  return `${s}-${e}`;
}

export function periodStart(times: PeriodTime[], section: number): string | null {
  return times[section - 1]?.start ?? null;
}

export function periodEnd(times: PeriodTime[], section: number): string | null {
  return times[section - 1]?.end ?? null;
}

// ───────────────────────── 周次解析 ─────────────────────────

const WEEK_SPLIT = /[,，;；]/;
const WEEK_CN = /[\u4e00-\u9fff()（）\s]/g;

export function parseWeeks(zcd: string): number[] {
  if (!zcd || !zcd.trim()) return [];
  const set = new Set<number>();
  for (const raw of zcd.split(WEEK_SPLIT)) {
    let seg = raw.trim();
    if (!seg) continue;
    const odd = seg.includes('单');
    const even = seg.includes('双');
    seg = seg
      .replace(WEEK_CN, '')
      .replace(/~/g, '-')
      .replace(/－/g, '-')
      .replace(/—/g, '-');
    if (!seg) continue;
    const parts = seg.split('-').filter((p) => p.trim() !== '');
    const start = parts[0] !== undefined ? parseInt(parts[0], 10) : NaN;
    if (Number.isNaN(start)) continue;
    const end = parts[1] !== undefined ? parseInt(parts[1], 10) : start;
    if (Number.isNaN(end)) continue;
    if (start <= 0 || end < start || end > 60) continue;
    for (let w = start; w <= end; w++) {
      if (odd && w % 2 === 0) continue;
      if (even && w % 2 === 1) continue;
      set.add(w);
    }
  }
  return Array.from(set).sort((a, b) => a - b);
}

// ───────────────────────── 节次解析 ─────────────────────────

const SECTION_CN = /[\u4e00-\u9fff\s()（）]/g;

export function parseSections(text: string): number[] {
  if (!text || !text.trim()) return [];
  const cleaned = text
    .replace(SECTION_CN, '')
    .replace(/~/g, '-')
    .replace(/－/g, '-')
    .replace(/，/g, ',')
    .replace(/；/g, ';');
  const set = new Set<number>();
  for (const seg of cleaned.split(/[;,]/)) {
    if (!seg.trim()) continue;
    const parts = seg
      .split('-')
      .map((p) => parseInt(p, 10))
      .filter((n) => !Number.isNaN(n));
    if (!parts.length) continue;
    const s = parts[0];
    const e = parts.length > 1 ? parts[1] : s;
    if (s >= 1 && e >= s && e <= 20) {
      for (let i = s; i <= e; i++) set.add(i);
    }
  }
  return Array.from(set).sort((a, b) => a - b);
}

// ───────────────────────── 同一时段多门课的泳道分配 ─────────────────────────

export interface Span {
  start: number;
  end: number;
}

export function placeLanes(spans: Span[]): SectionLane[] {
  const n = spans.length;
  const result: SectionLane[] = spans.map((s) => ({ lane: 0, laneCount: 1, startSection: s.start, endSection: s.end }));
  if (n === 0) return result;
  const order = Array.from({ length: n }, (_, i) => i).sort(
    (a, b) => spans[a].start - spans[b].start || spans[a].end - spans[b].end,
  );
  let i = 0;
  while (i < order.length) {
    let j = i;
    let clusterMaxEnd = spans[order[i]].end;
    while (j + 1 < order.length && spans[order[j + 1]].start <= clusterMaxEnd) {
      j++;
      clusterMaxEnd = Math.max(clusterMaxEnd, spans[order[j]].end);
    }
    const laneEnds: number[] = [];
    const assigned: Array<{ idx: number; lane: number }> = [];
    for (let k = i; k <= j; k++) {
      const idx = order[k];
      let lane = laneEnds.findIndex((end) => end < spans[idx].start);
      if (lane === -1) {
        lane = laneEnds.length;
        laneEnds.push(spans[idx].end);
      } else {
        laneEnds[lane] = spans[idx].end;
      }
      assigned.push({ idx, lane });
    }
    const count = laneEnds.length;
    for (const a of assigned) {
      result[a.idx] = {
        lane: a.lane,
        laneCount: count,
        startSection: spans[a.idx].start,
        endSection: spans[a.idx].end,
      };
    }
    i = j + 1;
  }
  return result;
}

// ───────────────────────── 倒计时 ─────────────────────────

export type CoursePhase = 'UPCOMING' | 'ONGOING' | 'FINISHED';

export interface CourseCountdown {
  phase: CoursePhase;
  remainingMinutes: number;
  text: string;
}

export function hhmmToMinute(hhmm: string): number | null {
  const m = /^(\d{1,2}):(\d{2})$/.exec(hhmm.trim());
  if (!m) return null;
  const h = Number(m[1]);
  const min = Number(m[2]);
  if (h > 23 || min > 59) return null;
  return h * 60 + min;
}

function ceilMinutes(seconds: number): number {
  return Math.max(1, Math.ceil(seconds / 60));
}

export function countdownStatus(startMinute: number, endMinute: number, nowSeconds: number): CourseCountdown {
  const nowMinute = nowSeconds / 60;
  if (nowMinute < startMinute) {
    const mins = Math.max(1, Math.ceil(startMinute - nowMinute));
    return { phase: 'UPCOMING', remainingMinutes: mins, text: `还有 ${mins} 分钟上课` };
  }
  if (nowMinute < endMinute) {
    const mins = ceilMinutes(endMinute * 60 - nowSeconds);
    return { phase: 'ONGOING', remainingMinutes: mins, text: `正在上课 · 还有 ${mins} 分钟下课` };
  }
  return { phase: 'FINISHED', remainingMinutes: 0, text: '已下课' };
}

export function durationText(totalMinutes: number): string {
  const m = Math.max(0, Math.round(totalMinutes));
  if (m < 60) return `${m} 分钟`;
  const h = Math.floor(m / 60);
  const rest = m % 60;
  return rest === 0 ? `${h} 小时` : `${h} 小时 ${rest} 分钟`;
}

// ───────────────────────── 日期工具（本地时区，yyyy-MM-dd） ─────────────────────────

export function pad2(n: number): string {
  return n < 10 ? `0${n}` : String(n);
}

export function fmtDate(d: Date): string {
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`;
}

export function parseDate(text: string): Date | null {
  const m = /^(\d{4})-(\d{1,2})-(\d{1,2})$/.exec(text.trim());
  if (!m) return null;
  const y = Number(m[1]);
  const mo = Number(m[2]);
  const d = Number(m[3]);
  const dt = new Date(y, mo - 1, d);
  if (dt.getFullYear() !== y || dt.getMonth() !== mo - 1 || dt.getDate() !== d) return null;
  return dt;
}

export function addDays(d: Date, days: number): Date {
  const c = new Date(d.getFullYear(), d.getMonth(), d.getDate());
  c.setDate(c.getDate() + days);
  return c;
}

export function startOfWeekMonday(d: Date): Date {
  const dow = d.getDay(); // 0=Sun..6=Sat
  const diff = dow === 0 ? -6 : 1 - dow;
  return addDays(d, diff);
}

/** 第 1 周周一 → 今天是第几周（1..40 之外返回 null） */
export function weekOfSemester(start: Date | null, today: Date): number | null {
  if (!start) return null;
  const a = new Date(start.getFullYear(), start.getMonth(), start.getDate()).getTime();
  const b = new Date(today.getFullYear(), today.getMonth(), today.getDate()).getTime();
  const days = Math.floor((b - a) / 86400000);
  const w = Math.floor(days / 7) + 1;
  return w >= 1 && w <= 40 ? w : null;
}

export function weekdayOf(d: Date): number {
  const dow = d.getDay();
  return dow === 0 ? 7 : dow; // 1..7 周一..周日
}

export function fmtDateTime(ms: number): string {
  const d = new Date(ms);
  return `${d.getMonth() + 1}月${d.getDate()}日 ${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}

export function fmtTime(ms: number): string {
  const d = new Date(ms);
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())} ${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}

export function fmtDuration(seconds: number): string {
  const s = Math.max(0, Math.floor(seconds));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const sec = s % 60;
  if (h > 0) return `${h} 小时 ${pad2(m)} 分 ${pad2(sec)} 秒`;
  return `${pad2(m)} 分 ${pad2(sec)} 秒`;
}

export function fmtMoney(v: number, digits = 2): string {
  return v.toFixed(digits);
}

export const WEEKDAY_NAMES = ['周一', '周二', '周三', '周四', '周五', '周六', '周日'];
