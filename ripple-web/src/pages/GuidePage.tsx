import { useState } from 'react';
import { api } from '../api';
import { ErrorNote, Loading, Markdown, useAsync } from '../components/ui';

type Factor = { id: string; name: string; description?: string; score?: number; newScore?: number; alterScore?: number; steps?: { min: number; score: number }[] };

export function GuidePage() {
  const g = useAsync(() => api.guide());
  const [open, setOpen] = useState<string>('TRACE');
  if (g.loading && !g.data) return <Loading />;
  if (g.error) return <ErrorNote error={g.error} />;
  if (!g.data) return null;
  const d = g.data;
  const factors = (d.riskRules.factors ?? []) as Factor[];
  const levels = d.riskRules.levels as Record<string, number>;
  const units = d.effortReference.units as Record<string, { change: number[]; new: number[] }>;
  const scoreText = (f: Factor) => f.steps ? f.steps.map((s) => `${s.min}+ → ${s.score}`).join(', ')
    : f.newScore !== undefined ? `신설 ${f.newScore} / 변경 ${f.alterScore}` : `${f.score ?? 0}`;

  return (
    <>
      <div className="head">
        <div>
          <h1>하네스 지침</h1>
          <p>에이전트(채팅·API 모드)가 따르는 지시문과 하네스가 강제하는 게이트·규칙. 모두 <code>ripple-spec/</code> 원본 그대로 (지문 <code>{d.specHash}</code>)</p>
        </div>
      </div>

      <div className="card">
        <h2>원칙</h2>
        <div className="grid g3" style={{ marginTop: 8 }}>
          {d.principles.map((p) => (
            <div key={p.title} className="tile" style={{ boxShadow: 'none' }}>
              <b>{p.title}</b>
              <div className="ink2" style={{ fontSize: 12.5, marginTop: 4 }}>{p.how}</div>
            </div>
          ))}
        </div>
      </div>

      <div className="grid g2" style={{ marginTop: 16, gridTemplateColumns: 'minmax(0, 340px) minmax(0, 1fr)' }}>
        <div className="card" style={{ padding: 8 }}>
          {d.phases.map((p, i) => (
            <button key={p.id} onClick={() => setOpen(p.id)} className="btn"
              style={{ width: '100%', justifyContent: 'flex-start', border: 0, marginBottom: 2, background: open === p.id ? 'var(--accent-wash)' : 'transparent', color: open === p.id ? 'var(--accent-ink)' : 'inherit' }}>
              <span className="muted" style={{ width: 18 }}>{i + 1}</span>
              <b>{p.id}</b><span className="ink2">{p.name}</span>
              <span style={{ marginLeft: 'auto' }} className={`badge ${p.actor === 'AGENT' ? 'sc-CHANGE' : ''}`}>{p.actor === 'AGENT' ? '에이전트' : '하네스'}</span>
            </button>
          ))}
        </div>
        {d.phases.filter((p) => p.id === open).map((p) => (
          <div key={p.id} className="card">
            <h2>{p.id} · {p.name}</h2>
            <p className="sub">{p.actor === 'AGENT' ? '에이전트가 판단해 제출 → 게이트 검사' : '하네스가 규칙으로 자동 실행 (에이전트 제출 시 거부)'} · 산출: {p.output}</p>
            {p.gates.length > 0 && (
              <>
                <h2 style={{ fontSize: 13.5, marginTop: 12 }}>게이트</h2>
                <ul className="warnlist">{p.gates.map((x) => <li key={x}><span className="badge ev-L3">{x}</span><span className="ink2">{d.gates[x]}</span></li>)}</ul>
              </>
            )}
            {p.tools.length > 0 && (
              <>
                <h2 style={{ fontSize: 13.5, marginTop: 12 }}>사용 도구</h2>
                <div className="chips">{p.tools.map((t) => <span key={t} className="chip mono">{t}</span>)}</div>
              </>
            )}
            {p.rules && <p className="ink2" style={{ marginTop: 12 }}>규칙 파일: <code>ripple-spec/{p.rules}</code></p>}
            {p.prompt && (
              <>
                <h2 style={{ fontSize: 13.5, marginTop: 14 }}>지시문 (prompts)</h2>
                <div className="quote" style={{ background: 'var(--surface-2)' }}><Markdown text={p.prompt} /></div>
              </>
            )}
            {p.id === 'RISK' && (
              <table style={{ marginTop: 10 }}>
                <thead><tr><th>요인</th><th>점수</th><th>설명</th></tr></thead>
                <tbody>{factors.map((f) => <tr key={f.id}><td>{f.name}</td><td className="mono">{scoreText(f)}</td><td className="ink2" style={{ fontSize: 12.5 }}>{f.description ?? ''}</td></tr>)}</tbody>
                <tfoot><tr><td colSpan={3} className="muted">상 {levels.HIGH}점 이상 · 중 {levels.MEDIUM}점 이상 · 그 외 하</td></tr></tfoot>
              </table>
            )}
            {p.id === 'EFFORT_BASIS' && (
              <table style={{ marginTop: 10 }}>
                <thead><tr><th>종류</th><th className="num">수정 (MD)</th><th className="num">신규 (MD)</th></tr></thead>
                <tbody>{Object.entries(units).map(([k, v]) => <tr key={k}><td>{k}</td><td className="num">{v.change.join(' ~ ')}</td><td className="num">{v.new.join(' ~ ')}</td></tr>)}</tbody>
                <tfoot><tr><td colSpan={3} className="muted">모든 단위값은 가정치 — 팀 경험치로 보정. 단가는 비워 두고 총액은 담당자가 확정</td></tr></tfoot>
              </table>
            )}
          </div>
        ))}
      </div>

      <div className="grid g2" style={{ marginTop: 16 }}>
        <div className="card">
          <h2>시스템 지시문</h2>
          <p className="sub">모든 모드의 에이전트에 공통 적용</p>
          <Markdown text={d.systemPrompt} />
        </div>
        <div className="card">
          <h2>허용 코드값</h2>
          <p className="sub">스키마 게이트가 이 목록 밖의 값을 거부</p>
          <table>
            <tbody>
              {Object.entries(d.changeTypes).map(([k, v]) => <tr key={k}><td className="mono">{k}</td><td className="ink2">{v}</td></tr>)}
              {Object.entries(d.scopeDecisions).map(([k, v]) => <tr key={k}><td className="mono">{k}</td><td className="ink2">{v}</td></tr>)}
            </tbody>
          </table>
          <h2 style={{ marginTop: 14 }}>도구 {d.tools.length}종 (MCP·API 공통)</h2>
          <ul className="warnlist">{d.tools.map((t) => <li key={t.name}><code>{t.name}</code><span className="ink2" style={{ fontSize: 12.5 }}>{t.description}</span></li>)}</ul>
        </div>
      </div>
    </>
  );
}
