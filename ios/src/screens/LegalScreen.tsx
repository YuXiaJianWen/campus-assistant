import { useState } from 'react';
import { LEGAL_DOCS } from '../data/legal';

interface Props {
  mode: 'gate' | 'view';
  onAgree?: () => void;
  onClose?: () => void;
}

/** 首次启动同意页 / “我的”里再次查看。 */
export function LegalScreen({ mode, onAgree, onClose }: Props) {
  const [tab, setTab] = useState(0);
  const [checked, setChecked] = useState(false);
  const [declined, setDeclined] = useState(false);
  const doc = LEGAL_DOCS[tab];

  if (mode === 'gate' && declined) {
    return (
      <div className="legal-page">
        <div className="legal-scroll" style={{ display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
          <div className="legal-card" style={{ textAlign: 'center', padding: 24 }}>
            <h3 style={{ fontSize: 18, marginBottom: 8 }}>未同意协议</h3>
            <p style={{ marginBottom: 16 }}>
              需要同意《用户协议与免责声明》和《隐私政策》后才能使用本应用。不同意请直接关闭应用。
            </p>
            <button className="btn ghost" onClick={() => setDeclined(false)}>
              返回查看协议
            </button>
          </div>
        </div>
      </div>
    );
  }

  return (
    <div className="legal-page">
      <div className="legal-top">
        {mode === 'view' && (
          <button className="icon-btn" onClick={onClose} aria-label="返回">
            ‹
          </button>
        )}
        <h2>{mode === 'gate' ? '用户协议与隐私政策' : '协议与隐私政策'}</h2>
      </div>
      <div className="legal-tabs">
        <div className="seg" style={{ display: 'flex' }}>
          {LEGAL_DOCS.map((d, i) => (
            <button key={d.tabTitle} className={i === tab ? 'on' : ''} style={{ flex: 1 }} onClick={() => setTab(i)}>
              {d.tabTitle}
            </button>
          ))}
        </div>
      </div>
      <div className="legal-scroll">
        <div className="legal-card">
          <h3>{doc.title}</h3>
          <div className="meta">{doc.meta}</div>
          {doc.intro.map((p, i) => (
            <p key={i} className={p.bold ? 'b' : ''}>
              {p.text}
            </p>
          ))}
          {doc.sections.map((s) => (
            <div key={s.heading}>
              <h4>{s.heading}</h4>
              {s.paragraphs.map((p, i) => (
                <p key={i} className={p.bold ? 'b' : ''}>
                  {p.text}
                </p>
              ))}
            </div>
          ))}
        </div>
      </div>
      {mode === 'gate' ? (
        <div className="legal-bottom">
          <label className="legal-check" style={{ margin: 0 }}>
            <input type="checkbox" checked={checked} onChange={(e) => setChecked(e.target.checked)} />
            <span>我已阅读并同意《用户协议与免责声明》和《隐私政策》</span>
          </label>
          <button className="btn" disabled={!checked} onClick={onAgree}>
            同意并继续
          </button>
          <button className="btn plain" onClick={() => setDeclined(true)}>
            不同意并退出
          </button>
        </div>
      ) : (
        <div className="legal-bottom">
          <button className="btn plain" onClick={onClose}>
            关闭
          </button>
        </div>
      )}
    </div>
  );
}
