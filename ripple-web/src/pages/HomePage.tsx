import { useState } from 'react';
import { api, SCHEDULE_LABEL, dateRange, type CrItem, type Level, type Overview, type Scope, type SessionSummary } from '../api';
import { ErrorNote, LevelBadge, Loading, ScopeBadge, fmtMd, useAsync, usePoll } from '../components/ui';
import { phaseLabel } from '../words';

type Filter = 'todo' | 'ask' | 'late' | 'all';

interface Row {
  c: CrItem;
  s?: SessionSummary;
  state: 'running' | 'review' | 'approved' | 'rejected' | 'none';
}

const RISK_ORDER: Record<string, number> = { HIGH: 0, MEDIUM: 1, LOW: 2 };
const SCHED_ORDER: Record<string, number> = { LATE: 0, TIGHT: 1, OK: 2, NONE: 3 };

/**
 * 홈 = 요청함. 담당자가 "지금 무엇부터 봐야 하나"에 답한다.
 * 급한 순서(분석 중 → 일정 위험 → 위험도 → 고객 확인)로 줄 세우고, 한 줄에 결론(비용·위험·공수·반영일)을 보여 준다.
 */
export function HomePage({ overview }: { overview: Overview | null }) {
  const list = useAsync(() => api.crs());
  usePoll(list.reload, 3000);
  const [filter, setFilter] = useState<Filter>('todo');
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState<string | null>(null);

  const fillDemo = async () => {
    setBusy(true);
    setMsg(null);
    try {
      const r = await api.replay('all');
      setMsg(`시연용 요청 ${r.count}건을 분석해 채웠습니다.`);
      list.reload();
    } catch (e) {
      setMsg(`실패: ${(e as Error).message}`);
    } finally {
      setBusy(false);
    }
  };

  if (list.loading && !list.data) return <Loading />;
  if (list.error) return <ErrorNote error={list.error} />;
  const crs = list.data ?? [];

  const rows: Row[] = crs.map((c) => {
    if (c.running) return { c, s: c.running, state: 'running' };
    const s = c.latest;
    if (!s) return { c, state: 'none' };
    const st = s.reviewStatus === 'APPROVED' ? 'approved' : s.reviewStatus === 'REJECTED' ? 'rejected' : 'review';
    return { c, s, state: st };
  });
  const scopeOf = (s?: SessionSummary) => (s?.finalScope ?? s?.scope) as Scope | undefined;
  const riskOf = (s?: SessionSummary) => (s?.finalRisk ?? s?.risk) as Level | undefined;
  const late = (r: Row) => r.s?.scheduleStatus === 'LATE' || r.s?.scheduleStatus === 'TIGHT';

  const todo = rows.filter((r) => r.state === 'running' || r.state === 'review');
  const ask = rows.filter((r) => (r.s?.openQuestions ?? 0) > 0 && r.state !== 'approved');
  const risky = rows.filter((r) => late(r) && r.state !== 'approved');
  const shown = (filter === 'todo' ? todo : filter === 'ask' ? ask : filter === 'late' ? risky : rows)
    .slice()
    .sort((a, b) => rank(a) - rank(b) || a.c.crId.localeCompare(b.c.crId));

  const done = rows.filter((r) => r.s && r.state !== 'running');
  const paid = done.filter((r) => scopeOf(r.s) === 'CHANGE' || scopeOf(r.s) === 'NEW');
  const paidMin = paid.reduce((a, r) => a + (r.s!.finalMd ?? r.s!.effortMin ?? 0), 0);
  const paidMax = paid.reduce((a, r) => a + (r.s!.finalMd ?? r.s!.effortMax ?? 0), 0);

  const filters: { id: Filter; label: string; n: number }[] = [
    { id: 'todo', label: '검토 대기', n: todo.length },
    { id: 'ask', label: '고객 확인 필요', n: ask.length },
    { id: 'late', label: '일정 위험', n: risky.length },
    { id: 'all', label: '전체', n: rows.length },
  ];

  return (
    <>
      <div className="head">
        <div>
          <h1>요청함</h1>
          <p>{overview?.project ?? '분석 대상 시스템'}</p>
        </div>
        <div className="row">
          {done.length === 0 && <button className="btn" onClick={fillDemo} disabled={busy}>{busy ? <span className="spin" /> : null}시연 데이터 채우기</button>}
          <a className="btn primary" href="#/intake">새 변경 요청</a>
        </div>
      </div>
      {msg && <div className={`note ${msg.startsWith('실패') ? 'err' : 'okn'}`} style={{ marginBottom: 16 }}>{msg}</div>}
      {(overview?.brokenSessions?.length ?? 0) > 0 && (
        <div className="note err" style={{ marginBottom: 16 }} data-testid="broken-sessions">
          <b>읽지 못한 분석 파일 {overview!.brokenSessions!.length}개</b> — 파일이 비어 있거나 중간에 잘려 아래 목록에 나오지 않습니다: {overview!.brokenSessions!.join(', ')}
          <br />파일은 그대로 두었습니다 ({overview!.sessionsDir}). 백업이 있으면 그것으로 바꾸고, 없으면 다른 곳으로 옮긴 뒤 다시 분석하세요.
        </div>
      )}

      <div className="inbox-bar">
        <div className="seg-filter" role="tablist" aria-label="요청 거르기">
          {filters.map((f) => (
            <button key={f.id} role="tab" aria-selected={filter === f.id} className={filter === f.id ? 'on' : ''} onClick={() => setFilter(f.id)}>
              {f.label} <b>{f.n}</b>
            </button>
          ))}
        </div>
        {paid.length > 0 && (
          <span className="ink2 inbox-sum">{overview?.contractType === 'FIXED' ? '정액 — 범위 조정 필요' : '유상'} {paid.length}건 · 예상 {Math.round(paidMin)}~{Math.round(paidMax)} MD</span>
        )}
      </div>

      <div className="panel">
        {shown.length === 0 ? (
          <div className="empty" data-testid="inbox-empty">
            {rows.length === 0 ? '받은 요청이 없습니다. 새 변경 요청을 넣어 보세요.'
              : done.length === 0 && todo.length === 0
                ? <>아직 분석한 요청이 없습니다. <a href="#/intake">새 변경 요청</a>으로 시작하세요{filter !== 'all' ? <> — 받아 둔 요청서 {rows.length}건은 '전체'에 있습니다</> : null}.</>
                : '이 조건에 맞는 요청이 없습니다.'}
          </div>
        ) : (
          <div className="tbl-wrap">
            <table className="inbox">
              <thead>
                <tr><th>요청</th><th>비용</th><th>위험</th><th className="num">예상 공수</th><th>운영 반영</th><th className="num">고객 확인</th><th>상태</th><th /></tr>
              </thead>
              <tbody>
                {shown.map((r) => {
                  const href = r.s ? `#/session/${encodeURIComponent(r.s.sessionId)}` : undefined;
                  return (
                    <tr key={r.c.crId} className={href ? 'click' : ''} onClick={() => { if (href) window.location.hash = href; }}>
                      <td>
                        <div className="req-title">{r.c.title}</div>
                        <div className="req-meta"><span className="mono">{r.c.crId}</span> · {r.c.department}{r.s?.categoryLabel && r.s.category !== 'APP' ? ` · ${r.s.categoryLabel}` : ''}</div>
                      </td>
                      <td>{r.state === 'running' || !r.s ? <span className="muted">—</span> : <ScopeBadge scope={scopeOf(r.s)} />}</td>
                      <td>{r.state === 'running' || !r.s ? <span className="muted">—</span> : <LevelBadge level={riskOf(r.s)} />}</td>
                      <td className="num">{!r.s || r.state === 'running' ? '—' : r.s.finalMd != null ? `${fmtMd(r.s.finalMd)}` : `${fmtMd(r.s.effortMin)}~${fmtMd(r.s.effortMax)}`}</td>
                      <td className="nowrap">
                        {r.s?.releaseMin ? (
                          <>
                            {dateRange(r.s.releaseMin, r.s.releaseMax ?? r.s.releaseMin)}
                            {late(r) && <span className={`sched-flag s-${r.s.scheduleStatus}`}>{SCHEDULE_LABEL[r.s.scheduleStatus!]}</span>}
                          </>
                        ) : <span className="muted">—</span>}
                      </td>
                      <td className="num">{r.s?.openQuestions ? <b>{r.s.openQuestions}</b> : <span className="muted">—</span>}</td>
                      <td><StateTag r={r} /></td>
                      <td onClick={(e) => e.stopPropagation()}>
                        {r.s && r.state !== 'running' && <a className="link-sm" href={`#/report/${encodeURIComponent(r.s.sessionId)}/summary`}>보고서</a>}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </>
  );
}

function rank(r: Row) {
  const st = r.state === 'running' ? 0 : r.state === 'review' ? 1 : r.state === 'none' ? 3 : 2;
  const sch = SCHED_ORDER[r.s?.scheduleStatus ?? 'NONE'] ?? 3;
  const risk = RISK_ORDER[(r.s?.finalRisk ?? r.s?.risk) ?? 'LOW'] ?? 2;
  const q = Math.min(9, r.s?.openQuestions ?? 0);
  return st * 1000 + sch * 100 + risk * 10 + (9 - q);
}

function StateTag({ r }: { r: Row }) {
  if (r.state === 'running') return <span className="state s-run" title={`지금 '${phaseLabel(r.s!.phase)}' 단계`}>분석 중</span>;
  if (r.state === 'review') return <span className="state s-review">검토 전</span>;
  if (r.state === 'approved') return <span className="state s-ok">승인</span>;
  if (r.state === 'rejected') return <span className="state s-no">반려</span>;
  return <span className="state">미분석</span>;
}
