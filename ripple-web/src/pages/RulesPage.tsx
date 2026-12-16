import { useState } from 'react';
import { api, KIND_LABEL, type Rules } from '../api';
import { ErrorNote, Loading, useAsync } from '../components/ui';

const ART_LABEL: Record<string, string> = { requirement: '요구사항 정의서 한 건', screenDesign: '화면 설계서 한 화면', testcase: '테스트 케이스 한 건' };
type Form = {
  prices: Record<string, string>; off: string; emg: string;
  units: Record<string, { change: [string, string]; new: [string, string] }>;
  arts: Record<string, [string, string]>; reg: [string, string]; buf: [string, string]; shares: Record<string, string>;
};
const pct = (v: number) => String(Math.round(v * 1000) / 10);
const pair = (r: number[]): [string, string] => [String(r[0]), String(r[1])];
const toForm = (d: Rules): Form => ({
  prices: Object.fromEntries(d.rates.roles.map((r) => [r.id, d.rates.unitPrices[r.id] == null ? '' : String(d.rates.unitPrices[r.id])])),
  off: pct(d.rates.offHoursPremium), emg: pct(d.rates.emergencyPremium),
  units: Object.fromEntries(Object.entries(d.effort.units).map(([k, v]) => [k, { change: pair(v.change), new: pair(v.new) }])),
  arts: Object.fromEntries(Object.entries(d.effort.artifacts).map(([k, v]) => [k, pair(v)])),
  reg: pair(d.effort.regressionPerTc), buf: [pct(d.effort.managementBuffer[0]), pct(d.effort.managementBuffer[1])],
  shares: Object.fromEntries(d.effort.roles.map((r) => [r.id, pct(r.share)])),
});
// 빈칸·글자는 그대로 보내 서버가 사유를 말하게 한다 (화면이 조용히 0 으로 바꾸지 않는다)
const num = (s: string) => (s.trim() === '' || Number.isNaN(Number(s)) ? s : Number(s));
const ratio = (s: string) => (s.trim() === '' || Number.isNaN(Number(s)) ? s : Math.round(Number(s) * 10) / 1000);

function Range({ v, on, id }: { v: [string, string]; on: (x: [string, string]) => void; id: string }) {
  return (
    <span className="rules-range">
      <input inputMode="decimal" value={v[0]} onChange={(e) => on([e.target.value, v[1]])} aria-label={`${id} 최소`} data-testid={`${id}-min`} />
      <span>~</span>
      <input inputMode="decimal" value={v[1]} onChange={(e) => on([v[0], e.target.value])} aria-label={`${id} 최대`} data-testid={`${id}-max`} />
    </span>
  );
}

/**
 * 단가·공수 기준 — 참고 공수와 금액 계산에 쓰는 기준값. 기본값은 가정치라 그 프로젝트의 계약 기준으로 고쳐야 한다.
 * 고치는 것은 기준이고, 금액 확정은 여전히 변경요청마다 '검토·승인'에서 담당자가 한다. 이미 끝난 분석의 숫자는 바뀌지 않는다.
 */
export function RulesPage() {
  const st = useAsync(() => api.rules());
  const [fresh, setFresh] = useState<Rules | null>(null);
  const [form, setForm] = useState<Form | null>(null);
  const [busy, setBusy] = useState(false);
  const [errors, setErrors] = useState<string[]>([]);
  const [changed, setChanged] = useState<string[] | null>(null);
  if (st.loading && !st.data) return <Loading />;
  if (st.error) return <ErrorNote error={st.error} />;
  const data = fresh ?? st.data!;
  const f = form ?? toForm(data);
  const set = (patch: Partial<Form>) => setForm({ ...f, ...patch });
  const shareSum = Object.values(f.shares).reduce((a, b) => a + (Number(b) || 0), 0);
  const save = async () => {
    setBusy(true);
    setErrors([]);
    setChanged(null);
    try {
      const r = await api.rulesSave({
        rates: { unitPrices: Object.fromEntries(Object.entries(f.prices).map(([k, v]) => [k, v.trim() === '' ? null : num(v.replace(/,/g, ''))])), offHoursPremium: ratio(f.off), emergencyPremium: ratio(f.emg) },
        effort: {
          units: Object.fromEntries(Object.entries(f.units).map(([k, v]) => [k, { change: v.change.map(num), new: v.new.map(num) }])),
          artifacts: Object.fromEntries(Object.entries(f.arts).map(([k, v]) => [k, v.map(num)])),
          regressionPerTc: f.reg.map(num), managementBuffer: f.buf.map(ratio),
          shares: Object.fromEntries(Object.entries(f.shares).map(([k, v]) => [k, ratio(v)])),
        },
      });
      if (r.ok) {
        setFresh(r.view);
        setForm(null);
        setChanged(r.changed ?? []);
      } else {
        setErrors(r.errors);
      }
    } catch (e) {
      setErrors([(e as Error).message]);
    } finally {
      setBusy(false);
    }
  };
  return (
    <>
      <div className="head">
        <div>
          <h1>단가·공수 기준</h1>
          <p>참고 공수와 금액 계산에 쓰는 기준값입니다. 기본값은 가정치라, 이 프로젝트의 계약과 팀 실적에 맞게 고쳐 써야 합니다.
            금액 확정은 여기서 하지 않습니다 — 변경요청마다 '검토·승인'에서 담당자가 합니다.</p>
        </div>
        <div className="baseline-count">규칙 버전 <code data-testid="rules-hash">{data.specHash}</code></div>
      </div>

      <div className="panel pad" style={{ marginBottom: 16 }}>
        <p className="small" style={{ margin: 0 }}>
          <b>이미 끝난 분석의 숫자는 바뀌지 않습니다.</b> 저장한 뒤 새로 분석하거나 다시 분석한 것부터 새 기준으로 계산됩니다.
          저장하면 규칙 버전이 바뀌고, 전 파일은 작업 폴더의 <code>rules-history/</code>에 남습니다. 인프라 작업 단위와 위험도 규칙은 여기서 고치지 않습니다(설정 파일).
        </p>
      </div>

      <div className="card" data-testid="rules-rates">
        <h2>계약 단가 (원/MD)</h2>
        <p className="sub">'검토·승인'의 [계약 단가 불러오기]가 채워 주는 참고값입니다{data.rates.source ? ` (출처: ${data.rates.source})` : ''}. 비워 두면 그 역할은 불러오지 않습니다.</p>
        <div className="rules-grid">
          {data.rates.roles.map((r) => (
            <label key={r.id}>{r.name}
              <input inputMode="numeric" value={f.prices[r.id] ?? ''} onChange={(e) => set({ prices: { ...f.prices, [r.id]: e.target.value } })} placeholder="비움" data-testid={`rate-${r.id}`} />
            </label>
          ))}
          <label>야간·휴일 할증 (%)<input inputMode="decimal" value={f.off} onChange={(e) => set({ off: e.target.value })} data-testid="rate-off" /></label>
          <label>긴급 할증 (%)<input inputMode="decimal" value={f.emg} onChange={(e) => set({ emg: e.target.value })} data-testid="rate-emg" /></label>
        </div>
      </div>

      <div className="card" style={{ marginTop: 16 }} data-testid="rules-units">
        <h2>고칠 곳 하나의 공수 (MD, 최소~최대)</h2>
        <p className="sub">분석이 찾은 고칠 곳 한 건마다 더하는 값입니다.</p>
        <div className="tbl-wrap">
          <table>
            <thead><tr><th>고칠 곳</th><th>있는 것을 고칠 때</th><th>새로 만들 때</th></tr></thead>
            <tbody>
              {Object.entries(f.units).map(([k, v]) => (
                <tr key={k}>
                  <td>{KIND_LABEL[k as keyof typeof KIND_LABEL] ?? k}</td>
                  <td><Range id={`unit-${k}-change`} v={v.change} on={(x) => set({ units: { ...f.units, [k]: { ...v, change: x } } })} /></td>
                  <td><Range id={`unit-${k}-new`} v={v.new} on={(x) => set({ units: { ...f.units, [k]: { ...v, new: x } } })} /></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      <div className="card" style={{ marginTop: 16 }} data-testid="rules-etc">
        <h2>산출물·시험·관리</h2>
        <div className="rules-rows">
          {Object.entries(f.arts).map(([k, v]) => (
            <div key={k}><span>{ART_LABEL[k] ?? k} 고치기 (MD)</span><Range id={`art-${k}`} v={v} on={(x) => set({ arts: { ...f.arts, [k]: x } })} /></div>
          ))}
          <div><span>회귀 시험 한 건 (MD)</span><Range id="reg" v={f.reg} on={(x) => set({ reg: x })} /></div>
          <div><span>관리·여유 (소계의 %)</span><Range id="buf" v={f.buf} on={(x) => set({ buf: x })} /></div>
        </div>
        <h2 style={{ marginTop: 18 }}>역할 배분 (%) <span className={Math.abs(shareSum - 100) < 0.05 ? 'ok' : 'ng'} style={{ fontSize: 14, fontWeight: 500 }} data-testid="share-sum">합 {Math.round(shareSum * 10) / 10}%</span></h2>
        <div className="rules-grid">
          {data.effort.roles.map((r) => (
            <label key={r.id}>{r.name}
              <input inputMode="decimal" value={f.shares[r.id] ?? ''} onChange={(e) => set({ shares: { ...f.shares, [r.id]: e.target.value } })} data-testid={`share-${r.id}`} />
            </label>
          ))}
        </div>
      </div>

      {!!errors.length && (
        <div className="note err" style={{ marginTop: 16 }} data-testid="rules-errors">
          저장하지 않았습니다 — 하나라도 걸리면 아무것도 바꾸지 않습니다
          <ul style={{ margin: '6px 0 0', paddingLeft: 18 }}>{errors.map((x) => <li key={x}>{x}</li>)}</ul>
        </div>
      )}
      {changed && (
        <div className="note okn" style={{ marginTop: 16 }} data-testid="rules-saved">
          {changed.length === 0 ? '바뀐 값이 없습니다' : `${changed.length}개 값을 저장했습니다 — 새로 하는 분석부터 적용됩니다`}
          {!!changed.length && <ul style={{ margin: '6px 0 0', paddingLeft: 18 }}>{changed.map((x) => <li key={x}>{x}</li>)}</ul>}
        </div>
      )}
      <div className="row" style={{ marginTop: 16 }}>
        <button className="btn primary" disabled={busy || form === null} onClick={save} data-testid="rules-save">{busy ? <span className="spin" /> : null}저장</button>
        <button className="btn" disabled={busy || form === null} onClick={() => { setForm(null); setErrors([]); }}>고친 것 되돌리기</button>
      </div>
    </>
  );
}
