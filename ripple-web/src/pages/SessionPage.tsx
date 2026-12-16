import { useCallback, useEffect, useRef, useState } from 'react';
import {
  api, type CatalogItem, type DesignItem, type LinkResult, type TestRun, KIND_KEY, KIND_LABEL, SCHEDULE_LABEL, SCOPE_LABEL, dateRange, md, type DocContext, type Impact, type InfraInfo, type KnowledgeRef, type Level, type Precedents,
  type Schedule, type Scope, type Session, type Tradeoff,
} from '../api';
import { ErrorNote, LevelBadge, Loading, Markdown, ScopeBadge, fmtMd, short, useAsync, usePoll } from '../components/ui';
import { DecisionTable } from './LogPage';
import { downloadFile } from '../components/download';
import { PHASE_HELP, actorLabel, phaseLabel } from '../words';

const LEVEL_TEXT: Record<string, [string, string]> = {
  L3: ['코드 확인', '리플이 소스 코드를 분석해 그 위치가 맞다고 확인함'],
  L2: ['위치 인용', 'AI 가 파일·줄을 근거로 들었고 리플이 그 줄이 있는 것만 확인함'],
  L1: ['근거 없음', '근거 위치가 없음 — 담당자 확인 필요'],
  NEW: ['새로 만듦', '지금은 없고 새로 만들어야 하는 것'],
};

const TABS = ['요약', '고칠 곳', '비용·일정', '산출물', '테스트', '검토·승인', '기록'] as const;
type Tab = (typeof TABS)[number];

export function SessionPage({ id }: { id: string }) {
  const [ver, setVer] = useState(0);
  const s = useAsync(() => api.session(id), [id, ver]);
  // 분석이 끝나기 전에는 2초마다 다시 읽는다 — Claude 대화(MCP)에서 진행되는 단계·거부·수정이 바로 보이게
  usePoll(s.reload, 2000, !!s.data && s.data.phase !== 'DONE');
  const [tab, setTab] = useState<Tab>('요약');
  if (s.loading && !s.data) return <Loading />;
  if (s.error) return <ErrorNote error={s.error} />;
  if (!s.data) return null;
  const d = s.data;
  const done = d.phase === 'DONE';
  const approved = d.review?.status === 'APPROVED';
  const go = (t: Tab) => { setTab(t); window.scrollTo({ top: 0, behavior: 'smooth' }); };

  return (
    <>
      <div className="head">
        <div>
          <div className="crumb"><a href="#/">요청함</a> › {d.crId}</div>
          <h1>{d.cr.title}{d.infra?.isInfra && <CategoryBadge infra={d.infra} />}</h1>
          <p><span className="mono">{d.crId}</span> · {d.cr.department} · 요청 {d.cr.requestDate} · 희망 완료 {d.cr.desiredDate || '[확인 필요]'} · 긴급도 {d.cr.urgency}</p>
        </div>
        <div className="row">
          {done && <ReviewBadge d={d} />}
          {!done ? <a className="btn primary" href="#continue">분석 이어서 하기</a>
            : approved ? <a className="btn primary" href={`#/report/${encodeURIComponent(d.id)}/summary`}>고객 보고서</a>
              : (
                <>
                  <a className="btn" href={`#/report/${encodeURIComponent(d.id)}/summary`}>보고서 미리 보기</a>
                  <button className="btn primary" onClick={() => go('검토·승인')}>검토·승인</button>
                </>
              )}
        </div>
      </div>

      {d.mode === 'recorded' && (
        <div className="note okn" data-testid="recorded-banner" style={{ marginBottom: 12 }}>
          <b>실제 AI 분석 기록</b> — Claude가 리플에 연결해 직접 낸 원본입니다 (제출 {d.submissions}번, 리플이 거부 {d.rejectionLog?.length ?? 0}번). 거부 이유와 고친 과정은 '기록' 탭에 있습니다. <a href="#/ai">목록으로</a>
        </div>
      )}
      {!done && <Progress d={d} />}
      {!done && <CurrentInstruction phase={d.phase} rejections={d.rejectionLog} composed={d.prompts?.[d.phase]} sessionId={d.id} />}
      {done && <Verdict d={d} onRecord={() => go('기록')} />}

      <div className="tabs-wrap">
        <div className="tabs" role="tablist">
          {TABS.map((t) => <button key={t} role="tab" aria-selected={tab === t} className={tab === t ? 'on' : ''} onClick={() => setTab(t)}>{t}</button>)}
        </div>
        {done && tab !== '검토·승인' && tab !== '산출물' && tab !== '테스트' && <TabExport id={d.id} tab={tab} />}
      </div>

      {tab === '요약' && <SummaryTab d={d} />}
      {tab === '산출물' && <CatalogTab id={d.id} go={go} />}
      {tab === '테스트' && <TestTab id={d.id} />}
      {tab === '고칠 곳' && <ImpactTab d={d} />}
      {tab === '비용·일정' && <CostTab d={d} />}
      {tab === '검토·승인' && <ReviewTab d={d} onSaved={() => setVer((v) => v + 1)} />}
      {tab === '기록' && <RecordTab d={d} />}
    </>
  );
}

/** 맨 위 결론 — 담당자가 고객에게 답할 것(비용·공수·반영일·확인할 것)과 위험도. 설명 문구 없이 값만. */
function Verdict({ d, onRecord }: { d: Session; onRecord: () => void }) {
  if (!d.scope || !d.risk || !d.effort) return null;
  const rv = d.review;
  const scope = (rv?.scopeDecision ?? d.scope.decision) as Scope;
  const level = (rv?.riskLevel ?? d.risk.level) as Level;
  const questions = d.intent?.questions?.length ?? 0;
  const warn = d.coherence?.warnings.length ?? 0;
  const rej = Object.values(d.rejections).reduce((a, b) => a + b, 0);
  const checked = Object.values(d.evidenceLevels ?? {}).filter((x) => x === 'L3').length;
  const sc = d.schedule;
  return (
    <>
      <section className="verdict" aria-label="분석 결론">
        <div className="vc">
          <div className="vk">비용</div>
          <div className="vv"><ScopeBadge scope={scope} /></div>
          <div className="vs">{scope === 'IN_SCOPE' ? '추가 비용 없음'
            : d.effort.tradeoff?.primary
              ? (!d.effort.tradeoff.applicable ? '정액 — 운영 범위에서 협의'
                : d.effort.tradeoff.covers ? `정액 — 기능 ${d.effort.tradeoff.plan?.length ?? 0}개 빼서 맞춤` : '정액 — 범위 협의 필요')
              : '유상 협의'}</div>
        </div>
        <div className="vc">
          <div className="vk">예상 공수</div>
          <div className="vv">{rv?.finalMd != null ? fmtMd(rv.finalMd) : `${fmtMd(d.effort.min)}~${fmtMd(d.effort.max)}`}<small>MD</small></div>
          <div className="vs">{rv?.finalMd != null ? '담당자 확정' : d.effort.external ? '외부 연계는 별도 협의' : '참고 범위'}</div>
        </div>
        {sc?.releaseMin && (
          <div className="vc">
            <div className="vk">운영 반영</div>
            <div className="vv">{dateRange(sc.releaseMin, sc.releaseMax)}</div>
            <div className={`vs${sc.status === 'LATE' || sc.status === 'TIGHT' ? ' warn' : ''}`}>
              {SCHEDULE_LABEL[sc.status]}{sc.emergency ? ' · 긴급 변경' : ''}{sc.freezeMoved ? ' · 변경 동결 영향' : ''}
            </div>
          </div>
        )}
        <div className="vc">
          <div className="vk">위험도</div>
          <div className="vv"><LevelBadge level={level} /></div>
          <div className="vs">{d.risk.score}점</div>
        </div>
        {d.infra?.isInfra && (
          <div className="vc">
            <div className="vk">서비스 중단</div>
            <div className="vv">{d.infra.downtime?.required ? <>{d.infra.downtime.minutes}<small>분</small></> : '없음'}</div>
            <div className="vs">{d.infra.downtime?.required ? '점검 시간 작업' : '한 대씩 작업'}</div>
          </div>
        )}
        <div className="vc">
          <div className="vk">고객 확인</div>
          <div className="vv">{questions}<small>건</small></div>
          <div className={`vs${questions ? ' warn' : ''}`}>{questions ? '답을 받아야 확정' : '없음'}</div>
        </div>
      </section>
      <p className="trust">
        <span>고칠 곳 {d.trace?.impacts.length ?? 0}곳 중 {checked}곳은 소스 코드로 위치 확인</span>
        <span>{rej ? `AI 답변 ${d.submissions}회 중 ${rej}회는 규칙에 어긋나 돌려보내 고치게 함` : `AI 답변 ${d.submissions}회 모두 규칙 검사 통과`}</span>
        {warn > 0 && <span>점검 경고 {warn}건</span>}
        <button className="linkish" onClick={onRecord}>기록 보기</button>
      </p>
    </>
  );
}

/** 분석 중일 때만 — 몇 단계째인지 한 줄로. 전체 단계 그림은 '기록' 탭에. */
function Progress({ d }: { d: Session }) {
  const idx = d.phases.findIndex((p) => p.id === d.phase);
  const pct = Math.round((d.completedPhases.length / Math.max(1, d.phases.length)) * 100);
  return (
    <div className="progress-line">
      <div className="pl-text"><b>분석 중</b> — {idx + 1}/{d.phases.length} '{phaseLabel(d.phase)}' 단계 <span className="live-dot" data-testid="live">실시간 · 2초마다 자동 갱신</span></div>
      <div className="pl-track"><div style={{ width: `${pct}%` }} /></div>
    </div>
  );
}

/** 요약 — 요청 원문, 비용 판단 근거, 확인할 것, 주의할 것. */
function SummaryTab({ d }: { d: Session }) {
  const questions = [...(d.intent?.questions ?? []), ...(((d.cr as unknown as { missingFields?: string[] }).missingFields ?? []).map((f) => `요청서 ${f} 확인`))];
  const warnings = (d.coherence?.warnings ?? []).filter((w) => w.code !== 'C15'); // 과거 장애는 '주의할 것'에
  const ctx = d.context;
  const affected = (ctx?.advisories ?? []).filter((a) => a.verdict !== 'NOT_AFFECTED');
  const incidents = (ctx?.incidents ?? []).slice(0, 3);
  const direct = (ctx?.interfaces ?? []).filter((f) => f.direct);
  const caution = affected.length + incidents.length + direct.length;
  return (
    <div className="grid g2">
      <div className="panel pad">
        <h2>요청</h2>
        <div className="quote">{d.cr.content}</div>
        <p className="ink2 small">{d.cr.requester} · 사유: {d.cr.reason || '[확인 필요]'}</p>
        <h2 className="mt">비용 판단 {d.scope && <ScopeBadge scope={d.scope.decision} />}</h2>
        {!d.scope ? <p className="muted">아직 판단 전</p> : (
          <>
            <p>{d.scope.rationale}</p>
            {d.scope.quotes.length > 0
              ? d.scope.quotes.map((q) => <div key={q.requirementId + q.text} className="quote"><b>{q.requirementId}</b>{q.text}</div>)
              : <p className="muted">계약된 요구사항에 관련 항목 없음</p>}
            {(d.scope.knowledgeRefs?.length ?? 0) > 0 && (
              <details className="more"><summary>참고한 계약·회의록 {d.scope.knowledgeRefs!.length}건</summary><KnowledgeRefs refs={d.scope.knowledgeRefs} /></details>
            )}
          </>
        )}
      </div>
      <div className="grid" style={{ gap: 16, alignContent: 'start' }}>
        <div className="panel pad">
          <h2>확인할 것 <span className="count">{questions.length + warnings.length}</span></h2>
          {questions.length + warnings.length === 0 ? <p className="muted">없음</p> : (
            <ul className="checklist">
              {questions.map((q) => <li key={q}><span className="tag t-ask">고객</span><span>{q}</span></li>)}
              {warnings.map((w) => <li key={w.code}><span className="tag t-warn">점검</span><span>{w.message}</span></li>)}
            </ul>
          )}
        </div>
        <div className="panel pad">
          <h2>주의할 것 <span className="count">{caution}</span></h2>
          {caution === 0 ? <p className="muted">겹치는 장애 이력·보안 공지·외부 연계 없음</p> : (
            <ul className="checklist">
              {affected.map((a, i) => (
                <li key={`a${i}`}><span className="tag t-bad">보안 공지</span>
                  <span>{a.docId ?? a.cve} — {a.component} 운영 설치 {a.installed ?? '?'} · <b>{a.verdictLabel}</b>{a.fixedIn ? ` (해결 ${a.fixedIn})` : ''}</span></li>
              ))}
              {direct.map((f) => (
                <li key={f.id}><span className="tag t-warn">연계 시험</span><span>{f.id} {f.name} — {f.partner}와 함께 시험</span></li>
              ))}
              {incidents.map((i) => (
                <li key={i.docId}><span className={`tag ${i.severity <= 2 ? 't-bad' : 't-warn'}`}>과거 장애</span>
                  <span>{i.title} ({i.occurred}){i.lesson && <div className="ink2 small">재발 방지: {i.lesson}</div>}</span></li>
              ))}
            </ul>
          )}
        </div>
        {d.improve && d.improve.suggestions.length > 0 && (
          <div className="panel pad">
            <details className="more">
              <summary>함께 고치면 좋을 점 {d.improve.suggestions.length}건 (참고)</summary>
              <ul className="plain">{d.improve.suggestions.map((s) => <li key={s.title}><b>{s.title}</b> — <span className="ink2">{s.detail}</span></li>)}</ul>
            </details>
          </div>
        )}
      </div>
    </div>
  );
}

/** 비용·일정 — 위험도 근거, 공수 내역, 과거 실적, 작업 일정, 적용 절차. */
function CostTab({ d }: { d: Session }) {
  return (
    <div className="grid" style={{ gap: 16 }}>
      <RiskTab d={d} />
      <ScheduleTab d={d} />
    </div>
  );
}

/** 기록 — AI 와 리플이 주고받은 과정. 단계, 돌려보낸 답, 후보, 지시문, 결정 기록, 분석서 원문. */
function RecordTab({ d }: { d: Session }) {
  return (
    <div className="grid" style={{ gap: 16 }}>
      <div className="panel pad">
        <h2>분석 단계</h2>
        <p className="sub">AI 가 판단하는 단계와 리플이 계산·검사하는 단계 · 분석 번호 <code>{d.id}</code> · {d.mode === 'replay' || d.mode === 'verify' ? '시연 데이터' : d.mode === 'api' ? 'AI 자동' : d.mode === 'mcp' ? 'Claude 대화' : '대시보드'}</p>
        <div className="steps">
          {d.phases.map((p, i) => {
            const isDone = d.completedPhases.includes(p.id);
            const rej = d.rejections[p.id] ?? 0;
            return (
              <div key={p.id} className={`step${isDone ? ' done' : ''}${d.phase === p.id ? ' cur' : ''}${rej ? ' rej' : ''}`}
                title={`${phaseLabel(p.id)} — ${PHASE_HELP[p.id] ?? ''}`}>
                <div className="n">{i + 1}</div>
                <div className="t">{phaseLabel(p.id)}</div>
                <div className="a">{rej ? `돌려보냄 ${rej}` : actorLabel(p.actor)}</div>
              </div>
            );
          })}
        </div>
        {d.accuracy && (
          <p className="ink2 small" style={{ marginTop: 10 }}>시연용 정답과 비교: 비용 판단 {d.accuracy.scopeMatch ? '일치' : '다름'} · 위험도 {d.accuracy.riskMatch ? '일치' : '다름'}</p>
        )}
      </div>
      <HarnessTab d={d} />
      {d.candidates && <CandidateCard d={d} />}
      {d.phase === 'DONE' && (
        <div className="panel pad">
          <details className="more"><summary>영향도 분석서 원문</summary><ReportTab d={d} /></details>
        </div>
      )}
    </div>
  );
}

const TAB_SECTION: Record<Tab, string> = { '요약': 'all', '고칠 곳': 'impact', '비용·일정': 'risk', '산출물': 'all', '테스트': 'all', '검토·승인': 'all', '기록': 'log' };

/** 탭별 내려받기 — 지금 보고 있는 탭 내용만 PDF·엑셀로 (맨 위에 CR 정보·상태·핵심 지표는 항상 포함). */
function TabExport({ id, tab }: { id: string; tab: Tab }) {
  const section = TAB_SECTION[tab];
  const [busy, setBusy] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const run = async (kind: 'pdf' | 'xlsx') => {
    setBusy(kind);
    setErr(null);
    try {
      await downloadFile(section === 'log' ? api.logUrl(id) : api.exportUrl(kind, id, false, section));
    } catch (e) {
      const x = e as Error & { status?: number };
      setErr(x.status === 409 ? `${x.message} — 고객 보고서 화면에서 인쇄로 PDF 를 저장할 수 있어요` : x.message);
    } finally {
      setBusy(null);
    }
  };
  const label = section === 'all' ? '전체' : section === 'log' ? '처리 기록' : `'${tab}'`;
  return (
    <div className="tab-export" title={`${label} 내려받기`}>
      <span className="muted">{label} 내려받기</span>
      {section !== 'log' && <button className="btn xs" onClick={() => run('pdf')} disabled={!!busy}>{busy === 'pdf' ? <span className="spin" /> : null}PDF</button>}
      <button className="btn xs" onClick={() => run('xlsx')} disabled={!!busy}>{busy === 'xlsx' ? <span className="spin" /> : null}엑셀</button>
      {err && <span className="ng small">{err}</span>}
    </div>
  );
}

const FORMAT_LABEL: Record<string, string> = { xlsx: '엑셀', docx: '워드', hwpx: '한글', pdf: 'PDF', md: '마크다운' };

const STATE_LABEL: Record<CatalogItem['state'], string> = { ready: '내려받기', input: '더 필요', view: '화면에 있음', none: '아직 못 만듦', human: '사람이 작성' };
const STATE_CLASS: Record<CatalogItem['state'], string> = { ready: 'ev-L3', input: 'ev-L2', view: '', none: 'ev-L1', human: '' };

/** 산출물 — CR 하나를 처리할 때 나오는 산출물을 단계별로. 리플이 만드는 것, 더 필요한 것, 못 만드는 것을 그대로 보여 준다. */
function CatalogTab({ id, go }: { id: string; go: (t: Tab) => void }) {
  const { data, error, loading } = useAsync(() => api.catalog(id), [id]);
  const [busy, setBusy] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const run = async (type: string, format: string) => {
    setBusy(type + format);
    setErr(null);
    try {
      await downloadFile(api.deliverableUrl(id, type, format));
    } catch (e) {
      setErr((e as Error).message);
    } finally {
      setBusy(null);
    }
  };
  if (loading && !data) return <Loading />;
  if (error) return <ErrorNote error={error} />;
  if (!data) return null;
  const all = data.stages.flatMap((s) => s.items);
  const n = (st: CatalogItem['state']) => all.filter((x) => x.state === st).length;
  const open = (link: NonNullable<CatalogItem['link']>) => {
    if (link === 'report') window.location.hash = `#/report/${encodeURIComponent(id)}/summary`;
    else go(link === 'cost' ? '비용·일정' : link === 'tests' ? '테스트' : '요약');
  };
  return (
    <>
    <LinkCard id={id} />
    <DesignCard id={id} />
    <div className="card" data-testid="catalog">
      <h2>산출물</h2>
      <p className="sub">
        변경요청 하나를 처리할 때 나오는 산출물 {all.length}종입니다. 지금 받을 수 있는 것 {n('ready') + n('view')} · 더 필요한 것 {n('input')} · 아직 못 만드는 것 {n('none')} · 사람이 작성하는 것 {n('human')}.
        {' '}분석으로 알 수 없는 칸은 [확인 필요]로 남깁니다. 템플릿은 <a href="#/intake">새 변경 요청</a> 화면에서 올립니다.
      </p>
      <div className="tbl-wrap">
        <table className="fix">
          <thead><tr><th style={{ width: 90 }}>단계</th><th>산출물</th><th style={{ width: 110 }}>상태</th><th>비고</th><th style={{ width: 210, textAlign: 'right' }}>받기</th></tr></thead>
          <tbody>
            {data.stages.map((s) => s.items.map((it, i) => (
              <tr key={s.stage + it.name}>
                {i === 0 && <td rowSpan={s.items.length} style={{ verticalAlign: 'top' }}><b>{s.stage}</b></td>}
                <td>{it.name}</td>
                <td><span className={`badge ${STATE_CLASS[it.state]}`}>{STATE_LABEL[it.state]}</span></td>
                <td className="muted small">{it.note}{it.template ? ` · 템플릿: ${it.template.replace(/^templates\//, '')}` : ''}</td>
                <td style={{ textAlign: 'right', whiteSpace: 'nowrap' }}>
                  {it.state === 'ready' && it.type && data.formats.map((f) => (
                    <button key={f} className="btn xs" style={{ marginLeft: 6 }} onClick={() => run(it.type!, f)} disabled={!!busy}>
                      {busy === it.type + f ? <span className="spin" /> : null}{FORMAT_LABEL[f] ?? f}
                    </button>
                  ))}
                  {it.link && (it.state === 'ready' || it.state === 'view' || it.link === 'tests') && (
                    <button className="btn xs" onClick={() => open(it.link!)}>{it.link === 'tests' ? '테스트 탭' : '보기'}</button>
                  )}
                </td>
              </tr>
            )))}
          </tbody>
        </table>
      </div>
      {err && <p className="ng small">{err}</p>}
    </div>
    </>
  );
}

const LINK_STATE: Record<string, [string, string]> = {
  changed: ['바뀜', 'ev-L2'], same: ['그대로', ''], carry: ['이어받음', 'ev-L3'], redo: ['다시 해야 함', 'ev-L1'], drop: ['빠짐', ''],
};

/** 연계 갱신 — 요구사항이 바뀌어 다시 분석했을 때, 이전 분석으로 만든 산출물을 범위를 골라 새 분석에 맞춘다. */
function LinkCard({ id }: { id: string }) {
  const [ver, setVer] = useState(0);
  const { data } = useAsync(() => api.link(id), [id, ver]);
  const [pick, setPick] = useState<Record<string, boolean>>({ docs: true, design: true, tests: true });
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const [res, setRes] = useState<LinkResult | null>(null);
  if (!data || !data.hasPrevious || !data.scopes || !data.changes) return null;
  const ch = data.changes;
  const chosen = data.scopes.filter((s) => pick[s.key]).map((s) => s.key);
  const run = async () => {
    setBusy(true);
    setErr(null);
    try {
      setRes(await api.linkApply(id, chosen));
      setVer((v) => v + 1);
    } catch (e) {
      setErr((e as Error).message);
    } finally {
      setBusy(false);
    }
  };
  return (
    <div className="card" style={{ marginBottom: 16 }} data-testid="link">
      <h2>연계 갱신 — 이전 분석의 산출물 맞추기</h2>
      <p className="sub">
        이 변경요청은 다시 분석한 것입니다 (이전 분석 <span className="mono">{data.previousId}</span>).
        {' '}{ch.any
          ? `달라진 것: ${ch.request.length ? `요청(${ch.request.join('·')}) · ` : ''}고칠 곳 추가 ${ch.added.length} · 빠짐 ${ch.removed.length} · 내용 바뀜 ${ch.changed.length}${ch.renamed?.length ? ` · 이름만 달라진 같은 화면 ${ch.renamed.length}` : ''}`
          : '분석 내용은 이전과 같습니다.'}
        {' '}갱신할 범위를 고르세요. 고르지 않은 범위는 건드리지 않습니다.
      </p>
      {ch.renamed?.map((r) => <p key={r.from} className="small muted">{r.note}</p>)}
      {data.scopes.map((s) => (
        <div key={s.key} style={{ margin: '10px 0' }}>
          <label className="row" style={{ gap: 8, alignItems: 'flex-start' }}>
            <input type="checkbox" checked={!!pick[s.key]} onChange={(e) => setPick({ ...pick, [s.key]: e.target.checked })} />
            <span><b>{s.name}</b><br /><span className="muted small">{s.will}</span></span>
          </label>
          {!!s.items.length && (
            <ul className="small" style={{ margin: '6px 0 0 26px', paddingLeft: 0, listStyle: 'none' }}>
              {s.items.map((it) => (
                <li key={it.name} style={{ margin: '2px 0' }}>
                  <span className={`badge ${LINK_STATE[it.state]?.[1] ?? ''}`}>{LINK_STATE[it.state]?.[0] ?? it.state}</span>{' '}
                  <span className="mono">{it.name}</span> <span className="muted">— {it.note}</span>
                </li>
              ))}
            </ul>
          )}
        </div>
      ))}
      {!!data.baseline?.length && (
        <div className="note" style={{ marginTop: 8 }}>
          {data.baselineNote}
          <ul style={{ margin: '6px 0 0', paddingLeft: 18 }}>{data.baseline.map((b) => <li key={b.name}>{b.name}: <span className="mono small">{b.ids}</span></li>)}</ul>
        </div>
      )}
      <div className="row" style={{ marginTop: 12 }}>
        <button className="btn primary" disabled={busy || !chosen.length} onClick={run}>
          {busy ? <span className="spin" /> : null}고른 범위 갱신 ({chosen.length})
        </button>
      </div>
      {err && <p className="ng small">{err}</p>}
      {res && (
        <div className="note okn" style={{ marginTop: 10 }}>
          갱신했습니다
          <ul style={{ margin: '6px 0 0', paddingLeft: 18 }}>
            {res.done.map((d) => (
              <li key={d.scope}>{d.summary}
                {!!d.errors?.length && <ul>{d.errors.map((x) => <li key={x} className="ng">{x}</li>)}</ul>}
                {!!d.skipped?.length && <ul>{d.skipped.map((x) => <li key={x} className="muted">이어받지 않음: {x}</li>)}</ul>}
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}

/** 설계 내용 — 분석설계서의 '바꿀 내용'. 분석이 찾은 변경 대상마다 사람이 적는다. 하나라도 검사에 걸리면 전부 받지 않는다. */
function DesignCard({ id }: { id: string }) {
  const { data, reload } = useAsync(() => api.design(id), [id]);
  const [view, setView] = useState<{ items: DesignItem[]; total: number; done: number } | null>(null);
  const [open, setOpen] = useState(false);
  const [by, setBy] = useState('');
  const [edit, setEdit] = useState<Record<string, { asIs: string; toBe: string; refs: string }>>({});
  const [busy, setBusy] = useState(false);
  const [errors, setErrors] = useState<string[]>([]);
  const [okMsg, setOkMsg] = useState<string | null>(null);
  const file = useRef<HTMLInputElement>(null);
  const v = view ?? data;
  if (!v || v.total === 0) return null;
  const val = (it: DesignItem) => edit[it.target] ?? { asIs: it.design?.asIs ?? '', toBe: it.design?.toBe ?? '', refs: (it.design?.refs ?? []).join('\n') };
  const set = (it: DesignItem, k: 'asIs' | 'toBe' | 'refs', x: string) => setEdit({ ...edit, [it.target]: { ...val(it), [k]: x } });
  const changed = v.items.filter((it) => edit[it.target] !== undefined);
  const send = async (body: string) => {
    setBusy(true);
    setErrors([]);
    setOkMsg(null);
    try {
      const r = await api.designAdd(id, body);
      setView(r.view);
      if (r.ok) {
        setEdit({});
        setOkMsg(`설계 ${r.accepted}건을 받았습니다 — 분석설계서를 다시 받으면 들어가 있습니다`);
        reload();
      } else {
        setErrors(r.errors);
      }
    } catch (e) {
      setErrors([(e as Error).message]);
    } finally {
      setBusy(false);
    }
  };
  const save = () => send(JSON.stringify({
    by,
    items: changed.map((it) => ({ target: it.target, asIs: val(it).asIs, toBe: val(it).toBe, refs: val(it).refs.split('\n').map((x) => x.trim()).filter(Boolean) })),
  }));
  const upload = async (f?: File) => { if (f) await send(await f.text()); };
  return (
    <div className="card" style={{ marginBottom: 16 }} data-testid="design">
      <h2>설계 내용 <span className={v.done === v.total ? 'ok' : 'muted'} style={{ fontSize: 14, fontWeight: 500 }} data-testid="design-count">{v.done} / {v.total}곳 작성</span></h2>
      <p className="sub">
        분석은 "어디를 고칠지"까지 찾습니다. "어떻게 고칠지"는 사람이 정해 여기에 적습니다 — 분석설계서의 '바꿀 내용' 칸에 들어갑니다.
        적지 않은 곳은 [확인 필요]로 남습니다. 분석이 찾지 않은 곳은 적을 수 없고, 근거(경로:줄)는 실제로 있는 줄이어야 합니다.
      </p>
      <div className="row">
        <button className="btn sm" onClick={() => setOpen(!open)} aria-expanded={open} data-testid="design-open">{open ? '닫기' : '설계 적기'}</button>
        <button className="btn sm" onClick={() => file.current?.click()} disabled={busy}>설계 파일(.json) 올리기</button>
        <input ref={file} type="file" accept=".json" hidden data-testid="design-file" onChange={(e) => { upload(e.target.files?.[0]); e.target.value = ''; }} />
      </div>
      {okMsg && <div className="note okn" style={{ marginTop: 10 }} data-testid="design-ok">{okMsg}</div>}
      {!!errors.length && (
        <div className="note err" style={{ marginTop: 10 }} data-testid="design-errors">
          받지 않았습니다 — 하나라도 걸리면 전부 받지 않습니다. 아래를 고쳐 다시 저장하세요
          <ul style={{ margin: '6px 0 0', paddingLeft: 18 }}>{errors.map((x) => <li key={x}>{x}</li>)}</ul>
        </div>
      )}
      {open && (
        <div className="design-form">
          {v.items.map((it, i) => (
            <div key={it.target} className={`design-item${it.design ? ' has' : ''}`} data-testid={`design-item-${i}`}>
              <div className="design-head">
                <span className="badge">{KIND_LABEL[it.kind as keyof typeof KIND_LABEL] ?? it.kind}</span>
                <b className="mono small">{it.target}</b>
                {it.design ? <span className="ok small">작성됨 · {it.design.by || '작성자 없음'} · {it.design.at}</span> : <span className="muted small">아직 없음</span>}
              </div>
              <p className="small muted" style={{ margin: '4px 0 8px' }}>분석: {it.change}{it.evidence ? ` (${it.evidence})` : ''}</p>
              <label>지금 동작<textarea rows={2} value={val(it).asIs} onChange={(e) => set(it, 'asIs', e.target.value)} placeholder="지금은 어떻게 동작하는지 (비워도 됩니다)" /></label>
              <label>바꿀 내용<textarea rows={3} value={val(it).toBe} onChange={(e) => set(it, 'toBe', e.target.value)} placeholder="어떻게 고칠지 — 꼭 적어야 합니다" data-testid={`design-tobe-${i}`} /></label>
              <label>근거 (한 줄에 하나, 경로:줄)<textarea rows={1} value={val(it).refs} onChange={(e) => set(it, 'refs', e.target.value)} placeholder={it.evidence || 'src/main/java/…/Foo.java:22'} data-testid={`design-refs-${i}`} /></label>
            </div>
          ))}
          <div className="row" style={{ marginTop: 10 }}>
            <input className="input" value={by} onChange={(e) => setBy(e.target.value)} placeholder="작성자" aria-label="작성자" style={{ maxWidth: 160 }} data-testid="design-by" />
            <button className="btn primary" disabled={busy || changed.length === 0} onClick={save} data-testid="design-save">
              {busy ? <span className="spin" /> : null}고친 {changed.length}곳 저장
            </button>
          </div>
        </div>
      )}
    </div>
  );
}

const RUN_STATE: Record<string, string> = { IDLE: '', RUNNING: '돌리는 중', DONE: '끝남', FAILED: '끝남 (실패 있음)' };

/** 시험 돌리기 — 도구 만들기 → 테스트케이스 적기 → 준비 → 실행. 리플은 정해진 명령만 돌리고, 성공·실패는 스크립트의 확인(expect)이 정한다. */
function TestRunCard({ id, onDone }: { id: string; onDone: () => void }) {
  const [st, setSt] = useState<TestRun | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [baseUrl, setBaseUrl] = useState('http://localhost:8080');
  const [tester, setTester] = useState('');
  const [spec, setSpec] = useState<string | null>(null);
  const [showSpec, setShowSpec] = useState(false);
  const was = useRef('');
  const load = useCallback(() => {
    api.testRun(id).then((r) => {
      setSt(r);
      if (was.current === 'RUNNING' && r.state !== 'RUNNING') onDone();
      was.current = r.state;
    }).catch(() => undefined);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);
  useEffect(() => { load(); }, [load]);
  usePoll(load, 1500, st?.state === 'RUNNING');
  if (!st) return null;
  const act = async (fn: () => Promise<TestRun>) => {
    setBusy(true);
    setErr(null);
    try {
      const r = await fn();
      setSt(r);
      was.current = r.state;
    } catch (e) {
      setErr((e as Error).message);
    } finally {
      setBusy(false);
    }
  };
  const running = st.state === 'RUNNING';
  const text = spec ?? st.spec;
  return (
    <div className="card" style={{ marginTop: 16 }} data-testid="test-run">
      <h2>시험 돌리기</h2>
      <p className="sub">
        여기서 누르면 이 PC에서 Playwright 가 떠 있는 앱을 실제로 열어 시험합니다. 무엇을 누르고 무엇을 확인할지는 스크립트에 사람이나 AI가 적어야 하고,
        성공·실패는 그 스크립트의 확인(expect)이 정합니다. 리플은 정해진 명령만 돌립니다. 캡처에 글자가 그대로 찍히니 시험 환경의 가짜 데이터로만 돌리세요.
      </p>
      <ol className="run-steps">
        <li className={st.kitReady ? 'done' : ''}>
          <b>시험 도구</b> {st.kitReady ? <span className="ok small">있음</span> : <span className="muted small">아직 없음</span>}
          <button className="btn xs" disabled={busy || running} onClick={() => act(() => api.testKit(id, baseUrl))} data-testid="test-kit">{st.kitReady ? '도구 다시 맞추기' : '시험 도구 만들기'}</button>
          <span className="muted small">이미 적어 둔 스크립트는 그대로 둡니다</span>
        </li>
        <li className={st.tests > 0 ? 'done' : ''}>
          <b>테스트케이스</b> <span className={st.tests > 0 ? 'ok small' : 'muted small'} data-testid="test-count">{st.tests}건</span>
          <button className="btn xs" disabled={!st.kitReady} onClick={() => setShowSpec(!showSpec)} aria-expanded={showSpec} data-testid="test-spec-open">{showSpec ? '스크립트 닫기' : '스크립트 보기·고치기'}</button>
          {st.kitReady && st.tests === 0 && <span className="muted small">뼈대만 있습니다 — 아래 '시험 시키기' 문구로 AI에게 맡기거나 직접 적으세요</span>}
        </li>
        <li className={st.prepared ? 'done' : ''}>
          <b>준비</b> {st.prepared ? <span className="ok small">Playwright 깔려 있음</span> : <span className="muted small">Playwright 가 아직 없음</span>}
          <button className="btn xs" disabled={busy || running || !st.kitReady} onClick={() => act(() => api.testStart(id, 'prepare', '', ''))} data-testid="test-prepare">{st.prepared ? '다시 준비' : '준비 (인터넷에서 내려받음)'}</button>
          <span className="muted small">Node.js 가 있어야 합니다. 처음 한 번, 몇 분 걸립니다</span>
        </li>
        <li>
          <b>실행</b>
          <input className="input" value={baseUrl} onChange={(e) => setBaseUrl(e.target.value)} aria-label="앱 주소" placeholder="앱 주소 (http://localhost:8080)" style={{ maxWidth: 240 }} data-testid="test-base" />
          <input className="input" value={tester} onChange={(e) => setTester(e.target.value)} aria-label="수행자" placeholder="수행자" style={{ maxWidth: 120 }} data-testid="test-tester" />
          <button className="btn primary sm" disabled={busy || running || !st.kitReady || st.tests === 0 || !st.prepared} onClick={() => act(() => api.testStart(id, 'run', baseUrl, tester))} data-testid="test-start">
            {running && st.step === 'run' ? <span className="spin" /> : null}시험 돌리기
          </button>
        </li>
      </ol>
      {err && <p className="ng small" data-testid="test-run-err">{err}</p>}
      {showSpec && st.kitReady && (
        <div style={{ marginTop: 10 }}>
          <textarea className="spec-edit" value={text} onChange={(e) => setSpec(e.target.value)} spellCheck={false} data-testid="test-spec" aria-label="시험 스크립트" />
          <div className="row" style={{ marginTop: 6 }}>
            <button className="btn sm" disabled={busy || running || spec === null || spec === st.spec} onClick={() => act(async () => { const r = await api.testSpec(id, text); setSpec(null); return r; })} data-testid="test-spec-save">스크립트 저장</button>
            <span className="muted small">저장하면 전 것은 cases.spec.ts.bak 으로 남습니다</span>
          </div>
        </div>
      )}
      {st.state !== 'IDLE' && (
        <div style={{ marginTop: 12 }} data-testid="test-log">
          <p className="small" style={{ margin: '0 0 4px' }}>
            <b>{st.step === 'prepare' ? '준비' : '시험 실행'}</b> — <span data-testid="test-state">{RUN_STATE[st.state]}</span>
            <span className="muted"> · {st.startedAt}{st.finishedAt ? ` ~ ${st.finishedAt}` : ''}</span>
            {st.state === 'FAILED' && st.step === 'run' && <span className="muted"> · 실패한 테스트케이스가 있거나 돌리지 못했습니다. 아래 기록과 '시험 기록' 표를 보세요</span>}
          </p>
          <pre className="run-log">{(st.log ?? []).join('\n')}</pre>
        </div>
      )}
    </div>
  );
}

const VERDICT_LABEL: Record<string, string> = { PASS: '성공', FAIL: '실패', HOLD: '보류' };

/** 테스트 — 변경요청 분석과는 별개의 일. 구현이 끝난 뒤 실제 화면에서 시험하고 그 증적으로 결과서를 만든다. */
function TestTab({ id }: { id: string }) {
  const { data, error, loading, reload } = useAsync(() => api.catalog(id), [id]);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  if (loading && !data) return <Loading />;
  if (error) return <ErrorNote error={error} />;
  if (!data) return null;
  const t = data.test;
  const covered = t.items.filter((x) => x.covered).length;
  const pass = t.cases.filter((c) => c.verdict === 'PASS').length;
  const download = async () => {
    setBusy(true);
    setErr(null);
    try {
      await downloadFile(api.testResultUrl(id));
    } catch (e) {
      setErr((e as Error).message);
    } finally {
      setBusy(false);
    }
  };
  return (
    <div data-testid="tests">
      <div className="card">
        <h2>단위·통합 테스트</h2>
        <p className="sub">
          분석이 "무엇을 고칠지"라면 테스트는 "고친 것이 맞게 동작하는지"입니다. 구현이 끝나 앱이 떠 있어야 하고, 실제 화면에서 시험해 STEP 마다 실행 화면·요청·응답을 캡처합니다.
          리플은 시험을 하지 않습니다 — 시험 항목을 정하고, 기록을 검사하고, 결과서 템플릿에 채웁니다.
        </p>
        {t.note && <div className="note">{t.note}</div>}
        {!t.note && (
          <dl className="kv">
            <dt>시험 항목</dt><dd>{t.items.length}건 중 {covered}건 확인{t.items.length > covered ? ` · ${t.items.length - covered}건은 화면 시험으로 확인하지 않음` : ''}</dd>
            <dt>시험 기록</dt><dd>{t.cases.length ? `테스트케이스 ${t.cases.length}건 · 성공 ${pass} · 실패·보류 ${t.cases.length - pass}` : '아직 없습니다'}</dd>
            <dt>결과서 템플릿</dt><dd className={t.template ? '' : 'muted'}>{t.template || '등록되지 않음 — 새 변경 요청 화면의 산출물 템플릿에 올려 주세요'}</dd>
            <dt>시험 폴더</dt><dd className="mono small">{t.kitDir}</dd>
          </dl>
        )}
        {!!t.errors.length && (
          <div className="note err" style={{ marginTop: 10 }}>
            시험 기록이 검사에 걸렸습니다 — 고치기 전에는 결과서를 만들지 않습니다
            <ul style={{ margin: '6px 0 0', paddingLeft: 18 }}>{t.errors.map((x) => <li key={x}>{x}</li>)}</ul>
          </div>
        )}
        {!t.note && (
          <div className="row" style={{ marginTop: 14 }}>
            <button className="btn primary" disabled={!t.canExport || busy} onClick={download}
              title={t.canExport ? '' : '시험 기록과 결과서 템플릿(워드)이 있어야 합니다'}>
              {busy ? <span className="spin" /> : null}테스트 결과서 받기 (워드)
            </button>
          </div>
        )}
        {err && <p className="ng small">{err}</p>}
      </div>

      {!t.note && <TestRunCard id={id} onDone={reload} />}

      {!t.note && !t.cases.length && t.prompt && (
        <div className="card" style={{ marginTop: 16 }}>
          <h2>시험 시키기</h2>
          <p className="sub">AI 도구(Claude Code 등)에 리플 산출물 스킬을 넣고 아래 문구를 붙여넣으세요. 앱 주소는 실제 주소로 바꿉니다.</p>
          <CopyBox label="AI 에 붙여넣기" text={t.prompt} />
        </div>
      )}

      {!!t.cases.length && (
        <div className="card" style={{ marginTop: 16 }}>
          <h2>시험 기록</h2>
          <div className="tbl-wrap">
            <table>
              <thead><tr><th>TC ID</th><th>구분</th><th>테스트명</th><th className="num">STEP</th><th>결과</th><th>확인한 시험 항목</th><th>수행</th></tr></thead>
              <tbody>
                {t.cases.map((c) => (
                  <tr key={c.id}>
                    <td className="mono">{c.id}</td><td>{c.kind}</td><td>{c.name}</td><td className="num">{c.steps}</td>
                    <td><span className={`badge ${c.verdict === 'PASS' ? 'ev-L3' : 'ev-L1'}`}>{VERDICT_LABEL[c.verdict] ?? c.verdict}</span></td>
                    <td className="mono small">{c.covers.join(', ')}</td><td className="muted small">{c.at}{c.by ? ` · ${c.by}` : ''}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {!!t.items.length && (
        <div className="card" style={{ marginTop: 16 }}>
          <h2>시험 항목</h2>
          <p className="sub">분석에서 나온 시험 항목입니다. 화면이 없는 항목(프로그램 내부·기존 자동 테스트)은 화면 시험으로 확인되지 않으며, 결과서의 제외 범위에 번호가 남습니다.</p>
          <div className="tbl-wrap">
            <table>
              <thead><tr><th style={{ width: 80 }}>번호</th><th>내용</th><th style={{ width: 110 }}>화면 시험</th></tr></thead>
              <tbody>
                {t.items.map((x) => (
                  <tr key={x.id}><td className="mono">{x.id}</td><td className="small">{x.desc}</td>
                    <td>{x.covered ? <span className="badge ev-L3">확인함</span> : <span className="muted small">확인 안 함</span>}</td></tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
}

/** (쓰지 않음) 예전 '요약' 탭의 산출물 초안 카드 — 산출물 탭으로 옮겼다. */
// eslint-disable-next-line @typescript-eslint/no-unused-vars
export function DeliverableCard({ id }: { id: string }) {
  const { data, error, loading } = useAsync(() => api.deliverables(id), [id]);
  const [busy, setBusy] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const run = async (type: string, format: string) => {
    setBusy(type + format);
    setErr(null);
    try {
      await downloadFile(api.deliverableUrl(id, type, format));
    } catch (e) {
      setErr((e as Error).message);
    } finally {
      setBusy(null);
    }
  };
  return (
    <div className="card deliverables" style={{ marginTop: 16 }}>
      <h2>산출물 초안</h2>
      <p className="sub">이 분석 결과를 그대로 옮겨 적은 초안입니다. 분석으로 알 수 없는 칸은 [확인 필요]로 남기니 담당자가 채워 주세요.</p>
      {loading && <Loading />}
      {error && <ErrorNote error={error} />}
      {data && (
        <div className="tbl-wrap">
          <table className="fix">
            <tbody>
              {data.items.map((it) => (
                <tr key={it.type}>
                  <td><b>{it.name}</b></td>
                  <td className="muted small">채울 칸 {it.toFill}{it.afterWork > 0 ? ` · 작업 뒤 적을 칸 ${it.afterWork}` : ''}</td>
                  <td style={{ textAlign: 'right', whiteSpace: 'nowrap' }}>
                    {data.formats.map((f) => (
                      <button key={f} className="btn xs" style={{ marginLeft: 6 }} onClick={() => run(it.type, f)} disabled={!!busy}>
                        {busy === it.type + f ? <span className="spin" /> : null}{FORMAT_LABEL[f] ?? f}
                      </button>
                    ))}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {err && <p className="ng small">{err}</p>}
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

const GROUPS: { label: string; kinds: Impact['kind'][] }[] = [
  { label: '화면', kinds: ['SCREEN'] },
  { label: '프로그램', kinds: ['SOURCE', 'SQL'] },
  { label: '데이터', kinds: ['TABLE', 'CODE'] },
  { label: '운영 환경', kinds: ['SERVER', 'COMPONENT', 'NETWORK'] },
];

/** 고칠 곳 — 화면·프로그램·데이터·운영 환경으로 묶고, 바꿀 내용을 앞에. 근거 위치는 작게. */
function ImpactTab({ d }: { d: Session }) {
  if (!d.trace) return <Pending what="TRACE" />;
  const lv = d.evidenceLevels ?? {};
  const keyOf = (k: string, t: string) => (KIND_KEY as Record<string, string>)[k] + ':' + t;
  const total = d.trace.impacts.length;
  const fresh = d.trace.impacts.filter((x) => x.newItem).length;
  return (
    <div className="grid" style={{ gap: 16 }}>
      <div className="panel">
        <div className="panel-head">
          <h2>고칠 곳 <span className="count">{total}</span></h2>
          <span className="ink2 small">{fresh ? `새로 만들 것 ${fresh} · ` : ''}<span className="dot-ok" /> 소스 코드로 위치 확인 <span className="dot-cite" /> 근거 위치 인용 <span className="dot-none" /> 근거 없음</span>
        </div>
        {GROUPS.map((g) => {
          const items = d.trace!.impacts.filter((im) => g.kinds.includes(im.kind));
          if (items.length === 0) return null;
          return (
            <div key={g.label} className="fix-group">
              <div className="fix-group-head">{g.label} <span className="muted">{items.length}</span></div>
              <table className="fix">
                <tbody>
                  {items.map((im) => {
                    const level = lv[keyOf(im.kind, im.target)] ?? (im.newItem ? 'NEW' : 'L1');
                    return (
                      <tr key={im.kind + im.target}>
                        <td className="fix-what">{im.change}{im.newItem && <span className="tag t-new">신규</span>}</td>
                        <td className="fix-target mono" title={im.target}>{short(im.target)}</td>
                        <td className="fix-ev mono" title={`${LEVEL_TEXT[level]?.[1] ?? ''}${im.evidence ? ` · ${im.evidence}` : ''}`}>
                          <span className={`ev-dot ev-${level}`} aria-label={LEVEL_TEXT[level]?.[0]} />
                          {im.evidence ? short(im.evidence) : (im.newItem ? '새로 만듦' : '[확인 필요]')}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          );
        })}
      </div>
      {d.infra?.isInfra && <InfraCard infra={d.infra} />}
      {d.context && <ContextCards ctx={d.context} />}
      <ArtifactTab d={d} />
      {d.trace.excluded.length > 0 && (
        <div className="panel pad">
          <h2>살펴봤지만 고치지 않는 곳</h2>
          <ul className="checklist">{d.trace.excluded.map((x) => <li key={x.target}><span className="mono small">{short(x.target)}</span><span className="ink2">{x.reason}</span></li>)}</ul>
        </div>
      )}
    </div>
  );
}

/** 리플이 소스·운영 환경 목록에서 기계적으로 찾은 후보 전체 — 개발자용, 기록 탭에서 접어서. */
function CandidateCard({ d }: { d: Session }) {
  const cands = d.candidates ?? [];
  const must = cands.filter((c) => c.enforced).length;
  return (
    <div className="panel pad">
      <details className="more">
        <summary>리플이 찾은 후보 {cands.length}곳 (그중 빠뜨리면 돌려보내는 곳 {must}곳)</summary>
        <div className="tbl-wrap">
          <table>
            <thead><tr><th>필수</th><th>후보</th><th>근거 위치</th><th>찾은 이유</th></tr></thead>
            <tbody>
              {[...cands].sort((a, b) => Number(b.enforced) - Number(a.enforced)).map((c) => (
                <tr key={c.key}>
                  <td>{c.enforced ? <span className="tag t-ask">필수</span> : <span className="muted">—</span>}</td>
                  <td className="mono wrap-any" title={c.key} style={{ minWidth: 220 }}>{short(c.key)}</td>
                  <td className="mono muted wrap-any" title={c.evidence} style={{ minWidth: 200 }}>{short(c.evidence)}</td>
                  <td className="ink2 small">{c.reasons.map(short).join(' · ')}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>
    </div>
  );
}

function RiskTab({ d }: { d: Session }) {
  if (!d.risk || !d.effort) return <Pending what="RISK·EFFORT_BASIS" />;
  const e = d.effort;
  const hit = d.risk.factors.filter((f) => f.score > 0);
  const zero = d.risk.factors.length - hit.length;
  const maxLine = Math.max(...e.lines.map((l) => l.max), 0.1);
  return (
    <div className="grid g2">
      <div className="card">
        <h2>위험도 <LevelBadge level={d.risk.level} score={d.risk.score} /></h2>
        <p className="sub">점수가 붙은 요인 {hit.length}개 · 9점 이상 상, 5점 이상 중{zero ? ` · 나머지 ${zero}개 요인은 0점` : ''}</p>
        <table>
          <thead><tr><th>요인</th><th className="num">점수</th><th>근거</th></tr></thead>
          <tbody>{hit.map((f) => (
            <tr key={f.id}><td className="nowrap">{f.name}</td><td className="num"><span className="pips" aria-label={`${f.score}점`}>{[1, 2, 3].map((n) => <i key={n} className={n <= f.score ? 'on' : ''} />)}</span></td><td className="small ink2">{f.basis}</td></tr>
          ))}</tbody>
        </table>
      </div>
      <div className="card">
        <h2>예상 공수 {fmtMd(e.min)}~{fmtMd(e.max)} MD</h2>
        <p className="sub">고칠 곳마다 기준 공수를 더한 참고 범위 · 단가와 금액은 검토·승인에서 확정</p>
        <div className="tbl-wrap">
          <table>
            <thead><tr><th>항목</th><th>구분</th><th>범위</th><th className="num">MD</th></tr></thead>
            <tbody>
              {e.lines.map((l, i) => (
                <tr key={i}>
                  <td className="wrap-any small" title={l.item}>{humanItem(l.item)}</td>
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
        <details className="more" style={{ marginTop: 12 }}><summary>계산 근거 {e.basis.length}줄</summary>
          <ul className="plain small ink2">{e.basis.map((b) => <li key={b}>{b}</li>)}</ul></details>
      </div>
      {e.tradeoff?.applicable && <TradeoffCard t={e.tradeoff} />}
      {e.precedents && <PrecedentCard p={e.precedents} min={e.min} max={e.max} />}
    </div>
  );
}

const PRIO_CLASS: Record<string, string> = { 낮음: 'lv-LOW', 보통: 'lv-MEDIUM', 높음: 'lv-HIGH', 필수: 'sc-NEW' };

/** 정액 계약 맞교환 — 돈을 더 받지 않고, 아직 안 만든 기능을 빼서 공수를 맞추는 조정안 (규칙 계산). */
function TradeoffCard({ t }: { t: Tradeoff }) {
  const need = t.need ?? 0;
  const scale = Math.max(need, t.planMd ?? 0, t.needMax ?? 0, 0.1);
  return (
    <div className="card trade-card" style={{ gridColumn: '1 / -1' }}>
      <div className="trade-head">
        <div>
          <h2>{t.primary ? '정액 계약 — 빼서 맞출 기능' : '정액 계약일 때 — 빼서 맞출 기능'} {t.primary ? <span className="badge sc-CHANGE">이 사업의 계약 방식</span> : <span className="badge">참고</span>}</h2>
          <p className="sub">총액이 정해진 계약이면 돈을 더 받지 않고, 아직 만들지 않은 기능을 빼거나 다음 사업으로 미뤄서 공수를 맞춥니다 · {t.contractDoc} 제9조</p>
        </div>
      </div>
      <p className={`trade-headline${t.covers ? '' : ' bad'}`}>{t.headline}</p>
      <div className="trade-bars" aria-label="필요 공수와 빼는 기능 공수 비교">
        <div className="trade-row"><span>이번 요청</span><div className="trade-track"><div className="trade-fill need" style={{ width: `${(need / scale) * 100}%` }} /></div><b>{fmtMd(need)} MD</b></div>
        <div className="trade-row"><span>빼는 기능</span><div className="trade-track">
          {t.plan?.map((x) => <div key={x.id} className="trade-fill cut" style={{ width: `${(x.md / scale) * 100}%` }} title={`${x.name} ${x.md} MD`} />)}
        </div><b>{fmtMd(t.planMd ?? 0)} MD</b></div>
      </div>
      <div className="tbl-wrap">
        <table>
          <thead><tr><th>빼는 기능</th><th>분류</th><th>우선순위</th><th className="num">MD</th><th>비고</th></tr></thead>
          <tbody>
            {t.plan?.map((x) => (
              <tr key={x.id}><td><b>{x.name}</b> <span className="muted small">{x.id}</span></td><td className="ink2">{x.category}</td>
                <td><span className={`badge ${PRIO_CLASS[x.priority] ?? ''}`}>{x.priority}</span></td><td className="num">{fmtMd(x.md)}</td><td className="small ink2">{x.cascade ? <span className="badge lv-MEDIUM" style={{ marginRight: 6 }}><span className="dot" />함께 빠짐</span> : null}{x.cascade || x.note || '—'}</td></tr>
            ))}
          </tbody>
        </table>
      </div>
      {t.approvalRequired && t.approval?.length ? (
        <div className="review-note" data-testid="tradeoff-approval" style={{ marginTop: 12, padding: "10px 14px" }}>
          <b>이 조정안은 제안입니다 — 확정까지 거칠 승인 절차</b>
          <ul className="plain small ink2" style={{ margin: '6px 0 0', listStyle: 'none', paddingLeft: 0 }}>{t.approval.map((a) => <li key={a}>{a}</li>)}</ul>
        </div>
      ) : null}
      <details className="more" style={{ marginTop: 12 }}><summary>후보 {t.candidates?.length ?? 0}개 · 빼면 안 되는 기능 {t.excluded?.length ?? 0}개 · 계산 근거</summary>
        <ul className="plain small ink2">
          {t.excluded?.map((x) => <li key={x.id}><b>{x.name}</b> ({x.priority} · {x.status}) — {x.reason}</li>)}
        </ul>
        <ul className="plain small ink2">{t.basis?.map((b) => <li key={b}>{b}</li>)}</ul>
      </details>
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
      <h2>같이 고칠 문서·다시 할 시험</h2>
      <p className="sub">결함 수정(무상)이면 문서는 그대로 두고 시험만 다시 합니다</p>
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

function HarnessTab({ d }: { d: Session }) {
  return (
    <div className="grid" style={{ gap: 16 }}>
      <div className="card">
        <h2>돌려보낸 AI 답변 <span className="count">{d.rejectionLog.length}</span></h2>
        <p className="sub">AI 답이 규칙에 어긋나면 리플이 이유와 함께 돌려보내고, AI 가 고쳐서 다시 냅니다</p>
        {d.rejectionLog.length === 0 ? <p className="ink2">돌려보낸 답 없음 — 모두 첫 제출에 규칙 검사 통과</p>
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
    <div className="card" id="continue" style={{ marginTop: 16 }}>
      <h2>이어서 분석하기 — {phaseLabel(p.id)}</h2>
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
        <details className="more" style={{ marginTop: 12 }}><summary>일정 계산 근거</summary>
          <ul className="plain small ink2">{sc.basis.map((b) => <li key={b}>{b}</li>)}</ul></details>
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

/** 공수 항목 이름 — 'SOURCE src/main/java/…/X.java' 같은 내부 표기를 '프로그램 …/X.java' 로. */
function humanItem(item: string) {
  const m = item.match(/^(SOURCE|SQL|SCREEN|TABLE|CODE|SERVER|COMPONENT|NETWORK)\s+(.*)$/);
  return m ? `${(KIND_LABEL as Record<string, string>)[m[1]] ?? m[1]} ${short(m[2])}` : short(item);
}
