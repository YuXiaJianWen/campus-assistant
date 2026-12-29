import { useMemo, type ReactElement } from 'react';
import {
  TrendSeries,
  TrendYAxis,
  yAxisTicks,
  seriesMaxIndex,
  seriesMinIndex,
} from '../data/electricity';
import { fmtMoney } from '../core/time';

const W = 320;
const H = 176;
const L = 46;
const R = 12;
const T = 22;
const B = 28;
const PLOT_W = W - L - R;
const PLOT_H = H - T - B;

interface Pt {
  x: number;
  y: number;
  balance: number;
  capturedAt: number | null;
  label: string;
  idx: number;
}

function fmtTick(v: number): string {
  if (Math.abs(v) >= 100000) return `${(v / 10000).toFixed(0)}万`;
  if (Math.abs(v) >= 1000) return v.toFixed(0);
  if (Number.isInteger(v)) return String(v);
  return v.toFixed(1).replace(/\.0$/, '');
}

function fmtClock(ts: number): string {
  const d = new Date(ts);
  const p = (n: number) => String(n).padStart(2, '0');
  return `${p(d.getHours())}:${p(d.getMinutes())}`;
}

function fmtDay(ts: number): string {
  const d = new Date(ts);
  return `${d.getMonth() + 1}/${d.getDate()}`;
}

export function TrendChart({
  series,
  axis,
  warning,
}: {
  series: TrendSeries;
  axis: TrendYAxis;
  warning: number;
}) {
  const layout = useMemo(() => {
    const span = Math.max(axis.max - axis.min, 1e-9);
    const yOf = (v: number) => T + PLOT_H - ((v - axis.min) / span) * PLOT_H;

    // 日视图：横轴按真实时间排布；月/年视图：按桶等距排布
    let xOf: (b: TrendSeries['buckets'][number], i: number) => number;
    if (series.mode === 'day') {
      const stamps = series.buckets.filter((b) => b.capturedAt != null).map((b) => b.capturedAt as number);
      const first = stamps.length ? Math.min(...stamps) : Date.now();
      const dayStart = new Date(first);
      dayStart.setHours(0, 0, 0, 0);
      const t0 = dayStart.getTime();
      xOf = (b) => {
        const ts = b.capturedAt ?? t0;
        return L + Math.min(Math.max((ts - t0) / 86400000, 0), 1) * PLOT_W;
      };
    } else {
      const n = Math.max(series.buckets.length, 1);
      xOf = (_b, i) => L + ((i + 0.5) / n) * PLOT_W;
    }

    const pts: Pt[] = [];
    series.buckets.forEach((b, i) => {
      if (b.balance == null) return;
      pts.push({
        x: xOf(b, i),
        y: yOf(b.balance),
        balance: b.balance,
        capturedAt: b.capturedAt,
        label: b.label,
        idx: i,
      });
    });

    // 断开空档：相邻有效点索引不连续则分成新段
    const segments: Pt[][] = [];
    let cur: Pt[] = [];
    for (const p of pts) {
      if (cur.length === 0) {
        cur = [p];
      } else {
        const prev = cur[cur.length - 1];
        const contiguous = series.mode === 'day' ? true : p.idx === prev.idx + 1;
        if (contiguous) cur.push(p);
        else {
          segments.push(cur);
          cur = [p];
        }
      }
    }
    if (cur.length) segments.push(cur);

    const linePath = (seg: Pt[]) => {
      if (seg.length === 1) return '';
      let d = `M ${seg[0].x.toFixed(2)} ${seg[0].y.toFixed(2)}`;
      for (let i = 1; i < seg.length; i++) {
        const p0 = seg[i - 1];
        const p1 = seg[i];
        const mx = (p0.x + p1.x) / 2;
        d += ` C ${mx.toFixed(2)} ${p0.y.toFixed(2)}, ${mx.toFixed(2)} ${p1.y.toFixed(2)}, ${p1.x.toFixed(2)} ${p1.y.toFixed(2)}`;
      }
      return d;
    };

    const areaPath = (seg: Pt[]) => {
      if (seg.length < 2) return '';
      const baseY = T + PLOT_H;
      return `${linePath(seg)} L ${seg[seg.length - 1].x.toFixed(2)} ${baseY} L ${seg[0].x.toFixed(2)} ${baseY} Z`;
    };

    const ticks = yAxisTicks(axis).map((v) => ({ v, y: yOf(v) }));
    const warnY = yOf(Math.min(Math.max(warning, axis.min), axis.max));

    const maxIdx = seriesMaxIndex(series);
    const minIdx = seriesMinIndex(series);
    const maxPt = maxIdx != null ? pts.find((p) => p.idx === maxIdx) : undefined;
    const minPt = minIdx != null ? pts.find((p) => p.idx === minIdx) : undefined;

    // 横轴标签
    const xLabels: { x: number; text: string }[] = [];
    if (series.mode === 'day') {
      const stamps = series.buckets.filter((b) => b.capturedAt != null).map((b) => b.capturedAt as number);
      const ref = stamps.length ? new Date(Math.min(...stamps)) : new Date();
      ref.setHours(0, 0, 0, 0);
      const t0 = ref.getTime();
      for (let i = 0; i <= 4; i++) {
        const frac = i / 4;
        xLabels.push({
          x: L + frac * PLOT_W,
          text: fmtClock(t0 + frac * 86400000),
        });
      }
    } else {
      const n = series.buckets.length;
      const step = Math.max(1, Math.round(n / 5));
      for (let i = 0; i < n; i += step) {
        xLabels.push({
          x: L + ((i + 0.5) / n) * PLOT_W,
          text: series.buckets[i].label,
        });
      }
      if (n > 0) {
        const lastX = L + ((n - 0.5) / n) * PLOT_W;
        if (!xLabels.length || Math.abs(lastX - xLabels[xLabels.length - 1].x) > 28) {
          xLabels.push({ x: lastX, text: series.buckets[n - 1].label });
        }
      }
    }

    return { pts, segments, linePath, areaPath, ticks, warnY, maxPt, minPt, xLabels };
  }, [series, axis, warning]);

  const gradId = `elecGrad-${series.mode}`;

  return (
    <div className="chart-wrap">
      <svg viewBox={`0 0 ${W} ${H}`} width="100%" height="100%" role="img" aria-label="电费余额变化曲线">
        <defs>
          <linearGradient id={gradId} x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stopColor="#0A84FF" stopOpacity="0.22" />
            <stop offset="100%" stopColor="#0A84FF" stopOpacity="0" />
          </linearGradient>
        </defs>

        {/* 网格与纵轴刻度和 */}
        {layout.ticks.map((t, i) => (
          <g key={`tick-${i}`}>
            <line x1={L} x2={W - R} y1={t.y} y2={t.y} stroke="rgba(14,27,46,0.07)" strokeWidth="1" />
            <text x={L - 6} y={t.y + 3.5} textAnchor="end" fontSize="9.5" fill="#8794A8">
              {fmtTick(t.v)}
            </text>
          </g>
        ))}

        {/* 预警线 */}
        {axis.warningVisible && (
          <g>
            <line x1={L} x2={W - R} y1={layout.warnY} y2={layout.warnY} stroke="#E5484D" strokeWidth="1.2" strokeDasharray="4 3" opacity="0.85" />
            <text x={W - R - 2} y={layout.warnY - 4} textAnchor="end" fontSize="9" fill="#E5484D">
              预警 ¥{fmtMoney(warning)}
            </text>
          </g>
        )}

        {/* 面积与曲线 */}
        {layout.segments.map((seg, i) => (
          <g key={`seg-${i}`}>
            {seg.length >= 2 && <path d={layout.areaPath(seg)} fill={`url(#${gradId})`} />}
            {seg.length >= 2 && (
              <path d={layout.linePath(seg)} fill="none" stroke="#0A84FF" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" />
            )}
          </g>
        ))}

        {/* 极值点标注（避免与数值重叠：按位置上下摆放） */}
        {(() => {
          const els: ReactElement[] = [];
          const maxPt = layout.maxPt;
          const minPt = layout.minPt;
          if (maxPt && minPt && maxPt.idx === minPt.idx) {
            const above = maxPt.y > T + 14;
            const ty = above ? maxPt.y - 16 : maxPt.y + 18;
            els.push(
              <g key="same">
                <circle cx={maxPt.x} cy={maxPt.y} r="3.4" fill="#E5484D" />
                <text x={Math.min(Math.max(maxPt.x, L + 34), W - R - 34)} y={ty} textAnchor="middle" fontSize="9.5" fontWeight="600" fill="#0E1B2E">
                  最高/最低 ¥{fmtMoney(maxPt.balance)}
                </text>
              </g>,
            );
          } else {
            if (maxPt) {
              const above = maxPt.y > T + 14;
              els.push(
                <g key="max">
                  <circle cx={maxPt.x} cy={maxPt.y} r="3.4" fill="#E5484D" />
                  <text x={Math.min(Math.max(maxPt.x, L + 30), W - R - 30)} y={above ? maxPt.y - 8 : maxPt.y + 16} textAnchor="middle" fontSize="9.5" fontWeight="600" fill="#0E1B2E">
                    最高 ¥{fmtMoney(maxPt.balance)}
                  </text>
                </g>,
              );
            }
            if (minPt) {
              const above = minPt.y > T + 14;
              els.push(
                <g key="min">
                  <circle cx={minPt.x} cy={minPt.y} r="3.4" fill="#12B76A" />
                  <text x={Math.min(Math.max(minPt.x, L + 30), W - R - 30)} y={above ? minPt.y - 8 : minPt.y + 16} textAnchor="middle" fontSize="9.5" fontWeight="600" fill="#0E1B2E">
                    最低 ¥{fmtMoney(minPt.balance)}
                  </text>
                </g>,
              );
            }
          }
          return els;
        })()}

        {/* 非极值点：仅在记录较少时画小圆点 */}
        {layout.pts.length <= 16 &&
          layout.pts.map((p, i) => {
            if (p === layout.maxPt || p === layout.minPt) return null;
            return <circle key={`p-${i}`} cx={p.x} cy={p.y} r="2.4" fill="#0A84FF" stroke="#fff" strokeWidth="1.2" />;
          })}

        {/* 横轴 */}
        <line x1={L} x2={W - R} y1={T + PLOT_H} y2={T + PLOT_H} stroke="rgba(14,27,46,0.16)" strokeWidth="1" />
        {layout.xLabels.map((l, i) => (
          <text key={`xl-${i}`} x={l.x} y={H - 9} textAnchor={i === 0 ? 'start' : i === layout.xLabels.length - 1 ? 'end' : 'middle'} fontSize="9.5" fill="#8794A8">
            {l.text}
          </text>
        ))}
      </svg>
    </div>
  );
}
