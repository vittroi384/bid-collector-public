// 키워드 관리: 제외 키워드와 분야 키워드. 바꾼 뒤 "다시 적용"으로 이미 모은 공고에도 먹인다.
import { api } from '../api.js';
import { h, icon, toast, confirmDialog, pageHead } from '../ui.js';

export async function render(root) {
  const reapply = h('button', { class: 'btn primary', onclick: async () => {
    reapply.disabled = true;
    reapply.replaceChildren(icon('loader-circle', 'sm'), '적용하고 있어요');
    try {
      const r = await api('/api/keywords/reapply', { method: 'POST' });
      // 결과는 알림으로(띠를 끼워 넣으면 아래 카드가 밀려 내려간다)
      toast(r.changed ? `공고 ${r.changed.toLocaleString('ko-KR')}건의 분류가 바뀌었어요` : '바뀐 공고가 없어요. 이미 지금 키워드대로예요');
    } catch (e) { toast(e.message, 'err'); }
    reapply.disabled = false;
    reapply.replaceChildren(icon('refresh-cw', 'sm'), '다시 적용');
  } }, icon('refresh-cw', 'sm'), '다시 적용');

  root.append(pageHead('키워드', '공고 제목에 들어 있는지로 봐요. 띄어쓰기·대소문자는 무시하고, 제외가 분야보다 먼저예요', reapply));

  const exCard = h('section', { class: 'card' });
  const catCard = h('section', { class: 'card' });
  root.append(h('div', { class: 'grid k2' }, exCard, catCard));

  let rules = [];

  const chip = r => h('span', { class: 'kw' + (r.kind === 'EXCLUDE' ? ' ex' : '') }, r.word,
    h('button', { 'aria-label': `${r.word} 지우기`, title: '지우기', onclick: async () => {
      const ok = await confirmDialog({ title: `'${r.word}' 키워드를 지울까요?`, body: '지운 뒤 다시 적용을 눌러야 이미 모은 공고에도 반영돼요' });
      if (!ok) return;
      try { await api('/api/keywords/' + r.id, { method: 'DELETE' }); toast(`'${r.word}'를 지웠어요`); load(); } catch (e) { toast(e.message, 'err'); }
    } }, icon('x', 'sm')));

  async function add(body, input) {
    if (!body.word.trim()) { input.focus(); return; }
    try {
      await api('/api/keywords', { method: 'POST', body });
      toast(`'${body.word.trim()}'를 더했어요. 다시 적용을 누르면 이미 모은 공고에도 먹어요`);
      input.value = '';
      load();
    } catch (e) { toast(e.message, 'err'); input.focus(); }
  }

  function addRow(placeholder, onAdd, extra) {
    const input = h('input', { class: 'input', placeholder, 'aria-label': placeholder, maxlength: 50 });
    const go = () => onAdd(input);
    input.addEventListener('keydown', e => { if (e.key === 'Enter') go(); });
    return h('div', { class: 'add-row' }, extra, input, h('button', { class: 'btn weak', onclick: go }, icon('plus', 'sm'), '더하기'));
  }

  function draw() {
    const ex = rules.filter(r => r.kind === 'EXCLUDE');
    exCard.replaceChildren(
      h('div', { class: 'card-title' }, h('h2', {}, '제외 키워드'), h('span', { class: 'muted num' }, ex.length + '개')),
      h('p', { class: 'sub', style: { fontSize: '14px', marginBottom: '12px' } }, '걸리면 목록에서 숨겨요. 필터 더 보기의 "제외된 공고 포함"으로 볼 수 있어요'),
      addRow('예: 청소', input => add({ kind: 'EXCLUDE', word: input.value }, input)),
      h('div', { class: 'chips', style: { marginTop: '14px' } }, ex.map(chip)));

    const groups = new Map();
    rules.filter(r => r.kind === 'CATEGORY').forEach(r => { if (!groups.has(r.category)) groups.set(r.category, []); groups.get(r.category).push(r); });
    const catInput = h('input', { class: 'input', placeholder: '새 분야 이름', 'aria-label': '새 분야 이름', maxlength: 30 });
    catCard.replaceChildren(
      h('div', { class: 'card-title' }, h('h2', {}, '분야 키워드'), h('span', { class: 'muted num' }, groups.size + '개 분야')),
      ...[...groups.entries()].map(([cat, list]) => h('div', { class: 'kw-group' },
        h('h3', {}, cat, h('span', { class: 'muted num', style: { fontWeight: 500, marginLeft: '6px', fontSize: '13px' } }, list.length)),
        h('div', { class: 'chips' }, list.map(chip)),
        addRow(`${cat}에 더할 키워드`, input => add({ kind: 'CATEGORY', category: cat, word: input.value }, input)))),
      h('div', { class: 'kw-group' }, h('h3', {}, '새 분야 만들기'),
        addRow('첫 키워드', input => {
          if (!catInput.value.trim()) { catInput.focus(); toast('분야 이름을 먼저 적어 주세요', 'err'); return; }
          add({ kind: 'CATEGORY', category: catInput.value.trim(), word: input.value }, input);
        }, catInput)));
  }

  async function load() {
    try { rules = await api('/api/keywords'); draw(); } catch (e) { toast(e.message, 'err'); }
  }
  await load();
}
