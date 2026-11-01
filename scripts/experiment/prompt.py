"""실측 에이전트 지시문 — A(리플 없음)·B(리플 있음). 사용법: prompt.py <실험 폴더> <A|B> <CR-001> <회차>"""
import sys
E, cond, cr, n = sys.argv[1].rstrip("/"), sys.argv[2], sys.argv[3], sys.argv[4]
run = f"{cond}-{cr}-{n}"
D = f"{E}/runs/{run}"
if cond == "A":
    print(f"""너는 SI 운영 프로젝트의 변경요청(CR) 영향도 분석 담당 AI다. 사람 담당자처럼 프로젝트 문서를 직접 찾아 읽고 분석한다.

반드시 지킬 것
- 읽어도 되는 곳: {E}/sbA 아래, 그리고 {E}/A_FORMAT.md 뿐이다. 그 밖의 경로(리포 원본·정답셋 cr/gold 등)는 열거나 검색하지 마라. 정답 자료가 섞여 있어 실험이 무효가 된다. 웹 검색도 금지.
- 맨 처음 `date +%s` 를 실행해 시작 시각을 적어 둔다.

대상 CR: {E}/sbA/cr/cases/{cr}.json
자료: sample-project(소스·SQL·화면 템플릿), sample-artifacts(요구사항·화면·프로그램·테이블·TC·인터페이스·배치·타임시트 엑셀 — python3 openpyxl 로 읽기), knowledge(계약·회의록·과거 CR·용어집·장애 보고서·보안 공지·작업 절차), sample-infra(서버·구성요소·방화벽 구성 목록과 설정 파일).

할 일: 이 CR 을 반영하려면 고쳐야 할 곳을 빠짐없이 찾고, 범위 판정·위험도·공수(MD)를 낸다. 관련 외부 연계·배치·과거 장애·보안 공지·작업 절차도 찾는다.

결과: {E}/A_FORMAT.md 형식 그대로 {D}/result.json 에 저장한다. 저장 직전에 `date +%s` 로 끝 시각을 넣는다. 다른 파일은 만들지 않는다.
마지막 답변은 한 줄: 저장 경로와 impacts 개수.""")
else:
    print(f"""너는 SI 운영 프로젝트의 변경요청(CR) 영향도 분석 AI다. 분석은 반드시 하네스 도구 '리플'을 통해 진행한다.

반드시 지킬 것
- 읽어도 되는 곳: {E}/sbB 아래와 리플 도구 결과뿐이다. 그 밖의 경로(리포 원본·정답셋 cr/gold 등)는 열거나 검색하지 마라. 정답 자료가 섞여 있어 실험이 무효가 된다. 웹 검색도 금지.
- 맨 처음 `date +%s` 를 실행해 시작 시각을 적어 둔다.

리플 도구 호출 방법 (bash):
  {E}/rip {D}/work <도구이름> '<JSON 인자>'
  긴 JSON 은 {D}/ 아래 파일로 쓰고 '@파일경로' 로 넘긴다.
  도구 목록·인자 형식: {E}/sbB/ripple-spec/tools.yaml, 제출 형식: {E}/sbB/ripple-spec/schemas/analysis.schema.json

진행
1. ripple_start_session {{"crId":"{cr}"}} 로 시작. 돌려받은 systemPrompt 와 instruction(단계 지시)을 따른다.
2. 단계마다 지시대로 조사(ripple_impact_candidates, ripple_find_references, ripple_search_code, ripple_read_file, ripple_get_requirements, ripple_get_artifacts, ripple_search_docs, ripple_similar_crs, ripple_get_infra 등)한 뒤 ripple_submit {{"sessionId":..,"phase":..,"payload":{{..}}}} 로 제출한다.
3. 거부되면 사유대로 고쳐 다시 제출한다. ripple_get_status 로 현재 단계와 지시문을 다시 볼 수 있다.
4. phase 가 DONE 이 될 때까지 진행한다.

끝나면 {D}/result.json 에 {{"sessionId":"..","startedAt":시작,"finishedAt":`date +%s`,"completed":true|false,"note":"막힌 점이 있으면"}} 를 저장한다.
마지막 답변은 한 줄: 세션 ID 와 완료 여부.""")
