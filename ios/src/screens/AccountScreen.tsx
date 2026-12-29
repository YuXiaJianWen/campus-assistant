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

function latestTerm(entryYear?: number): Term {
  const nowYear = new Date().getFullYear();
  const y = nowYear + 1;
  void entryYear;
  return { xnm: String(y), xqm: '3', label: termLabel(String(y), '3') };
}

function PickupCard() {
  const [msg, setMsg] = useState<string | null>(null);
  const open = async (uri: string, name: string) => {
    setMsg(null);
    try {
      await openExternal(uri);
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
          <div className="sub">
            教务、趣智校园、易校园账号分开管理，凭据仅保存在本机
          </div>
        </div>
      </div>

      <div className="card">
        <div className="card-title">
          <span>教务账号</span>
          <span className="muted">{edu.loggedIn ? edu.username : '未登录'}</span>
        </div>
        <div className="muted">
          {edu.loggedIn
            ? `当前学期：${edu.term} · 课程 ${edu.count} 门` +
              (edu.syncedAt ? ` · 最近同步 ${fmtDateTime(edu.syncedAt)}` : '')
            : '登录后可同步课表并在离线时查看缓存'}
        </div>
      </div>

      <div className="card">
        <div className="card-title">
          <span>趣智校园账号（洗澡）</span>
          <span className="muted">{qz.loggedIn ? '已登录' : '未登录'}</span>
        </div>
        <div className="muted">
          {qz.loggedIn
            ? `${qz.phone} · 常用设备 ${qz.favorites} 个 · 进行中订单 ${qz.orders} 个`
            : '在“趣智校园”页登录后即可使用；饮水机请在“饮水”页打开支付宝「趣智校园」小程序'}
        </div>
      </div>

      <div className="card">
        <div className="card-title">
          <span>易校园账号（寝室电费）</span>
          <span className="muted">{elec.loggedIn ? '已登录' : '未登录'}</span>
        </div>
        <div className="muted">
          {elec.loggedIn
            ? elec.room
              ? `已绑定寝室：${elec.room}`
              : '尚未绑定寝室'
            : '在“电费”页使用易校园扫码授权后即可查询寝室电费与曲线'}
        </div>
      </div>

      <PickupCard />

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
        <button className="list-row" onClick={() => void openExternal(REPO_URL)}>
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
