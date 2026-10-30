import { useState } from 'react';
import { api, LEVEL_LABEL, SCOPE_LABEL, type CrItem, type Level, type Overview, type Scope, type SessionSummary } from '../api';
import { ErrorNote, LevelBadge, Loading, ScopeBadge, fmtMd, useAsync } from '../components/ui';
import { phaseLabel } from '../words';

/**
 * 홈 — 업무 현황. 영업·기획·개발 누구나 "지금 무엇을 해야 하고, 요청이 얼마나 쌓였고, 돈이 되는 건 얼마인지"를 본다.
 * 리플 자체의 정확도(품질 지표)는 개발자 메뉴로 분리.
 */
export function HomePage({ overview }: { overview: Overview | null }) {
  const list = useAsync(() => api.crs());
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState<string | null>(null);

  const fillDemo = async () => {
    setBusy(true);
    setMsg(null);
    try {
      const r = await api.replay('all');
      setMsg(`시연용 CR ${r.count}건을 분석해 채웠습니다.`);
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
  const done = crs.filter((c) => c.latest).map((c) => ({ c, s: c.latest! }));
  const running = crs.filter((c) => c.running).map((c) => ({ c, s: c.running! }));
  const scopeOf = (s: SessionSummary) => (s.finalScope ?? s.scope) as Scope | undefined;
  const riskOf = (s: SessionSummary) => (s.finalRisk ?? s.risk) as Level | undefined;
  const waitingReview = done.filter(({ s }) => s.reviewStatus !== 'APPROVED' && s.reviewStatus !== 'REJECTED');
  const approved = done.filter(({ s }) => s.reviewStatus === 'APPROVED');
  const free = done.filter(({ s }) => scopeOf(s) === 'IN_SCOPE');
  const paid = done.filter(({ s }) => scopeOf(s) === 'CHANGE' || scopeOf(s) === 'NEW');
  const high = done.filter(({ s }) => riskOf(s) === 'HIGH');
  const openQ = done.reduce((a, { s }) => a + (s.openQuestions ?? 0), 0);
  const paidMin = paid.reduce((a, { s }) => a + (s.finalMd ?? s.effortMin ?? 0), 0);
  const paidMax = paid.reduce((a, { s }) => a + (s.finalMd ?? s.effortMax ?? 0), 0);
  const recent = [...done].sort((a, b) => (b.s.completedAt ?? b.s.createdAt).localeCompare(a.s.completedAt ?? a.s.createdAt)).slice(0, 8);

  const todo: { c: CrItem; s: SessionSummary; what: string; href: string; action: string }[] = [
    ...running.map(({ c, s }) => ({ c, s, what: `분석 중 — 지금 '${phaseLabel(s.phase)}' 단계`, href: `#/session/${encodeURIComponent(s.sessionId)}`, action: '이어서 하기' })),
    ...waitingReview.map(({ c, s }) => ({
      c, s,
      what: s.openQuestions ? `분석 끝 — 담당자 검토 필요 · 확인할 것 ${s.openQuestions}건` : '분석 끝 — 담당자 검토 필요',
      href: `#/session/${encodeURIComponent(s.sessionId)}`, action: '검토하기',
    })),
  ];

  return (
    <>
      <div className="head">
        <div>
          <h1>홈</h1>
          <p>{overview?.project ?? '분석 대상 시스템'} — 변경 요청(CR)이 들어오면 어디가 바뀌는지, 무상인지 유상인지, 얼마나 걸리는지 정리합니다</p>
        </div>
        <div className="row">
          <a className="btn primary" href="#/intake">＋ 새 변경 요청</a>
          {done.length === 0 && <button className="btn" onClick={fillDemo} disabled={busy}>{busy ? <span className="spin" /> : '▶'} 시연 데이터 채우기</button>}
        </div>
      </div>
      {msg && <div className={`note ${msg.startsWith('실패') ? 'err' : 'okn'}`} style={{ marginBottom: 16 }}>{msg}</div>}

      <div className="home-kpis">
        <Kpi label="받은 요청" value={crs.length} unit="건" note={`분석 끝 ${done.length} · 분석 중 ${running.length}`} />
        <Kpi label="검토 기다림" value={waitingReview.length} unit="건" note={`승인 끝 ${approved.length}건`} tone={waitingReview.length ? 'warn' : undefined} href="#/crs" />
        <Kpi label="유상 (추가 비용)" value={paid.length} unit="건" note={`무상(기존 계약 범위) ${free.length}건`} tone="accent" />
        <Kpi label="유상 예상 공수" value={paid.length ? (Math.round(paidMin) === Math.round(paidMax) ? `${Math.round(paidMin)}` : `${Math.round(paidMin)}~${Math.round(paidMax)}`) : '0'} unit="MD"
          note="사람·일 기준 합계 (확정한 건은 확정값)" tone="accent" />
        <Kpi label="위험도 높음" value={high.length} unit="건" note="충분한 테스트·일정 여유 필요" tone={high.length ? 'bad' : undefined} />
        <Kpi label="고객 확인 필요" value={openQ} unit="건" note="요청서만으로 알 수 없어 물어봐야 할 것" tone={openQ ? 'warn' : undefined} />
      </div>

      <div className="grid g2" style={{ marginTop: 16 }}>
        <div className="card">
          <h2>지금 할 일 {todo.length > 0 && <span className="badge">{todo.length}</span>}</h2>
          <p className="sub">분석이 멈춰 있거나 담당자 검토가 필요한 요청</p>
          {todo.length === 0 ? <div className="empty">할 일이 없습니다 {done.length === 0 && '— 오른쪽 위에서 새 요청을 넣거나 시연 데이터를 채워 보세요'}</div> : (
            <ul className="todo">
              {todo.slice(0, 8).map((t) => (
                <li key={t.s.sessionId}>
                  <div>
                    <b className="mono">{t.c.crId}</b> {t.c.title}{t.s.draft && <span className="badge" style={{ marginLeft: 6 }}>문장 접수</span>}
                    <div className="ink2" style={{ fontSize: 12.5 }}>{t.what}</div>
                  </div>
                  <a className="btn sm" href={t.href}>{t.action} →</a>
                </li>
              ))}
              {todo.length > 8 && <li className="muted">… 그 밖에 {todo.length - 8}건 — <a href="#/crs">CR 목록</a></li>}
            </ul>
          )}
        </div>

        <div className="card">
          <h2>무상·유상 · 위험도</h2>
          <p className="sub">분석이 끝난 요청 {done.length}건 기준 (담당자가 바꾼 판정 반영)</p>
          <Stack title="무상·유상" parts={(['IN_SCOPE', 'CHANGE', 'NEW'] as Scope[]).map((k) => ({
            label: SCOPE_LABEL[k], value: done.filter(({ s }) => scopeOf(s) === k).length, cls: `sc-${k}`,
            help: k === 'IN_SCOPE' ? '기존 계약에 포함 — 추가 비용 없음' : k === 'CHANGE' ? '계약된 기능을 바꿈 — 추가 비용 협의' : '계약에 없는 새 기능 — 견적',
          }))} />
          <Stack title="위험도" parts={(['HIGH', 'MEDIUM', 'LOW'] as Level[]).map((k) => ({
            label: LEVEL_LABEL[k], value: done.filter(({ s }) => riskOf(s) === k).length, cls: `lv-${k}`,
            help: k === 'HIGH' ? '돈·데이터 구조·외부 연계 등 영향이 큼' : k === 'MEDIUM' ? '여러 곳을 함께 고쳐야 함' : '영향이 좁음',
          }))} />
        </div>
      </div>

      <div className="card" style={{ marginTop: 16, padding: 0 }}>
        <div style={{ padding: '14px 18px 4px' }}>
          <h2>최근 분석</h2>
          <p className="sub">요청을 누르면 상세 분석, '보고서'를 누르면 고객에게 줄 보고서(PDF·엑셀)로 갑니다</p>
        </div>
        {recent.length === 0 ? <div className="empty">아직 분석한 요청이 없습니다</div> : (
          <div className="tbl-wrap">
            <table>
              <thead><tr><th>CR</th><th>요청</th><th>무상·유상</th><th>위험도</th><th className="num">예상 공수</th><th>상태</th><th /></tr></thead>
              <tbody>
                {recent.map(({ c, s }) => (
                  <tr key={s.sessionId} className="click" onClick={() => { window.location.hash = `#/session/${encodeURIComponent(s.sessionId)}`; }}>
                    <td className="mono">{c.crId}</td>
                    <td>{c.title}<div className="muted" style={{ fontSize: 12 }}>{c.department}</div></td>
                    <td><ScopeBadge scope={scopeOf(s)} /></td>
                    <td><LevelBadge level={riskOf(s)} /></td>
                    <td className="num">{s.finalMd != null ? `${fmtMd(s.finalMd)} 확정` : `${fmtMd(s.effortMin)}~${fmtMd(s.effortMax)}`}</td>
                    <td>{s.reviewStatus === 'APPROVED' ? <span className="badge ev-L3">승인</span> : s.reviewStatus === 'REJECTED' ? <span className="badge ev-L1">반려</span> : <span className="badge">검토 전</span>}</td>
                    <td onClick={(e) => e.stopPropagation()}><a className="btn sm" href={`#/report/${encodeURIComponent(s.sessionId)}/summary`}>보고서</a></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </>
  );
}

function Kpi({ label, value, unit, note, tone, href }: { label: string; value: number | string; unit: string; note: string; tone?: 'warn' | 'bad' | 'accent'; href?: string }) {
  const body = (
    <>
      <div className="k">{label}</div>
      <div className="v">{value}<small>{unit}</small></div>
      <div className="d">{note}</div>
    </>
  );
  return href ? <a className={`tile home-kpi${tone ? ` t-${tone}` : ''}`} href={href}>{body}</a> : <div className={`tile home-kpi${tone ? ` t-${tone}` : ''}`}>{body}</div>;
}

function Stack({ title, parts }: { title: string; parts: { label: string; value: number; cls: string; help: string }[] }) {
  const total = parts.reduce((a, p) => a + p.value, 0);
  return (
    <div style={{ margin: '10px 0 14px' }}>
      <div className="ink2" style={{ fontSize: 12.5, marginBottom: 6 }}>{title}</div>
      <div className="stackbar" aria-label={title}>
        {total === 0 ? <span className="stack-empty" /> : parts.filter((p) => p.value > 0).map((p) => (
          <span key={p.label} className={`stack-seg ${p.cls}`} style={{ flex: p.value }} title={`${p.label} ${p.value}건 — ${p.help}`}>{p.value}</span>
        ))}
      </div>
      <ul className="stack-legend">
        {parts.map((p) => <li key={p.label}><i className={`stack-key ${p.cls}`} /><b>{p.label}</b> {p.value}건 <span className="muted">— {p.help}</span></li>)}
      </ul>
    </div>
  );
}
