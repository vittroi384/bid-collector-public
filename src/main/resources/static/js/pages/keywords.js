// 키워드 관리: 제외 키워드와 분야 키워드. 바꾸면 이미 모은 공고에도 곧바로 다시 적용한다(12-15).
// 칸에 적는 동안 최근 공고 중 몇 건이 새로 걸리는지 미리 보여 준다.
import { api } from '../api.js';
import { h, icon, toast, confirmDialog, pageHead } from '../ui.js';

export async function render(root) {
  // 키워드를 더하거나 지우면 잠깐 뒤 한 번에 다시 적용(여러 개를 잇달아 바꿔도 한 번만)
  let reapplyTimer = null;
  function scheduleReapply() {
    clearTimeout(reapplyTimer);
    reapplyTimer = setTimeout(async () => {
      try {
        const r = await api('/api/keywords/reapply', { method: 'POST' });
        toast(r.changed ? `이미 모은 공고 ${r.changed.toLocaleString('ko-KR')}건에 반영했어요` : '이미 모은 공고에도 반영했어요');
      } catch (e) { toast('반영하지 못했어요: ' + e.message, 'err'); }
    }, 1200);
  }

  root.append(pageHead('키워드', '공고 제목에 들어 있는지로 봐요. 띄어쓰기·대소문자는 무시하고(두 글자 이하는 붙어 있을 때만), 제외가 분야보다 먼저예요. 바꾸면 이미 모은 공고에도 바로 반영돼요'));

  const exCard = h('section', { class: 'card' });
  const catCard = h('section', { class: 'card' });
  root.append(h('div', { class: 'grid k2' }, exCard, catCard));

  let rules = [];

  const chip = r => h('span', { class: 'kw' + (r.kind === 'EXCLUDE' ? ' ex' : '') }, r.word,
    h('button', { 'aria-label': `${r.word} 지우기`, title: '지우기', onclick: async () => {
      const ok = await confirmDialog({ title: `'${r.word}' 키워드를 지울까요?`, body: '이미 모은 공고에도 바로 반영돼요' });
      if (!ok) return;
      try { await api('/api/keywords/' + r.id, { method: 'DELETE' }); toast(`'${r.word}'를 지웠어요`); load(); scheduleReapply(); } catch (e) { toast(e.message, 'err'); }
    } }, icon('x', 'sm')));

  async function add(body, input) {
    if (!body.word.trim()) { input.focus(); return; }
    try {
      await api('/api/keywords', { method: 'POST', body });
      toast(`'${body.word.trim()}'를 더했어요`);
      input.value = '';
      load();
      scheduleReapply();
    } catch (e) { toast(e.message, 'err'); input.focus(); }
  }

  // target(): 미리 볼 키워드 종류 { kind, category }. 적는 동안 최근 공고 중 새로 걸리는 수와 예시를 아래에 보여 준다
  function addRow(placeholder, onAdd, extra, target) {
    const input = h('input', { class: 'input', placeholder, 'aria-label': placeholder, maxlength: 50 });
    const preview = h('div', { class: 'kw-preview', 'aria-live': 'polite' });
    const go = () => onAdd(input);
    input.addEventListener('keydown', e => { if (e.key === 'Enter' && !e.isComposing) go(); });
    let timer = null, seq = 0;
    input.addEventListener('input', () => {
      clearTimeout(timer);
      const word = input.value.trim();
      if (!word || !target) { preview.replaceChildren(); return; }
      timer = setTimeout(async () => {
        const my = ++seq;
        const t = target();
        if (t.kind === 'CATEGORY' && !t.category) { preview.replaceChildren(); return; }
        try {
          const qs = new URLSearchParams({ kind: t.kind, word, ...(t.category ? { category: t.category } : {}) });
          const p = await api('/api/keywords/preview?' + qs);
          if (my !== seq || input.value.trim() !== word) return;
          const n = p.affected.toLocaleString('ko-KR');
          const head = t.kind === 'EXCLUDE'
            ? (p.affected ? `최근 ${p.days}일 공고 중 ${n}건이 목록에서 빠져요` + (p.relevantAffected ? ` (그중 우리 분야 ${p.relevantAffected}건)` : '') : `최근 ${p.days}일 공고 중 빠지는 공고가 없어요`)
            : (p.affected ? `최근 ${p.days}일 공고 중 ${n}건이 새로 '${t.category}'에 들어와요` : `최근 ${p.days}일 공고 중 새로 들어오는 공고가 없어요`);
          preview.replaceChildren(h('p', { class: 'kw-preview-head' + (t.kind === 'EXCLUDE' && p.relevantAffected ? ' warn' : '') }, head),
            p.examples.length ? h('ul', {}, p.examples.map(x => h('li', {}, x))) : '');
        } catch { if (my === seq) preview.replaceChildren(); }
      }, 400);
    });
    return h('div', {}, h('div', { class: 'add-row' }, extra, input, h('button', { class: 'btn weak', onclick: () => { go(); preview.replaceChildren(); } }, icon('plus', 'sm'), '더하기')), preview);
  }

  // 키워드 추천: 이 분야 키워드가 든 공고 제목에서 같이 자주 나오는 말. 누르면 바로 더한다
  function suggestRow(cat, list) {
    const box = h('div', { class: 'kw-suggest' });
    const btn = h('button', { class: 'btn ghost sm', onclick: async () => {
      btn.disabled = true;
      try {
        const qs = list.map(r => 'word=' + encodeURIComponent(r.word)).join('&');
        const s = await api('/api/keywords/suggest?' + qs);
        box.replaceChildren(s.length
          ? h('div', { class: 'chips' }, h('span', { class: 'sub', style: { fontSize: '13px' } }, '같이 자주 나오는 말'),
            s.map(x => h('button', { class: 'chip ghost', title: `제목 ${x.count}건에 같이 나와요`, onclick: e => {
              e.currentTarget.disabled = true;
              add({ kind: 'CATEGORY', category: cat, word: x.word }, { value: x.word, focus() {} });
            } }, icon('plus', 'sm'), x.word, h('small', { class: 'muted' }, ' ' + x.count))))
          : h('p', { class: 'sub', style: { fontSize: '13px' } }, '추천할 말이 아직 없어요. 공고가 더 쌓이면 다시 눌러 주세요'));
      } catch (e) { toast(e.message, 'err'); btn.disabled = false; }
    } }, icon('sparkles', 'sm'), '비슷한 말 추천');
    box.append(btn);
    return box;
  }

  function draw() {
    const ex = rules.filter(r => r.kind === 'EXCLUDE');
    exCard.replaceChildren(
      h('div', { class: 'card-title' }, h('h2', {}, '제외 키워드'), h('span', { class: 'muted num' }, ex.length + '개')),
      h('p', { class: 'sub', style: { fontSize: '14px', marginBottom: '12px' } }, '걸리면 목록에서 숨겨요. 필터 더 보기의 "제외된 공고 포함"으로 볼 수 있어요'),
      addRow('예: 청소', input => add({ kind: 'EXCLUDE', word: input.value }, input), null, () => ({ kind: 'EXCLUDE' })),
      h('div', { class: 'chips', style: { marginTop: '14px' } }, ex.map(chip)));

    const groups = new Map();
    rules.filter(r => r.kind === 'CATEGORY').forEach(r => { if (!groups.has(r.category)) groups.set(r.category, []); groups.get(r.category).push(r); });
    const catInput = h('input', { class: 'input', placeholder: '새 분야 이름', 'aria-label': '새 분야 이름', maxlength: 30 });
    catCard.replaceChildren(
      h('div', { class: 'card-title' }, h('h2', {}, '분야 키워드'), h('span', { class: 'muted num' }, groups.size + '개 분야')),
      ...[...groups.entries()].map(([cat, list]) => h('div', { class: 'kw-group' },
        h('h3', {}, cat, h('span', { class: 'muted num', style: { fontWeight: 500, marginLeft: '6px', fontSize: '13px' } }, list.length)),
        h('div', { class: 'chips' }, list.map(chip)),
        addRow(`${cat}에 더할 키워드`, input => add({ kind: 'CATEGORY', category: cat, word: input.value }, input), null, () => ({ kind: 'CATEGORY', category: cat })),
        suggestRow(cat, list))),
      h('div', { class: 'kw-group' }, h('h3', {}, '새 분야 만들기'),
        addRow('첫 키워드', input => {
          if (!catInput.value.trim()) { catInput.focus(); toast('분야 이름을 먼저 적어 주세요', 'err'); return; }
          add({ kind: 'CATEGORY', category: catInput.value.trim(), word: input.value }, input);
        }, catInput, () => ({ kind: 'CATEGORY', category: catInput.value.trim() }))));
  }

  async function load() {
    try { rules = await api('/api/keywords'); draw(); } catch (e) { toast(e.message, 'err'); }
  }
  await load();
}
