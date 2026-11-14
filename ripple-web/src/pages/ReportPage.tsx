import { useState } from 'react';
import { api, dateRange, type ClientReportData } from '../api';
import { ErrorNote, Loading, useAsync } from '../components/ui';
import { downloadFile } from '../components/download';

/**
 * 고객사 제출용 보고서 — KPI·차트 + 본문. 화면·PDF(헤드리스 브라우저 인쇄)·인쇄가 모두 이 화면을 쓴다.
 * 내부 정보(거부·프롬프트·정답셋)는 없다. 담당자 승인 전이면 '초안' 워터마크.
 * 경로: #/report/{세션}/{summary|detail}, PDF 용은 ?print=1 (도구 막대 숨김).
 */
export type Section = 'all' | 'impact' | 'scope' | 'risk' | 'schedule' | 'artifacts' | 'confirm';
export const SECTION_TITLE: Record<Section, string> = {
  all: '전체', impact: '영향 범위', scope: '무상·유상 판정', risk: '위험도·공수', schedule: '작업 일정', artifacts: '고칠 문서', confirm: '확인 요청',
};

export function ReportPage({ id, mode, section: sec }: { id: string; mode?: string; section?: string }) {
  const detail = mode === 'detail';
  const section = (sec && sec in SECTION_TITLE ? sec : 'all') as Section;
  const print = new URLSearchParams(window.location.search).get('print') === '1';
  const r = useAsync(() => api.clientReport(id, detail), [id, detail]);
  const [busy, setBusy] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);

  const download = async (kind: 'pdf' | 'xlsx') => {
    setBusy(kind);
    setErr(null);
    try {
      await downloadFile(api.exportUrl(kind, id, detail, section));
    } catch (e) {
      const x = e as Error & { status?: number };
      if (kind === 'pdf' && x.status === 409) {
        setErr(`${x.message} — 인쇄 창을 엽니다. 대상에서 'PDF로 저장'을 고르세요.`);
        setTimeout(() => window.print(), 600);
      } else {
        setErr(x.message);
      }
    } finally {
      setBusy(null);
    }
  };

  if (r.loading) return <div className="report-shell"><Loading /></div>;
  if (r.error || !r.data) return <div className="report-shell"><ErrorNote error={r.error ?? '보고서를 불러오지 못했습니다'} /></div>;
  const d = r.data;

  return (
    <div className={`report-shell${print ? ' printing' : ''}`}>
      {!print && (
        <div className="report-toolbar no-print">
          <a className="btn sm" href={`#/session/${encodeURIComponent(id)}`}>← 분석 화면</a>
          <div className="seg-toggle" role="group" aria-label="보고서 상세도">
            <a className={!detail ? 'on' : ''} href={`#/report/${encodeURIComponent(id)}/summary${section === 'all' ? '' : `/${section}`}`}>요약</a>
            <a className={detail ? 'on' : ''} href={`#/report/${encodeURIComponent(id)}/detail${section === 'all' ? '' : `/${section}`}`}>상세 (소스·근거 포함)</a>
          </div>
          <div className="seg-toggle" role="group" aria-label="보고서 범위">
            {(Object.keys(SECTION_TITLE) as Section[]).map((k) => (
              <a key={k} className={section === k ? 'on' : ''} href={`#/report/${encodeURIComponent(id)}/${detail ? 'detail' : 'summary'}${k === 'all' ? '' : `/${k}`}`}>{SECTION_TITLE[k]}</a>
            ))}
          </div>
          <span className="grow" />
          <button className="btn sm primary" onClick={() => download('pdf')} disabled={!!busy}>{busy === 'pdf' ? <span className="spin" /> : '⤓'} PDF</button>
          <button className="btn sm" onClick={() => download('xlsx')} disabled={!!busy}>{busy === 'xlsx' ? <span className="spin" /> : '⤓'} 엑셀</button>
          <button className="btn sm" onClick={() => window.print()}>인쇄</button>
        </div>
      )}
      {err && <div className="no-print" style={{ maxWidth: 880, margin: '0 auto 12px' }}><ErrorNote error={err} /></div>}
      <Paper d={d} section={section} />
    </div>
  );
}

function Paper({ d, section }: { d: ClientReportData; section: Section }) {
  const m = d.meta;
  const all = section === 'all';
  const show = (k: Section) => all || section === k;
  let n = 0;
  const no = () => ++n;
  const approved = m.status === 'APPROVED';
  return (
    <article className="paper" data-ready="1">
      {!approved && <div className="watermark" aria-hidden>{m.status === 'REJECTED' ? '반려' : '초안'}</div>}

      <header className="paper-head">
        <div className="brandline">
          <svg width="22" height="22" viewBox="0 0 32 32" aria-hidden>
            <circle cx="16" cy="16" r="4" fill="#2a78d6" />
            <circle cx="16" cy="16" r="9" fill="none" stroke="#2a78d6" strokeWidth="2" opacity=".6" />
            <circle cx="16" cy="16" r="14" fill="none" stroke="#2a78d6" strokeWidth="2" opacity=".3" />
          </svg>
          <span>변경요청 영향도 분석 보고서</span>
          <span className={`stamp st-${m.status}`}>{m.statusLabel}</span>
        </div>
        <h1>{m.crId} {m.title}{!all && <small className="part"> — {SECTION_TITLE[section]}</small>}</h1>
        <div className="paper-meta">
          <span>{m.project}{m.customer ? ` · ${m.customer}` : ''}</span>
          <span>요청 {m.department} · {m.requester} · {m.requestDate}</span>
          <span>희망 완료 {m.desiredDate} · 긴급도 {m.urgency}</span>
          <span>{m.version} · 분석 {m.analyzedAt}{m.reviewer ? ` · 검토 ${m.reviewer} ${m.reviewedAt}` : ''}</span>
        </div>
      </header>

      <section className="kpi-grid" aria-label="핵심 지표">
        {d.kpis.map((k) => (
          <div key={k.key} className={`kpi k-${k.key}`}>
            <div className="kpi-label">{k.label}</div>
            <div className="kpi-value">{k.value}<small>{k.unit}</small></div>
            <div className="kpi-note">{k.note}</div>
          </div>
        ))}
      </section>

      {all && <section className="chart-row">
        <div className="chart-card">
          <h3>영향 구성</h3>
          <Bars items={d.charts.impactByKind.map((x) => ({ label: x.label, value: x.count }))} unit="건" />
        </div>
        <div className="chart-card">
          <h3>위험 요인 (규칙 점수)</h3>
          <Bars items={d.charts.riskFactors.filter((f) => f.score > 0).map((f) => ({ label: f.name, value: f.score }))} max={3} unit="점"
            empty="점수가 있는 요인 없음" />
        </div>
        <div className="chart-card">
          <h3>공수 — 참고 범위 vs 과거 실적</h3>
          <EffortChart e={d.charts.effort} />
        </div>
      </section>}

      {all && <Section n={no()} title="요청 내용">
        <p className="quote-p">{m.content}</p>
      </Section>}

      {show('impact') && <Section n={no()} title={`영향 범위 (${d.impacts.reduce((a, g) => a + g.items.length, 0)}건)`}>
        <table className="ptable">
          <thead>
            <tr><th style={{ width: 92 }}>구분</th><th>대상</th><th>변경 내용</th>{m.detail && <th>근거</th>}</tr>
          </thead>
          <tbody>
            {d.impacts.flatMap((g) => g.items.map((it, i) => (
              <tr key={g.kind + i}>
                <td>{i === 0 ? <b>{g.label}</b> : ''}</td>
                <td>{it.name}{it.isNew && <span className="tag">신규</span>}{m.detail && it.target && it.target !== it.name && <div className="mono small">{it.target}</div>}</td>
                <td>{it.change}</td>
                {m.detail && <td className="mono small">{it.evidence}{it.level && <span className="tag">{it.level}</span>}</td>}
              </tr>
            )))}
          </tbody>
        </table>
        {!m.detail && <p className="small muted">소스 파일·SQL 경로와 근거(파일:줄)는 상세 보고서에 포함됩니다.</p>}
      </Section>}

      {show('impact') && d.infra && <Section n={no()} title={`운영 환경 영향 — 서비스 중단 ${d.infra.downtime ? '필요' : '없음'}`}>
        <p>{d.infra.downtimeNote}{d.infra.appCoupled ? ' · 앱과 묶인 구성요소라 앱 재빌드·회귀 시험을 함께 합니다.' : ''}</p>
        {d.infra.eosPassed.length > 0 && <p className="small">지원 종료(EOS) 지난 구성요소: {d.infra.eosPassed.join(', ')}</p>}
        <table className="ptable">
          <thead><tr><th>서버</th><th style={{ width: 52 }}>환경</th><th style={{ width: 72 }}>작업</th><th>작업 방식</th><th className="num" style={{ width: 64 }}>중단(분)</th></tr></thead>
          <tbody>
            {d.infra.servers.map((x) => (
              <tr key={x.id}><td className="mono small">{x.id}{x.isNew && <span className="tag">신규</span>}</td><td>{x.env}</td><td>{x.actionLabel}</td>
                <td className="small">{x.method}</td><td className="num">{x.downtimeMinutes || '—'}</td></tr>
            ))}
            {d.infra.network.map((n) => (
              <tr key={n.id}><td className="mono small">{n.id}{n.isNew && <span className="tag">신규</span>}</td><td>{n.env}</td><td>방화벽</td>
                <td className="small">{n.purpose} · {n.change}</td><td className="num">—</td></tr>
            ))}
          </tbody>
        </table>
      </Section>}

      {show('impact') && d.links && d.links.items.length + d.links.advisories.length > 0 && <Section n={no()} title="외부 연계·배치·보안 공지">
        {d.links.advisories.length > 0 && (
          <table className="ptable">
            <thead><tr><th>보안 공지</th><th style={{ width: 96 }}>구성요소</th><th style={{ width: 80 }}>운영 설치</th><th style={{ width: 120 }}>영향 버전</th><th style={{ width: 70 }}>해결</th><th>판정</th></tr></thead>
            <tbody>{d.links.advisories.map((a, i) => <tr key={i}><td className="small">{a.name}</td><td className="mono small">{a.component}</td><td className="mono small">{a.installed}</td>
              <td className="small">{a.affected}</td><td className="mono small">{a.fixedIn}</td><td className="small">{a.verdict}</td></tr>)}</tbody>
          </table>
        )}
        {d.links.items.length > 0 && (
          <table className="ptable">
            <thead><tr><th style={{ width: 92 }}>구분</th><th>대상</th><th>내용</th></tr></thead>
            <tbody>{d.links.items.map((x) => <tr key={x.name}><td>{x.kind}</td><td>{x.name}</td><td className="small">{x.detail}</td></tr>)}</tbody>
          </table>
        )}
      </Section>}

      {show('scope') && <Section n={no()} title={`무상·유상 판정 — ${d.scope.label}`}>
        <p>{d.scope.rationale}</p>
        {d.scope.reviewReason && <p className="review-note">담당자 수정 사유: {d.scope.reviewReason}</p>}
        {d.scope.quotes.map((q) => <blockquote key={q.id + q.text}><b>{q.id}</b> {q.text}</blockquote>)}
        {d.scope.quotes.length === 0 && <p className="muted">관련 기준선 요구사항 없음 — 신규 기능</p>}
      </Section>}

      {show('risk') && <Section n={no()} title={`위험도 — ${d.risk.label} ${d.risk.reviewReason ? `(담당자 수정 · 규칙 계산 ${d.risk.score}점)` : `(${d.risk.score}점)`}`}>
        {d.risk.reviewReason && <p className="review-note">담당자 수정 사유: {d.risk.reviewReason}</p>}
        <table className="ptable">
          <tbody>
            {d.charts.riskFactors.map((f) => <tr key={f.name}><td style={{ width: 150 }}>{f.name}</td><td style={{ width: 40 }} className="num">{f.score}</td><td className="small">{f.basis}</td></tr>)}
          </tbody>
        </table>
      </Section>}

      {show('risk') && <Section n={no()} title="공수·금액">
        <table className="ptable">
          <thead><tr><th>역할</th><th className="num">배분</th><th className="num">MD</th><th className="num">단가(MD당)</th><th className="num">금액</th></tr></thead>
          <tbody>
            {d.effort.roles.map((r) => (
              <tr key={r.name}>
                <td>{r.name}</td><td className="num">{Math.round(r.share * 100)}%</td>
                <td className="num">{range(r.mdMin, r.mdMax)}</td>
                <td className="num">{r.unitPrice != null ? won(r.unitPrice) : '[단가 입력]'}</td>
                <td className="num">{r.amountMin != null ? range(r.amountMin, r.amountMax ?? r.amountMin, won) : '[담당자 확정]'}</td>
              </tr>
            ))}
            <tr className="total">
              <td>합계</td><td />
              <td className="num">{d.effort.final != null ? `${d.effort.final} (확정)` : range(d.effort.min, d.effort.max)}</td><td />
              <td className="num">{d.effort.priced ? range(d.effort.amountMin!, d.effort.amountMax!, won) + '원' : '—'}</td>
            </tr>
          </tbody>
        </table>
        <ul className="small">
          {d.effort.final == null && <li>참고 범위는 영향 항목·산출물·회귀 테스트를 단위 공수로 합산하고 관리·버퍼를 더한 값입니다.</li>}
          {d.effort.precedents.n > 0 && <li>유사 과거 사례 {d.effort.precedents.n}건: {d.effort.precedents.items.map((p) => `${p.title}${p.actualMd != null ? ` ${p.actualMd} MD` : ''}`).join(', ')}</li>}
          {d.effort.externalNote && <li>{d.effort.externalNote}</li>}
          {d.effort.otherCosts?.map((c) => <li key={c}>공수 외 비용: {c} — <span className="blank">[확인 필요]</span></li>)}
        </ul>
      </Section>}

      {show('risk') && d.tradeoff && <Section n={no()} title={d.tradeoff.primary ? '정액 계약 — 범위 조정안' : '정액 계약일 때 — 범위 조정안 (참고)'}>
        <p><b>{d.tradeoff.headline}</b></p>
        <p className="small muted">총액이 정해진 계약이면 추가 금액 대신, 아직 착수하지 않은 기능을 빼거나 다음 사업으로 미뤄 공수를 맞춥니다 ({d.tradeoff.contractDoc} 제9조). 확정은 양측 PM 합의.</p>
        {d.tradeoff.plan.length > 0 && <table className="ptable">
          <thead><tr><th>빼거나 미룰 기능</th><th>분류</th><th>우선순위</th><th className="num">MD</th></tr></thead>
          <tbody>
            {d.tradeoff.plan.map((x) => <tr key={x.id}><td>{x.name} <span className="muted small">{x.id}</span></td><td>{x.category}</td><td>{x.priority}</td><td className="num">{x.md}</td></tr>)}
            <tr className="total"><td>합계</td><td /><td /><td className="num">{d.tradeoff.planMd} / 필요 {d.tradeoff.need}</td></tr>
          </tbody>
        </table>}
      </Section>}

      {show('schedule') && d.schedule && <Section n={no()} title={`작업 일정 — 운영 반영 ${dateRange(d.schedule.releaseMin, d.schedule.releaseMax)} (${d.schedule.statusLabel})`}>
        <p>{d.schedule.note}</p>
        {d.schedule.freezeNote && <p className="review-note">{d.schedule.freezeNote}</p>}
        <table className="ptable">
          <thead><tr><th>단계</th><th style={{ width: 110 }}>빠르면</th><th style={{ width: 110 }}>늦으면</th><th>비고</th></tr></thead>
          <tbody>
            {d.schedule.steps.map((st, i) => (
              <tr key={i}><td>{st.name}</td><td>{dateRange(st.fromMin, st.toMin)}</td><td>{dateRange(st.fromMax, st.toMax)}</td><td className="small">{st.note}</td></tr>
            ))}
          </tbody>
        </table>
        <ul className="small">{d.schedule.basis.map((b) => <li key={b}>{b}</li>)}<li>{d.schedule.mode}</li></ul>
      </Section>}

      {show('artifacts') && <Section n={no()} title="고칠 문서">
        <dl className="pkv">
          <dt>요구사항 정의서</dt><dd>{d.artifacts.requirements.join(', ') || '없음'}</dd>
          <dt>화면설계서</dt><dd>{d.artifacts.screens.join(', ') || '없음'}</dd>
          <dt>테스트</dt><dd>테스트케이스 {d.artifacts.testcases}건 수정·수행, 회귀 테스트 {d.artifacts.regression}건</dd>
        </dl>
      </Section>}

      {show('confirm') && <Section n={no()} title={`확인 요청 사항 (${d.confirmations.length}건)`}>
        {d.confirmations.length === 0 ? <p className="muted">없음</p> : (
          <table className="ptable">
            <thead><tr><th>확인할 내용</th><th style={{ width: '40%' }}>답변</th></tr></thead>
            <tbody>
              {d.confirmations.map((c) => <tr key={c.question}><td>{c.question}</td><td>{c.answer || <span className="blank">[확인 필요]</span>}</td></tr>)}
            </tbody>
          </table>
        )}
      </Section>}

      {all && d.improvements.length > 0 && (
        <Section n={no()} title="개선 제안 (참고)">
          <ul>{d.improvements.map((g) => <li key={g.title}><b>{g.title}</b> — {g.detail}</li>)}</ul>
        </Section>
      )}

      {all && <Section n={no()} title="확인·승인">
        {d.note && <p>{d.note}</p>}
        <div className="sign-row">
          <div className="sign"><span>요청 부서 확인</span><div /></div>
          <div className="sign"><span>수행사 검토 {m.reviewer && `(${m.reviewer})`}</span><div>{approved ? `승인 ${m.reviewedAt}` : ''}</div></div>
          <div className="sign"><span>고객사 승인</span><div /></div>
        </div>
      </Section>}

      <footer className="paper-foot">
        <p>{d.disclaimer}</p>
        <p className="mono">Ripple · 분석 번호 {m.sessionId} · 규칙 버전 {m.specHash}</p>
      </footer>
    </article>
  );
}

function Section({ n, title, children }: { n: number; title: string; children: React.ReactNode }) {
  return (
    <section className="psec">
      <h2><span>{n}</span>{title}</h2>
      {children}
    </section>
  );
}

function Bars({ items, max, unit, empty = '없음' }: { items: { label: string; value: number }[]; max?: number; unit: string; empty?: string }) {
  if (items.length === 0) return <p className="muted small">{empty}</p>;
  const top = max ?? Math.max(...items.map((x) => x.value), 1);
  return (
    <div className="pbars">
      {items.map((x) => (
        <div key={x.label} className="pbar">
          <span className="pbar-label">{x.label}</span>
          <span className="pbar-track"><span className="pbar-fill" style={{ width: `${Math.min(100, (x.value / top) * 100)}%` }} /></span>
          <span className="pbar-val">{x.value}{unit}</span>
        </div>
      ))}
    </div>
  );
}

function EffortChart({ e }: { e: ClientReportData['charts']['effort'] }) {
  const scale = Math.max(e.max, e.final ?? 0, ...e.precedents.map((p) => p.md), 1) * 1.12;
  const pct = (v: number) => `${(v / scale) * 100}%`;
  return (
    <div className="echart">
      <div className="etrack">
        <div className="eband" style={{ left: pct(e.min), width: pct(e.max - e.min) }} />
        {e.precedents.map((p) => <div key={p.label} className="edot" style={{ left: pct(p.md) }} title={`${p.label} ${p.md} MD`} />)}
        {e.final != null && <div className="efinal" style={{ left: pct(e.final) }} />}
      </div>
      <div className="eaxis"><span>0</span><span>{Math.round(scale)} MD</span></div>
      <div className="elegend">
        <span><i className="k-band" />참고 {e.min}~{e.max}</span>
        {e.precedents.length > 0 && <span><i className="k-dot" />과거 실적 {e.precedents.length}건</span>}
        {e.final != null && <span><i className="k-final" />확정 {e.final}</span>}
      </div>
    </div>
  );
}

function won(v: number) {
  return Math.round(v).toLocaleString('ko-KR');
}

function range(a: number, b: number, f: (v: number) => string = (v) => String(v)) {
  return a === b ? f(a) : `${f(a)}~${f(b)}`;
}
