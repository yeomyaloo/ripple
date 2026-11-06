import { useState } from 'react';

/**
 * 리플 소개 — 처음 보는 사람(심사위원·새 담당자)이 화면 안에서 구조를 이해하도록.
 * AI·리플·담당자가 각각 무엇을 하는지, 10단계, 돌려보내기 사례, 읽는 자료, 화면 흐름, 실행 방법.
 */

type Who = 'ai' | 'rp' | 'hu';
interface Step { id: string; name: string; who: Who; what: string; input: string; output: string; checks: [boolean, string][]; ex?: string }

const STEPS: Step[] = [
  { id: 'INTAKE', name: '요청 접수', who: 'rp', what: '요청서 양식이 맞는지 확인합니다. 한두 문장으로 말한 요청이면 요청서 초안을 만듭니다.',
    input: '요청서(엑셀·JSON) 또는 문장', output: '정리된 요청서', checks: [[false, '필수 칸이 다 있는지, 날짜·긴급도 형식이 맞는지']] },
  { id: 'INTENT', name: '요청 이해', who: 'ai', what: '요청서를 읽고 무엇을 바꾸려는지 정리합니다. 리플은 용어집과 비슷한 과거 요청을 지시문에 붙여 줍니다.',
    input: '요청서 + 용어집 + 비슷한 과거 요청', output: '변경 유형, 키워드, 추가할 값, 외부 연계, 고객에게 물을 것',
    checks: [[true, '정해진 칸과 허용된 값만 썼는지'], [true, '인프라 구성요소는 운영 환경 목록에 있는 것만']],
    ex: 'VIP 등급 요청 → 변경 유형 "코드값 추가 + 정책값 변경", 추가할 값 VIP, 고객에게 물을 것 2건' },
  { id: 'TRACE', name: '고칠 곳 찾기', who: 'ai', what: '고칠 화면·프로그램·DB·서버를 고르고 각각 근거 위치(파일:줄)를 댑니다. 리플은 코드 지도에서 "꼭 고쳐야 할 후보"를 미리 뽑아 줍니다.',
    input: '요청 이해 결과 + 리플이 뽑은 후보', output: '고칠 곳 목록과 근거 위치, 살펴봤지만 빼는 곳(이유 필수)',
    checks: [[true, '실제 있는 대상만'], [true, '근거 위치를 반드시 적음'], [true, '근거 줄이 실제 파일에 있음'], [true, '꼭 고쳐야 할 후보를 빠뜨리지 않음 (빼려면 이유)']],
    ex: 'VIP 등급 → 후보 28곳 중 꼭 고쳐야 할 곳 11곳. AI가 11곳을 모두 내야 통과' },
  { id: 'SCOPE', name: '무상·유상 판단', who: 'ai', what: '계약된 요구사항과 비교해 범위 내(무상)인지, 변경·신규(유상)인지 판단합니다. 근거로 요구사항 원문을 그대로 옮겨 적어야 합니다.',
    input: '고칠 곳 + 요구사항 기준선 + 계약서·회의록', output: '범위 내 / 변경 / 신규, 근거 인용',
    checks: [[true, '있는 요구사항 번호만'], [true, '요구사항 원문을 한 글자도 다르지 않게 인용'], [true, '계약서·회의록 인용도 원문 그대로']],
    ex: 'VIP 등급 → 변경. 근거 REQ-MBR-004 "회원 등급은 브론즈, 실버, 골드 3단계로 운영한다."' },
  { id: 'ARTIFACT_MAP', name: '문서·연계 대조', who: 'rp', what: '고칠 곳에 연결된 요구사항서·화면설계서·테스트케이스를 찾습니다. 인터페이스·배치·과거 장애·보안 공지도 같은 대상과 겹치는지 대조합니다.',
    input: '고칠 곳 목록', output: '같이 고칠 문서, 다시 할 시험, 연계 시험, 겹치는 장애, 보안 공지 판정',
    checks: [[false, '계산 단계라 돌려보내는 검사 없음']], ex: '결제 변경 → PG 승인·취소 연계 시험 + 결제 지연 장애의 재발 방지 항목' },
  { id: 'RISK', name: '위험도 계산', who: 'rp', what: '영향 범위, 금액 로직, DB 구조, 외부 연계, 서비스 중단 등 13가지 요인 점수를 더합니다. 9점 이상 상, 5점 이상 중.',
    input: '고칠 곳 + 운영 환경 영향', output: '상·중·하와 요인별 점수', checks: [[false, '같은 입력이면 같은 점수']], ex: 'VIP 등급 → 상 11점' },
  { id: 'EFFORT_BASIS', name: '공수·일정 계산', who: 'rp', what: '고칠 곳마다 정해 둔 단위 공수를 더하고 역할별로 나눕니다. 변경관리위원회·정기 점검 시간·변경 동결을 넣어 운영 반영 예정일을 냅니다.',
    input: '고칠 곳 + 문서·연계 + 단위표 + 일정 규칙', output: '공수 범위(MD), 역할 배분, 운영 반영 예정일, 비슷한 과거 실적',
    checks: [[false, '같은 입력이면 같은 숫자']], ex: 'VIP 등급 → 5.4~15.8 MD, 운영 반영 10/25~11/01, 비슷한 과거 요청 실적 9.5 MD' },
  { id: 'IMPROVE', name: '개선 제안', who: 'ai', what: '이번 기회에 함께 고치면 좋을 점을 제안합니다. 참고 의견이라 결론에는 영향이 없습니다.',
    input: '지금까지의 결과 + 과거 회고', output: '제안 목록', checks: [[true, '정해진 형식'], [true, '문서를 인용하면 원문 그대로']] },
  { id: 'COHERENCE', name: '앞뒤 점검', who: 'rp', what: '결과끼리 서로 맞지 않는 곳을 찾습니다. 예: 위험도 상인데 공수가 너무 적음, 희망일을 넘김, 외부 연계를 건드리는데 연계 대상이 비어 있음.',
    input: '모든 단계 결과', output: '경고와 [확인 필요] 빈칸 수', checks: [[false, '16가지 점검. 경고로 알려 주고 돌려보내지는 않음']] },
  { id: 'REPORT', name: '분석서 작성', who: 'rp', what: '영향도 분석서를 만듭니다. 모든 제출·거부·계산은 처리 기록에 남습니다.',
    input: '모든 단계 결과', output: '영향도 분석서, 처리 기록', checks: [[false, '근거 없는 칸은 지어내지 않고 [확인 필요]로 남김']] },
  { id: 'REVIEW', name: '검토·승인', who: 'hu', what: '담당자가 결론을 확인합니다. 판정을 바꾸면 이유를 꼭 적어야 합니다. 확정 공수, 단가, 고객 답을 넣고 승인합니다.',
    input: '분석 결과', output: '확정 판정·공수·금액, 검토 이력', checks: [[false, '판정을 바꿀 때 이유가 없으면 저장되지 않음']] },
  { id: 'EXPORT', name: '고객 보고서', who: 'hu', what: '승인하면 확정본 고객 보고서(PDF·엑셀)가 나갑니다. 내부 용어와 장애 이력은 빠집니다.',
    input: '승인된 결과', output: 'PDF·엑셀 보고서', checks: [[false, '승인 전에는 "검토 전" 표시가 찍힘']] },
];

const WHO: Record<Who, { label: string; row: number }> = {
  ai: { label: 'AI 판단', row: 1 },
  rp: { label: '리플 계산·검사', row: 2 },
  hu: { label: '담당자 확정', row: 3 },
};

export function AboutPage() {
  const [sel, setSel] = useState(2);
  const s = STEPS[sel];
  return (
    <div className="about">
      <div className="head">
        <div>
          <h1>리플 소개</h1>
          <p>변경 요청(CR) 한 장이 들어와 고객 보고서로 나가기까지, 누가 무엇을 하는지 한 화면에 정리했습니다.</p>
        </div>
      </div>

      <section>
        <h2>누가 무엇을 하나</h2>
        <p className="lead">AI는 판단만 하고, 숫자와 검사는 리플(코드)이 하고, 최종 확정은 담당자가 합니다.</p>
        <div className="about-roles">
          <div className="about-role ai">
            <div className="who"><i />AI (Claude)</div>
            <ul>
              <li>요청서를 읽고 무엇을 바꾸려는지 정리</li>
              <li>고칠 곳을 고르고 근거 위치를 댐</li>
              <li>무상인지 유상인지 판단 (요구사항 원문 인용)</li>
              <li>함께 고치면 좋을 점 제안</li>
            </ul>
            <p className="rule">사람 말로 된 요청을 이해하는 일. 규칙으로 못 하는 부분입니다.</p>
          </div>
          <div className="about-role rp">
            <div className="who"><i />리플</div>
            <ul>
              <li>AI 답을 검사하고, 틀리면 이유와 함께 돌려보냄</li>
              <li>꼭 고쳐야 할 후보를 코드에서 미리 뽑아 둠</li>
              <li>위험도·공수·일정을 규칙으로 계산</li>
              <li>장애 이력·보안 공지·연계 문서를 대조하고 분석서 작성</li>
            </ul>
            <p className="rule">같은 요청이면 같은 숫자가 나와야 하는 일. AI에게 맡기지 않습니다.</p>
          </div>
          <div className="about-role hu">
            <div className="who"><i />담당자</div>
            <ul>
              <li>결론을 보고, 판정을 고치면 이유를 남김</li>
              <li>확정 공수와 단가를 넣음</li>
              <li>고객 확인 사항의 답을 받아 적음</li>
              <li>승인하면 고객 보고서가 확정본으로 나감</li>
            </ul>
            <p className="rule">책임지는 일. 금액과 최종 판정은 사람이 정합니다.</p>
          </div>
        </div>
        <p className="about-note"><b>비유하면</b> AI는 분석을 맡은 신입 담당자이고, 리플은 그 결과를 한 줄씩 검토하는 체크리스트와 계산기입니다. 신입이 빠뜨리거나 근거 없이 쓰면 체크리스트가 바로 돌려보냅니다. 마지막 서명은 선임(담당자)이 합니다.</p>
      </section>

      <section>
        <h2>10단계 흐름</h2>
        <p className="lead">칸을 누르면 아래에 그 단계의 설명이 나옵니다. 보라색 칸에서만 AI가 일하고, 그 제출은 리플 검사를 통과해야 다음 단계로 넘어갑니다.</p>
        <div className="about-lanes-scroll">
          <div className="about-lanes" role="group" aria-label="단계 지도">
            {(['ai', 'rp', 'hu'] as Who[]).map((w) => (
              <div key={w} className={`lane-label ${w}`} style={{ gridRow: WHO[w].row }}>{WHO[w].label}</div>
            ))}
            {[1, 2, 3].map((r) => <div key={r} className={`lane-bg${r === 3 ? ' last' : ''}`} style={{ gridRow: r }} />)}
            {STEPS.map((st, i) => (
              <div key={st.id} className="cell" style={{ gridColumn: i + 2, gridRow: WHO[st.who].row }}>
                <button type="button" className={`step ${st.who}${sel === i ? ' on' : ''}`} aria-pressed={sel === i} onClick={() => setSel(i)}>
                  <span className="n">{i < 10 ? i + 1 : '–'}</span>
                  <span className="t">{st.name}</span>
                  {st.who === 'ai' && <span className="g">검사 {st.checks.length}개</span>}
                </button>
              </div>
            ))}
          </div>
        </div>
        <div className="panel pad about-detail" aria-live="polite">
          <div>
            <div className={`kicker ${s.who}`}>{sel < 10 ? `${sel + 1}단계 · ` : ''}{WHO[s.who].label}</div>
            <h3>{s.name}</h3>
            <p className="ink2">{s.what}</p>
            <dl className="io"><dt>받는 것</dt><dd>{s.input}</dd><dt>내는 것</dt><dd>{s.output}</dd></dl>
            {s.ex && <div className="ex"><b>예시 (CR-001 VIP 등급)</b><br />{s.ex}</div>}
          </div>
          <div>
            <div className="kicker rp">리플이 확인하는 것</div>
            <ul className="checks">
              {s.checks.map(([bounce, text]) => (
                <li key={text}><span className={bounce ? 'x' : 'c'}>{bounce ? '돌려보냄' : '확인'}</span><span>{text}</span></li>
              ))}
            </ul>
            {s.who === 'ai' && <p className="muted small" style={{ marginTop: 12 }}>"돌려보냄" 항목에 걸리면 이유와 함께 AI에게 돌아가고, AI가 고쳐 다시 내야 다음 단계로 갑니다.</p>}
          </div>
        </div>
      </section>

      <section>
        <h2>돌려보내기 — 실제로 있었던 일</h2>
        <p className="lead">실제 AI 실측에서 MySQL 8.0 업그레이드 요청(CR-019)을 분석할 때 생긴 일입니다. 같은 실수가 3번 모두 나왔고, 리플이 3번 모두 돌려보냈습니다.</p>
        <div className="about-bounce">
          <div className="b ai"><span className="tag">AI 제출</span><p>DB 설정 파일을 앱 소스로 적어 냄</p><pre>kind: SOURCE{'\n'}target: config/db/my.cnf</pre></div>
          <div className="arrow" aria-hidden>→</div>
          <div className="b no"><span className="tag">리플이 돌려보냄</span><p>"실제 있는 대상만" 검사 위반. 그 파일은 앱 소스 폴더에 없습니다.</p><pre>실제 있는 대상 검사 (요약){'\n'}config/db/my.cnf → 소스 폴더에 없음</pre></div>
          <div className="arrow" aria-hidden>→</div>
          <div className="b pass"><span className="tag">고쳐서 통과</span><p>AI가 운영 환경의 DB 구성요소 항목으로 옮겨 다시 냄</p><pre>kind: COMPONENT{'\n'}target: MYSQL57</pre></div>
        </div>
        <p className="muted small">리플 없이 AI 혼자 분석했을 때는 이런 항목이 결과에 그대로 남았습니다. 그래서 목록이 평균 15.3개로 길었고(리플 9.3개), 근거 위치가 틀린 줄이 5개 있었습니다(리플 0개).</p>
      </section>

      <section>
        <h2>리플이 읽는 자료</h2>
        <p className="lead">리플은 시작할 때 네 가지 자료로 색인을 만들어 두고, AI 답을 검사하고 숫자를 계산할 때 씁니다.</p>
        <div className="about-sources">
          <div className="panel pad"><h3>코드 지도</h3><code className="muted">sample-project/</code><p className="ink2">소스·SQL·화면에서 누가 누구를 부르는지, 어떤 값이 어디에 쓰이는지</p><p className="uses"><b>쓰는 곳</b> 꼭 고쳐야 할 후보, 근거 줄 확인</p></div>
          <div className="panel pad"><h3>산출물</h3><code className="muted">sample-artifacts/</code><p className="ink2">요구사항 기준선, 화면설계서, 테스트케이스, 인터페이스, 배치, 타임시트</p><p className="uses"><b>쓰는 곳</b> 무상·유상 원문 인용, 고칠 문서, 연계 시험</p></div>
          <div className="panel pad"><h3>지식 문서</h3><code className="muted">knowledge/</code><p className="ink2">과거 CR 실적, 계약서·회의록, 장애 보고서, 보안 공지, 절차. 넣은 PDF·워드·엑셀도 승인 후 여기에 더해짐</p><p className="uses"><b>쓰는 곳</b> 과거 실적, 계약 조항, 재발 방지</p></div>
          <div className="panel pad"><h3>운영 환경</h3><code className="muted">sample-infra/</code><p className="ink2">서버, 구성요소, 방화벽, 정기 점검 시간, 변경 동결 기간</p><p className="uses"><b>쓰는 곳</b> 작업할 서버, 서비스 중단, 운영 반영일</p></div>
        </div>
        <p className="muted small">규칙(단계 순서, 검사 목록, 위험도 요인, 공수 단위표, 일정 규칙)은 모두 <code>ripple-spec/</code> 파일에 있습니다. 규칙을 바꾸면 규칙 버전이 바뀌어, 어떤 규칙으로 분석했는지 기록에 남습니다.</p>
      </section>

      <section>
        <h2>화면 흐름</h2>
        <div className="about-screens panel">
          <a href="#/"><span className="q">무엇부터 봐야 하지?</span><b>요청함</b><span>급한 순서, 한 줄에 비용·위험·공수·반영일</span></a>
          <a href="#/crs"><span className="q">그래서 결론이 뭐야?</span><b>분석 상세</b><span>맨 위 결론 한 줄, 탭 5개</span></a>
          <a href="#/crs"><span className="q">이대로 나가도 되나?</span><b>검토·승인</b><span>판정을 고치면 이유 필수, 확정 공수·단가</span></a>
          <a href="#/crs"><span className="q">고객에게 뭘 보내지?</span><b>고객 보고서</b><span>PDF·엑셀, 내부 용어와 장애 이력은 빠짐</span></a>
        </div>
      </section>

      <section>
        <h2>실행 방법</h2>
        <p className="lead">입구는 네 개지만 안쪽은 하나입니다. 어디로 들어와도 같은 엔진, 같은 도구 16개, 같은 규칙을 씁니다.</p>
        <div className="about-modes">
          <div className="panel pad"><h3>채팅</h3><code className="muted">ripple.jar mcp</code><p className="ink2">Claude 데스크톱에서 대화로 분석. API 키 없이</p></div>
          <div className="panel pad"><h3>API</h3><code className="muted">ripple.jar api CR-001</code><p className="ink2">AI 호출까지 자동. API 키 필요</p></div>
          <div className="panel pad"><h3>대시보드</h3><code className="muted">ripple.jar dashboard</code><p className="ink2">지금 보고 있는 화면</p></div>
          <div className="panel pad"><h3>명령줄</h3><code className="muted">verify · replay · tool · ingest</code><p className="ink2">검증, 정답셋 재생, 실측, 문서 넣기</p></div>
        </div>
      </section>
    </div>
  );
}
