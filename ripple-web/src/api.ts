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
}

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
  kind: 'SOURCE' | 'SQL' | 'SCREEN' | 'TABLE' | 'CODE';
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
  };
  trace?: { impacts: Impact[]; excluded: { target: string; reason: string }[] };
  scope?: { decision: Scope; requirementIds: string[]; quotes: { requirementId: string; text: string }[]; rationale: string; knowledgeRefs?: KnowledgeRef[] };
  improve?: { suggestions: { title: string; detail: string }[]; knowledgeRefs?: KnowledgeRef[] };
  candidates?: { key: string; kind: string; target: string; enforced: boolean; evidence: string; reasons: string[] }[];
  evidenceLevels?: Record<string, 'L1' | 'L2' | 'L3' | 'NEW'>;
  artifacts?: { rule: string; requirements: string[]; screens: string[]; tcs: string[]; regressionTcs: string[]; programs: string[] };
  risk?: { level: Level; score: number; factors: RiskFactor[] };
  effort?: {
    lines: EffortLine[]; subtotalMin: number; subtotalMax: number; bufferMin: number; bufferMax: number;
    min: number; max: number; roles: Role[]; external: boolean; externalNote?: string; basis: string[];
    precedents?: Precedents;
  };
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
  };
  artifacts: { requirements: string[]; screens: string[]; testcases: number; regression: number };
  confirmations: { question: string; answer: string }[];
  improvements: { title: string; detail: string }[];
  note: string;
  disclaimer: string;
}

export interface DraftInput { text: string; department?: string; requester?: string; desiredDate?: string; urgency?: string }
export interface DraftResult extends SessionSummary { cr: Record<string, unknown>; instruction: string; continuePrompt: string }

async function call<T>(method: 'GET' | 'POST', path: string, body?: BodyInit, contentType = 'application/octet-stream'): Promise<T> {
  const res = await fetch(path, {
    method,
    body,
    headers: body ? { 'Content-Type': contentType } : undefined,
  });
  const json = await res.json().catch(() => ({ error: `응답을 읽을 수 없습니다 (${res.status})` }));
  if (!res.ok || (json && typeof json === 'object' && 'error' in json)) {
    throw new Error((json as { error?: string }).error ?? `요청 실패 (${res.status})`);
  }
  return json as T;
}

const q = encodeURIComponent;

export const api = {
  overview: () => call<Overview>('GET', '/api/overview'),
  guide: () => call<Guide>('GET', '/api/guide'),
  crs: () => call<CrItem[]>('GET', '/api/crs'),
  sessions: (cr?: string) => call<SessionSummary[]>('GET', `/api/sessions${cr ? `?cr=${q(cr)}` : ''}`),
  session: (id: string) => call<Session>('GET', `/api/session?id=${q(id)}`),
  report: (id: string) => call<{ markdown: string }>('GET', `/api/report?id=${q(id)}`),
  metrics: () => call<Metrics>('GET', '/api/metrics'),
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
  draft: (body: DraftInput) => call<DraftResult>('POST', '/api/draft', JSON.stringify(body), 'application/json'),
  apiRun: (cr: string) => call<{ sessionId: string; completed: boolean; inputTokens: number; outputTokens: number }>(
    'POST', `/api/api-run?cr=${q(cr)}`),
  upload: (file: File) => call<UploadResult>('POST', `/api/upload?name=${q(file.name)}`, file),
};

export const LEVEL_LABEL: Record<Level, string> = { HIGH: '상', MEDIUM: '중', LOW: '하' };
export const SCOPE_LABEL: Record<Scope, string> = { IN_SCOPE: '범위 내', CHANGE: '변경', NEW: '신규' };
export const KIND_LABEL: Record<Impact['kind'], string> = {
  SOURCE: '소스', SQL: 'SQL', SCREEN: '화면', TABLE: '테이블', CODE: '공통코드',
};
