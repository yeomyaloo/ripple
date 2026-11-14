import { useState } from 'react';
import { api } from '../api';
import { ErrorNote, Loading, Markdown, useAsync } from '../components/ui';
import { PHASE_HELP, actorLabel, phaseLabel } from '../words';

const CHECK_NAME: Record<string, string> = {
  CR_TEMPLATE: '요청서 형식', SCHEMA: '답 형식', TARGET_EXISTS: '대상이 실제로 있나', EVIDENCE_EXISTS: '근거 위치를 댔나',
  EVIDENCE_VALID: '근거 위치가 맞나', CANDIDATE_COVERAGE: '빠뜨린 곳 없나', REQUIREMENT_EXISTS: '요구사항이 있나',
  QUOTE_MATCH: '원문 그대로인가', SCOPE_BOUNDARY: '신규/변경 경계가 맞는가', KNOWLEDGE_QUOTE: '참고 문서 원문 그대로인가', ORDER: '순서',
};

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
          <h1>분석 규칙</h1>
          <p>리플이 CR 을 어떤 순서로, 무엇을 검사하며, 어떻게 계산하는지 — 실제로 쓰는 규칙 그대로 보여 줍니다 (규칙 버전 <code>{d.specHash}</code>)</p>
        </div>
      </div>

      <div className="card">
        <h2>6가지 원칙</h2>
        <div className="grid g3" style={{ marginTop: 8 }}>
          {d.principles.map((p) => (
            <div key={p.title} className="tile" style={{ boxShadow: 'none' }}>
              <b>{p.title}</b>
              <div className="ink2" style={{ fontSize: 12.5, marginTop: 4 }}>{p.how}</div>
            </div>
          ))}
        </div>
      </div>

      <div className="grid g2 guide-split" style={{ marginTop: 16 }}>
        <div className="card" style={{ padding: 8 }}>
          {d.phases.map((p, i) => (
            <button key={p.id} onClick={() => setOpen(p.id)} className="btn"
              style={{ width: '100%', justifyContent: 'flex-start', border: 0, marginBottom: 2, background: open === p.id ? 'var(--accent-wash)' : 'transparent', color: open === p.id ? 'var(--accent-ink)' : 'inherit' }}>
              <span className="muted" style={{ width: 18 }}>{i + 1}</span>
              <b>{phaseLabel(p.id)}</b>
              <span style={{ marginLeft: 'auto' }} className={`badge ${p.actor === 'AGENT' ? 'sc-CHANGE' : ''}`}>{actorLabel(p.actor)}</span>
            </button>
          ))}
        </div>
        {d.phases.filter((p) => p.id === open).map((p) => (
          <div key={p.id} className="card">
            <h2>{phaseLabel(p.id)} <span className="muted mono" style={{ fontSize: 11.5 }}>{p.id}</span></h2>
            <p className="sub">{PHASE_HELP[p.id]}. {p.actor === 'AGENT' ? 'AI 가 판단해 내면 리플이 아래 항목을 검사합니다' : '정해진 규칙으로 리플이 자동 계산합니다'}</p>
            {p.gates.length > 0 && (
              <>
                <h2 style={{ fontSize: 13.5, marginTop: 12 }}>리플이 자동 검사하는 것 (어기면 AI 에게 돌려보냄)</h2>
                <ul className="warnlist">{p.gates.map((x) => <li key={x}><span className="badge ev-L3" title={x}>{CHECK_NAME[x] ?? x}</span><span className="ink2">{d.gates[x]}</span></li>)}</ul>
              </>
            )}
            {p.tools.length > 0 && (
              <>
                <h2 style={{ fontSize: 13.5, marginTop: 12 }}>AI 가 쓰는 도구</h2>
                <div className="chips">{p.tools.map((t) => <span key={t} className="chip mono">{t}</span>)}</div>
              </>
            )}
            {p.rules && <p className="ink2" style={{ marginTop: 12 }}>규칙 파일: <code>ripple-spec/{p.rules}</code></p>}
            {p.prompt && (
              <>
                <details style={{ marginTop: 14 }}><summary className="ink2" style={{ cursor: 'pointer' }}>AI 에게 주는 기본 지시문 보기</summary>
                <div className="quote" style={{ background: 'var(--surface-2)' }}><Markdown text={p.prompt} /></div></details>
              </>
            )}
            {p.id === 'RISK' && (
              <table style={{ marginTop: 10 }}>
                <thead><tr><th>위험 요인</th><th>점수</th><th>설명</th></tr></thead>
                <tbody>{factors.map((f) => <tr key={f.id}><td>{f.name}</td><td className="mono">{scoreText(f)}</td><td className="ink2" style={{ fontSize: 12.5 }}>{f.description ?? ''}</td></tr>)}</tbody>
                <tfoot><tr><td colSpan={3} className="muted">상 {levels.HIGH}점 이상 · 중 {levels.MEDIUM}점 이상 · 그 외 하</td></tr></tfoot>
              </table>
            )}
            {p.id === 'EFFORT_BASIS' && (
              <table style={{ marginTop: 10 }}>
                <thead><tr><th>바꿀 곳 종류</th><th className="num">고칠 때 (사람·일)</th><th className="num">새로 만들 때</th></tr></thead>
                <tbody>{Object.entries(units).map(([k, v]) => <tr key={k}><td>{k}</td><td className="num">{v.change.join(' ~ ')}</td><td className="num">{v.new.join(' ~ ')}</td></tr>)}</tbody>
                <tfoot><tr><td colSpan={3} className="muted">지금 값은 가정치 — 팀 경험으로 맞춰 갑니다. 단가·금액은 담당자가 정합니다</td></tr></tfoot>
              </table>
            )}
          </div>
        ))}
      </div>

      <div className="grid g2" style={{ marginTop: 16 }}>
        <div className="card">
          <h2>AI 공통 지시문</h2>
          <p className="sub">모든 단계에서 AI 가 지켜야 하는 기본 규칙</p>
          <Markdown text={d.systemPrompt} />
        </div>
        <div className="card">
          <h2>변경 유형과 판정 값</h2>
          <p className="sub">AI 는 이 목록 안에서만 고를 수 있습니다</p>
          <table>
            <tbody>
              {Object.entries(d.changeTypes).map(([k, v]) => <tr key={k}><td className="mono">{k}</td><td className="ink2">{v}</td></tr>)}
              {Object.entries(d.scopeDecisions).map(([k, v]) => <tr key={k}><td className="mono">{k}</td><td className="ink2">{v}</td></tr>)}
            </tbody>
          </table>
          <h2 style={{ marginTop: 14 }}>AI 가 쓰는 도구 {d.tools.length}종</h2>
          <ul className="warnlist">{d.tools.map((t) => <li key={t.name}><code>{t.name}</code><span className="ink2" style={{ fontSize: 12.5 }}>{t.description}</span></li>)}</ul>
        </div>
      </div>
    </>
  );
}
