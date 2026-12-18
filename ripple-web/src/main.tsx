import { StrictMode, useEffect, useState } from 'react';
import { createRoot } from 'react-dom/client';
import './styles.css';
import './toss.css';
import { api, type Overview, type ProjectCreated, type ProjectList } from './api';
import { HomePage } from './pages/HomePage';
import { QualityPage } from './pages/QualityPage';
import { CrListPage } from './pages/CrListPage';
import { SessionPage } from './pages/SessionPage';
import { LogPage } from './pages/LogPage';
import { IntakePage } from './pages/IntakePage';
import { GuidePage } from './pages/GuidePage';
import { ReportPage } from './pages/ReportPage';
import { KnowledgePage } from './pages/KnowledgePage';
import { AiRunsPage } from './pages/AiRunsPage';
import { BaselinePage } from './pages/BaselinePage';
import { RulesPage } from './pages/RulesPage';
import { ConnectionBanner } from './components/ui';

/** 해시 라우팅 — 서버는 정적 파일만 내려주면 되고, 새로고침해도 화면이 유지된다. */
function useRoute() {
  const [hash, setHash] = useState(window.location.hash || '#/');
  useEffect(() => {
    const on = () => setHash(window.location.hash || '#/');
    window.addEventListener('hashchange', on);
    return () => window.removeEventListener('hashchange', on);
  }, []);
  const parts = hash.replace(/^#\/?/, '').split('/').map(decodeURIComponent);
  return { page: parts[0] || '', arg: parts[1], arg2: parts[2], arg3: parts[3] };
}

function ThemeToggle() {
  const [theme, setTheme] = useState<string>(() => {
    try { return localStorage.getItem('ripple-theme') ?? ''; } catch { return ''; }
  });
  useEffect(() => {
    if (theme) document.documentElement.dataset.theme = theme;
    else delete document.documentElement.dataset.theme;
    try { localStorage.setItem('ripple-theme', theme); } catch { /* 저장소 없음 */ }
  }, [theme]);
  const next = theme === '' ? 'dark' : theme === 'dark' ? 'light' : '';
  const label = theme === '' ? '시스템' : theme === 'dark' ? '다크' : '라이트';
  return <button className="btn sm" onClick={() => setTheme(next)} title="화면 테마 전환">테마: {label}</button>;
}

const NAV = [
  { id: '', label: '요청함' },
  { id: 'crs', label: 'CR 목록' },
  { id: 'intake', label: '새 변경 요청' },
  { id: 'baseline', label: '기준 산출물' },
  { id: 'rules', label: '단가·공수 기준' },
  { id: 'knowledge', label: '지식 문서' },
  { id: 'ai', label: '실제 AI 분석' },
];
/** 개발자·관리자용 — 업무 화면에서는 접어 둔다. */
const DEV_NAV = [
  { id: 'log', label: '처리 기록' },
  { id: 'guide', label: '분석 규칙' },
  { id: 'quality', label: '품질 지표' },
];

function DevNav({ active, ov }: { active: string; ov: Overview | null }) {
  const inDev = DEV_NAV.some((n) => n.id === active);
  const [open, setOpen] = useState<boolean>(() => {
    try { return inDev || localStorage.getItem('ripple-dev-nav') === '1'; } catch { return inDev; }
  });
  useEffect(() => { if (inDev) setOpen(true); }, [inDev]);
  const toggle = () => {
    const v = !open;
    setOpen(v);
    try { localStorage.setItem('ripple-dev-nav', v ? '1' : '0'); } catch { /* 저장소 없음 */ }
  };
  return (
    <div className="nav-group">
      <button className="nav-group-head" onClick={toggle} aria-expanded={open}>
        <span aria-hidden>{open ? '▾' : '▸'}</span> 개발자
      </button>
      {open && DEV_NAV.map((n) => (
        <a key={n.id} href={`#/${n.id}`} className={active === n.id ? 'on' : ''}>{n.label}</a>
      ))}
      {open && ov && <span className="dev-meta">규칙 버전 <code>{ov.specHash}</code><br />{ov.apiKey ? 'AI 자동 분석 켜짐' : 'AI 자동 분석 꺼짐 (Claude 대화로 분석)'}</span>}
    </div>
  );
}

/** 프로젝트 고르기 — 분석·산출물·템플릿은 모두 프로젝트 폴더마다 따로다. */
function ProjectBox() {
  const [list, setList] = useState<ProjectList | null>(null);
  const [open, setOpen] = useState(false);
  const [path, setPath] = useState('');
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  useEffect(() => { api.projects().then(setList).catch(() => setList(null)); }, []);
  const go = async (root: string) => {
    if (!root.trim()) return;
    setBusy(true);
    setErr(null);
    try {
      await api.projectSwitch(root);
      // 화면 전체가 프로젝트에 달려 있으므로 처음 화면으로 다시 연다
      window.location.hash = '#/';
      window.location.reload();
    } catch (e) {
      setErr((e as Error).message);
      setBusy(false);
    }
  };
  const [making, setMaking] = useState(false);
  const [form, setForm] = useState({ root: '', name: '', source: '', contract: 'CHANGE_ORDER' });
  const [created, setCreated] = useState<ProjectCreated | null>(null);
  const create = async () => {
    setBusy(true);
    setErr(null);
    try {
      const r = await api.projectCreate(form.root, form.name, form.source, form.contract);
      // 서버는 이미 새 프로젝트로 바뀌었다 — 아직 없는 것을 먼저 보여 주고, 확인하면 화면을 다시 연다
      setCreated(r.created);
    } catch (e) {
      setErr((e as Error).message);
    }
    setBusy(false);
  };
  const enter = () => { window.location.hash = '#/'; window.location.reload(); };
  const forget = async (root: string) => {
    try { setList(await api.projectForget(root)); } catch (e) { setErr((e as Error).message); }
  };
  if (!list) return null;
  return (
    <div className="project-box" data-testid="project-box">
      <button className="project-cur" onClick={() => setOpen(!open)} aria-expanded={open} title={list.current}>
        <small>프로젝트</small>
        <b>{list.currentName || '(이름 없음)'}</b>
        <span aria-hidden>{open ? '▴' : '▾'}</span>
      </button>
      {open && (
        <div className="project-menu">
          {list.projects.map((p) => (
            <div key={p.root} className={`project-item${p.current ? ' on' : ''}`}>
              <button disabled={busy || p.current || !p.ok} onClick={() => go(p.root)} title={p.root}>
                <b>{p.name}</b>
                <small>{p.ok ? p.root : `${p.root} — 폴더나 설정이 없습니다`}</small>
              </button>
              {!p.current && <button className="x" onClick={() => forget(p.root)} title="목록에서 빼기 (폴더는 그대로)" aria-label="목록에서 빼기">×</button>}
            </div>
          ))}
          <form onSubmit={(e) => { e.preventDefault(); go(path); }}>
            <input value={path} onChange={(e) => setPath(e.target.value)} placeholder="프로젝트 폴더 경로 붙여넣기" aria-label="프로젝트 폴더 경로" />
            <button className="btn sm" disabled={busy || !path.trim()}>{busy ? '여는 중…' : '열기'}</button>
          </form>
          {!created && (
            <button className="project-new" onClick={() => setMaking(!making)} aria-expanded={making} data-testid="project-new">
              {making ? '새 프로젝트 만들기 닫기' : '+ 새 프로젝트 만들기'}
            </button>
          )}
          {making && !created && (
            <form className="project-create" data-testid="project-create" onSubmit={(e) => { e.preventDefault(); create(); }}>
              <label>프로젝트 폴더<input value={form.root} onChange={(e) => setForm({ ...form, root: e.target.value })} placeholder="예: C:\work\my-project (없으면 만듭니다)" /></label>
              <label>프로젝트 이름<input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} placeholder="산출물 표지에 들어갑니다" /></label>
              <label>소스 폴더<input value={form.source} onChange={(e) => setForm({ ...form, source: e.target.value })} placeholder="분석할 소스가 있는 폴더 (복사하지 않고 경로만 적습니다)" /></label>
              <label>계약 방식
                <select value={form.contract} onChange={(e) => setForm({ ...form, contract: e.target.value })}>
                  <option value="CHANGE_ORDER">변경 건별 협의 (공수 산정)</option>
                  <option value="FIXED">정액 (기능 맞교환)</option>
                </select>
              </label>
              <p className="small muted">설정 파일만 만듭니다. 기준 산출물(요구사항·화면·프로그램 목록 등)은 만들어 내지 않고, 넣을 자리를 알려 드립니다.</p>
              <button className="btn sm" disabled={busy || !form.root.trim() || !form.name.trim() || !form.source.trim()}>{busy ? '만드는 중…' : '만들기'}</button>
            </form>
          )}
          {created && (
            <div className="project-created" data-testid="project-created">
              <b>{created.name} 을(를) 만들었습니다</b>
              <small>{created.root}</small>
              {created.found.length > 0 && (<><p className="small">소스에서 찾은 것</p><ul>{created.found.map((x) => <li key={x}>{x}</li>)}</ul></>)}
              <p className="small">아직 없는 것 — 사람이 채워야 합니다</p>
              <ul className="todo">{created.missing.map((x) => <li key={x}>{x}</li>)}</ul>
              <button className="btn sm" onClick={enter}>이 프로젝트 열기</button>
              <button className="btn sm" data-testid="project-created-baseline" onClick={() => { window.location.hash = '#/baseline'; window.location.reload(); }}>기준 산출물 올리기</button>
            </div>
          )}
          {err && <p className="ng small">{err}</p>}
        </div>
      )}
    </div>
  );
}

const KNOWN_PAGES = ['', 'quality', 'crs', 'session', 'log', 'intake', 'guide', 'knowledge', 'ai', 'baseline', 'rules', 'report'];

function App() {
  const { page, arg, arg2, arg3 } = useRoute();
  const [ov, setOv] = useState<Overview | null>(null);
  useEffect(() => { if (page !== 'report') api.overview().then(setOv).catch(() => setOv(null)); }, [page]);
  if (page === 'report' && arg) return <ReportPage id={arg} mode={arg2} section={arg3} />;
  const active = page === 'session' ? '' : page;
  return (
    <div className="app">
      <aside className="side">
        <div className="brand">
          <svg width="30" height="30" viewBox="0 0 32 32" aria-hidden>
            <circle cx="16" cy="16" r="4" fill="var(--accent)" />
            <circle cx="16" cy="16" r="9" fill="none" stroke="var(--accent)" strokeWidth="2" opacity=".6" />
            <circle cx="16" cy="16" r="14" fill="none" stroke="var(--accent)" strokeWidth="2" opacity=".3" />
          </svg>
          <div><b>리플</b><small>변경 요청 영향도 분석</small></div>
        </div>
        <ProjectBox />
        <nav className="nav">
          {NAV.map((n) => (
            <a key={n.id} href={`#/${n.id}`} className={active === n.id ? 'on' : ''}>{n.label}</a>
          ))}
          <DevNav active={active} ov={ov} />
        </nav>
        <div className="foot">
          {!ov && <span>서버 연결 확인 중…</span>}
          <ThemeToggle />
        </div>
      </aside>
      <main className="main">
        <ConnectionBanner />
        {page === '' && <HomePage overview={ov} />}
        {page === 'quality' && <QualityPage overview={ov} />}
        {page === 'crs' && <CrListPage />}
        {page === 'session' && arg && <SessionPage id={arg} />}
        {page === 'log' && <LogPage session={arg} />}
        {page === 'intake' && <IntakePage apiKey={ov?.apiKey ?? false} />}
        {page === 'guide' && <GuidePage />}
        {page === 'knowledge' && <KnowledgePage docId={arg} />}
        {page === 'ai' && <AiRunsPage />}
        {page === 'baseline' && <BaselinePage />}
        {page === 'rules' && <RulesPage />}
        {(!KNOWN_PAGES.includes(page) || (page === 'session' && !arg)) && (
          <div className="empty" data-testid="not-found">
            없는 화면입니다 — 주소를 다시 확인하거나 <a href="#/">요청함</a>에서 시작하세요.
          </div>
        )}
      </main>
    </div>
  );
}

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
);
