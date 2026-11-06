import { useEffect, useMemo, useRef, useState } from 'react';
import { api, PARSE_LABEL, type IngestResult, type KnowledgeDocItem, type KnowledgeHit, type ParseStatus } from '../api';
import { ErrorNote, Loading, useAsync } from '../components/ui';

type Filter = 'waiting' | 'approved' | 'all';

/**
 * 지식 문서 — 분석할 때 근거로 쓰는 문서. 할 일 순서대로: 올리기 → 내용 확인 → 승인.
 * 올린 파일은 바로 검색에 들어가지 않는다. 담당자가 뽑힌 내용을 보고 '승인'해야 근거로 쓰인다.
 */
export function KnowledgePage({ docId }: { docId?: string }) {
  const list = useAsync(() => api.knowledge());
  const [filter, setFilter] = useState<Filter | null>(null);
  if (list.loading && !list.data) return <Loading />;
  if (list.error) return <ErrorNote error={list.error} />;
  const data = list.data!;
  const typeName = (t: string) => data.typeNames[t] ?? t;
  const waiting = data.docs.filter((d) => d.ingested && d.status !== 'approved');
  const approved = data.docs.filter((d) => d.status === 'approved');
  const f: Filter = filter ?? (waiting.length > 0 ? 'waiting' : 'approved');
  const shown = f === 'waiting' ? waiting : f === 'approved' ? approved : data.docs;

  return (
    <>
      <div className="head">
        <div>
          <h1>지식 문서</h1>
          <p>분석할 때 근거로 찾아 쓰는 계약서·요구사항·회의록·절차서입니다. 올린 파일은 내용을 확인하고 승인해야 쓰입니다.</p>
        </div>
      </div>

      {docId && <DocViewer id={docId} onClose={() => { window.location.hash = '#/knowledge'; }} onChange={list.reload} />}

      <Uploader types={data.ingestTypes} typeName={typeName} accept={data.accept} maxMb={data.maxMegabytes} onDone={() => { setFilter('waiting'); list.reload(); }} />

      <div className="inbox-bar" style={{ marginTop: 20 }}>
        <div className="seg-filter" role="tablist" aria-label="문서 거르기">
          {([['waiting', '확인 기다림', waiting.length], ['approved', '검색에 쓰는 중', approved.length], ['all', '전체', data.docs.length]] as [Filter, string, number][])
            .map(([id, label, n]) => (
              <button key={id} role="tab" aria-selected={f === id} className={f === id ? 'on' : ''} onClick={() => setFilter(id)}>{label} <b>{n}</b></button>
            ))}
        </div>
        {data.errors.length > 0 && <span className="ng small">형식이 맞지 않아 빠진 문서 {data.errors.length}건</span>}
      </div>
      <div className="panel">
        <DocTable docs={shown} typeName={typeName} onChange={list.reload} empty={f === 'waiting' ? '확인을 기다리는 문서가 없습니다' : '문서가 없습니다'} />
      </div>
      {data.errors.length > 0 && (
        <details className="more" style={{ marginTop: 8 }}>
          <summary>형식이 맞지 않는 문서 보기</summary>
          <ul className="plain">{data.errors.map((e) => <li key={e} className="mono small">{e}</li>)}</ul>
        </details>
      )}

      <SearchTry types={Object.keys(data.byType)} typeName={typeName} />
    </>
  );
}

export function ParseBadge({ status }: { status?: ParseStatus | string }) {
  if (!status) return <span className="muted">-</span>;
  const s = status as ParseStatus;
  const cls = s === 'OK' ? 't-ok' : s === 'WARN' ? 't-warn' : 't-bad';
  return <span className={`tag ${cls}`}>{PARSE_LABEL[s] ?? status}</span>;
}

const unit = (format?: string) => (format === 'pdf' ? '쪽' : format === 'pptx' ? '장' : '개');

// ---------------------------------------------------------------- 올리기

function Uploader({ types, typeName, accept, maxMb, onDone }: {
  types: string[]; typeName: (t: string) => string; accept: string[]; maxMb: number; onDone: () => void;
}) {
  const input = useRef<HTMLInputElement>(null);
  const [over, setOver] = useState(false);
  const [type, setType] = useState('doc');
  const [approve, setApprove] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);
  const [results, setResults] = useState<IngestResult[]>([]);

  const send = async (files?: FileList | null) => {
    if (!files || files.length === 0) return;
    const out: IngestResult[] = [];
    for (const f of Array.from(files)) {
      setBusy(f.name);
      try {
        out.push(await api.ingest(f, type, approve));
      } catch (e) {
        out.push({ file: f.name, status: 'FAIL', statusLabel: PARSE_LABEL.FAIL, detail: (e as Error).message, docId: null, path: null, title: null,
          format: '', docStatus: null, pages: 0, chars: 0, broken: 0, removed: 0, warnings: [], removedExamples: [], duplicate: false, saved: false });
      }
      setResults([...out]);
    }
    setBusy(null);
    if (input.current) input.current.value = '';
    onDone();
  };

  return (
    <div className="panel pad">
      <div
        className={`drop slim${over ? ' over' : ''}`}
        role="button"
        tabIndex={0}
        data-testid="knowledge-drop"
        onClick={() => input.current?.click()}
        onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') input.current?.click(); }}
        onDragOver={(e) => { e.preventDefault(); setOver(true); }}
        onDragLeave={() => setOver(false)}
        onDrop={(e) => { e.preventDefault(); setOver(false); send(e.dataTransfer.files); }}
      >
        <b>{busy ? `읽는 중… ${busy}` : '파일을 끌어다 놓거나 눌러서 고르세요'}</b>
        <span className="muted small">{accept.map((a) => a.toUpperCase()).join(' · ')} · 최대 {maxMb}MB · 여러 개 한꺼번에</span>
        <input ref={input} type="file" multiple hidden data-testid="knowledge-file"
          accept={accept.map((a) => `.${a}`).join(',')} onChange={(e) => send(e.target.files)} />
      </div>
      <div className="row small ink2" style={{ gap: 14, marginTop: 10 }}>
        <label>문서 종류{' '}
          <select value={type} onChange={(e) => setType(e.target.value)} aria-label="문서 종류">
            {types.map((t) => <option key={t} value={t}>{typeName(t)}</option>)}
          </select>
        </label>
        <label><input type="checkbox" checked={approve} onChange={(e) => setApprove(e.target.checked)} /> 확인 없이 바로 승인</label>
      </div>
      {results.length > 0 && (
        <ul className="checklist upload-results" data-testid="ingest-results">
          {results.map((r, i) => (
            <li key={`${r.file}-${i}`}>
              <ParseBadge status={r.status} />
              <div style={{ flex: 1, minWidth: 0 }}>
                <b>{r.file}</b>
                {r.saved || r.duplicate ? (
                  <span className="ink2 small">
                    {' · '}{r.duplicate ? '이미 올린 파일 · ' : ''}
                    {r.pages > 0 && <>{r.pages}{unit(r.format)} · </>}글자 {r.chars.toLocaleString()}
                    {r.removed > 0 && <> · 머리말·꼬리말·쪽번호 {r.removed}줄 뺌</>}
                  </span>
                ) : null}
                {r.detail && <div className={r.saved ? 'muted small' : 'ng small'} style={{ fontWeight: 400 }}>{r.detail}</div>}
                {r.warnings.filter((w) => !r.detail?.includes(w)).map((w) => <div key={w} className="muted small">· {w}</div>)}
              </div>
              {r.docId && <a className="btn sm" href={`#/knowledge/${encodeURIComponent(r.docId)}`}>내용 확인</a>}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

// ---------------------------------------------------------------- 목록

function DocTable({ docs, typeName, onChange, empty }: {
  docs: KnowledgeDocItem[]; typeName: (t: string) => string; onChange: () => void; empty: string;
}) {
  const [busy, setBusy] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const sorted = useMemo(() => [...docs].sort((a, b) => Number(b.ingested) - Number(a.ingested) || a.title.localeCompare(b.title)), [docs]);
  const act = async (id: string, f: () => Promise<unknown>) => {
    setBusy(id);
    setErr(null);
    try {
      await f();
      onChange();
    } catch (e) {
      setErr((e as Error).message);
    } finally {
      setBusy(null);
    }
  };
  if (docs.length === 0) return <div className="empty">{empty}</div>;
  return (
    <div className="tbl-wrap">
      {err && <div className="note err" style={{ margin: 12 }}>{err}</div>}
      <table className="inbox" data-testid="knowledge-table">
        <thead>
          <tr><th>문서</th><th>종류</th><th>읽기</th><th>상태</th><th /></tr>
        </thead>
        <tbody>
          {sorted.map((d) => (
            <tr key={d.id}>
              <td>
                <a className="req-title" href={`#/knowledge/${encodeURIComponent(d.id)}`}>{d.title}</a>
                <div className="req-meta">
                  {d.ingested ? <>{d.source} · {d.format?.toUpperCase()}{d.pages ? ` ${d.pages}${unit(d.format)}` : ''}</> : <span className="mono">{d.id}</span>}
                </div>
              </td>
              <td className="nowrap">{typeName(d.type)}</td>
              <td>{d.ingested ? <><ParseBadge status={d.parseStatus} />{(d.warnings?.length ?? 0) > 0 && <span className="muted small" title={d.warnings!.join('\n')}> 참고 {d.warnings!.length}</span>}</> : <span className="muted small">직접 작성</span>}</td>
              <td className="nowrap">{d.status === 'approved' ? <span className="state s-ok">검색에 쓰는 중</span> : <span className="state s-review">확인 기다림</span>}</td>
              <td>
                <div className="row" style={{ gap: 6, justifyContent: 'flex-end', flexWrap: 'nowrap' }}>
                  {d.ingested && d.status !== 'approved' && <a className="btn sm" href={`#/knowledge/${encodeURIComponent(d.id)}`}>내용 확인</a>}
                  {d.ingested && (d.status === 'approved'
                    ? <button className="btn sm" disabled={busy === d.id} onClick={() => act(d.id, () => api.knowledgeStatus(d.id, 'draft'))}>승인 취소</button>
                    : <button className="btn sm primary" disabled={busy === d.id} onClick={() => act(d.id, () => api.knowledgeStatus(d.id, 'approved'))}>승인</button>)}
                </div>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

// ---------------------------------------------------------------- 내용 확인

/** 뽑힌 내용을 원본 쪽(시트·슬라이드)마다 묶어 읽기 좋게. 위에서 바로 승인·빼기. */
function DocViewer({ id, onClose, onChange }: { id: string; onClose: () => void; onChange: () => void }) {
  const [ver, setVer] = useState(0);
  const doc = useAsync(() => api.knowledgeDoc(id), [id, ver]);
  const box = useRef<HTMLDivElement>(null);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  useEffect(() => { box.current?.scrollIntoView({ block: 'start' }); }, [id]);
  const d = doc.data;
  const act = async (f: () => Promise<unknown>, close = false) => {
    setBusy(true);
    setErr(null);
    try {
      await f();
      onChange();
      if (close) onClose(); else setVer((v) => v + 1);
    } catch (e) {
      setErr((e as Error).message);
    } finally {
      setBusy(false);
    }
  };
  const pages = useMemo(() => {
    if (!d) return [];
    const out: { where: string; lines: { n: number; text: string; head: boolean }[] }[] = [];
    for (const l of d.lines) {
      const t = l.text.trim();
      if (t === '' || t.startsWith('# ') || t.startsWith('> 원본:')) continue;
      const where = l.source ? l.source.replace(d.source ?? '', '').trim() : '';
      if (out.length === 0 || out[out.length - 1].where !== where) out.push({ where, lines: [] });
      out[out.length - 1].lines.push({ n: l.n, text: t.replace(/^#{1,6}\s+/, '').replace(/^\\/, ''), head: t.startsWith('#') });
    }
    return out;
  }, [d]);
  return (
    <div className="panel doc-viewer" style={{ marginBottom: 16, scrollMarginTop: 12 }} data-testid="doc-viewer" ref={box}>
      <div className="dv-head">
        <div style={{ minWidth: 0 }}>
          <h2>{d?.title ?? id}</h2>
          {d && <div className="ink2 small">{d.source ? `${d.source} · ` : ''}{d.status === 'approved' ? <span className="state s-ok">검색에 쓰는 중</span> : <span className="state s-review">확인 기다림 — 원본과 맞는지 보고 승인해 주세요</span>}</div>}
        </div>
        {d && (
          <div className="row" style={{ gap: 6 }}>
            {d.source && <a className="btn sm" href={api.originalUrl(d.id)}>원본 받기</a>}
            {d.source && (
              <button className="btn sm" disabled={busy}
                onClick={() => { if (window.confirm(`'${d.title}' 을(를) 목록에서 뺄까요? 다시 올리면 됩니다.`)) act(() => api.knowledgeRemove(d.id), true); }}>목록에서 빼기</button>
            )}
            {d.source && (d.status === 'approved'
              ? <button className="btn sm" disabled={busy} onClick={() => act(() => api.knowledgeStatus(d.id, 'draft'))}>승인 취소</button>
              : <button className="btn sm primary" disabled={busy} onClick={() => act(() => api.knowledgeStatus(d.id, 'approved'))}>승인</button>)}
            <button className="btn sm" onClick={onClose}>닫기</button>
          </div>
        )}
      </div>
      {err && <div className="note err" style={{ margin: '0 18px 12px' }}>{err}</div>}
      {doc.loading && !d && <Loading />}
      {doc.error && <ErrorNote error={doc.error} />}
      {d && (
        <div className="dv-body">
          {pages.map((p, i) => (
            <section key={`${p.where}-${i}`} className="doc-page">
              {p.where && <div className="doc-page-where">{p.where}</div>}
              {p.lines.map((l) => <p key={l.n} className={`doc-line${l.head ? ' h' : ''}`} title={`${d.path}:${l.n}`}>{l.text}</p>)}
            </section>
          ))}
          {d.truncated && <div className="muted small">… 앞부분만 보여 줍니다</div>}
        </div>
      )}
    </div>
  );
}

// ---------------------------------------------------------------- 검색해 보기

function SearchTry({ types, typeName }: { types: string[]; typeName: (t: string) => string }) {
  const [text, setText] = useState('');
  const [type, setType] = useState('');
  const [hits, setHits] = useState<KnowledgeHit[] | null>(null);
  const [hidden, setHidden] = useState(0);
  const [err, setErr] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const go = async () => {
    if (!text.trim()) return;
    setBusy(true);
    setErr(null);
    try {
      const r = await api.knowledgeSearch(text.trim(), type || undefined);
      setHits(r.results);
      setHidden(r.hiddenWeak);
    } catch (e) {
      setErr((e as Error).message);
    } finally {
      setBusy(false);
    }
  };
  return (
    <div className="panel pad" style={{ marginTop: 20 }}>
      <h2>검색해 보기</h2>
      <p className="muted small" style={{ margin: '0 0 10px' }}>분석할 때 리플이 찾는 방식 그대로입니다. 승인한 문서만 나옵니다.</p>
      <div className="row" style={{ gap: 8 }}>
        <input className="input" style={{ flex: 1, minWidth: 0 }} value={text} placeholder="예: 지체상금, 백업 보관 기간, 관리자 화면 접근"
          onChange={(e) => setText(e.target.value)} onKeyDown={(e) => { if (e.key === 'Enter') go(); }} data-testid="knowledge-q" aria-label="찾을 말" />
        <select value={type} onChange={(e) => setType(e.target.value)} aria-label="문서 종류로 좁히기">
          <option value="">모든 종류</option>
          {types.map((t) => <option key={t} value={t}>{typeName(t)}</option>)}
        </select>
        <button className="btn primary" onClick={go} disabled={busy}>{busy ? <span className="spin" /> : '찾기'}</button>
      </div>
      {err && <div className="note err" style={{ marginTop: 10 }}>{err}</div>}
      {hits && (hits.length === 0 ? <div className="empty">찾은 문서가 없습니다</div> : (
        <ol className="hits" data-testid="knowledge-hits">
          {hits.map((h) => (
            <li key={h.docId + h.evidence}>
              <div><a href={`#/knowledge/${encodeURIComponent(h.docId)}`}><b>{h.title}</b></a> <span className="tag">{typeName(h.type)}</span>
                {h.source && <span className="muted small"> · {h.source}</span>}</div>
              <blockquote>{h.quote}</blockquote>
            </li>
          ))}
        </ol>
      ))}
      {hits && hidden > 0 && <div className="muted small" style={{ marginTop: 6 }}>관련이 낮은 결과 {hidden}건은 숨겼습니다</div>}
    </div>
  );
}
