/** 화면 문구 — 영업·기획·개발 누구나 알아듣는 말. 내부 단계 ID 는 화면 앞에 내세우지 않는다. */
export const PHASE_LABEL: Record<string, string> = {
  INTAKE: '요청 접수',
  INTENT: '요청 이해',
  TRACE: '영향 위치 찾기',
  SCOPE: '무상·유상 판정',
  ARTIFACT_MAP: '고칠 문서 찾기',
  RISK: '위험도 계산',
  EFFORT_BASIS: '공수 계산',
  IMPROVE: '개선 제안',
  COHERENCE: '앞뒤 점검',
  REPORT: '보고서 작성',
  REVIEW: '담당자 검토',
  EXPORT: '파일 출력',
};

export const PHASE_HELP: Record<string, string> = {
  INTAKE: '요청서 형식이 맞는지 확인합니다',
  INTENT: 'AI 가 요청서를 읽고 무엇을 바꾸려는지 정리합니다',
  TRACE: 'AI 가 고쳐야 할 화면·프로그램·DB 를 찾고, 리플이 소스 코드로 확인합니다',
  SCOPE: 'AI 가 계약된 요구사항과 비교해 무상(범위 내)인지 유상(변경·신규)인지 판단합니다',
  ARTIFACT_MAP: '고쳐야 할 요구사항서·화면설계서·테스트케이스를 리플이 찾습니다',
  RISK: '위험 요인(앱 8 + 인프라 5)으로 상·중·하를 리플이 계산합니다',
  EFFORT_BASIS: '영향 항목 수로 공수(사람·일) 범위를 계산하고 비슷한 과거 사례와 비교합니다',
  IMPROVE: 'AI 가 이번 기회에 함께 고치면 좋을 점을 제안합니다',
  COHERENCE: '앞 단계 결과끼리 모순이 없는지 리플이 점검합니다',
  REPORT: '영향도 분석서를 만듭니다',
};

export const actorLabel = (actor: string) => (actor === 'AGENT' ? 'AI 판단' : '리플 자동');
export const phaseLabel = (id: string) => PHASE_LABEL[id] ?? id;
