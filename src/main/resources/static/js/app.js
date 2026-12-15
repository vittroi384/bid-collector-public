// 앱 틀: 메뉴(넓은 화면은 옆, 좁은 화면은 아래), 주소(#/...)에 따라 화면을 바꾼다.
import { api } from './api.js';
import { h, icon, initials } from './ui.js';

const ROUTES = {
  notices: { title: '공고', icon: 'search', load: () => import('./pages/notices.js') },
  board: { title: '파이프라인', icon: 'square-kanban', load: () => import('./pages/board.js') },
  calendar: { title: '일정', icon: 'calendar', load: () => import('./pages/calendar.js') },
  stats: { title: '통계', icon: 'chart-column', load: () => import('./pages/stats.js') },
  keywords: { title: '키워드', icon: 'tags', load: () => import('./pages/keywords.js') },
  collect: { title: '수집 현황', icon: 'database', load: () => import('./pages/collect.js') },
  users: { title: '사용자', icon: 'users', load: () => import('./pages/users.js'), admin: true },
  activity: { title: '활동 기록', icon: 'history', load: () => import('./pages/activity.js'), admin: true },
  company: { title: '회사 정보·보고', icon: 'building-2', load: () => import('./pages/company.js'), admin: true },
  // 메뉴에 없는 화면: 기관 페이지(#/org/기관이름). 메뉴에서는 공고에 불이 켜진다
  notice: { title: '공고 자세히', icon: 'file-text', load: () => import('./pages/detail.js'), hidden: true, nav: 'notices' },
  org: { title: '기관', icon: 'building-2', load: () => import('./pages/org.js'), hidden: true, nav: 'notices' },
  more: { title: '더보기', icon: 'menu', load: () => import('./pages/more.js'), mobileOnly: true },
};
const TABS = ['notices', 'board', 'calendar', 'stats', 'more'];

// 화면 오류 기록(12-15): 자바스크립트 오류를 활동 기록 "화면 오류"로 보낸다. 말해 주지 않아도 어느 기기·화면에서 깨졌는지 보이게.
// 한 화면에서 같은 오류는 한 번, 최대 5건. 보내다 실패해도 조용히 넘어간다
const sentErrors = new Set();
function reportError(message, source, line, col, stack) {
  const key = message + '|' + source + '|' + line;
  if (!message || sentErrors.has(key) || sentErrors.size >= 5) return;
  sentErrors.add(key);
  api('/api/client-errors', { method: 'POST', body: {
    message: String(message).slice(0, 300), source, line, col, stack: stack ? String(stack).split('\n').slice(0, 6).join('\n').slice(0, 800) : null,
    page: location.hash || '#/', viewport: `${innerWidth}×${innerHeight}`, agent: navigator.userAgent,
  } }).catch(() => {});
}
addEventListener('error', e => { if (e.message) reportError(e.message, e.filename, e.lineno, e.colno, e.error?.stack); });
addEventListener('unhandledrejection', e => {
  const r = e.reason;
  if (r && r.status !== undefined) return;   // 서버 응답 오류(ApiError)는 화면 안내로 이미 보여 줌
  reportError(r?.message || String(r), null, null, null, r?.stack);
});

const ctx = { me: null };
let cleanup = null;
let seq = 0;
let current = null;   // 지금 화면 이름. 다음 화면이 ctx.prev 로 앞 화면을 안다(자세히 → 목록 돌아가기·스크롤 되살리기)

async function logout() {
  try { await api('/logout', { method: 'POST' }); } finally { location.href = '/login.html'; }
}
ctx.logout = logout;

function renderNav(current) {
  const side = document.getElementById('sidebar');
  const me = ctx.me;
  side.replaceChildren(
    h('div', { class: 'brand' }, h('span', { class: 'brand-mark' }, icon('sparkles')), '아코스쿨 영업관리'),
    ...Object.entries(ROUTES)
      .filter(([, r]) => !r.mobileOnly && !r.hidden && (!r.admin || me.role === 'ADMIN'))
      .map(([k, r]) => h('a', { class: 'nav-item', href: '#/' + k, 'aria-current': k === current ? 'page' : null }, icon(r.icon), r.title)),
    me.role === 'ADMIN' ? h('a', { class: 'nav-item', href: '/grafana/', target: '_blank', rel: 'noopener' }, icon('external-link'), '서버 감시') : '',
    h('div', { class: 'spacer' }),
    h('div', { class: 'me' },
      h('span', { class: 'avatar' }, initials(me.displayName)),
      h('div', { class: 'who' }, me.displayName, h('div', { class: 'role' }, me.role === 'ADMIN' ? '관리자' : '영업팀')),
      h('button', { class: 'btn ghost sm icon-only', 'aria-label': '로그아웃', title: '로그아웃', onclick: logout }, icon('log-out', 'sm'))));
  const moreActive = ['keywords', 'collect', 'users', 'activity', 'company', 'more'].includes(current);
  document.getElementById('tabbar').replaceChildren(...TABS.map(k => {
    const r = ROUTES[k];
    const active = k === current || (k === 'more' && moreActive);
    return h('a', { href: '#/' + k, 'aria-current': active ? 'page' : null }, icon(r.icon), r.title);
  }));
}

async function route() {
  const my = ++seq;
  const [, name = 'notices', ...rest] = (location.hash || '#/notices').slice(1).split('/');
  const r = ROUTES[name] || ROUTES.notices;
  const key = ROUTES[name] ? name : 'notices';
  if (cleanup) { try { cleanup(); } catch { /* 이미 정리됨 */ } cleanup = null; }
  ctx.prev = current;
  current = key;
  renderNav(r.nav || key);
  document.title = r.title + ' · 아코스쿨 영업관리';
  document.getElementById('topTitle').textContent = r.title;
  const main = document.getElementById('main');
  main.replaceChildren();
  if (r.admin && ctx.me.role !== 'ADMIN') {
    main.append(h('div', { class: 'page' }, h('div', { class: 'card' }, h('h2', {}, '관리자만 볼 수 있어요'), h('p', { class: 'sub', style: { marginTop: '6px' } }, '필요하면 관리자에게 물어봐 주세요'))));
    return;
  }
  // 1초 넘게 걸리면 서류 더미가 도는 3D 를 내용 아래에 띄운다(공고 목록은 자기 뼈대 줄이 있어 빼고)
  let loader = null;
  let stopped = false;
  const loaderTimer = key === 'notices' || key === 'notice' ? 0 : setTimeout(async () => {
    if (my !== seq || stopped) return;
    const stage = h('div', { class: 'stage' });
    loader = { el: h('div', { class: 'route-loading', role: 'status' }, stage, h('p', {}, '불러오고 있어요')), s: null };
    main.append(loader.el);
    const { loadingScene } = await import('./three/more.js');
    if (!stopped && loader?.el.isConnected) loader.s = loadingScene(stage);
  }, 1000);
  const stopLoader = () => { stopped = true; clearTimeout(loaderTimer); loader?.s?.dispose(); loader?.el.remove(); loader = null; };

  const mod = await r.load();
  if (my !== seq) { stopLoader(); return; }
  const page = h('div', { class: 'page page-enter' });
  page.addEventListener('animationend', e => { if (e.target === page) page.classList.remove('page-enter'); });
  main.append(page);
  let out;
  try { out = await mod.render(page, ctx, rest); } finally { stopLoader(); }
  if (my !== seq) { try { out?.(); } catch { /* 이미 정리됨 */ } return; }
  cleanup = out || null;
  if (!page.dataset.keepScroll) window.scrollTo(0, 0);
}

/** 기관 페이지 열기. 공고 목록·자세히(detail.js)·기관 화면이 같이 쓴다: window.openOrg('가상시청') */
export function openOrg(name) {
  if (name) location.hash = '#/org/' + encodeURIComponent(name);
}
window.openOrg = openOrg;

async function start() {
  ctx.me = await api('/api/me');
  window.addEventListener('hashchange', route);
  await route();
}

start();
