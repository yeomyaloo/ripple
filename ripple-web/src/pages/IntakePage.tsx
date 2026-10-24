import { useRef, useState } from 'react';
import { api, type UploadResult } from '../api';
import { ErrorNote } from '../components/ui';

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
  const [started, setStarted] = useState<{ sessionId: string; next: string } | null>(null);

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
        setStarted({ sessionId: r.sessionId, next: r.next });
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
          <p>CR 요청서(xlsx 양식 또는 json)를 올리면 INTAKE 게이트로 양식을 검증하고 분석을 시작합니다.</p>
        </div>
      </div>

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
                  세션 <code>{started.sessionId}</code> 을 열었습니다 (현재 INTENT 단계).<br />
                  {started.next}<br />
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
