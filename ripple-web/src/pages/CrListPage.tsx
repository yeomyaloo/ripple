import { useMemo, useState } from 'react';
import { api, type CrItem, type Level, type Scope } from '../api';
import { ErrorNote, LevelBadge, Loading, Range, ScopeBadge, useAsync } from '../components/ui';

export function CrListPage() {
  const list = useAsync(() => api.crs());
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
          <p>가상 CR 15건과 업로드한 CR. 행을 누르면 최근 분석 결과를 엽니다.</p>
        </div>
        <div className="row">
          <input type="search" placeholder="번호·제목·부서·내용 검색" value={qText} onChange={(e) => setQ(e.target.value)} aria-label="CR 검색" />
          <select value={scope} onChange={(e) => setScope(e.target.value as Scope | '')} aria-label="범위 판정 필터">
            <option value="">범위 판정 전체</option>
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
          <button className="btn" onClick={() => replay('all')} disabled={!!busy}>{busy === 'all' ? <span className="spin" /> : '▶'} 전체 재생</button>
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
                  <th>CR</th><th>제목</th><th>부서</th><th>긴급도</th><th>범위 판정</th><th>위험도</th>
                  <th className="num">영향</th><th>참고 소요</th><th className="num">경고</th><th />
                </tr>
              </thead>
              <tbody>
                {rows.map((c) => <Row key={c.crId} c={c} effortMax={effortMax} busy={busy} onReplay={replay} />)}
                {rows.length === 0 && <tr><td colSpan={10}><div className="empty">조건에 맞는 CR 이 없습니다</div></td></tr>}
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
      <td style={{ minWidth: 220 }}><b>{c.title}</b>{c.running && <span className="badge sc-CHANGE" style={{ marginLeft: 6 }} title="채팅 모드에서 이어서 제출 중">진행 중 · {c.running.phase}</span>}{c.content && <div className="muted" style={{ fontSize: 12, maxWidth: 420, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>{c.content}</div>}</td>
      <td className="ink2">{c.department}</td>
      <td>{c.urgency}</td>
      <td><ScopeBadge scope={l?.scope} /></td>
      <td><LevelBadge level={l?.risk} score={l?.riskScore} /></td>
      <td className="num">{l?.impacts ?? '-'}</td>
      <td style={{ minWidth: 170 }}>
        {l?.effortMax !== undefined ? (
          <div style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
            <div style={{ flex: 1 }}><Range min={l.effortMin ?? 0} max={l.effortMax} scaleMax={effortMax} /></div>
            <span className="num ink2" style={{ fontSize: 12 }}>{l.effortMin?.toFixed(1)}~{l.effortMax.toFixed(1)}</span>
          </div>
        ) : <span className="muted">미분석</span>}
      </td>
      <td className="num">{l ? (l.warnings ? <span className="ng">⚠ {l.warnings}</span> : <span className="muted">0</span>) : '-'}</td>
      <td onClick={(e) => e.stopPropagation()}>
        {c.hasGold && (
          <button className="btn sm" onClick={() => onReplay(c.crId)} disabled={!!busy} title="정답셋을 에이전트 단계에 넣고 하네스 전 단계 실행">
            {busy === c.crId ? <span className="spin" /> : '▶'} 재생
          </button>
        )}
      </td>
    </tr>
  );
}
