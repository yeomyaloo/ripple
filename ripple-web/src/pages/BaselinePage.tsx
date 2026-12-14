import { useRef, useState } from 'react';
import { api, type BaselineAdded, type BaselineItem, type BaselineStatus } from '../api';
import { ErrorNote, Loading, useAsync } from '../components/ui';

/**
 * 기준 산출물 — 분석이 견주어 보는 기준선 문서 6종.
 * 없어도 분석은 돌지만 요구사항·화면·프로그램 번호가 `[확인 필요]`로 남는다. 리플은 이 문서들을 만들어 내지 않는다.
 * 올린 엑셀은 열 이름으로 맞춰 읽는다 — 무엇을 어디서 가져왔고 무엇을 못 찾았는지 그대로 보여 준다.
 */
export function BaselinePage() {
  const st = useAsync(() => api.baseline());
  const [fresh, setFresh] = useState<BaselineStatus | null>(null);
  const [last, setLast] = useState<Record<string, BaselineAdded>>({});
  const [errs, setErrs] = useState<Record<string, string>>({});
  if (st.loading && !st.data) return <Loading />;
  if (st.error) return <ErrorNote error={st.error} />;
  const data = fresh ?? st.data!;

  const done = (key: string, r: BaselineAdded) => {
    setLast({ ...last, [key]: r });
    setErrs({ ...errs, [key]: '' });
    setFresh(r.status);
  };
  const fail = (key: string, msg: string) => setErrs({ ...errs, [key]: msg });
  const bad = data.checks.filter((c) => !c.ok);

  return (
    <>
      <div className="head">
        <div>
          <h1>기준 산출물</h1>
          <p>분석이 견주어 보는 기준선 문서 6종입니다. 없어도 분석은 되지만 요구사항·화면·프로그램 번호가 <code>[확인 필요]</code>로 남고, 요청이 기준 요구사항을 바꾸는 것인지 가리지 못합니다. 리플은 이 문서를 만들어 내지 않습니다.</p>
        </div>
        <div className="baseline-count" data-testid="baseline-count"><b>{data.have}</b> / {data.total}종 있음</div>
      </div>

      <div className="panel pad" style={{ marginBottom: 16 }}>
        <p className="small ink2" style={{ margin: 0 }}>
          엑셀(.xlsx)의 첫 시트를 읽습니다. <b>열 순서는 달라도 되고</b>, 제목·결재란이 머리글 위에 있어도 됩니다 — 머리글 줄을 찾아 열 이름으로 맞춥니다.
          꼭 있어야 하는 열(<span className="req">*</span>)을 못 찾으면 받지 않고 그 파일의 머리글을 보여 드립니다.
          받은 원본은 <code>원본/</code>에 그대로 두고, 전에 있던 파일은 <code>이전/</code>으로 옮깁니다.
          <b> 이미 끝낸 분석은 바뀌지 않습니다</b> — 다시 분석한 뒤 분석 상세의 연계 갱신으로 산출물을 맞추세요.
        </p>
      </div>

      <div className="baseline-list">
        {data.items.map((it) => (
          <Item key={it.key} it={it} added={last[it.key]} err={errs[it.key]} onDone={(r) => done(it.key, r)} onFail={(m) => fail(it.key, m)} />
        ))}
      </div>

      {data.checks.length > 0 && (
        <div className="panel pad" style={{ marginTop: 16 }} data-testid="baseline-checks">
          <h2>소스·산출물끼리 맞는지 {bad.length === 0 ? <span className="ok">모두 맞음</span> : <span className="ng">확인할 것 {bad.length}건</span>}</h2>
          <p className="small muted" style={{ marginTop: 0 }}>화면 설계서의 템플릿과 프로그램 목록의 경로가 실제 소스 파일과 맞아야 고칠 곳에 화면·프로그램 번호가 붙습니다.</p>
          <ul className="warnlist">
            {data.checks.map((c) => (
              <li key={c.text}>
                <span className={c.ok ? 'ok' : 'ng'}>{c.ok ? '맞음' : '확인'}</span>
                <div>
                  {c.text}
                  {c.examples.length > 0 && (
                    <div className="small muted">{c.examples.join(' · ')}{c.more > 0 ? ` … 외 ${c.more}건` : ''}</div>
                  )}
                </div>
              </li>
            ))}
          </ul>
        </div>
      )}
    </>
  );
}

function Item({ it, added, err, onDone, onFail }: {
  it: BaselineItem; added?: BaselineAdded; err?: string; onDone: (r: BaselineAdded) => void; onFail: (m: string) => void;
}) {
  const input = useRef<HTMLInputElement>(null);
  const [busy, setBusy] = useState(false);
  const send = async (files: FileList | null) => {
    const f = files?.[0];
    if (!f) return;
    setBusy(true);
    try {
      onDone(await api.baselineAdd(it.key, f));
    } catch (e) {
      onFail((e as Error).message);
    }
    setBusy(false);
    if (input.current) input.current.value = '';
  };
  return (
    <div className={`panel pad baseline-item${it.exists ? ' has' : ''}`} data-testid={`baseline-${it.key}`}>
      <div className="baseline-top">
        <div>
          <h2>{it.label} {it.exists
            ? <span className="ok">{it.rows}행{it.note ? ` · ${it.note}` : ''}</span>
            : <span className="badge pz-warn">없음</span>}</h2>
          <p className="small muted" style={{ margin: 0 }}>{it.usedFor}</p>
        </div>
        <div className="baseline-actions">
          <a className="btn sm" href={api.baselineFormUrl(it.key)}>빈 양식</a>
          <button className="btn sm primary" disabled={busy || !it.file} onClick={() => input.current?.click()}>
            {busy ? '읽는 중…' : it.exists ? '바꿔 올리기' : '올리기'}
          </button>
          <input ref={input} type="file" hidden accept=".xlsx" data-testid={`baseline-file-${it.key}`} onChange={(e) => send(e.target.files)} />
        </div>
      </div>
      <p className="small baseline-cols">
        읽는 열: {it.columns.map((c, i) => (
          <span key={c.name}>{i > 0 ? ' · ' : ''}{c.name}{c.required && <span className="req">*</span>}</span>
        ))}
        <span className="muted"> — {it.file || 'project.yaml 의 artifacts 에 자리가 없습니다'}</span>
      </p>
      {err && <p className="ng small baseline-err" data-testid={`baseline-err-${it.key}`}>{err}</p>}
      {added && !err && (
        <div className="baseline-result small" data-testid={`baseline-result-${it.key}`}>
          <b>{added.rows}행을 읽었습니다</b> (머리글 {added.headerRow}행)
          <ul>
            {added.mapped.map((m) => <li key={m.column}>{m.column} ← <code>{m.from}</code></li>)}
          </ul>
          {added.empty.length > 0 && <p>못 찾아 비운 열: {added.empty.join(', ')}</p>}
          {added.unused.length > 0 && <p className="muted">읽지 않은 열: {added.unused.join(', ')}</p>}
          {added.skipped > 0 && <p>번호 칸이 비어 읽지 않은 줄 {added.skipped}개</p>}
          {added.replaced && <p className="muted">전에 있던 파일은 {added.replaced} 로 옮겼습니다</p>}
        </div>
      )}
    </div>
  );
}
