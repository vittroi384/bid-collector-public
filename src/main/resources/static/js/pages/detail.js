// 공고 자세히 화면(#/notice/{id}) + 영업 진행. 단계 옮기기(moveDeal)는 파이프라인도 같이 쓴다.
import { api } from '../api.js';
import { h, icon, dday, fmtDate, fmtDeadline, money, tagEl, topTags, toast, relTime } from '../ui.js';
import { celebrate } from '../three/scenes.js';

export const FLOW = ['INTEREST', 'REVIEW', 'SUBMITTED'];
export const RESULTS = ['WON', 'LOST', 'DROPPED'];
export const LABEL = { INTEREST: '관심', REVIEW: '검토중', SUBMITTED: '제출', WON: '수주', LOST: '탈락', DROPPED: '포기' };

let usersCache = null;
async function users() {
  if (!usersCache) usersCache = (await api('/api/users')).filter(u => u.active);
  return usersCache;
}

/** '제출로'·'관심으로': 받침이 있으면(ㄹ 받침 빼고) '으로' */
function withRo(word) {
  const c = word.charCodeAt(word.length - 1) - 0xac00;
  const jong = c >= 0 && c < 11172 ? c % 28 : 0;
  return word + (jong && jong !== 8 ? '으로' : '로');
}

/** 단계 옮기기. 수주면 축하. 실패하면 알림만 띄우고 null. */
export async function moveDeal(dealId, status) {
  try {
    const d = await api(`/api/deals/${dealId}/status`, { method: 'POST', body: { status } });
    if (status === 'WON') celebrate('수주했어요!', '수고 많으셨어요. 통계에 바로 반영돼요');
    else toast(withRo(LABEL[status]) + ' 옮겼어요');
    return d;
  } catch (e) {
    toast(e.message, 'err');
    return null;
  }
}

/** 공고 자세히 열기: 이제 옆 판이 아니라 자기 화면(#/notice/{id}). 목록·일정·기관·파이프라인이 같이 쓴다 */
export function openNotice(noticeId) {
  location.hash = '#/notice/' + noticeId;
}

const BACK = { notices: ['목록으로', '#/notices'], board: ['파이프라인으로', '#/board'], calendar: ['일정으로', '#/calendar'], org: ['기관으로', null] };

/** 공고 자세히 화면. 왼쪽 = 공고 내용, 오른쪽(넓은 화면에서 따라 내려옴) = 영업 진행 */
export async function render(root, ctx, rest) {
  const noticeId = Number(rest[0]);
  const [backLabel, backHash] = BACK[ctx.prev] || BACK.notices;
  // 앞 화면이 앱 안이면 브라우저 뒤로(목록 조건·스크롤이 그대로), 아니면(주소로 바로 열었을 때) 목록으로
  const goBack = () => { if (ctx.prev && history.length > 1) history.back(); else location.hash = backHash || '#/notices'; };
  const backBtn = h('button', { class: 'btn ghost sm back-link', onclick: goBack }, icon('arrow-left', 'sm'), backLabel);
  root.classList.add('page-wide');
  root.append(backBtn);
  const holder = h('div', { class: 'detail-wrap', 'aria-busy': 'true' },
    h('div', { class: 'skeleton', style: { borderRadius: 'var(--r-lg)', height: '120px' } }),
    h('div', { class: 'skeleton', style: { borderRadius: 'var(--r-lg)', height: '320px' } }));
  root.append(holder);
  let n;
  try {
    n = await api('/api/notices/' + noticeId);
  } catch (e) {
    holder.replaceChildren(h('div', { class: 'compact-empty' }, h('p', {}, '공고를 불러오지 못했어요. ' + e.message),
      h('a', { class: 'btn weak', href: '#/notices' }, '목록으로')));
    holder.removeAttribute('aria-busy');
    return;
  }
  document.title = n.title + ' · 아코스쿨 영업관리';
  const openOther = id => openNotice(id);

  const draw = () => {
    const dd = dday(n.deadlineAt);
    const check = n.deadlineAt && n.tags.includes('마감 확인 필요');
    const heart = n.deal
      ? [h('span', { class: 'status-pill big st-' + n.deal.status }, '영업 중 · ' + LABEL[n.deal.status]),
        n.deal.status === 'INTEREST' ? h('button', { class: 'btn weak', onclick: e => removeDeal(e.currentTarget) }, icon('x', 'sm'), '관심 해제') : '']
      : h('button', { class: 'btn weak', onclick: e => addDeal(e.currentTarget) }, icon('heart', 'sm'), '관심 등록');
    const head = h('header', { class: 'detail-head' + (ended ? ' ended' : '') },
      h('div', { class: 'dh-copy' },
        h('div', { class: 'dh-meta' }, check
          ? h('span', { class: 'dday check ' + dd.tone, title: '그림에서 읽은 마감일이에요. 원문에서 확인해 주세요' }, dd.label, h('small', {}, '확인'))
          : h('span', { class: 'dday ' + dd.tone }, dd.label), h('span', {}, n.sourceLabel)),
        h('h1', { class: 'notice-title' }, n.title),
        n.organization
          ? h('button', { class: 'org-link dh-org', type: 'button', title: n.organization + ' 기관 페이지', onclick: () => window.openOrg(n.organization) }, n.organization, icon('chevron-right', 'sm'))
          : h('span', { class: 'sub' }, '기관 정보 없음')),
      h('div', { class: 'ph-actions' }, heart,
        n.hidden ? '' : h('button', { class: 'btn ghost', title: '이 공고만 목록에서 빼요. 키워드는 그대로예요', onclick: e => setHidden(true, e.currentTarget) }, icon('eye-off', 'sm'), '관련 없음'),
        n.detailUrl ? h('a', { class: 'btn primary', href: n.detailUrl, target: '_blank', rel: 'noopener noreferrer' }, icon('external-link', 'sm'), '원문 열기') : ''));

    const NEG = ['고난도 방식', '마감 지남', '참가 자격 없음'];
    const good = n.scoreReasons.filter(r => !NEG.includes(r));
    const bad = n.scoreReasons.filter(r => NEG.includes(r));
    const { shown, more } = topTags(n.tags, 8);
    const facts = h('section', { class: 'card d-facts', 'aria-label': '핵심 정보' },
      h('dl', { class: 'facts wide' },
        h('dt', {}, '마감'), h('dd', { class: 'big num' }, fmtDeadline(n.deadlineAt)),
        h('dt', {}, '금액'), h('dd', { class: 'big num' }, money(n.amount)),
        h('dt', {}, '기관'), h('dd', {}, n.organization || '기관 정보 없음'),
        n.demandOrg && n.demandOrg !== n.organization ? [h('dt', {}, '수요기관'), h('dd', {}, n.demandOrg)] : '',
        h('dt', {}, '계약 방식'), h('dd', {}, n.contractMethod || '공고문에서 확인해 주세요'),
        h('dt', {}, '추천 이유'), h('dd', { class: 'plain' }, good.length ? good.join(' · ') : '특별히 유리한 점은 없어요',
          bad.length ? h('div', { style: { color: 'var(--red-text)', fontWeight: 600 } }, '주의: ' + bad.join(' · ')) : ''),
        h('dt', {}, '표시'), h('dd', { class: 'plain' }, h('div', { class: 'tags' }, shown.map(tagEl), more ? h('span', { class: 'tag' }, '+' + more) : '',
          n.excluded && !n.hidden ? h('span', { class: 'tag red' }, '제외: ' + n.excludedBy) : '',
          !n.tags.length && !n.excluded ? h('span', { class: 'sub' }, '없음') : '')),
        n.categories.length ? [h('dt', {}, '분야'), h('dd', { class: 'plain' }, n.categories.join(', '))] : '',
        eligibilityRow()),
      // 마감일을 그림 글자 읽기(OCR)로 찾은 공고: 틀릴 수 있으니 원문 확인을 먼저 권한다
      check ? h('div', { class: 'banner warn deadline-check', role: 'note' }, icon('circle-alert', 'sm'),
        h('span', {}, '마감일은 그림에서 읽은 날짜예요. 원문에서 꼭 확인해 주세요')) : '');

    const moreCol = h('div', { class: 'd-more' },
      aiCard, priceSection(), filesSection(), awardSection(), prespecBar(), duplicatesSection(),
      h('details', { class: 'card raw-card' }, h('summary', {}, icon('code', 'sm'), '받은 원본 데이터 보기'), h('pre', { class: 'raw' }, pretty(n.raw))));
    const deal = h('aside', { class: 'card d-deal', 'aria-label': '영업 진행' }, dealSection());
    holder.removeAttribute('aria-busy');
    // 넓은 화면: 왼쪽(공고 내용) | 오른쪽(영업 진행). 좁은 화면: 핵심 정보 → 영업 진행 → 나머지 순서(CSS order)
    holder.replaceChildren(head, hiddenBar(), endedBar(), h('div', { class: 'detail-grid' + (ended ? ' ended' : '') }, h('div', { class: 'd-left' }, facts, moreCol), deal));
  };

  // 끝난 공고(본공고가 올라온 사전규격, 마감 지남)는 흐리게 + 맨 위에 안내. 본공고가 있으면 바로 열기(12-15)
  const bids = n.bidNotices || [];
  const ended = bids.length > 0 || (n.deadlineAt && new Date(n.deadlineAt) < new Date());
  function endedBar() {
    if (!ended) return '';
    return h('div', { class: 'banner ended-bar', role: 'note' }, icon('circle-alert', 'sm'),
      h('span', { class: 'grow' }, bids.length ? '끝난 사전규격이에요. 본공고가 올라왔어요' : '마감이 지난 공고예요'),
      bids.map(b => h('button', { class: 'btn sm primary', onclick: () => openOther(b.id), 'aria-label': '본공고 열기: ' + b.title }, '본공고 열기', icon('arrow-right', 'sm'))));
  }

  // 공고 한 건만 "관련 없음"으로 숨기기(12-15). 키워드를 바꿔도 숨긴 채로 남는다
  function hiddenBar() {
    if (!n.hidden) return '';
    const who = n.hidden.byName ? n.hidden.byName + '님이 ' : '';
    return h('div', { class: 'banner hidden-bar', role: 'note' }, icon('eye-off', 'sm'),
      h('span', { class: 'grow' }, `${who}관련 없음으로 숨긴 공고예요 · ${relTime(n.hidden.at)}`),
      h('button', { class: 'btn sm weak', onclick: e => setHidden(false, e.currentTarget) }, icon('rotate-ccw', 'sm'), '숨김 풀기'));
  }

  async function setHidden(on, btn) {
    if (btn) btn.disabled = true;
    try {
      await api(`/api/notices/${n.id}/hide`, { method: on ? 'POST' : 'DELETE' });
      n = await api('/api/notices/' + n.id);
      toast(on ? '목록에서 숨겼어요. 필터의 "제외된 공고 포함"으로 다시 볼 수 있어요' : '숨김을 풀었어요');
      draw();
    } catch (err) { toast(err.message, 'err'); if (btn) btn.disabled = false; }
  }

  async function addDeal(btn) {
    if (btn) btn.disabled = true;
    try {
      n.deal = await api(`/api/notices/${n.id}/deal`, { method: 'POST' });
      toast('관심 공고에 담았어요');
      draw();
    } catch (err) { toast(err.message, 'err'); if (btn) btn.disabled = false; }
  }

  async function removeDeal(btn) {
    if (btn) btn.disabled = true;
    try {
      await api(`/api/notices/${n.id}/deal`, { method: 'DELETE' });
      n.deal = null;
      toast('관심을 해제했어요', '', { label: '되돌리기', run: () => addDeal() });
      draw();
    } catch (err) { toast(err.message, 'err'); if (btn) btn.disabled = false; }
  }

  const block = (title, ...kids) => h('section', { class: 'card d-block' }, h('h2', { class: 'd-title' }, title), kids);

  // AI 판정·서식 초안(V37). 키가 없고 판정 기록도 없으면 칸 자체를 안 보인다. draw() 를 다시 해도 같은 칸을 쓴다
  const aiCard = h('section', { class: 'card d-block', hidden: true, 'aria-label': 'AI 판정' });
  const VERDICT_TONE = { '추천': 'green', '검토': 'blue', '제외': 'quiet' };
  let aiPoll = null;
  async function loadAi() {
    let a;
    try { a = await api(`/api/notices/${noticeId}/ai`); } catch { return; }
    drawAi(a);
  }
  function drawAi(a) {
    clearTimeout(aiPoll);
    const j = a.judge;
    if (!a.enabled && !j && !a.draft) { aiCard.hidden = true; return; }
    aiCard.hidden = false;
    const list = (title, items) => items && items.length ? h('div', { class: 'ai-list' }, h('div', { class: 'section-title' }, title),
      h('ul', {}, items.map(x => h('li', {}, x)))) : '';
    const judgeBtn = a.enabled ? h('button', { class: 'btn sm weak', onclick: async e => {
      const b = e.currentTarget; b.disabled = true; b.textContent = 'AI 가 공고문을 읽는 중… (1분 안팎)';
      try { drawAi(await api(`/api/notices/${noticeId}/ai/judge`, { method: 'POST' })); toast('AI 판정을 새로 받았어요'); }
      catch (err) { toast(err.message, 'err'); b.disabled = false; b.textContent = 'AI 판정 다시 받기'; }
    } }, icon('sparkles', 'sm'), j && j.judgedAt ? 'AI 판정 다시 받기' : 'AI 판정 받기') : '';
    let body;
    if (j && j.judgedAt) {
      body = [
        h('div', { class: 'ai-head' }, h('span', { class: 'tag ' + (VERDICT_TONE[j.verdict] || '') }, j.verdict), h('b', { class: 'num' }, j.score + '점'),
          h('span', { class: 'sub' }, (j.docName ? j.docName + ' 읽고 판단' : '공고 정보만 보고 판단') + ' · ' + relTime(j.judgedAt))),
        h('p', {}, j.reason), list('맞는 점', j.fit), list('걸리는 점', j.risks)];
    } else if (j) {
      body = h('p', { class: 'sub' }, `1차(제목으로 거르기): ${j.screenPass ? '통과' : '제외'} · ${j.screenReason || ''}`);
    } else {
      body = h('p', { class: 'sub' }, '아직 AI 판정이 없어요. 새 공고는 수집 때 자동으로 봐요');
    }
    aiCard.replaceChildren(h('h2', { class: 'd-title' }, 'AI 판정'), h('div', {}, body), h('div', { class: 'btn-row' }, judgeBtn), draftPart(a));
  }
  function draftPart(a) {
    const d = a.draft;
    const make = a.draftReady ? h('button', { class: 'btn sm', onclick: async e => {
      e.currentTarget.disabled = true;
      try { drawAi(await api(`/api/notices/${noticeId}/ai/draft`, { method: 'POST' })); } catch (err) { toast(err.message, 'err'); e.currentTarget.disabled = false; }
    } }, icon('file-text', 'sm'), d ? '초안 다시 만들기' : '서식·제안서 초안 만들기') : '';
    let state = '';
    if (d && (d.status === 'QUEUED' || d.status === 'RUNNING')) {
      state = h('p', { class: 'sub', role: 'status' }, '초안을 만드는 중이에요(2~5분). 이 화면을 떠나도 계속 만들어요');
      aiPoll = setTimeout(() => { if (aiCard.isConnected) loadAi(); }, 5000);
      return h('div', { class: 'ai-draft' }, h('div', { class: 'section-title' }, '서식 초안'), state);
    }
    if (d && d.status === 'DONE') {
      state = h('div', {}, h('a', { class: 'btn sm primary', href: `/api/ai/drafts/${d.id}/file` }, icon('download', 'sm'), '초안 받기(zip)'),
        h('p', { class: 'sub', style: { fontSize: '13px', marginTop: '6px' } }, `${d.message} · ${relTime(d.finishedAt)}${d.requestedByName ? ' · ' + d.requestedByName : ''}`));
    } else if (d && d.status === 'FAILED') {
      state = h('p', { class: 'sub', style: { color: 'var(--red-text)' } }, d.message || '초안을 만들지 못했어요');
    }
    if (!make && !state) return '';
    return h('div', { class: 'ai-draft' }, h('div', { class: 'section-title' }, '서식 초안'), state,
      h('div', { class: 'btn-row' }, make),
      h('p', { class: 'hint-sm' }, '첨부 한글 서식의 빈 칸을 회사 정보로 채우고 제안서 초안(hwpx)을 만들어요. 모르는 값은 [확인 필요]로 남기니 꼭 검토 후 제출해 주세요'));
  }

  // 참가 자격: 나라장터 면허 제한·참가 가능 지역을 회사 정보와 맞춘 결과
  function eligibilityRow() {
    const e = n.eligibility;
    if (!e || !e.tag) return '';
    return [h('dt', {}, '참가 자격'), h('dd', { class: 'plain' },
      h('div', {}, tagEl(e.tag), ' ', e.reasons.join(' · ')),
      e.licenseGroups.length ? h('div', { class: 'sub', style: { fontSize: '13px', marginTop: '4px' } },
        '면허 제한: ', e.licenseGroups.map((g, i) => (e.licenseGroups.length > 1 ? `[그룹 ${i + 1}] ` : '') + g.join(' + ')).join(' 또는 ')) : '',
      e.regions.length ? h('div', { class: 'sub', style: { fontSize: '13px' } }, '참가 가능 지역: ' + e.regions.join(', ')) : '',
      e.tag === '면허 확인' && ctx.me.role === 'ADMIN' ? h('a', { href: '#/company', style: { fontSize: '13px' } }, '회사 면허 적으러 가기') : '')];
  }

  // 써 낼 금액 참고: 기초 금액 × 낙찰하한율, 같은 수요기관 평균 낙찰률
  function priceSection() {
    const p = n.priceGuide;
    if (!p) return '';
    const rate = r => r == null ? '-' : Number(r).toLocaleString('ko-KR', { maximumFractionDigits: 3 }) + '%';
    return block('써 낼 금액 참고',
      h('dl', { class: 'facts wide' },
        h('dt', {}, p.baseLabel), h('dd', { class: 'num' }, money(p.baseAmount)),
        h('dt', {}, '낙찰하한율'), h('dd', { class: 'num' }, rate(p.lowerLimitRate), p.lowerLimitAmount ? h('span', { class: 'sub' }, ' → 이보다 낮으면 탈락 약 ' + money(p.lowerLimitAmount)) : ''),
        h('dt', {}, '이 기관 지난 낙찰'), h('dd', { class: 'num' }, p.orgAwards ? `${p.orgAwards}건 · 평균 낙찰률 ${rate(p.orgAvgRate)}` : '모아 둔 낙찰 결과가 없어요',
          p.orgAvgAmount ? h('span', { class: 'sub' }, ' → 약 ' + money(p.orgAvgAmount)) : '')),
      h('p', { class: 'hint-sm' }, '예정가격은 복수예비가격 추첨으로 기초 금액에서 조금 오르내려요. 참고용으로만 보세요'));
  }

  // 제출 준비 체크리스트(딜마다). 회사 기본 서류로 한꺼번에 채우기
  function checklistSection(d) {
    const wrap = h('div', { class: 'checklist' }, h('p', { class: 'sub' }, '불러오는 중…'));
    const render = items => {
      const done = items.filter(i => i.done).length;
      const input = h('input', { class: 'input', placeholder: '준비할 것 더하기', maxlength: 200, 'aria-label': '체크리스트 줄 더하기',
        onkeydown: e => { if (e.key === 'Enter' && !e.isComposing) add([input.value]); } });
      const add = async texts => {
        texts = texts.map(t => (t || '').trim()).filter(Boolean);
        if (!texts.length) return;
        try { render(await api(`/api/deals/${d.id}/checklist`, { method: 'POST', body: { texts } })); } catch (e) { toast(e.message, 'err'); }
      };
      const fromCompany = h('button', { class: 'btn sm', onclick: async () => {
        try { const c = await api('/api/company'); if (!c.checklistTemplate.length) { toast('회사 정보에 기본 서류가 없어요'); return; } add(c.checklistTemplate); } catch (e) { toast(e.message, 'err'); }
      } }, '기본 서류 넣기');
      wrap.replaceChildren(
        h('div', { class: 'section-title', style: { marginTop: '8px' } }, `제출 준비 ${done}/${items.length}`),
        h('ul', { class: 'check-list' }, items.map(i => h('li', { class: i.done ? 'done' : '' },
          h('label', {}, h('input', { type: 'checkbox', checked: i.done, onchange: async e => {
            try { await api('/api/checklist/' + i.id, { method: 'PATCH', body: { done: e.target.checked } }); load(); } catch (err) { toast(err.message, 'err'); }
          } }), h('span', {}, i.text), i.done && i.doneByName ? h('small', {}, ' · ' + i.doneByName) : ''),
          h('button', { class: 'btn ghost sm icon-only', 'aria-label': i.text + ' 지우기', onclick: async () => {
            try { await api('/api/checklist/' + i.id, { method: 'DELETE' }); load(); } catch (err) { toast(err.message, 'err'); }
          } }, icon('x', 'sm'))))),
        input,
        h('div', { style: { display: 'flex', gap: '8px', flexWrap: 'wrap' } }, fromCompany));
    };
    const load = () => api(`/api/deals/${d.id}/checklist`).then(render).catch(e => wrap.replaceChildren(h('p', { class: 'sub' }, e.message)));
    load();
    return wrap;
  }

  // 사전규격 → 본공고 연결 (나라장터 사전규격의 bidNtceNoList, 본공고의 bfSpecRgstNo)
  function prespecBar() {
    // 본공고 링크는 맨 위 안내(endedBar)에 있음
    const pres = n.prespecNotices || [];
    if (pres.length) {
      return h('div', { class: 'd-links' }, pres.map(p => h('div', { class: 'linkbar soft' },
        h('span', {}, '이 공고의 사전규격이 있어요'),
        h('button', { class: 'btn sm', onclick: () => openOther(p.id), 'aria-label': '사전규격 보기: ' + p.title }, '사전규격 보기'))));
    }
    return '';
  }

  // 낙찰 결과 (나라장터 낙찰정보). 분할 발주면 여러 건
  function awardSection() {
    const list = n.awards || [];
    if (!list.length) return '';
    return block('낙찰 결과',
      list.map(a => h('div', { class: 'award' },
        h('div', { class: 'head' }, icon('trophy', 'sm'), a.openedAt ? fmtDate(a.openedAt) + ' 개찰' : '개찰 완료',
          list.length > 1 ? ` · 분류 ${a.bidClsfcNo}` : ''),
        h('div', { class: 'winner' }, a.winner || '낙찰 업체 정보 없음',
          a.winnerBizno ? h('small', {}, '사업자번호 ' + bizno(a.winnerBizno)) : ''),
        h('div', { class: 'nums' },
          h('div', {}, h('span', {}, '낙찰 금액'), h('b', {}, money(a.amount))),
          h('div', {}, h('span', {}, '낙찰률'), h('b', {}, a.rate == null ? '-' : Number(a.rate).toLocaleString('ko-KR', { maximumFractionDigits: 3 }) + '%')),
          h('div', {}, h('span', {}, '참가'), h('b', {}, a.bidders == null ? '-' : a.bidders + '곳'))))));
  }

  // 첨부파일 (공고문·제안요청서·규격서). 원문 사이트에서 바로 내려받는다
  function filesSection() {
    const list = n.attachments || [];
    if (!list.length) return '';
    return block(`첨부파일 ${list.length}`,
      h('ul', { class: 'linklist' }, list.map(f => h('li', {},
        h('a', { href: f.url, target: '_blank', rel: 'noopener noreferrer' },
          icon('file-text'), h('span', { class: 'name' }, f.name), f.ext ? h('span', { class: 'ext' }, f.ext) : '')))));
  }

  // 여러 출처에 같은 공고 (제목·기관·마감으로 보수적으로 묶음, 강원 교육청 게시판 글은 나라장터 공고번호로 묶음)
  function duplicatesSection() {
    const list = n.duplicates || [];
    if (!list.length) return '';
    const edu = n.source === 'GWEDU' ? null : list.find(d => d.source === 'GWEDU');
    return [
      edu ? h('div', { class: 'linkbar soft' },
        h('span', {}, '교육청 게시판에도 올라왔어요'),
        h('button', { class: 'btn sm', onclick: () => openOther(edu.id), 'aria-label': '교육청 게시판 글 보기: ' + edu.title }, '게시판 글 보기')) : '',
      block('다른 곳에도 올라온 공고',
        h('ul', { class: 'linklist' }, list.map(d => h('li', {},
          h('button', { onclick: () => openOther(d.id) },
            h('span', { class: 'name' }, h('small', {}, d.sourceLabel + (d.deadlineAt ? ' · ' + fmtDeadline(d.deadlineAt) + ' 마감' : '')), d.title),
            icon('chevron-right', 'sm')))))),
    ];
  }

  function dealSection() {
    const d = n.deal;
    if (!d) {
      return h('div', { class: 'section' },
        h('h2', { class: 'd-title' }, '영업 진행'),
        h('p', { class: 'sub', style: { fontSize: '14px' } }, '관심을 누르면 파이프라인에 올라가고 내가 담당자가 돼요'),
        h('button', { class: 'btn primary', onclick: e => addDeal(e.currentTarget) }, icon('heart', 'sm'), '관심 등록'));
    }
    const stepBtn = s => h('button', {
      class: 'step' + (s === 'WON' ? ' won' : ''), 'aria-pressed': d.status === s ? 'true' : 'false',
      disabled: (s === 'WON' || s === 'LOST') && !['SUBMITTED', 'WON', 'LOST'].includes(d.status),
      title: (s === 'WON' || s === 'LOST') && !['SUBMITTED', 'WON', 'LOST'].includes(d.status) ? '제출한 뒤에 고를 수 있어요' : null,
      onclick: async () => {
        if (d.status === s) return;
        const r = await moveDeal(d.id, s);
        if (r) { n.deal = r; draw(); }
      },
    }, LABEL[s]);

    const assignee = h('select', { class: 'select', id: 'f-assignee' }, h('option', { value: '' }, '담당 없음'));
    users().then(list => {
      list.forEach(u => assignee.append(h('option', { value: u.id, selected: d.assignee?.id === u.id }, u.displayName)));
      if (d.assignee && !list.some(u => u.id === d.assignee.id)) assignee.append(h('option', { value: d.assignee.id, selected: true }, d.assignee.name));
    }).catch(() => { if (d.assignee) assignee.append(h('option', { value: d.assignee.id, selected: true }, d.assignee.name)); });
    const amount = h('input', { class: 'input num', id: 'f-amount', inputmode: 'numeric', placeholder: '예: 12000000', value: d.bidAmount ?? '' });
    // 숫자만 적으면 자릿수를 세기 어려워 아래에 '1,200만 원' 처럼 읽어 준다
    const amountHint = h('p', { class: 'field-hint', id: 'f-amount-hint', 'aria-live': 'polite' });
    const readAmount = () => { const raw = amount.value.replace(/[^\d]/g, ''); amountHint.textContent = raw ? money(Number(raw)) : '숫자만 적어 주세요'; };
    amount.setAttribute('aria-describedby', 'f-amount-hint');
    amount.addEventListener('input', readAmount);
    readAmount();
    const due = h('input', { class: 'input', id: 'f-due', type: 'date', value: d.dueDate ?? '' });
    const save = h('button', { class: 'btn', onclick: async () => {
      const raw = amount.value.replace(/[^\d]/g, '');
      try {
        n.deal = await api('/api/deals/' + d.id, { method: 'PUT', body: { assigneeId: assignee.value ? Number(assignee.value) : null, bidAmount: raw ? Number(raw) : null, dueDate: due.value || null } });
        toast('저장했어요'); draw();
      } catch (e) { toast(e.message, 'err'); }
    } }, '저장');

    const note = h('textarea', { class: 'textarea', id: 'f-note', placeholder: '통화 내용, 준비할 서류 등', maxlength: 4000 });
    const addNote = h('button', { class: 'btn weak', onclick: async () => {
      if (!note.value.trim()) { note.focus(); return; }
      try {
        n.deal = await api(`/api/deals/${d.id}/notes`, { method: 'POST', body: { body: note.value } });
        draw();
      } catch (e) { toast(e.message, 'err'); }
    } }, icon('send', 'sm'), '메모 남기기');

    return h('div', { class: 'section' },
      h('h2', { class: 'd-title' }, '영업 진행'),
      h('div', { class: 'steps' }, FLOW.map(stepBtn)),
      h('div', { class: 'steps result' }, RESULTS.map(stepBtn)),
      h('div', { class: 'form-row' },
        h('div', { class: 'field' }, h('label', { for: 'f-assignee' }, '담당자'), assignee),
        h('div', { class: 'field' }, h('label', { for: 'f-due' }, '우리 마감'), due)),
      h('div', { class: 'field' }, h('label', { for: 'f-amount' }, '써 낸 금액(원)'), amount, amountHint),
      h('div', { style: { display: 'flex', justifyContent: 'flex-end' } }, save),
      checklistSection(d),
      h('div', { class: 'section-title', style: { marginTop: '8px' } }, `메모 ${d.notes.length}`),
      d.notes.map(x => h('div', { class: 'note' }, h('div', { class: 'by' }, `${x.author.name} · ${relTime(x.createdAt)}`), h('div', { class: 'body' }, x.body))),
      h('div', { class: 'field' }, h('label', { for: 'f-note', class: 'sr-only' }, '새 메모'), note),
      h('div', { style: { display: 'flex', justifyContent: 'flex-end' } }, addNote),
      h('div', { class: 'section-title', style: { marginTop: '8px' } }, '지난 기록'),
      h('ul', { class: 'timeline' }, d.history.slice().reverse().map(x => h('li', {},
        h('span', { class: 'when' }, fmtDate(x.at, true)),
        h('span', {}, (x.from ? `${LABEL[x.from]} → ` : '') + LABEL[x.to] + (x.by ? ` · ${x.by.name}` : ''))))));
  }

  draw();
  loadAi();
}

function bizno(s) {
  return /^\d{10}$/.test(s) ? `${s.slice(0, 3)}-${s.slice(3, 5)}-${s.slice(5)}` : s;
}

function pretty(raw) {
  try { return JSON.stringify(JSON.parse(raw), null, 2); } catch { return raw; }
}
