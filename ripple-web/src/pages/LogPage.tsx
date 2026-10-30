import { useMemo, useState } from 'react';
import { api } from '../api';
import { ErrorNote, Loading, useAsync } from '../components/ui';

const DECISION_STYLE: Record<string, string> = { ACCEPT: 'ok', REJECT: 'ng', HARNESS: 'ink2' };
const DECISION_LABEL: Record<string, string> = { ACCEPT: '✓ 통과', REJECT: '✕ AI 답변 반려', HARNESS: '⚙ 리플 계산', APPROVED: '✓ 승인', REJECTED: '✕ 반려', DRAFT: '임시 저장', PDF: 'PDF', XLSX: '엑셀' };

export function DecisionTable({ session, filter = '', decision = '' }: { session?: string; filter?: string; decision?: string }) {
  const r = useAsync(() => api.decisions(session, 500), [session]);
  const rows = useMemo(() => {
    const t = filter.trim().toLowerCase();
    return (r.data ?? []).filter((x) => (!decision || x.decision === decision)
      && (!t || `${x.session} ${x.phase} ${x.why} ${x.evidence} ${x.result}`.toLowerCase().includes(t)));
  }, [r.data, filter, decision]);
  if (r.loading && !r.data) return <Loading />;
  if (r.error) return <div style={{ padding: 16 }}><ErrorNote error={r.error} /></div>;
  return (
    <div className="tbl-wrap">
      <table>
        <thead><tr><th>시각</th>{!session && <th>분석 건</th>}<th>단계</th><th>결정</th><th>이유</th><th>근거</th><th>결과</th></tr></thead>
        <tbody>
          {rows.map((x, i) => (
            <tr key={i}>
              <td className="mono muted" style={{ whiteSpace: 'nowrap' }}>{x.ts.slice(5)}</td>
              {!session && <td className="mono"><a href={`#/session/${encodeURIComponent(x.session)}`}>{x.session}</a></td>}
              <td className="mono">{x.phase}</td>
              <td className={DECISION_STYLE[x.decision] ?? ''} style={{ whiteSpace: 'nowrap' }}>{DECISION_LABEL[x.decision] ?? x.decision}</td>
              <td className="wrap-any" style={{ fontSize: 12.5, maxWidth: 520 }}>{x.why}</td>
              <td className="mono muted wrap-any" style={{ fontSize: 12 }}>{x.evidence}</td>
              <td className="ink2 wrap-any" style={{ fontSize: 12.5 }}>{x.result}</td>
            </tr>
          ))}
          {rows.length === 0 && <tr><td colSpan={7}><div className="empty">기록이 없습니다</div></td></tr>}
        </tbody>
      </table>
    </div>
  );
}

export function LogPage({ session }: { session?: string }) {
  const [q, setQ] = useState('');
  const [decision, setDecision] = useState('');
  return (
    <>
      <div className="head">
        <div>
          <h1>처리 기록</h1>
          <p>요청 접수부터 AI 판단, 반려, 리플 계산, 담당자 승인, 파일 출력까지 누가 언제 무엇을 했는지 자동으로 남긴 기록입니다 (최근 500건, 지울 수 없음)</p>
        </div>
        <div className="row">
          <input type="search" placeholder="CR 번호·단계·내용 검색" value={q} onChange={(e) => setQ(e.target.value)} aria-label="기록 검색" />
          <select value={decision} onChange={(e) => setDecision(e.target.value)} aria-label="결정 필터">
            <option value="">결정 전체</option>
            <option value="ACCEPT">통과</option>
            <option value="REJECT">거부</option>
            <option value="HARNESS">리플 계산</option>
          </select>
        </div>
      </div>
      <div className="card" style={{ padding: 0 }}>
        <DecisionTable session={session} filter={q} decision={decision} />
      </div>
    </>
  );
}
