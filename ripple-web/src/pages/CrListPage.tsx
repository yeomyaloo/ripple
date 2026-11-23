import { useMemo, useState } from 'react';
import { api, type CrItem, type Level, type Scope } from '../api';
import { ErrorNote, LevelBadge, Loading, Range, ScopeBadge, useAsync, usePoll } from '../components/ui';
import { phaseLabel } from '../words';

export function CrListPage() {
  const list = useAsync(() => api.crs());
  usePoll(list.reload, 3000);
  const [qText, setQ] = useState('');
  const [scope, setScope] = useState<'' | Scope>('');
  const [risk, setRisk] = useState<'' | Level>('');
  const [busy, setBusy] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);

  const rows = useMemo(() => {
    const t = qText.trim().toLowerCase();
    return (list.data ?? []).filter((c) =>
      (!t || `${c.crId} ${c.title} ${c.department} ${c.content ?? ''}`.toLowerCase().includes(t))
      && (!scope || c.latest?.scope === scope)
      && (!risk || c.latest?.risk === risk));
  }, [list.data, qText, scope, risk]);
  const effortMax = Math.max(1, ...(list.data ?? []).map((c) => c.latest?.effortMax ?? 0));

  const replay = async (cr: string) => {
    setBusy(cr);
    setErr(null);
    try {
      const r = await api.replay(cr);
      if (cr !== 'all' && r.sessions[0]) {
        window.location.hash = `#/session/${encodeURIComponent(r.sessions[0].sessionId)}`;
      } else {
        list.reload();
      }
    } catch (e) {
      setErr((e as Error).message);
    } finally {
      setBusy(null);
    }
  };

  return (
    <>
      <div className="head">
        <div>
          <h1>CR 목록</h1>
          <p>들어온 변경 요청 전체입니다. 줄을 누르면 분석 결과를, '보고서'를 누르면 고객용 보고서를 엽니다.</p>
        </div>
        <div className="row">
          <input type="search" placeholder="번호·제목·부서·내용 검색" value={qText} onChange={(e) => setQ(e.target.value)} aria-label="CR 검색" />
          <select value={scope} onChange={(e) => setScope(e.target.value as Scope | '')} aria-label="범위 판정 필터">
            <option value="">무상·유상 전체</option>
            <option value="IN_SCOPE">범위 내</option>
            <option value="CHANGE">변경</option>
            <option value="NEW">신규</option>
          </select>
          <select value={risk} onChange={(e) => setRisk(e.target.value as Level | '')} aria-label="위험도 필터">
            <option value="">위험도 전체</option>
            <option value="HIGH">상</option>
            <option value="MEDIUM">중</option>
            <option value="LOW">하</option>
          </select>
          <button className="btn" onClick={() => replay('all')} disabled={!!busy}>{busy === 'all' ? <span className="spin" /> : '▶'} 시연 데이터 전체 채우기</button>
        </div>
      </div>
      {err && <div style={{ marginBottom: 12 }}><ErrorNote error={err} /></div>}
      {list.loading && !list.data && <Loading />}
      {list.error && <ErrorNote error={list.error} />}
      {list.data && (
        <div className="card" style={{ padding: 0 }}>
          <div className="tbl-wrap">
            <table>
              <thead>
                <tr>
                  <th>CR</th><th>요청</th><th>긴급도</th><th>무상·유상</th><th>위험도</th>
                  <th className="num">바꿀 곳</th><th>예상 공수 (MD)</th><th>상태</th><th />
                </tr>
              </thead>
              <tbody>
                {rows.map((c) => <Row key={c.crId} c={c} effortMax={effortMax} busy={busy} onReplay={replay} />)}
                {rows.length === 0 && <tr><td colSpan={9}><div className="empty">조건에 맞는 CR 이 없습니다</div></td></tr>}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </>
  );
}

function Row({ c, effortMax, busy, onReplay }: { c: CrItem; effortMax: number; busy: string | null; onReplay: (cr: string) => void }) {
  const l = c.latest;
  const target = c.running ?? l;
  const open = () => { if (target) window.location.hash = `#/session/${encodeURIComponent(target.sessionId)}`; };
  return (
    <tr className={target ? 'click' : ''} onClick={open}>
      <td className="mono">{c.crId}</td>
      <td style={{ minWidth: 200 }}><b>{c.title}</b>{c.latest?.category && c.latest.category !== 'APP' && <span className={`badge ${c.latest.category === 'SECURITY' ? 'cat-SEC' : 'cat-INF'}`} style={{ marginLeft: 6 }} title={c.latest.downtime ? '운영 서비스 중단 필요' : '인프라·보안 변경'}>{c.latest.categoryLabel}{c.latest.downtime ? ' · 중단' : ''}</span>}{c.running && <span className="badge sc-CHANGE" style={{ marginLeft: 6 }} title="Claude 대화에서 이어서 분석 중">분석 중 · {phaseLabel(c.running.phase)}</span>}<div className="muted" style={{ fontSize: 13, maxWidth: 270, marginTop: 2, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>{c.department}{c.content ? ` · ${c.content}` : ''}</div></td>
      <td>{c.urgency}</td>
      <td><ScopeBadge scope={l?.finalScope ?? l?.scope} /></td>
      <td><LevelBadge level={l?.finalRisk ?? l?.risk} score={l?.finalRisk ? undefined : l?.riskScore} /></td>
      <td className="num">{l?.impacts ?? '-'}</td>
      <td style={{ minWidth: 120 }}>
        {l?.effortMax !== undefined ? (
          <div style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
            <div style={{ flex: 1 }}><Range min={l.effortMin ?? 0} max={l.effortMax} scaleMax={effortMax} /></div>
            <span className="num ink2" style={{ fontSize: 12 }}>{l.effortMin?.toFixed(1)}~{l.effortMax.toFixed(1)}</span>
          </div>
        ) : <span className="muted">미분석</span>}
      </td>
      <td>{!l ? <span className="muted">—</span> : l.reviewStatus === 'APPROVED' ? <span className="badge ev-L3">승인</span>
        : l.reviewStatus === 'REJECTED' ? <span className="badge ev-L1">반려</span> : <span className="badge" title={l.warnings ? `점검 경고 ${l.warnings}건` : ''}>검토 전{l.warnings ? ' ⚠' : ''}</span>}</td>
      <td onClick={(e) => e.stopPropagation()} style={{ whiteSpace: 'nowrap' }}>
        {l && <a className="btn xs" href={`#/report/${encodeURIComponent(l.sessionId)}/summary`} style={{ marginRight: 4 }}>보고서</a>}
        {c.hasGold && (
          <button className="btn xs" onClick={() => onReplay(c.crId)} disabled={!!busy} title="미리 만든 정답으로 분석 과정을 시연합니다 (AI 사용 안 함)">
            {busy === c.crId ? <span className="spin" /> : '▶'} 시연
          </button>
        )}
      </td>
    </tr>
  );
}
