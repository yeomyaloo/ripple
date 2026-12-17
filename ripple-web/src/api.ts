// ripple-core DashboardServer(/api/*) 클라이언트와 응답 형식

export type Level = 'HIGH' | 'MEDIUM' | 'LOW';
export type Scope = 'IN_SCOPE' | 'CHANGE' | 'NEW';

export interface Phase {
  id: string;
  name: string;
  actor: 'AGENT' | 'HARNESS';
  gates: string[];
}

export interface Overview {
  specHash: string;
  contractType?: 'FIXED' | 'CHANGE_ORDER';
  protocolVersion: string;
  project: string;
  graph: {
    classes: number; methods: number; calls: number; sql: number; templates: number;
    tables: number; valueSets: number; occurrences: number; buildMillis: number; valueSetList: string[];
  };
  artifacts: string;
  phases: Phase[];
  crCount: number;
  sessionCount: number;
  apiKey: boolean;
  /** 읽지 못한 분석 파일 이름 (비어 있거나 중간에 잘림) */
  brokenSessions?: string[];
  sessionsDir?: string;
}

/** 실제 AI 분석 기록 (Claude 가 리플에 연결해 낸 원본) */
export interface AiRun extends SessionSummary { runId: string; run: number; source: string; durationMillis: number; rejectionLog: string[]; live?: boolean }
export interface AiRuns { model: string; measuredAt: string; source: string; runs: AiRun[] }

export interface SessionSummary {
  sessionId: string;
  crId: string;
  title: string;
  mode: string;
  phase: string;
  createdAt: string;
  completed: boolean;
  submissions: number;
  rejections: number;
  scope?: Scope;
  risk?: Level;
  riskScore?: number;
  effortMin?: number;
  effortMax?: number;
  completedAt?: string;
  draft?: boolean;
  openQuestions?: number;
  reviewStatus?: 'DRAFT' | 'APPROVED' | 'REJECTED';
  reviewer?: string;
  reviewedAt?: string;
  finalScope?: Scope;
  finalRisk?: Level;
  finalMd?: number;
  impacts?: number;
  warnings?: number;
  blanks?: number;
  category?: 'APP' | 'INFRA' | 'SECURITY';
  categoryLabel?: string;
  downtime?: boolean;
  releaseMin?: string;
  releaseMax?: string;
  scheduleStatus?: ScheduleStatus;
}

export type ScheduleStatus = 'OK' | 'TIGHT' | 'LATE' | 'NONE';
export interface ScheduleStep { name: string; fromMin: string; toMin: string; fromMax: string; toMax: string; note: string }
export interface Schedule {
  start: string; emergency: boolean; mode: string; steps: ScheduleStep[]; windows: string[]; windowsMax: string[]; windowLabel: string;
  releaseMin: string; releaseMax: string; completionMin: string; completionMax: string; calendarDaysMin: number; calendarDaysMax: number;
  freezeMoved: boolean; freezeNote?: string; desiredDate?: string; status: ScheduleStatus; note: string; basis: string[];
}
export interface DocContext {
  interfaces: { id: string; name: string; partner: string; method: string; why: string; direct: boolean }[];
  batches: { id: string; name: string; cycle: string; why: string }[];
  incidentTotal?: number;
  incidents: { docId: string; title: string; occurred: string; severity: number; durationMinutes: number; overlap: string[]; lesson?: string; evidence?: string }[];
  advisories: { docId?: string; title?: string; cve?: string; cvss?: number; component?: string; affected?: string; fixedIn?: string; installed?: string;
    verdict: 'AFFECTED' | 'NOT_AFFECTED' | 'UNKNOWN'; verdictLabel: string; matchedBy?: string; evidence?: string }[];
  procedures: { docId: string; title: string; use: string; evidence: string }[];
}
export interface InfraServer {
  id: string; env: string; role: string; isNew: boolean; action: string; actionLabel: string; changed: string[]; method: string; downtimeMinutes: number;
}
export interface InfraInfo {
  isInfra: boolean; category: 'APP' | 'INFRA' | 'SECURITY'; categoryLabel: string; withApp: boolean; nature?: string; natureLabel?: string;
  severity?: string | null;
  components?: { id: string; name: string; type: string; version: string; eos: string; appCoupled: boolean; eosPassed: boolean }[];
  appCoupled?: boolean; eosPassed?: string[]; servers?: InfraServer[];
  network?: { id: string; isNew: boolean; purpose: string; env: string; change: string }[];
  prodServers?: number; otherServers?: number; downtime?: { required: boolean; minutes: number; servers: string[]; note: string };
  externalCosts?: string[];
}

export interface CrItem {
  crId: string;
  title: string;
  department: string;
  urgency: string;
  requestDate?: string;
  content?: string;
  hasGold: boolean;
  latest?: SessionSummary;
  running?: SessionSummary;
}

export interface Impact {
  kind: 'SOURCE' | 'SQL' | 'SCREEN' | 'TABLE' | 'CODE' | 'SERVER' | 'COMPONENT' | 'NETWORK';
  target: string;
  change: string;
  evidence: string | null;
  newItem: boolean;
}

export interface RiskFactor { id: string; name: string; score: number; basis: string }
export interface KnowledgeRef { docId: string; evidence: string; quote: string; use?: string }
export interface Precedent {
  docId: string; title: string; score: number; level: 'PRECEDENT'; changeTypes: string[];
  actualMd: number | null; risk: string; defectsAfter: number | null; evidence: string; lesson?: string; lessonEvidence?: string;
}
export interface Precedents { items: Precedent[]; n: number; gap: 'WITHIN' | 'BELOW' | 'ABOVE' | 'NONE'; note: string; min?: number; max?: number; median?: number }
export interface ExperimentRun { cond: 'A' | 'B'; cr: string; run: string; precision: number; evidenceBad: number; evidenceTotal: number; scopeOk: boolean; riskOk: boolean; scope: string; secs: number; set: string[]; missed: string[]; rejections: unknown }
export interface TradeItem { id: string; category: string; name: string; priority: string; status: string; md: number; requirements: string[]; note: string; reason?: string; cascade?: string }
export interface Tradeoff {
  applicable: boolean; primary: boolean; contractDoc: string; note?: string;
  need?: number; needMin?: number; needMax?: number; planMd?: number; covers?: boolean; coversMax?: boolean; shortfall?: number; headline?: string;
  plan?: TradeItem[]; candidates?: TradeItem[]; excluded?: TradeItem[]; basis?: string[];
  approval?: string[]; approvalRequired?: boolean;
}
export interface EffortLine { item: string; type: string; min: number; max: number }
export interface Role { id: string; name: string; share: number; min: number; max: number; unitPricePerMd: string | null }

export interface Session {
  id: string;
  crId: string;
  mode: string;
  specHash: string;
  createdAt: string;
  completedAt?: string;
  durationMillis: number;
  phase: string;
  completedPhases: string[];
  cr: Record<string, string>;
  intent?: {
    changeTypes: string[]; keywords: string[]; valueSet?: string | null; newValues?: string[];
    policyConstant?: string | null; newPolicyValue?: string | null; externalSystems?: string[]; questions?: string[];
    infraComponents?: string[]; environments?: string[]; severity?: string | null; cves?: string[]; targetVersion?: string | null;
  };
  trace?: { impacts: Impact[]; excluded: { target: string; reason: string }[] };
  scope?: { decision: Scope; requirementIds: string[]; quotes: { requirementId: string; text: string }[]; rationale: string; knowledgeRefs?: KnowledgeRef[] };
  improve?: { suggestions: { title: string; detail: string }[]; knowledgeRefs?: KnowledgeRef[] };
  candidates?: { key: string; kind: string; target: string; enforced: boolean; evidence: string; reasons: string[] }[];
  evidenceLevels?: Record<string, 'L1' | 'L2' | 'L3' | 'NEW'>;
  artifacts?: { rule: string; requirements: string[]; screens: string[]; tcs: string[]; regressionTcs: string[]; programs: string[]; infraDocs?: string[] };
  risk?: { level: Level; score: number; factors: RiskFactor[] };
  effort?: {
    lines: EffortLine[]; subtotalMin: number; subtotalMax: number; bufferMin: number; bufferMax: number;
    min: number; max: number; roles: Role[]; external: boolean; externalNote?: string; basis: string[];
    precedents?: Precedents;
    tradeoff?: Tradeoff;
    externalCosts?: string[]; offHours?: { min: number; max: number; note: string };
  };
  infra?: InfraInfo;
  schedule?: Schedule;
  context?: DocContext;
  rateReference?: { source?: string; unitPrices?: Record<string, number>; offHoursPremium?: number; emergencyPremium?: number };
  coherence?: { warnings: { code: string; message: string }[]; blanks: number };
  accuracy?: {
    impactPrecision: number; impactRecall: number; scopeMatch: boolean; riskMatch: boolean; goldRisk: Level;
    artifactTp: number; artifactFp: number; artifactFn: number;
  };
  reportPath?: string;
  journalPath?: string;
  submissions: number;
  rejections: Record<string, number>;
  rejectionLog: string[];
  prompts?: Record<string, string>;
  review?: Review;
  phases: Phase[];
}

export interface CandidateRow {
  crId: string; candidates: number; enforced: number; goldTargets: number;
  inCandidates: number; enforcedHit: number; enforcedFalse: number; missed: string[];
}

export interface Metrics {
  candidates: {
    recall: number; inCandidates: number; goldTotal: number; enforcedPrecision: number;
    enforcedHit: number; enforcedTotal: number; enforcedCatchRatio: number; rows: CandidateRow[];
  };
  perCr: {
    crId: string; sessionId: string; mode: string; ruleRisk: Level; ruleScore: number; goldRisk: Level; riskMatch: boolean;
    scope: Scope; scopeMatch: boolean; impactPrecision: number; impactRecall: number;
    artifactTp: number; artifactFp: number; artifactFn: number; effortMin: number; effortMax: number; rejections: number;
  }[];
  summary: {
    evaluated: number; riskMatch: number; scopeMatch: number; artifactPrecision: number; artifactRecall: number;
    sessions: number; avgRejections: number; avgDurationMs: number; graphConfirmedRatio: number;
  };
}

export interface Guide {
  specHash: string;
  systemPrompt: string;
  principles: { title: string; how: string }[];
  phases: { id: string; name: string; actor: 'AGENT' | 'HARNESS'; output: string; gates: string[]; tools: string[]; rules?: string; prompt?: string }[];
  gates: Record<string, string>;
  changeTypes: Record<string, string>;
  scopeDecisions: Record<string, string>;
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  riskRules: any;
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  effortReference: any;
  tools: { name: string; description: string }[];
}

export interface Decision { ts: string; session: string; phase: string; decision: string; why: string; evidence: string; result: string }

export interface UploadResult {
  file: string;
  cr: Record<string, string>;
  errors: string[];
  valid: boolean;
  hasGold: boolean;
}

export interface Review {
  status: 'DRAFT' | 'APPROVED' | 'REJECTED'; reviewer: string; at: string; customer?: string; note?: string;
  scopeDecision?: Scope; scopeReason?: string; riskLevel?: Level; riskReason?: string; finalMd?: number;
  unitPrices: Record<string, number>; answers: Record<string, string>;
  history: { at: string; status: string; reviewer: string; changes: string }[];
}
export type ReviewInput = Partial<Omit<Review, 'history' | 'at'>>;

export interface ClientReportData {
  meta: {
    project: string; customer: string; crId: string; title: string; department: string; requester: string; requestDate: string;
    desiredDate: string; urgency: string; content: string; analyzedAt: string; sessionId: string; specHash: string;
    status: 'DRAFT' | 'APPROVED' | 'REJECTED'; statusLabel: string; reviewer: string; reviewedAt: string; version: string; detail: boolean;
  };
  kpis: { key: string; label: string; value: string; unit: string; note: string }[];
  charts: {
    impactByKind: { label: string; count: number }[];
    riskFactors: { name: string; score: number; basis: string }[];
    effort: { min: number; max: number; final?: number; precedents: { label: string; md: number }[] };
  };
  impacts: { kind: string; label: string; items: { name: string; change: string; isNew: boolean; target?: string; evidence?: string; level?: string }[] }[];
  scope: { decision: Scope; label: string; rationale: string; reviewReason?: string; quotes: { id: string; text: string }[] };
  risk: { level: Level; label: string; score: number; reviewReason?: string };
  effort: {
    min: number; max: number; final?: number; priced: boolean; amountMin?: number; amountMax?: number; external: boolean; externalNote?: string;
    roles: { name: string; share: number; mdMin: number; mdMax: number; unitPrice?: number; amountMin?: number; amountMax?: number }[];
    precedents: { n: number; note: string; min?: number; max?: number; median?: number; items: { title: string; actualMd: number | null; docId?: string }[] };
    otherCosts?: string[];
  };
  tradeoff?: {
    primary: boolean; contractDoc: string; need: number; planMd: number; covers: boolean; shortfall: number; headline: string;
    plan: { id: string; category: string; name: string; priority: string; md: number; note: string }[];
  };
  schedule?: {
    mode: string; status: ScheduleStatus; statusLabel: string; note: string; releaseMin: string; releaseMax: string;
    completionMin: string; completionMax: string; desiredDate?: string; freezeNote?: string; steps: ScheduleStep[]; basis: string[];
  };
  links?: {
    items: { kind: string; name: string; detail: string }[];
    advisories: { name: string; component: string; installed: string; affected: string; fixedIn: string; verdict: string }[];
  };
  infra?: {
    category: string; nature: string; downtime: boolean; downtimeNote: string; prodServers: number; otherServers: number; appCoupled: boolean;
    eosPassed: string[]; servers: { id: string; env: string; role: string; actionLabel: string; method: string; isNew: boolean; downtimeMinutes: number }[];
    network: { id: string; isNew: boolean; purpose: string; env: string; change: string }[];
  };
  artifacts: { requirements: string[]; screens: string[]; testcases: number; regression: number };
  confirmations: { question: string; answer: string }[];
  improvements: { title: string; detail: string }[];
  note: string;
  disclaimer: string;
}

export interface DraftInput { text: string; department?: string; requester?: string; desiredDate?: string; urgency?: string }
export interface DraftResult extends SessionSummary { cr: Record<string, unknown>; instruction: string; continuePrompt: string }

// ---------------------------------------------------------------- 지식 문서 (파일 수집·승인·검색)
export type ParseStatus = 'OK' | 'WARN' | 'NEEDS_OCR' | 'ENCRYPTED' | 'UNSUPPORTED' | 'FAIL';
export const PARSE_LABEL: Record<ParseStatus, string> = {
  OK: '잘 읽음', WARN: '확인 필요', NEEDS_OCR: '스캔본(글자 인식 필요)', ENCRYPTED: '암호 걸림', UNSUPPORTED: '지원 안 함', FAIL: '읽기 실패',
};
export interface KnowledgeDocItem {
  id: string; type: string; status: string; title: string; path: string; updated: string; ingested: boolean;
  source?: string; format?: string; pages?: number; parseStatus?: ParseStatus; chars?: number; broken?: number; removed?: number;
  warnings?: string[]; hasOriginal?: boolean;
}
export interface KnowledgeList {
  total: number; indexed: number; byType: Record<string, number>; typeNames: Record<string, string>; ingestTypes: string[];
  accept: string[]; maxMegabytes: number; docs: KnowledgeDocItem[]; errors: string[];
}
export interface IngestResult {
  file: string; status: ParseStatus; statusLabel: string; detail: string | null; docId: string | null; path: string | null; title: string | null;
  format: string; docStatus: string | null; pages: number; chars: number; broken: number; removed: number; warnings: string[];
  removedExamples: string[]; duplicate: boolean; saved: boolean;
}
export interface KnowledgeHit { docId: string; type: string; title: string; score: number; evidence: string; quote: string; source?: string; matched: string[] }
export interface KnowledgeDocView {
  id: string; title: string; type: string; status: string; path: string; source: string | null;
  lines: { n: number; text: string; source?: string }[]; truncated: boolean;
}

async function call<T>(method: 'GET' | 'POST', path: string, body?: BodyInit, contentType = 'application/octet-stream'): Promise<T> {
  const res = await fetch(path, {
    method,
    body,
    // X-Ripple — 파일을 쓰거나 명령을 돌리는 요청은 이 화면에서 온 것만 받는다 (다른 사이트는 이 머리말을 붙이지 못한다)
    headers: body ? { 'Content-Type': contentType, 'X-Ripple': '1' } : { 'X-Ripple': '1' },
  });
  const json = await res.json().catch(() => ({ error: `응답을 읽을 수 없습니다 (${res.status})` }));
  if (!res.ok || (json && typeof json === 'object' && 'error' in json)) {
    throw new Error((json as { error?: string }).error ?? `요청 실패 (${res.status})`);
  }
  return json as T;
}

const q = encodeURIComponent;

export interface BaselineItem {
  key: string; label: string; usedFor: string; file: string; exists: boolean; rows: number; note?: string;
  columns: { name: string; required: boolean }[];
}
export interface BaselineStatus {
  have: number; total: number; items: BaselineItem[];
  checks: { ok: boolean; text: string; examples: string[]; more: number }[];
}
export interface BaselineAdded {
  key: string; label: string; file: string; rows: number; headerRow: number; skipped: number;
  mapped: { column: string; from: string }[]; empty: string[]; unused: string[];
  replaced?: string; original: string; status: BaselineStatus;
}

export const api = {
  overview: () => call<Overview>('GET', '/api/overview'),
  guide: () => call<Guide>('GET', '/api/guide'),
  crs: () => call<CrItem[]>('GET', '/api/crs'),
  aiRuns: () => call<AiRuns>('GET', '/api/ai-runs'),
  sessions: (cr?: string) => call<SessionSummary[]>('GET', `/api/sessions${cr ? `?cr=${q(cr)}` : ''}`),
  session: (id: string) => call<Session>('GET', `/api/session?id=${q(id)}`),
  report: (id: string) => call<{ markdown: string }>('GET', `/api/report?id=${q(id)}`),
  metrics: () => call<Metrics>('GET', '/api/metrics'),
  experiment: () => call<ExperimentRun[]>('GET', '/api/experiment'),
  decisions: (session?: string, limit = 300) =>
    call<Decision[]>('GET', `/api/decisions?limit=${limit}${session ? `&session=${q(session)}` : ''}`),
  replay: (cr: string) => call<{ count: number; sessions: SessionSummary[] }>('POST', `/api/replay?cr=${q(cr)}`),
  start: (cr: string) => call<SessionSummary & { next: string; chatPrompt: string; continuePrompt: string }>('POST', `/api/start?cr=${q(cr)}`),
  review: (id: string, body: ReviewInput) =>
    call<SessionSummary & { review: Review }>('POST', `/api/review?id=${q(id)}`, JSON.stringify(body), 'application/json'),
  clientReport: (id: string, detail: boolean) => call<ClientReportData>('GET', `/api/client-report?id=${q(id)}&detail=${detail ? 1 : 0}`),
  exportUrl: (kind: 'pdf' | 'xlsx', id: string, detail: boolean, section = 'all') =>
    `/api/export/${kind}?id=${q(id)}&detail=${detail ? 1 : 0}&section=${section}`,
  logUrl: (id: string) => `/api/export/log?id=${q(id)}`,
  deliverables: (id: string) => call<DeliverableList>('GET', `/api/deliverables?id=${q(id)}`),
  deliverableUrl: (id: string, type: string, format: string) => `/api/export/deliverable?id=${q(id)}&type=${q(type)}&format=${q(format)}`,
  draft: (body: DraftInput) => call<DraftResult>('POST', '/api/draft', JSON.stringify(body), 'application/json'),
  apiRun: (cr: string) => call<{ sessionId: string; completed: boolean; inputTokens: number; outputTokens: number }>(
    'POST', `/api/api-run?cr=${q(cr)}`),
  upload: (file: File) => call<UploadResult>('POST', `/api/upload?name=${q(file.name)}`, file),
  templates: () => call<TemplateList>('GET', '/api/templates'),
  projects: () => call<ProjectList>('GET', '/api/projects'),
  projectSwitch: (root: string) => call<ProjectList>('POST', `/api/project?root=${q(root)}`),
  projectForget: (root: string) => call<ProjectList>('POST', `/api/project/remove?root=${q(root)}`),
  projectCreate: (root: string, name: string, source: string, contract: string) =>
    call<ProjectList & { created: ProjectCreated }>('POST', `/api/project/create?root=${q(root)}&name=${q(name)}&source=${q(source)}&contract=${q(contract)}`),
  baseline: () => call<BaselineStatus>('GET', '/api/baseline'),
  baselineAdd: (key: string, file: File) => call<BaselineAdded>('POST', `/api/baseline?key=${q(key)}&name=${q(file.name)}`, file),
  baselineFormUrl: (key: string) => `/api/baseline/form?key=${q(key)}`,
  link: (id: string) => call<LinkPlan>('GET', `/api/link?id=${q(id)}`),
  linkApply: (id: string, scope: string[]) => call<LinkResult>('POST', `/api/link/apply?id=${q(id)}&scope=${q(scope.join(','))}`),
  catalog: (id: string) => call<Catalog>('GET', `/api/catalog?id=${q(id)}`),
  rules: () => call<Rules>('GET', '/api/rules'),
  rulesSave: (body: unknown) => call<RulesSaved>('POST', '/api/rules', JSON.stringify(body), 'application/json'),
  design: (id: string) => call<DesignView>('GET', `/api/design?id=${q(id)}`),
  designAdd: (id: string, body: string) => call<DesignAdded>('POST', `/api/design?id=${q(id)}`, body, 'application/json'),
  testRun: (id: string) => call<TestRun>('GET', `/api/test/run?id=${q(id)}`),
  testKit: (id: string, baseUrl: string) => call<TestRun>('POST', `/api/test/kit?id=${q(id)}&baseUrl=${q(baseUrl)}`),
  testSpec: (id: string, text: string) => call<TestRun>('POST', `/api/test/spec?id=${q(id)}`, text, 'text/plain'),
  testStart: (id: string, step: 'prepare' | 'run', baseUrl: string, tester: string) =>
    call<TestRun>('POST', `/api/test/run?id=${q(id)}&step=${step}&baseUrl=${q(baseUrl)}&tester=${q(tester)}`),
  testResultUrl: (id: string) => `/api/export/test-result?id=${q(id)}`,
  templateAdd: (file: File, type?: string) =>
    call<TemplateAdd>('POST', `/api/template?name=${q(file.name)}${type ? `&type=${q(type)}` : ''}`, file),
  knowledge: () => call<KnowledgeList>('GET', '/api/knowledge'),
  knowledgeDoc: (id: string) => call<KnowledgeDocView>('GET', `/api/knowledge/doc?id=${q(id)}`),
  knowledgeSearch: (query: string, type?: string) =>
    call<{ query: string; results: KnowledgeHit[]; hiddenWeak: number }>('GET', `/api/knowledge/search?q=${q(query)}${type ? `&type=${q(type)}` : ''}`),
  ingest: (file: File, type: string, approve: boolean) =>
    call<IngestResult>('POST', `/api/knowledge/ingest?name=${q(file.name)}&type=${q(type)}${approve ? '&approve=1' : ''}`, file),
  knowledgeStatus: (id: string, status: 'approved' | 'draft') => call<{ id: string; status: string }>('POST', `/api/knowledge/status?id=${q(id)}&status=${status}`),
  knowledgeRemove: (id: string) => call<{ id: string }>('POST', `/api/knowledge/remove?id=${q(id)}`),
  originalUrl: (id: string) => `/api/knowledge/original?id=${q(id)}`,
};

export const LEVEL_LABEL: Record<Level, string> = { HIGH: '상', MEDIUM: '중', LOW: '하' };
export const SCOPE_LABEL: Record<Scope, string> = { IN_SCOPE: '범위 내', CHANGE: '변경', NEW: '신규' };
export const KIND_LABEL: Record<Impact['kind'], string> = {
  SOURCE: '소스', SQL: 'SQL', SCREEN: '화면', TABLE: '테이블', CODE: '공통코드',
  SERVER: '서버', COMPONENT: '인프라 구성요소', NETWORK: '방화벽 정책',
};
export const KIND_KEY: Record<Impact['kind'], string> = {
  SOURCE: 'sources', SQL: 'sql', SCREEN: 'screens', TABLE: 'tables', CODE: 'codes', SERVER: 'servers', COMPONENT: 'components', NETWORK: 'network',
};
export const SCHEDULE_LABEL: Record<ScheduleStatus, string> = { OK: '희망일 안에 가능', TIGHT: '빠듯함', LATE: '희망일보다 늦음', NONE: '희망일 없음' };
/** 2026-11-08 → 11/08 */
export const md = (d?: string) => (d ? d.slice(5).replace('-', '/') : '');
export const dateRange = (a?: string, b?: string) => (!a ? '—' : a === b || !b ? md(a) : `${md(a)}~${md(b)}`);

/** 산출물 초안 목록 — 종류마다 사람이 채울 칸 수와 작업 뒤 적을 칸 수 */
export interface DeliverableList {
  items: { type: string; name: string; sections: number; toFill: number; afterWork: number }[];
  formats: string[];
}

export interface TemplateList {
  templates: { type: string; typeName: string; file: string }[];
  types: { type: string; typeName: string }[];
}
export interface TemplateAdd {
  name: string; kind: 'docx' | 'xlsx'; registered: boolean; note: string;
  type?: string; typeName?: string; capture?: boolean; fills?: string[]; untouched?: string[];
  candidates: { type: string; typeName: string; nameMatch: boolean; sections: number; tables: number }[];
}

/** 변경요청 하나의 산출물 목록 — 단계별로, 지금 만들 수 있는지 */
export interface CatalogItem {
  name: string; state: 'ready' | 'input' | 'view' | 'none' | 'human'; note: string;
  type?: string; link?: 'summary' | 'report' | 'cost' | 'tests'; template?: string;
}
export interface Rules {
  specHash: string;
  rates: { source: string; unitPrices: Record<string, number | null>; roles: { id: string; name: string }[]; offHoursPremium: number; emergencyPremium: number };
  effort: {
    units: Record<string, { change: number[]; new: number[] }>; artifacts: Record<string, number[]>;
    regressionPerTc: number[]; managementBuffer: number[]; roles: { id: string; name: string; share: number }[];
  };
}
export interface RulesSaved { ok: boolean; errors: string[]; changed?: string[]; backups?: string[]; view: Rules }
export interface DesignItem {
  kind: string; target: string; change: string; evidence: string; newItem: boolean;
  design?: { target: string; asIs: string; toBe: string; refs: string[]; by: string; at: string };
}
export interface DesignView { items: DesignItem[]; total: number; done: number }
export interface DesignAdded { ok: boolean; accepted: number; errors: string[]; view: DesignView }
export interface TestRun {
  kitReady: boolean; tests: number; prepared: boolean; spec: string;
  state: 'IDLE' | 'RUNNING' | 'DONE' | 'FAILED'; step?: 'prepare' | 'run'; startedAt?: string; finishedAt?: string; exit?: number; log?: string[];
}
export interface Catalog {
  complete: boolean; formats: string[];
  stages: { stage: string; items: CatalogItem[] }[];
  test: {
    kitDir: string; kitReady: boolean; note?: string; template?: string; canExport?: boolean; prompt?: string;
    items: { id: string; desc: string; covered: boolean }[];
    cases: { id: string; kind: string; name: string; verdict: string; steps: number; at: string; by: string; covers: string[] }[];
    errors: string[];
  };
}

/** 이 PC 에서 열어 본 프로젝트 폴더 */
/** 새로 만든 프로젝트 — 찾아서 적은 것과 아직 없는 것(사람이 채울 것) */
export interface ProjectCreated { root: string; name: string; found: string[]; missing: string[] }

export interface ProjectList {
  current: string; currentName: string;
  projects: { root: string; name: string; current: boolean; ok: boolean }[];
}

/** 연계 갱신 계획 — 같은 변경요청을 다시 분석했을 때, 이전 산출물을 새 분석에 맞추려면 무엇을 하게 되는가 */
export interface LinkPlan {
  sessionId: string; hasPrevious: boolean; note?: string; previousId?: string; previousAt?: string;
  changes?: { any: boolean; request: string[]; added: string[]; removed: string[]; changed: string[]; renamed?: { from: string; to: string; note: string }[] };
  scopes?: { key: string; name: string; will: string; count: number; items: { name: string; state: string; note: string }[] }[];
  baseline?: { name: string; ids: string }[]; baselineNote?: string;
}
export interface LinkResult {
  done: { scope: string; summary: string; files?: string[]; errors?: string[]; skipped?: string[] }[];
}
