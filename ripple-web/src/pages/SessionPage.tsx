import { useState } from 'react';
import { api, KIND_LABEL, SCOPE_LABEL, type KnowledgeRef, type Level, type Precedents, type Session } from '../api';
import { ErrorNote, HBarList, LevelBadge, Loading, Markdown, Match, ScopeBadge, StatTile, fmtMd, short, useAsync } from '../components/ui';
import { DecisionTable } from './LogPage';

const TABS = ['영향 범위', '계약 범위', '위험도·소요', '산출물', '정합성·확인', '하네스 기록', '분석서'] as const;
type Tab = (typeof TABS)[number];

export function SessionPage({ id }: { id: string }) {
  const s = useAsync(() => api.session(id), [id]);
  const [tab, setTab] = useState<Tab>('영향 범위');
  if (s.loading && !s.data) return <Loading />;
  if (s.error) return <ErrorNote error={s.error} />;
  if (!s.data) return null;
  const d = s.data;
  const rejectionTotal = Object.values(d.rejections).reduce((a, b) => a + b, 0);
  const done = d.phase === 'DONE';

  return (
    <>
      <div className="head">
        <div>
          <div className="muted" style={{ fontSize: 12.5 }}><a href="#/crs">CR 목록</a> › {d.crId}</div>
          <h1>{d.crId} {d.cr.title}</h1>
          <p>{d.cr.department} · 긴급도 {d.cr.urgency} · 요청 {d.cr.requestDate} · 희망 {d.cr.desiredDate || '[확인 필요]'}</p>
        </div>
        <div className="row muted" style={{ fontSize: 12 }}>
          <span>세션 <code>{d.id}</code></span>
          <span>· 모드 {d.mode}</span>
          <span>· 스펙 <code>{d.specHash}</code></span>
        </div>
      </div>

      <div className="card">
        <h2>단계 진행</h2>
        <p className="sub">{done ? '분석 완료' : `현재 ${d.phase} 단계 — 채팅 모드에서 이 세션 ID 로 이어서 제출하세요`} · 제출 {d.submissions}회 · 거부 {rejectionTotal}회</p>
        <div className="steps">
          {d.phases.map((p, i) => {
            const isDone = d.completedPhases.includes(p.id);
            const rej = d.rejections[p.id] ?? 0;
            return (
              <div key={p.id} className={`step${isDone ? ' done' : ''}${d.phase === p.id ? ' cur' : ''}${rej ? ' rej' : ''}`}
                title={`${p.name} · ${p.actor === 'AGENT' ? '에이전트' : '하네스'}${p.gates.length ? ` · 게이트 ${p.gates.join(', ')}` : ''}`}>
                <div className="n">{i + 1} {isDone ? '✓' : ''}</div>
                <div className="t">{p.id}</div>
                <div className="a">{rej ? `거부 ${rej}` : p.actor === 'AGENT' ? '에이전트' : '하네스'}</div>
              </div>
            );
          })}
        </div>
      </div>

      {!done && <CurrentInstruction phase={d.phase} rejections={d.rejectionLog} composed={d.prompts?.[d.phase]} sessionId={d.id} />}

      {done && d.risk && d.effort && d.scope && (
        <div className="tiles" style={{ marginTop: 16 }}>
          <StatTile k="계약 범위" v={<ScopeBadge scope={d.scope.decision} />} d={d.scope.requirementIds.join(', ') || '기준선 근거 없음'} />
          <StatTile k="위험도" v={<LevelBadge level={d.risk.level} score={d.risk.score} />} d="규칙 기반 (8개 요인)" />
          <StatTile k="참고 소요" v={`${fmtMd(d.effort.min)}~${fmtMd(d.effort.max)}`} unit="MD" d={d.effort.external ? '외부 연계 별도 협의' : '관리·버퍼 포함, 총액은 담당자 확정'} />
          <StatTile k="영향 항목" v={d.trace?.impacts.length ?? 0} unit="건"
            d={`신규 ${d.trace?.impacts.filter((x) => x.newItem).length ?? 0} · 제외 ${d.trace?.excluded.length ?? 0}`} />
          <StatTile k="정합성" v={d.coherence?.warnings.length ?? 0} unit="경고" d={`[확인 필요] ${d.coherence?.blanks ?? 0}건`} />
          {d.accuracy && (
            <StatTile k="정답셋 대비" v={<Match ok={d.accuracy.scopeMatch && d.accuracy.riskMatch} yes="일치" no="차이 있음" />}
              d={`범위 ${d.accuracy.scopeMatch ? '✓' : '✕'} · 위험도 ${d.accuracy.riskMatch ? '✓' : '✕'}(사람 ${d.accuracy.goldRisk}) · 영향 재현율 ${d.accuracy.impactRecall.toFixed(2)}`} />
          )}
        </div>
      )}

      <div className="tabs" role="tablist">
        {TABS.map((t) => <button key={t} role="tab" aria-selected={tab === t} className={tab === t ? 'on' : ''} onClick={() => setTab(t)}>{t}</button>)}
      </div>

      {tab === '영향 범위' && <ImpactTab d={d} />}
      {tab === '계약 범위' && <ScopeTab d={d} />}
      {tab === '위험도·소요' && <RiskTab d={d} />}
      {tab === '산출물' && <ArtifactTab d={d} />}
      {tab === '정합성·확인' && <CoherenceTab d={d} />}
      {tab === '하네스 기록' && <HarnessTab d={d} />}
      {tab === '분석서' && <ReportTab d={d} />}
    </>
  );
}

function Pending({ what }: { what: string }) {
  return <div className="card"><div className="empty">{what} 단계가 아직 끝나지 않았습니다</div></div>;
}

function ImpactTab({ d }: { d: Session }) {
  if (!d.trace) return <Pending what="TRACE" />;
  const lv = d.evidenceLevels ?? {};
  const keyOf = (k: string, t: string) => ({ SOURCE: 'sources', SQL: 'sql', SCREEN: 'screens', TABLE: 'tables', CODE: 'codes' } as Record<string, string>)[k] + ':' + t;
  const counts = { L3: 0, L2: 0, L1: 0, NEW: 0 } as Record<string, number>;
  Object.values(lv).forEach((v) => { counts[v] = (counts[v] ?? 0) + 1; });
  return (
    <div className="grid" style={{ gap: 16 }}>
      <div className="card" style={{ padding: 0 }}>
        <div style={{ padding: '14px 18px 4px' }}>
          <h2>영향 범위</h2>
          <p className="sub">근거 수준 — L3 그래프 확인 {counts.L3} · L2 줄 인용 {counts.L2} · L1 주장 {counts.L1} · 신규 {counts.NEW}. 올려 잡지 않는다(Don't round up)</p>
        </div>
        <div className="tbl-wrap">
          <table>
            <thead><tr><th>구분</th><th>대상</th><th>변경 내용</th><th>근거</th><th>수준</th></tr></thead>
            <tbody>
              {d.trace.impacts.map((im) => {
                const level = lv[keyOf(im.kind, im.target)] ?? '';
                return (
                  <tr key={im.kind + im.target}>
                    <td style={{ whiteSpace: 'nowrap' }}>{KIND_LABEL[im.kind]}{im.newItem && <span className="badge sc-NEW" style={{ marginLeft: 6 }}>신규</span>}</td>
                    <td className="mono wrap-any" title={im.target}>{short(im.target)}</td>
                    <td>{im.change}</td>
                    <td className="mono muted wrap-any" title={im.evidence ?? ''}>{im.evidence ? short(im.evidence) : (im.newItem ? '—' : '[확인 필요]')}</td>
                    <td>{level && <span className={`badge ev-${level}`}>{level}</span>}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </div>
      {d.trace.excluded.length > 0 && (
        <div className="card">
          <h2>확인 후 제외 (cleared)</h2>
          <p className="sub">필수 후보였지만 사유를 적고 제외한 곳 — 찾은 게 없음도 답</p>
          <ul className="warnlist">{d.trace.excluded.map((x) => <li key={x.target}><code>{x.target}</code><span className="ink2">{x.reason}</span></li>)}</ul>
        </div>
      )}
      {d.candidates && (
        <div className="card">
          <h2>그래프 영향 후보</h2>
          <p className="sub">INTENT 로 뽑은 후보 {d.candidates.length}개 · 필수 {d.candidates.filter((c) => c.enforced).length}개 (빠뜨리면 TRACE 거부)</p>
          <div className="tbl-wrap">
            <table>
              <thead><tr><th>필수</th><th>후보</th><th>근거</th><th>이유</th></tr></thead>
              <tbody>
                {[...d.candidates].sort((a, b) => Number(b.enforced) - Number(a.enforced)).map((c) => (
                  <tr key={c.key}>
                    <td>{c.enforced ? <span className="badge ev-L3">필수</span> : <span className="muted">—</span>}</td>
                    <td className="mono wrap-any" title={c.key} style={{ minWidth: 220 }}>{short(c.key)}</td>
                    <td className="mono muted wrap-any" title={c.evidence} style={{ minWidth: 200 }}>{short(c.evidence)}</td>
                    <td className="ink2" style={{ fontSize: 12.5 }}>{c.reasons.map(short).join(' · ')}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
}

function ScopeTab({ d }: { d: Session }) {
  return (
    <div className="grid g2">
      <div className="card">
        <h2>요청 원문</h2>
        <p className="sub">{d.cr.department} · {d.cr.requester}</p>
        <div className="quote">{d.cr.content}</div>
        <p className="ink2">요청 사유: {d.cr.reason || '[확인 필요]'}</p>
        {d.intent && (
          <dl className="kv">
            <dt>변경 유형</dt><dd><div className="chips">{d.intent.changeTypes.map((t) => <span key={t} className="chip">{t}</span>)}</div></dd>
            <dt>키워드</dt><dd><div className="chips">{d.intent.keywords.map((t) => <span key={t} className="chip">{t}</span>)}</div></dd>
            {d.intent.valueSet && <><dt>값 집합</dt><dd><code>{d.intent.valueSet}</code> + {(d.intent.newValues ?? []).join(', ')}</dd></>}
            {d.intent.policyConstant && <><dt>정책값</dt><dd><code>{d.intent.policyConstant}</code> → {d.intent.newPolicyValue ?? '[확인 필요]'}</dd></>}
            {(d.intent.externalSystems ?? []).length > 0 && <><dt>외부 연계</dt><dd>{d.intent.externalSystems!.join(', ')}</dd></>}
          </dl>
        )}
      </div>
      <div className="card">
        <h2>계약 범위 판정</h2>
        {!d.scope ? <div className="empty">SCOPE 단계 전</div> : (
          <>
            <p className="sub">요구사항 기준선 원문 인용은 게이트(QUOTE_MATCH)로 글자 그대로 검사됨</p>
            <div style={{ fontSize: 18, margin: '4px 0 10px' }}><ScopeBadge scope={d.scope.decision} /> <span className="ink2" style={{ fontSize: 13 }}>{d.scope.decision === 'IN_SCOPE' ? '추가 비용 없음' : '유상 협의'}</span></div>
            <p>{d.scope.rationale}</p>
            {d.scope.quotes.length > 0
              ? d.scope.quotes.map((q) => <div key={q.requirementId + q.text} className="quote"><b>{q.requirementId}</b>{q.text}</div>)
              : <p className="muted">관련 기준선 요구사항 없음 ({SCOPE_LABEL.NEW})</p>}
            <KnowledgeRefs refs={d.scope.knowledgeRefs} />
          </>
        )}
      </div>
    </div>
  );
}

function RiskTab({ d }: { d: Session }) {
  if (!d.risk || !d.effort) return <Pending what="RISK·EFFORT_BASIS" />;
  const e = d.effort;
  const maxLine = Math.max(...e.lines.map((l) => l.max), 0.1);
  return (
    <div className="grid g2">
      <div className="card">
        <h2>위험도 <LevelBadge level={d.risk.level} score={d.risk.score} /></h2>
        <p className="sub">8개 요인 점수 합 — 9점 이상 상, 5점 이상 중 (rules/risk-rules.yaml)</p>
        <HBarList max={3} items={d.risk.factors.map((f) => ({ key: f.id, label: f.name, value: f.score, note: f.basis }))} />
        <table style={{ marginTop: 14 }}>
          <tbody>{d.risk.factors.map((f) => <tr key={f.id}><td className="ink2" style={{ width: 120 }}>{f.name}</td><td style={{ fontSize: 12.5 }}>{f.basis}</td></tr>)}</tbody>
        </table>
      </div>
      <div className="card">
        <h2>추가 소요 참고 범위 {fmtMd(e.min)}~{fmtMd(e.max)} MD</h2>
        <p className="sub">단위값은 가정치. 도구는 범위·근거까지만, 단가와 총액은 담당자가 확정</p>
        <div className="tbl-wrap">
          <table>
            <thead><tr><th>항목</th><th>구분</th><th>범위</th><th className="num">MD</th></tr></thead>
            <tbody>
              {e.lines.map((l, i) => (
                <tr key={i}>
                  <td className="wrap-any" style={{ fontSize: 12.5 }} title={l.item}>{short(l.item)}</td>
                  <td className="muted nowrap">{l.type}</td>
                  <td style={{ width: 110 }}><div className="range"><div className="seg" style={{ left: `${(l.min / maxLine) * 100}%`, width: `${Math.max(1.5, ((l.max - l.min) / maxLine) * 100)}%` }} /></div></td>
                  <td className="num">{fmtMd(l.min)}~{fmtMd(l.max)}</td>
                </tr>
              ))}
              <tr><td><b>소계</b></td><td /><td /><td className="num">{fmtMd(e.subtotalMin)}~{fmtMd(e.subtotalMax)}</td></tr>
              <tr><td><b>참고 범위</b> (관리·버퍼 {Math.round(e.bufferMin * 100)}~{Math.round(e.bufferMax * 100)}%)</td><td /><td /><td className="num"><b>{fmtMd(e.min)}~{fmtMd(e.max)}</b></td></tr>
            </tbody>
          </table>
        </div>
        <h2 style={{ marginTop: 16 }}>역할 배분</h2>
        <table>
          <thead><tr><th>역할</th><th className="num">배분</th><th className="num">MD</th><th>단가</th><th>금액</th></tr></thead>
          <tbody>
            {e.roles.map((r) => (
              <tr key={r.id}>
                <td>{r.name}</td><td className="num">{Math.round(r.share * 100)}%</td><td className="num">{fmtMd(r.min)}~{fmtMd(r.max)}</td>
                <td className="muted">{r.unitPricePerMd ?? '[단가 입력]'}</td><td className="muted">[담당자 확정]</td>
              </tr>
            ))}
          </tbody>
        </table>
        <ul style={{ paddingLeft: 18, color: 'var(--ink-2)', fontSize: 12.5 }}>{e.basis.map((b) => <li key={b}>{b}</li>)}</ul>
      </div>
      {e.precedents && <PrecedentCard p={e.precedents} min={e.min} max={e.max} />}
    </div>
  );
}

const GAP_LABEL: Record<string, string> = { WITHIN: '참고 범위와 같은 수준', BELOW: '실적이 크게 작음', ABOVE: '실적이 크게 큼', NONE: '유사 사례 없음' };

/** 유사 과거 CR 실적 — 하네스가 지식 문서에서 자동으로 찾은 참고 사례(근거 수준 PRECEDENT). */
function PrecedentCard({ p, min, max }: { p: Precedents; min: number; max: number }) {
  const scale = Math.max(max, p.max ?? 0, 0.1) * 1.1;
  return (
    <div className="card" style={{ gridColumn: '1 / -1' }}>
      <h2>유사 과거 CR 실적 <span className={`badge ${p.gap === 'WITHIN' ? 'ev-L3' : p.gap === 'NONE' ? '' : 'ev-L1'}`}>{GAP_LABEL[p.gap]}</span></h2>
      <p className="sub">근거 수준 PRECEDENT — 하네스가 승인된 지식 문서(knowledge/past-crs)에서 BM25 로 자동 검색. 참고 범위 계산식은 바꾸지 않고 옆에 병기</p>
      {p.n === 0 ? <p className="muted">{p.note}</p> : (
        <>
          <div className="prec-scale" aria-label="참고 범위와 과거 실적 비교">
            <div className="prec-band" style={{ left: `${(min / scale) * 100}%`, width: `${((max - min) / scale) * 100}%` }} title={`참고 범위 ${fmtMd(min)}~${fmtMd(max)} MD`} />
            {p.items.filter((x) => x.actualMd != null).map((x) => (
              <div key={x.docId} className="prec-dot" style={{ left: `${((x.actualMd as number) / scale) * 100}%` }} title={`${x.docId} 실적 ${x.actualMd} MD`} />
            ))}
          </div>
          <div className="prec-legend"><span><i className="prec-band-key" />참고 범위 {fmtMd(min)}~{fmtMd(max)} MD</span><span><i className="prec-dot-key" />과거 실적</span></div>
          <div className="tbl-wrap">
            <table>
              <thead><tr><th>과거 CR</th><th className="num">실적 MD</th><th>사후 위험도</th><th className="num">반영 후 결함</th><th>회고</th><th>근거</th></tr></thead>
              <tbody>
                {p.items.map((x) => (
                  <tr key={x.docId}>
                    <td><b className="mono">{x.docId}</b> {x.title}</td>
                    <td className="num">{x.actualMd ?? '[확인 필요]'}</td>
                    <td><LevelBadge level={x.risk as Level} /></td>
                    <td className="num">{x.defectsAfter ?? '—'}</td>
                    <td style={{ fontSize: 12.5 }}>{x.lesson ?? '—'}</td>
                    <td className="mono muted" style={{ fontSize: 11.5 }}>{short(x.evidence)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <p className="ink2" style={{ fontSize: 12.5, marginTop: 8 }}>{p.note}</p>
        </>
      )}
    </div>
  );
}

function KnowledgeRefs({ refs }: { refs?: KnowledgeRef[] }) {
  if (!refs || refs.length === 0) return null;
  return (
    <>
      <p className="sub" style={{ marginTop: 10 }}>참고한 지식 문서 — 원문 일치는 게이트(KNOWLEDGE_QUOTE)로 검사됨</p>
      {refs.map((r) => (
        <div key={r.evidence + r.quote} className="quote"><b>{r.docId}</b>{r.quote} <span className="muted mono" style={{ fontSize: 11.5 }}>{r.evidence}</span>{r.use && <span className="muted"> · {r.use}</span>}</div>
      ))}
    </>
  );
}

function ArtifactTab({ d }: { d: Session }) {
  if (!d.artifacts) return <Pending what="ARTIFACT_MAP" />;
  const a = d.artifacts;
  const groups: [string, string[]][] = [
    ['요구사항 정의서', a.requirements], ['화면설계서', a.screens], ['테스트케이스', a.tcs],
    ['회귀 테스트', a.regressionTcs], ['프로그램', a.programs],
  ];
  return (
    <div className="card">
      <h2>산출물 수정 대상 ({a.rule})</h2>
      <p className="sub">범위 판정·영향 화면·RTM 으로 하네스가 규칙 계산. 결함(범위 내)은 기준선 문서를 고치지 않고 해당 TC 재수행</p>
      <table>
        <tbody>
          {groups.map(([k, v]) => (
            <tr key={k}>
              <td className="ink2" style={{ width: 140 }}>{k} <span className="muted">{v.length}</span></td>
              <td>{v.length ? <div className="chips">{v.map((x) => <span key={x} className="chip mono">{x}</span>)}</div> : <span className="muted">—</span>}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function CoherenceTab({ d }: { d: Session }) {
  return (
    <div className="grid g2">
      <div className="card">
        <h2>정합성 점검</h2>
        <p className="sub">단계 간 모순 8종 — 거부하지 않고 경고만</p>
        {!d.coherence ? <div className="empty">COHERENCE 단계 전</div>
          : d.coherence.warnings.length === 0 ? <p className="ok">✓ 단계 간 모순 없음</p>
            : <ul className="warnlist">{d.coherence.warnings.map((w) => <li key={w.code}><span className="ng">⚠ {w.code}</span><span>{w.message}</span></li>)}</ul>}
        {d.coherence && <p className="ink2" style={{ marginTop: 12 }}>[확인 필요] 빈칸 {d.coherence.blanks}건</p>}
      </div>
      <div className="card">
        <h2>확인 필요 사항</h2>
        <p className="sub">요청서만으로 알 수 없어 담당자 확인이 필요한 것</p>
        {(d.intent?.questions ?? []).length === 0 ? <p className="muted">없음</p>
          : <ul className="warnlist">{d.intent!.questions!.map((q) => <li key={q}><span className="badge">확인 필요</span><span>{q}</span></li>)}</ul>}
        {d.improve && d.improve.suggestions.length > 0 && (
          <>
            <h2 style={{ marginTop: 18 }}>개선 방향 (참고 의견)</h2>
            <ul style={{ paddingLeft: 18 }}>{d.improve.suggestions.map((s) => <li key={s.title}><b>{s.title}</b> — <span className="ink2">{s.detail}</span></li>)}</ul>
            <KnowledgeRefs refs={d.improve.knowledgeRefs} />
          </>
        )}
      </div>
    </div>
  );
}

function HarnessTab({ d }: { d: Session }) {
  return (
    <div className="grid" style={{ gap: 16 }}>
      <div className="card">
        <h2>게이트 거부 기록</h2>
        <p className="sub">거부 사유는 에이전트에게 그대로 돌아가 스스로 고쳐 다시 제출 — 거부 횟수가 하네스 지표</p>
        {d.rejectionLog.length === 0 ? <p className="ok">✓ 거부 없이 통과</p>
          : <ul className="warnlist">{d.rejectionLog.map((r, i) => <li key={i}><span className="ng">✕</span><span className="wrap-any">{r}</span></li>)}</ul>}
      </div>
      {d.prompts && Object.keys(d.prompts).length > 0 && (
        <div className="card">
          <h2>AI 에게 준 지시문</h2>
          <p className="sub">고정 지시문(ripple-spec/prompts) + 이번 CR 맥락(용어집·필수 후보·기준선 원문·계약 조항·과거 회고·거부 사유)을 하네스가 자동 조립 — 단계별 마지막 판</p>
          {Object.entries(d.prompts).map(([ph, text]) => (
            <details key={ph} className="prompt-block">
              <summary><b>{ph}</b> <span className="muted">{text.length.toLocaleString()}자{text.includes('이번 CR 맥락') ? ' · 맥락 포함' : ''}</span></summary>
              <Markdown text={text} />
            </details>
          ))}
        </div>
      )}
      <div className="card" style={{ padding: 0 }}>
        <div style={{ padding: '14px 18px 4px' }}><h2>결정 기록</h2><p className="sub">work/decisions.tsv — 한 줄 = 한 결정, 추가만(append-only)</p></div>
        <DecisionTable session={d.id} />
      </div>
    </div>
  );
}

function ReportTab({ d }: { d: Session }) {
  const r = useAsync(() => (d.phase === 'DONE' ? api.report(d.id) : Promise.resolve({ markdown: '' })), [d.id]);
  if (d.phase !== 'DONE') return <Pending what="REPORT" />;
  if (r.loading) return <Loading />;
  if (r.error) return <ErrorNote error={r.error} />;
  const download = () => {
    const blob = new Blob([r.data!.markdown], { type: 'text/markdown;charset=utf-8' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = `${d.id}.md`;
    a.click();
    URL.revokeObjectURL(a.href);
  };
  return (
    <div className="card">
      <div className="row" style={{ justifyContent: 'space-between', marginBottom: 8 }}>
        <span className="muted mono">{d.reportPath}</span>
        <button className="btn sm" onClick={download}>⤓ Markdown 받기</button>
      </div>
      <Markdown text={r.data!.markdown} />
    </div>
  );
}

function CurrentInstruction({ phase, rejections, composed, sessionId }: { phase: string; rejections: string[]; composed?: string; sessionId: string }) {
  const g = useAsync(() => api.guide(), []);
  const p = g.data?.phases.find((x) => x.id === phase);
  if (!p) return null;
  const cont = `리플(ripple MCP) 세션 ${sessionId} 을 이어서 분석해 줘. ripple_get_status(sessionId="${sessionId}") 의 instruction 대로 단계별 ripple_submit 하고, 거부되면 사유대로 고쳐 다시 내. 끝나면 ripple_get_report 로 분석서를 받아 요약해 줘.`;
  return (
    <div className="card" style={{ marginTop: 16 }}>
      <h2>지금 할 일 — {p.id} {p.name}</h2>
      <p className="sub">Claude(채팅 모드)에 아래 문구를 붙여넣으면 이어서 분석합니다. 게이트: {p.gates.join(', ') || '없음'} · <a href="#/guide">전체 지침</a></p>
      <CopyBox label="Claude 에 붙여넣기" text={cont} />
      {rejections.length > 0 && (
        <div className="note err" style={{ margin: '10px 0' }}>
          최근 거부: {rejections[rejections.length - 1]}
        </div>
      )}
      <details style={{ marginTop: 10 }}>
        <summary className="ink2" style={{ cursor: 'pointer' }}>AI 에게 줄 지시문 보기 {composed ? '(이번 CR 맥락 자동 조립)' : ''}</summary>
        <Markdown text={composed ?? p.prompt ?? ''} />
      </details>
    </div>
  );
}

export function CopyBox({ label, text }: { label: string; text: string }) {
  const [copied, setCopied] = useState(false);
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(text);
      setCopied(true);
      setTimeout(() => setCopied(false), 1500);
    } catch {
      setCopied(false);
    }
  };
  return (
    <div className="copybox">
      <pre>{text}</pre>
      <button className="btn sm primary" onClick={copy} aria-label={label}>{copied ? '✓ 복사됨' : `⧉ ${label}`}</button>
    </div>
  );
}
