import { useState } from 'react';
import { api, LEVEL_LABEL, SCOPE_LABEL, type ExperimentRun, type Metrics, type Overview, type Scope } from '../api';
import { ColumnChart, ErrorNote, Loading, Match, Mini, StatTile, pct, useAsync } from '../components/ui';

/** 품질 지표 — 리플 자체가 얼마나 정확한지(정답셋 비교). 숫자마다 '무엇을 재는지·좋은 방향'을 쉬운 말로 붙인다. */
export function QualityPage({ overview }: { overview: Overview | null }) {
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
          <h1>품질 지표</h1>
          <p>리플이 얼마나 정확하게 분석하는지 — 사람이 미리 만든 정답(정답셋 {overview?.crCount ?? '-'}건)과 비교한 결과입니다. 업무 현황은 <a href="#/">홈</a>에서 봅니다.</p>
        </div>
        <div className="row">
          <button className="btn primary" onClick={replayAll} disabled={busy}>
            {busy ? <span className="spin" /> : '▶'} 정답셋으로 다시 측정
          </button>
        </div>
      </div>
      {msg && <div className={`note ${msg.startsWith('실패') ? 'err' : 'okn'}`} style={{ marginBottom: 16 }}>{msg}</div>}
      <ExperimentCard />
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
      <div className="card guide-box" style={{ marginBottom: 16 }}>
        <b>읽는 법</b> — 모든 숫자는 <b>높을수록 좋습니다</b>(거부 횟수만 낮을수록 좋음). '정답'은 담당자가 CR 마다 미리 정해 둔 실제 수정 위치·판정입니다.
      </div>
      <div className="tiles">
        <StatTile k="위험도 규칙 일치율" v={noRuns ? '-' : `${s.riskMatch}/${s.evaluated}`}
          d={noRuns ? '재생 결과 없음' : `리플이 계산한 위험도(상·중·하)가 담당자 판단과 같은 비율 ${pct(s.riskMatch / s.evaluated)}`} />
        <StatTile k="놓치지 않은 비율" v={c.recall.toFixed(2)} d={`실제로 고쳐야 했던 ${c.goldTotal}곳 중 리플이 후보로 찾아낸 곳 ${c.inCandidates}곳`} />
        <StatTile k="'꼭 고쳐야 함' 적중률" v={c.enforcedPrecision.toFixed(2)} d={`리플이 '빠뜨리면 안 됨'으로 강제한 ${c.enforcedTotal}곳 중 실제로 고쳐야 했던 곳 ${c.enforcedHit}곳 — 헛경보 없음`} />
        <StatTile k="고칠 문서 찾기" v={noRuns ? '-' : s.artifactPrecision.toFixed(2)} unit={noRuns ? undefined : '정밀도'}
          d={noRuns ? '재생 결과 없음' : `수정할 요구사항·화면설계서·테스트케이스를 맞힌 비율 (놓치지 않은 비율 ${s.artifactRecall.toFixed(2)})`} />
        <StatTile k="근거가 확인된 비율" v={noRuns ? '-' : pct(s.graphConfirmedRatio)} d="영향 항목 중 소스 코드 분석으로 위치(파일:줄)가 확인된 비율" />
        <StatTile k="AI 답변 반려 횟수" v={noRuns ? '-' : s.avgRejections.toFixed(1)} unit="회"
          d={noRuns ? '' : `규칙 위반으로 AI 에게 다시 하라고 돌려보낸 평균 횟수 (낮을수록 좋음) · 평균 ${(s.avgDurationMs / 1000).toFixed(1)}초`} />
      </div>

      {noRuns ? (
        <div className="card"><div className="empty">아직 측정한 결과가 없습니다. 오른쪽 위 <b>정답셋으로 다시 측정</b>을 눌러 보세요.</div></div>
      ) : (
        <div className="grid g2">
          <div className="card">
            <h2>위험도 — 리플 계산 vs 담당자 판단</h2>
            <p className="sub">막대 = 리플 점수(위험 요인 13가지 합계 — 인프라 요인은 앱 요청이면 0점). 9점 이상이면 '상', 5점 이상 '중'. ✕ 표시 = 담당자 판단과 달라 규칙 보정이 필요한 CR</p>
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
            <h2>무상·유상 판정 분포</h2>
            <p className="sub">범위 내 = 기존 계약에 포함(추가 비용 없음) · 변경·신규 = 추가 비용 협의 대상</p>
            <div className="tiles" style={{ gridTemplateColumns: 'repeat(3, 1fr)' }}>
              {(Object.keys(scopeCount) as Scope[]).map((k) => (
                <StatTile key={k} k={SCOPE_LABEL[k]} v={scopeCount[k]} unit="건" />
              ))}
            </div>
            <h2 style={{ marginTop: 6 }}>CR별 예상 공수</h2>
            <p className="sub">사람·일(MD) 기준 범위 — 확정은 담당자가 합니다</p>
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
        <h2>수정 위치 찾기 — CR별</h2>
        <p className="sub">리플이 소스 코드를 분석해 '고쳐야 할 것 같은 곳(후보)'을 뽑고, 실제로 고쳐야 했던 곳(정답)과 비교합니다. '꼭 고쳐야 함'은 AI 가 빠뜨리면 리플이 받아 주지 않는 곳입니다</p>
        <div className="tbl-wrap">
          <table>
            <thead>
              <tr><th>CR</th><th className="num">후보</th><th className="num">꼭 고쳐야 함</th><th>정답 중 찾아낸 곳</th><th>정답 중 강제한 곳</th><th className="num">헛경보</th><th>놓친 곳</th></tr>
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
          <h2>CR별 판정 비교</h2>
          <p className="sub">최근 분석 결과와 정답 비교. '재생(replay)'은 AI 대신 정답을 넣고 리플의 계산·검증만 돌린 것이라 영향 범위가 1.00 인 것이 정상입니다</p>
          <div className="tbl-wrap">
            <table>
              <thead><tr><th>CR</th><th>방식</th><th>무상·유상</th><th>위험도</th><th className="num">맞힌 비율</th><th className="num">놓치지 않은 비율</th><th className="num" title="맞힘/잘못 넣음/놓침">문서 맞힘·오답·누락</th><th className="num">반려</th></tr></thead>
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
            <h2>분석 10단계</h2>
            <p className="sub">AI 는 판단만(파란색), 리플이 순서·검증·계산을 맡습니다(회색)</p>
            <div className="tbl-wrap">
              <table>
                <tbody>
                  {overview.phases.map((p, i) => (
                    <tr key={p.id}>
                      <td className="muted num" style={{ width: 24 }}>{i + 1}</td>
                      <td><b>{p.id}</b> <span className="ink2">{p.name}</span></td>
                      <td>{p.actor === 'AGENT' ? <span className="badge sc-CHANGE">AI 판단</span> : <span className="badge">리플 계산</span>}</td>
                      <td className="muted" style={{ fontSize: 12 }}>{p.gates.join(', ') || '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
          <div className="card">
            <h2>분석 대상 시스템</h2>
            <p className="sub">{overview.artifacts}</p>
            <dl className="kv">
              <dt>소스(클래스·메서드)</dt><dd>{overview.graph.classes} · {overview.graph.methods}</dd>
              <dt>호출 관계</dt><dd>{overview.graph.calls}</dd>
              <dt>SQL · 화면</dt><dd>{overview.graph.sql} · {overview.graph.templates}</dd>
              <dt>테이블</dt><dd>{overview.graph.tables}</dd>
              <dt>코드값 사용 위치</dt><dd>{overview.graph.occurrences}</dd>
              <dt>분석 시간</dt><dd>{overview.graph.buildMillis}ms</dd>
              <dt>코드값 묶음</dt>
              <dd><ul style={{ margin: 0, paddingLeft: 16 }}>{overview.graph.valueSetList.map((v) => <li key={v} className="mono" style={{ fontSize: 12 }}>{v}</li>)}</ul></dd>
              <dt>규칙 버전</dt><dd><code>{overview.specHash}</code> (protocol {overview.protocolVersion})</dd>
            </dl>
          </div>
        </div>
      )}
    </>
  );
}

/** 같은 요청을 여러 번 돌렸을 때 결과가 얼마나 같은가 — 실제 AI 30회 실측 원본(docs/experiment/results.json)에서 바로 계산. */
function jaccard(a: string[], b: string[]) {
  const A = new Set(a);
  const B = new Set(b);
  const inter = [...A].filter((x) => B.has(x)).length;
  const uni = new Set([...A, ...B]).size;
  return uni === 0 ? 1 : inter / uni;
}

export function summarize(runs: ExperimentRun[], cond: 'A' | 'B') {
  const rs = runs.filter((r) => r.cond === cond);
  const byCr = new Map<string, ExperimentRun[]>();
  rs.forEach((r) => byCr.set(r.cr, [...(byCr.get(r.cr) ?? []), r]));
  const sims: number[] = [];
  let scopeFlip = 0;
  byCr.forEach((g) => {
    for (let i = 0; i < g.length; i++) for (let j = i + 1; j < g.length; j++) sims.push(jaccard(g[i].set, g[j].set));
    if (new Set(g.map((x) => x.scope)).size > 1) scopeFlip++;
  });
  const avg = (xs: number[]) => (xs.length ? xs.reduce((a, b) => a + b, 0) / xs.length : 0);
  return {
    n: rs.length,
    crs: byCr.size,
    consistency: avg(sims),
    evBad: rs.reduce((a, r) => a + r.evidenceBad, 0),
    evTotal: rs.reduce((a, r) => a + r.evidenceTotal, 0),
    precision: avg(rs.map((r) => r.precision)),
    scopeFlip,
    listLen: avg(rs.map((r) => r.set.length)),
    missed: rs.reduce((a, r) => a + r.missed.length, 0),
  };
}

function ExperimentCard() {
  const ex = useAsync(() => api.experiment());
  if (!ex.data || ex.data.length === 0) return null;
  const a = summarize(ex.data, 'A');
  const b = summarize(ex.data, 'B');
  const rows: [string, string, string, string][] = [
    ['같은 요청 반복 일치도', a.consistency.toFixed(2), b.consistency.toFixed(2), '같은 CR 3회 결과의 겹침 비율 — 1이면 매번 같음'],
    ['판정이 회차마다 바뀐 CR', `${a.scopeFlip}건`, `${b.scopeFlip}건`, `${a.crs}건 중 무상/유상 범위 판정이 3회 안에서 달라진 수`],
    ['없는 줄을 가리킨 근거', `${a.evBad}/${a.evTotal}`, `${b.evBad}/${b.evTotal}`, '결과에 적힌 파일:줄이 실제로 없는 수'],
    ['고칠 곳 목록 정밀도', a.precision.toFixed(2), b.precision.toFixed(2), '찾은 것 중 정답 비율'],
    ['목록 길이 (평균)', a.listLen.toFixed(1), b.listLen.toFixed(1), '검토할 목록 — 짧을수록 군더더기 적음'],
  ];
  return (
    <div className="card" style={{ marginBottom: 16 }}>
      <h2>흔들림 — 같은 요청을 여러 번 돌리면</h2>
      <p className="sub">같은 AI·같은 문서로 리플 없이(A) / 리플로(B) CR {a.crs}건을 각 3회, 총 {a.n + b.n}회 돌린 실측 원본에서 바로 계산합니다 · docs/experiment/results.json</p>
      <div className="tbl-wrap">
        <table>
          <thead><tr><th>지표</th><th className="num">리플 없음</th><th className="num">리플 있음</th><th>읽는 법</th></tr></thead>
          <tbody>
            {rows.map(([k, x, y, d]) => (
              <tr key={k}><td><b>{k}</b></td><td className="num">{x}</td><td className="num"><b style={{ color: 'var(--accent-ink)' }}>{y}</b></td><td className="small ink2">{d}</td></tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}
