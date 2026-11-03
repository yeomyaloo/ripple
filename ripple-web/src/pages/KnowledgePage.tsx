import { useEffect, useMemo, useRef, useState } from 'react';
import { api, PARSE_LABEL, type IngestResult, type KnowledgeDocItem, type KnowledgeHit, type ParseStatus } from '../api';
import { ErrorNote, Loading, useAsync } from '../components/ui';

/**
 * 지식 문서 — 계약서·요구사항 정의서·회의록 같은 파일을 올려 두면, 변경 요청을 분석할 때 근거로 찾아 쓴다.
 * 올린 파일은 바로 검색에 들어가지 않는다. 담당자가 읽힌 내용을 보고 '검색에 넣기(승인)'를 눌러야 들어간다.
 */
export function KnowledgePage({ docId }: { docId?: string }) {
  const list = useAsync(() => api.knowledge());
  const [tab, setTab] = useState<'mine' | 'all'>('mine');
  if (list.loading && !list.data) return <Loading />;
  if (list.error) return <ErrorNote error={list.error} />;
  const data = list.data!;
  const mine = data.docs.filter((d) => d.ingested);
  const waiting = mine.filter((d) => d.status !== 'approved');
  const typeName = (t: string) => data.typeNames[t] ?? t;

  return (
    <>
      <div className="head">
        <div>
          <h1>지식 문서</h1>
          <p>계약서·요구사항 정의서·회의록·절차서를 올려 두면, 변경 요청을 분석할 때 근거로 찾아 씁니다. 올린 문서는 담당자가 읽힌 내용을 확인하고 <b>검색에 넣기</b>를 눌러야 쓰입니다.</p>
        </div>
      </div>

      {docId && <DocViewer id={docId} onClose={() => { window.location.hash = '#/knowledge'; }} />}

      <div className="home-kpis" style={{ marginBottom: 16 }}>
        <Tile label="검색에 쓰는 문서" value={data.indexed} unit="건" note={`전체 ${data.total}건`} />
        <Tile label="올린 파일" value={mine.length} unit="건" note="PDF·워드·엑셀 등에서 뽑은 문서" />
        <Tile label="확인 기다림" value={waiting.length} unit="건" note="내용을 보고 검색에 넣어 주세요" tone={waiting.length ? 'warn' : undefined} />
        <Tile label="형식 오류" value={data.errors.length} unit="건" note="머리말(정보 칸)이 맞지 않는 문서" tone={data.errors.length ? 'bad' : undefined} />
      </div>

      <div className="grid g2">
        <Uploader types={data.ingestTypes} typeName={typeName} accept={data.accept} maxMb={data.maxMegabytes} onDone={list.reload} />
        <SearchTry types={Object.keys(data.byType)} typeName={typeName} />
      </div>

      <div className="card" style={{ marginTop: 16, padding: 0 }}>
        <div style={{ padding: '14px 18px 0' }}>
          <h2>문서 목록</h2>
          <div className="tabs" style={{ marginBottom: 0 }}>
            <button className={tab === 'mine' ? 'on' : ''} onClick={() => setTab('mine')}>올린 파일 {mine.length}</button>
            <button className={tab === 'all' ? 'on' : ''} onClick={() => setTab('all')}>전체 {data.total}</button>
          </div>
        </div>
        <DocTable docs={tab === 'mine' ? mine : data.docs} typeName={typeName} onChange={list.reload} showParse={tab === 'mine'} />
      </div>

      {data.errors.length > 0 && (
        <div className="card" style={{ marginTop: 16 }}>
          <h2>형식 오류</h2>
          <p className="sub">아래 문서는 정보 칸이 맞지 않아 검색에서 빠졌습니다</p>
          <ul className="plain">{data.errors.map((e) => <li key={e} className="mono" style={{ fontSize: 12.5 }}>{e}</li>)}</ul>
        </div>
      )}
    </>
  );
}

function Tile({ label, value, unit, note, tone }: { label: string; value: number; unit: string; note: string; tone?: 'warn' | 'bad' }) {
  return (
    <div className={`tile home-kpi${tone ? ` t-${tone}` : ''}`}>
      <div className="k">{label}</div>
      <div className="v">{value}<small>{unit}</small></div>
      <div className="d">{note}</div>
    </div>
  );
}

export function ParseBadge({ status }: { status?: ParseStatus | string }) {
  if (!status) return <span className="muted">-</span>;
  const s = status as ParseStatus;
  const cls = s === 'OK' ? 'ev-L3' : s === 'WARN' ? 'pz-warn' : 'ev-L1';
  return <span className={`badge ${cls}`}>{PARSE_LABEL[s] ?? status}</span>;
}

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
  const [err, setErr] = useState<string | null>(null);

  const send = async (files?: FileList | null) => {
    if (!files || files.length === 0) return;
    setErr(null);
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
    <div className="card">
      <h2>파일 올리기</h2>
      <p className="sub">{accept.map((a) => a.toUpperCase()).join(' · ')} · 파일 하나 최대 {maxMb}MB · 여러 개를 한꺼번에 올려도 됩니다</p>
      <div className="row" style={{ gap: 10, flexWrap: 'wrap', margin: '6px 0 10px' }}>
        <label className="ink2" style={{ fontSize: 13 }}>문서 종류{' '}
          <select value={type} onChange={(e) => setType(e.target.value)} aria-label="문서 종류">
            {types.map((t) => <option key={t} value={t}>{typeName(t)}</option>)}
          </select>
        </label>
        <label className="ink2" style={{ fontSize: 13 }}>
          <input type="checkbox" checked={approve} onChange={(e) => setApprove(e.target.checked)} /> 확인 없이 바로 검색에 넣기
        </label>
      </div>
      <div
        className={`drop${over ? ' over' : ''}`}
        role="button"
        tabIndex={0}
        data-testid="knowledge-drop"
        onClick={() => input.current?.click()}
        onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') input.current?.click(); }}
        onDragOver={(e) => { e.preventDefault(); setOver(true); }}
        onDragLeave={() => setOver(false)}
        onDrop={(e) => { e.preventDefault(); setOver(false); send(e.dataTransfer.files); }}
      >
        <b>{busy ? `읽는 중… ${busy}` : '문서를 끌어다 놓거나 눌러서 선택'}</b>
        <span className="muted">한글 문서는 HWPX 로, 옛 워드·엑셀(doc·xls)은 새 형식이나 PDF 로 저장해 올려 주세요</span>
        <input ref={input} type="file" multiple hidden data-testid="knowledge-file"
          accept={accept.map((a) => `.${a}`).join(',')} onChange={(e) => send(e.target.files)} />
      </div>
      {err && <div className="note err" style={{ marginTop: 10 }}>{err}</div>}
      {results.length > 0 && (
        <ul className="ingest-results" data-testid="ingest-results">
          {results.map((r, i) => (
            <li key={`${r.file}-${i}`}>
              <div className="row" style={{ justifyContent: 'space-between', gap: 8 }}>
                <span><b>{r.file}</b> <ParseBadge status={r.status} /></span>
                {r.docId && <a className="btn sm" href={`#/knowledge/${encodeURIComponent(r.docId)}`}>내용 보기</a>}
              </div>
              {r.saved || r.duplicate ? (
                <div className="ink2" style={{ fontSize: 12.5 }}>
                  {r.duplicate ? '이미 올린 파일입니다 · ' : ''}
                  {r.title && <>제목 “{r.title}” · </>}
                  {r.pages > 0 && <>{r.pages}{r.format === 'pdf' ? '쪽' : r.format === 'pptx' ? '장' : '개 시트'} · </>}
                  글자 {r.chars.toLocaleString()}
                  {r.removed > 0 && <> · 머리말·꼬리말·쪽번호 {r.removed}줄 뺌</>}
                  {' · '}{r.docStatus === 'approved' ? <b>검색에 들어감</b> : <b>확인 기다림</b>}
                </div>
              ) : null}
              {r.detail && <div className={r.saved ? 'muted' : 'ing-why'}>{r.detail}</div>}
              {r.warnings.filter((w) => !r.detail?.includes(w)).map((w) => <div key={w} className="muted" style={{ fontSize: 12 }}>· {w}</div>)}
            </li>
          ))}
        </ul>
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
    <div className="card">
      <h2>검색해 보기</h2>
      <p className="sub">분석할 때 리플이 찾는 방식 그대로 — 검색에 넣은 문서만 나옵니다</p>
      <div className="row" style={{ gap: 8 }}>
        <input className="input" style={{ flex: 1 }} value={text} placeholder="예: 지체상금, 백업 보관 기간, 관리자 화면 접근"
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
              <div><a href={`#/knowledge/${encodeURIComponent(h.docId)}`}><b>{h.title}</b></a> <span className="badge">{typeName(h.type)}</span></div>
              <blockquote>{h.quote}</blockquote>
              <div className="muted" style={{ fontSize: 12 }}>
                {h.source ? <>원본 <b className="src">{h.source}</b> · </> : null}근거 <code>{h.evidence}</code>
              </div>
            </li>
          ))}
        </ol>
      ))}
      {hits && hidden > 0 && <div className="muted" style={{ fontSize: 12, marginTop: 6 }}>관련이 낮은 결과 {hidden}건은 숨겼습니다</div>}
    </div>
  );
}

// ---------------------------------------------------------------- 목록

function DocTable({ docs, typeName, onChange, showParse }: {
  docs: KnowledgeDocItem[]; typeName: (t: string) => string; onChange: () => void; showParse: boolean;
}) {
  const [busy, setBusy] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const sorted = useMemo(() => [...docs].sort((a, b) => (a.status === b.status ? a.id.localeCompare(b.id) : a.status === 'approved' ? 1 : -1)), [docs]);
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
  if (docs.length === 0) return <div className="empty">아직 올린 파일이 없습니다 — 위에서 문서를 올려 보세요</div>;
  return (
    <div className="tbl-wrap">
      {err && <div className="note err" style={{ margin: 12 }}>{err}</div>}
      <table data-testid="knowledge-table">
        <thead>
          <tr><th>문서</th><th>종류</th>{showParse && <th>원본 파일</th>}{showParse && <th>읽기 상태</th>}<th>검색</th><th /></tr>
        </thead>
        <tbody>
          {sorted.map((d) => (
            <tr key={d.id}>
              <td><a href={`#/knowledge/${encodeURIComponent(d.id)}`}>{d.title}</a><div className="muted mono" style={{ fontSize: 11.5 }}>{d.id}</div></td>
              <td>{typeName(d.type)}</td>
              {showParse && <td>{d.source}<div className="muted" style={{ fontSize: 12 }}>{d.format?.toUpperCase()}{d.pages ? ` · ${d.pages}${d.format === 'pdf' ? '쪽' : d.format === 'pptx' ? '장' : '개'}` : ''} · 글자 {(d.chars ?? 0).toLocaleString()}</div></td>}
              {showParse && <td><ParseBadge status={d.parseStatus} />{(d.warnings?.length ?? 0) > 0 && <div className="muted" style={{ fontSize: 11.5 }} title={d.warnings!.join('\n')}>참고 {d.warnings!.length}건</div>}</td>}
              <td>{d.status === 'approved' ? <span className="badge ev-L3">검색에 쓰는 중</span> : <span className="badge pz-warn">확인 기다림</span>}</td>
              <td className="row" style={{ gap: 6, justifyContent: 'flex-end' }}>
                {d.ingested && (d.status === 'approved'
                  ? <button className="btn sm" disabled={busy === d.id} onClick={() => act(d.id, () => api.knowledgeStatus(d.id, 'draft'))}>검색에서 빼기</button>
                  : <button className="btn sm primary" disabled={busy === d.id} onClick={() => act(d.id, () => api.knowledgeStatus(d.id, 'approved'))}>검색에 넣기</button>)}
                {d.ingested && d.hasOriginal && <a className="btn sm" href={api.originalUrl(d.id)}>원본</a>}
                {d.ingested && (
                  <button className="btn sm" disabled={busy === d.id}
                    onClick={() => { if (window.confirm(`'${d.title}' 을(를) 목록에서 뺄까요? (작업 폴더로 옮겨 두며, 다시 올리면 됩니다)`)) act(d.id, () => api.knowledgeRemove(d.id)); }}>빼기</button>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

// ---------------------------------------------------------------- 내용 보기

function DocViewer({ id, onClose }: { id: string; onClose: () => void }) {
  const doc = useAsync(() => api.knowledgeDoc(id), [id]);
  const box = useRef<HTMLDivElement>(null);
  useEffect(() => { box.current?.scrollIntoView({ block: 'start' }); }, [id]);
  return (
    <div className="card doc-viewer" style={{ marginBottom: 16, scrollMarginTop: 12 }} data-testid="doc-viewer" ref={box}>
      <div className="row" style={{ justifyContent: 'space-between' }}>
        <h2 style={{ margin: 0 }}>{doc.data?.title ?? id}</h2>
        <button className="btn sm" onClick={onClose}>닫기</button>
      </div>
      {doc.loading && <Loading />}
      {doc.error && <ErrorNote error={doc.error} />}
      {doc.data && (
        <>
          <p className="sub">
            {doc.data.source ? <>원본 {doc.data.source} · </> : null}
            {doc.data.status === 'approved' ? '검색에 쓰는 중' : '확인 기다림 — 아래 내용이 원본과 맞는지 보고 목록에서 검색에 넣어 주세요'}
            {' · '}<code>{doc.data.path}</code>
          </p>
          <div className="doc-lines">
            {doc.data.lines.filter((l) => l.text.trim() !== '').map((l) => (
              <div key={l.n} className={`doc-line${l.text.startsWith('#') ? ' h' : ''}`}>
                <span className="n">{l.n}</span>
                <span className="t">{l.text.replace(/^#{1,6}\s+/, '').replace(/^> /, '').replace(/^\\/, '')}</span>
                {l.source && <span className="s">{l.source.replace(doc.data!.source ?? '', '').trim()}</span>}
              </div>
            ))}
          </div>
          {doc.data.truncated && <div className="muted">… 앞부분만 보여 줍니다</div>}
        </>
      )}
    </div>
  );
}
