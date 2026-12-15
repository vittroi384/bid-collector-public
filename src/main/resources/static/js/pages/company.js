// 회사 정보·보고(관리자): 자격 판정에 쓰는 면허·업종과 지역, 제출 체크리스트 기본 서류, 메일 보고 받는 사람·켜고 끄기.
import { api } from '../api.js';
import { h, icon, toast, pageHead, relTime } from '../ui.js';

export async function render(root) {
  let p;
  let status;
  let options = [];
  try {
    [p, status] = await Promise.all([api('/api/company'), api('/api/reports/status')]);
  } catch (e) {
    root.append(h('p', { class: 'sub' }, '회사 정보를 불러오지 못했어요. ' + e.message));
    return;
  }
  api('/api/company/license-options').then(o => { options = o; fillOptions(); }).catch(() => {});

  const state = {
    licenses: [...p.licenses], regions: [...p.regions], checklistTemplate: [...p.checklistTemplate],
    reportRecipients: [...p.reportRecipients], dailyReport: p.dailyReport, monthlyReport: p.monthlyReport,
  };
  let dirty = false;
  const save = h('button', { class: 'btn primary', onclick: async () => {
    save.disabled = true;
    try {
      const r = await api('/api/company', { method: 'PUT', body: state });
      dirty = false;
      toast(r.rejudged ? `저장했어요. 공고 ${r.rejudged.toLocaleString('ko-KR')}건의 자격 표시가 바뀌었어요` : '저장했어요');
      p = r.profile;
      updated.textContent = stamp();
    } catch (e) { toast(e.message, 'err'); }
    save.disabled = false;
  } }, icon('check', 'sm'), '저장');
  const stamp = () => p.updatedAt ? `마지막 수정 ${p.updatedByName || ''} · ${relTime(p.updatedAt)}` : '';
  const updated = h('span', { class: 'muted', style: { fontSize: '13px' } }, stamp());
  root.append(pageHead('회사 정보·보고', '면허·지역으로 공고마다 참가 자격을 표시하고, 보고 메일을 보내요', updated, save));
  window.addEventListener('beforeunload', e => { if (dirty) e.preventDefault(); }, { once: true });

  const datalist = h('datalist', { id: 'license-options' });
  function fillOptions() { datalist.replaceChildren(...options.map(o => h('option', { value: o.name }, `${o.count}건`))); }

  // 여러 줄 목록 편집: 칩 + 입력 줄
  function listEditor(key, { placeholder, max, list, hint }) {
    const box = h('div', {});
    const draw = () => {
      const input = h('input', { class: 'input', placeholder, maxlength: max, 'aria-label': placeholder, list: list || null });
      const add = () => {
        const v = input.value.trim();
        if (!v) { input.focus(); return; }
        if (!state[key].includes(v)) { state[key].push(v); dirty = true; }
        draw();
        box.querySelector('input').focus();
      };
      input.addEventListener('keydown', e => { if (e.key === 'Enter' && !e.isComposing) add(); });
      box.replaceChildren(
        h('div', { class: 'chips', style: { marginBottom: '10px' } }, state[key].length
          ? state[key].map(v => h('span', { class: 'kw' }, v, h('button', { 'aria-label': v + ' 빼기', title: '빼기', onclick: () => {
            state[key] = state[key].filter(x => x !== v); dirty = true; draw();
          } }, icon('x', 'sm'))))
          : h('span', { class: 'sub', style: { fontSize: '14px' } }, '아직 없어요')),
        h('div', { class: 'add-row' }, input, h('button', { class: 'btn weak', onclick: add }, icon('plus', 'sm'), '더하기')),
        hint ? h('p', { class: 'hint-sm' }, hint) : '');
    };
    draw();
    return box;
  }

  const card = (title, desc, ...kids) => h('section', { class: 'card' },
    h('div', { class: 'card-title' }, h('h2', {}, title)), desc ? h('p', { class: 'sub', style: { fontSize: '14px', marginBottom: '12px' } }, desc) : '', kids);

  const toggle = (key, label) => {
    const sw = h('button', { class: 'switch', role: 'switch', 'aria-checked': String(state[key]), 'aria-label': label, onclick: () => {
      state[key] = !state[key]; dirty = true; sw.setAttribute('aria-checked', String(state[key]));
    } });
    return h('div', { class: 'toggle-row' }, h('span', {}, label), sw);
  };

  const reportBtns = kind => [
    h('a', { class: 'btn sm', href: `/api/reports/${kind}/preview`, target: '_blank', rel: 'noopener' }, icon('external-link', 'sm'), '미리 보기'),
    h('button', { class: 'btn sm', disabled: !status.mailConfigured, title: status.mailConfigured ? null : '메일 보내기 설정(SMTP)이 아직 없어요', onclick: async e => {
      if (dirty) { toast('받는 사람을 바꿨으면 먼저 저장해 주세요', 'err'); return; }
      e.currentTarget.disabled = true;
      try { const r = await api(`/api/reports/${kind}/send`, { method: 'POST' }); toast(`보냈어요: ${r.to.join(', ')}`); }
      catch (err) { toast(err.message, 'err'); }
      e.currentTarget.disabled = false;
    } }, icon('send', 'sm'), '지금 보내기')];

  root.append(datalist, h('div', { class: 'grid k2' },
    card('면허·업종', '나라장터 공고의 면허 제한과 맞춰 봐요. 공고에 나온 이름 그대로 고르거나 업종 코드만 적어도 돼요. 비워 두면 면허 제한 공고는 "면허 확인"으로 표시해요',
      listEditor('licenses', { placeholder: '예: 소프트웨어사업자/1468', max: 120, list: 'license-options', hint: '입력 칸을 누르면 최근 공고에 많이 나온 면허가 보여요' })),
    card('참가 지역', '공고의 참가 가능 지역에 이 말이 들어 있으면 낼 수 있다고 봐요',
      listEditor('regions', { placeholder: '예: 강원', max: 40 })),
    card('제출 기본 서류', '공고 자세히 → 제출 준비에서 "기본 서류 넣기"를 누르면 이 목록이 체크리스트로 들어가요',
      listEditor('checklistTemplate', { placeholder: '예: 사업자등록증', max: 200 })),
    card('메일 보고', null,
      h('div', { class: status.mailConfigured ? 'banner' : 'banner warn', role: 'note', style: { marginBottom: '12px' } },
        icon(status.mailConfigured ? 'circle-check' : 'circle-alert', 'sm'),
        h('span', {}, status.mailConfigured ? '메일 보내기 설정이 되어 있어요' : '메일 보내기 설정(SMTP)이 아직 없어 보내지 못해요. 미리 보기는 돼요')),
      toggle('dailyReport', '매일 오전 8시 일일 보고'),
      h('div', { class: 'btn-row' }, reportBtns('daily')),
      toggle('monthlyReport', '매월 1일 오전 8시 월간 영업 보고'),
      h('div', { class: 'btn-row' }, reportBtns('monthly')),
      h('div', { class: 'section-title', style: { margin: '14px 0 8px' } }, '받는 사람'),
      listEditor('reportRecipients', { placeholder: '메일 주소', max: 120 }))));
}
