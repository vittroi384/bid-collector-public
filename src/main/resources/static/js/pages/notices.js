// 공고 목록: 3D 요약 머리, (관리자) 수집 경고 띠, 검색 + 자주 쓰는 칩 5개, 저장한 검색, 고른 조건 칩,
// 목록(D-day · 제목 · 기관 · 금액 · 마감), 자세히 옆 판, 엑셀로 받기.
import { api, qs } from '../api.js';
import { h, icon, dday, fmtDeadline, money, tagEl, topTags, toast, pct, openPanel, confirmDialog, popover, shortOrg } from '../ui.js';

/** 마감일을 그림 글자 읽기(OCR)로 찾은 공고: 틀릴 수 있어 원문 확인이 필요 */
const deadlineCheck = n => n.tags.includes('마감 확인 필요');
import { download } from '../download.js';
import { headerCards, emptyState } from '../three/scenes.js';
import { openNotice } from './detail.js';

const SORTS = [['RECOMMEND', '추천순'], ['DEADLINE', '마감순'], ['NEWEST', '최신순']];

// 화면을 옮겼다 와도 고른 조건이 남게(새로고침하면 처음으로)
const state = {
  q: '', sort: 'RECOMMEND', soon: false, mine: false, showClosed: false, hasDeal: false, includeExcluded: false, includeCanceled: false,
  tag: [], category: [], source: [], deadlineFrom: '', deadlineTo: '',
  hideLinkedPrespec: true, collapseDuplicates: true,   // 기본 켜짐: 본공고 나온 사전규격 숨김, 여러 출처 같은 공고 한 줄로
  relevantOnly: true,   // 기본 켜짐: 우리 회사 관련 공고만(분야 키워드·강원제한·강원교육·강원). 끄면 "전체 공고 보기"
  aiPick: false,        // AI 가 추천·검토로 본 공고만(AI 키가 있을 때만 칩이 보임)
};
/** AI 판정 칸: "AI 82" (추천 초록, 검토 파랑, 제외 회색) */
const AI_TONE = { '추천': 'green', '검토': 'blue', '제외': 'quiet' };
const aiTag = n => n.aiVerdict ? h('span', { class: 'tag ' + (AI_TONE[n.aiVerdict] || ''), title: 'AI 판정: ' + n.aiVerdict }, 'AI ' + (n.aiScore ?? n.aiVerdict)) : '';
let aiOn = null;   // /api/ai/status 의 enabled(한 번만 물음)
const ALWAYS_SEND = ['hideLinkedPrespec', 'collapseDuplicates', 'relevantOnly'];   // 기본이 켜짐이라 꺼도(false) 보내야 한다
const defaults = JSON.stringify(state);
const PAGE = 30;
const VIEW_KEY = 'notices-view';
const QUICK_TAGS = ['강원제한', '소액수의', '강원교육'];

/** 다른 화면(일정 달력 등)에서 조건을 정해 목록을 열 때: presetFilters({ deadlineFrom, deadlineTo }) 뒤 #/notices 로 */
export function presetFilters(patch) {
  Object.assign(state, JSON.parse(defaults), patch);
}

/** 화면 조건 → 서버에 저장·전송하는 모양(빈 값은 뺌). 저장 검색과 엑셀 내보내기가 같이 쓴다 */
function filterBody() {
  const out = {};
  for (const [k, v] of Object.entries(state)) {
    if (!ALWAYS_SEND.includes(k) && (v === '' || v === false || (Array.isArray(v) && !v.length))) continue;
    out[k] = v;
  }
  return out;
}

/** 저장한 조건을 화면 조건으로(빠진 값은 기본값) */
function fromSaved(f) {
  const base = JSON.parse(defaults);
  for (const k of Object.keys(base)) {
    const v = f?.[k];
    if (v !== null && v !== undefined) base[k] = v;
  }
  return base;
}

const kstDay = offsetDays => new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Seoul' }).format(new Date(Date.now() + offsetDays * 86400000));
const fmtYmd = ymd => { const [, m, d] = ymd.split('-'); return `${Number(m)}월 ${Number(d)}일`; };

export async function render(root, ctx) {
  const disposers = [];
  root.classList.add('page-wide');
  let facets = { categories: [], tags: [], sources: [] };
  let page = 0;
  let total = 0;
  let loadSeq = 0;
  let empty = null;

  // ---- 머리: 한 줄 띠(제목·인사 | 요약 4개 | 작은 3D). 3D 는 자기 칸에만, 글 뒤로 가지 않음 ----
  const kpi = (k, id, hint) => h('div', { class: 'kpi', title: hint }, h('div', { class: 'k' }, k), h('div', { class: 'v', id }, '–'));
  const stage = h('div', { class: 'stage', 'aria-hidden': 'true' });
  root.append(h('section', { class: 'list-strip', 'aria-label': '오늘 요약' },
    h('div', { class: 'ls-title' }, h('h1', {}, '공고'), h('p', {}, `${ctx.me.displayName}님, 오늘 볼 공고예요`)),
    h('div', { class: 'kpis' },
      kpi('오늘·내일 마감', 'k-due', '우리 회사 관련 공고(분야 키워드·강원제한·강원교육·강원) 중 내일까지 마감'),
      kpi('새 공고', 'k-new', '어제 0시부터 새로 들어온 우리 회사 관련 공고'),
      kpi('진행 중 영업', 'k-active'), kpi('수주율', 'k-rate', '수주 ÷ (수주 + 탈락)')),
    stage));
  requestAnimationFrame(() => { if (stage.isConnected) disposers.push(headerCards(stage).dispose); });

  // ---- 관리자: 수집에 문제가 있으면 띠 ----
  const alertWrap = h('div', {});
  root.append(alertWrap);
  async function loadAlerts() {
    if (ctx.me.role !== 'ADMIN') return;
    try {
      const { alerts } = await api('/api/ops/collect-alerts');
      if (!alerts.length) { alertWrap.replaceChildren(); return; }
      alertWrap.replaceChildren(h('div', { class: 'banner warn', role: 'status' },
        icon('circle-alert'),
        h('div', { class: 'grow' },
          h('div', {}, `수집에 문제가 있는 출처가 ${alerts.length}곳 있어요`),
          h('div', { class: 'detail' }, alerts.slice(0, 3).map(a => `${a.label}: ${a.reason}`).join(' · ') + (alerts.length > 3 ? ` 외 ${alerts.length - 3}곳` : ''))),
        h('a', { class: 'btn sm', href: '#/collect' }, '수집 현황 보기', icon('chevron-right', 'sm'))));
    } catch { /* 띠가 없어도 목록은 쓸 수 있다 */ }
  }
  // 경고 띠·저장한 검색·필터 목록을 먼저 받고 나서 아래 줄을 그린다(나중에 끼어들어 목록이 밀려 내려가지 않게)
  const [facetsRes, savedRes] = await Promise.all([
    api('/api/notices/facets').catch(() => null), api('/api/saved-searches').catch(() => []), loadAlerts()]);

  // ---- 검색·정렬 ----
  const search = h('input', { class: 'input', type: 'search', placeholder: '공고 이름이나 기관 찾기', value: state.q, 'aria-label': '공고 검색' });
  let timer;
  search.addEventListener('input', () => { clearTimeout(timer); timer = setTimeout(() => { state.q = search.value.trim(); drawChips(); reload(); }, 250); });
  const seg = h('div', { class: 'seg', role: 'group', 'aria-label': '정렬' });
  const drawSeg = () => seg.replaceChildren(...SORTS.map(([v, l]) => h('button', { 'aria-pressed': state.sort === v ? 'true' : 'false', onclick: () => { state.sort = v; drawSeg(); drawChips(); reload(); } }, l)));
  drawSeg();
  root.append(h('div', { class: 'toolbar' }, h('div', { class: 'search' }, icon('search'), search), seg));

  // 필터 줄(칩, 옆으로 밀어 보기)과 결과 줄(관련/전체 · 엑셀 · ⋯). 두 줄 다 높이가 늘 같다:
  // 상태에 따라 생기는 버튼은 칩 줄 끝(옆으로 늘어남)이나 ⋯ 메뉴(문서 흐름 밖)에만 둔다
  const chips = h('div', { class: 'chips scroll filter-chips', role: 'group', 'aria-label': '필터' });
  // 조건 지우기는 밀어 보는 칩 줄 밖 오른쪽에 고정: 칩이 많아도 잘리거나 흐려지지 않게(12-15)
  const resetBtn = h('button', { class: 'chip quiet reset-chip', hidden: true, onclick: () => resetAll() }, icon('rotate-ccw', 'sm'), '조건 지우기');
  const scopeRel = h('span', { class: 'on' }, h('span', { class: 'long' }, '우리 회사 '), '관련 ', h('b', {}, '–'), '건');
  const scopeAll = h('span', {}, '전체 ', h('b', {}, '–'), '건', h('span', { class: 'long' }, ' 보기'));
  const flipScope = () => { state.relevantOnly = !state.relevantOnly; drawChips(); reload(); };
  const scopeSwitch = h('button', { class: 'switch', role: 'switch', 'aria-checked': String(!state.relevantOnly), 'aria-labelledby': 'rel-label', onclick: flipScope });
  const scope = h('div', { class: 'rel-toggle' },
    h('span', { id: 'rel-label', class: 'txt', onclick: flipScope }, scopeRel, h('span', { 'aria-hidden': 'true' }, ' · '), scopeAll), scopeSwitch);
  const excelBtn = h('button', { class: 'btn ghost sm', title: '지금 조건의 공고를 엑셀로(5,000건까지)', 'aria-label': '엑셀로 받기', onclick: e => exportExcel(e.currentTarget) },
    icon('download', 'sm'), h('span', { class: 'lbl' }, '엑셀'));
  const moreBtn = h('button', { class: 'btn ghost sm icon-only', 'aria-label': '더 많은 동작', title: '더 많은 동작', 'aria-haspopup': 'true', 'aria-expanded': 'false', onclick: openMoreMenu },
    icon('ellipsis', 'sm'));
  const meta = h('div', { class: 'list-meta', 'aria-live': 'polite' }, scope, h('div', { class: 'meta-acts' }, excelBtn, moreBtn));
  root.append(h('div', { class: 'filter-row' }, h('div', { class: 'chips-line' }, chips, resetBtn), meta));

  /** 조건을 바꿨는지(기본과 다른지). 조건 지우기 칩·저장 메뉴가 쓴다 */
  const isFiltered = () => JSON.stringify(state) !== defaults;

  function openMoreMenu() {
    const item = (ic, label, onclick, attrs = {}) => h('button', { class: 'menu-item', onclick: () => { close(false); onclick(); }, ...attrs }, icon(ic, 'sm'), label);
    const filtered = isFiltered();
    const savedOn = saved.some(sv => sameAsState(sv.filters));
    const close = popover(moreBtn, h('div', { class: 'menu' },
      item('bookmark', '지금 조건 저장', saveCurrent, !filtered ? { disabled: true, title: '조건을 고르면 저장할 수 있어요' } : savedOn ? { disabled: true, title: '이미 저장한 조건이에요' } : {}),
      item('rotate-ccw', '조건 모두 지우기', resetAll, filtered ? {} : { disabled: true }),
      h('a', { class: 'menu-item', href: 'https://www.s2b.kr', target: '_blank', rel: 'noopener', onclick: () => close(false) },
        icon('external-link', 'sm'), '학교장터 견적 공고 보기', h('small', {}, '자동 수집이 막혀 있어 사이트에서 직접 봐요'))), '더 많은 동작');
  }

  // ---- 저장한 검색: 칩 줄 맨 앞 버튼 하나. 누르면 목록(새 N = 마지막으로 연 뒤 들어온 공고) ----
  let saved = [];
  const sameAsState = f => JSON.stringify(fromSaved(f)) === JSON.stringify(state);
  const savedBtn = h('button', { class: 'chip saved-trigger', 'aria-haspopup': 'true', 'aria-expanded': 'false', onclick: openSavedMenu });
  function drawSaved() {
    const on = saved.find(sv => sameAsState(sv.filters));
    const fresh = saved.reduce((a, sv) => a + (sv.newCount || 0), 0);
    savedBtn.classList.toggle('on', !!on);
    savedBtn.title = on ? '저장한 검색: ' + on.name : '저장한 검색';
    savedBtn.replaceChildren(icon('bookmark', 'sm'), h('span', { class: 'name' }, on ? on.name : '저장한 검색'),
      !on && fresh ? h('span', { class: 'new' }, '새 ' + fresh.toLocaleString('ko-KR')) : '', icon('chevron-down', 'sm'));
  }
  function openSavedMenu() {
    const filtered = isFiltered();
    const savedOn = saved.some(sv => sameAsState(sv.filters));
    const close = popover(savedBtn, h('div', { class: 'menu' },
      saved.length ? saved.map(sv => h('div', { class: 'menu-row' + (sameAsState(sv.filters) ? ' on' : '') },
        h('button', { class: 'menu-item', 'aria-label': sv.newCount ? `${sv.name}, 새 공고 ${sv.newCount}건` : sv.name, onclick: () => { close(false); openSaved(sv); } },
          h('span', { class: 'grow' }, sv.name), sv.newCount ? h('span', { class: 'new' }, '새 ' + sv.newCount.toLocaleString('ko-KR')) : ''),
        h('button', { class: 'menu-del', 'aria-label': `${sv.name} 저장 검색 지우기`, title: '지우기', onclick: () => { close(false); removeSaved(sv); } }, icon('x', 'sm'))))
        : h('p', { class: 'menu-note' }, '저장한 검색이 없어요. 조건을 고른 뒤 저장해 두면 한 번에 열 수 있어요'),
      h('div', { class: 'menu-sep' }),
      h('button', { class: 'menu-item', disabled: !filtered || savedOn, title: !filtered ? '조건을 고르면 저장할 수 있어요' : savedOn ? '이미 저장한 조건이에요' : null,
        onclick: () => { close(false); saveCurrent(); } }, icon('plus', 'sm'), '지금 조건 저장')), '저장한 검색');
  }
  async function openSaved(sv) {
    Object.assign(state, fromSaved(sv.filters));
    search.value = state.q; drawSeg(); drawChips(); reload();
    try {
      const v = await api(`/api/saved-searches/${sv.id}/open`, { method: 'POST' });
      saved = saved.map(x => x.id === v.id ? v : x);
    } catch { /* 새 공고 수만 그대로 남는다 */ }
    drawSaved();
  }
  async function removeSaved(sv) {
    if (!await confirmDialog({ title: `'${sv.name}' 저장 검색을 지울까요?`, body: '공고는 그대로 있고, 칩만 없어져요' })) return;
    try {
      await api('/api/saved-searches/' + sv.id, { method: 'DELETE' });
      saved = saved.filter(x => x.id !== sv.id);
      drawSaved();
      toast('저장 검색을 지웠어요');
    } catch (e) { toast(e.message, 'err'); }
  }
  function saveCurrent() {
    const prev = document.activeElement;
    const input = h('input', { class: 'input', id: 'sv-name', maxlength: 30, placeholder: '예: 강원 코딩 교육', autocomplete: 'off' });
    const err = h('p', { class: 'form-err', role: 'alert' });
    const close = () => { back.remove(); document.removeEventListener('keydown', onKey); prev?.focus?.(); };
    const onKey = e => { if (e.key === 'Escape') close(); };
    const submit = async () => {
      const name = input.value.trim();
      if (!name) { err.textContent = '이름을 적어 주세요'; input.focus(); return; }
      try {
        const v = await api('/api/saved-searches', { method: 'POST', body: { name, filters: filterBody() } });
        saved = [...saved, v];
        drawSaved(); close();
        toast('지금 조건을 저장했어요. 저장한 검색에서 다시 열 수 있어요');
      } catch (e) { err.textContent = e.message; }
    };
    input.addEventListener('keydown', e => { if (e.key === 'Enter') submit(); });
    const back = h('div', { class: 'dialog-back', onclick: e => { if (e.target === back) close(); } },
      h('div', { class: 'dialog', role: 'dialog', 'aria-modal': 'true', 'aria-label': '지금 조건 저장' },
        h('h2', {}, '지금 조건을 저장할까요?'),
        h('p', { class: 'sub' }, '이름을 붙여 두면 다음에 한 번에 열 수 있고, 새로 들어온 공고 수도 알려 드려요'),
        h('div', { class: 'field' }, h('label', { for: 'sv-name' }, '이름(30자 안)'), input), err,
        h('div', { class: 'btns' }, h('button', { class: 'btn lg', onclick: close }, '닫기'), h('button', { class: 'btn lg primary', onclick: submit }, '저장'))));
    document.body.append(back);
    document.addEventListener('keydown', onKey);
    input.focus();
  }

  async function exportExcel(btn) {
    btn.disabled = true;
    try {
      const headers = await download('/api/export/notices.xlsx' + qs({ ...filterBody(), hideLinkedPrespec: String(state.hideLinkedPrespec), collapseDuplicates: String(state.collapseDuplicates), relevantOnly: String(state.relevantOnly) }), '공고목록.xlsx');
      const all = Number(headers.get('X-Total-Count')), got = Number(headers.get('X-Exported-Count'));
      toast(all > got ? `${all.toLocaleString('ko-KR')}건 중 앞의 ${got.toLocaleString('ko-KR')}건만 담았어요. 조건을 좁혀 주세요` : `엑셀 파일로 ${got.toLocaleString('ko-KR')}건을 받았어요`);
    } catch (e) { toast(e.message, 'err'); }
    btn.disabled = false;
  }

  const list = h('div', { class: 'list', role: 'list' });
  const moreWrap = h('div', { class: 'more-wrap' });
  root.append(list, moreWrap);

  const inList = (arr, v) => { const i = arr.indexOf(v); i >= 0 ? arr.splice(i, 1) : arr.push(v); };
  const resetAll = () => { Object.assign(state, JSON.parse(defaults)); search.value = ''; drawSeg(); drawChips(); reload(); };

  function quick(label, on, flip) {
    return h('button', { class: 'chip', 'aria-pressed': on ? 'true' : 'false', onclick: () => { flip(); drawChips(); reload(); } }, label);
  }

  /** 더 보기에서 고른 조건: 눌러서 빼는 칩 */
  function activeChips() {
    const out = [];
    const add = (label, remove) => out.push(h('button', { class: 'chip active', 'aria-label': label + ' 조건 빼기', onclick: () => { remove(); drawChips(); reload(); } }, label, icon('x', 'sm x')));
    const srcLabel = v => facets.sources.find(s => s.value === v)?.label || v;
    state.tag.filter(t => !QUICK_TAGS.includes(t)).forEach(t => add(t, () => inList(state.tag, t)));
    state.category.forEach(c => add('분야: ' + c, () => inList(state.category, c)));
    state.source.forEach(v => add('출처: ' + srcLabel(v), () => inList(state.source, v)));
    if (state.deadlineFrom || state.deadlineTo) {
      add(state.deadlineFrom && state.deadlineFrom === state.deadlineTo ? `마감 ${fmtYmd(state.deadlineFrom)}`
        : `마감 ${state.deadlineFrom ? fmtYmd(state.deadlineFrom) : ''}~${state.deadlineTo ? fmtYmd(state.deadlineTo) : ''}`, () => { state.deadlineFrom = ''; state.deadlineTo = ''; });
    }
    if (state.hasDeal) add('영업 중인 것만', () => { state.hasDeal = false; });
    if (state.showClosed) add('마감 지난 공고 포함', () => { state.showClosed = false; });
    if (state.includeExcluded) add('제외된 공고 포함', () => { state.includeExcluded = false; });
    if (state.includeCanceled) add('취소된 공고 포함', () => { state.includeCanceled = false; });
    if (!state.hideLinkedPrespec) add('본공고 나온 사전규격도 보기', () => { state.hideLinkedPrespec = true; });
    if (!state.collapseDuplicates) add('같은 공고 따로 보기', () => { state.collapseDuplicates = true; });
    return out;
  }

  /** reveal: 더 보기에서 막 고른 조건 칩이 보이게 칩 줄을 끝으로 민다 */
  function drawChips(reveal = false) {
    const extra = activeChips();
    const keepX = chips.scrollLeft;
    drawSaved();
    chips.replaceChildren(
      savedBtn,
      ...QUICK_TAGS.map(t => quick(t, state.tag.includes(t), () => inList(state.tag, t))),
      quick('마감 임박', state.soon, () => { state.soon = !state.soon; }),
      quick('내 담당', state.mine, () => { state.mine = !state.mine; }),
      aiOn || state.aiPick ? quick('AI 추천', state.aiPick, () => { state.aiPick = !state.aiPick; }) : '',
      // 고른 조건 수를 버튼에도: 칩 줄이 넘쳐 뒤 칩이 가려져도 조건이 걸려 있는 걸 알 수 있게
      h('button', { class: 'chip ghost', onclick: openFilters, 'aria-label': extra.length ? `필터 더 보기, 고른 조건 ${extra.length}개` : null },
        icon('sliders-horizontal', 'sm'), '필터 더 보기', extra.length ? h('span', { class: 'count-badge' }, extra.length) : ''),
      ...extra);
    resetBtn.hidden = !isFiltered();
    chips.scrollLeft = reveal ? chips.scrollWidth : keepX;
    edgeFade();
  }
  /** 칩 줄이 옆으로 넘치면 오른쪽(왼쪽) 끝을 흐리게: 더 있다는 표시 */
  function edgeFade() {
    const more = chips.scrollWidth - chips.clientWidth;
    chips.classList.toggle('fade-r', more > 1 && chips.scrollLeft < more - 1);
    chips.classList.toggle('fade-l', chips.scrollLeft > 1);
  }
  chips.addEventListener('scroll', edgeFade, { passive: true });
  window.addEventListener('resize', edgeFade);
  disposers.push(() => window.removeEventListener('resize', edgeFade));

  function openFilters() {
    const pick = (arr, v) => e => { inList(arr, v); e.currentTarget.setAttribute('aria-pressed', arr.includes(v) ? 'true' : 'false'); };
    const group = (title, items) => h('div', { class: 'section' }, h('div', { class: 'section-title' }, title), h('div', { class: 'chips' }, items));
    const sw = (label, hint, key) => {
      const b = h('button', { class: 'switch', role: 'switch', 'aria-checked': String(state[key]), 'aria-label': label,
        onclick: e => { state[key] = e.currentTarget.getAttribute('aria-checked') !== 'true'; e.currentTarget.setAttribute('aria-checked', String(state[key])); } });
      return h('div', { class: 'section', style: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' } },
        h('div', {}, h('div', { style: { fontWeight: 600 } }, label), h('div', { class: 'sub', style: { fontSize: '13px' } }, hint)), b);
    };
    const from = h('input', { class: 'input', type: 'date', id: 'df', value: state.deadlineFrom });
    const to = h('input', { class: 'input', type: 'date', id: 'dt', value: state.deadlineTo });
    const p = openPanel('필터 더 보기', h('div', { style: { display: 'contents' } },
      group('분야', facets.categories.map(c => h('button', { class: 'chip', 'aria-pressed': String(state.category.includes(c)), onclick: pick(state.category, c) }, c))),
      group('표시 (고른 것을 모두 가진 공고)', facets.tags.map(t => h('button', { class: 'chip', 'aria-pressed': String(state.tag.includes(t)), onclick: pick(state.tag, t) }, t))),
      group('출처', facets.sources.map(s => h('button', { class: 'chip', 'aria-pressed': String(state.source.includes(s.value)), onclick: pick(state.source, s.value) }, s.label))),
      h('div', { class: 'section' }, h('div', { class: 'section-title' }, '마감 기간'),
        h('div', { class: 'form-row' }, h('div', { class: 'field' }, h('label', { for: 'df' }, '부터'), from), h('div', { class: 'field' }, h('label', { for: 'dt' }, '까지'), to))),
      sw('영업 중인 것만', '관심·검토·제출 등 딜이 있는 공고', 'hasDeal'),
      sw('마감 지난 공고 포함', '기본은 마감 전 공고만 보여요', 'showClosed'),
      sw('제외된 공고 포함', '전체 공고 보기일 때 제외 키워드에 걸린 공고도 보여요', 'includeExcluded'),
      sw('취소된 공고 보기', '발주처가 취소한 공고도 같이 보여요', 'includeCanceled'),
      sw('본공고 나온 사전규격 숨기기', '사전규격이 본공고로 올라왔으면 본공고만 보여요', 'hideLinkedPrespec'),
      sw('같은 공고 한 줄로 보기', '여러 곳에 함께 올라온 같은 공고는 한 줄만 보여요', 'collapseDuplicates'),
      h('button', { class: 'btn primary lg block', onclick: () => {
        state.deadlineFrom = from.value; state.deadlineTo = to.value;
        p.close(); drawChips(true); reload();
      } }, '이대로 보기')), () => drawChips());
  }

  function row(n) {
    const dd = dday(n.deadlineAt);
    const { shown, more } = topTags(n.tags);
    const open = () => openNotice(n.id);
    const onlyInterest = n.deal && n.deal.status === 'INTEREST';
    const heart = h('button', {
      class: 'btn ghost sm icon-only heart' + (n.deal ? ' on' : ''),
      'aria-label': onlyInterest ? '관심 해제' : n.deal ? '영업 중, 자세히 보기' : '관심 등록',
      title: onlyInterest ? '관심 해제' : n.deal ? '영업 중' : '관심 등록',
      onclick: async e => {
        e.stopPropagation();
        if (onlyInterest) {
          heart.disabled = true;
          try {
            await api(`/api/notices/${n.id}/deal`, { method: 'DELETE' });
            n.deal = null;
            const now = row(n);
            el.replaceWith(now);
            toast('관심을 해제했어요', '', { label: '되돌리기', run: async () => {
              try {
                const d = await api(`/api/notices/${n.id}/deal`, { method: 'POST' });
                n.deal = { id: d.id, status: d.status, statusLabel: d.statusLabel, assigneeName: d.assignee?.name };
                now.replaceWith(row(n));
              } catch (err) { toast(err.message, 'err'); }
            } });
          } catch (err) { toast(err.message, 'err'); heart.disabled = false; }
          return;
        }
        if (n.deal) { open(); return; }
        heart.disabled = true;
        try {
          const d = await api(`/api/notices/${n.id}/deal`, { method: 'POST' });
          n.deal = { id: d.id, status: d.status, statusLabel: d.statusLabel, assigneeName: d.assignee?.name };
          el.replaceWith(row(n));
          toast('관심 공고에 담았어요');
        } catch (err) { toast(err.message, 'err'); heart.disabled = false; }
      },
    }, icon('heart', 'sm'));
    const el = h('div', { class: 'row', role: 'listitem', tabindex: '0', onclick: open, onkeydown: e => { if (e.key === 'Enter') open(); } },
      deadlineCheck(n) && n.deadlineAt
        ? h('span', { class: 'dday check ' + dd.tone, title: '그림에서 읽은 마감일이에요. 원문에서 확인해 주세요' }, dd.label, h('small', {}, '확인'))
        : h('span', { class: 'dday ' + dd.tone }, dd.label),
      h('div', { class: 'main-col' },
        h('div', { class: 'title' }, n.title),
        h('div', { class: 'sub-line' },
          n.organization
            ? h('button', { class: 'org-link', type: 'button', title: n.organization + ' (기관 페이지 열기)',
              onclick: e => { e.stopPropagation(); window.openOrg(n.organization); }, onkeydown: e => e.stopPropagation() }, shortOrg(n.organization))
            : h('span', {}, '기관 정보 없음'),
          n.categories.length ? [h('span', { class: 'dot', 'aria-hidden': 'true' }, '·'), h('span', {}, n.categories.join(', '))] : '',
          aiTag(n), shown.map(tagEl), more ? h('span', { class: 'tag' }, '+' + more) : '',
          n.excluded ? h('span', { class: 'tag red' }, '제외') : '',
          n.deal ? h('span', { class: 'status-pill st-' + n.deal.status }, n.deal.statusLabel + (n.deal.assigneeName ? ' · ' + n.deal.assigneeName : '')) : '')),
      h('div', { class: 'amount' + (n.amount ? '' : ' none') }, money(n.amount)),
      h('div', { class: 'due' + (dd.tone === 'closed' ? ' closed' : '') }, fmtDeadline(n.deadlineAt)),
      h('div', { class: 'actions' }, heart,
        n.detailUrl ? h('a', { class: 'btn ghost sm icon-only', href: n.detailUrl, target: '_blank', rel: 'noopener noreferrer', 'aria-label': '원문 열기', title: '원문 열기', onclick: e => e.stopPropagation() }, icon('external-link', 'sm')) : ''));
    return el;
  }

  function params(p) {
    let to = state.deadlineTo;
    if (state.soon) { const week = kstDay(7); to = to && to < week ? to : week; }
    return qs({ q: state.q, sort: state.sort, openOnly: !state.showClosed, mine: state.mine, hasDeal: state.hasDeal,
      includeExcluded: state.includeExcluded, includeCanceled: state.includeCanceled, tag: state.tag, category: state.category, source: state.source,
      deadlineFrom: state.deadlineFrom, deadlineTo: to, hideLinkedPrespec: String(state.hideLinkedPrespec), collapseDuplicates: String(state.collapseDuplicates),
      relevantOnly: String(state.relevantOnly), aiPick: state.aiPick, page: p, size: PAGE });
  }

  /** 결과 수 옆 스위치: "우리 회사 관련 N건 · 전체 M건 보기". 켜면 전체 공고. 틀은 그대로 두고 숫자·켜짐만 바꾼다 */
  function drawScope(res) {
    const fmt = n => n.toLocaleString('ko-KR');
    if (res) { scopeRel.querySelector('b').textContent = fmt(res.relevantTotal); scopeAll.querySelector('b').textContent = fmt(res.allTotal); }
    scopeRel.classList.toggle('on', state.relevantOnly);
    scopeAll.classList.toggle('on', !state.relevantOnly);
    scopeSwitch.setAttribute('aria-checked', String(!state.relevantOnly));
    scopeSwitch.title = state.relevantOnly ? '분야와 상관없는 공고까지 모두 봐요' : '우리 회사 관련 공고만 봐요';
  }

  const listHead = () => h('div', { class: 'list-head', 'aria-hidden': 'true' }, h('span', {}, '남은 날'), h('span', {}, '공고'), h('span', { class: 'amount' }, '금액', h('span', { class: 'and-due' }, ' · 마감')), h('span', { class: 'due' }, '마감'), h('span', {}));

  async function reload(restore = null) {
    const my = ++loadSeq;
    page = 0;
    empty?.dispose(); empty = null;
    list.style.display = '';
    list.setAttribute('aria-busy', 'true');
    list.replaceChildren(...Array.from({ length: 6 }, () => h('div', { class: 'skeleton' })));
    drawScope(null);
    meta.classList.add('busy');
    moreWrap.replaceChildren();
    try {
      const res = await api('/api/notices' + params(0));
      if (my !== loadSeq) return;
      total = res.total;
      const filtered = isFiltered();
      drawScope(res);
      meta.classList.remove('busy');
      excelBtn.disabled = !total;
      list.removeAttribute('aria-busy');
      if (!res.items.length && state.relevantOnly && res.allTotal) {
        // 관련 공고만 보는데 0건: 전체에는 있으니 바로 넘어갈 수 있게
        list.style.display = 'none';
        empty = emptyState(filtered ? '조건에 맞는 우리 회사 관련 공고가 없어요' : '지금 열린 우리 회사 관련 공고가 없어요',
          `전체 공고에는 ${res.allTotal.toLocaleString('ko-KR')}건 있어요`,
          h('button', { class: 'btn weak', onclick: () => { state.relevantOnly = false; drawChips(); reload(); } }, '전체 공고 보기'));
        moreWrap.replaceChildren(h('div', { class: 'card', style: { width: '100%' } }, empty.el));
        return;
      }
      if (!res.items.length) {
        list.style.display = 'none';
        empty = emptyState(filtered ? '조건에 맞는 공고가 없어요' : '아직 모은 공고가 없어요',
          filtered ? '조건을 줄이거나 검색어를 바꿔 보세요' : '수집이 돌면 여기에 공고가 쌓여요. 수집 현황에서 상태를 볼 수 있어요',
          filtered ? h('button', { class: 'btn weak', onclick: resetAll }, '조건 모두 지우기') : h('a', { class: 'btn weak', href: '#/collect' }, '수집 현황 보기'));
        moreWrap.replaceChildren(h('div', { class: 'card', style: { width: '100%' } }, empty.el));
        return;
      }
      list.replaceChildren(listHead(), ...res.items.map(row));
      // 자세히에서 돌아왔으면 그때 보던 만큼 더 불러오고 스크롤도 그 자리로
      while (restore && list.querySelectorAll('.row').length < Math.min(restore.shown, total) && page < 30) {
        const more = await api('/api/notices' + params(page + 1));
        if (my !== loadSeq) return;
        page++;
        if (!more.items.length) break;
        list.append(...more.items.map(row));
      }
      drawMore();
      if (restore) requestAnimationFrame(() => window.scrollTo(0, restore.scrollY));
    } catch (e) {
      if (my !== loadSeq) return;
      list.removeAttribute('aria-busy');
      meta.classList.remove('busy');
      list.replaceChildren(h('div', { class: 'empty', style: { padding: '28px 20px' } },
        h('h3', {}, '공고를 불러오지 못했어요'), h('p', {}, e.message), h('button', { class: 'btn', onclick: () => reload() }, icon('refresh-cw', 'sm'), '다시 불러오기')));
    }
  }

  function drawMore() {
    const shown = list.querySelectorAll('.row').length;
    moreWrap.replaceChildren(shown < total ? h('button', { class: 'btn', onclick: loadMore }, `더 보기 (${shown.toLocaleString('ko-KR')} / ${total.toLocaleString('ko-KR')}건)`) : '');
  }

  async function loadMore(e) {
    const btn = e.currentTarget;
    btn.disabled = true;
    const my = loadSeq;
    try {
      const res = await api('/api/notices' + params(page + 1));
      if (my !== loadSeq) return;
      page++;
      list.append(...res.items.map(row));
      drawMore();
    } catch (err) { toast(err.message, 'err'); btn.disabled = false; }
  }

  async function loadKpis() {
    try {
      const t = await api('/api/stats/today');
      const set = (id, v, unit) => { const el = root.querySelector('#' + id); if (el) el.replaceChildren(v, unit ? h('small', {}, unit) : ''); };
      set('k-due', t.dueSoon.toLocaleString('ko-KR'), '건');
      set('k-new', t.newSince.toLocaleString('ko-KR'), '건');
      set('k-active', t.activeDeals.toLocaleString('ko-KR'), '건');
      set('k-rate', pct(t.winRate));
    } catch { /* 요약은 없어도 목록은 쓸 수 있다 */ }
  }

  if (facetsRes) facets = facetsRes;   // 못 받으면 더 보기 칩만 줄어든다
  saved = savedRes || [];
  drawChips();
  if (aiOn === null) api('/api/ai/status').then(st => { aiOn = st.enabled; if (aiOn) drawChips(); }).catch(() => { aiOn = false; });
  let restore = null;
  try { restore = ctx.prev === 'notice' ? JSON.parse(sessionStorage.getItem(VIEW_KEY) || 'null') : null; } catch { restore = null; }
  if (restore) root.dataset.keepScroll = '1';
  reload(restore);
  loadKpis();

  return () => {
    // 자세히로 갔다 돌아올 때 쓰려고 지금 본 줄 수·스크롤 자리를 남긴다(조건은 위 state 에 남아 있음)
    try { sessionStorage.setItem(VIEW_KEY, JSON.stringify({ shown: list.querySelectorAll('.row').length, scrollY: window.scrollY })); } catch { /* 저장 못 하면 처음부터 */ }
    clearTimeout(timer); empty?.dispose(); disposers.forEach(d => d()); document.querySelectorAll('.popover').forEach(x => x.closeMe?.()); document.querySelectorAll('.panel, .scrim').forEach(x => x.remove()); };
}
