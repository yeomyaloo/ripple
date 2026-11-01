import { useState } from 'react';
import {
  api, KIND_KEY, KIND_LABEL, SCHEDULE_LABEL, SCOPE_LABEL, dateRange, md, type DocContext, type InfraInfo, type KnowledgeRef, type Level, type Precedents,
  type Schedule, type Scope, type Session,
} from '../api';
import { ErrorNote, HBarList, LevelBadge, Loading, Markdown, Match, ScopeBadge, StatTile, fmtMd, short, useAsync } from '../components/ui';
import { DecisionTable } from './LogPage';
import { downloadFile } from '../components/download';
import { PHASE_HELP, actorLabel, phaseLabel } from '../words';

const LEVEL_TEXT: Record<string, [string, string]> = {
  L3: ['코드 확인', '리플이 소스 코드를 분석해 그 위치가 맞다고 확인함'],
  L2: ['위치 인용', 'AI 가 파일·줄을 근거로 들었고 리플이 그 줄이 있는 것만 확인함'],
  L1: ['근거 없음', '근거 위치가 없음 — 담당자 확인 필요'],
  NEW: ['새로 만듦', '지금은 없고 새로 만들어야 하는 것'],
};

const TABS = ['영향 범위', '무상·유상', '위험도·공수', '일정', '고칠 문서', '확인 필요', '검토·승인', '처리 기록', '분석서'] as const;
type Tab = (typeof TABS)[number];

export function SessionPage({ id }: { id: string }) {
  const [ver, setVer] = useState(0);
  const s = useAsync(() => api.session(id), [id, ver]);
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
          <h1>{d.crId} {d.cr.title}{d.infra?.isInfra && <CategoryBadge infra={d.infra} />}</h1>
          <p>{d.cr.department} · 긴급도 {d.cr.urgency} · 요청 {d.cr.requestDate} · 희망 {d.cr.desiredDate || '[확인 필요]'}</p>
        </div>
        <div className="row muted" style={{ fontSize: 12 }}>
          {done && <a className="btn sm primary" href={`#/report/${encodeURIComponent(d.id)}/summary`}>고객 보고서 · PDF·엑셀 →</a>}
          {done && <ReviewBadge d={d} />}
          <span>분석 번호 <code>{d.id}</code></span>
          <span>· {d.mode === 'replay' || d.mode === 'verify' ? '시연 데이터' : d.mode === 'api' ? 'AI 자동' : d.mode === 'mcp' ? 'Claude 대화' : '대시보드'}</span>
        </div>
      </div>

      <div className="card">
        <h2>분석 진행</h2>
        <p className="sub">{done ? '분석 완료' : `지금 '${phaseLabel(d.phase)}' 단계 — Claude 대화에서 이어서 진행합니다`} · AI 답변 {d.submissions}회 · 규칙 위반으로 반려 {rejectionTotal}회</p>
        <div className="steps">
          {d.phases.map((p, i) => {
            const isDone = d.completedPhases.includes(p.id);
            const rej = d.rejections[p.id] ?? 0;
            return (
              <div key={p.id} className={`step${isDone ? ' done' : ''}${d.phase === p.id ? ' cur' : ''}${rej ? ' rej' : ''}`}
                title={`${phaseLabel(p.id)} — ${PHASE_HELP[p.id] ?? ''}`}>
                <div className="n">{i + 1} {isDone ? '✓' : ''}</div>
                <div className="t">{phaseLabel(p.id)}</div>
                <div className="a">{rej ? `반려 ${rej}` : actorLabel(p.actor)}</div>
              </div>
            );
          })}
        </div>
      </div>

      {!done && <CurrentInstruction phase={d.phase} rejections={d.rejectionLog} composed={d.prompts?.[d.phase]} sessionId={d.id} />}

      {done && d.risk && d.effort && d.scope && (
        <div className="tiles" style={{ marginTop: 16 }}>
          <StatTile k="무상·유상" v={<ScopeBadge scope={d.scope.decision} />} d={d.scope.requirementIds.length ? `근거 요구사항 ${d.scope.requirementIds.join(', ')}` : '계약된 요구사항에 없음'} />
          <StatTile k="위험도" v={<LevelBadge level={d.risk.level} score={d.risk.score} />} d={`위험 요인 ${d.risk.factors.length}가지 점수 합계로 계산`} />
          <StatTile k="예상 공수" v={`${fmtMd(d.effort.min)}~${fmtMd(d.effort.max)}`} unit="MD" d={d.effort.external ? '외부 연계 부분은 별도 협의' : '사람·일 기준, 관리 여유분 포함 — 담당자가 확정'} />
          {d.schedule?.releaseMin && (
            <StatTile k="운영 반영" v={dateRange(d.schedule.releaseMin, d.schedule.releaseMax)}
              d={`${SCHEDULE_LABEL[d.schedule.status]}${d.schedule.emergency ? ' · 긴급 변경' : ''}${d.schedule.freezeMoved ? ' · 변경 동결 영향' : ''}`} />
          )}
          {d.infra?.isInfra && (
            <StatTile k="서비스 중단" v={d.infra.downtime?.required ? d.infra.downtime.minutes : '없음'} unit={d.infra.downtime?.required ? '분' : undefined}
              d={d.infra.downtime?.required ? `운영 ${d.infra.downtime.servers.join(', ')} — 점검 시간 작업` : `운영 서버 ${d.infra.prodServers ?? 0}대를 한 대씩 작업`} />
          )}
          <StatTile k="바꿀 곳" v={d.trace?.impacts.length ?? 0} unit="곳"
            d={`새로 만들 것 ${d.trace?.impacts.filter((x) => x.newItem).length ?? 0} · 확인 후 제외 ${d.trace?.excluded.length ?? 0}`} />
          <StatTile k="점검 경고" v={d.coherence?.warnings.length ?? 0} unit="건" d={`담당자 확인이 필요한 빈칸 ${d.coherence?.blanks ?? 0}건`} />
          {d.accuracy && (
            <StatTile k="정답과 비교 (시연)" v={<Match ok={d.accuracy.scopeMatch && d.accuracy.riskMatch} yes="일치" no="차이 있음" />}
              d={`무상·유상 ${d.accuracy.scopeMatch ? '✓' : '✕'} · 위험도 ${d.accuracy.riskMatch ? '✓' : '✕'} — 담당자가 미리 정한 답과 같은지`} />
          )}
        </div>
      )}

      <div className="tabs" role="tablist">
        {TABS.map((t) => <button key={t} role="tab" aria-selected={tab === t} className={tab === t ? 'on' : ''} onClick={() => setTab(t)}>{t}</button>)}
      </div>
      {done && <TabExport id={d.id} tab={tab} />}

      {tab === '영향 범위' && <ImpactTab d={d} />}
      {tab === '무상·유상' && <ScopeTab d={d} />}
      {tab === '위험도·공수' && <RiskTab d={d} />}
      {tab === '일정' && <ScheduleTab d={d} />}
      {tab === '고칠 문서' && <ArtifactTab d={d} />}
      {tab === '확인 필요' && <CoherenceTab d={d} />}
      {tab === '검토·승인' && <ReviewTab d={d} onSaved={() => setVer((v) => v + 1)} />}
      {tab === '처리 기록' && <HarnessTab d={d} />}
      {tab === '분석서' && <ReportTab d={d} />}
    </>
  );
}

const TAB_SECTION: Record<Tab, string> = {
  '영향 범위': 'impact', '무상·유상': 'scope', '위험도·공수': 'risk', '일정': 'schedule', '고칠 문서': 'artifacts', '확인 필요': 'confirm',
  '검토·승인': 'all', '처리 기록': 'log', '분석서': 'all',
};

/** 탭별 내려받기 — 지금 보고 있는 탭 내용만 PDF·엑셀로 (맨 위에 CR 정보·상태·핵심 지표는 항상 포함). */
function TabExport({ id, tab }: { id: string; tab: Tab }) {
  const section = TAB_SECTION[tab];
  const [detail, setDetail] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const run = async (kind: 'pdf' | 'xlsx') => {
    setBusy(kind);
    setErr(null);
    try {
      await downloadFile(section === 'log' ? api.logUrl(id) : api.exportUrl(kind, id, detail, section));
    } catch (e) {
      const x = e as Error & { status?: number };
      setErr(x.status === 409 ? `${x.message} — '고객 보고서' 화면에서 인쇄로 PDF 를 저장할 수 있어요` : x.message);
    } finally {
      setBusy(null);
    }
  };
  const label = section === 'all' ? '전체 보고서' : section === 'log' ? '처리 기록' : `'${tab}'`;
  return (
    <div className="tab-export">
      <span className="ink2">⤓ {label} 내려받기</span>
      {section !== 'log' && <button className="btn sm" onClick={() => run('pdf')} disabled={!!busy}>{busy === 'pdf' ? <span className="spin" /> : null}PDF</button>}
      <button className="btn sm" onClick={() => run('xlsx')} disabled={!!busy}>{busy === 'xlsx' ? <span className="spin" /> : null}엑셀</button>
      {section !== 'log' && (
        <label className="ink2" style={{ fontSize: 12, display: 'inline-flex', gap: 4, alignItems: 'center' }}>
          <input type="checkbox" checked={detail} onChange={(e) => setDetail(e.target.checked)} /> 소스·근거 포함
        </label>
      )}
      {section !== 'log' && <a className="ink2" style={{ fontSize: 12 }} href={`#/report/${encodeURIComponent(id)}/${detail ? 'detail' : 'summary'}${section === 'all' ? '' : `/${section}`}`}>미리 보기</a>}
      {err && <span className="ng" style={{ fontSize: 12 }}>{err}</span>}
    </div>
  );
}

function ReviewBadge({ d }: { d: Session }) {
  const st = d.review?.status ?? 'DRAFT';
  const label = st === 'APPROVED' ? '확정' : st === 'REJECTED' ? '반려' : '검토 전';
  return <span className={`badge ${st === 'APPROVED' ? 'ev-L3' : st === 'REJECTED' ? 'ev-L1' : ''}`}>{label}</span>;
}

/** 담당자 검토·승인 — AI·하네스 판정을 사람이 확인·수정(사유 필수)하고 단가·확인 답변을 넣어 승인. 고객 보고서·출력에 반영. */
function ReviewTab({ d, onSaved }: { d: Session; onSaved: () => void }) {
  const rv = d.review;
  const [customer, setCustomer] = useState(rv?.customer ?? '');
  const [reviewer, setReviewer] = useState(rv?.reviewer ?? '');
  const [scope, setScope] = useState<string>(rv?.scopeDecision ?? d.scope?.decision ?? '');
  const [scopeReason, setScopeReason] = useState(rv?.scopeReason ?? '');
  const [risk, setRisk] = useState<string>(rv?.riskLevel ?? d.risk?.level ?? '');
  const [riskReason, setRiskReason] = useState(rv?.riskReason ?? '');
  const [finalMd, setFinalMd] = useState(rv?.finalMd != null ? String(rv.finalMd) : '');
  const [prices, setPrices] = useState<Record<string, string>>(
    Object.fromEntries((d.effort?.roles ?? []).map((r) => [r.id, rv?.unitPrices?.[r.id] != null ? String(rv.unitPrices[r.id]) : ''])));
  const questions = [...(d.intent?.questions ?? []), ...(((d.cr as unknown as { missingFields?: string[] }).missingFields ?? []).map((f) => `요청서 ${f} 확인`))];
  const [answers, setAnswers] = useState<Record<string, string>>(Object.fromEntries(questions.map((q) => [q, rv?.answers?.[q] ?? ''])));
  const [note, setNote] = useState(rv?.note ?? '');
  const [busy, setBusy] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [ok, setOk] = useState<string | null>(null);
  if (d.phase !== 'DONE' || !d.scope || !d.risk || !d.effort) return <Pending what="REPORT" />;

  const save = async (status: 'DRAFT' | 'APPROVED' | 'REJECTED') => {
    setBusy(status);
    setErr(null);
    setOk(null);
    try {
      const unitPrices: Record<string, number> = {};
      Object.entries(prices).forEach(([k, v]) => { if (v.trim() !== '') unitPrices[k] = Number(v.replace(/,/g, '')); });
      await api.review(d.id, {
        status, reviewer, customer, note,
        scopeDecision: scope as Scope,
        scopeReason, riskLevel: risk as 'HIGH' | 'MEDIUM' | 'LOW', riskReason,
        finalMd: finalMd.trim() === '' ? undefined : Number(finalMd),
        unitPrices,
        answers: Object.fromEntries(Object.entries(answers).filter(([, v]) => v.trim() !== '')),
      });
      setOk(status === 'APPROVED' ? '승인했습니다 — 고객 보고서가 확정본으로 출력됩니다' : status === 'REJECTED' ? '반려로 기록했습니다' : '임시 저장했습니다');
      onSaved();
    } catch (e) {
      setErr((e as Error).message);
    } finally {
      setBusy(null);
    }
  };

  const scopeChanged = scope !== d.scope.decision;
  const riskChanged = risk !== d.risk.level;
  return (
    <div className="grid g2">
      <div className="card review-form">
        <h2>담당자 검토·승인</h2>
        <p className="sub">AI·리플이 낸 결론을 확인하고, 바꾸면 이유를 남깁니다. 승인하면 고객 보고서가 '확정'으로 출력되고 모든 변경은 결정 기록에 남습니다.</p>
        <div className="two">
          <div><label>고객사</label><input value={customer} onChange={(e) => setCustomer(e.target.value)} placeholder="예: 가상 고객사" /></div>
          <div><label>검토자 (승인·반려 시 필수)</label><input value={reviewer} onChange={(e) => setReviewer(e.target.value)} placeholder="이름" /></div>
        </div>
        <div className="two">
          <div>
            <label>무상·유상 {scopeChanged && <span className="badge ev-L1">수정</span>}</label>
            <select value={scope} onChange={(e) => setScope(e.target.value)} aria-label="무상·유상">
              {Object.entries(SCOPE_LABEL).map(([k, v]) => <option key={k} value={k}>{v}{k === d.scope!.decision ? ' (분석)' : ''}</option>)}
            </select>
          </div>
          <div><label>수정 사유 {scopeChanged ? '(필수)' : ''}</label><input value={scopeReason} onChange={(e) => setScopeReason(e.target.value)} disabled={!scopeChanged} /></div>
        </div>
        <div className="two">
          <div>
            <label>위험도 {riskChanged && <span className="badge ev-L1">수정</span>}</label>
            <select value={risk} onChange={(e) => setRisk(e.target.value)} aria-label="위험도">
              {(['HIGH', 'MEDIUM', 'LOW'] as const).map((k) => <option key={k} value={k}>{({ HIGH: '상', MEDIUM: '중', LOW: '하' })[k]}{k === d.risk!.level ? ` (규칙 ${d.risk!.score}점)` : ''}</option>)}
            </select>
          </div>
          <div><label>수정 사유 {riskChanged ? '(필수)' : ''}</label><input value={riskReason} onChange={(e) => setRiskReason(e.target.value)} disabled={!riskChanged} /></div>
        </div>
        <label>확정 공수 MD (비우면 참고 범위 {fmtMd(d.effort.min)}~{fmtMd(d.effort.max)} 그대로)</label>
        <input value={finalMd} onChange={(e) => setFinalMd(e.target.value)} inputMode="decimal" placeholder="예: 10" aria-label="확정 공수" />
        <div className="row" style={{ alignItems: 'baseline', marginTop: 12 }}>
          <label style={{ margin: 0 }}>역할별 단가 (원/MD) — 넣으면 금액 계산</label>
          {d.rateReference?.unitPrices && (
            <button type="button" className="btn sm" style={{ marginLeft: 'auto' }} title={`출처: ${d.rateReference.source ?? '계약 단가표'} — 확인 후 저장해야 확정`}
              onClick={() => setPrices(Object.fromEntries(d.effort!.roles.map((r) => [r.id, d.rateReference?.unitPrices?.[r.id] != null
                ? String(d.rateReference.unitPrices[r.id]) : (prices[r.id] ?? '')])))}>계약 단가 불러오기</button>
          )}
        </div>
        <div className="prices">
          {d.effort.roles.map((r) => (
            <input key={r.id} value={prices[r.id] ?? ''} onChange={(e) => setPrices({ ...prices, [r.id]: e.target.value })}
              inputMode="numeric" placeholder={`${r.name} ${Math.round(r.share * 100)}%`} aria-label={`${r.name} 단가`} />
          ))}
        </div>
        <label>메모 (보고서 '확인·승인'에 표시)</label>
        <textarea value={note} onChange={(e) => setNote(e.target.value)} />
        <div className="row" style={{ marginTop: 14 }}>
          <button className="btn" onClick={() => save('DRAFT')} disabled={!!busy}>{busy === 'DRAFT' ? <span className="spin" /> : null} 임시 저장</button>
          <button className="btn primary" onClick={() => save('APPROVED')} disabled={!!busy}>{busy === 'APPROVED' ? <span className="spin" /> : '✓'} 승인</button>
          <button className="btn" onClick={() => save('REJECTED')} disabled={!!busy}>{busy === 'REJECTED' ? <span className="spin" /> : '✕'} 반려</button>
          <a className="btn sm" style={{ marginLeft: 'auto' }} href={`#/report/${encodeURIComponent(d.id)}/summary`}>고객 보고서 보기 →</a>
        </div>
        {err && <div style={{ marginTop: 10 }}><ErrorNote error={err} /></div>}
        {ok && <div className="note okn" style={{ marginTop: 10 }}>✓ {ok}</div>}
      </div>
      <div className="card review-form">
        <h2>확인 요청 사항 {questions.length}건</h2>
        <p className="sub">고객·요청 부서에 확인한 답을 적으면 보고서에 함께 나갑니다. 비우면 [확인 필요]로 표시</p>
        {questions.length === 0 ? <p className="muted">없음</p> : questions.map((q) => (
          <div key={q}>
            <label>{q}</label>
            <input value={answers[q] ?? ''} onChange={(e) => setAnswers({ ...answers, [q]: e.target.value })} aria-label={q} />
          </div>
        ))}
        <h2 style={{ marginTop: 18 }}>검토 이력</h2>
        {!rv || rv.history.length === 0 ? <p className="muted">아직 없음</p> : (
          <ul className="warnlist">
            {rv.history.slice().reverse().map((h, i) => (
              <li key={i}><span className={`badge ${h.status === 'APPROVED' ? 'ev-L3' : h.status === 'REJECTED' ? 'ev-L1' : ''}`}>{h.status === 'APPROVED' ? '승인' : h.status === 'REJECTED' ? '반려' : '저장'}</span>
                <span className="ink2">{h.at} · {h.reviewer || '—'} · {h.changes || '판정 유지'}</span></li>
            ))}
          </ul>
        )}
      </div>
    </div>
  );
}

function Pending({ what }: { what: string }) {
  return <div className="card"><div className="empty">'{phaseLabel(what)}' 단계가 아직 끝나지 않았습니다</div></div>;
}

function ImpactTab({ d }: { d: Session }) {
  if (!d.trace) return <Pending what="TRACE" />;
  const lv = d.evidenceLevels ?? {};
  const keyOf = (k: string, t: string) => (KIND_KEY as Record<string, string>)[k] + ':' + t;
  const counts = { L3: 0, L2: 0, L1: 0, NEW: 0 } as Record<string, number>;
  Object.values(lv).forEach((v) => { counts[v] = (counts[v] ?? 0) + 1; });
  return (
    <div className="grid" style={{ gap: 16 }}>
      <div className="card" style={{ padding: 0 }}>
        <div style={{ padding: '14px 18px 4px' }}>
          <h2>영향 범위</h2>
          <p className="sub">요청 때문에 바꿔야 하는 화면·프로그램·DB{d.infra?.isInfra ? '·서버·인프라 구성요소·방화벽 정책' : ''} 입니다. '확인 수준'은 이 위치가 맞다는 근거가 얼마나 확실한지 — 코드 확인 {counts.L3} · 위치 인용 {counts.L2} · 근거 없음 {counts.L1} · 새로 만듦 {counts.NEW}</p>
        </div>
        <div className="tbl-wrap">
          <table>
            <thead><tr><th>구분</th><th>대상</th><th>바꿀 내용</th><th>근거 위치</th><th>확인 수준</th></tr></thead>
            <tbody>
              {d.trace.impacts.map((im) => {
                const level = lv[keyOf(im.kind, im.target)] ?? '';
                return (
                  <tr key={im.kind + im.target}>
                    <td style={{ whiteSpace: 'nowrap' }}>{KIND_LABEL[im.kind]}{im.newItem && <span className="badge sc-NEW" style={{ marginLeft: 6 }}>신규</span>}</td>
                    <td className="mono wrap-any" title={im.target}>{short(im.target)}</td>
                    <td>{im.change}</td>
                    <td className="mono muted wrap-any" title={im.evidence ?? ''}>{im.evidence ? short(im.evidence) : (im.newItem ? '—' : '[확인 필요]')}</td>
                    <td>{level && <span className={`badge ev-${level}`} title={LEVEL_TEXT[level]?.[1]}>{LEVEL_TEXT[level]?.[0] ?? level}</span>}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </div>
      {d.infra?.isInfra && <InfraCard infra={d.infra} />}
      {d.context && <ContextCards ctx={d.context} />}
      {d.trace.excluded.length > 0 && (
        <div className="card">
          <h2>살펴봤지만 바꾸지 않는 곳</h2>
          <p className="sub">'꼭 고쳐야 함' 후보였지만 확인해 보니 바꿀 필요가 없어 이유를 적고 뺀 곳</p>
          <ul className="warnlist">{d.trace.excluded.map((x) => <li key={x.target}><code>{x.target}</code><span className="ink2">{x.reason}</span></li>)}</ul>
        </div>
      )}
      {d.candidates && (
        <div className="card">
          <h2>리플이 {d.infra?.isInfra ? '코드·운영 환경 목록' : '코드'}에서 찾은 후보</h2>
          <p className="sub">{d.infra?.isInfra ? '소스 코드와 운영 환경 구성 목록(서버·구성요소·방화벽)을' : '소스 코드를'} 분석해 '바뀔 수 있는 곳' {d.candidates.length}곳을 찾았습니다. 그중 '꼭 고쳐야 함' {d.candidates.filter((c) => c.enforced).length}곳은 AI 가 빠뜨리면 리플이 반려합니다</p>
          <div className="tbl-wrap">
            <table>
              <thead><tr><th>꼭 고쳐야 함</th><th>후보</th><th>근거 위치</th><th>찾은 이유</th></tr></thead>
              <tbody>
                {[...d.candidates].sort((a, b) => Number(b.enforced) - Number(a.enforced)).map((c) => (
                  <tr key={c.key}>
                    <td>{c.enforced ? <span className="badge ev-L3">꼭</span> : <span className="muted">—</span>}</td>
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
        <h2>무상·유상 판정</h2>
        {!d.scope ? <div className="empty">'무상·유상 판정' 단계 전</div> : (
          <>
            <p className="sub">계약된 요구사항 문장을 그대로 인용해 판단합니다. 리플이 원문과 한 글자라도 다르면 받아 주지 않습니다</p>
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
        <p className="sub">위험 요인 {d.risk.factors.length}가지 점수를 더해 9점 이상이면 상, 5점 이상이면 중으로 리플이 계산합니다{d.infra?.isInfra ? '' : ' (인프라 요인은 앱 요청이면 0점)'}</p>
        <HBarList max={3} items={d.risk.factors.map((f) => ({ key: f.id, label: f.name, value: f.score, note: f.basis }))} />
        <table style={{ marginTop: 14 }}>
          <tbody>{d.risk.factors.map((f) => <tr key={f.id}><td className="ink2" style={{ width: 120 }}>{f.name}</td><td style={{ fontSize: 12.5 }}>{f.basis}</td></tr>)}</tbody>
        </table>
      </div>
      <div className="card">
        <h2>예상 공수 {fmtMd(e.min)}~{fmtMd(e.max)} MD (사람·일)</h2>
        <p className="sub">바꿀 곳마다 정해 둔 기준 공수를 더한 참고 범위입니다. 단가와 금액은 '검토·승인' 탭에서 담당자가 넣습니다</p>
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
        {((e.externalCosts?.length ?? 0) > 0 || (e.offHours?.max ?? 0) > 0) && (
          <>
            <h2 style={{ marginTop: 16 }}>공수 외 비용</h2>
            <p className="sub">금액은 비워 둡니다 — 고객사 부담 여부·견적은 담당자가 확인</p>
            <ul className="warnlist">
              {e.externalCosts?.map((c) => <li key={c}><span className="badge">확인 필요</span><span className="ink2">{c}</span></li>)}
              {(e.offHours?.max ?? 0) > 0 && <li><span className="badge">야간·휴일</span><span className="ink2">{e.offHours?.note}</span></li>}
            </ul>
          </>
        )}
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
      <p className="sub">예전에 비슷했던 요청이 실제로 며칠 걸렸고 어떤 문제가 있었는지, 리플이 과거 기록에서 자동으로 찾아 함께 보여 줍니다 (계산된 공수는 그대로 두고 참고용)</p>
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
      <p className="sub" style={{ marginTop: 10 }}>참고한 문서(계약서·회의록·과거 CR) — 원문과 같은지 리플이 확인함</p>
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
      <h2>고쳐야 할 문서</h2>
      <p className="sub">바뀌는 화면·요구사항에 연결된 문서를 리플이 찾았습니다. 결함 수정(무상)이면 문서는 그대로 두고 테스트만 다시 합니다</p>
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
        <h2>앞뒤 점검</h2>
        <p className="sub">결과끼리 서로 맞지 않는 곳(예: 위험도 상인데 공수가 너무 적음)을 리플이 찾아 알려 줍니다</p>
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
        <h2>AI 답변 반려 기록</h2>
        <p className="sub">AI 답이 규칙에 어긋나면 리플이 이유와 함께 돌려보내고, AI 가 고쳐서 다시 냅니다</p>
        {d.rejectionLog.length === 0 ? <p className="ok">✓ 반려 없이 통과</p>
          : <ul className="warnlist">{d.rejectionLog.map((r, i) => <li key={i}><span className="ng">✕</span><span className="wrap-any">{r}</span></li>)}</ul>}
      </div>
      {d.prompts && Object.keys(d.prompts).length > 0 && (
        <div className="card">
          <h2>AI 에게 준 지시문</h2>
          <p className="sub">기본 지시문 + 이번 CR 에 맞춰 리플이 붙인 자료(용어집·필수 후보·기준선 원문·계약 조항·과거 회고·거부 사유)을 하네스가 자동 조립 — 단계별 마지막 판</p>
          {Object.entries(d.prompts).map(([ph, text]) => (
            <details key={ph} className="prompt-block">
              <summary><b>{ph}</b> <span className="muted">{text.length.toLocaleString()}자{text.includes('이번 CR 맥락') ? ' · 맥락 포함' : ''}</span></summary>
              <Markdown text={text} />
            </details>
          ))}
        </div>
      )}
      <div className="card" style={{ padding: 0 }}>
        <div style={{ padding: '14px 18px 4px' }}><h2>처리 기록</h2><p className="sub">누가 언제 무엇을 했는지 — 지우거나 고칠 수 없게 쌓기만 합니다</p></div>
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
      <h2>지금 할 일 — {phaseLabel(p.id)}</h2>
      <p className="sub">{PHASE_HELP[p.id]}. Claude 대화창에 아래 문구를 붙여넣으면 이어서 분석합니다 · <a href="#/guide">전체 지침</a></p>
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

function CategoryBadge({ infra }: { infra: InfraInfo }) {
  return (
    <span className={`badge ${infra.category === 'SECURITY' ? 'cat-SEC' : 'cat-INF'}`} style={{ marginLeft: 10, verticalAlign: 'middle', fontSize: 12.5 }}
      title={infra.natureLabel ? `작업 성격: ${infra.natureLabel}` : ''}>
      {infra.categoryLabel}{infra.withApp ? ' + 앱' : ''}{infra.severity ? ` · ${infra.severity}` : ''}
    </span>
  );
}

/** 운영 환경 영향 — 서버별 작업 방식·서비스 중단 (리플이 구성 목록의 이중화 정보로 계산). */
function InfraCard({ infra }: { infra: InfraInfo }) {
  const dt = infra.downtime;
  return (
    <div className="card">
      <h2>운영 환경 영향 {dt?.required ? <span className="badge ev-L1">서비스 중단 약 {dt.minutes}분</span> : <span className="badge ev-L3">서비스 중단 없음</span>}</h2>
      <p className="sub">
        {dt?.note} · 작업 서버 {infra.servers?.length ?? 0}대 (운영 {infra.prodServers ?? 0} · 개발·검증 {infra.otherServers ?? 0})
        {infra.appCoupled ? ' · 앱과 묶인 구성요소라 앱 재빌드·회귀 시험 필요' : ''}
      </p>
      {(infra.eosPassed?.length ?? 0) > 0 && (
        <p className="sub" style={{ color: 'var(--critical)' }}>지원 종료(EOS) 지난 구성요소: {infra.eosPassed?.join(', ')}</p>
      )}
      {(infra.servers?.length ?? 0) > 0 && (
        <div className="tbl-wrap">
          <table>
            <thead><tr><th>서버</th><th>환경</th><th>역할</th><th>작업</th><th>바뀌는 구성요소</th><th>작업 방식</th><th className="num">중단(분)</th></tr></thead>
            <tbody>
              {infra.servers?.map((x) => (
                <tr key={x.id}>
                  <td className="mono nowrap">{x.id}{x.isNew && <span className="badge sc-NEW" style={{ marginLeft: 6 }}>신규</span>}</td>
                  <td><span className={`badge env-${x.env}`}>{x.env === 'PRD' ? '운영' : x.env === 'STG' ? '검증' : x.env === 'DEV' ? '개발' : x.env}</span></td>
                  <td className="muted nowrap">{x.role}</td>
                  <td className="nowrap">{x.actionLabel}</td>
                  <td className="mono" style={{ fontSize: 12 }}>{x.changed.join(', ') || '—'}</td>
                  <td style={{ fontSize: 12.5 }}>{x.method}</td>
                  <td className="num">{x.downtimeMinutes || '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {(infra.network?.length ?? 0) > 0 && (
        <div className="tbl-wrap" style={{ marginTop: 12 }}>
          <table>
            <thead><tr><th>방화벽 정책</th><th>환경</th><th>용도</th><th>변경</th></tr></thead>
            <tbody>
              {infra.network?.map((n) => (
                <tr key={n.id}><td className="mono nowrap">{n.id}{n.isNew && <span className="badge sc-NEW" style={{ marginLeft: 6 }}>신규</span>}</td>
                  <td>{n.env}</td><td style={{ fontSize: 12.5 }}>{n.purpose}</td><td style={{ fontSize: 12.5 }}>{n.change}</td></tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}

const STATUS_CLASS: Record<string, string> = { OK: 'ev-L3', TIGHT: 'sc-CHANGE', LATE: 'ev-L1', NONE: '' };

/** 일정 — 단계별 기간(빠르면·늦으면)과 운영 반영일, 희망 완료일 대비. */
function ScheduleTab({ d }: { d: Session }) {
  const sc = d.schedule;
  if (!sc || !sc.steps) return <Pending what="EFFORT_BASIS" />;
  return (
    <div className="grid" style={{ gap: 16 }}>
      <div className="card">
        <h2>작업 일정 <span className={`badge ${STATUS_CLASS[sc.status]}`}>{SCHEDULE_LABEL[sc.status]}</span></h2>
        <p className="sub">{sc.mode} · 운영 반영 {dateRange(sc.releaseMin, sc.releaseMax)} · 안정화까지 {dateRange(sc.completionMin, sc.completionMax)}
          (달력 {sc.calendarDaysMin}~{sc.calendarDaysMax}일)</p>
        <p style={{ margin: '4px 0 12px' }}>{sc.note}</p>
        {sc.freezeNote && <p className="sub" style={{ color: 'var(--critical)' }}>{sc.freezeNote}</p>}
        <Gantt sc={sc} />
      </div>
      <div className="card">
        <h2>단계별 날짜</h2>
        <div className="tbl-wrap">
          <table>
            <thead><tr><th>단계</th><th>빠르면</th><th>늦으면</th><th>비고</th></tr></thead>
            <tbody>
              {sc.steps.map((st, i) => (
                <tr key={i}>
                  <td className="nowrap">{st.name}</td>
                  <td className="nowrap">{dateRange(st.fromMin, st.toMin)}</td>
                  <td className="nowrap">{dateRange(st.fromMax, st.toMax)}</td>
                  <td className="ink2" style={{ fontSize: 12.5 }}>{st.note}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <ul style={{ paddingLeft: 18, color: 'var(--ink-2)', fontSize: 12.5 }}>{sc.basis.map((b) => <li key={b}>{b}</li>)}</ul>
      </div>
      {(d.context?.procedures.length ?? 0) > 0 && (
        <div className="card">
          <h2>이번 작업에 적용할 절차·표준</h2>
          <p className="sub">현장 문서에서 리플이 골랐습니다 — 작업계획·반영·확인을 이 순서대로</p>
          <ul className="warnlist">
            {d.context?.procedures.map((p) => (
              <li key={p.docId}><span className="badge">{p.docId}</span><span><b>{p.title}</b> — {p.use} <code className="muted">{p.evidence}</code></span></li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}

function days(a: string, b: string) {
  return Math.round((Date.parse(b) - Date.parse(a)) / 86400000);
}

/** 간단한 막대 일정표 — 진한 막대는 빠른 경우, 연한 막대는 늦은 경우. 점선은 희망 완료일. */
function Gantt({ sc }: { sc: Schedule }) {
  const start = sc.start;
  const end = sc.desiredDate && sc.desiredDate > sc.completionMax ? sc.desiredDate : sc.completionMax;
  const total = Math.max(1, days(start, end) + 1);
  const pct = (x: string) => `${(days(start, x) / total) * 100}%`;
  const width = (a: string, b: string) => `${Math.max(0.8, ((days(a, b) + 1) / total) * 100)}%`;
  return (
    <div className="gantt" role="img" aria-label="작업 일정 막대 그림">
      {sc.steps.map((st, i) => (
        <div key={i} className="gantt-row">
          <div className="gantt-label">{st.name}</div>
          <div className="gantt-track">
            <div className="gantt-bar max" style={{ left: pct(st.fromMax), width: width(st.fromMax, st.toMax) }} title={`늦으면 ${dateRange(st.fromMax, st.toMax)}`} />
            <div className="gantt-bar min" style={{ left: pct(st.fromMin), width: width(st.fromMin, st.toMin) }} title={`빠르면 ${dateRange(st.fromMin, st.toMin)}`} />
            {sc.desiredDate && <div className="gantt-due" style={{ left: pct(sc.desiredDate) }} />}
          </div>
        </div>
      ))}
      <div className="gantt-row gantt-axis">
        <div className="gantt-label" />
        <div className="gantt-track">
          <span style={{ left: 0 }}>{md(start)}</span>
          {sc.desiredDate && <span className="due" style={days(sc.desiredDate, end) < total * 0.12 ? { right: 0 } : { left: pct(sc.desiredDate) }}>희망 {md(sc.desiredDate)}</span>}
          {end !== sc.desiredDate && <span style={{ right: 0 }}>{md(end)}</span>}
        </div>
      </div>
      <div className="gantt-legend"><span className="k min" />빠르면 <span className="k max" />늦으면 {sc.desiredDate && <><span className="k due" />희망 완료일</>}</div>
    </div>
  );
}

/** 현장 문서 연결 — 인터페이스·배치, 같은 곳에서 난 과거 장애, 취약점 공지 대조 (리플이 ID 겹침으로 찾음). */
function ContextCards({ ctx }: { ctx: DocContext }) {
  const hasLinks = ctx.interfaces.length + ctx.batches.length > 0;
  return (
    <>
      {ctx.advisories.length > 0 && (
        <div className="card">
          <h2>취약점 공지 대조</h2>
          <p className="sub">요청서의 CVE·바꿀 구성요소로 등록된 공지를 찾아, 운영 환경 설치 버전이 영향 범위에 드는지 리플이 확인했습니다</p>
          <div className="tbl-wrap">
            <table>
              <thead><tr><th>공지</th><th>구성요소</th><th>영향 버전</th><th>운영 설치</th><th>해결 버전</th><th>판정</th></tr></thead>
              <tbody>
                {ctx.advisories.map((a, i) => (
                  <tr key={i}>
                    <td className="nowrap">{a.docId ?? '—'}{a.cve && <div className="mono muted" style={{ fontSize: 12 }}>{a.cve}{a.cvss ? ` · CVSS ${a.cvss}` : ''}</div>}</td>
                    <td className="mono">{a.component ?? '—'}</td><td className="nowrap">{a.affected ?? '—'}</td>
                    <td className="mono">{a.installed ?? '—'}</td><td className="mono">{a.fixedIn ?? '—'}</td>
                    <td><span className={`badge ${a.verdict === 'AFFECTED' ? 'ev-L1' : a.verdict === 'NOT_AFFECTED' ? 'ev-L3' : ''}`}>{a.verdictLabel}</span></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
      {hasLinks && (
        <div className="card">
          <h2>외부 연계·배치 영향</h2>
          <p className="sub">인터페이스 정의서·배치 목록에서 이번에 바뀌는 프로그램·방화벽·서버와 겹치는 것 — 연계 시험·배치 회귀 공수에 포함</p>
          <div className="tbl-wrap">
            <table>
              <thead><tr><th>ID</th><th>이름</th><th>상대·주기</th><th>겹치는 이유</th></tr></thead>
              <tbody>
                {ctx.interfaces.map((f) => (
                  <tr key={f.id}><td className="mono nowrap">{f.id}{f.direct && <span className="badge ev-L1" style={{ marginLeft: 6 }}>상대 시험</span>}</td>
                    <td>{f.name}</td><td style={{ fontSize: 12.5 }}>{f.partner} · {f.method}</td><td className="ink2" style={{ fontSize: 12.5 }}>{f.why}</td></tr>
                ))}
                {ctx.batches.map((b) => (
                  <tr key={b.id}><td className="mono nowrap">{b.id}</td><td>{b.name}</td><td style={{ fontSize: 12.5 }}>{b.cycle}</td>
                    <td className="ink2" style={{ fontSize: 12.5 }}>{b.why}</td></tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
      {ctx.incidents.length > 0 && (
        <div className="card">
          <h2>같은 곳에서 난 과거 장애 {ctx.incidentTotal && ctx.incidentTotal > ctx.incidents.length ? `(${ctx.incidentTotal}건 중 ${ctx.incidents.length}건)` : `${ctx.incidents.length}건`}</h2>
          <p className="sub">장애 이력에서 이번 영향 범위와 겹치는 것 — 재발 방지 항목을 시험에 넣으세요</p>
          <ul className="warnlist">
            {ctx.incidents.map((i) => (
              <li key={i.docId}>
                <span className={`badge ${i.severity <= 2 ? 'ev-L1' : ''}`}>{i.severity}등급</span>
                <span><b>{i.docId}</b> {i.title} <span className="muted">({i.occurred}{i.durationMinutes ? ` · ${i.durationMinutes}분` : ''} · 겹침 {i.overlap.join(', ')})</span>
                  {i.lesson && <div className="ink2" style={{ fontSize: 12.5 }}>재발 방지: {i.lesson} <code className="muted">{i.evidence}</code></div>}</span>
              </li>
            ))}
          </ul>
        </div>
      )}
    </>
  );
}
