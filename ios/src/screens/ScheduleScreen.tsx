import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  Course,
  EduAuthException,
  EduMeta,
  MANUAL_PREFIX,
  ScheduleEdits,
  Term,
  TimetableData,
  TodoItem,
  TODO_MAX_TEXT,
  activeOn,
  addTodo,
  deleteCourse,
  effectiveCourses,
  manualKey,
  maxWeek,
  removeTodo,
  saveCourseEdit,
  termKey,
  termLabel,
  toggleTodo,
  todosForDate,
} from '../data/edu';
import {
  DEFAULT_PERIOD_TIMES,
  MAX_PERIODS,
  MIN_PERIODS,
  PeriodTime,
  WEEKDAY_NAMES,
  countdownStatus,
  fmtDate,
  hhmmToMinute,
  parseDate,
  parseSections,
  parseWeeks,
  periodRange,
  placeLanes,
  validatePeriodTimes,
  weekdayOf,
  weekOfSemester,
  pad2,
} from '../core/time';
import { eduRepo } from '../app/repos';
import { maskAccount } from '../core/util';

type Notice = { text: string; kind: 'ok' | 'err' | 'info' | 'warn' };

function toBlobUrl(bytes: Uint8Array): string {
  const copy = new Uint8Array(bytes.length);
  copy.set(bytes);
  return URL.createObjectURL(new Blob([copy], { type: 'image/png' }));
}

/** 按当前日期推算本学期（与安卓 defaultTerm 一致）：8-12 月属本学年第 1 学期，
 *  1 月仍属上一学年第 1 学期，2-7 月属上一学年第 2 学期。 */
function currentTermKey(): string {
  const today = new Date();
  const m = today.getMonth() + 1;
  const y = today.getFullYear();
  if (m >= 8) return `${y}_3`;
  if (m === 1) return `${y - 1}_3`;
  return `${y - 1}_12`;
}

function buildTerms(entryYear?: number): Term[] {
  const today = new Date();
  const ay = today.getMonth() + 1 >= 8 ? today.getFullYear() : today.getFullYear() - 1;
  const top = Math.max(ay, entryYear ?? 0);
  const bottom = Math.max(entryYear ?? ay - 5, 1999);
  const list: Term[] = [];
  for (let y = top; y >= bottom; y--) {
    list.push({ xnm: String(y), xqm: '3', label: termLabel(String(y), '3') });
    list.push({ xnm: String(y), xqm: '12', label: termLabel(String(y), '12') });
    list.push({ xnm: String(y), xqm: '16', label: termLabel(String(y), '16') });
  }
  return list;
}

function shortTermName(xqm: string): string {
  if (xqm === '3') return '第1学期';
  if (xqm === '12') return '第2学期';
  if (xqm === '16') return '第3学期';
  return `第${xqm}学期`;
}

function weeksText(weeks: number[]): string {
  if (!weeks.length) return '';
  const sorted = [...weeks].sort((a, b) => a - b);
  const parts: string[] = [];
  let s = sorted[0];
  let prev = sorted[0];
  for (let i = 1; i <= sorted.length; i++) {
    const w = sorted[i];
    if (w === prev + 1) {
      prev = w;
      continue;
    }
    parts.push(s === prev ? `${s}` : `${s}-${prev}`);
    s = w;
    prev = w;
  }
  return `${parts.join(',')}周`;
}

function sectionsText(sections: number[]): string {
  if (!sections.length) return '';
  const sorted = [...sections].sort((a, b) => a - b);
  return sorted.length === 1 ? `第${sorted[0]}节` : `第${sorted[0]}-${sorted[sorted.length - 1]}节`;
}

/** 与安卓 COURSE_PALETTE 完全一致的 8 组配色（按课名 hashCode 取）。 */
const COURSE_PALETTE: Array<[string, string]> = [
  ['#DCE7FF', '#1F3C88'],
  ['#DDF2E4', '#1E5631'],
  ['#FFE8D6', '#7A3E00'],
  ['#F3E1FF', '#4A2367'],
  ['#FFE3E8', '#7A1F33'],
  ['#D9F1F5', '#0E4C5C'],
  ['#E8E5D8', '#4A4326'],
  ['#E3E7F5', '#2C3A6B'],
];

function javaHash(name: string): number {
  let h = 0;
  for (let i = 0; i < name.length; i++) {
    h = (Math.imul(31, h) + name.charCodeAt(i)) | 0;
  }
  return h & 0x7fffffff;
}

function courseColors(name: string): { bg: string; fg: string } {
  const [bg, fg] = COURSE_PALETTE[javaHash(name) % COURSE_PALETTE.length];
  return { bg, fg };
}

function newManualCourse(day: number, sections: number[], totalWeeks: number): Course {
  return {
    key: manualKey(),
    name: '',
    teacher: '',
    room: '',
    campus: '',
    building: '',
    day,
    sections,
    weeks: Array.from({ length: totalWeeks }, (_, i) => i + 1),
    weekText: '',
    sectionText: '',
    credits: '',
    hours: '',
    teachingClass: '',
  };
}

/** 课表页：登录、同步、今日课表/总课表、课程详情与编辑、作息时间、第 1 周周一校准、今日计划。 */
export function ScheduleScreen() {
  const [user, setUser] = useState<string | null>(null);
  const [ready, setReady] = useState(false);
  const [loginUser, setLoginUser] = useState('');
  const [loginPwd, setLoginPwd] = useState('');
  const [captcha, setCaptcha] = useState('');
  const [captchaUrl, setCaptchaUrl] = useState<string | null>(null);
  const [loginBusy, setLoginBusy] = useState(false);
  const [loginErr, setLoginErr] = useState<string | null>(null);

  const [terms, setTerms] = useState<Term[]>([]);
  const [term, setTerm] = useState<string>('');
  const [data, setData] = useState<TimetableData | null>(null);
  const [meta, setMeta] = useState<EduMeta>({});
  const [edits, setEdits] = useState<ScheduleEdits>({ hidden: [], overrides: [], manual: [] });
  const [periodTimes, setPeriodTimes] = useState<PeriodTime[]>(DEFAULT_PERIOD_TIMES);
  const [todos, setTodos] = useState<TodoItem[]>([]);

  const [view, setView] = useState<'today' | 'week'>('today');
  const [week, setWeek] = useState(1);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<Notice | null>(null);
  const [editor, setEditor] = useState<{ course: Course; isNew: boolean } | null>(null);
  const [detail, setDetail] = useState<Course | null>(null);
  const [periodOpen, setPeriodOpen] = useState(false);
  const [startOpen, setStartOpen] = useState(false);
  const [confirmLogout, setConfirmLogout] = useState(false);
  const [menuOpen, setMenuOpen] = useState(false);
  const [termOpen, setTermOpen] = useState(false);
  const [weekPick, setWeekPick] = useState(false);
  const [todoInput, setTodoInput] = useState('');
  const [nowSec, setNowSec] = useState(() => Math.floor(Date.now() / 1000));
  const noticeTimer = useRef<number | null>(null);
  // 课表请求序号：清理/切换学期/退出时递增，旧请求的结果一律丢弃，避免并发刷新或串学期
  const opSeq = useRef(0);
  const busyRef = useRef(false);
  const today = useMemo(() => new Date(), [Math.floor(nowSec / 60)]);

  const flash = useCallback((text: string, kind: Notice['kind'] = 'info') => {
    setNotice({ text, kind });
    if (noticeTimer.current) window.clearTimeout(noticeTimer.current);
    noticeTimer.current = window.setTimeout(() => setNotice(null), 4500);
  }, []);

  // 每秒刷新一次，用于今日课表倒计时
  useEffect(() => {
    const t = window.setInterval(() => setNowSec(Math.floor(Date.now() / 1000)), 1000);
    return () => window.clearInterval(t);
  }, []);

  // 首次进入：恢复上次账号
  useEffect(() => {
    let alive = true;
    (async () => {
      const u = await eduRepo.activeUser();
      if (!alive) return;
      if (u) setUser(u);
      setReady(true);
    })();
    return () => {
      alive = false;
    };
  }, []);

  const loadTerm = useCallback(
    async (u: string, key: string, silent = false) => {
      const [xnm, xqm] = key.split('_');
      if (!xnm || !xqm) return;
      const seq = ++opSeq.current;
      const m = eduRepo.meta(u);
      const e = eduRepo.edits(u, xnm, xqm);
      const pt = eduRepo.periodTimes(u) ?? DEFAULT_PERIOD_TIMES;
      const cached = eduRepo.cached(u, xnm, xqm);
      setMeta(m);
      setEdits(e);
      setPeriodTimes(pt);
      setTodos(eduRepo.todos(u));
      setData(cached);
      setWeek(1);
      setDetail(null);

      const applyWeek = (mm: EduMeta) => {
        const startDay = mm.semesterStartByTerm?.[key];
        const start = typeof startDay === 'number' ? new Date(startDay * 86400000) : null;
        const w = weekOfSemester(start, new Date());
        if (w !== null) setWeek(w);
      };
      applyWeek(m);

      if (cached || silent) {
        busyRef.current = false;
        setBusy(false);
        return;
      }
      busyRef.current = true;
      setBusy(true);
      try {
        const d = await eduRepo.fetchAndCache(u, xnm, xqm);
        if (seq !== opSeq.current) return;
        const m2 = eduRepo.meta(u);
        setData(d);
        setMeta(m2);
        applyWeek(m2);
        flash('课表已同步', 'ok');
      } catch (err) {
        if (seq !== opSeq.current) return;
        if (err instanceof EduAuthException) {
          setLoginErr(err.message || '登录已过期，请重新登录');
          setUser(null);
        } else {
          flash(err instanceof Error ? err.message : '同步课表失败', 'err');
        }
      } finally {
        if (seq === opSeq.current) {
          busyRef.current = false;
          setBusy(false);
        }
      }
    },
    [flash],
  );

  // 账号或学期变化时加载
  useEffect(() => {
    if (!user) return;
    const m = eduRepo.meta(user);
    const list = buildTerms(m.entryYear);
    setTerms(list);
    const current = currentTermKey();
    const preferred = m.lastTermKey && list.some((t) => termKey(t) === m.lastTermKey)
      ? m.lastTermKey
      : (list.some((t) => termKey(t) === current) ? current : termKey(list[0]));
    setTerm((prev) => (prev && list.some((t) => termKey(t) === prev) ? prev : preferred));
  }, [user]);

  useEffect(() => {
    if (!user || !term) return;
    void loadTerm(user, term);
  }, [user, term, loadTerm]);

  const rawCourses = useMemo(() => (data ? effectiveCourses(data.courses, edits) : []), [data, edits]);
  const rawKeys = useMemo(() => new Set((data?.courses ?? []).map((c) => c.key)), [data]);
  const active = useMemo(() => activeOn(rawCourses, week, null), [rawCourses, week]);
  const currentWeekNumber = useMemo(() => {
    const sd = meta.semesterStartByTerm?.[term];
    return typeof sd === 'number' ? weekOfSemester(new Date(sd * 86400000), new Date()) : null;
  }, [meta, term]);
  const semesterStart = useMemo(() => {
    const sd = meta.semesterStartByTerm?.[term];
    return typeof sd === 'number' ? new Date(sd * 86400000) : null;
  }, [meta, term]);
  const totalWeeks = useMemo(() => Math.max(maxWeek(rawCourses), currentWeekNumber ?? 0, 20), [rawCourses, currentWeekNumber]);

  const showWeekend = useMemo(() => active.some((c) => c.day >= 6), [active]);
  const days = showWeekend ? [1, 2, 3, 4, 5, 6, 7] : [1, 2, 3, 4, 5];
  const sectionsCount = useMemo(() => {
    const maxSec = active.reduce((m, c) => Math.max(m, ...c.sections), 0);
    return Math.min(16, Math.max(periodTimes.length, maxSec));
  }, [active, periodTimes]);

  const todayCourses = useMemo(() => {
    if (currentWeekNumber === null) return [];
    return activeOn(rawCourses, currentWeekNumber, weekdayOf(today));
  }, [rawCourses, currentWeekNumber, today]);

  const nowSeconds = nowSec;
  const countdownOf = useCallback(
    (c: Course) => {
      const secs = c.sections;
      const start = hhmmToMinute(periodTimes[Math.min(...secs) - 1]?.start ?? '');
      const end = hhmmToMinute(periodTimes[Math.max(...secs) - 1]?.end ?? '');
      if (start == null || end == null) return null;
      return countdownStatus(start, end, nowSeconds);
    },
    [periodTimes, nowSeconds],
  );

  const doRefresh = useCallback(async () => {
    if (!user || !term || busyRef.current) return;
    const [xnm, xqm] = term.split('_');
    const seq = ++opSeq.current;
    busyRef.current = true;
    setBusy(true);
    try {
      const d = await eduRepo.fetchAndCache(user, xnm, xqm);
      if (seq !== opSeq.current) return;
      setData(d);
      const m = eduRepo.meta(user);
      setMeta(m);
      flash('课表已刷新', 'ok');
    } catch (err) {
      if (seq !== opSeq.current) return;
      if (err instanceof EduAuthException) {
        setLoginErr(err.message || '登录已过期，请重新登录');
        setUser(null);
      } else {
        flash(err instanceof Error ? err.message : '刷新失败，请稍后重试', 'err');
      }
    } finally {
      if (seq === opSeq.current) {
        busyRef.current = false;
        setBusy(false);
      }
    }
  }, [user, term, flash]);

  // ───────── 登录 ─────────
  const loadCaptcha = useCallback(async () => {
    const img = await eduRepo.fetchCaptcha();
    if (img) {
      setCaptchaUrl((old) => {
        if (old) URL.revokeObjectURL(old);
        return toBlobUrl(img);
      });
    }
  }, []);

  const doLogin = async () => {
    if (loginBusy) return;
    setLoginErr(null);
    if (!loginUser.trim() || !loginPwd) {
      setLoginErr('请输入学号和密码');
      return;
    }
    setLoginBusy(true);
    try {
      const res = await eduRepo.login(loginUser, loginPwd, captchaUrl ? captcha : undefined);
      if (res.kind === 'success') {
        setLoginPwd('');
        setCaptcha('');
        setCaptchaUrl(null);
        setUser(loginUser.trim());
        setLoginErr(null);
      } else if (res.kind === 'captcha') {
        setLoginErr('请输入图形验证码');
        if (res.image) {
          setCaptchaUrl((old) => {
            if (old) URL.revokeObjectURL(old);
            return toBlobUrl(res.image as Uint8Array);
          });
        } else {
          await loadCaptcha();
        }
      } else {
        setLoginErr(res.message || '登录失败');
        if (res.captchaRequired || res.image) {
          if (res.image) {
            setCaptchaUrl((old) => {
              if (old) URL.revokeObjectURL(old);
              return toBlobUrl(res.image as Uint8Array);
            });
          } else {
            await loadCaptcha();
          }
        }
      }
    } catch (err) {
      setLoginErr(err instanceof Error ? err.message : '网络异常，请稍后重试');
    } finally {
      setLoginBusy(false);
    }
  };

  const logout = async () => {
    if (!user) return;
    const u = user;
    opSeq.current += 1;
    busyRef.current = false;
    setBusy(false);
    setUser(null);
    setData(null);
    setTerms([]);
    setTerm('');
    setDetail(null);
    setConfirmLogout(false);
    await eduRepo.logout(u);
    setLoginUser('');
    flash('已退出教务登录', 'ok');
  };

  // ───────── 课程编辑 ─────────
  const openAddCourse = (day?: number, startSection?: number) => {
    const d = day ?? weekdayOf(new Date());
    const s = startSection ?? 1;
    setEditor({ isNew: true, course: newManualCourse(d, [s, Math.min(16, s + 1)], totalWeeks) });
  };

  const saveEditor = async (course: Course, isNew: boolean) => {
    if (!user || !term) return;
    const [xnm, xqm] = term.split('_');
    const next = saveCourseEdit(rawKeys, edits, course);
    eduRepo.saveEdits(user, xnm, xqm, next);
    setEdits(next);
    setEditor(null);
    flash(isNew ? '已添加课程' : '已保存修改', 'ok');
  };

  const removeCourse = async (course: Course) => {
    if (!user || !term) return;
    const [xnm, xqm] = term.split('_');
    const next = deleteCourse(rawKeys, edits, course);
    eduRepo.saveEdits(user, xnm, xqm, next);
    setEdits(next);
    setEditor(null);
    setDetail(null);
    flash('已删除课程', 'ok');
  };

  // ───────── 待办 ─────────
  const saveTodos = (next: TodoItem[]) => {
    if (!user) return;
    eduRepo.saveTodos(user, next);
    setTodos(next);
  };
  const todayStr = fmtDate(today);
  const todayTodos = todosForDate(todos, todayStr);

  // ───────── 作息 / 开学日期 ─────────
  const savePeriodTimes = (times: PeriodTime[]) => {
    if (!user) return;
    const err = validatePeriodTimes(times);
    if (err) {
      flash(err, 'err');
      return;
    }
    eduRepo.savePeriodTimes(user, times);
    setPeriodTimes(times);
    setPeriodOpen(false);
    flash('作息时间已保存', 'ok');
  };

  const saveSemesterStart = (d: Date) => {
    if (!user || !term) return;
    const m: EduMeta = {
      ...meta,
      semesterStartByTerm: { ...(meta.semesterStartByTerm ?? {}), [term]: Math.floor(d.getTime() / 86400000) },
    };
    eduRepo.saveMeta(user, m);
    setMeta(m);
    const w = weekOfSemester(d, new Date());
    if (w !== null) setWeek(w);
    setStartOpen(false);
    flash('开学日期已保存', 'ok');
  };

  // ───────── 渲染 ─────────
  if (!ready) {
    return (
      <div className="tab-page">
        <div className="empty-tip">
          <span className="spinner" /> 正在读取课表…
        </div>
      </div>
    );
  }

  if (!user) {
    return (
      <div className="tab-page">
        <div className="page-head">
          <div>
            <h1>课表</h1>
            <div className="sub">登录教务系统同步课表</div>
          </div>
        </div>
        {notice && <div className={`banner ${notice.kind === 'err' ? 'err' : notice.kind === 'ok' ? 'ok' : 'info'}`}>{notice.text}</div>}
        <div className="card">
          <div className="login-hero" style={{ paddingTop: 4 }}>
            <h2 style={{ fontSize: 18 }}>教务登录</h2>
            <p>使用本人教务账号登录；凭据加密保存在本机。</p>
          </div>
          {loginErr && <div className="banner err">{loginErr}</div>}
          <label>学号</label>
          <input
            value={loginUser}
            onChange={(e) => setLoginUser(e.target.value)}
            placeholder="请输入学号"
            inputMode="text"
            autoCapitalize="off"
            autoCorrect="off"
          />
          <label>密码</label>
          <input type="password" value={loginPwd} onChange={(e) => setLoginPwd(e.target.value)} placeholder="请输入教务密码" />
          {captchaUrl && (
            <>
              <label>图形验证码</label>
              <div className="row">
                <div className="grow">
                  <input value={captcha} onChange={(e) => setCaptcha(e.target.value)} placeholder="请输入验证码" autoCapitalize="off" />
                </div>
                <img
                  src={captchaUrl}
                  alt="验证码"
                  style={{ height: 44, borderRadius: 10, border: '1px solid var(--line)' }}
                  onClick={() => void loadCaptcha()}
                />
              </div>
              <div className="muted" style={{ marginTop: 4 }}>
                看不清？点击图片或 <button className="btn small ghost" onClick={() => void loadCaptcha()}>换一张</button>
              </div>
            </>
          )}
          <div style={{ marginTop: 14 }}>
            <button className="btn" disabled={loginBusy} onClick={() => void doLogin()}>
              {loginBusy ? '登录中…' : '登录并同步课表'}
            </button>
          </div>
        </div>
        <div className="card flat">
          <div className="muted">
            登录流程：获取公钥 → RSA 加密密码 → 提交登录；若教务要求验证码，会在此处显示。课表会缓存到本机，可离线查看。
          </div>
        </div>
      </div>
    );
  }

  const termObj = terms.find((t) => termKey(t) === term);
  const termShort = termObj ? `${termObj.xnm}-${Number(termObj.xnm) + 1} ${shortTermName(termObj.xqm)}` : '选择学期';
  const syncedAt = data ? new Date(data.fetchedAt) : null;
  const subtitle = syncedAt
    ? `已同步 ${pad2(syncedAt.getMonth() + 1)}-${pad2(syncedAt.getDate())} ${pad2(syncedAt.getHours())}:${pad2(syncedAt.getMinutes())}`
    : '尚未同步';

  // 提示条（与安卓 HintBanner 逻辑一致）
  let hint: { text: string; kind: 'warn' | 'info'; action: () => void } | null = null;
  if (!semesterStart) {
    hint = {
      text: '尚未设置第 1 周周一，周次和“本周”可能不准。点击设置 ›',
      kind: 'warn',
      action: () => setStartOpen(true),
    };
  } else if (currentWeekNumber === null) {
    hint = {
      text: '当前日期不在本学期周次范围内，点击重新设置第 1 周周一 ›',
      kind: 'warn',
      action: () => setStartOpen(true),
    };
  } else if (view === 'week' && currentWeekNumber !== week) {
    hint = {
      text: `当前为第 ${currentWeekNumber} 周，点击回到本周 ›`,
      kind: 'info',
      action: () => setWeek(currentWeekNumber),
    };
  }

  const calibrateLabel = semesterStart ? '重新校准第 1 周周一' : '校准第 1 周周一';
  const todayWeekday = weekdayOf(today);
  const todaySubtitle =
    currentWeekNumber === null && !semesterStart
      ? '尚未校准第 1 周周一，无法确定当前周次'
      : currentWeekNumber === null
        ? '当前日期不在本学期周次范围内'
        : todayCourses.length === 0
          ? `第${currentWeekNumber}周 · 今天没有课，好好休息一下～`
          : `第${currentWeekNumber}周 · 今天共 ${todayCourses.length} 节课`;

  return (
    <div className="tab-page">
      <div className="page-head">
        <div className="grow">
          <h1>课表</h1>
          <div className="sub">{subtitle}</div>
        </div>
        <div className="head-actions">
          <button className="icon-btn" aria-label="添加课程" onClick={() => openAddCourse()}>
            ＋
          </button>
          <button className="icon-btn" aria-label="刷新课表" disabled={busy} onClick={() => void doRefresh()}>
            {busy ? <span className="spinner" /> : '⟳'}
          </button>
          <div className="menu-wrap">
            <button className="icon-btn" aria-label="更多" onClick={() => setMenuOpen((v) => !v)}>
              ⋯
            </button>
            {menuOpen && (
              <>
                <div className="dropdown-mask" onClick={() => setMenuOpen(false)} />
                <div className="dropdown-menu" role="menu">
                  <button
                    onClick={() => {
                      setMenuOpen(false);
                      openAddCourse();
                    }}
                  >
                    添加课程
                  </button>
                  <button
                    onClick={() => {
                      setMenuOpen(false);
                      setPeriodOpen(true);
                    }}
                  >
                    调整作息时间
                  </button>
                  <button
                    onClick={() => {
                      setMenuOpen(false);
                      setStartOpen(true);
                    }}
                  >
                    设置第 1 周周一
                  </button>
                  <button
                    onClick={() => {
                      setMenuOpen(false);
                      void doRefresh();
                    }}
                  >
                    刷新课表
                  </button>
                  <button
                    className="danger"
                    onClick={() => {
                      setMenuOpen(false);
                      setConfirmLogout(true);
                    }}
                  >
                    退出登录
                  </button>
                </div>
              </>
            )}
          </div>
        </div>
      </div>

      {notice && <div className={`banner ${notice.kind === 'err' ? 'err' : notice.kind === 'ok' ? 'ok' : notice.kind === 'warn' ? '' : 'info'}`}>{notice.text}</div>}

      {/* 学期 / 视图切换 */}
      <div className="row term-row">
        <div className="menu-wrap grow">
          <button className="term-btn" aria-label="选择学期" onClick={() => setTermOpen((v) => !v)}>
            <span className="ellipsis">{termShort}</span>
            <span className="caret">▾</span>
          </button>
          {termOpen && (
            <>
              <div className="dropdown-mask" onClick={() => setTermOpen(false)} />
              <div className="dropdown-menu left term-menu" role="listbox">
                {terms.map((t) => (
                  <button
                    key={termKey(t)}
                    className={termKey(t) === term ? 'on' : ''}
                    onClick={() => {
                      setTermOpen(false);
                      setTerm(termKey(t));
                    }}
                  >
                    {termKey(t) === term ? `✓ ${t.label}` : t.label}
                  </button>
                ))}
              </div>
            </>
          )}
        </div>
        <div className="seg view-seg">
          <button className={view === 'today' ? 'on' : ''} onClick={() => setView('today')}>
            今日课表
          </button>
          <button className={view === 'week' ? 'on' : ''} onClick={() => setView('week')}>
            总课表
          </button>
        </div>
      </div>

      {/* 周次切换（仅总课表显示） */}
      {view === 'week' && (
        <div className="row week-row">
          <div className="week-pill">
            <button aria-label="上一周" disabled={week <= 1} onClick={() => setWeek((w) => Math.max(1, w - 1))}>
              ‹
            </button>
            <div className="menu-wrap">
              <button className="week-num" onClick={() => setWeekPick((v) => !v)}>
                第{week}周
              </button>
              {weekPick && (
                <>
                  <div className="dropdown-mask" onClick={() => setWeekPick(false)} />
                  <div className="dropdown-menu week-menu" role="listbox">
                    {Array.from({ length: totalWeeks }, (_, i) => i + 1).map((w) => (
                      <button
                        key={w}
                        className={w === currentWeekNumber ? 'on' : ''}
                        onClick={() => {
                          setWeekPick(false);
                          setWeek(w);
                        }}
                      >
                        {w === currentWeekNumber ? `第${w}周（本周）` : `第${w}周`}
                      </button>
                    ))}
                  </div>
                </>
              )}
            </div>
            <button aria-label="下一周" disabled={week >= totalWeeks} onClick={() => setWeek((w) => Math.min(totalWeeks, w + 1))}>
              ›
            </button>
          </div>
        </div>
      )}

      {/* 提示条 */}
      {hint && (
        <button className={`hint-banner ${hint.kind}`} onClick={hint.action}>
          {hint.text}
        </button>
      )}

      {/* 主内容 */}
      {!data && busy && (
        <div className="card">
          <div className="empty-tip">
            <span className="spinner" /> 正在加载课表…
          </div>
        </div>
      )}

      {!data && !busy && (
        <div className="card">
          <div className="empty-tip">暂无课表数据</div>
          <div className="row" style={{ marginTop: 10 }}>
            <button className="btn grow" onClick={() => void doRefresh()}>
              重新加载
            </button>
            <button className="btn plain grow" onClick={() => openAddCourse()}>
              手动添加课程
            </button>
          </div>
        </div>
      )}

      {data && rawCourses.length === 0 && (
        <div className="card">
          <div className="empty-tip">该学期暂无课程数据（可能尚未排课或学期选择有误）</div>
          <div className="row" style={{ marginTop: 10 }}>
            <button className="btn grow" disabled={busy} onClick={() => void doRefresh()}>
              重新加载
            </button>
            <button className="btn plain grow" onClick={() => openAddCourse()}>
              手动添加课程
            </button>
          </div>
        </div>
      )}

      {data && rawCourses.length > 0 && view === 'week' && (
        <WeekGrid
          days={days}
          active={active}
          periodTimes={periodTimes}
          sections={sectionsCount}
          currentWeekNumber={currentWeekNumber}
          week={week}
          semesterStart={semesterStart}
          todayWeekday={todayWeekday}
          onEmpty={(d, s) => openAddCourse(d, s)}
          onCourse={(c) => setDetail(c)}
        />
      )}

      {data && rawCourses.length > 0 && view === 'today' && (
        <TodayAgenda
          today={today}
          todayWeekday={todayWeekday}
          week={currentWeekNumber}
          subtitle={todaySubtitle}
          courses={todayCourses}
          periodTimes={periodTimes}
          countdownOf={countdownOf}
          onCalibrate={() => setStartOpen(true)}
          calibrateLabel={calibrateLabel}
          onCourse={(c) => setDetail(c)}
          todos={todayTodos}
          todoInput={todoInput}
          setTodoInput={setTodoInput}
          onAddTodo={(text) => saveTodos(addTodo(todos, text, todayStr))}
          onToggleTodo={(id) => saveTodos(toggleTodo(todos, id))}
          onRemoveTodo={(id) => saveTodos(removeTodo(todos, id))}
        />
      )}

      {/* 课程详情 */}
      {detail && (
        <CourseDetailSheet
          course={detail}
          periodTimes={periodTimes}
          onClose={() => setDetail(null)}
          onEdit={() => {
            const c = detail;
            setDetail(null);
            setEditor({ course: c, isNew: false });
          }}
          onDelete={() => void removeCourse(detail)}
        />
      )}

      {editor && (
        <CourseEditor
          course={editor.course}
          isNew={editor.isNew}
          periodTimes={periodTimes}
          totalWeeks={totalWeeks}
          onCancel={() => setEditor(null)}
          onSave={(c) => void saveEditor(c, editor.isNew)}
        />
      )}

      {periodOpen && <PeriodTimesSheet periodTimes={periodTimes} onClose={() => setPeriodOpen(false)} onSave={savePeriodTimes} />}

      {startOpen && (
        <SemesterStartDialog
          initial={semesterStart}
          onClose={() => setStartOpen(false)}
          onSave={saveSemesterStart}
        />
      )}

      {confirmLogout && (
        <div className="dialog-mask" onClick={() => setConfirmLogout(false)}>
          <div className="dialog" onClick={(e) => e.stopPropagation()}>
            <h3>退出登录</h3>
            <p className="muted" style={{ margin: '0 0 14px', lineHeight: 1.6 }}>
              退出后将清除本机保存的该账号课表缓存和登录凭据，确定退出？
            </p>
            <div className="actions">
              <button className="btn plain" onClick={() => setConfirmLogout(false)}>
                取消
              </button>
              <button className="btn danger" onClick={() => void logout()}>
                退出登录
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

// ───────────────────────── 总课表 ─────────────────────────

function WeekGrid(props: {
  days: number[];
  active: Course[];
  periodTimes: PeriodTime[];
  sections: number;
  currentWeekNumber: number | null;
  week: number;
  semesterStart: Date | null;
  todayWeekday: number;
  onEmpty: (day: number, section: number) => void;
  onCourse: (c: Course) => void;
}) {
  const { days, active, periodTimes, sections, currentWeekNumber, week, semesterStart, todayWeekday } = props;
  const cellH = 58;
  const totalH = sections * cellH;

  return (
    <div className="card wk-card">
      <div className="wk2-head">
        <div className="wk2-corner" />
        {days.map((d) => {
          const isToday = currentWeekNumber === week && todayWeekday === d;
          const cellDate = semesterStart ? new Date(semesterStart.getTime() + ((week - 1) * 7 + (d - 1)) * 86400000) : null;
          return (
            <div key={d} className={`wk2-hcell ${isToday ? 'today' : ''}`}>
              <div className="d">{WEEKDAY_NAMES[d - 1]}</div>
              {cellDate && (
                <div className="dt">
                  {cellDate.getMonth() + 1}/{cellDate.getDate()}
                </div>
              )}
            </div>
          );
        })}
      </div>
      <div className="wk2-body" style={{ height: totalH }}>
        <div className="wk2-periods" style={{ width: 34 }}>
          {Array.from({ length: sections }, (_, i) => {
            const t = periodTimes[i];
            return (
              <div key={i} className="wk2-pcell" style={{ height: cellH }}>
                <span className="n">{i + 1}</span>
                {t && (
                  <>
                    <span className="t">{t.start}</span>
                    <span className="t">{t.end}</span>
                  </>
                )}
              </div>
            );
          })}
        </div>
        {days.map((d) => {
          const dayCourses = active.filter((c) => c.day === d);
          const lanes = placeLanes(
            dayCourses.map((c) => ({ start: Math.min(...c.sections), end: Math.max(...c.sections) })),
          );
          const laneCount = Math.max(1, ...lanes.map((l) => l.lane + 1));
          return (
            <div
              key={d}
              className="wk2-col"
              style={{ height: totalH }}
              onClick={(e) => {
                const rect = e.currentTarget.getBoundingClientRect();
                const sec = Math.min(sections, Math.max(1, Math.floor((e.clientY - rect.top) / cellH) + 1));
                props.onEmpty(d, sec);
              }}
            >
              {Array.from({ length: sections }, (_, i) => (
                <div key={i} className="wk2-empty" style={{ top: i * cellH, height: cellH }} />
              ))}
              {dayCourses.map((c, i) => {
                const s = Math.min(...c.sections);
                const e2 = Math.max(...c.sections);
                const lane = lanes[i]?.lane ?? 0;
                const colors = courseColors(c.name);
                return (
                  <button
                    key={c.key}
                    className="wk2-course"
                    style={{
                      top: (s - 1) * cellH + 1,
                      height: (e2 - s + 1) * cellH - 2,
                      left: `calc(${(lane * 100) / laneCount}% + 1px)`,
                      width: `calc(${100 / laneCount}% - 2px)`,
                      background: colors.bg,
                      color: colors.fg,
                    }}
                    onClick={(ev) => {
                      ev.stopPropagation();
                      props.onCourse(c);
                    }}
                  >
                    <span className="nm">{c.name}</span>
                    {c.room ? <span className="rm">@{c.room}</span> : null}
                  </button>
                );
              })}
            </div>
          );
        })}
      </div>
    </div>
  );
}

// ───────────────────────── 今日课表 ─────────────────────────

function TodayAgenda(props: {
  today: Date;
  todayWeekday: number;
  week: number | null;
  subtitle: string;
  courses: Course[];
  periodTimes: PeriodTime[];
  countdownOf: (c: Course) => { phase: string; remainingMinutes: number; text: string } | null;
  onCalibrate: () => void;
  calibrateLabel: string;
  onCourse: (c: Course) => void;
  todos: TodoItem[];
  todoInput: string;
  setTodoInput: (v: string) => void;
  onAddTodo: (text: string) => void;
  onToggleTodo: (id: string) => void;
  onRemoveTodo: (id: string) => void;
}) {
  const { today, todayWeekday, week, courses, periodTimes, countdownOf } = props;
  const remaining = props.todos.filter((t) => !t.done).length;

  return (
    <div className="today-agenda">
      <div className="ta-head">
        <div className="ta-date">
          {today.getMonth() + 1}月{today.getDate()}日 {WEEKDAY_NAMES[todayWeekday - 1]}
        </div>
        <div className="ta-sub">{props.subtitle}</div>
      </div>

      {week === null && (
        <div style={{ marginTop: 10 }}>
          <button className="btn" onClick={props.onCalibrate}>
            {props.calibrateLabel}
          </button>
        </div>
      )}

      {week !== null &&
        courses.map((c) => {
          const colors = courseColors(c.name);
          const cd = countdownOf(c);
          const s = Math.min(...c.sections);
          const e = Math.max(...c.sections);
          const startTime = periodTimes[s - 1]?.start ?? null;
          const endTime = periodTimes[e - 1]?.end ?? null;
          const clock = periodRange(periodTimes, c.sections);
          const statusColor = cd?.phase === 'ONGOING' ? '#1E8E3E' : cd?.phase === 'UPCOMING' ? 'var(--blue)' : 'var(--ink2)';
          return (
            <button key={c.key} className="ta-row" onClick={() => props.onCourse(c)}>
              <div className="ta-time">
                <div className="st">{startTime ?? `第${s}节`}</div>
                {endTime && <div className="et">{endTime}</div>}
              </div>
              <div className="ta-dot">
                <span style={{ background: colors.fg }} />
              </div>
              <div className="ta-card" style={{ background: colors.bg, color: colors.fg }}>
                <div className="nm">{c.name}</div>
                <div className="tl">
                  第 {sectionsText(c.sections)} 节{clock ? ` · ${clock}` : ''}
                </div>
                {cd && (
                  <span className="cd-pill" style={{ color: statusColor, background: `${statusColor === 'var(--blue)' ? 'rgba(10,132,255,0.14)' : statusColor === 'var(--ink2)' ? 'rgba(14,27,46,0.08)' : 'rgba(30,142,62,0.14)'}` }}>
                    {cd.text}
                  </span>
                )}
                {c.room && <div className="ln">教室：{c.room}</div>}
                {c.teacher && <div className="ln">教师：{c.teacher}</div>}
                {c.weekText && <div className="wt">周次：{c.weekText}</div>}
              </div>
            </button>
          );
        })}

      {/* 今日计划 */}
      <div className="card">
        <div className="card-title">
          <span>今日计划</span>
          <span className="muted">{props.todos.length === 0 ? '暂无待办' : `还有 ${remaining} 项未完成`}</span>
        </div>
        {props.todos.length === 0 ? (
          <div className="muted" style={{ fontSize: 13 }}>
            写下今天要做的事，方便安排时间。
          </div>
        ) : (
          props.todos.map((t) => (
            <div className="todo-item" key={t.id}>
              <input type="checkbox" checked={t.done} onChange={() => props.onToggleTodo(t.id)} />
              <div className={`txt ${t.done ? 'done' : ''}`} onClick={() => props.onToggleTodo(t.id)}>
                {t.text}
              </div>
              <button className="del" aria-label="删除待办" onClick={() => props.onRemoveTodo(t.id)}>
                ×
              </button>
            </div>
          ))
        )}
        <div className="row" style={{ marginTop: 10 }}>
          <input
            className="grow"
            value={props.todoInput}
            maxLength={TODO_MAX_TEXT}
            placeholder="添加今天要做的事"
            onChange={(e) => props.setTodoInput(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter' && props.todoInput.trim()) {
                props.onAddTodo(props.todoInput);
                props.setTodoInput('');
              }
            }}
          />
          <button
            className="icon-btn"
            aria-label="添加待办"
            disabled={!props.todoInput.trim()}
            onClick={() => {
              if (props.todoInput.trim()) {
                props.onAddTodo(props.todoInput);
                props.setTodoInput('');
              }
            }}
          >
            ＋
          </button>
        </div>
      </div>
    </div>
  );
}

// ───────────────────────── 课程详情（底部弹层） ─────────────────────────

function DetailRow({ label, value }: { label: string; value: string }) {
  return (
    <div className="detail-row">
      <div className="lbl">{label}</div>
      <div className="val">{value}</div>
    </div>
  );
}

function CourseDetailSheet(props: {
  course: Course;
  periodTimes: PeriodTime[];
  onClose: () => void;
  onEdit: () => void;
  onDelete: () => void;
}) {
  const { course, periodTimes } = props;
  const clock = periodRange(periodTimes, course.sections);
  const timeText = `${WEEKDAY_NAMES[course.day - 1] || ''} 第 ${sectionsText(course.sections).replace(/^第/, '')}`;
  const timeLine = `${WEEKDAY_NAMES[course.day - 1] || ''} 第 ${Math.min(...course.sections)}${course.sections.length > 1 ? `-${Math.max(...course.sections)}` : ''} 节${clock ? `（${clock}）` : ''}`;
  const creditLine = [course.credits, course.hours].filter((x) => x.trim()).join(' / ') || '—';

  return (
    <div className="sheet-mask" onClick={props.onClose}>
      <div className="sheet" onClick={(e) => e.stopPropagation()}>
        <h3>{course.name}</h3>
        <DetailRow label="时间" value={timeLine} />
        <DetailRow label="周次" value={course.weekText || '—'} />
        <DetailRow label="教室" value={course.room || '—'} />
        <DetailRow label="校区" value={course.campus || '—'} />
        {course.building && <DetailRow label="教学楼" value={course.building} />}
        <DetailRow label="教师" value={course.teacher || '—'} />
        <DetailRow label="学分 / 学时" value={creditLine} />
        {course.teachingClass && <DetailRow label="教学班" value={course.teachingClass} />}
        <div className="row" style={{ marginTop: 14, gap: 12 }}>
          <button className="btn plain grow" onClick={props.onEdit}>
            编辑课程
          </button>
          <button className="btn danger grow" onClick={props.onDelete}>
            删除课程
          </button>
        </div>
        <div className="muted" style={{ marginTop: 10, fontSize: 12 }}>
          修改只保存在本机，刷新教务课表不会覆盖。
        </div>
        <span style={{ display: 'none' }}>{timeText}</span>
      </div>
    </div>
  );
}

// ───────────────────────── 课程编辑弹窗 ─────────────────────────

function CourseEditor(props: {
  course: Course;
  isNew: boolean;
  periodTimes: PeriodTime[];
  totalWeeks: number;
  onCancel: () => void;
  onSave: (c: Course) => void;
}) {
  const { course, periodTimes } = props;
  const [name, setName] = useState(course.name);
  const [teacher, setTeacher] = useState(course.teacher);
  const [room, setRoom] = useState(course.room);
  const [day, setDay] = useState(course.day);
  const [start, setStart] = useState(Math.min(...course.sections));
  const [end, setEnd] = useState(Math.max(...course.sections));
  const [weeksInput, setWeeksInput] = useState(weeksText(course.weeks));
  const [err, setErr] = useState<string | null>(null);
  const maxSec = Math.max(periodTimes.length, 16);

  const save = () => {
    if (!name.trim()) {
      setErr('请输入课程名称');
      return;
    }
    if (end < start) {
      setErr('结束节次不能早于开始节次');
      return;
    }
    const weeks = parseWeeks(weeksInput.replace(/周/g, '').replace(/\+/g, ','));
    if (weeks.length === 0) {
      setErr('请输入有效周次，例如 1-16周、1-16周(单)、1-16周(双)、1-8,10-16周');
      return;
    }
    const sections: number[] = [];
    for (let i = start; i <= end; i++) sections.push(i);
    props.onSave({
      ...course,
      name: name.trim(),
      teacher: teacher.trim(),
      room: room.trim(),
      day,
      sections,
      weeks,
      weekText: weeksText(weeks),
      sectionText: sectionsText(sections),
    });
  };

  return (
    <div className="dialog-mask" onClick={props.onCancel}>
      <div className="dialog" onClick={(e) => e.stopPropagation()}>
        <h3>{props.isNew ? '添加课程' : '编辑课程'}</h3>
        {err && <div className="banner err">{err}</div>}
        <label>课程名 *</label>
        <input value={name} onChange={(e) => setName(e.target.value)} placeholder="例如：高等数学" />
        <div className="row">
          <div className="grow">
            <label>星期</label>
            <select value={day} onChange={(e) => setDay(Number(e.target.value))}>
              {WEEKDAY_NAMES.map((n, i) => (
                <option key={n} value={i + 1}>
                  {n}
                </option>
              ))}
            </select>
          </div>
          <div className="grow">
            <label>开始节次</label>
            <select value={start} onChange={(e) => setStart(Number(e.target.value))}>
              {Array.from({ length: maxSec }, (_, i) => (
                <option key={i} value={i + 1}>
                  第 {i + 1} 节
                </option>
              ))}
            </select>
          </div>
          <div className="grow">
            <label>结束节次</label>
            <select value={end} onChange={(e) => setEnd(Number(e.target.value))}>
              {Array.from({ length: maxSec }, (_, i) => (
                <option key={i} value={i + 1}>
                  第 {i + 1} 节
                </option>
              ))}
            </select>
          </div>
        </div>
        <label>周次 *</label>
        <input value={weeksInput} onChange={(e) => setWeeksInput(e.target.value)} placeholder="如 1-16周、1-16周(单)、1-16周(双)、1-8,10-16周" />
        <div className="muted" style={{ fontSize: 11.5, marginTop: 4 }}>
          如 1-16周、1-16周(单)、1-16周(双)、1-8,10-16周
        </div>
        <label>教室</label>
        <input value={room} onChange={(e) => setRoom(e.target.value)} placeholder="例如：1A303（多媒体）" />
        <label>教师</label>
        <input value={teacher} onChange={(e) => setTeacher(e.target.value)} placeholder="选填" />
        <div className="muted" style={{ fontSize: 11.5, marginTop: 8, lineHeight: 1.6 }}>
          节次与教务课表一致（教务第 1 节即第 1 节）；晚自习等可添加到更后面的节次（最多 16 节），可在“更多 → 调整作息时间”里设置对应时间。
        </div>
        <div className="actions" style={{ marginTop: 14 }}>
          <button className="btn plain" onClick={props.onCancel}>
            取消
          </button>
          <button className="btn" onClick={save}>
            保存
          </button>
        </div>
      </div>
    </div>
  );
}

// ───────────────────────── 调整作息时间 ─────────────────────────

function PeriodTimesSheet(props: {
  periodTimes: PeriodTime[];
  onClose: () => void;
  onSave: (times: PeriodTime[]) => void;
}) {
  const [times, setTimes] = useState<PeriodTime[]>(
    props.periodTimes.length ? props.periodTimes.map((t) => ({ ...t })) : DEFAULT_PERIOD_TIMES.map((t) => ({ ...t })),
  );

  const update = (i: number, key: 'start' | 'end', value: string) => {
    setTimes((prev) => prev.map((t, idx) => (idx === i ? { ...t, [key]: value } : t)));
  };
  const remove = (i: number) => setTimes((prev) => prev.filter((_, idx) => idx !== i));

  return (
    <div className="sheet-mask" onClick={props.onClose}>
      <div className="sheet" onClick={(e) => e.stopPropagation()}>
        <h3>调整作息时间</h3>
        <div className="muted" style={{ fontSize: 12, lineHeight: 1.6 }}>
          每节课的开始 / 结束时间（HH:mm），只保存在本机；今日课表与总课表会按这里显示。
        </div>
        <div style={{ marginTop: 10, maxHeight: '46vh', overflowY: 'auto' }}>
          {times.map((t, i) => (
            <div className="row" key={i} style={{ marginBottom: 6 }}>
              <div style={{ width: 52, fontSize: 12, color: 'var(--ink2)' }}>第{i + 1}节</div>
              <input value={t.start} onChange={(e) => update(i, 'start', e.target.value)} placeholder="08:00" inputMode="numeric" />
              <span className="muted">–</span>
              <input value={t.end} onChange={(e) => update(i, 'end', e.target.value)} placeholder="08:45" inputMode="numeric" />
              <button className="btn small danger-ghost" onClick={() => remove(i)}>
                删
              </button>
            </div>
          ))}
        </div>
        <button
          className="btn plain"
          style={{ marginTop: 6 }}
          disabled={times.length >= MAX_PERIODS}
          onClick={() => setTimes((p) => [...p, { start: '', end: '' }])}
        >
          ＋ 添加一节（第{times.length + 1}节，可用于晚自习等）
        </button>
        <div className="row" style={{ marginTop: 12, gap: 8 }}>
          <button className="btn plain grow" onClick={() => setTimes(DEFAULT_PERIOD_TIMES.map((t) => ({ ...t })))}>
            恢复默认
          </button>
          <button className="btn plain" onClick={props.onClose}>
            取消
          </button>
          <button className="btn grow" onClick={() => props.onSave(times)}>
            保存
          </button>
        </div>
        <span style={{ display: 'none' }}>{MIN_PERIODS}</span>
      </div>
    </div>
  );
}

// ───────────────────────── 校准第 1 周周一 ─────────────────────────

function mondayOf(d: Date): Date {
  const day = d.getDay(); // 0=周日
  const diff = day === 0 ? -6 : 1 - day;
  return new Date(d.getFullYear(), d.getMonth(), d.getDate() + diff);
}

function SemesterStartDialog(props: {
  initial: Date | null;
  onClose: () => void;
  onSave: (d: Date) => void;
}) {
  const base = props.initial ?? new Date();
  const [year, setYear] = useState(base.getFullYear());
  const [month, setMonth] = useState(base.getMonth() + 1);
  const [day, setDay] = useState(base.getDate());
  const nowYear = new Date().getFullYear();
  const years = useMemo(() => {
    const list: number[] = [];
    for (let y = nowYear - 6; y <= nowYear + 3; y++) list.push(y);
    return list;
  }, [nowYear]);
  const daysInMonth = new Date(year, month, 0).getDate();
  const safeDay = Math.min(day, daysInMonth);
  const picked = new Date(year, month - 1, safeDay);
  const monday = mondayOf(picked);

  const setFromDate = (d: Date) => {
    setYear(d.getFullYear());
    setMonth(d.getMonth() + 1);
    setDay(d.getDate());
  };

  return (
    <div className="dialog-mask" onClick={props.onClose}>
      <div className="dialog" onClick={(e) => e.stopPropagation()}>
        <h3>校准课表 · 第 1 周周一</h3>
        <div className="muted" style={{ fontSize: 12, lineHeight: 1.6, marginBottom: 10 }}>
          选择本学期第 1 周的周一；保存后会自动归到当周周一。
        </div>
        <div className="row" style={{ gap: 6 }}>
          <select aria-label="年" value={year} onChange={(e) => setYear(Number(e.target.value))} style={{ flex: 1 }}>
            {years.map((y) => (
              <option key={y} value={y}>
                {y}年
              </option>
            ))}
          </select>
          <select aria-label="月" value={month} onChange={(e) => setMonth(Number(e.target.value))} style={{ flex: 1 }}>
            {Array.from({ length: 12 }, (_, i) => i + 1).map((m) => (
              <option key={m} value={m}>
                {m}月
              </option>
            ))}
          </select>
          <select aria-label="日" value={safeDay} onChange={(e) => setDay(Number(e.target.value))} style={{ flex: 1 }}>
            {Array.from({ length: daysInMonth }, (_, i) => i + 1).map((d) => (
              <option key={d} value={d}>
                {d}日
              </option>
            ))}
          </select>
        </div>
        <div style={{ marginTop: 12, fontSize: 12.5, color: 'var(--blue)', fontWeight: 600 }}>
          已选 {picked.getMonth() + 1}月{picked.getDate()}日 → 第 1 周周一为 {monday.getMonth() + 1}月{monday.getDate()}日
        </div>
        <div className="row" style={{ marginTop: 8 }}>
          <button className="btn small ghost" onClick={() => setFromDate(new Date())}>
            今天
          </button>
          <button className="btn small ghost" onClick={() => setFromDate(mondayOf(new Date()))}>
            本周一
          </button>
        </div>
        <div className="actions" style={{ marginTop: 14 }}>
          <button className="btn plain" onClick={props.onClose}>
            取消
          </button>
          <button className="btn" onClick={() => props.onSave(monday)}>
            保存
          </button>
        </div>
      </div>
    </div>
  );
}

export { weeksText, sectionsText };
