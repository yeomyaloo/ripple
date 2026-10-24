import { StrictMode, useEffect, useState } from 'react';
import { createRoot } from 'react-dom/client';
import './styles.css';
import { api, type Overview } from './api';
import { OverviewPage } from './pages/OverviewPage';
import { CrListPage } from './pages/CrListPage';
import { SessionPage } from './pages/SessionPage';
import { LogPage } from './pages/LogPage';
import { IntakePage } from './pages/IntakePage';
import { GuidePage } from './pages/GuidePage';

/** 해시 라우팅 — 서버는 정적 파일만 내려주면 되고, 새로고침해도 화면이 유지된다. */
function useRoute() {
  const [hash, setHash] = useState(window.location.hash || '#/');
  useEffect(() => {
    const on = () => setHash(window.location.hash || '#/');
    window.addEventListener('hashchange', on);
    return () => window.removeEventListener('hashchange', on);
  }, []);
  const parts = hash.replace(/^#\/?/, '').split('/').map(decodeURIComponent);
  return { page: parts[0] || '', arg: parts[1] };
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
  { id: '', label: '개요', icon: '◎' },
  { id: 'crs', label: 'CR 목록', icon: '☰' },
  { id: 'intake', label: 'CR 접수·실행', icon: '＋' },
  { id: 'log', label: '하네스 기록', icon: '≡' },
  { id: 'guide', label: '하네스 지침', icon: '§' },
];

function App() {
  const { page, arg } = useRoute();
  const [ov, setOv] = useState<Overview | null>(null);
  useEffect(() => { api.overview().then(setOv).catch(() => setOv(null)); }, [page]);
  const active = page === 'session' ? 'crs' : page;
  return (
    <div className="app">
      <aside className="side">
        <div className="brand">
          <svg width="30" height="30" viewBox="0 0 32 32" aria-hidden>
            <circle cx="16" cy="16" r="4" fill="var(--accent)" />
            <circle cx="16" cy="16" r="9" fill="none" stroke="var(--accent)" strokeWidth="2" opacity=".6" />
            <circle cx="16" cy="16" r="14" fill="none" stroke="var(--accent)" strokeWidth="2" opacity=".3" />
          </svg>
          <div><b>Ripple</b><small>CR 영향도 분석</small></div>
        </div>
        <nav className="nav">
          {NAV.map((n) => (
            <a key={n.id} href={`#/${n.id}`} className={active === n.id ? 'on' : ''}>
              <span aria-hidden style={{ width: 16, textAlign: 'center' }}>{n.icon}</span>{n.label}
            </a>
          ))}
        </nav>
        <div className="foot">
          {ov ? (
            <>
              <span>스펙 지문 <code>{ov.specHash}</code></span>
              <span>{ov.apiKey ? 'API 모드 사용 가능' : 'API 키 없음 (채팅·재생 모드)'}</span>
            </>
          ) : <span>API 연결 확인 중…</span>}
          <ThemeToggle />
        </div>
      </aside>
      <main className="main">
        {page === '' && <OverviewPage overview={ov} />}
        {page === 'crs' && <CrListPage />}
        {page === 'session' && arg && <SessionPage id={arg} />}
        {page === 'log' && <LogPage session={arg} />}
        {page === 'intake' && <IntakePage apiKey={ov?.apiKey ?? false} />}
        {page === 'guide' && <GuidePage />}
      </main>
    </div>
  );
}

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
);
