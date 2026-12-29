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

function buildTerms(entryYear?: number): Term[] {
  const nowYear = new Date().getFullYear();
  const start = Math.min(entryYear ?? nowYear - 3, nowYear - 2);
  const list: Term[] = [];
  for (let y = nowYear + 1; y >= start; y--) {
    list.push({ xnm: String(y), xqm: '3', label: termLabel(String(y), '3') });
    list.push({ xnm: String(y), xqm: '12', label: termLabel(String(y), '12') });
  }
  return list;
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

const COURSE_COLORS = 6;

/** 课表页：登录、同步、周/日视图、编辑课程、作息时间、今日课表与待办。 */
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

  const [view, setView] = useState<'week' | 'day'>('week');
  const [week, setWeek] = useState(1);
  const [day, setDay] = useState(weekdayOf(new Date()));
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<Notice | null>(null);
  const [editor, setEditor] = useState<{ course: Course; isNew: boolean } | null>(null);
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [todoInput, setTodoInput] = useState('');
  const [nowSec, setNowSec] = useState(() => Math.floor(Date.now() / 1000));
  const noticeTimer = useRef<number | null>(null);
  const today = useMemo(() => new Date(), [nowSec > 0 ? Math.floor(nowSec / 60) : 0]);

  const flash = useCallback((text: string, kind: Notice['kind'] = 'info') => {
    setNotice({ text, kind });
    if (noticeTimer.current) window.clearTimeout(noticeTimer.current);
    noticeTimer.current = window.setTimeout(() => setNotice(null), 4500);
  }, []);

  useEffect(() => {
    const t = window.setInterval(() => setNowSec(Math.floor(Date.now() / 1000)), 20000);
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
      setDay(weekdayOf(new Date()));

      const applyWeek = (mm: EduMeta) => {
        const startDay = mm.semesterStartByTerm?.[key];
        const start = typeof startDay === 'number' ? new Date(startDay * 86400000) : null;
        const w = weekOfSemester(start, new Date());
        if (w !== null) setWeek(w);
      };
      applyWeek(m);

      if (!cached && !silent) {
        setBusy(true);
        try {
          const d = await eduRepo.fetchAndCache(u, xnm, xqm);
          const m2 = eduRepo.meta(u);
          setData(d);
          setMeta(m2);
          applyWeek(m2);
          flash('课表已同步', 'ok');
        } catch (err) {
          if (err instanceof EduAuthException) {
            setLoginErr(err.message || '登录已过期，请重新登录');
            setUser(null);
          } else {
            flash(err instanceof Error ? err.message : '同步课表失败', 'err');
          }
        } finally {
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
    const preferred = m.lastTermKey && list.some((t) => termKey(t) === m.lastTermKey) ? m.lastTermKey : termKey(list[0]);
    setTerm((prev) => (prev && list.some((t) => termKey(t) === prev) ? prev : preferred));
  }, [user]);

  useEffect(() => {
    if (!user || !term) return;
    void loadTerm(user, term);
  }, [user, term, loadTerm]);

  const rawCourses = useMemo(() => (data ? effectiveCourses(data.courses, edits) : []), [data, edits]);
  const rawKeys = useMemo(() => new Set((data?.courses ?? []).map((c) => c.key)), [data]);
  const active = useMemo(() => activeOn(rawCourses, week, null), [rawCourses, week]);
  const activeDays = useMemo(() => activeOn(rawCourses, week, day), [rawCourses, week, day]);
  const currentWeekNumber = useMemo(() => {
    const sd = meta.semesterStartByTerm?.[term];
    return typeof sd === 'number' ? weekOfSemester(new Date(sd * 86400000), new Date()) : null;
  }, [meta, term]);
  const totalWeeks = useMemo(() => Math.max(maxWeek(rawCourses), currentWeekNumber ?? 0, 20), [rawCourses, currentWeekNumber]);

  const showWeekend = useMemo(() => active.some((c) => c.day >= 6), [active]);
  const days = showWeekend ? [1, 2, 3, 4, 5, 6, 7] : [1, 2, 3, 4, 5];
  const sectionsCount = useMemo(() => {
    const maxSec = active.reduce((m, c) => Math.max(m, ...c.sections), 0);
    return Math.min(16, Math.max(periodTimes.length, maxSec));
  }, [active, periodTimes]);

  const todayCourses = useMemo(() => {
    const w = currentWeekNumber ?? week;
    return activeOn(rawCourses, w, weekdayOf(today));
  }, [rawCourses, currentWeekNumber, week, today]);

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
    if (!user || !term) return;
    const [xnm, xqm] = term.split('_');
    setBusy(true);
    try {
      const d = await eduRepo.fetchAndCache(user, xnm, xqm);
      setData(d);
      const m = eduRepo.meta(user);
      setMeta(m);
      flash('课表已刷新', 'ok');
    } catch (err) {
      if (err instanceof EduAuthException) {
        setLoginErr(err.message || '登录已过期，请重新登录');
        setUser(null);
      } else {
        flash(err instanceof Error ? err.message : '刷新失败，请稍后重试', 'err');
      }
    } finally {
      setBusy(false);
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
    setUser(null);
    setData(null);
    setTerms([]);
    setTerm('');
    await eduRepo.logout(u);
    setLoginUser('');
    flash('已退出教务登录', 'ok');
  };

  // ───────── 编辑课程 ─────────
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

  // ───────── 设置 ─────────
  const savePeriodConfig = (times: PeriodTime[], startDate: string) => {
    if (!user || !term) return;
    const err = validatePeriodTimes(times);
    if (err) {
      flash(err, 'err');
      return;
    }
    eduRepo.savePeriodTimes(user, times);
    setPeriodTimes(times);
    if (startDate) {
      const d = parseDate(startDate);
      if (d) {
        const m: EduMeta = {
          ...meta,
          semesterStartByTerm: { ...(meta.semesterStartByTerm ?? {}), [term]: Math.floor(d.getTime() / 86400000) },
        };
        eduRepo.saveMeta(user, m);
        setMeta(m);
        const w = weekOfSemester(d, new Date());
        if (w !== null) setWeek(w);
        flash('开学日期已保存', 'ok');
      }
    } else {
      flash('作息时间已保存', 'ok');
    }
    setSettingsOpen(false);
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
  const syncedAt = data ? new Date(data.fetchedAt) : null;
  const subtitle = syncedAt
    ? `同步于 ${syncedAt.getMonth() + 1}月${syncedAt.getDate()}日 ${pad2(syncedAt.getHours())}:${pad2(syncedAt.getMinutes())}`
    : '尚未同步，请点击刷新';

  return (
    <div className="tab-page">
      <div className="page-head">
        <div className="grow">
          <h1>课表</h1>
          <div className="sub">{subtitle}</div>
        </div>
        <div className="head-actions">
          <button
            className="icon-btn"
            aria-label="添加课程"
            onClick={() =>
              setEditor({
                isNew: true,
                course: {
                  key: manualKey(),
                  name: '',
                  teacher: '',
                  room: '',
                  campus: '',
                  building: '',
                  day: weekdayOf(new Date()),
                  sections: [1, 2],
                  weeks: Array.from({ length: totalWeeks }, (_, i) => i + 1),
                  weekText: '',
                  sectionText: '',
                  credits: '',
                  hours: '',
                  teachingClass: '',
                },
              })
            }
          >
            ＋
          </button>
          <button className="icon-btn" aria-label="刷新课表" disabled={busy} onClick={() => void doRefresh()}>
            {busy ? <span className="spinner" /> : '⟳'}
          </button>
          <button className="icon-btn" aria-label="更多设置" onClick={() => setSettingsOpen(true)}>
            ⋯
          </button>
        </div>
      </div>

      {notice && <div className={`banner ${notice.kind === 'err' ? 'err' : notice.kind === 'ok' ? 'ok' : notice.kind === 'warn' ? '' : 'info'}`}>{notice.text}</div>}

      {!data && busy && (
        <div className="card">
          <div className="empty-tip">
            <span className="spinner" /> 正在同步课表…
          </div>
        </div>
      )}

      {!data && !busy && (
        <div className="card">
          <div className="empty-tip">这个学期还没有缓存课表，点右上角刷新试试。</div>
          <button className="btn" onClick={() => void doRefresh()}>
            立即同步
          </button>
        </div>
      )}

      {currentWeekNumber === null && (
        <div className="banner">
          还没有设置本学期第一周周一的日期，周次默认显示第 1 周。
          <button className="btn small ghost" style={{ marginLeft: 8 }} onClick={() => setSettingsOpen(true)}>
            去设置
          </button>
        </div>
      )}

      {data && (
        <>
          <div className="card flat" style={{ padding: 12 }}>
            <div className="row">
              <select
                aria-label="选择学期"
                value={term}
                onChange={(e) => setTerm(e.target.value)}
                style={{ flex: 1, padding: '8px 28px 8px 10px', fontSize: 13, fontWeight: 600 }}
              >
                {terms.map((t) => (
                  <option key={termKey(t)} value={termKey(t)}>
                    {t.label}
                  </option>
                ))}
              </select>
              <div className="seg">
                <button className={view === 'week' ? 'on' : ''} onClick={() => setView('week')}>
                  周
                </button>
                <button className={view === 'day' ? 'on' : ''} onClick={() => setView('day')}>
                  日
                </button>
              </div>
            </div>
            {view === 'week' ? (
              <div className="row" style={{ marginTop: 10 }}>
                <button className="week-chip" onClick={() => setWeek((w) => Math.max(1, w - 1))} disabled={week <= 1}>
                  ‹
                </button>
                <div className="grow" style={{ textAlign: 'center', fontWeight: 700 }}>
                  第 {week} 周{currentWeekNumber === week ? '（本周）' : ''}
                </div>
                {currentWeekNumber !== null && currentWeekNumber !== week && (
                  <button className="btn small ghost" onClick={() => setWeek(currentWeekNumber)}>
                    回到本周
                  </button>
                )}
                <button className="week-chip" onClick={() => setWeek((w) => Math.min(totalWeeks, w + 1))} disabled={week >= totalWeeks}>
                  ›
                </button>
              </div>
            ) : (
              <div className="week-strip" style={{ marginTop: 10 }}>
                {days.map((d) => (
                  <button key={d} className={`week-chip ${day === d ? 'on' : ''}`} onClick={() => setDay(d)}>
                    {WEEKDAY_NAMES[d - 1]}
                  </button>
                ))}
              </div>
            )}
          </div>

          {/* 今日课表 + 倒计时 */}
          <div className="card">
            <div className="card-title">
              <span>今日课表 · {WEEKDAY_NAMES[weekdayOf(today) - 1]}</span>
              <span className="muted">
                第 {currentWeekNumber ?? week} 周
              </span>
            </div>
            {todayCourses.length === 0 ? (
              <div className="empty-tip" style={{ padding: '8px 0' }}>
                今天没有课，好好休息。
              </div>
            ) : (
              <div className="today-list">
                {todayCourses.map((c) => {
                  const cd = countdownOf(c);
                  const s = Math.min(...c.sections);
                  const e = Math.max(...c.sections);
                  return (
                    <button key={c.key} className={`today-row ${cd?.phase === 'ONGOING' ? 'now' : ''}`} onClick={() => setEditor({ course: c, isNew: false })}>
                      <div className="grow">
                        <div className="t">{c.name}</div>
                        <div className="s">
                          {periodRange(periodTimes, c.sections) ?? `${s}-${e}节`} · {c.room || '教室待定'}
                        </div>
                      </div>
                      {cd && <span className={`pill ${cd.phase === 'ONGOING' ? 'blue' : cd.phase === 'FINISHED' ? 'gray' : 'amber'}`}>{cd.text}</span>}
                    </button>
                  );
                })}
              </div>
            )}
          </div>

          {/* 今日计划 */}
          <div className="card">
            <div className="card-title">今日计划</div>
            {todayTodos.length === 0 && <div className="muted">还没有计划，添加一条待办吧。</div>}
            {todayTodos.map((t) => (
              <div className="todo-item" key={t.id}>
                <input type="checkbox" checked={t.done} onChange={() => saveTodos(toggleTodo(todos, t.id))} />
                <div className={`txt ${t.done ? 'done' : ''}`}>{t.text}</div>
                <button className="del" aria-label="删除待办" onClick={() => saveTodos(removeTodo(todos, t.id))}>
                  ×
                </button>
              </div>
            ))}
            <div className="row" style={{ marginTop: 10 }}>
              <input
                className="grow"
                value={todoInput}
                maxLength={TODO_MAX_TEXT}
                placeholder="添加今日计划（最多 60 字）"
                onChange={(e) => setTodoInput(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' && todoInput.trim()) {
                    saveTodos(addTodo(todos, todoInput, todayStr));
                    setTodoInput('');
                  }
                }}
              />
              <button
                className="btn small"
                disabled={!todoInput.trim()}
                onClick={() => {
                  saveTodos(addTodo(todos, todoInput, todayStr));
                  setTodoInput('');
                }}
              >
                添加
              </button>
            </div>
          </div>

          {/* 周视图 */}
          {view === 'week' && (
            <div className="card">
              <div className="timetable-wrap">
                <div
                  className="timetable"
                  style={{
                    gridTemplateColumns: `30px repeat(${days.length}, minmax(0, 1fr))`,
                    gridTemplateRows: `auto repeat(${sectionsCount}, 56px)`,
                  }}
                >
                  <div />
                  {days.map((d) => (
                    <div key={d} className={`tt-head ${d === weekdayOf(today) ? 'today' : ''}`}>
                      {WEEKDAY_NAMES[d - 1]}
                    </div>
                  ))}
                  {Array.from({ length: sectionsCount }, (_, i) => (
                    <div key={i} className="tt-period" style={{ gridColumn: 1, gridRow: i + 2 }}>
                      <span style={{ fontWeight: 700 }}>{i + 1}</span>
                      <span>{periodTimes[i]?.start ?? ''}</span>
                    </div>
                  ))}
                  {days.map((d, di) => {
                    const dayCourses = active.filter((c) => c.day === d);
                    const lanes = placeLanes(dayCourses.map((c) => ({ start: Math.min(...c.sections), end: Math.max(...c.sections) })));
                    const laneCount = Math.max(1, ...lanes.map((l) => l.lane + 1));
                    return (
                      <div
                        key={d}
                        style={{ gridColumn: di + 2, gridRow: `2 / span ${sectionsCount}`, position: 'relative' }}
                        onClick={(e) => {
                          const el = e.currentTarget as HTMLElement;
                          const rect = el.getBoundingClientRect();
                          const sec = Math.min(sectionsCount, Math.max(1, Math.floor(((e.clientY - rect.top) / rect.height) * sectionsCount) + 1));
                          setEditor({
                            isNew: true,
                            course: {
                              key: manualKey(),
                              name: '',
                              teacher: '',
                              room: '',
                              campus: '',
                              building: '',
                              day: d,
                              sections: [sec, Math.min(sectionsCount, sec + 1)],
                              weeks: Array.from({ length: totalWeeks }, (_, i) => i + 1),
                              weekText: '',
                              sectionText: '',
                              credits: '',
                              hours: '',
                              teachingClass: '',
                            },
                          });
                        }}
                      >
                        {Array.from({ length: sectionsCount }, (_, i) => (
                          <div
                            key={i}
                            className={`tt-cell empty ${d === weekdayOf(today) ? 'today' : ''}`}
                            style={{ position: 'absolute', top: i * 56 + 1.5, left: 1.5, right: 1.5, height: 53 }}
                          />
                        ))}
                        {dayCourses.map((c) => {
                          const idx = dayCourses.indexOf(c);
                          const lane = lanes[idx]?.lane ?? 0;
                          const top = (Math.min(...c.sections) - 1) * 56 + 2;
                          const height = (Math.max(...c.sections) - Math.min(...c.sections) + 1) * 56 - 4;
                          const width = `calc(${100 / laneCount}% - 3px)`;
                          return (
                            <button
                              key={c.key}
                              className={`course-chip c${idx % COURSE_COLORS}`}
                              style={{ position: 'absolute', top, height, left: `calc(${(lane * 100) / laneCount}% + 1.5px)`, width }}
                              onClick={(e) => {
                                e.stopPropagation();
                                setEditor({ course: c, isNew: false });
                              }}
                            >
                              <span className="nm">{c.name}</span>
                              <span className="rm">{c.room}</span>
                            </button>
                          );
                        })}
                      </div>
                    );
                  })}
                </div>
              </div>
              <div className="muted" style={{ marginTop: 8, textAlign: 'center' }}>
                点击空格添加课程，点击课程查看教师与周次
              </div>
            </div>
          )}

          {/* 日视图 */}
          {view === 'day' && (
            <div className="card">
              <div className="card-title">
                <span>
                  {WEEKDAY_NAMES[day - 1]} · 第 {week} 周
                </span>
                <span className="muted">{activeDays.length} 门课</span>
              </div>
              {activeDays.length === 0 ? (
                <div className="empty-tip">这一天没有课。</div>
              ) : (
                <div className="today-list">
                  {activeDays.map((c) => {
                    const cd = day === weekdayOf(today) && week === (currentWeekNumber ?? week) ? countdownOf(c) : null;
                    return (
                      <button key={c.key} className="today-row" onClick={() => setEditor({ course: c, isNew: false })}>
                        <div className="grow">
                          <div className="t">{c.name}</div>
                          <div className="s">
                            {periodRange(periodTimes, c.sections) ?? sectionsText(c.sections)} · {c.room || '教室待定'}
                            {c.teacher ? ` · ${c.teacher}` : ''}
                          </div>
                          <div className="s">{weeksText(c.weeks)}</div>
                        </div>
                        {cd && <span className="pill blue">{cd.text}</span>}
                      </button>
                    );
                  })}
                </div>
              )}
            </div>
          )}

          <div className="card flat">
            <div className="row between">
              <div className="muted">
                当前账号：{maskAccount(user)}
                {termObj ? ` · ${termObj.label}` : ''}
              </div>
              <button className="btn small danger-ghost" onClick={() => void logout()}>
                退出教务
              </button>
            </div>
          </div>
        </>
      )}

      {editor && (
        <CourseEditor
          course={editor.course}
          isNew={editor.isNew}
          periodTimes={periodTimes}
          totalWeeks={totalWeeks}
          onCancel={() => setEditor(null)}
          onSave={(c) => void saveEditor(c, editor.isNew)}
          onDelete={editor.isNew ? undefined : () => void removeCourse(editor.course)}
        />
      )}
      {settingsOpen && (
        <SettingsSheet
          periodTimes={periodTimes}
          startDay={meta.semesterStartByTerm?.[term]}
          onClose={() => setSettingsOpen(false)}
          onSave={savePeriodConfig}
        />
      )}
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
  onDelete?: () => void;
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
      setErr('请输入有效周次，例如 1-16 或 1-16单');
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
        <label>课程名称</label>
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
        <label>周次（如 1-16 或 1-16单）</label>
        <input value={weeksInput} onChange={(e) => setWeeksInput(e.target.value)} placeholder="1-16" />
        <label>教室</label>
        <input value={room} onChange={(e) => setRoom(e.target.value)} placeholder="例如：教一 201" />
        <label>教师</label>
        <input value={teacher} onChange={(e) => setTeacher(e.target.value)} placeholder="选填" />
        <div className="actions" style={{ marginTop: 14 }}>
          {props.onDelete && (
            <button className="btn danger-ghost" onClick={props.onDelete}>
              删除
            </button>
          )}
          <button className="btn plain" onClick={props.onCancel}>
            取消
          </button>
          <button className="btn" onClick={save}>
            保存
          </button>
        </div>
        {props.isNew && (
          <div className="muted" style={{ marginTop: 8 }}>
            提示：也可以点击课表空格直接添加。手动课程只保存在本机，刷新课表不会覆盖。
          </div>
        )}
      </div>
    </div>
  );
}

// ───────────────────────── 作息时间 & 开学日期 ─────────────────────────

function SettingsSheet(props: {
  periodTimes: PeriodTime[];
  startDay?: number;
  onClose: () => void;
  onSave: (times: PeriodTime[], startDate: string) => void;
}) {
  const [times, setTimes] = useState<PeriodTime[]>(
    props.periodTimes.length ? props.periodTimes.map((t) => ({ ...t })) : DEFAULT_PERIOD_TIMES.map((t) => ({ ...t })),
  );
  const [startDate, setStartDate] = useState(() => {
    if (typeof props.startDay !== 'number') return '';
    const d = new Date(props.startDay * 86400000);
    return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`;
  });

  const update = (i: number, key: 'start' | 'end', value: string) => {
    setTimes((prev) => prev.map((t, idx) => (idx === i ? { ...t, [key]: value } : t)));
  };

  return (
    <div className="sheet-mask" onClick={props.onClose}>
      <div className="sheet" onClick={(e) => e.stopPropagation()}>
        <h3>课表设置</h3>
        <label>本学期第一周周一</label>
        <input type="date" value={startDate} onChange={(e) => setStartDate(e.target.value)} />
        <div className="row between" style={{ marginTop: 14 }}>
          <div style={{ fontWeight: 600, fontSize: 14 }}>作息时间（{times.length} 节）</div>
          <div className="row">
            <button className="btn small ghost" disabled={times.length <= MIN_PERIODS} onClick={() => setTimes((p) => p.slice(0, -1))}>
              减一节
            </button>
            <button className="btn small ghost" disabled={times.length >= MAX_PERIODS} onClick={() => setTimes((p) => [...p, { start: '', end: '' }])}>
              加一节
            </button>
          </div>
        </div>
        <div style={{ marginTop: 8 }}>
          {times.map((t, i) => (
            <div className="row" key={i} style={{ marginBottom: 6 }}>
              <div style={{ width: 54, fontSize: 12, color: 'var(--ink2)' }}>第 {i + 1} 节</div>
              <input value={t.start} onChange={(e) => update(i, 'start', e.target.value)} placeholder="08:00" inputMode="numeric" />
              <span className="muted">—</span>
              <input value={t.end} onChange={(e) => update(i, 'end', e.target.value)} placeholder="08:45" inputMode="numeric" />
            </div>
          ))}
        </div>
        <div className="actions" style={{ display: 'flex', gap: 8, marginTop: 14 }}>
          <button className="btn plain" onClick={props.onClose}>
            取消
          </button>
          <button className="btn" onClick={() => props.onSave(times, startDate)}>
            保存
          </button>
        </div>
      </div>
    </div>
  );
}

export { weeksText, sectionsText };
