import { useRef, useState } from 'react';
import { api, type DraftResult, type UploadResult } from '../api';
import { ErrorNote, Markdown } from '../components/ui';
import { CopyBox } from './SessionPage';

const EXAMPLES = [
  '골드 위에 VIP 등급을 하나 더 만들 건데 어디어디 바뀌는지 찾아 주세요',
  '무료배송 기준을 5만원에서 3만원으로 낮추려고 해요. 영향 범위랑 공수 좀 봐 주세요',
  '회원 목록에서 엑셀로 내려받는 버튼이 있으면 좋겠어요',
];

/** 자유 문장 접수 — 양식·CR 번호 몰라도 한두 문장이면 하네스가 요청서 초안을 만들고 세션을 연다. */
function FreeText() {
  const [text, setText] = useState('');
  const [dept, setDept] = useState('');
  const [urgency, setUrgency] = useState('');
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const [res, setRes] = useState<DraftResult | null>(null);
  const submit = async () => {
    setBusy(true);
    setErr(null);
    setRes(null);
    try {
      setRes(await api.draft({ text, department: dept || undefined, urgency: urgency || undefined }));
    } catch (e) {
      setErr((e as Error).message);
    } finally {
      setBusy(false);
    }
  };
  const missing = (res?.cr.missingFields as string[] | undefined) ?? [];
  return (
    <div className="card freetext">
      <h2>그냥 적어 주세요</h2>
      <p className="sub">양식·CR 번호를 몰라도 됩니다. 무엇을 바꾸고 싶은지 한두 문장이면 하네스가 요청서 초안을 만들고 분석을 시작합니다. 모르는 칸은 [확인 필요]로 남깁니다.</p>
      <textarea value={text} onChange={(e) => setText(e.target.value)} placeholder="예: 골드 위에 VIP 등급을 하나 더 만들 건데 어디어디 바뀌는지 찾아 주세요" aria-label="변경 요청" />
      <div className="examples">
        {EXAMPLES.map((x) => <button key={x} className="btn sm" onClick={() => setText(x)}>{x.length > 26 ? x.slice(0, 25) + '…' : x}</button>)}
      </div>
      <div className="row">
        <input type="search" placeholder="요청 부서 (알면)" value={dept} onChange={(e) => setDept(e.target.value)} aria-label="요청 부서" />
        <select value={urgency} onChange={(e) => setUrgency(e.target.value)} aria-label="긴급도">
          <option value="">긴급도 (모르면 중)</option><option value="상">상</option><option value="중">중</option><option value="하">하</option>
        </select>
        <button className="btn primary" disabled={busy || text.trim().length < 10} onClick={submit}>
          {busy ? <span className="spin" /> : '＋'} 요청서 초안 만들고 분석 시작
        </button>
      </div>
      {err && <ErrorNote error={err} />}
      {res && (
        <div style={{ marginTop: 14 }}>
          <div className="note okn">
            ✓ 요청서 초안 <b>{res.crId}</b> “{String(res.cr.title)}” — 세션 <code>{res.sessionId}</code> 을 열었습니다.
            {missing.length > 0 && <> 빈칸 [확인 필요]: {missing.join(', ')}</>}
          </div>
          <p className="sub" style={{ marginTop: 12 }}>Claude(채팅 모드, 리플 MCP 연결)에 붙여넣으면 이어서 분석합니다</p>
          <CopyBox label="Claude 에 붙여넣기" text={res.continuePrompt} />
          <details style={{ marginTop: 10 }}>
            <summary className="ink2" style={{ cursor: 'pointer' }}>AI 에게 줄 첫 지시문 보기 (이번 CR 맥락 자동 조립)</summary>
            <Markdown text={res.instruction} />
          </details>
          <p style={{ marginTop: 10 }}><a href={`#/session/${encodeURIComponent(res.sessionId)}`}>세션 화면 열기 →</a></p>
        </div>
      )}
    </div>
  );
}

const FIELDS: [string, string][] = [
  ['crId', 'CR 번호'], ['title', '제목'], ['department', '요청 부서'], ['requester', '요청자'], ['requestDate', '요청일'],
  ['desiredDate', '희망 완료일'], ['urgency', '긴급도'], ['content', '요청 내용'], ['reason', '요청 사유'],
];

export function IntakePage({ apiKey }: { apiKey: boolean }) {
  const input = useRef<HTMLInputElement>(null);
  const [over, setOver] = useState(false);
  const [res, setRes] = useState<UploadResult | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [started, setStarted] = useState<{ sessionId: string; next: string; continuePrompt: string } | null>(null);

  const send = async (f?: File | null) => {
    if (!f) return;
    setBusy('upload');
    setErr(null);
    setRes(null);
    setStarted(null);
    try {
      setRes(await api.upload(f));
    } catch (e) {
      setErr((e as Error).message);
    } finally {
      setBusy(null);
    }
  };

  const run = async (kind: 'replay' | 'start' | 'api') => {
    if (!res) return;
    setBusy(kind);
    setErr(null);
    try {
      if (kind === 'replay') {
        const r = await api.replay(res.cr.crId);
        window.location.hash = `#/session/${encodeURIComponent(r.sessions[0].sessionId)}`;
      } else if (kind === 'start') {
        const r = await api.start(res.file);
        setStarted({ sessionId: r.sessionId, next: r.next, continuePrompt: r.continuePrompt });
      } else {
        const r = await api.apiRun(res.file);
        if (r.sessionId) window.location.hash = `#/session/${encodeURIComponent(r.sessionId)}`;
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
          <h1>CR 접수·실행</h1>
          <p>그냥 문장으로 적거나, 요청서(xlsx 양식 또는 json)를 올리면 INTAKE 게이트로 검증하고 분석을 시작합니다.</p>
        </div>
      </div>

      <FreeText />

      <h2 style={{ fontSize: 15, margin: '22px 0 10px' }}>요청서 파일이 있으면</h2>
      <div className="grid g2">
        <div>
          <div
            className={`drop${over ? ' over' : ''}`}
            role="button"
            tabIndex={0}
            onClick={() => input.current?.click()}
            onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') input.current?.click(); }}
            onDragOver={(e) => { e.preventDefault(); setOver(true); }}
            onDragLeave={() => setOver(false)}
            onDrop={(e) => { e.preventDefault(); setOver(false); send(e.dataTransfer.files[0]); }}
          >
            <b>{busy === 'upload' ? '검증 중…' : 'CR 요청서를 끌어다 놓거나 눌러서 선택'}</b>
            <span className="muted">.xlsx (cr/template/cr-input-template.xlsx 양식) 또는 .json · 최대 5MB</span>
            <input ref={input} type="file" accept=".xlsx,.json" hidden onChange={(e) => send(e.target.files?.[0])} />
          </div>
          <div className="card" style={{ marginTop: 16 }}>
            <h2>실행 방식</h2>
            <ul style={{ paddingLeft: 18, margin: '6px 0 0', color: 'var(--ink-2)' }}>
              <li><b>정답 재생</b> — 정답셋이 있는 CR 만. 에이전트 단계에 정답을 넣고 하네스 전 단계 실행</li>
              <li><b>세션 시작</b> — INTAKE 까지 하고 세션을 열어 둠. Claude(채팅 모드, MCP)에서 이 세션 ID 로 이어서 분석</li>
              <li><b>API 실행</b> — <code>ANTHROPIC_API_KEY</code> 가 있을 때 LLM 이 전 단계를 자동 수행</li>
            </ul>
          </div>
        </div>

        <div className="card">
          <h2>검증 결과</h2>
          {err && <ErrorNote error={err} />}
          {!res && !err && <div className="empty">파일을 올리면 여기에 표시됩니다</div>}
          {res && (
            <>
              <div className={`note ${res.valid ? 'okn' : 'err'}`} style={{ margin: '8px 0 12px' }}>
                {res.valid ? '✓ 양식 검증 통과' : `✕ 양식 오류 ${res.errors.length}건 — 고쳐서 다시 올려 주세요`}
                {!res.valid && <ul style={{ margin: '6px 0 0', paddingLeft: 18 }}>{res.errors.map((x) => <li key={x}>{x}</li>)}</ul>}
              </div>
              <dl className="kv">
                {FIELDS.map(([k, label]) => (
                  <div key={k} style={{ display: 'contents' }}>
                    <dt>{label}</dt><dd className={res.cr[k] ? '' : 'muted'}>{res.cr[k] || '[비어 있음]'}</dd>
                  </div>
                ))}
              </dl>
              <div className="row" style={{ marginTop: 16 }}>
                <button className="btn" disabled={!res.valid || !res.hasGold || !!busy} onClick={() => run('replay')}
                  title={res.hasGold ? '' : '이 CR 번호의 정답셋이 없습니다'}>
                  {busy === 'replay' ? <span className="spin" /> : '▶'} 정답 재생
                </button>
                <button className="btn primary" disabled={!res.valid || !!busy} onClick={() => run('start')}>
                  {busy === 'start' ? <span className="spin" /> : '＋'} 세션 시작 (채팅 모드)
                </button>
                <button className="btn" disabled={!res.valid || !apiKey || !!busy} onClick={() => run('api')}
                  title={apiKey ? '' : 'ANTHROPIC_API_KEY 환경변수가 없습니다'}>
                  {busy === 'api' ? <span className="spin" /> : '⚡'} API 실행
                </button>
              </div>
              {started && (
                <div className="note okn" style={{ marginTop: 12 }}>
                  세션 <code>{started.sessionId}</code> 을 열었습니다 (현재 INTENT 단계). Claude 에 아래 문구를 붙여넣으세요.<br />
                  <div style={{ marginTop: 8 }}><CopyBox label="Claude 에 붙여넣기" text={started.continuePrompt} /></div>
                  <a href={`#/session/${encodeURIComponent(started.sessionId)}`}>세션 화면 열기 →</a>
                </div>
              )}
            </>
          )}
        </div>
      </div>
    </>
  );
}
