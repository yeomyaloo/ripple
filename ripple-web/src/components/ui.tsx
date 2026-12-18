import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import DOMPurify from 'dompurify';
import { marked } from 'marked';
import { LEVEL_LABEL, SCOPE_LABEL, type Level, type Scope } from '../api';

// ---------------------------------------------------------------- 데이터 로딩

export function useAsync<T>(fn: () => Promise<T>, deps: unknown[] = []) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const has = useRef(false);
  const run = useCallback(() => {
    setLoading(true);
    if (!has.current) setError(null);
    fn()
      .then((d) => { has.current = true; setError(null); setData(d); })
      // 이미 보던 내용이 있으면(자동 갱신 중 잠깐 끊김) 화면을 오류로 바꾸지 않고 그대로 둔다 — 끊김은 위쪽 띠로 알림
      .catch((e: Error) => { if (!has.current) setError(e.message); })
      .finally(() => setLoading(false));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps);
  useEffect(() => { run(); }, [run]);
  return { data, error, loading, reload: run };
}

/** 일정 간격으로 fn 을 부른다 — 채팅(Claude)에서 진행 중인 분석을 화면에 실시간으로 반영. 탭이 숨겨져 있으면 쉰다. */
export function usePoll(fn: () => void, ms: number, enabled = true) {
  useEffect(() => {
    if (!enabled) return;
    const t = window.setInterval(() => { if (!document.hidden) fn(); }, ms);
    return () => window.clearInterval(t);
  }, [fn, ms, enabled]);
}

/** 서버 연결 감시 — 5초마다 확인해 끊기면 화면 위쪽에 띠를 띄운다 (보던 내용은 그대로) */
export function ConnectionBanner() {
  const [down, setDown] = useState(false);
  useEffect(() => {
    const check = () => { if (!document.hidden) fetch('/api/overview', { cache: 'no-store' }).then((r) => setDown(!r.ok)).catch(() => setDown(true)); };
    const t = window.setInterval(check, 5000);
    return () => window.clearInterval(t);
  }, []);
  if (!down) return null;
  return (
    <div className="conn-banner" role="alert" data-testid="conn-banner">
      <b>화면 서버와 연결이 끊겼습니다.</b> 대시보드 검은 창이 닫혔는지 확인하고, 닫혔다면 <b>대시보드_실행.bat</b>을 다시 실행하세요. 다시 켜지면 저절로 이어집니다.
    </div>
  );
}

export function Loading({ text = '불러오는 중' }: { text?: string }) {
  return <div className="empty"><span className="spin" /> {text}</div>;
}

export function ErrorNote({ error }: { error: string }) {
  return (
    <div className="note err" data-testid="error-note">
      {error.startsWith('없는 세션') ? (
        <>
          <b>이 분석을 찾을 수 없습니다</b> — {error.replace(/^없는 세션:\s*/, '')}
          <div className="muted">지워졌거나, 지금 열려 있는 프로젝트의 분석이 아닙니다. <a href="#/">요청함으로 돌아가기</a></div>
        </>
      ) : (
        <><b>문제가 생겼습니다</b> — {error}</>
      )}
      {error.includes('Failed to fetch') && (
        <div className="muted">화면 서버가 꺼져 있습니다. 압축을 푼 폴더의 <b>대시보드_실행.bat</b>을 다시 실행하세요 (검은 창을 닫으면 꺼집니다). 명령으로는 <code>java -jar ripple-core/target/ripple.jar dashboard</code></div>
      )}
    </div>
  );
}

// ---------------------------------------------------------------- 배지

export function LevelBadge({ level, score }: { level?: Level; score?: number }) {
  if (!level) return <span className="muted">-</span>;
  return (
    <span className={`badge lv-${level}`} title={`위험도 ${LEVEL_LABEL[level]}`}>
      <span className="dot" aria-hidden />
      {LEVEL_LABEL[level]}
      {score !== undefined && <span className="muted" style={{ fontWeight: 400 }}>{score}점</span>}
    </span>
  );
}

export function ScopeBadge({ scope }: { scope?: Scope }) {
  if (!scope) return <span className="muted">-</span>;
  return <span className={`badge sc-${scope}`}>{SCOPE_LABEL[scope]}</span>;
}

export function Match({ ok, yes = '일치', no = '불일치' }: { ok: boolean; yes?: string; no?: string }) {
  return ok ? <span className="ok">✓ {yes}</span> : <span className="ng">✕ {no}</span>;
}

export function StatTile({ k, v, unit, d }: { k: string; v: ReactNode; unit?: string; d?: ReactNode }) {
  return (
    <div className="tile">
      <div className="k">{k}</div>
      <div className="v">{v}{unit && <small>{unit}</small>}</div>
      {d && <div className="d">{d}</div>}
    </div>
  );
}

export function Mini({ value, max, label }: { value: number; max: number; label?: string }) {
  const pct = max <= 0 ? 0 : Math.min(100, (value / max) * 100);
  return (
    <div className="mini">
      <div className="track"><div className="fill" style={{ width: `${pct}%` }} /></div>
      <span>{label ?? `${value}/${max}`}</span>
    </div>
  );
}

export function Range({ min, max, scaleMax }: { min: number; max: number; scaleMax: number }) {
  const l = (min / scaleMax) * 100;
  const w = Math.max(1.5, ((max - min) / scaleMax) * 100);
  return (
    <div className="range" title={`${min} ~ ${max} MD`}>
      <div className="seg" style={{ left: `${l}%`, width: `${w}%` }} />
    </div>
  );
}

// ---------------------------------------------------------------- 막대 차트 (단일 계열, 세로)

export interface Bar {
  key: string;
  label: string;
  value: number;
  soft?: boolean; // 강조하지 않을 막대 (같은 계열의 옅은 단계)
  tip: ReactNode;
  mark?: string; // 막대 위 표식 (예: ✕)
}

/** 세로 막대 — 4px 둥근 끝, 막대 사이 간격, 기준선, 점선 참조선, 막대별 hover 툴팁. */
export function ColumnChart({
  bars, height = 220, yMax, refs = [], unit = '',
}: { bars: Bar[]; height?: number; yMax?: number; refs?: { value: number; label: string }[]; unit?: string }) {
  const wrap = useRef<HTMLDivElement>(null);
  const [w, setW] = useState(600);
  const [hover, setHover] = useState<{ i: number; x: number; y: number } | null>(null);
  useEffect(() => {
    const el = wrap.current;
    if (!el) return;
    const ro = new ResizeObserver(() => setW(el.clientWidth));
    ro.observe(el);
    setW(el.clientWidth);
    return () => ro.disconnect();
  }, []);
  const pad = { l: 30, r: refs.length ? 40 : 8, t: 14, b: 26 };
  const max = yMax ?? Math.max(1, ...bars.map((b) => b.value), ...refs.map((r) => r.value)) * 1.1;
  const iw = Math.max(10, w - pad.l - pad.r);
  const ih = height - pad.t - pad.b;
  const slot = iw / Math.max(1, bars.length);
  const bw = Math.min(28, Math.max(6, slot - 6));
  const y = (v: number) => pad.t + ih - (v / max) * ih;
  const ticks = useMemo(() => {
    const step = max <= 6 ? 1 : max <= 15 ? 3 : Math.ceil(max / 5);
    const out: number[] = [];
    for (let v = 0; v <= max; v += step) out.push(v);
    return out;
  }, [max]);
  const r = 4;
  return (
    <div className="chart" ref={wrap}>
      <svg height={height} role="img" aria-label="막대 차트">
        {ticks.map((t) => (
          <g key={t}>
            {t > 0 && <line className="gridline" x1={pad.l} x2={pad.l + iw} y1={y(t)} y2={y(t)} />}
            <text className="tick" x={pad.l - 6} y={y(t) + 4} textAnchor="end">{t}</text>
          </g>
        ))}
        {refs.map((rf) => (
          <g key={rf.label}>
            <line className="ref" x1={pad.l} x2={pad.l + iw} y1={y(rf.value)} y2={y(rf.value)} />
            <text className="reflabel" x={pad.l + iw + 6} y={y(rf.value) + 4} textAnchor="start">{rf.label}</text>
          </g>
        ))}
        {bars.map((b, i) => {
          const cx = pad.l + slot * i + slot / 2;
          const top = y(b.value);
          const h = pad.t + ih - top;
          const x0 = cx - bw / 2;
          const path = h <= 0 ? '' : h < r
            ? `M${x0},${pad.t + ih} V${top} H${x0 + bw} V${pad.t + ih} Z`
            : `M${x0},${pad.t + ih} V${top + r} Q${x0},${top} ${x0 + r},${top} H${x0 + bw - r} Q${x0 + bw},${top} ${x0 + bw},${top + r} V${pad.t + ih} Z`;
          return (
            <g key={b.key}
              onMouseEnter={() => setHover({ i, x: cx, y: top })}
              onMouseLeave={() => setHover(null)}>
              <rect className="hit" x={pad.l + slot * i} y={pad.t} width={slot} height={ih} />
              {path && <path className={`bar${b.soft ? ' soft' : ''}`} d={path} />}
              {b.mark && <text className="val" x={cx} y={top - 5} textAnchor="middle" style={{ fill: 'var(--critical)', fontWeight: 700 }}>{b.mark}</text>}
              <text className="lbl" x={cx} y={height - 8} textAnchor="middle">{b.label}</text>
            </g>
          );
        })}
        <line className="baseline" x1={pad.l} x2={pad.l + iw} y1={pad.t + ih} y2={pad.t + ih} />
      </svg>
      {hover && (
        <div className="tip" style={{ left: hover.x, top: hover.y }}>
          {bars[hover.i].tip}
          {unit && <span className="sr-only">{unit}</span>}
        </div>
      )}
    </div>
  );
}

/** 가로 막대 — 위험도 요인처럼 이름이 긴 항목. */
export function HBarList({ items, max }: { items: { key: string; label: string; value: number; note?: string }[]; max: number }) {
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
      {items.map((it) => (
        <div key={it.key} title={it.note} style={{ display: 'grid', gridTemplateColumns: '120px 1fr 28px', gap: 10, alignItems: 'center' }}>
          <span className="ink2" style={{ fontSize: 12.5 }}>{it.label}</span>
          <div style={{ height: 10, background: 'var(--surface-2)', borderRadius: 5, overflow: 'hidden' }}>
            <div style={{ height: '100%', width: `${(it.value / max) * 100}%`, background: 'var(--series-1)', borderRadius: 5 }} />
          </div>
          <span className="num" style={{ fontSize: 12.5, textAlign: 'right', fontVariantNumeric: 'tabular-nums' }}>{it.value}</span>
        </div>
      ))}
    </div>
  );
}

// ---------------------------------------------------------------- Markdown

export function Markdown({ text }: { text: string }) {
  const html = useMemo(() => DOMPurify.sanitize(marked.parse(text, { async: false }) as string), [text]);
  return <div className="md" dangerouslySetInnerHTML={{ __html: html }} />;
}

/** 공수 표기 — 소수 한 자리까지만 (5.39 → 5.4, 6.0 → 6). */
export function fmtMd(v?: number | null) {
  if (v === undefined || v === null) return '-';
  const r = Math.round(v * 10) / 10;
  return Number.isInteger(r) ? String(r) : r.toFixed(1);
}

export function pct(v: number) {
  return `${Math.round(v * 100)}%`;
}

/** 긴 경로 줄이기 — 화면용 (원본은 title 로) */
export function short(p?: string | null) {
  if (!p) return p ?? '';
  return p
    .replace('src/main/java/com/example/shop/', '…/')
    .replace('src/main/resources/templates/', 'templates/')
    .replace('src/main/resources/', 'res/');
}
