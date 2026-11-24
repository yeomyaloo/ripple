import { api } from '../api';
import { ErrorNote, LevelBadge, Loading, ScopeBadge, StatTile, useAsync } from '../components/ui';
import { summarize } from './QualityPage';

/**
 * 실제 AI 분석 — Claude 가 리플에 연결해 직접 분석한 원본 기록(11.23 채팅 실시간 + 11.01 실측 15건)과, 지금 직접 해 보는 방법.
 * 시연 데이터(사람이 만든 정답 재생)와 달리 여기는 AI 가 실제로 낸 답이다. 키·인터넷 없이 볼 수 있다.
 */
export function AiRunsPage() {
  const r = useAsync(() => api.aiRuns());
  if (r.loading && !r.data) return <Loading text="실제 AI 분석 기록을 불러오는 중" />;
  if (r.error) return <ErrorNote error={r.error} />;
  const d = r.data!;
  const runs = d.runs;
  const live = runs.filter((x) => x.live);
  const measured = runs.filter((x) => !x.live);
  const rejected = measured.filter((x) => x.rejections > 0);
  const story = rejected[0];

  return (
    <>
      <div className="head">
        <div>
          <h1>실제 AI 분석</h1>
          <p>Claude가 리플에 연결해 직접 분석한 원본 기록 {runs.length}건입니다 (채팅으로 실시간 분석 {live.length}건 + {d.measuredAt} 실측 {measured.length}건). 시연 데이터는 사람이 만든 정답을 다시 돌린 것이고, 여기는 <b>AI가 실제로 낸 답</b>입니다.</p>
        </div>
      </div>

      <SameAnswerCard />

      <div className="grid g2" style={{ marginBottom: 16 }}>
        <div className="panel pad" data-testid="ai-live-howto">
          <h2>지금 직접 해 보기 (실시간)</h2>
          <ol className="small" style={{ margin: '6px 0 0', paddingLeft: 18, lineHeight: 1.7 }}>
            <li>압축을 푼 폴더에서 <b>AI분석_시작.bat</b> 더블클릭 (Claude Code 필요, API 키 불필요)</li>
            <li>Claude Code 창에 미리 적힌 요청으로 분석이 시작됩니다</li>
            <li>이 화면 <a href="#/">요청함</a>에 <b>'분석 중'</b> 줄이 생기고, 누르면 단계·거부·수정이 <b>2초마다 실시간</b>으로 올라옵니다</li>
          </ol>
          <p className="muted small" style={{ marginTop: 8 }}>AI 판단 4단계(요청 이해·영향 위치·비용 판단·개선 의견)는 Claude가, 검사와 위험도·공수·일정 계산은 리플이 합니다.</p>
        </div>
        {story && (
          <div className="panel pad" data-testid="ai-story">
            <h2>AI가 틀렸을 때 — 실제 기록</h2>
            <p className="small" style={{ margin: '6px 0' }}><b>{story.crId} {story.title}</b> ({story.run}회차)</p>
            <div className="note err small" style={{ margin: '6px 0' }}>리플이 거부: {short(story.rejectionLog[0])}</div>
            <p className="small">Claude가 이유를 읽고 고쳐 다시 냈고 통과했습니다. 같은 일이 {rejected.length}번 있었고 모두 한 번에 고쳐졌습니다. 틀린 근거가 결과에 실린 것은 0건입니다.</p>
            <a className="btn sm" href={`#/session/${encodeURIComponent(story.sessionId)}`}>이 분석 열어 보기 →</a>
          </div>
        )}
      </div>

      <div className="card" style={{ padding: 0 }}>
        <div className="tbl-wrap">
          <table data-testid="ai-runs">
            <thead>
              <tr><th>CR</th><th>요청</th><th className="num">회차</th><th>무상·유상</th><th>위험도</th><th className="num">고칠 곳</th><th className="num">제출</th><th>리플이 거부한 것</th><th className="num">걸린 시간</th></tr>
            </thead>
            <tbody>
              {runs.map((x) => (
                <tr key={x.runId} className="click" onClick={() => { window.location.hash = `#/session/${encodeURIComponent(x.sessionId)}`; }}>
                  <td><span className="mono">{x.crId}</span>{x.live && <div style={{ marginTop: 4 }}><span className="badge" title="11.23 Claude Code 채팅으로 실시간 분석한 기록"><span className="dot" style={{ background: 'var(--good)' }} />채팅 실시간</span></div>}</td>
                  <td><a href={`#/session/${encodeURIComponent(x.sessionId)}`}>{x.title}</a></td>
                  <td className="num">{x.live ? '—' : x.run}</td>
                  <td><ScopeBadge scope={x.scope} /></td>
                  <td><LevelBadge level={x.risk} /></td>
                  <td className="num">{x.impacts ?? '—'}</td>
                  <td className="num">{x.submissions}</td>
                  <td className="small">{x.rejections > 0 ? <span title={x.rejectionLog.join('\n')}>{x.rejections}번 — {short(x.rejectionLog[0], 60)}</span> : <span className="muted">없음 (한 번에 통과)</span>}</td>
                  <td className="num">{Math.round(x.durationMillis / 1000)}초</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
      <p className="muted small" style={{ marginTop: 10 }}>원본: <code>{d.source}</code> · 모델: {d.model} · '채팅 실시간'은 11.23 Claude Code 채팅으로 분석하며 화면에 실시간으로 올라온 기록이고, 나머지는 같은 요청을 3번씩 돌린 기록이라 회차끼리 비교하면 흔들림이 얼마나 줄었는지 볼 수 있습니다 (개발자 → 품질 지표).</p>
    </>
  );
}

/** 같은 요청을 3번 시키면 — 리플 없이(A) / 리플로(B) 실측 30회 원본(docs/experiment/results.json)에서 계산. */
function SameAnswerCard() {
  const ex = useAsync(() => api.experiment());
  if (!ex.data || ex.data.length === 0) return null;
  const a = summarize(ex.data, 'A');
  const b = summarize(ex.data, 'B');
  const p = (x: number) => `${Math.round(x * 100)}%`;
  return (
    <div className="panel pad" data-testid="ai-consistency" style={{ marginBottom: 16 }}>
      <h2>같은 요청을 여러 번 시키면 — 리플 없이 vs 리플로</h2>
      <p className="small muted" style={{ margin: '4px 0 10px' }}>
        같은 AI와 같은 사내 문서로 요청 {a.crs}건을 3번씩, 모두 {a.n + b.n}번 분석한 실측입니다(11.01).
        리플은 분석을 빨리 끝내려는 도구가 아니라, <b>누가 몇 번 물어도 같은 판단이 나오고 빠뜨리는 곳이 없게</b> 하려는 도구입니다.
      </p>
      <div className="tiles" style={{ marginBottom: 8 }}>
        <StatTile k="무상·유상 판정이 회차마다 바뀐 요청" v={`${a.scopeFlip}건 → ${b.scopeFlip}건`} d="같은 요청인데 물을 때마다 판정이 달라진 수" />
        <StatTile k="고칠 곳 목록이 매번 같은 정도" v={`${p(a.consistency)} → ${p(b.consistency)}`} d="3번 분석한 목록이 겹치는 비율 (100%면 매번 같음)" />
        <StatTile k="없는 파일·줄을 근거로 댄 수" v={`${a.evBad}번 → ${b.evBad}번`} d="AI가 지어낸 근거. 리플은 제출 때 막습니다" />
        <StatTile k="찾은 고칠 곳 중 맞는 것" v={`${p(a.precision)} → ${p(b.precision)}`} d={`빠뜨린 곳 ${a.missed}곳 → ${b.missed}곳`} />
      </div>
      <p className="small muted" style={{ margin: 0 }}>
        약점도 숨기지 않습니다: 이 실측에서 리플은 '신규'를 '변경'으로 본 판정이 6번 있었습니다(카카오페이 결제, 공지 상단 고정). 11.14 판정 규칙을 보강해
        같은 요청 6/6, 규칙을 만들 때 보지 않은 새 요청 8/8로 맞췄습니다 (docs/experiment-scope.md).
      </p>
    </div>
  );
}

function short(s?: string, n = 110) {
  if (!s) return '';
  const t = s.replace(/^[A-Z_]+:\s*/, '');
  return t.length > n ? `${t.slice(0, n)}…` : t;
}
