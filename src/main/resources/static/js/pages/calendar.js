// 일정 달력: 영업 중(관심·검토중·제출)인 공고의 마감·현장설명회·참가자격 등록·우리 마감.
// 넓은 화면은 달력 한 장, 좁은 화면(600px 아래)은 날짜별 목록. 누르면 공고 자세히 옆 판.
import { api, qs } from '../api.js';
import { h, icon, toast, openPanel, pageHead, compactEmpty } from '../ui.js';
import { deadlineStrip } from '../three/more.js';
import { reducedMotion } from '../three/stage.js';
import { openNotice } from './detail.js';
import { download } from '../download.js';

const KST = 'Asia/Seoul';
const DOW = ['일', '월', '화', '수', '목', '금', '토'];
const LEGEND = [['DEADLINE', '공고 마감', 'var(--red)'], ['SITE_VISIT', '현장설명회', 'var(--purple)'],
  ['QUALIFY', '참가자격 등록·PQ', 'var(--orange)'], ['DUE', '우리 마감', 'var(--primary)']];
const SHOW_IN_CELL = 3;

const todayYmd = () => new Intl.DateTimeFormat('en-CA', { timeZone: KST }).format(new Date());
// 고른 달·보기 설정은 화면을 옮겼다 와도 남게
const view = { month: todayYmd().slice(0, 7), mine: false, all: false, showPast: false };

const ymd = d => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
const parseYmd = s => { const [y, m, d] = s.split('-').map(Number); return new Date(y, m - 1, d); };
const addDays = (d, n) => new Date(d.getFullYear(), d.getMonth(), d.getDate() + n);
const time = iso => new Intl.DateTimeFormat('ko-KR', { timeZone: KST, hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }).format(new Date(iso));
const dayLabel = s => { const d = parseYmd(s); return `${d.getMonth() + 1}월 ${d.getDate()}일 (${DOW[d.getDay()]})`; };

export async function render(root, ctx) {
  const narrow = window.matchMedia('(max-width: 599px)');
  let data = null;
  let loadSeq = 0;
  let flip = 0;        // 달 넘김 방향(+1 다음 달, -1 지난달)
  let strip = null;
  let stripSeq = 0;

  const title = h('div', { class: 'cal-title', 'aria-live': 'polite' });
  const prev = h('button', { class: 'btn ghost icon-only', 'aria-label': '지난달', onclick: () => shift(-1) }, icon('chevron-left'));
  const next = h('button', { class: 'btn ghost icon-only', 'aria-label': '다음 달', onclick: () => shift(1) }, icon('chevron-right'));
  const todayBtn = h('button', { class: 'btn sm', onclick: () => { view.month = todayYmd().slice(0, 7); load(); } }, '오늘');
  const chip = (label, key) => {
    const b = h('button', { class: 'chip', 'aria-pressed': String(view[key]), onclick: () => { view[key] = !view[key]; b.setAttribute('aria-pressed', String(view[key])); load(loadStrip()); } }, label);
    return b;
  };
  const icsBtn = h('button', { class: 'btn sm', title: '내가 맡은 영업 일정을 구글·아웃룩 달력에 넣을 수 있어요', onclick: getIcs }, icon('download', 'sm'), '내 일정 .ics');

  root.append(
    pageHead('일정', '영업 중인 공고의 마감·현장설명회·참가 등록과 우리 마감을 한눈에 봐요', icsBtn),
    h('div', { class: 'cal-bar' },
      h('div', { class: 'cal-nav' }, prev, title, next, todayBtn),
      h('div', { class: 'chips' }, chip('내 담당만', 'mine'), chip('관련 공고 마감도 보기', 'all'))),
    h('div', { class: 'cal-legend', 'aria-label': '색 설명' },
      LEGEND.map(([, l, c]) => h('span', {}, h('i', { style: { background: c } }), l)),
      h('span', {}, h('i', { style: { background: 'var(--surface)', boxShadow: 'inset 0 0 0 1px #c9ced4' } }), '영업 안 하는 공고 마감')));
  // 3D 띠: 오늘부터 3일 안 마감(달력 칸 안이 아니라 위 띠에)
  const stripStage = h('div', { class: 'stage strip-stage', 'aria-hidden': 'true' });
  const stripDays = h('div', { class: 'strip-days' });
  const stripBand = h('section', { class: 'scene-band strip-band', 'aria-label': '3일 안 마감', hidden: true },
    h('div', { class: 'band-head' }, icon('clock', 'sm'), '3일 안 마감', h('span', { class: 'muted' }, view.mine ? '내 담당' : '영업 중인 공고')),
    stripStage, stripDays);
  const note = h('div', {});
  const body = h('div', { class: 'cal-body' });
  root.append(stripBand, note, body);

  async function loadStrip() {
    const my = ++stripSeq;
    const t0 = parseYmd(todayYmd());
    const keys = [0, 1, 2, 3].map(i => ymd(addDays(t0, i)));
    let res;
    try { res = await api('/api/calendar' + qs({ from: keys[0], to: keys[3], mine: view.mine, all: view.all })); } catch { return; }
    if (my !== stripSeq) return;
    const days = keys.map((k, i) => {
      const own = res.events.filter(e => e.date === k && e.pipeline && (e.type === 'DEADLINE' || e.type === 'DUE')).length;
      return { key: k, count: own + (res.otherDeadlines[k] || 0), label: ['오늘', '내일', '모레', '3일 뒤'][i] };
    });
    // 3일 안 마감이 하나도 없으면 띠를 그리지 않는다(빈 3D 는 자리만 차지)
    strip?.dispose(); strip = null;
    stripBand.hidden = !days.some(d => d.count);
    if (stripBand.hidden) return;
    stripBand.querySelector('.band-head .muted').textContent = view.mine ? '내 담당' : view.all ? '관련 공고' : '영업 중인 공고';
    stripDays.replaceChildren(...days.map(d => {
      const [, m, dd] = d.key.split('-').map(Number);
      return h('div', { class: 'strip-day' + (d.count ? ' on' : '') },
        h('span', { class: 'when' }, d.label, h('small', {}, ` ${m}/${dd}`)),
        h('strong', {}, d.count ? `마감 ${d.count.toLocaleString('ko-KR')}건` : '없어요'));
    }));
    strip = deadlineStrip(stripStage, days);
  }

  async function getIcs() {
    icsBtn.disabled = true;
    try {
      await download('/api/calendar/my.ics', '내-영업-일정.ics');
      toast('파일을 받았어요. 달력 앱에서 가져오기로 열어 주세요');
    } catch (e) { toast(e.message, 'err'); }
    icsBtn.disabled = false;
  }

  function shift(n) {
    const d = parseYmd(view.month + '-01');
    view.month = ymd(new Date(d.getFullYear(), d.getMonth() + n, 1)).slice(0, 7);
    flip = n;
    load();
  }

  /** 달력 한 장에 보일 첫날(일요일)~끝날(토요일) */
  function gridRange() {
    const first = parseYmd(view.month + '-01');
    const start = addDays(first, -first.getDay());
    const last = new Date(first.getFullYear(), first.getMonth() + 1, 0);
    const end = addDays(last, 6 - last.getDay());
    return { first, last, start, end };
  }

  /** strip: 3일 안 마감 띠를 같이 받는 중이면 그 약속. 띠와 달력을 한 번에 바꿔 아래가 두 번 밀리지 않게 */
  async function load(strip) {
    const my = ++loadSeq;
    const { first, start, end } = gridRange();
    title.textContent = `${first.getFullYear()}년 ${first.getMonth() + 1}월`;
    body.setAttribute('aria-busy', 'true');
    try {
      const res = await api('/api/calendar' + qs({ from: ymd(start), to: ymd(end), mine: view.mine, all: view.all }));
      await strip;
      if (my !== loadSeq) return;
      data = res;
      draw();
    } catch (e) {
      if (my !== loadSeq) return;
      body.replaceChildren(h('div', { class: 'card' }, h('h3', {}, '일정을 불러오지 못했어요'), h('p', { class: 'sub', style: { margin: '6px 0 12px' } }, e.message),
        h('button', { class: 'btn', onclick: load }, icon('refresh-cw', 'sm'), '다시 불러오기')));
    } finally {
      if (my === loadSeq) body.removeAttribute('aria-busy');
    }
  }

  const byDay = () => {
    const m = new Map();
    for (const e of data.events) {
      if (!m.has(e.date)) m.set(e.date, []);
      m.get(e.date).push(e);
    }
    return m;
  };
  /** 그날 목록에 안 실린 "영업 안 하는 공고" 수 */
  const hiddenOthers = (day, list) => (data.otherDeadlines[day] || 0) - list.filter(e => !e.pipeline).length;

  const open = e => openNotice(e.noticeId);
  const evLabel = e => `${e.typeLabel}${e.allDay ? '' : ' ' + time(e.at)}: ${e.title}`;

  function evButton(e) {
    return h('button', { class: 'ev ' + (e.pipeline ? e.type : 'other'), title: evLabel(e), 'aria-label': evLabel(e), onclick: () => open(e) },
      e.allDay ? '' : h('span', { class: 'tm' }, time(e.at)), h('span', { class: 't' }, e.title));
  }

  function agendaItem(e) {
    return h('button', { class: 'agenda-item', onclick: () => open(e) },
      h('span', { class: 'what' }, h('span', { class: 'type-pill ' + (e.pipeline ? e.type : 'other') }, e.typeLabel),
        e.organization || '', e.dealStatusLabel ? h('span', { class: 'status-pill st-' + e.dealStatus }, e.dealStatusLabel + (e.assigneeName ? ' · ' + e.assigneeName : '')) : ''),
      h('span', { class: 'tm' }, e.allDay ? '하루 종일' : time(e.at)),
      h('span', { class: 'title' }, e.title),
      e.place ? h('span', { class: 'what', style: { gridColumn: '1 / -1' } }, icon('map-pin', 'sm'), e.place) : '');
  }

  /** 그날 전체(칸에 다 못 넣은 것)를 옆 판으로 */
  function openDay(day, list) {
    const more = hiddenOthers(day, list);
    const p = openPanel(dayLabel(day), h('div', { class: 'day-list' },
      list.map(agendaItem),
      more > 0 ? h('button', { class: 'btn weak', onclick: () => { p.close(); showDayInList(day); } },
        `이 날 마감 공고 ${(data.otherDeadlines[day] || 0).toLocaleString('ko-KR')}건 목록에서 보기`, icon('chevron-right', 'sm')) : ''));
  }

  async function showDayInList(day) {
    const m = await import('./notices.js');
    m.presetFilters({ deadlineFrom: day, deadlineTo: day, sort: 'DEADLINE', showClosed: true });
    location.hash = '#/notices';
  }

  function drawMonth() {
    const { first, start, end } = gridRange();
    const days = byDay();
    const today = todayYmd();
    const cells = [];
    for (let d = start; d <= end; d = addDays(d, 1)) {
      const key = ymd(d);
      const list = days.get(key) || [];
      const extra = list.length - SHOW_IN_CELL + Math.max(0, hiddenOthers(key, list));
      const out = d.getMonth() !== first.getMonth();
      cells.push(h('div', { class: 'cal-cell' + (out ? ' out' : '') + (key === today ? ' today' : '') },
        h('span', { class: 'dnum' }, h('span', { 'aria-hidden': 'true' }, d.getDate()), h('span', { class: 'sr-only' }, dayLabel(key) + (key === today ? ' 오늘' : ''))),
        list.slice(0, SHOW_IN_CELL).map(evButton),
        extra > 0 ? h('button', { class: 'cal-more', 'aria-label': `${dayLabel(key)} 일정 ${extra.toLocaleString('ko-KR')}건 더 보기`, onclick: () => openDay(key, list) },
          `+${extra.toLocaleString('ko-KR')}건`, h('span', { class: 'more-word' }, ' 더 보기')) : ''));
    }
    return h('section', { class: 'cal-grid', 'aria-label': title.textContent + ' 일정' },
      DOW.map((x, i) => h('div', { class: 'cal-dow' + (i === 0 ? ' sun' : ''), 'aria-hidden': 'true' }, x)), cells);
  }

  function drawAgenda() {
    const { first, last } = gridRange();
    const days = byDay();
    const today = todayYmd();
    const keys = [...days.keys()].filter(k => k >= ymd(first) && k <= ymd(last)).sort();
    const past = keys.filter(k => k < today);
    const shown = view.showPast ? keys : keys.filter(k => k >= today);
    if (!shown.length && !past.length) return null;
    return h('div', { class: 'agenda' },
      past.length && !view.showPast ? h('button', { class: 'btn ghost sm', style: { alignSelf: 'flex-start' }, onclick: () => { view.showPast = true; draw(); } }, `지난 날 ${past.length}일 보기`) : '',
      shown.length ? '' : h('p', { class: 'cal-note' }, '이 달에 남은 일정은 없어요'),
      shown.map(k => {
        const list = days.get(k);
        const more = hiddenOthers(k, list);
        const diff = Math.round((parseYmd(k) - parseYmd(today)) / 86400000);
        return h('section', { class: 'agenda-day' + (k < today ? ' past' : '') },
          h('div', { class: 'agenda-head' }, dayLabel(k), diff === 0 ? h('span', { class: 'rel' }, '오늘') : diff === 1 ? h('span', { class: 'rel' }, '내일') : ''),
          list.map(agendaItem),
          more > 0 ? h('button', { class: 'agenda-item', onclick: () => showDayInList(k) },
            h('span', { class: 'what', style: { color: 'var(--primary-text)', fontWeight: 600 } }, `이 날 마감 공고 ${more.toLocaleString('ko-KR')}건 더 → 목록에서 보기`)) : '');
      }));
  }

  function draw() {
    if (!data) return;
    const pipelineCount = data.events.filter(e => e.pipeline).length;
    root.querySelector('.cal-legend').hidden = !pipelineCount && !view.all;
    if (!pipelineCount && !view.all) {
      // 영업 일정이 없으면 빈 달력 대신 한 줄 + 버튼 하나
      note.replaceChildren();
      body.replaceChildren(compactEmpty(view.mine ? '이 달에 내가 맡은 영업 일정이 없어요' : '이 달에 잡힌 영업 일정이 없어요. 공고에 하트를 누르면 마감이 여기에 보여요',
        h('button', { class: 'btn weak', onclick: () => { view.all = true; root.querySelectorAll('.cal-bar .chip')[1]?.setAttribute('aria-pressed', 'true'); load(loadStrip()); } }, '관련 공고 마감 보기')));
      return;
    }
    note.replaceChildren();
    if (narrow.matches) {
      const agenda = drawAgenda();
      body.replaceChildren(agenda || compactEmpty('이 달에는 일정이 없어요'));
      if (agenda) flipIn();
      return;
    }
    body.replaceChildren(drawMonth());
    flipIn();
  }

  /** 달을 넘겼으면 새 달이 책장처럼 살짝 돌아 들어온다(CSS 3D) */
  function flipIn() {
    const el = body.firstElementChild;
    const dir = flip;
    flip = 0;
    if (!dir || !el || reducedMotion() || !el.animate) return;
    el.animate([
      { transform: `perspective(1400px) rotateY(${dir * 14}deg) translateX(${dir * 36}px)`, transformOrigin: dir > 0 ? 'left center' : 'right center', opacity: 0.2 },
      { transform: 'perspective(1400px) rotateY(0deg) translateX(0)', transformOrigin: dir > 0 ? 'left center' : 'right center', opacity: 1 },
    ], { duration: 420, easing: 'cubic-bezier(.2,.8,.2,1)' });
  }

  const onResize = () => draw();
  narrow.addEventListener('change', onResize);
  await load(loadStrip());
  return () => {
    narrow.removeEventListener('change', onResize);
    stripSeq++;
    strip?.dispose();
    document.querySelectorAll('.panel, .scrim').forEach(x => x.remove());
  };
}
