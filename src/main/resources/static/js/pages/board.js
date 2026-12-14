// 파이프라인: 단계별 칸. 넓은 화면은 끌어 옮기기, 좁은 화면은 단계 탭 + 옮기기 선택.
import { api, qs } from '../api.js';
import { h, icon, dday, money, initials, toast, pageHead, compactEmpty, shortOrg } from '../ui.js';
import { download } from '../download.js';
import { openNotice, moveDeal, LABEL } from './detail.js';
import { flyCard } from '../fx.js';

const view = { mine: false, active: 'INTEREST' };
const ORDER = ['INTEREST', 'REVIEW', 'SUBMITTED', 'WON', 'LOST', 'DROPPED'];

export async function render(root, ctx) {
  const mineBtn = h('button', { class: 'chip', 'aria-pressed': String(view.mine), onclick: () => { view.mine = !view.mine; mineBtn.setAttribute('aria-pressed', String(view.mine)); load(); } }, '내 담당만');
  // 좁은 화면(단계 탭)에서는 끌어 옮기기가 없어 설명을 바꾼다
  const desc = h('span', {}, h('span', { class: 'only-wide' }, '카드를 끌어 단계를 옮겨요. '), h('span', { class: 'only-narrow' }, '카드 아래 고르기로 단계를 옮겨요. '),
    '수주·탈락은 제출한 뒤에 고를 수 있어요');
  root.append(pageHead('파이프라인', desc,
    mineBtn,
      h('button', { class: 'btn sm', title: '파이프라인을 엑셀로(5,000건까지)', onclick: async e => {
        const btn = e.currentTarget; btn.disabled = true;
        try { await download('/api/export/pipeline.xlsx' + qs({ mine: view.mine }), '파이프라인.xlsx'); toast('엑셀 파일을 받았어요'); } catch (err) { toast(err.message, 'err'); }
        btn.disabled = false;
      } }, icon('download', 'sm'), '엑셀')));
  const tabs = h('div', { class: 'board-tabs chips scroll', role: 'tablist', 'aria-label': '단계' });
  const board = h('div', { class: 'board' });
  const emptyWrap = h('div', {});
  root.append(tabs, board, emptyWrap);

  let cols = [];

  function card(c) {
    const dd = dday(c.deadlineAt);
    const sel = h('select', { class: 'select', 'aria-label': '단계 옮기기', onclick: e => e.stopPropagation(),
      onchange: async e => { const to = e.target.value; if (to !== c.status && await moveDeal(c.dealId, to)) moved(c.dealId, to); else e.target.value = c.status; } },
      ORDER.map(s => h('option', { value: s, selected: s === c.status, disabled: (s === 'WON' || s === 'LOST') && !['SUBMITTED', 'WON', 'LOST'].includes(c.status) }, LABEL[s])));
    const el = h('article', { class: 'bcard', draggable: 'true', tabindex: '0', 'aria-label': c.title, 'data-deal': c.dealId,
      onclick: () => openNotice(c.noticeId), onkeydown: e => { if (e.key === 'Enter') openNotice(c.noticeId); },
      ondragstart: e => { e.dataTransfer.setData('text/plain', JSON.stringify({ id: c.dealId, from: c.status })); e.dataTransfer.effectAllowed = 'move'; el.classList.add('dragging'); },
      ondragend: () => el.classList.remove('dragging') },
      h('div', { class: 'meta' }, h('span', { class: 'dday ' + dd.tone, style: { minWidth: '0', height: '22px', fontSize: '12px' } }, dd.label), c.bidAmount ? h('span', { class: 'num' }, money(c.bidAmount)) : ''),
      h('div', { class: 'title' }, c.title),
      h('div', { class: 'meta' }, h('span', { title: c.organization || '' }, shortOrg(c.organization) || '')),
      h('div', { class: 'meta', style: { justifyContent: 'space-between' } },
        h('span', { style: { display: 'inline-flex', gap: '6px', alignItems: 'center' } }, h('span', { class: 'avatar', style: { width: '22px', height: '22px', fontSize: '11px' } }, initials(c.assigneeName)), c.assigneeName || '담당 없음'),
        h('span', { class: 'move' }, sel)));
    return el;
  }

  function column(col) {
    const el = h('section', { class: 'col' + (col.status === view.active ? ' active' : ''), 'aria-label': col.label, 'data-status': col.status,
      ondragover: e => { e.preventDefault(); el.classList.add('drop'); },
      ondragleave: () => el.classList.remove('drop'),
      ondrop: async e => {
        e.preventDefault();
        el.classList.remove('drop');
        let data;
        try { data = JSON.parse(e.dataTransfer.getData('text/plain')); } catch { return; }
        if (data.from === col.status) return;
        if (await moveDeal(data.id, col.status)) moved(data.id, col.status);
      } },
      h('div', { class: 'col-head' }, h('span', { class: 'status-pill st-' + col.status }, col.label), h('span', { class: 'count num' }, col.count),
        col.count > col.cards.length ? h('span', { class: 'muted', style: { fontSize: '12px', fontWeight: 500 } }, `최근 ${col.cards.length}개`) : ''),
      col.cards.length ? col.cards.map(card) : h('div', { class: 'col-empty' }, h('span', { class: 'only-wide' }, '여기로 끌어 놓을 수 있어요'), h('span', { class: 'only-narrow' }, '이 단계에 있는 공고가 없어요')));
    return el;
  }

  function drawTabs() {
    tabs.replaceChildren(...cols.map(c => h('button', { class: 'chip', role: 'tab', 'data-status': c.status, 'aria-selected': String(c.status === view.active), 'aria-pressed': String(c.status === view.active),
      onclick: () => { view.active = c.status; drawTabs(); board.querySelectorAll('.col').forEach((el, i) => el.classList.toggle('active', cols[i].status === view.active)); } },
      `${c.label} ${c.count}`)));
  }

  /** 옮긴 뒤: 카드가 새 칸으로 날아가고(탈락은 떨어지고) 나서 다시 그린다 */
  async function moved(dealId, to) {
    const el = board.querySelector(`.bcard[data-deal="${dealId}"]`);
    let target = board.querySelector(`.col[data-status="${to}"]`);
    if (!target || !target.offsetParent) target = tabs.querySelector(`[data-status="${to}"]`);   // 좁은 화면: 칸이 숨어 있으면 단계 탭으로
    await flyCard(el, target, { label: LABEL[to], status: to, fall: to === 'LOST' });
    await load();
  }

  async function load() {
    try {
      cols = await api('/api/board' + qs({ mine: view.mine }));
    } catch (e) {
      board.replaceChildren(h('p', { class: 'sub' }, e.message));
      return;
    }
    const totalDeals = cols.reduce((a, c) => a + c.count, 0);
    if (!totalDeals) {
      board.replaceChildren(); tabs.replaceChildren();
      emptyWrap.replaceChildren(compactEmpty((view.mine ? '내가 맡은 영업이 아직 없어요.' : '아직 영업 중인 공고가 없어요.') + ' 공고 목록에서 하트를 누르면 여기 관심 칸에 올라와요',
        h('a', { class: 'btn primary', href: '#/notices' }, icon('search', 'sm'), '공고 보러 가기')));
      return;
    }
    emptyWrap.replaceChildren();
    drawTabs();
    board.replaceChildren(...cols.map(column));
  }

  await load();
  return () => { document.querySelectorAll('.panel, .scrim').forEach(x => x.remove()); };
}
