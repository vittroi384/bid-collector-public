// 작은 화면 도구들: 요소 만들기, 아이콘, 날짜·금액, 알림, 대화상자, 옆 판.
export function h(tag, attrs = {}, ...children) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v === undefined || v === null || v === false) continue;
    if (k === 'class') el.className = v;
    else if (k === 'text') el.textContent = v;
    else if (k.startsWith('on') && typeof v === 'function') el.addEventListener(k.slice(2), v);
    else if (k === 'style' && typeof v === 'object') Object.assign(el.style, v);
    else el.setAttribute(k, v === true ? '' : v);
  }
  append(el, children);
  return el;
}

function append(el, children) {
  for (const c of children.flat(Infinity)) {
    if (c === undefined || c === null || c === false) continue;
    el.append(c instanceof Node ? c : document.createTextNode(String(c)));
  }
}

const SVG = 'http://www.w3.org/2000/svg';
export function icon(name, cls = '') {
  const svg = document.createElementNS(SVG, 'svg');
  svg.setAttribute('class', 'icon ' + cls);
  svg.setAttribute('aria-hidden', 'true');
  const use = document.createElementNS(SVG, 'use');
  use.setAttribute('href', '/vendor/lucide/sprite.svg#i-' + name);
  svg.append(use);
  return svg;
}

const KST = 'Asia/Seoul';
const dayKey = d => new Intl.DateTimeFormat('en-CA', { timeZone: KST, year: 'numeric', month: '2-digit', day: '2-digit' }).format(d);

/** 마감까지 남은 날(한국 날짜 기준). D-0 은 오늘 마감. */
export function dday(iso) {
  if (!iso) return { label: '상시', tone: 'none', days: null };
  const d = new Date(iso);
  const now = new Date();
  if (d < now) return { label: '마감', tone: 'closed', days: -1 };
  const days = Math.round((Date.parse(dayKey(d)) - Date.parse(dayKey(now))) / 86400000);
  const label = days === 0 ? '오늘' : 'D-' + days;
  // 오늘 마감은 'today' 를 더 붙여 살짝 숨 쉬게(CSS 만, 움직임 줄이기면 멈춤)
  const tone = days === 0 ? 'urgent today' : days <= 3 ? 'urgent' : days <= 7 ? 'soon' : 'normal';
  return { label, tone, days };
}

export function fmtDate(iso, withTime = false) {
  if (!iso) return '-';
  const o = { timeZone: KST, month: 'numeric', day: 'numeric', weekday: 'short' };
  if (withTime) Object.assign(o, { hour: '2-digit', minute: '2-digit', hour12: false });
  return new Intl.DateTimeFormat('ko-KR', o).format(new Date(iso));
}

/** 12월 17일(목) 12:00 (한국 시각) */
export function fmtDeadline(iso) {
  if (!iso) return '마감 미정';
  const parts = Object.fromEntries(new Intl.DateTimeFormat('ko-KR', { timeZone: KST, month: 'numeric', day: 'numeric', weekday: 'short', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' })
    .formatToParts(new Date(iso)).map(p => [p.type, p.value]));
  return `${parts.month}월 ${parts.day}일(${parts.weekday}) ${parts.hour}:${parts.minute}`;
}

export function fmtDay(iso) {
  if (!iso) return '-';
  return new Intl.DateTimeFormat('ko-KR', { timeZone: KST, year: 'numeric', month: 'numeric', day: 'numeric' }).format(new Date(iso));
}

export function relTime(iso) {
  if (!iso) return '기록 없음';
  const s = (Date.now() - new Date(iso).getTime()) / 1000;
  if (s < 60) return '방금';
  if (s < 3600) return Math.floor(s / 60) + '분 전';
  if (s < 86400) return Math.floor(s / 3600) + '시간 전';
  if (s < 86400 * 30) return Math.floor(s / 86400) + '일 전';
  return fmtDay(iso);
}

/** 1,200만 원 / 3억 5,000만 원 */
export function money(n) {
  if (n === null || n === undefined) return '금액 미정';
  if (n < 10000) return n.toLocaleString('ko-KR') + '원';
  const eok = Math.floor(n / 1e8);
  const man = Math.round((n % 1e8) / 1e4);
  const parts = [];
  if (eok) parts.push(eok.toLocaleString('ko-KR') + '억');
  if (man) parts.push(man.toLocaleString('ko-KR') + '만');
  return parts.join(' ') + ' 원';
}

export function pct(r) {
  return r === null || r === undefined ? '-' : Math.round(r * 1000) / 10 + '%';
}

// 표시 색은 뜻별로 하나씩: 지역 제한(파랑)·교육(남보라)·소액(초록)·GICA·SW(청록)·사전규격(주황)·고난도(진회색)·정정 등(회색)·취소(빨강 테두리)
const TAG_TONE = { '강원제한': 'region', '강원교육': 'edu', '소액수의': 'small', 'GICA': 'teal', 'SW사업': 'teal',
  '사전규격': 'prespec', '고난도': 'hard', '정정': 'quiet', '마감 확인 필요': 'quiet', '취소': 'cancel',
  '자격 맞음': 'green', '자격 없음': 'red', '면허 확인': 'orange' };
// 영업이 먼저 보는 표시 순서. 목록 한 줄에는 3개까지, 나머지는 +N
// 취소는 맨 앞(보이면 바로 알게), 정정·마감 확인 필요는 맨 뒤(작은 회색). 마감 확인 필요는 D-day 점선 테두리로도 보인다
const TAG_PRIORITY = ['취소', '자격 없음', '강원제한', '소액수의', 'GICA', '강원교육', '자격 맞음', '사전규격', 'SW사업', '고난도', '면허 확인'];
const TAG_LAST = ['정정', '마감 확인 필요'];  // 마감 확인 필요: 그림 글자 읽기(OCR)로 찾은 마감일
export function topTags(tags, max = 3) {
  const known = TAG_PRIORITY.filter(t => tags.includes(t));
  const rest = tags.filter(t => !TAG_PRIORITY.includes(t) && !TAG_LAST.includes(t));
  const ordered = [...known, ...rest, ...TAG_LAST.filter(t => tags.includes(t))];
  return { shown: ordered.slice(0, max), more: Math.max(0, ordered.length - max) };
}

/** 학교장터(S2B) 바로 가기: 자동으로 못 모으는 이유와 사이트 링크. 공고 목록·수집 현황이 같이 쓴다 (docs/s2b-research.md) */
export function s2bNote() {
  return h('aside', { class: 's2b-note', 'aria-label': '학교장터 바로 가기' },
    icon('link', 'sm'),
    h('div', { class: 'grow' },
      h('div', { class: 'head' }, '학교장터(S2B) 견적 공고는 자동으로 못\u00a0모아요'),
      h('div', { class: 'detail' }, '운영 기관이 공개 API를 주지 않고 자동 수집을 막아 두었어요. 2027년 3월에 개편될 예정이에요')),
    h('a', { class: 'btn sm', href: 'https://www.s2b.kr', target: '_blank', rel: 'noopener' }, '학교장터에서 보기', icon('external-link', 'sm')));
}

/** 모든 화면 머리: 제목(22px) + 한 줄 설명 + 오른쪽 버튼들 */
export function pageHead(title, desc, ...actions) {
  return h('header', { class: 'page-head' },
    h('div', { class: 'ph-copy' }, h('h1', {}, title), desc ? h('p', { class: 'desc' }, desc) : ''),
    actions.flat().filter(Boolean).length ? h('div', { class: 'ph-actions' }, actions) : '');
}

/** 데이터가 없을 때 한 줄 + 버튼 하나(3D 없이) */
export function compactEmpty(text, action) {
  return h('div', { class: 'compact-empty', role: 'status' }, h('p', {}, text), action || '');
}

const REGIONS = [['서울특별시', '서울'], ['부산광역시', '부산'], ['대구광역시', '대구'], ['인천광역시', '인천'], ['광주광역시', '광주'],
  ['대전광역시', '대전'], ['울산광역시', '울산'], ['세종특별자치시', '세종'], ['경기도', '경기'], ['강원특별자치도', '강원'], ['강원도', '강원'],
  ['충청북도', '충북'], ['충청남도', '충남'], ['전북특별자치도', '전북'], ['전라북도', '전북'], ['전라남도', '전남'],
  ['경상북도', '경북'], ['경상남도', '경남'], ['제주특별자치도', '제주']];

/** 교육지원청 이름 줄이기: 강원은 '동해교육지원청', 다른 지역은 '경남 창원교육지원청' */
function shortJiwon(name) {
  for (const [full, short] of REGIONS) {
    if (name.startsWith(full) && name.length > full.length) {
      const rest = name.slice(full.length).trim();
      return short === '강원' ? rest : short + ' ' + rest;
    }
  }
  return name;
}

/**
 * 목록에 보일 짧은 기관 이름. 원래 이름은 title 과 자세히에서 그대로 보인다.
 * '경기도교육청 경기도용인교육지원청' → '경기 용인교육지원청', '강원특별자치도교육청 X' → 'X', '강원특별자치도 강릉시' → '강릉시'
 */
export function shortOrg(name) {
  if (!name) return name;
  const s = name.trim().replace(/\s+/g, ' ');
  // '강원특별자치도춘천교육지원청 소양초등학교' → '춘천교육지원청 소양초등학교' (앞에 '…교육청 ' 이 붙어 있어도 같다)
  const school = s.match(/^(?:\S*교육청 )?(\S*교육지원청) (.+)$/);
  if (school) return shortJiwon(school[1]) + ' ' + school[2];
  const m = s.match(/^(\S*교육청) (.+)$/);
  if (m) {
    if (m[2].endsWith('교육지원청')) return shortJiwon(m[2]);
    if (m[2].startsWith(m[1])) return m[2];
    if (m[1].startsWith('강원')) return m[2];
    return s;
  }
  if (s.endsWith('교육지원청')) return shortJiwon(s);
  for (const pre of ['강원특별자치도 ', '강원도 ']) if (s.startsWith(pre) && s.length > pre.length) return s.slice(pre.length);
  return s;
}

export function tagEl(t) {
  return h('span', { class: 'tag ' + (TAG_TONE[t] || '') }, t);
}

let toastWrap;
/** action: { label, run } 을 주면 알림 안에 버튼(예: 되돌리기)을 달고 조금 더 오래 둔다. */
export function toast(msg, kind = '', action = null) {
  if (!toastWrap) { toastWrap = h('div', { class: 'toast-wrap', role: 'status', 'aria-live': 'polite' }); document.body.append(toastWrap); }
  const t = h('div', { class: 'toast ' + kind }, msg,
    action ? h('button', { class: 'toast-act', type: 'button', onclick: () => { t.remove(); action.run(); } }, action.label) : '');
  toastWrap.append(t);
  setTimeout(() => t.remove(), action ? 5000 : 2800);
}

/** 지우기 같은 되돌릴 수 없는 일 전에 묻기. 대상 이름을 문구에 넣는다. */
export function confirmDialog({ title, body = '', ok = '지우기', danger = true }) {
  return new Promise(resolve => {
    const prev = document.activeElement;
    const close = v => { back.remove(); document.removeEventListener('keydown', onKey); prev?.focus?.(); resolve(v); };
    const onKey = e => { if (e.key === 'Escape') close(false); };
    const okBtn = h('button', { class: 'btn lg ' + (danger ? 'danger' : 'primary'), onclick: () => close(true) }, ok);
    const back = h('div', { class: 'dialog-back', onclick: e => { if (e.target === back) close(false); } },
      h('div', { class: 'dialog', role: 'alertdialog', 'aria-modal': 'true', 'aria-label': title },
        h('h2', {}, title), body && h('p', { class: 'sub' }, body),
        h('div', { class: 'btns' }, h('button', { class: 'btn lg', onclick: () => close(false) }, '닫기'), okBtn)));
    document.body.append(back);
    document.addEventListener('keydown', onKey);
    okBtn.focus();
  });
}

/** 오른쪽에서 나오는 판(모바일은 전체 화면). close() 를 돌려준다. */
export function openPanel(title, body, onClose) {
  const prev = document.activeElement;
  const scrim = h('div', { class: 'scrim' });
  const closeBtn = h('button', { class: 'btn ghost icon-only', 'aria-label': '닫기' }, icon('x'));
  const panel = h('aside', { class: 'panel', role: 'dialog', 'aria-modal': 'true', 'aria-label': title },
    h('div', { class: 'panel-head' }, h('div', { class: 't' }, title), closeBtn),
    h('div', { class: 'panel-body' }, body));
  let closed = false;
  const close = () => {
    if (closed) return;
    closed = true;
    scrim.classList.remove('show'); panel.classList.remove('show');
    document.removeEventListener('keydown', onKey);
    setTimeout(() => { scrim.remove(); panel.remove(); }, 240);
    prev?.focus?.();
    onClose?.();
  };
  const onKey = e => { if (e.key === 'Escape') close(); };
  scrim.addEventListener('click', close);
  closeBtn.addEventListener('click', close);
  document.addEventListener('keydown', onKey);
  document.body.append(scrim, panel);
  requestAnimationFrame(() => { scrim.classList.add('show'); panel.classList.add('show'); closeBtn.focus(); });
  return { close, panel, setBody(node) { const b = panel.querySelector('.panel-body'); b.replaceChildren(node); } };
}

/**
 * 버튼 아래에 뜨는 작은 판(⋯ 메뉴·저장한 검색). 문서 흐름 밖(position: fixed)이라 아래 줄이 밀리지 않는다.
 * 바깥 누르기·Esc 로 닫히고(Esc 면 버튼으로 초점이 돌아감), 스크롤하면 버튼을 따라간다. close() 를 돌려준다.
 */
export function popover(anchor, content, label) {
  document.querySelectorAll('.popover').forEach(p => p.closeMe?.());
  const pop = h('div', { class: 'popover', role: 'dialog', 'aria-label': label }, content);
  let closed = false;
  const close = (refocus = true) => {
    if (closed) return;
    closed = true;
    pop.remove();
    anchor.setAttribute('aria-expanded', 'false');
    document.removeEventListener('pointerdown', onDown, true);
    document.removeEventListener('keydown', onKey);
    window.removeEventListener('resize', onAway);
    window.removeEventListener('scroll', onAway, true);
    if (refocus) anchor.focus();
  };
  pop.closeMe = () => close(false);
  const onDown = e => { if (!pop.contains(e.target) && !anchor.contains(e.target)) close(false); };
  const onKey = e => { if (e.key === 'Escape') { e.stopPropagation(); close(); } };
  // 스크롤·크기 바뀜(모바일 주소창이 접힐 때도 생김)에는 닫지 않고 버튼을 따라간다. 버튼이 화면 밖으로 나가면 닫는다
  const place = () => {
    const a = anchor.getBoundingClientRect();
    const vw = document.documentElement.clientWidth, vh = window.innerHeight;
    if (!anchor.isConnected || a.bottom < 0 || a.top > vh) { close(false); return; }
    const w = pop.offsetWidth, ph = pop.offsetHeight;
    pop.style.left = Math.max(8, a.left + w > vw - 8 ? a.right - w : a.left) + 'px';   // 오른쪽 끝 버튼이면 판의 오른쪽을 버튼에 맞춤
    pop.style.top = (a.bottom + 6 + ph > vh - 8 && a.top - 6 - ph > 8 ? a.top - 6 - ph : a.bottom + 6) + 'px';
  };
  const onAway = e => { if (e.type === 'scroll' && pop.contains(e.target)) return; place(); };
  document.body.append(pop);
  place();
  anchor.setAttribute('aria-expanded', 'true');
  document.addEventListener('pointerdown', onDown, true);
  document.addEventListener('keydown', onKey);
  window.addEventListener('resize', onAway);
  window.addEventListener('scroll', onAway, true);
  pop.querySelector('button, a, input')?.focus();
  return close;
}

export function initials(name) {
  return (name || '?').replace(/^예시\s*/, '').slice(0, 1);
}
