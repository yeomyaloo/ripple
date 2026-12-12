// 리플 화면 시험 도구 — 시험 스크립트(cases.spec.ts)가 불러 쓴다. 이 파일은 고치지 않는다.
//
// 테스트케이스마다 STEP 을 나누고, STEP 마다 캡처 3종(실행 화면 · 요청 · 응답)을 남긴다.
// 결과는 run/cases/<TC 번호>.json, run/evidence/*.png, run/env.json, run/har/<TC 번호>.har 로 쓰고,
// 리플이 이것을 검사해 결과서 양식에 채운다 (ripple fill <분석 번호> <양식.docx> --run run).
//
// 요청·응답 캡처는 개발자도구 화면을 찍은 것이 아니라, 브라우저가 실제로 주고받은 값을 그림으로 옮긴 것이다.
// 개발자도구 Network 탭 모양 그대로 보려면 har 파일을 그 탭에서 '가져오기' 한다.
// 주의: 캡처 속 글자는 가릴 수 없다 — 시험 환경의 가짜 데이터로만 돌린다.
import { test, expect, type Page, type Request } from '@playwright/test';
import * as fs from 'fs';
import * as path from 'path';

export const BASE = (process.env.BASE_URL ?? 'http://localhost:8080').replace(/\/$/, '');
export const OUT = path.join(__dirname, 'run');
export const BY = process.env.RIPPLE_TESTER ?? '';

export type Step = {
  no: number; action: string; input: string; expected: string; actual: string; verdict: 'PASS' | 'FAIL';
  captures: { screen: string; request: string; response: string };
};
export type Case = {
  id: string; kind: '단위' | '통합'; name: string; covers: string[]; requirementId: string; screen: string; api: string;
  data: string; precondition: string; by: string; at: string; steps: Step[]; verdict: string; defectId: string; note: string;
};

export function now() {
  const d = new Date();
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`;
}

/**
 * 시험 파일 맨 위에서 한 번 부른다 — 시험 환경을 env.json 에 적고, 시험마다 네트워크 기록(har)을 남기게 한다.
 * server·db 는 이 시험 환경을 아는 사람이 적는다. 모르면 비워 둔다 (리플이 지어내지 않는다).
 */
export function setup(env: { server?: string; db?: string; build?: string } = {}) {
  test.use({
    contextOptions: async ({}, use, testInfo) => {
      await use({ recordHar: { path: path.join(OUT, 'har', testInfo.title.split(' ')[0] + '.har'), mode: 'full', content: 'embed' } });
    },
  });
  test.beforeAll(() => {
    fs.mkdirSync(OUT, { recursive: true });
    fs.writeFileSync(path.join(OUT, 'env.json'), JSON.stringify({
      server: env.server ?? BASE,
      build: env.build ?? process.env.BUILD_NOTE ?? '',
      db: env.db ?? '',
      browser: `Chromium (Playwright ${require('@playwright/test/package.json').version})`,
      period: now().slice(0, 10) + ' ~ ' + now().slice(0, 10),
      people: BY,
    }, null, 2));
  });
}

/** 테스트케이스 하나를 시작한다. covers 는 이 시험이 확인하는 리플 시험 항목 번호 (UT-01, TC-003 …) — 없는 번호는 리플이 거부한다. */
export function newCase(c: Partial<Case> & Pick<Case, 'id' | 'kind' | 'name' | 'covers'>): Case {
  return { requirementId: '', screen: '', api: '', data: '', precondition: '', note: '', ...c, by: BY, at: now(), steps: [], verdict: '', defectId: '' };
}

/** 글자를 그림으로 — 요청·응답 값을 증적으로 남기기 위해 */
async function textShot(page: Page, title: string, lines: string[], file: string) {
  const p = await page.context().newPage();
  const esc = (s: string) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;');
  await p.setViewportSize({ width: 900, height: 200 });
  await p.setContent(`<body style="margin:0;font-family:Consolas,'Malgun Gothic',monospace;font-size:14px">
    <div style="background:#1f2d5a;color:#fff;padding:8px 14px;font-weight:bold">${esc(title)}</div>
    <pre style="margin:0;padding:12px 14px;white-space:pre-wrap;word-break:break-all;line-height:1.5">${esc(lines.join('\n'))}</pre></body>`);
  await p.screenshot({ path: path.join(OUT, file), fullPage: true });
  await p.close();
}

const MAX_LINES = 60;

function clip(lines: string[]) {
  const kept = lines.map((x) => x.trimEnd()).filter((x) => x.trim());
  return kept.length > MAX_LINES ? [...kept.slice(0, MAX_LINES), `… 이하 ${kept.length - MAX_LINES}줄 생략 (전체는 har 폴더의 네트워크 기록)`] : kept;
}

function requestBody(req: Request): string[] {
  const body = req.postData() ?? '';
  if (!body) return ['(본문 없음)'];
  const type = req.headers()['content-type'] ?? '';
  if (type.includes('json')) {
    try { return JSON.stringify(JSON.parse(body), null, 2).split('\n'); } catch { /* 그대로 */ }
  }
  if (type.includes('x-www-form-urlencoded')) {
    return body.split('&').map((kv) => { try { return decodeURIComponent(kv.replace(/\+/g, ' ')); } catch { return kv; } });
  }
  return body.split('\n');
}

function responseBody(type: string, text: string): string[] {
  if (type.includes('json')) {
    try { return ['── 응답 본문 (JSON) ──', ...JSON.stringify(JSON.parse(text), null, 2).split('\n')]; } catch { /* 그대로 */ }
  }
  if (type.includes('html')) {
    // 화면의 알맹이(입력 양식)가 있으면 그 부분을, 없으면 body 를 싣는다 — 메뉴·머리말은 시험과 무관
    const inner = (/<form[\s\S]*<\/form>/i.exec(text)?.[0] ?? /<body[^>]*>([\s\S]*)<\/body>/i.exec(text)?.[1] ?? text).replace(/<script[\s\S]*?<\/script>/gi, '');
    return ['── 응답 본문 (HTML 중 입력 양식 부분, 없으면 body) ──', ...inner.split('\n')];
  }
  return ['── 응답 본문 ──', ...text.split('\n')];
}

/**
 * STEP 하나 — 조작(run)을 하고, 실행 화면·요청·응답을 찍고, 결과를 기록한다.
 * run 은 확인(expect)까지 하고 실제 결과 문장과 그때의 요청을 돌려준다. 확인이 실패하면 그 STEP 은 실패로 남는다.
 * 요청이 없는 STEP(화면 안에서만 바뀌는 것)은 req 를 null 로 — 요청·응답 자리는 "캡처 없음"이 된다.
 */
export async function step(page: Page, c: Case, s: { action: string; input: string; expected: string },
                           run: () => Promise<{ actual: string; req: Request | null }>) {
  const no = c.steps.length + 1;
  fs.mkdirSync(path.join(OUT, 'evidence'), { recursive: true });
  const cap = (k: string) => `evidence/${c.id}-${no}-${k}.png`;
  let actual = '';
  let verdict: 'PASS' | 'FAIL' = 'PASS';
  let req: Request | null = null;
  try {
    const r = await run();
    actual = r.actual;
    req = r.req;
  } catch (e) {
    verdict = 'FAIL';
    actual = '기대와 다름: ' + String((e as Error).message ?? e).replace(/\u001b\[[0-9;]*m/g, '').split('\n').slice(0, 3).join(' / ');
  }
  await page.screenshot({ path: path.join(OUT, cap('a')), fullPage: true });
  if (req) {
    const res = await req.response().catch(() => null);
    await textShot(page, `요청  ${req.method()} ${new URL(req.url()).pathname}`,
      [`${req.method()} ${req.url()}`, `Content-Type: ${req.headers()['content-type'] ?? '-'}`, '', ...clip(requestBody(req))], cap('b'));
    const lines = res ? [`상태 ${res.status()} ${res.statusText()}`, `Location: ${res.headers()['location'] ?? '-'}`, `Content-Type: ${res.headers()['content-type'] ?? '-'}`] : ['(응답 없음)'];
    if (res && (res.status() < 300 || res.status() >= 400)) {
      const text = await res.text().catch(() => '');
      if (text) lines.push('', `본문 ${text.length}자`, ...clip(responseBody(res.headers()['content-type'] ?? '', text)));
    }
    await textShot(page, `응답  ${res ? res.status() : ''}`, lines, cap('c'));
  }
  c.steps.push({ no, ...s, actual, verdict, captures: { screen: cap('a'), request: req ? cap('b') : '', response: req ? cap('c') : '' } });
}

/** 테스트케이스를 마친다 — 기록을 쓰고, 실패한 STEP 이 있으면 시험도 실패로 끝낸다. */
export function save(c: Case) {
  c.verdict = c.steps.length > 0 && c.steps.every((s) => s.verdict === 'PASS') ? 'PASS' : 'FAIL';
  fs.mkdirSync(path.join(OUT, 'cases'), { recursive: true });
  fs.writeFileSync(path.join(OUT, 'cases', `${c.id}.json`), JSON.stringify(c, null, 2));
  expect(c.steps.filter((s) => s.verdict !== 'PASS').map((s) => `STEP ${s.no}: ${s.actual}`)).toEqual([]);
}

/** 화면을 열고 그 요청을 돌려준다 */
export async function open(page: Page, url: string) {
  const [req] = await Promise.all([page.waitForRequest((r) => r.isNavigationRequest() && r.method() === 'GET'), page.goto(BASE + url)]);
  return req;
}

/** 조작(누르기 등)을 하고, 그때 나간 요청 가운데 주소에 urlPart 가 든 것을 돌려준다 */
export async function send(page: Page, urlPart: string, act: () => Promise<unknown>, method = 'POST') {
  const [req] = await Promise.all([page.waitForRequest((r) => r.method() === method && r.url().includes(urlPart)), act()]);
  await page.waitForLoadState('load');
  return req;
}
