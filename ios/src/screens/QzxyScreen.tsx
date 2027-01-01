import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  ActiveOrder,
  DeviceInfo,
  DeviceKind,
  QzxyFavorite,
  ShowerController,
  WalletData,
  classifyDeviceName,
  deviceDisplayName,
  deviceKindOf,
  extractMacFromAdvertisement,
  favoriteDisplayName,
  isDeviceOnline,
  kindOfDeviceInfo,
  parseSnCode,
  walletTotal,
} from '../data/qzxy';
import { bleScan, BleDevice, openExternal, scanQr } from '../native';
import { qzxyRepo } from '../app/repos';
import { fmtDateTime, fmtMoney } from '../core/time';

interface ConfirmState {
  snCode: string;
  name: string;
  info: DeviceInfo | null;
  infoError?: string;
  isFavorite: boolean;
}

interface ResultState {
  ok: boolean;
  text: string;
}

const KIND_LABEL: Record<DeviceKind, string> = { shower: '洗澡', water: '饮水' };
/**
 * 支付宝「趣智校园」小程序 appId（来自第三方实测记录 JUWPHub，与官方 App 的 mPaaS 小程序一致）。
 * 只拼 appId 打开小程序首页，不猜测小程序内部页面路径。
 */
const ALIPAY_MINI_URI = 'alipays://platformapi/startapp?appId=2018090661238647';

/** 饮水机在学校统一走支付宝「趣智校园」小程序，本应用只提供快捷入口。 */
function WaterAlipayCard() {
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState<string | null>(null);
  const openAlipay = async () => {
    if (busy) return;
    setBusy(true);
    setMsg(null);
    try {
      const ok = await openExternal(ALIPAY_MINI_URI);
      if (!ok) setMsg('未检测到支付宝，请先安装支付宝后再试。');
    } catch {
      setMsg('未能打开支付宝，请确认已安装支付宝。');
    } finally {
      setBusy(false);
    }
  };
  return (
    <>
      <div className="card">
        <div className="card-title">
          <span>饮水机在支付宝「趣智校园」小程序中使用</span>
        </div>
        <div className="muted">
          学校饮水机在趣智校园官方 App 里扫码或蓝牙连接后，会跳转到支付宝「趣智校园」小程序出水。点击下方按钮直接打开该小程序，在小程序内扫码或连接设备后开启、结束出水。
        </div>
        <div style={{ marginTop: 12 }}>
          <button className="btn" disabled={busy} onClick={() => void openAlipay()}>
            {busy ? '正在打开…' : '打开支付宝「趣智校园」小程序'}
          </button>
        </div>
        {msg && (
          <div className="banner err" style={{ marginTop: 10, marginBottom: 0 }}>
            {msg}
          </div>
        )}
      </div>
      <div className="card flat">
        <div className="card-title">使用步骤</div>
        <div className="muted" style={{ marginTop: 8 }}>
          1. 点击上方按钮，打开支付宝「趣智校园」小程序；
          <br />
          2. 在小程序里扫描饮水机二维码或连接设备，确认设备后开启出水；
          <br />
          3. 使用完在小程序内结束出水，费用与余额以小程序显示为准。
        </div>
      </div>
      <div className="card flat">
        <div className="muted">本应用只提供快捷入口，不保存饮水订单和扣费信息。</div>
      </div>
    </>
  );
}

export function QzxyScreen() {
  const [kind, setKind] = useState<DeviceKind>('shower');
  const [ready, setReady] = useState(false);
  const [loggedIn, setLoggedIn] = useState(false);
  const [phone, setPhone] = useState('');
  const [pwd, setPwd] = useState('');
  const [loginBusy, setLoginBusy] = useState(false);
  const [loginErr, setLoginErr] = useState<string | null>(null);

  const [wallet, setWallet] = useState<WalletData | null>(null);
  const [walletAt, setWalletAt] = useState<number | null>(null);
  const [walletErr, setWalletErr] = useState<string | null>(null);
  const [walletBusy, setWalletBusy] = useState(false);

  const [favorites, setFavorites] = useState<QzxyFavorite[]>([]);
  const [orders, setOrders] = useState<ActiveOrder[]>([]);
  const [busySn, setBusySn] = useState<string | null>(null);
  const [result, setResult] = useState<ResultState | null>(null);
  const [confirm, setConfirm] = useState<ConfirmState | null>(null);
  const [confirmBusy, setConfirmBusy] = useState(false);
  const [bleOpen, setBleOpen] = useState(false);
  const [bleDevices, setBleDevices] = useState<BleDevice[] | null>(null);
  const [bleBusy, setBleBusy] = useState(false);
  const [bleErr, setBleErr] = useState<string | null>(null);
  const busyRef = useRef(false);
  const bleScanRef = useRef(false);

  const refreshLocal = useCallback(() => {
    setFavorites(qzxyRepo.favorites(kind));
    setOrders(qzxyRepo.activeOrders(kind));
  }, [kind]);

  // 启动：恢复会话
  useEffect(() => {
    let alive = true;
    (async () => {
      await qzxyRepo.restore();
      if (!alive) return;
      setLoggedIn(qzxyRepo.isLoggedIn());
      setPhone(qzxyRepo.telephone() ?? '');
      setReady(true);
    })();
    return () => {
      alive = false;
    };
  }, []);

  useEffect(() => {
    refreshLocal();
  }, [refreshLocal, loggedIn]);

  const controller = useMemo(
    () =>
      new ShowerController(
        qzxyRepo,
        qzxyRepo.localFor(kind),
        undefined,
        (sn) => qzxyRepo.favorites(kind).find((f) => f.snCode === sn)?.name ?? qzxyRepo.activeOrders(kind).find((o) => o.snCode === sn)?.deviceName ?? null,
        (sn) => qzxyRepo.favorites(kind).find((f) => f.snCode === sn)?.withholdMoney ?? 0,
      ),
    [kind],
  );

  const expire = useCallback(async (msg = '登录已过期，请重新登录') => {
    await qzxyRepo.expireSession();
    setLoggedIn(false);
    setLoginErr(msg);
    setWallet(null);
    setOrders([]);
    setFavorites([]);
  }, []);

  const loadWallet = useCallback(async () => {
    if (!qzxyRepo.isLoggedIn()) return;
    setWalletBusy(true);
    setWalletErr(null);
    try {
      const r = await qzxyRepo.wallet();
      if (!r.ok) {
        if (r.authExpired) {
          await expire();
        } else {
          setWalletErr(r.message || '余额获取失败');
        }
        return;
      }
      setWallet(r.data);
      setWalletAt(Date.now());
    } catch {
      setWalletErr('网络异常，余额获取失败');
    } finally {
      setWalletBusy(false);
    }
  }, [expire]);

  useEffect(() => {
    if (loggedIn) void loadWallet();
  }, [loggedIn, loadWallet]);

  const doLogin = async () => {
    if (loginBusy) return;
    setLoginErr(null);
    if (!/^\d{11}$/.test(phone.trim())) {
      setLoginErr('请输入 11 位手机号');
      return;
    }
    if (!pwd.trim()) {
      setLoginErr('请输入趣智校园登录密码');
      return;
    }
    setLoginBusy(true);
    try {
      const r = await qzxyRepo.login(phone, pwd);
      if (!r.ok) {
        setLoginErr(r.message || '登录失败');
        return;
      }
      setPwd('');
      setLoggedIn(true);
      setWallet(null);
      setWalletAt(null);
      setResult(null);
    } catch {
      setLoginErr('网络异常，请稍后重试');
    } finally {
      setLoginBusy(false);
    }
  };

  const deviceNameOf = (sn: string) => {
    const fav = qzxyRepo.favorites(kind).find((f) => f.snCode === sn);
    const ord = qzxyRepo.activeOrders(kind).find((o) => o.snCode === sn);
    return fav?.name || ord?.deviceName || '';
  };

  /** 打开确认弹窗：先查设备信息，让用户核对名称/状态后再开启。 */
  const askOpen = useCallback(
    async (snRaw: string, fallbackName?: string) => {
      const sn = parseSnCode(snRaw) ?? snRaw.trim().toUpperCase();
      if (!sn) {
        setResult({ ok: false, text: '无法识别的设备二维码' });
        return;
      }
      let info: DeviceInfo | null = null;
      let infoError: string | undefined;
      try {
        const r = await qzxyRepo.deviceInfo(sn);
        if (!r.ok) {
          if (r.authExpired) {
            await expire();
            return;
          }
          infoError = r.message || '设备信息获取失败';
        } else {
          info = r.data;
        }
      } catch {
        infoError = '网络异常，设备信息获取失败';
      }
      const detected = kindOfDeviceInfo(info);
      if (detected && detected !== kind) {
        // 自动切换到设备所属类别后再确认
        setKind(detected);
      }
      const targetKind = detected ?? kind;
      const name = info?.deviceName?.trim() || fallbackName || deviceDisplayName(null, sn);
      setConfirm({
        snCode: sn,
        name,
        info,
        infoError,
        isFavorite: qzxyRepo.favorites(targetKind).some((f) => f.snCode === sn),
      });
    },
    [kind, expire],
  );

  const doOpen = async (c: ConfirmState) => {
    if (busyRef.current) return;
    busyRef.current = true;
    setConfirmBusy(true);
    setBusySn(c.snCode);
    try {
      const outcome = await controller.open(c.snCode);
      if (outcome.kind === 'authExpired') {
        await expire();
        setConfirm(null);
        return;
      }
      if (outcome.kind === 'inUseByOthers') {
        setResult({ ok: false, text: outcome.message || '该设备正在被他人使用' });
        setConfirm(null);
        return;
      }
      if (outcome.kind === 'failed') {
        setResult({ ok: false, text: outcome.message || '开启失败' });
        setConfirm(null);
        return;
      }
      if (outcome.kind === 'unknown') {
        setResult({ ok: true, text: '网络异常，正在核对设备实际状态…' });
        const active = await controller.reconcile(c.snCode);
        setResult({ ok: active, text: active ? '设备已开启，正在出水' : '未检测到进行中的订单，请稍后再试' });
        setConfirm(null);
        refreshLocal();
        return;
      }
      // opened / resumed：保存常用设备并刷新
      const favKind = kindOfDeviceInfo(c.info) ?? kind;
      const existing = qzxyRepo.favorites(favKind).some((f) => f.snCode === c.snCode);
      if (existing || c.isFavorite || c.info) {
        qzxyRepo.addFavorite(
          {
            snCode: c.snCode,
            name: c.info?.deviceName?.trim() || c.name,
            withholdMoney: Number(c.info?.withholdMoney ?? 0) || 0,
            addedAt: qzxyRepo.favorites(favKind).find((f) => f.snCode === c.snCode)?.addedAt ?? Date.now(),
          },
          favKind,
        );
      }
      setResult({
        ok: true,
        text: outcome.kind === 'resumed' ? '你已开启过该设备，正在继续使用' : '已开启，正在出水',
      });
      setConfirm(null);
      refreshLocal();
      void loadWallet();
    } catch {
      setResult({ ok: true, text: '网络异常，正在核对设备实际状态…' });
      try {
        const active = await controller.reconcile(c.snCode);
        setResult({ ok: active, text: active ? '设备已开启，正在出水' : '未检测到进行中的订单，请稍后再试' });
      } catch {
        setResult({ ok: false, text: '核对设备状态失败，请稍后重试' });
      }
      setConfirm(null);
      refreshLocal();
    } finally {
      busyRef.current = false;
      setConfirmBusy(false);
      setBusySn(null);
    }
  };

  const doClose = async (snCode: string, orderNo = '') => {
    if (busyRef.current) return;
    busyRef.current = true;
    setBusySn(snCode);
    try {
      const outcome = await controller.close(snCode, orderNo);
      if (outcome.kind === 'authExpired') {
        await expire();
        return;
      }
      if (outcome.kind === 'failed') {
        setResult({ ok: false, text: outcome.message || '结束失败' });
        return;
      }
      if (outcome.kind === 'unknown') {
        setResult({ ok: true, text: '网络异常，正在核对设备实际状态…' });
        const active = await controller.reconcile(snCode);
        setResult({ ok: !active, text: active ? '设备仍在运行，请稍后再试' : '设备已关闭' });
        refreshLocal();
        return;
      }
      const amountText = outcome.amount != null ? `本次消费 ¥${fmtMoney(outcome.amount)}` : '本次消费以趣智账单为准';
      setResult({ ok: true, text: `已结束用水 · ${amountText}` });
      refreshLocal();
      void loadWallet();
    } catch {
      setResult({ ok: true, text: '网络异常，正在核对设备实际状态…' });
      try {
        const active = await controller.reconcile(snCode);
        setResult({ ok: !active, text: active ? '设备仍在运行，请稍后再试' : '设备已关闭' });
      } catch {
        setResult({ ok: false, text: '核对设备状态失败，请稍后重试' });
      }
      refreshLocal();
    } finally {
      busyRef.current = false;
      setBusySn(null);
    }
  };

  const doScan = async () => {
    if (busyRef.current) return;
    try {
      const text = await scanQr();
      if (!text) return;
      const sn = parseSnCode(text);
      if (!sn) {
        setResult({ ok: false, text: '无法识别的二维码，请扫描设备上的趣智校园二维码' });
        return;
      }
      const detected = classifyDeviceName(text);
      if (detected) setKind(detected);
      await askOpen(text);
    } catch (e) {
      setResult({ ok: false, text: e instanceof Error ? e.message : '扫码失败' });
    }
  };

  const startBleScan = async () => {
    if (bleScanRef.current) return;
    bleScanRef.current = true;
    setBleOpen(true);
    setBleBusy(true);
    setBleErr(null);
    setBleDevices(null);
    try {
      const r = await bleScan(8000);
      if (r.error) setBleErr(r.error);
      const wanted = kind;
      const matched = (r.devices ?? []).filter((d) => {
        const k = classifyDeviceName(d.name);
        return k === wanted || (d.name && d.name.toUpperCase().includes('KLCXKJ-WATER'));
      });
      setBleDevices(matched);
    } catch (e) {
      setBleErr(e instanceof Error ? e.message : '蓝牙搜索失败');
    } finally {
      bleScanRef.current = false;
      setBleBusy(false);
    }
  };

  const pickBle = (d: BleDevice) => {
    setBleOpen(false);
    // iOS 拿不到蓝牙 MAC，UUID 不可用作服务端设备编号，故不再把 UUID 当 SN 送去查询；
    // 改从设备名/广播厂商数据里尽力提取编号，识别不到就引导扫码。
    const sn =
      parseSnCode(d.name) ??
      extractMacFromAdvertisement({ manufacturerData: d.manufacturerData, serviceData: d.serviceData });
    if (!sn || sn.length < 6) {
      setResult({ ok: false, text: 'iOS 无法从蓝牙获取该设备编号，请使用「扫码」识别后再开启' });
      return;
    }
    void askOpen(sn, d.name);
  };

  const removeFavorite = (sn: string) => {
    qzxyRepo.removeFavorite(sn);
    setFavorites(qzxyRepo.favorites(kind));
  };

  const balance = walletTotal(wallet);
  const maskedPhone = phone.replace(/^(\d{3})\d{4}(\d{4})$/, '$1****$2');
  const favList = favorites;
  const orderList = orders;

  if (!ready) {
    return (
      <div className="tab-page">
        <div className="empty-tip">
          <span className="spinner" /> 正在读取登录状态…
        </div>
      </div>
    );
  }

  if (kind === 'water') {
    return (
      <div className="tab-page">
        <div className="page-head">
          <div className="grow">
            <h1>趣智校园</h1>
            <div className="sub">{loggedIn ? `洗澡 · 饮水 · ${maskedPhone} 已登录` : '洗澡 · 饮水'}</div>
          </div>
          {loggedIn && (
            <div className="head-actions">
              <button className="icon-btn" aria-label="刷新余额" disabled={walletBusy} onClick={() => void loadWallet()}>
                {walletBusy ? <span className="spinner" /> : '⟳'}
              </button>
            </div>
          )}
        </div>
        <div className="seg" style={{ display: 'flex', marginBottom: 12 }}>
          {(['shower', 'water'] as DeviceKind[]).map((k) => (
            <button key={k} className={kind === k ? 'on' : ''} style={{ flex: 1 }} onClick={() => setKind(k)}>
              {KIND_LABEL[k]}
            </button>
          ))}
        </div>
        <WaterAlipayCard />
      </div>
    );
  }

  if (!loggedIn) {
    return (
      <div className="tab-page">
        <div className="page-head">
          <div>
            <h1>趣智校园</h1>
            <div className="sub">洗澡 · 饮水</div>
          </div>
        </div>
        <div className="seg" style={{ display: 'flex', marginBottom: 12 }}>
          {(['shower', 'water'] as DeviceKind[]).map((k) => (
            <button key={k} className={kind === k ? 'on' : ''} style={{ flex: 1 }} onClick={() => setKind(k)}>
              {KIND_LABEL[k]}
            </button>
          ))}
        </div>
        <div className="card">
          <div className="login-hero" style={{ paddingTop: 4 }}>
            <h2 style={{ fontSize: 18 }}>登录趣智校园</h2>
            <p>使用本人在学校趣智校园的账号登录，用于快捷开启/结束洗澡设备；饮水请切到“饮水”页，走支付宝小程序。</p>
          </div>
          {loginErr && <div className="banner err">{loginErr}</div>}
          <label>手机号</label>
          <input value={phone} onChange={(e) => setPhone(e.target.value)} placeholder="请输入 11 位手机号" inputMode="numeric" />
          <label>密码</label>
          <input type="password" value={pwd} onChange={(e) => setPwd(e.target.value)} placeholder="请输入趣智校园登录密码" />
          <div style={{ marginTop: 14 }}>
            <button className="btn" disabled={loginBusy} onClick={() => void doLogin()}>
              {loginBusy ? '登录中…' : '登录'}
            </button>
          </div>
        </div>
        <div className="card flat">
          <div className="muted">登录后可扫码或选择常用设备，一键开启/结束洗澡设备，并查看账户余额。</div>
        </div>
      </div>
    );
  }

  return (
    <div className="tab-page">
      <div className="page-head">
        <div className="grow">
          <h1>趣智校园</h1>
          <div className="sub">洗澡 · 饮水 · {maskedPhone} 已登录</div>
        </div>
        <div className="head-actions">
          <button className="icon-btn" aria-label="刷新余额" disabled={walletBusy} onClick={() => void loadWallet()}>
            {walletBusy ? <span className="spinner" /> : '⟳'}
          </button>
        </div>
      </div>

      <div className="seg" style={{ display: 'flex', marginBottom: 12 }}>
        {(['shower', 'water'] as DeviceKind[]).map((k) => (
          <button key={k} className={kind === k ? 'on' : ''} style={{ flex: 1 }} onClick={() => setKind(k)}>
            {KIND_LABEL[k]}
          </button>
        ))}
      </div>

      {/* 余额卡片（压缩高度） */}
      <div className="card" style={{ padding: '13px 16px' }}>
        <div className="row between" style={{ alignItems: 'baseline' }}>
          <span className="muted" style={{ fontWeight: 600 }}>
            账户余额
          </span>
          <span className="muted">{walletAt ? `更新 ${fmtDateTime(walletAt)}` : ''}</span>
        </div>
        <div className="big-balance" style={{ fontSize: 28, marginTop: 2 }}>
          {balance != null ? `¥ ${fmtMoney(balance)}` : walletBusy ? '…' : '—'}
        </div>
        <div className="muted" style={{ marginTop: 2 }}>
          请到趣智官方 App 充值
        </div>
        {walletErr && (
          <div className="banner err" style={{ marginTop: 8, marginBottom: 0 }}>
            {walletErr}
          </div>
        )}
      </div>

      {result && (
        <div className={`banner ${result.ok ? 'ok' : 'err'}`} onClick={() => setResult(null)}>
          {result.text}
        </div>
      )}

      {/* 常用设备（放在扫码按钮上方，一点即开） */}
      <div className="card" style={{ padding: '13px 14px' }}>
        <div className="card-title" style={{ marginBottom: 8 }}>
          <span>常用{KIND_LABEL[kind]}设备</span>
          <span className="muted">{favList.length} 台</span>
        </div>
        {favList.length === 0 ? (
          <div className="muted">扫码开启一次后会自动收藏到这里。</div>
        ) : (
          <div className="fav-scroll">
            {favList.map((f) => {
              const active = orderList.find((o) => o.snCode === f.snCode);
              return (
                <button
                  key={f.snCode}
                  className="fav-card"
                  onClick={() => {
                    if (active) void doClose(f.snCode, active.orderNo);
                    else void askOpen(f.snCode, f.name ?? undefined);
                  }}
                  disabled={busySn === f.snCode}
                >
                  <span className="nm">{favoriteDisplayName(f)}</span>
                  <span className="st">{active ? '使用中 · 点此结束' : busySn === f.snCode ? '处理中…' : '点击开启'}</span>
                </button>
              );
            })}
          </div>
        )}
      </div>

      {/* 扫码 / 蓝牙 */}
      <div className="card" style={{ padding: '13px 14px' }}>
        <div className="row">
          <button className="btn" style={{ flex: 1 }} disabled={busySn != null} onClick={() => void doScan()}>
            ⛶ 扫码开启{KIND_LABEL[kind]}
          </button>
          <button className="btn plain" style={{ width: 'auto' }} disabled={busySn != null || bleBusy} onClick={() => void startBleScan()}>
            蓝牙搜索
          </button>
        </div>
      </div>

      {/* 进行中订单 */}
      {orderList.length > 0 && (
        <div className="card">
          <div className="card-title">进行中</div>
          {orderList.map((o) => (
            <div className="list-row" key={o.snCode}>
              <div className="grow">
                <div className="t">{deviceDisplayName(o.deviceName, o.snCode)}</div>
                <div className="s">
                  订单 {o.orderNo || '—'} · 开始于 {o.startedAt ? fmtDateTime(o.startedAt) : '—'}
                </div>
              </div>
              <button className="btn small danger" disabled={busySn === o.snCode} onClick={() => void doClose(o.snCode, o.orderNo)}>
                {busySn === o.snCode ? '处理中…' : '结束'}
              </button>
            </div>
          ))}
        </div>
      )}

      <div className="card flat">
        <div className="muted">
          开启前会先显示设备信息供确认；网络异常时先核对设备实际状态，不会自动重复下发开启指令。余额与扣费以趣智校园官方为准。
        </div>
      </div>

      {/* 开启确认弹窗 */}
      {confirm && (
        <div className="dialog-mask" onClick={() => !confirmBusy && setConfirm(null)}>
          <div className="dialog" onClick={(e) => e.stopPropagation()}>
            <h3>确认开启设备</h3>
            <div className="body">
              <div>
                <b>设备名称：</b>
                {confirm.name}
              </div>
              <div>
                <b>设备编号：</b>
                {confirm.snCode}
              </div>
              <div>
                <b>设备类型：</b>
                {KIND_LABEL[kindOfDeviceInfo(confirm.info) ?? kind]}
              </div>
              {confirm.info?.onlineStatusId != null && (
                <div>
                  <b>设备状态：</b>
                  {isDeviceOnline(confirm.info) ? '在线' : '离线'}
                </div>
              )}
              {confirm.info?.withholdMoney != null && Number(confirm.info.withholdMoney) > 0 && (
                <div>
                  <b>预扣金额：</b>¥{fmtMoney(Number(confirm.info.withholdMoney))}
                </div>
              )}
              {confirm.infoError && <div style={{ color: 'var(--red)', marginTop: 6 }}>{confirm.infoError}</div>}
              {confirm.info && confirm.info.onlineStatusId != null && !isDeviceOnline(confirm.info) && (
                <div style={{ color: 'var(--red)', marginTop: 6 }}>设备当前离线，暂时无法开启。</div>
              )}
              <div style={{ marginTop: 8, color: 'var(--ink3)', fontSize: 12 }}>
                请核对设备名称与位置，避免开启他人正在使用的设备。开启后将立即开始计费。
              </div>
            </div>
            <div className="actions">
              {confirm.isFavorite && (
                <button
                  className="btn plain"
                  disabled={confirmBusy}
                  onClick={() => {
                    removeFavorite(confirm.snCode);
                    setConfirm(null);
                  }}
                >
                  取消收藏
                </button>
              )}
              <button className="btn plain" disabled={confirmBusy} onClick={() => setConfirm(null)}>
                取消
              </button>
              <button
                className="btn"
                disabled={confirmBusy || (confirm.info != null && confirm.info.onlineStatusId != null && !isDeviceOnline(confirm.info))}
                onClick={() => void doOpen(confirm)}
              >
                {confirmBusy ? '开启中…' : '确认开启'}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* 蓝牙搜索结果 */}
      {bleOpen && (
        <div className="sheet-mask" onClick={() => setBleOpen(false)}>
          <div className="sheet" onClick={(e) => e.stopPropagation()}>
            <h3>附近的{KIND_LABEL[kind]}设备</h3>
            {bleBusy && (
              <div className="empty-tip">
                <span className="spinner" /> 正在搜索附近蓝牙设备（约 8 秒）…
              </div>
            )}
            {bleErr && <div className="banner err">{bleErr}</div>}
            {!bleBusy && bleDevices && bleDevices.length === 0 && (
              <div className="empty-tip">没有搜索到{KIND_LABEL[kind]}设备，请靠近设备后重试，或直接扫码。</div>
            )}
            {!bleBusy &&
              bleDevices?.map((d) => (
                <button key={d.id} className="list-row" onClick={() => pickBle(d)}>
                  <div className="grow">
                    <div className="t">{d.name || '未命名设备'}</div>
                    <div className="s">信号 {d.rssi} dBm</div>
                  </div>
                  <span className="pill blue">选择</span>
                </button>
              ))}
            <div style={{ marginTop: 12 }}>
              <button className="btn plain" onClick={() => setBleOpen(false)}>
                关闭
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

export { deviceKindOf };
