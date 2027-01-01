import { useCallback, useEffect, useRef, useState } from 'react';
import { ScheduleScreen } from '../screens/ScheduleScreen';
import { QzxyScreen } from '../screens/QzxyScreen';
import { ElectricityScreen } from '../screens/ElectricityScreen';
import { AccountScreen } from '../screens/AccountScreen';
import { LegalScreen } from '../screens/LegalScreen';
import { APP_VERSION, eduRepo, elecRepo, qzxyRepo } from './repos';
import { acceptLegal, legalAccepted } from '../data/legal';
import {
  Announcement,
  fetchAnnouncements,
  markAnnouncementsRead,
  readAnnouncementIds,
  safeLink,
  unreadAnnouncements,
  visibleAnnouncements,
} from '../data/announce';
import { checkForUpdate, UpdateInfo } from '../data/update';
import { openExternal } from '../native';

type Tab = 'schedule' | 'qzxy' | 'elec' | 'account';

const TAB_LABEL: Record<Tab, string> = {
  schedule: '课表',
  qzxy: '趣智校园',
  elec: '电费',
  account: '我的',
};

function TabIcon({ tab, active }: { tab: Tab; active: boolean }) {
  const stroke = active ? 'currentColor' : 'currentColor';
  const common = {
    width: 24,
    height: 24,
    viewBox: '0 0 24 24',
    fill: 'none',
    stroke,
    strokeWidth: 1.7,
    strokeLinecap: 'round' as const,
    strokeLinejoin: 'round' as const,
  };
  if (tab === 'schedule') {
    return (
      <svg {...common}>
        <rect x="3.5" y="5" width="17" height="15" rx="3.2" />
        <path d="M3.5 10h17M8 3.5v3M16 3.5v3" />
      </svg>
    );
  }
  if (tab === 'qzxy') {
    return (
      <svg {...common}>
        <path d="M12 3.6c3.2 3.6 5.6 6.5 5.6 9.7a5.6 5.6 0 1 1-11.2 0c0-3.2 2.4-6.1 5.6-9.7Z" />
        <path d="M9.6 13.6a2.6 2.6 0 0 0 2.4 2.6" />
      </svg>
    );
  }
  if (tab === 'elec') {
    return (
      <svg {...common}>
        <path d="M13.2 2.8 5.6 13.4h5l-1 7.8 7.8-11h-5.1l.9-7.4Z" />
      </svg>
    );
  }
  return (
    <svg {...common}>
      <circle cx="12" cy="8.2" r="3.6" />
      <path d="M4.8 20c.9-3.5 3.7-5.4 7.2-5.4s6.3 1.9 7.2 5.4" />
    </svg>
  );
}

const LEVEL_LABEL: Record<Announcement['level'], string> = {
  info: '通知',
  important: '重要',
  warning: '警示',
};

function AnnouncementBody({ item, onOpenLink }: { item: Announcement; onOpenLink: (url: string) => void }) {
  const link = safeLink(item.link);
  return (
    <div className="ann-item">
      <div className="row between" style={{ alignItems: 'center' }}>
        <span className={`pill ${item.level === 'info' ? 'blue' : item.level === 'important' ? 'amber' : 'red'}`}>
          {item.pinned ? '置顶 · ' : ''}
          {LEVEL_LABEL[item.level]}
        </span>
        <span className="muted" style={{ fontSize: 12 }}>
          {item.time}
        </span>
      </div>
      <div className="ann-title">{item.title}</div>
      <div className="ann-body">{item.body}</div>
      {link && (
        <button className="link" onClick={() => onOpenLink(link)}>
          查看详情 ›
        </button>
      )}
    </div>
  );
}

export default function App() {
  const [accepted, setAccepted] = useState(() => legalAccepted());
  const [showLegalViewer, setShowLegalViewer] = useState(false);
  const [tab, setTab] = useState<Tab>('schedule');
  const [resetKey, setResetKey] = useState(0);
  const [toast, setToast] = useState<string | null>(null);
  const toastTimer = useRef<ReturnType<typeof setTimeout> | null>(null);

  const [annItems, setAnnItems] = useState<Announcement[]>([]);
  const [readIds, setReadIds] = useState<Set<string>>(() => readAnnouncementIds());
  const [annDialog, setAnnDialog] = useState<'none' | 'popup' | 'list'>('none');
  const [annLoading, setAnnLoading] = useState(false);
  const [annError, setAnnError] = useState<string | null>(null);

  const [update, setUpdate] = useState<UpdateInfo | null>(null);
  const [checking, setChecking] = useState(false);
  const [updateDialog, setUpdateDialog] = useState(false);

  const showToast = useCallback((text: string) => {
    setToast(text);
    if (toastTimer.current) clearTimeout(toastTimer.current);
    toastTimer.current = setTimeout(() => setToast(null), 2600);
  }, []);

  const runAnnounceCheck = useCallback(async (silent: boolean) => {
    if (!silent) setAnnLoading(true);
    setAnnError(null);
    try {
      const r = await fetchAnnouncements(Date.now());
      if (r.kind === 'success') {
        const now = Date.now();
        const vis = visibleAnnouncements(r.doc.items, now);
        setAnnItems(vis);
        const ids = readAnnouncementIds();
        setReadIds(new Set(ids));
        const unread = unreadAnnouncements(vis, ids);
        if (unread.length > 0 && silent) setAnnDialog('popup');
      } else if (r.kind === 'empty') {
        setAnnItems([]);
      } else {
        setAnnError(r.message);
      }
    } catch {
      setAnnError('网络异常，请稍后重试');
    } finally {
      setAnnLoading(false);
    }
  }, []);

  const runUpdateCheck = useCallback(async (silent: boolean) => {
    setChecking(true);
    try {
      const r = await checkForUpdate(APP_VERSION);
      if (r.kind === 'update') {
        setUpdate(r.info);
        // 与安卓一致：无论自动检查还是手动点击“检查更新”，发现新版本都直接弹出更新说明。
        setUpdateDialog(true);
      } else if (r.kind === 'latest') {
        if (!silent) showToast('当前已是最新版本');
      } else if (!silent) {
        showToast(r.message || '检查更新失败');
      }
    } catch {
      if (!silent) showToast('网络异常，暂时无法检查更新');
    } finally {
      setChecking(false);
    }
  }, [showToast]);

  // 打开应用：自动检查更新 + 公告（节流 30 秒，回前台时也会触发）
  const lastCheckRef = useRef(0);
  const checkAll = useCallback(
    (silent: boolean, force = false) => {
      const now = Date.now();
      if (!force && now - lastCheckRef.current < 30_000) return;
      lastCheckRef.current = now;
      void runUpdateCheck(silent);
      void runAnnounceCheck(silent);
    },
    [runUpdateCheck, runAnnounceCheck],
  );

  useEffect(() => {
    if (!accepted) return;
    checkAll(true, true);
    const onVisible = () => {
      if (document.visibilityState === 'visible') checkAll(true);
    };
    document.addEventListener('visibilitychange', onVisible);
    return () => document.removeEventListener('visibilitychange', onVisible);
  }, [accepted, checkAll]);

  const openLink = useCallback((raw: string) => {
    const url = safeLink(raw);
    if (!url) {
      showToast('链接不受信任，已阻止打开');
      return;
    }
    void openExternal(url)
      .then((ok) => {
        if (!ok) showToast('无法打开链接');
      })
      .catch(() => showToast('无法打开链接'));
  }, [showToast]);

  const closePopup = () => {
    const ids = annItems.map((a) => a.id);
    markAnnouncementsRead(ids);
    setReadIds(new Set(readAnnouncementIds()));
    setAnnDialog('none');
  };

  const logoutAll = useCallback(async () => {
    try {
      const u = await eduRepo.activeUser();
      if (u) await eduRepo.logout(u);
      await qzxyRepo.logout();
      await elecRepo.logout();
    } catch {
      /* 各仓库自身会忽略清理异常 */
    }
    setTab('schedule');
    setResetKey((k) => k + 1);
    showToast('已退出全部登录并清除本机数据');
  }, [showToast]);

  if (!accepted) {
    return (
      <LegalScreen
        mode="gate"
        onAgree={() => {
          acceptLegal();
          setAccepted(true);
        }}
      />
    );
  }

  const unreadCount = annItems.filter((a) => !readIds.has(a.id)).length;

  return (
    <div className="app-shell">
      <div className="app-main">
        <div key={`${resetKey}`}>
          {tab === 'schedule' && <ScheduleScreen />}
          {tab === 'qzxy' && <QzxyScreen />}
          {tab === 'elec' && <ElectricityScreen />}
          {tab === 'account' && (
            <AccountScreen
              onOpenLegal={() => setShowLegalViewer(true)}
              onOpenAnnouncements={() => {
                setAnnDialog('list');
                if (annItems.length === 0) void runAnnounceCheck(false);
              }}
              unreadCount={unreadCount}
              onCheckUpdate={() => void runUpdateCheck(false)}
              checkingUpdate={checking}
              onLogout={() => void logoutAll()}
            />
          )}
        </div>
      </div>

      <nav className="tabbar" aria-label="主导航">
        {(Object.keys(TAB_LABEL) as Tab[]).map((t) => (
          <button
            key={t}
            className={`tab-item ${tab === t ? 'on' : ''}`}
            aria-current={tab === t ? 'page' : undefined}
            onClick={() => setTab(t)}
          >
            <TabIcon tab={t} active={tab === t} />
            <span>{TAB_LABEL[t]}</span>
          </button>
        ))}
      </nav>

      {showLegalViewer && (
        <div className="legal-overlay">
          <LegalScreen mode="view" onClose={() => setShowLegalViewer(false)} />
        </div>
      )}

      {annDialog !== 'none' && (
        <div className="sheet-mask" onClick={() => setAnnDialog('none')}>
          <div className="sheet" onClick={(e) => e.stopPropagation()} style={{ maxHeight: '82vh' }}>
            <div className="row between" style={{ marginBottom: 8 }}>
              <h3 style={{ margin: 0 }}>{annDialog === 'popup' ? '新公告' : '公告'}</h3>
              <button
                className="btn small plain"
                style={{ width: 'auto' }}
                disabled={annLoading}
                onClick={() => void runAnnounceCheck(false)}
              >
                {annLoading ? '加载中…' : '刷新'}
              </button>
            </div>
            {annError && <div className="banner err">{annError}</div>}
            {!annError && annItems.length === 0 && (
              <div className="empty-tip">{annLoading ? '正在加载公告…' : '暂无公告'}</div>
            )}
            {annDialog === 'popup'
              ? annItems
                  .filter((a) => !readIds.has(a.id))
                  .map((a) => <AnnouncementBody key={a.id} item={a} onOpenLink={openLink} />)
              : annItems.map((a) => <AnnouncementBody key={a.id} item={a} onOpenLink={openLink} />)}
            <div style={{ marginTop: 12 }}>
              <button className="btn" onClick={closePopup}>
                {annDialog === 'popup' ? '我知道了' : '关闭'}
              </button>
            </div>
          </div>
        </div>
      )}

      {updateDialog && update && (
        <div className="dialog-mask" onClick={() => setUpdateDialog(false)}>
          <div className="dialog" onClick={(e) => e.stopPropagation()}>
            <h3>发现新版本 v{update.versionName}</h3>
            <div className="body">
              <div className="update-notes">{update.notes || '本次更新包含体验改进与问题修复。'}</div>
              <div className="muted" style={{ fontSize: 12, marginTop: 8 }}>
                iOS 版会跳转到 GitHub Release 页面下载新的安装包。
              </div>
            </div>
            <div className="actions">
              <button className="btn plain" onClick={() => setUpdateDialog(false)}>
                稍后
              </button>
              <button
                className="btn"
                onClick={() => {
                  setUpdateDialog(false);
                  void openExternal(update.htmlUrl)
                    .then((ok) => {
                      if (!ok) showToast('无法打开下载页');
                    })
                    .catch(() => showToast('无法打开下载页'));
                }}
              >
                前往下载
              </button>
            </div>
          </div>
        </div>
      )}

      {toast && (
        <div className="toast" role="status">
          {toast}
        </div>
      )}

    </div>
  );
}
