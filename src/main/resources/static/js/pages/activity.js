// 활동 기록(관리자): 누가·언제·무엇을. 사람·종류·기간·검색어로 거르고 최신 순으로 50개씩.
import { api, qs } from '../api.js';
import { h, icon, toast, pageHead } from '../ui.js';
import { emptyState } from '../three/scenes.js';

const PAGE = 50;
const filter = { userId: '', action: '', from: '', to: '', q: '' };

const when = iso => {
  const p = Object.fromEntries(new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', month: 'numeric', day: 'numeric', weekday: 'short', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' })
    .formatToParts(new Date(iso)).map(x => [x.type, x.value]));
  return `${p.month}월 ${p.day}일(${p.weekday}) ${p.hour}:${p.minute}`;
};

export async function render(root) {
  let page = 0;
  let total = 0;
  let seq = 0;
  let empty = null;

  root.append(pageHead('활동 기록', '로그인, 영업 단계·메모, 키워드, 계정, 지금 수집, 엑셀 내보내기, 화면 오류를 남겨요. 비밀번호는 남기지 않아요', ));

  const userSel = h('select', { class: 'select', id: 'a-user' }, h('option', { value: '' }, '모든 사람'));
  const actSel = h('select', { class: 'select', id: 'a-act' }, h('option', { value: '' }, '모든 종류'));
  const from = h('input', { class: 'input', type: 'date', id: 'a-from', value: filter.from });
  const to = h('input', { class: 'input', type: 'date', id: 'a-to', value: filter.to });
  const q = h('input', { class: 'input', type: 'search', id: 'a-q', placeholder: '공고 이름, 키워드, 아이디', value: filter.q });
  const field = (id, label, el) => h('div', { class: 'field' }, h('label', { for: id }, label), el);
  root.append(h('section', { class: 'card' }, h('div', { class: 'audit-filters' },
    field('a-user', '사람', userSel), field('a-act', '종류', actSel), field('a-from', '부터', from), field('a-to', '까지', to), field('a-q', '찾기', q))));

  const meta = h('div', { class: 'list-meta', 'aria-live': 'polite' });
  const tbody = h('tbody', {});
  const tableCard = h('section', { class: 'card' }, h('div', { class: 'table-wrap' }, h('table', { class: 'table audit-table' },
    h('thead', {}, h('tr', {}, h('th', {}, '때'), h('th', {}, '사람'), h('th', {}, '한 일'), h('th', {}, '대상·내용'))), tbody)));
  const moreWrap = h('div', { class: 'more-wrap' });
  const emptyWrap = h('div', {});
  root.append(meta, tableCard, emptyWrap, moreWrap);

  const row = e => h('tr', { class: 'audit-row' },
    h('td', { class: 'when num' }, when(e.at)),
    h('td', { class: 'who' }, e.displayName || e.username || '알 수 없음'),
    h('td', { class: 'what' }, h('span', { class: 'tag' + (['LOGIN_FAILED', 'CLIENT_ERROR'].includes(e.action) ? ' red' : '') }, e.actionLabel)),
    h('td', { class: 'target-cell' }, e.target || '', e.detail ? h('div', { class: 'detail' }, e.detail) : ''));

  async function load(append = false) {
    const my = ++seq;
    if (!append) page = 0;
    Object.assign(filter, { userId: userSel.value, action: actSel.value, from: from.value, to: to.value, q: q.value.trim() });
    try {
      const res = await api('/api/audit' + qs({ ...filter, page, size: PAGE }));
      if (my !== seq) return;
      total = res.total;
      empty?.dispose(); empty = null; emptyWrap.replaceChildren();
      if (!append) tbody.replaceChildren();
      tbody.append(...res.items.map(row));
      const filtered = Object.values(filter).some(Boolean);
      meta.replaceChildren(h('strong', { style: { color: 'var(--text)' } }, `기록 ${total.toLocaleString('ko-KR')}건`),
        filtered ? h('button', { class: 'btn ghost sm', onclick: () => { userSel.value = ''; actSel.value = ''; from.value = ''; to.value = ''; q.value = ''; load(); } }, icon('rotate-ccw', 'sm'), '조건 모두 지우기') : '');
      tableCard.style.display = total ? '' : 'none';
      if (!total) {
        empty = emptyState(filtered ? '조건에 맞는 기록이 없어요' : '아직 남은 기록이 없어요', filtered ? '기간을 넓히거나 다른 사람·종류를 골라 보세요' : '로그인하거나 영업 단계를 옮기면 여기에 쌓여요');
        emptyWrap.replaceChildren(h('div', { class: 'card' }, empty.el));
      }
      const shown = tbody.children.length;
      moreWrap.replaceChildren(shown < total ? h('button', { class: 'btn', onclick: () => { page++; load(true); } }, `더 보기 (${shown.toLocaleString('ko-KR')} / ${total.toLocaleString('ko-KR')}건)`) : '');
    } catch (e) { toast(e.message, 'err'); }
  }

  let timer;
  [userSel, actSel, from, to].forEach(el => el.addEventListener('change', () => load()));
  q.addEventListener('input', () => { clearTimeout(timer); timer = setTimeout(() => load(), 300); });

  try {
    const [users, actions] = await Promise.all([api('/api/users'), api('/api/audit/actions')]);
    users.forEach(u => userSel.append(h('option', { value: u.id, selected: String(u.id) === filter.userId }, u.displayName + (u.active ? '' : ' (꺼짐)'))));
    actions.forEach(a => actSel.append(h('option', { value: a.value, selected: a.value === filter.action }, a.label)));
  } catch { /* 거르기 목록만 비어 있다 */ }
  await load();
  return () => { clearTimeout(timer); empty?.dispose(); };
}
