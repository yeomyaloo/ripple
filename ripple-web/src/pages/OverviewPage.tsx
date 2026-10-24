import { useState } from 'react';
import { api, LEVEL_LABEL, SCOPE_LABEL, type Metrics, type Overview, type Scope } from '../api';
import { ColumnChart, ErrorNote, Loading, Match, Mini, StatTile, pct, useAsync } from '../components/ui';

export function OverviewPage({ overview }: { overview: Overview | null }) {
  const m = useAsync(() => api.metrics());
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState<string | null>(null);

  const replayAll = async () => {
    setBusy(true);
    setMsg(null);
    try {
      const r = await api.replay('all');
      setMsg(`정답셋 ${r.count}건을 하네스 전 단계로 재생했습니다.`);
      m.reload();
    } catch (e) {
      setMsg(`실패: ${(e as Error).message}`);
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <div className="head">
        <div>
          <h1>개요</h1>
          <p>{overview?.project ?? '분석 대상'} · CR {overview?.crCount ?? '-'}건 · 세션 {overview?.sessionCount ?? '-'}개</p>
        </div>
        <div className="row">
          <button className="btn primary" onClick={replayAll} disabled={busy}>
            {busy ? <span className="spin" /> : '▶'} 정답셋 전체 재생
          </button>
        </div>
      </div>
      {msg && <div className={`note ${msg.startsWith('실패') ? 'err' : 'okn'}`} style={{ marginBottom: 16 }}>{msg}</div>}
      {m.loading && !m.data && <Loading />}
      {m.error && <ErrorNote error={m.error} />}
      {m.data && <Body data={m.data} overview={overview} />}
    </>
  );
}

function Body({ data, overview }: { data: Metrics; overview: Overview | null }) {
  const s = data.summary;
  const c = data.candidates;
  const noRuns = s.evaluated === 0;
  const scopeCount: Record<Scope, number> = { IN_SCOPE: 0, CHANGE: 0, NEW: 0 };
  data.perCr.forEach((r) => { scopeCount[r.scope] += 1; });
  const perCr = [...data.perCr].sort((a, b) => a.crId.localeCompare(b.crId));
  const effortMax = Math.max(1, ...perCr.map((r) => r.effortMax));

  return (
    <>
      <div className="tiles">
        <StatTile k="위험도 규칙 일치율" v={noRuns ? '-' : `${s.riskMatch}/${s.evaluated}`}
          d={noRuns ? '재생 결과 없음' : `사람 판정 대비 ${pct(s.riskMatch / s.evaluated)}`} />
        <StatTile k="그래프 후보 재현율" v={c.recall.toFixed(2)} d={`정답 수정대상 ${c.goldTotal}곳 중 ${c.inCandidates}곳`} />
        <StatTile k="필수 후보 정밀도" v={c.enforcedPrecision.toFixed(2)} d={`강제한 ${c.enforcedTotal}곳 중 정답 ${c.enforcedHit}곳`} />
        <StatTile k="산출물 매핑" v={noRuns ? '-' : s.artifactPrecision.toFixed(2)} unit={noRuns ? undefined : '정밀도'}
          d={noRuns ? '재생 결과 없음' : `재현율 ${s.artifactRecall.toFixed(2)} · rule-v1`} />
        <StatTile k="그래프 확인 근거(L3)" v={noRuns ? '-' : pct(s.graphConfirmedRatio)} d="기존 영향 항목 중 그래프로 확인된 비율" />
        <StatTile k="세션당 게이트 거부" v={noRuns ? '-' : s.avgRejections.toFixed(1)} unit="회"
          d={noRuns ? '' : `평균 분석 시간 ${(s.avgDurationMs / 1000).toFixed(1)}초`} />
      </div>

      {noRuns ? (
        <div className="card"><div className="empty">아직 완료된 분석이 없습니다. 오른쪽 위 <b>정답셋 전체 재생</b>을 눌러 보세요.</div></div>
      ) : (
        <div className="grid g2">
          <div className="card">
            <h2>위험도 점수 — 규칙 vs 사람 판정</h2>
            <p className="sub">막대 = 규칙 점수(8개 요인 합). 9점 이상 상, 5점 이상 중. ✕ = 사람 판정과 불일치(옅은 막대)</p>
            <ColumnChart
              height={300}
              refs={[{ value: 9, label: '상 9' }, { value: 5, label: '중 5' }]}
              bars={perCr.map((r) => ({
                key: r.crId,
                label: r.crId.replace('CR-0', ''),
                value: r.ruleScore,
                soft: !r.riskMatch,
                mark: r.riskMatch ? undefined : '✕',
                tip: (
                  <>
                    <b>{r.crId}</b>
                    규칙 {LEVEL_LABEL[r.ruleRisk]} ({r.ruleScore}점) · 사람 {LEVEL_LABEL[r.goldRisk]}
                    <br />{r.riskMatch ? '✓ 일치' : '✕ 불일치 — 보정 검토'}
                  </>
                ),
              }))}
            />
          </div>
          <div className="card">
            <h2>계약 범위 판정</h2>
            <p className="sub">최근 분석 기준 — 범위 내는 추가 비용 없음, 변경·신규는 유상 협의</p>
            <div className="tiles" style={{ gridTemplateColumns: 'repeat(3, 1fr)' }}>
              {(Object.keys(scopeCount) as Scope[]).map((k) => (
                <StatTile key={k} k={SCOPE_LABEL[k]} v={scopeCount[k]} unit="건" />
              ))}
            </div>
            <h2 style={{ marginTop: 6 }}>추가 소요 참고 범위</h2>
            <p className="sub">CR별 참고 MD (가정치 단위표, 총액은 담당자 확정)</p>
            <div style={{ display: 'flex', flexDirection: 'column', gap: 5 }}>
              {perCr.map((r) => (
                <a key={r.crId} href={`#/session/${encodeURIComponent(r.sessionId)}`}
                  style={{ display: 'grid', gridTemplateColumns: '58px 1fr 96px', gap: 10, alignItems: 'center', color: 'inherit' }}
                  title={`${r.crId} ${r.effortMin}~${r.effortMax} MD`}>
                  <span className="mono ink2">{r.crId}</span>
                  <div className="range"><div className="seg" style={{ left: `${(r.effortMin / effortMax) * 100}%`, width: `${Math.max(1.5, ((r.effortMax - r.effortMin) / effortMax) * 100)}%` }} /></div>
                  <span className="num ink2" style={{ fontSize: 12, textAlign: 'right' }}>{r.effortMin.toFixed(1)}~{r.effortMax.toFixed(1)} MD</span>
                </a>
              ))}
            </div>
          </div>
        </div>
      )}

      <div className="card" style={{ marginTop: 16 }}>
        <h2>영향 후보 품질 (정적 분석 그래프)</h2>
        <p className="sub">INTENT 키워드 가정치로 그래프 후보를 뽑아 정답 수정 대상과 비교. 필수 후보는 TRACE 에서 빠뜨리면 거부되는 곳</p>
        <div className="tbl-wrap">
          <table>
            <thead>
              <tr><th>CR</th><th className="num">후보</th><th className="num">필수</th><th>정답 중 후보 포함</th><th>정답 중 필수로 강제</th><th className="num">필수 오탐</th><th>놓친 곳</th></tr>
            </thead>
            <tbody>
              {c.rows.map((r) => (
                <tr key={r.crId}>
                  <td className="mono">{r.crId}</td>
                  <td className="num">{r.candidates}</td>
                  <td className="num">{r.enforced}</td>
                  <td><Mini value={r.inCandidates} max={r.goldTargets} /></td>
                  <td><Mini value={r.enforcedHit} max={r.goldTargets} /></td>
                  <td className="num">{r.enforcedFalse === 0 ? <span className="ok">0</span> : <span className="ng">{r.enforcedFalse}</span>}</td>
                  <td className="mono muted wrap-any">{r.missed.join(', ') || '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      {!noRuns && (
        <div className="card" style={{ marginTop: 16 }}>
          <h2>CR별 정확도</h2>
          <p className="sub">최근 완료 세션 vs 정답셋. 재생 모드는 에이전트 단계에 정답을 넣으므로 영향 범위 재현율 1.00 이 정상</p>
          <div className="tbl-wrap">
            <table>
              <thead><tr><th>CR</th><th>모드</th><th>범위 판정</th><th>위험도</th><th className="num">영향 정밀도</th><th className="num">영향 재현율</th><th className="num">산출물 TP/FP/FN</th><th className="num">거부</th></tr></thead>
              <tbody>
                {perCr.map((r) => (
                  <tr key={r.crId} className="click" onClick={() => { window.location.hash = `#/session/${encodeURIComponent(r.sessionId)}`; }}>
                    <td className="mono">{r.crId}</td>
                    <td className="muted">{r.mode}</td>
                    <td>{SCOPE_LABEL[r.scope]} <Match ok={r.scopeMatch} /></td>
                    <td>{LEVEL_LABEL[r.ruleRisk]} <Match ok={r.riskMatch} /></td>
                    <td className="num">{r.impactPrecision.toFixed(2)}</td>
                    <td className="num">{r.impactRecall.toFixed(2)}</td>
                    <td className="num">{r.artifactTp}/{r.artifactFp}/{r.artifactFn}</td>
                    <td className="num">{r.rejections}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {overview && (
        <div className="grid g2" style={{ marginTop: 16 }}>
          <div className="card">
            <h2>10단계 하네스</h2>
            <p className="sub">에이전트는 판단만, 하네스가 순서·검증·계산을 강제</p>
            <div className="tbl-wrap">
              <table>
                <tbody>
                  {overview.phases.map((p, i) => (
                    <tr key={p.id}>
                      <td className="muted num" style={{ width: 24 }}>{i + 1}</td>
                      <td><b>{p.id}</b> <span className="ink2">{p.name}</span></td>
                      <td>{p.actor === 'AGENT' ? <span className="badge sc-CHANGE">에이전트</span> : <span className="badge">하네스</span>}</td>
                      <td className="muted" style={{ fontSize: 12 }}>{p.gates.join(', ') || '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
          <div className="card">
            <h2>분석 대상 · 정적 분석 그래프</h2>
            <p className="sub">{overview.artifacts}</p>
            <dl className="kv">
              <dt>클래스·메서드</dt><dd>{overview.graph.classes} · {overview.graph.methods}</dd>
              <dt>호출 관계</dt><dd>{overview.graph.calls}</dd>
              <dt>SQL · 화면</dt><dd>{overview.graph.sql} · {overview.graph.templates}</dd>
              <dt>테이블</dt><dd>{overview.graph.tables}</dd>
              <dt>출현 위치</dt><dd>{overview.graph.occurrences}</dd>
              <dt>빌드 시간</dt><dd>{overview.graph.buildMillis}ms</dd>
              <dt>값 집합</dt>
              <dd><ul style={{ margin: 0, paddingLeft: 16 }}>{overview.graph.valueSetList.map((v) => <li key={v} className="mono" style={{ fontSize: 12 }}>{v}</li>)}</ul></dd>
              <dt>스펙 지문</dt><dd><code>{overview.specHash}</code> (protocol {overview.protocolVersion})</dd>
            </dl>
          </div>
        </div>
      )}
    </>
  );
}
