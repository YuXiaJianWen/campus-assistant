import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  ELEC_WARNING_BALANCE,
  ElecOption,
  ElecReading,
  ElecRoom,
  ElecRoomSurplus,
  TREND_MODE_LABEL,
  TrendMode,
  adaptiveYAxis,
  daySeries,
  elecAuthorizeUrl,
  elecCallbackUrl,
  latestSampleDate,
  makeRoom,
  monthSeries,
  newQrToken,
  roomDisplayName,
  shouldRecordReading,
  trendSamples,
  yearSeries,
} from '../data/electricity';
import { elecRepo } from '../app/repos';
import { cancelQrLogin, qrLogin } from '../native';
import { fmtDateTime, fmtMoney } from '../core/time';
import { TrendChart } from '../components/TrendChart';
import qrcode from '../vendor/qrcode.mjs';

const QR_PORT = 6190;
const QR_TTL_MS = 300_000;

const QR_BLANK_TITLE = '扫码后易校园白屏或没提示？';
const QR_BLANK_BODY =
  '这是正常现象。在易校园确认授权后，直接切回本应用即可，不用等易校园页面跳转，也不用重复扫码。';
const QR_STEP_1 = '① 打开易校园 App 扫一扫上方二维码（同一台手机可先截图，再从相册识别）';
const QR_STEP_2 = '② 在易校园中确认授权；页面白屏或没有任何提示时，不用等待';
const QR_STEP_3 = '③ 直接切回本应用并保持本页打开，几秒内会自动登录并读取电费';
const QR_VERIFYING = '已收到授权，正在登录易校园，请稍候…';
const QR_RETURNED = '已切回本应用，正在确认授权结果…';
const QR_EXPIRED = '二维码已过期，请重新生成二维码';
const QR_IDLE_HINT = '提示：扫码后易校园可能白屏或没有提示，直接切回本应用即可完成登录。';

function qrSvg(url: string): string {
  const qr = qrcode(0, 'M');
  qr.addData(url);
  qr.make();
  return qr.createSvgTag(4, 2);
}

function waitText(left: number): string {
  const m = Math.floor(left / 60);
  const s = left % 60;
  return `等待扫码授权… 剩余 ${m}:${String(s).padStart(2, '0')}`;
}

type Step = 'area' | 'building' | 'floor' | 'room';

export function ElectricityScreen() {
  const [ready, setReady] = useState(false);
  const [loggedIn, setLoggedIn] = useState(false);
  const [loginErr, setLoginErr] = useState<string | null>(null);

  const [qrActive, setQrActive] = useState(false);
  const [qrLoggingIn, setQrLoggingIn] = useState(false);
  const [qrError, setQrError] = useState<string | null>(null);
  const [qrLeft, setQrLeft] = useState(0);
  const [qrUrl, setQrUrl] = useState<string | null>(null);
  const [qrReturned, setQrReturned] = useState(false);
  const qrCancelRef = useRef(0);
  const qrTimerRef = useRef<ReturnType<typeof setInterval> | null>(null);
  const qrActiveRef = useRef(false);
  const qrLoggingInRef = useRef(false);
  qrActiveRef.current = qrActive;
  qrLoggingInRef.current = qrLoggingIn;

  const [room, setRoom] = useState<ElecRoom | null>(null);
  const [surplus, setSurplus] = useState<ElecRoomSurplus | null>(null);
  const [readings, setReadings] = useState<ElecReading[]>([]);
  const [updatedAt, setUpdatedAt] = useState<number | null>(null);
  const [loading, setLoading] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const [warning, setWarning] = useState(ELEC_WARNING_BALANCE);
  const [warnDialog, setWarnDialog] = useState(false);
  const [warnInput, setWarnInput] = useState('');
  const [warnErr, setWarnErr] = useState<string | null>(null);

  const [trendMode, setTrendMode] = useState<TrendMode>('day');

  const [pickerOpen, setPickerOpen] = useState(false);
  const [step, setStep] = useState<Step>('area');
  const [pickBusy, setPickBusy] = useState(false);
  const [pickErr, setPickErr] = useState<string | null>(null);
  const [areas, setAreas] = useState<ElecOption[]>([]);
  const [buildings, setBuildings] = useState<ElecOption[]>([]);
  const [floors, setFloors] = useState<ElecOption[]>([]);
  const [rooms, setRooms] = useState<ElecOption[]>([]);
  const [selArea, setSelArea] = useState<ElecOption | null>(null);
  const [selBuilding, setSelBuilding] = useState<ElecOption | null>(null);
  const [selFloor, setSelFloor] = useState<ElecOption | null>(null);
  const [selRoom, setSelRoom] = useState<ElecOption | null>(null);
  const [confirmBusy, setConfirmBusy] = useState(false);

  const mountedRef = useRef(true);
  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
    };
  }, []);

  const stopQr = useCallback(() => {
    qrCancelRef.current += 1;
    if (qrTimerRef.current) {
      clearInterval(qrTimerRef.current);
      qrTimerRef.current = null;
    }
    void cancelQrLogin().catch(() => undefined);
  }, []);

  useEffect(() => () => stopQr(), [stopQr]);

  // 用户切到易校园扫码后切回本应用：提示“已切回本应用，正在确认授权结果…”
  useEffect(() => {
    const onVis = () => {
      if (document.visibilityState === 'visible') {
        setQrReturned((prev) => (qrActiveRef.current && !qrLoggingInRef.current ? true : prev));
      }
    };
    document.addEventListener('visibilitychange', onVis);
    return () => document.removeEventListener('visibilitychange', onVis);
  }, []);

  // 启动：恢复电费会话
  useEffect(() => {
    let alive = true;
    (async () => {
      await elecRepo.restore();
      if (!alive) return;
      const ln = elecRepo.isLoggedIn();
      setLoggedIn(ln);
      if (ln) {
        const r = elecRepo.activeRoom();
        setRoom(r);
        setReadings(elecRepo.readings(r));
        setWarning(elecRepo.warningBalance());
      }
      setReady(true);
    })();
    return () => {
      alive = false;
    };
  }, []);

  const handleAuthExpired = useCallback(async () => {
    await elecRepo.expireSession();
    setLoggedIn(false);
    setRoom(null);
    setSurplus(null);
    setReadings([]);
    setUpdatedAt(null);
    setLoginErr('易校园登录已过期，请重新扫码授权');
  }, []);

  const refresh = useCallback(
    async (manual: boolean) => {
      if (loading) return;
      setLoading(true);
      setErr(null);
      try {
        const r = await elecRepo.queryBoundRoom();
        if (!r.ok) {
          if (r.authExpired) {
            await handleAuthExpired();
            return;
          }
          setErr(r.network ? '网络异常，请检查网络后重试' : r.message);
          return;
        }
        const now = Date.now();
        setSurplus(r.data);
        setUpdatedAt(now);
        const cur = elecRepo.activeRoom();
        if (cur) {
          const reading: ElecReading = {
            value: r.data.value,
            balance: r.data.balance,
            roomName: r.data.roomName || roomDisplayName(cur),
            capturedAt: now,
          };
          elecRepo.appendReading(reading, cur);
          setReadings(elecRepo.readings(cur));
        }
        void manual;
      } catch {
        setErr('网络异常，请检查网络后重试');
      } finally {
        setLoading(false);
      }
    },
    [loading, handleAuthExpired],
  );

  // 登录后首次自动查询
  const autoRef = useRef(false);
  useEffect(() => {
    if (loggedIn && room && !autoRef.current) {
      autoRef.current = true;
      void refresh(false);
    }
  }, [loggedIn, room, refresh]);

  const startQrLogin = useCallback(async () => {
    stopQr();
    const run = qrCancelRef.current;
    setQrError(null);
    setQrLoggingIn(false);
    setQrReturned(false);
    setQrActive(true);
    setQrLeft(Math.floor(QR_TTL_MS / 1000));
    const token = newQrToken();
    const authorizeUrl = elecAuthorizeUrl(elecCallbackUrl(QR_PORT, token));
    setQrUrl(authorizeUrl);
    const expiresAt = Date.now() + QR_TTL_MS;
    if (qrTimerRef.current) clearInterval(qrTimerRef.current);
    qrTimerRef.current = setInterval(() => {
      if (qrCancelRef.current !== run) return;
      const left = Math.max(0, Math.ceil((expiresAt - Date.now()) / 1000));
      setQrLeft(left);
      if (left <= 0) {
        stopQr();
        setQrActive(false);
        setQrUrl(null);
        setQrError(QR_EXPIRED);
      }
    }, 1000);

    try {
      const cb = await qrLogin({ authorizeUrl, token, port: QR_PORT });
      if (qrCancelRef.current !== run) return;
      setQrLoggingIn(true);
      const r = await elecRepo.loginByCallback({
        code: cb.code,
        authType: cb.authType,
        platform: cb.platform,
        schoolCode: cb.schoolCode,
      });
      if (qrCancelRef.current !== run) return;
      if (!r.ok) {
        stopQr();
        setQrActive(false);
        setQrLoggingIn(false);
        setQrUrl(null);
        setQrError(r.network ? '网络异常，请检查网络后重新生成二维码' : r.message);
        return;
      }
      stopQr();
      setQrActive(false);
      setQrLoggingIn(false);
      setQrError(null);
      setLoginErr(null);
      setQrUrl(null);
      autoRef.current = false;
      const rm = elecRepo.activeRoom();
      setRoom(rm);
      setReadings(elecRepo.readings(rm));
      setWarning(elecRepo.warningBalance());
      setSurplus(null);
      setUpdatedAt(null);
      setLoggedIn(true);
    } catch (e) {
      if (qrCancelRef.current !== run) return;
      stopQr();
      setQrActive(false);
      setQrLoggingIn(false);
      setQrError(e instanceof Error && e.message ? e.message : '扫码授权失败，请重新生成二维码');
    }
  }, [stopQr]);

  const cancelLogin = useCallback(() => {
    stopQr();
    setQrActive(false);
    setQrLoggingIn(false);
    setQrError(null);
    setQrUrl(null);
  }, [stopQr]);

  const logout = useCallback(async () => {
    stopQr();
    await elecRepo.logout();
    autoRef.current = false;
    setLoggedIn(false);
    setRoom(null);
    setSurplus(null);
    setReadings([]);
    setUpdatedAt(null);
    setErr(null);
    setLoginErr(null);
    setQrError(null);
    setQrActive(false);
    setQrUrl(null);
    setTrendMode('day');
  }, [stopQr]);

  // 寝室选择
  const loadOptions = useCallback(
    async (s: Step, areaId?: string, buildingCode?: string, floorCode?: string) => {
      setPickBusy(true);
      setPickErr(null);
      try {
        let r;
        if (s === 'area') r = await elecRepo.areas();
        else if (s === 'building') r = await elecRepo.buildings(areaId as string);
        else if (s === 'floor') r = await elecRepo.floors(areaId as string, buildingCode as string);
        else r = await elecRepo.rooms(areaId as string, buildingCode as string, floorCode as string);
        if (mountedRef.current === false) return;
        if (!r.ok) {
          if (r.authExpired) {
            setPickerOpen(false);
            await handleAuthExpired();
            return;
          }
          setPickErr(r.network ? '网络异常，请稍后重试' : r.message);
          return;
        }
        if (s === 'area') setAreas(r.data ?? []);
        else if (s === 'building') setBuildings(r.data ?? []);
        else if (s === 'floor') setFloors(r.data ?? []);
        else setRooms(r.data ?? []);
      } catch {
        setPickErr('网络异常，请稍后重试');
      } finally {
        if (mountedRef.current) setPickBusy(false);
      }
    },
    [handleAuthExpired],
  );

  const openPicker = useCallback(() => {
    setPickerOpen(true);
    setStep('area');
    setAreas([]);
    setBuildings([]);
    setFloors([]);
    setRooms([]);
    setSelArea(null);
    setSelBuilding(null);
    setSelFloor(null);
    setSelRoom(null);
    void loadOptions('area');
  }, [loadOptions]);

  const chooseArea = (o: ElecOption) => {
    setSelArea(o);
    setSelBuilding(null);
    setSelFloor(null);
    setSelRoom(null);
    setBuildings([]);
    setStep('building');
    void loadOptions('building', o.code);
  };
  const chooseBuilding = (o: ElecOption) => {
    setSelBuilding(o);
    setSelFloor(null);
    setSelRoom(null);
    setFloors([]);
    setStep('floor');
    void loadOptions('floor', selArea?.code, o.code);
  };
  const chooseFloor = (o: ElecOption) => {
    setSelFloor(o);
    setSelRoom(null);
    setRooms([]);
    setStep('room');
    void loadOptions('room', selArea?.code, selBuilding?.code, o.code);
  };
  const chooseRoom = (o: ElecOption) => setSelRoom(o);

  const stepBack = () => {
    if (step === 'room') setStep('floor');
    else if (step === 'floor') setStep('building');
    else if (step === 'building') setStep('area');
  };

  const confirmRoom = async () => {
    if (!selArea || !selBuilding || !selFloor || !selRoom || confirmBusy) return;
    setConfirmBusy(true);
    setPickErr(null);
    try {
      const newRoom = makeRoom({
        areaId: selArea.code,
        areaName: selArea.name,
        buildingCode: selBuilding.code,
        buildingName: selBuilding.name,
        floorCode: selFloor.code,
        floorName: selFloor.name,
        roomCode: selRoom.code,
        roomName: selRoom.name,
      });
      const r = await elecRepo.fetchSurplus(newRoom);
      if (mountedRef.current === false) return;
      if (!r.ok) {
        if (r.authExpired) {
          setPickerOpen(false);
          await handleAuthExpired();
          return;
        }
        setPickErr(r.network ? '网络异常，请稍后重试' : r.message);
        return;
      }
      const now = Date.now();
      elecRepo.saveRoom(newRoom);
      const reading: ElecReading = {
        value: r.data.value,
        balance: r.data.balance,
        roomName: r.data.roomName || roomDisplayName(newRoom),
        capturedAt: now,
      };
      elecRepo.appendReading(reading, newRoom);
      setRoom(newRoom);
      setSurplus(r.data);
      setUpdatedAt(now);
      setReadings(elecRepo.readings(newRoom));
      setErr(null);
      setPickerOpen(false);
    } catch {
      setPickErr('网络异常，请稍后重试');
    } finally {
      if (mountedRef.current) setConfirmBusy(false);
    }
  };

  // 预警线
  const openWarnDialog = () => {
    setWarnInput(String(warning));
    setWarnErr(null);
    setWarnDialog(true);
  };
  const saveWarn = () => {
    const raw = warnInput.trim();
    if (!/^\d+(\.\d{1,2})?$/.test(raw)) {
      setWarnErr('请输入 0–100000 的数字，最多两位小数');
      return;
    }
    const v = Number(raw);
    if (!Number.isFinite(v) || v < 0 || v > 100000) {
      setWarnErr('预警线需在 0–100000 元之间');
      return;
    }
    elecRepo.saveWarningBalance(v);
    setWarning(elecRepo.warningBalance());
    setWarnDialog(false);
  };

  // 趋势
  const samples = useMemo(() => trendSamples(readings), [readings]);
  const latestDate = useMemo(() => latestSampleDate(samples), [samples]);
  const [dayPick, setDayPick] = useState<{ y: number; m: number; d: number } | null>(null);
  useEffect(() => {
    if (latestDate) setDayPick(latestDate);
  }, [latestDate?.y, latestDate?.m, latestDate?.d]); // eslint-disable-line react-hooks/exhaustive-deps

  const series = useMemo(() => {
    if (!latestDate) return null;
    if (trendMode === 'day') {
      const t = dayPick ?? latestDate;
      return daySeries(samples, t.y, t.m, t.d);
    }
    if (trendMode === 'month') return monthSeries(samples, latestDate.y, latestDate.m);
    return yearSeries(samples, latestDate.y);
  }, [samples, latestDate, trendMode, dayPick]);

  const axis = useMemo(() => {
    if (!series) return null;
    const vals = series.buckets.map((b) => b.balance).filter((v): v is number => v != null);
    if (!vals.length) return null;
    return adaptiveYAxis(Math.min(...vals), Math.max(...vals), 0.25, 1, warning);
  }, [series, warning]);

  const balanceNum = surplus ? Number(surplus.balance ?? surplus.value) : null;
  const lowBalance = balanceNum != null && Number.isFinite(balanceNum) && balanceNum < warning;

  if (!ready) {
    return (
      <div className="tab-page">
        <div className="empty-tip">
          <span className="spinner" /> 正在读取电费登录状态…
        </div>
      </div>
    );
  }

  if (!loggedIn) {
    return (
      <div className="tab-page">
        <div className="page-head">
          <div>
            <h1>寝室电费</h1>
            <div className="sub">易校园扫码授权 · 查询余额与变化曲线</div>
          </div>
        </div>
        <div className="card">
          <h2 style={{ margin: '0 0 6px', fontSize: 18 }}>使用易校园扫码登录</h2>
          <p className="muted" style={{ margin: '0 0 10px', fontSize: 12.5, lineHeight: 1.6 }}>
            二维码在本机生成，授权结果也只在本机接收，登录态加密保存在本机，不上传第三方。
          </p>
          {loginErr && <div className="banner err">{loginErr}</div>}
          {qrError && <div className="banner err">{qrError}</div>}
          {qrActive && qrUrl ? (
            <>
              <div className="qr-box" aria-label="易校园授权二维码" dangerouslySetInnerHTML={{ __html: qrSvg(qrUrl) }} />
              <div className="qr-wait" style={{ justifyContent: 'center', flexDirection: 'column', gap: 6 }}>
                {qrLoggingIn ? (
                  <span style={{ color: 'var(--blue)', fontWeight: 600 }}>{QR_VERIFYING}</span>
                ) : (
                  <>
                    <span style={{ fontWeight: 600 }}>{qrReturned ? QR_RETURNED : waitText(qrLeft)}</span>
                    <span style={{ fontSize: 11.5 }} className="muted">
                      授权有效期约 5 分钟，请尽快扫码
                    </span>
                  </>
                )}
              </div>
              <div className="qr-notice">
                <div className="qr-notice-title">{QR_BLANK_TITLE}</div>
                <div className="qr-notice-body">{QR_BLANK_BODY}</div>
              </div>
              <ol className="qr-steps" style={{ marginTop: 10 }}>
                <li style={{ listStyle: 'none', marginLeft: -18 }}>{QR_STEP_1}</li>
                <li style={{ listStyle: 'none', marginLeft: -18 }}>{QR_STEP_2}</li>
                <li style={{ listStyle: 'none', marginLeft: -18 }}>{QR_STEP_3}</li>
              </ol>
              <div className="row" style={{ marginTop: 10 }}>
                <button className="btn" disabled={qrLoggingIn} style={{ flex: 1 }} onClick={() => void startQrLogin()}>
                  刷新二维码
                </button>
                <button className="btn plain" disabled={qrLoggingIn} onClick={cancelLogin}>
                  取消
                </button>
              </div>
            </>
          ) : (
            <>
              <button className="btn" style={{ width: '100%', marginTop: 6 }} onClick={() => void startQrLogin()}>
                生成授权二维码
              </button>
              <div className="muted" style={{ marginTop: 10, fontSize: 12, lineHeight: 1.6 }}>
                {QR_IDLE_HINT}
              </div>
            </>
          )}
        </div>
      </div>
    );
  }

  // 趋势结果
  const trendEmpty = !series || series.buckets.every((b) => b.balance == null);
  const typeLabel = (s: string | null) => (s === 'day' ? '按当天每次记录' : s === 'month' ? '每天最后一次记录' : '每月最后一次记录');

  return (
    <div className="tab-page">
      <div className="page-head">
        <div className="grow">
          <h1>寝室电费</h1>
          <div className="sub">易校园 · 查询与趋势</div>
        </div>
        <div className="head-actions">
          <button className="icon-btn" aria-label="刷新电费" disabled={loading} onClick={() => void refresh(true)}>
            {loading ? <span className="spinner" /> : '⟳'}
          </button>
          <button className="icon-btn" aria-label="退出电费登录" onClick={() => void logout()}>
            ⏻
          </button>
        </div>
      </div>

      {/* 余额卡片 */}
      <div className={`card ${lowBalance ? 'warn-card' : ''}`}>
        <div className="row between" style={{ alignItems: 'flex-start' }}>
          <div className="grow">
            <div className="muted" style={{ fontWeight: 600 }}>
              当前余额
            </div>
            <div className="big-balance">
              {balanceNum != null && Number.isFinite(balanceNum) ? `¥ ${fmtMoney(balanceNum)}` : loading ? '…' : '—'}
            </div>
          </div>
          <button className="btn small plain" style={{ width: 'auto' }} onClick={openPicker}>
            {room ? '更换寝室' : '选择寝室'}
          </button>
        </div>
        <div className="row between" style={{ marginTop: 4 }}>
          <span className="muted">{room ? roomDisplayName(room) : '尚未绑定寝室'}</span>
          <span className="muted">{updatedAt ? `更新于 ${fmtDateTime(updatedAt)}` : '尚未查询'}</span>
        </div>
        {lowBalance && (
          <div className="low-hint">
            <b>余额不足</b>：低于预警线 ¥{fmtMoney(warning)}，请尽快通过易校园或学校官方渠道充值，避免停电。
          </div>
        )}
        {err && (
          <div className="banner err" style={{ marginTop: 10, marginBottom: 0 }}>
            {err}
          </div>
        )}
        {!room && (
          <div className="banner tri" style={{ marginTop: 10, marginBottom: 0 }}>
            请先选择寝室，才能查询电费余额。
          </div>
        )}
        {room && !surplus && !loading && !err && (
          <div className="banner tri" style={{ marginTop: 10, marginBottom: 0 }}>
            还没有余额数据，点击右上角刷新或下拉重试。
          </div>
        )}
      </div>

      {/* 余额变化曲线 */}
      <div className="card">
        <div className="row between" style={{ marginBottom: 6 }}>
          <div>
            <div className="card-title" style={{ marginBottom: 0 }}>
              余额变化
            </div>
            <div className="muted" style={{ fontSize: 12 }}>
              {series?.subtitle ?? '成功查询后自动记录'}
            </div>
          </div>
          <div className="seg">
            {(['day', 'month', 'year'] as TrendMode[]).map((m) => (
              <button key={m} className={trendMode === m ? 'on' : ''} onClick={() => setTrendMode(m)}>
                {TREND_MODE_LABEL[m]}
              </button>
            ))}
          </div>
        </div>

        {trendEmpty || !series || !axis ? (
          <div className="empty-tip">暂无趋势记录，查询余额后会自动画出曲线。</div>
        ) : (
          <>
            <TrendChart series={series} axis={axis} warning={warning} />
            <div className="row between" style={{ marginTop: 6 }}>
              <span className="muted" style={{ fontSize: 12 }}>
                {typeLabel(series.mode)} · 共 {samples.length} 条记录
              </span>
              <button className="btn small plain" style={{ width: 'auto' }} onClick={openWarnDialog}>
                预警线 ¥{fmtMoney(warning)}
              </button>
            </div>
          </>
        )}

        {trendMode === 'day' && latestDate && (
          <div className="row" style={{ marginTop: 8 }}>
            <span className="muted" style={{ fontSize: 12 }}>
              查看日期
            </span>
            <input
              type="date"
              style={{ flex: 1 }}
              value={`${(dayPick ?? latestDate).y}-${String((dayPick ?? latestDate).m).padStart(2, '0')}-${String((dayPick ?? latestDate).d).padStart(2, '0')}`}
              onChange={(e) => {
                const v = e.target.value;
                if (!v) return;
                const [y, m, d] = v.split('-').map(Number);
                if (y && m && d) setDayPick({ y, m, d });
              }}
            />
          </div>
        )}
      </div>

      <div className="card flat">
        <div className="muted" style={{ fontSize: 12.5 }}>
          数据来自易校园电费查询，余额与扣费以官方为准。曲线以本机成功查询的时间点为准；登录凭据加密保存在本机，退出登录会清除本账号的寝室绑定与电费历史。
        </div>
      </div>

      {/* 预警线弹窗 */}
      {warnDialog && (
        <div className="dialog-mask" onClick={() => setWarnDialog(false)}>
          <div className="dialog" onClick={(e) => e.stopPropagation()}>
            <h3>设置余额预警线</h3>
            <div className="body">
              <p className="muted" style={{ marginTop: 0 }}>
                余额低于预警线时，余额卡片会变为警示色并显示提醒。范围 0–100000 元。
              </p>
              <label>预警金额（元）</label>
              <input value={warnInput} onChange={(e) => setWarnInput(e.target.value)} inputMode="decimal" placeholder="例如 50" />
              {warnErr && <div className="banner err" style={{ marginTop: 8 }}>{warnErr}</div>}
            </div>
            <div className="actions">
              <button className="btn plain" onClick={() => setWarnDialog(false)}>
                取消
              </button>
              <button className="btn" onClick={saveWarn}>
                保存
              </button>
            </div>
          </div>
        </div>
      )}

      {/* 寝室选择 */}
      {pickerOpen && (
        <div className="sheet-mask" onClick={() => !confirmBusy && setPickerOpen(false)}>
          <div className="sheet" onClick={(e) => e.stopPropagation()}>
            <div className="row between" style={{ marginBottom: 8 }}>
              <h3 style={{ margin: 0 }}>
                {step === 'area' ? '选择校区' : step === 'building' ? '选择楼栋' : step === 'floor' ? '选择楼层' : '选择寝室'}
              </h3>
              {step !== 'area' && (
                <button className="btn small plain" style={{ width: 'auto' }} onClick={stepBack} disabled={confirmBusy}>
                  返回
                </button>
              )}
            </div>
            <div className="crumbs">
              {selArea && <span>{selArea.name}</span>}
              {selBuilding && <span>› {selBuilding.name}</span>}
              {selFloor && <span>› {selFloor.name}</span>}
              {selRoom && <span>› {selRoom.name}</span>}
            </div>
            {pickErr && <div className="banner err">{pickErr}</div>}
            {pickBusy ? (
              <div className="empty-tip">
                <span className="spinner" /> 正在加载…
              </div>
            ) : step === 'area' ? (
              areas.length === 0 ? (
                <div className="empty-tip">暂无校区数据</div>
              ) : (
                areas.map((o) => (
                  <button key={o.code} className="list-row" onClick={() => chooseArea(o)}>
                    <div className="grow">
                      <div className="t">{o.name}</div>
                    </div>
                    <span className="pill blue">选择</span>
                  </button>
                ))
              )
            ) : step === 'building' ? (
              buildings.length === 0 ? (
                <div className="empty-tip">暂无楼栋数据</div>
              ) : (
                buildings.map((o) => (
                  <button key={o.code} className="list-row" onClick={() => chooseBuilding(o)}>
                    <div className="grow">
                      <div className="t">{o.name}</div>
                    </div>
                    <span className="pill blue">选择</span>
                  </button>
                ))
              )
            ) : step === 'floor' ? (
              floors.length === 0 ? (
                <div className="empty-tip">暂无楼层数据</div>
              ) : (
                floors.map((o) => (
                  <button key={o.code} className="list-row" onClick={() => chooseFloor(o)}>
                    <div className="grow">
                      <div className="t">{o.name}</div>
                    </div>
                    <span className="pill blue">选择</span>
                  </button>
                ))
              )
            ) : rooms.length === 0 ? (
              <div className="empty-tip">暂无寝室数据</div>
            ) : (
              rooms.map((o) => (
                <button key={o.code} className={`list-row ${selRoom?.code === o.code ? 'sel' : ''}`} onClick={() => chooseRoom(o)}>
                  <div className="grow">
                    <div className="t">{o.name}</div>
                  </div>
                  <span className={`pill ${selRoom?.code === o.code ? 'blue' : ''}`}>{selRoom?.code === o.code ? '已选' : '选择'}</span>
                </button>
              ))
            )}
            <div className="row" style={{ marginTop: 12 }}>
              <button className="btn plain" disabled={confirmBusy} onClick={() => setPickerOpen(false)}>
                取消
              </button>
              <button className="btn" disabled={!selRoom || confirmBusy || pickBusy} onClick={() => void confirmRoom()}>
                {confirmBusy ? '查询中…' : '确认并查询'}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
