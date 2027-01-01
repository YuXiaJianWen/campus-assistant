import { useEffect, useState } from 'react';
import { eduRepo, elecRepo, qzxyRepo, APP_VERSION } from '../app/repos';
import { maskAccount, termKey, termLabel, type Term } from '../data/edu';
import { roomDisplayName } from '../data/electricity';
import { LEGAL_DOCS } from '../data/legal';
import { openExternal } from '../native';
import { fmtDateTime } from '../core/time';

interface Props {
  onOpenLegal: () => void;
  onOpenAnnouncements: () => void;
  unreadCount: number;
  onCheckUpdate: () => void;
  checkingUpdate: boolean;
  onLogout: () => void;
}

interface EduSummary {
  loggedIn: boolean;
  username: string;
  term: string;
  count: number;
  syncedAt: number | null;
}

interface QzSummary {
  loggedIn: boolean;
  phone: string;
  favorites: number;
  orders: number;
}

interface ElecSummary {
  loggedIn: boolean;
  room: string;
}

const REPO_URL = 'https://github.com/YuXiaJianWen/campus-assistant';

/** 与安卓 defaultTerm 一致：8-12 月属本学年第 1 学期，1 月属上一学年第 1 学期，2-7 月属上一学年第 2 学期。 */
function latestTerm(entryYear?: number): Term {
  void entryYear;
  const now = new Date();
  const y = now.getFullYear();
  const m = now.getMonth() + 1;
  if (m >= 8) return { xnm: String(y), xqm: '3', label: termLabel(String(y), '3') };
  if (m === 1) return { xnm: String(y - 1), xqm: '3', label: termLabel(String(y - 1), '3') };
  return { xnm: String(y - 1), xqm: '12', label: termLabel(String(y - 1), '12') };
}

function AccountCard(props: {
  icon: 'school' | 'drop' | 'bolt';
  tint: string;
  title: string;
  primary: string;
  secondary: string;
}) {
  const { icon, tint } = props;
  const path =
    icon === 'school'
      ? 'M12 3 2 8l10 5 8-4v6h2V8L12 3zM6 13.5V17c0 1.7 2.7 4 6 4s6-2.3 6-4v-3.5l-6 3-6-3z'
      : icon === 'drop'
        ? 'M12 2.5c3.3 4.3 6.5 7.2 6.5 11a6.5 6.5 0 1 1-13 0c0-3.8 3.2-6.7 6.5-11z'
        : 'M13.5 2 4 14h6.2l-1 8L19 10h-6.2l.7-8z';
  return (
    <div className="card acct-card">
      <div className="acct-icon" style={{ background: `${tint}29`, color: tint }}>
        <svg viewBox="0 0 24 24" width="21" height="21" aria-hidden="true">
          <path d={path} fill="currentColor" />
        </svg>
      </div>
      <div className="grow" style={{ minWidth: 0 }}>
        <div className="acct-title" style={{ color: tint }}>
          {props.title}
        </div>
        <div className="acct-primary">{props.primary}</div>
        <div className="acct-secondary">{props.secondary}</div>
      </div>
    </div>
  );
}

function PickupCard() {
  const [msg, setMsg] = useState<string | null>(null);
  const open = async (uri: string, name: string) => {
    setMsg(null);
    try {
      const ok = await openExternal(uri);
      if (!ok) setMsg(`当前设备无法打开${name}，请先在 App Store 安装拼多多`);
    } catch {
      setMsg(`当前设备无法打开${name}，请先在 App Store 安装拼多多`);
    }
  };
  return (
    <div className="card" style={{ padding: '13px 14px' }}>
      <div className="card-title" style={{ marginBottom: 8 }}>
        <span>取件码快捷入口</span>
        <span className="muted">拼多多</span>
      </div>
      <div className="row">
        <button
          className="btn small"
          style={{ flex: 1 }}
          onClick={() => void open('pinduoduo://com.xunmeng.pinduoduo/mdkd/package?tab=ID_CODE&entry_source=11', '拼多多身份码')}
        >
          身份码
        </button>
        <button
          className="btn small plain"
          style={{ flex: 1 }}
          onClick={() => void open('pinduoduo://com.xunmeng.pinduoduo/mdkd/package', '拼多多待取快递')}
        >
          待取快递
        </button>
      </div>
      <div className="muted" style={{ fontSize: 12, marginTop: 8 }}>
        仅跳转到拼多多取件页面，本应用不收集任何取件信息。
      </div>
      {msg && (
        <div className="banner tri" style={{ marginTop: 8, marginBottom: 0 }}>
          {msg}
        </div>
      )}
    </div>
  );
}

export function AccountScreen({
  onOpenLegal,
  onOpenAnnouncements,
  unreadCount,
  onCheckUpdate,
  checkingUpdate,
  onLogout,
}: Props) {
  const [edu, setEdu] = useState<EduSummary>({ loggedIn: false, username: '', term: '', count: 0, syncedAt: null });
  const [qz, setQz] = useState<QzSummary>({ loggedIn: false, phone: '', favorites: 0, orders: 0 });
  const [elec, setElec] = useState<ElecSummary>({ loggedIn: false, room: '' });
  const [confirm, setConfirm] = useState(false);
  const [linkErr, setLinkErr] = useState<string | null>(null);

  const openRepo = async () => {
    setLinkErr(null);
    try {
      const ok = await openExternal(REPO_URL);
      if (!ok) setLinkErr('无法打开项目主页，请检查网络或稍后重试');
    } catch {
      setLinkErr('无法打开项目主页，请检查网络或稍后重试');
    }
  };

  useEffect(() => {
    let alive = true;
    (async () => {
      const u = await eduRepo.activeUser();
      if (!alive) return;
      if (u) {
        const meta = eduRepo.meta(u);
        let term: Term | null = null;
        if (meta.lastTermKey) {
          const [xnm, xqm] = meta.lastTermKey.split('_');
          if (xnm && xqm) term = { xnm, xqm, label: termLabel(xnm, xqm) };
        }
        if (!term) term = latestTerm(meta.entryYear);
        const data = eduRepo.cached(u, term.xnm, term.xqm);
        setEdu({
          loggedIn: true,
          username: maskAccount(u),
          term: data ? `${data.yearName} ${data.termName}` : termLabel(term.xnm, term.xqm),
          count: data?.courses.length ?? 0,
          syncedAt: data?.fetchedAt ?? null,
        });
      }
      if (!alive) return;
      await qzxyRepo.restore();
      if (!alive) return;
      const ql = qzxyRepo.isLoggedIn();
      const phone = qzxyRepo.telephone() ?? '';
      const favs = qzxyRepo.favorites('shower').length + qzxyRepo.favorites('water').length;
      const ords = qzxyRepo.activeOrders('shower').length + qzxyRepo.activeOrders('water').length;
      setQz({
        loggedIn: ql,
        phone: ql ? maskAccount(phone) : '',
        favorites: favs,
        orders: ords,
      });
      await elecRepo.restore();
      if (!alive) return;
      const el = elecRepo.isLoggedIn();
      const room = elecRepo.activeRoom();
      setElec({ loggedIn: el, room: room ? roomDisplayName(room) : '' });
    })();
    return () => {
      alive = false;
    };
  }, []);

  const anyLoggedIn = edu.loggedIn || qz.loggedIn || elec.loggedIn;
  const hasUnread = unreadCount > 0;

  return (
    <div className="tab-page">
      <div className="page-head">
        <div>
          <h1>我的</h1>
        </div>
      </div>

      <AccountCard
        icon="school"
        tint="#0A84FF"
        title="教务账号"
        primary={edu.loggedIn ? edu.username : '未登录'}
        secondary={
          edu.loggedIn
            ? `当前学期：${edu.term} · 课程 ${edu.count} 门` + (edu.syncedAt ? ` · 最近同步 ${fmtDateTime(edu.syncedAt)}` : '')
            : '登录后可同步课表并在离线时查看缓存'
        }
      />

      <AccountCard
        icon="drop"
        tint="#34C759"
        title="趣智校园账号（洗澡）"
        primary={qz.loggedIn ? `已登录 · ${qz.phone}` : '未登录'}
        secondary={
          qz.loggedIn
            ? `常用设备 ${qz.favorites} 个 · 进行中订单 ${qz.orders} 个`
            : '在“趣智校园”页登录后即可使用；饮水机请在“饮水”页走支付宝小程序'
        }
      />

      <AccountCard
        icon="bolt"
        tint="#FF9F0A"
        title="易校园账号（寝室电费）"
        primary={elec.loggedIn ? '已登录' : '未登录'}
        secondary={
          elec.loggedIn
            ? elec.room
              ? `已绑定寝室：${elec.room}`
              : '尚未绑定寝室'
            : '在“电费”页使用易校园扫码登录后即可查询寝室电费与曲线'
        }
      />

      <PickupCard />

      {linkErr && <div className="banner err">{linkErr}</div>}

      <div className="section-label">关于</div>

      <div className="card list-card">
        <button className="list-row" onClick={onOpenAnnouncements}>
          <div className="grow">
            <div className="t">公告</div>
            <div className="s">{hasUnread ? `有 ${unreadCount} 条未读公告 · 点击查看全部` : '查看应用公告与通知'}</div>
          </div>
          {hasUnread && <span className="pill red">{unreadCount > 9 ? '9+' : unreadCount}</span>}
          <span className="chev">›</span>
        </button>
        <button className="list-row" disabled={checkingUpdate} onClick={onCheckUpdate}>
          <div className="grow">
            <div className="t">检查更新</div>
            <div className="s">{checkingUpdate ? '正在检查…' : `当前版本 v${APP_VERSION} · 点击检查新版本`}</div>
          </div>
          <span className="chev">›</span>
        </button>
        <button className="list-row" onClick={() => void openRepo()}>
          <div className="grow">
            <div className="t">项目主页</div>
            <div className="s">查看更新说明与问题反馈</div>
          </div>
          <span className="chev">›</span>
        </button>
      </div>

      <div className="section-label">隐私说明</div>
      <div className="card flat">
        <div className="muted" style={{ fontSize: 12.5 }}>
          · 教务、趣智校园与易校园的凭据仅加密保存在本机，不会上传到第三方。
          <br />· 本应用不包含统计上报、广告或第三方统计 SDK。
          <br />· 课表、常用设备、进行中订单、寝室电费历史等数据按账号隔离保存。
          <br />· 退出登录会清除本机该账号的全部缓存与凭据。
        </div>
      </div>

      <div className="card list-card">
        <button className="list-row" onClick={onOpenLegal}>
          <div className="grow">
            <div className="t">用户协议与隐私政策</div>
            <div className="s">查看《{LEGAL_DOCS[0].title}》与《{LEGAL_DOCS[1].title}》全文</div>
          </div>
          <span className="chev">›</span>
        </button>
      </div>

      <button className="btn danger-outline" disabled={!anyLoggedIn} onClick={() => setConfirm(true)}>
        退出全部登录并清除本机数据
      </button>

      {confirm && (
        <div className="dialog-mask" onClick={() => setConfirm(false)}>
          <div className="dialog" onClick={(e) => e.stopPropagation()}>
            <h3>退出登录</h3>
            <div className="body">
              将清除本机保存的教务、趣智校园与易校园登录凭据，以及该账号的课表缓存、常用设备、进行中订单和电费历史记录，确定退出？
            </div>
            <div className="actions">
              <button className="btn plain" onClick={() => setConfirm(false)}>
                取消
              </button>
              <button
                className="btn danger"
                onClick={() => {
                  setConfirm(false);
                  onLogout();
                }}
              >
                退出登录
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
