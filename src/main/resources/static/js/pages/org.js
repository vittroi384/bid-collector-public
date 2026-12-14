// 기관 페이지(#/org/기관이름): 이 기관이 낸 공고(연도·분야), 우리 영업 이력과 수주율, 낙찰 이력(작업자 A 의 /api/awards).
import { api, qs, ApiError } from '../api.js';
import { h, icon, dday, money, pct, relTime, fmtDay, pageHead } from '../ui.js';
import { openNotice } from './detail.js';
import { podium } from '../three/more.js';

/** 낙찰률: 나라장터 sucsfbidRate 는 % 숫자(예 87.745). 혹시 비율(0~1.5)로 오면 ×100 */
const ratePct = r => r === null || r === undefined ? '-' : (Math.round((r <= 1.5 ? r * 100 : r) * 10) / 10) + '%';

function bars(rows, unit, labelOf) {
  const max = Math.max(1, ...rows.map(r => r.count));
  return h('div', {}, rows.map(r => h('div', { class: 'bar-row', style: { gridTemplateColumns: '96px minmax(0, 1fr) 56px' } },
    h('span', { style: { fontSize: '15px', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }, title: labelOf(r) }, labelOf(r)),
    h('div', { class: 'bar-track' }, h('div', { class: 'bar-fill', style: { width: (r.count / max * 100) + '%' } })),
    h('span', { class: 'num', style: { textAlign: 'right', fontWeight: 600 } }, r.count.toLocaleString('ko-KR') + unit))));
}

export async function render(root, ctx, rest) {
  let name = '';
  try { name = decodeURIComponent(rest.join('/')); } catch { name = rest.join('/'); }
  document.getElementById('topTitle').textContent = name || '기관';
  document.title = (name || '기관') + ' · 아코스쿨 영업관리';

  const head = pageHead(name || '기관 이름이 없어요', '이 기관이 낸 공고와 우리 영업 이력이에요',
    name ? h('button', { class: 'btn', onclick: showInList }, icon('search', 'sm'), '공고 목록에서 보기') : '');
  head.prepend(h('button', { class: 'btn ghost icon-only back', 'aria-label': '뒤로', onclick: () => history.length > 1 ? history.back() : (location.hash = '#/notices') }, icon('arrow-left')));
  root.append(head);

  async function showInList() {
    const m = await import('./notices.js');
    m.presetFilters({ q: name, showClosed: true, sort: 'NEWEST' });
    location.hash = '#/notices';
  }

  if (!name) return;
  const holder = h('div', { style: { display: 'contents' } }, h('div', { class: 'skeleton', style: { borderRadius: 'var(--r-lg)', height: '96px' } }));
  root.append(holder);

  let s;
  let podiumStage = null;
  try {
    s = await api('/api/orgs' + qs({ name }));
  } catch (e) {
    holder.replaceChildren(h('div', { class: 'card' }, h('h3', {}, '기관 정보를 불러오지 못했어요'), h('p', { class: 'sub' }, e.message)));
    return;
  }

  const kpi = (k, v, unit, sub) => h('div', { class: 'kpi' }, h('div', { class: 'k' }, k), h('div', { class: 'v' }, v, unit ? h('small', {}, unit) : ''), sub ? h('div', { class: 'muted', style: { fontSize: '13px' } }, sub) : '');
  const awardsCard = h('section', { class: 'card' }, h('div', { class: 'card-title' }, h('h2', {}, '낙찰 이력')), h('div', { class: 'skeleton', style: { borderRadius: '12px', height: '56px' } }));

  holder.replaceChildren(
    h('div', { class: 'org-kpis' },
      kpi('모은 공고', s.notices.toLocaleString('ko-KR'), '건'),
      kpi('지금 열린 공고', s.openNotices.toLocaleString('ko-KR'), '건'),
      kpi('우리 영업', s.deals.length.toLocaleString('ko-KR'), '건', `진행 중 ${s.activeDeals}건`),
      kpi('수주율', pct(s.winRate), '', `수주 ${s.won} · 탈락 ${s.lost}`)),
    h('div', { class: 'grid k2' },
      h('section', { class: 'card' }, h('div', { class: 'card-title' }, h('h2', {}, '연도별 공고')),
        s.byYear.length ? bars(s.byYear, '건', r => r.key + '년') : h('p', { class: 'sub' }, '아직 모은 공고가 없어요')),
      h('section', { class: 'card' }, h('div', { class: 'card-title' }, h('h2', {}, '분야별 공고')),
        s.byCategory.length ? bars(s.byCategory, '건', r => r.key) : h('p', { class: 'sub' }, '아직 모은 공고가 없어요'))),
    h('section', { class: 'card' },
      h('div', { class: 'card-title' }, h('h2', {}, '우리 영업 이력'), h('span', { class: 'muted', style: { fontSize: '13px' } }, '최근 바뀐 순')),
      s.deals.length ? h('div', { class: 'mini-list' }, s.deals.map(d => h('button', { class: 'mini-row', onclick: () => openNotice(d.noticeId) },
        h('span', { class: 'title' }, d.title),
        h('span', { class: 'r' }, d.bidAmount ? money(d.bidAmount) : ''),
        h('span', { class: 'sub-line' }, h('span', { class: 'status-pill st-' + d.status }, d.statusLabel), d.assigneeName || '담당 없음', '·', relTime(d.updatedAt)))))
        : h('div', { class: 'calm' }, icon('inbox'), '이 기관과는 아직 영업한 적이 없어요')),
    awardsCard,
    h('section', { class: 'card' },
      h('div', { class: 'card-title' }, h('h2', {}, '최근 공고'), h('span', { class: 'muted', style: { fontSize: '13px' } }, `최근 ${s.recent.length}건`)),
      s.recent.length ? h('div', { class: 'mini-list' }, s.recent.map(n => {
        const dd = dday(n.deadlineAt);
        return h('button', { class: 'mini-row', onclick: () => openNotice(n.id) },
          h('span', { class: 'title' }, n.title),
          h('span', { class: 'r' + (n.amount ? '' : ' muted') }, money(n.amount)),
          h('span', { class: 'sub-line' }, h('span', { class: 'dday ' + dd.tone, style: { height: '22px', minWidth: '0' } }, dd.label),
            n.sourceLabel, '·', '공고 ' + fmtDay(n.postedAt), n.dealStatusLabel ? h('span', { class: 'status-pill st-' + n.dealStatus }, n.dealStatusLabel) : ''));
      })) : h('div', { class: 'calm' }, icon('inbox'), '이 이름으로 모은 공고가 없어요. 이름이 조금 다르게 적혔을 수 있어요')));

  // 낙찰 이력: /api/awards(작업자 A, 기관 이름이 들어간 것) + /api/awards/stats. 아직 없으면(404) 차분한 빈 화면
  try {
    const [awards, st] = await Promise.all([api('/api/awards' + qs({ org: name, limit: 20 })),
      api('/api/awards/stats' + qs({ org: name })).catch(() => null)]);
    const list = Array.isArray(awards) ? awards : [];
    const winners = st?.topWinners || [];
    const top = winners.slice(0, 3);
    awardsCard.replaceChildren(h('div', { class: 'card-title' }, h('h2', {}, '낙찰 이력'),
      st?.count ? h('span', { class: 'muted', style: { fontSize: '13px' } }, `모은 낙찰 ${st.count.toLocaleString('ko-KR')}건 · 평균 낙찰률 ${ratePct(st.avgRate)}`) : ''),
      top.length ? podiumBand(top) : '',
      winners.length > 3 ? winnersTable(winners) : '',
      list.length ? h('div', { class: 'mini-list' }, list.map(a => h(a.noticeId ? 'button' : 'div', {
        class: 'mini-row', style: a.noticeId ? null : { cursor: 'default' }, onclick: a.noticeId ? () => openNotice(a.noticeId) : null },
        h('span', { class: 'title' }, a.title),
        h('span', { class: 'r' }, money(a.amount)),
        h('span', { class: 'sub-line' }, h('strong', { style: { color: 'var(--text)' } }, a.winner || '낙찰자 미정'),
          a.rate !== null && a.rate !== undefined ? `· 낙찰률 ${ratePct(a.rate)}` : '', a.bidders ? `· ${a.bidders}곳 참여` : '', a.openedAt ? `· 개찰 ${fmtDay(a.openedAt)}` : ''))))
        : h('div', { class: 'calm' }, icon('trophy'), '이 기관의 낙찰 정보는 아직 없어요'));
    if (top.length) {
      const stageEl = awardsCard.querySelector('.podium-stage');
      requestAnimationFrame(() => { if (stageEl?.isConnected) podiumStage = podium(stageEl, top.length); });
    }
  } catch (e) {
    const preparing = e instanceof ApiError && (e.status === 404 || e.status === 501);
    awardsCard.replaceChildren(h('div', { class: 'card-title' }, h('h2', {}, '낙찰 이력')),
      h('div', { class: 'calm' }, icon('trophy'), preparing ? '낙찰 정보는 준비 중이에요' : '낙찰 정보를 불러오지 못했어요. 잠시 뒤 다시 열어 주세요'));
  }
  return () => { podiumStage?.dispose(); document.querySelectorAll('.panel, .scrim').forEach(x => x.remove()); };
}

/** 자주 따낸 곳 1~3위: 3D 시상대(왼쪽, 작게) + 옆 HTML 순위 칸(이름·건수·합계 금액) */
function podiumBand(top) {
  return h('div', { class: 'scene-band podium-band', role: 'group', 'aria-label': '자주 따낸 곳' },
    h('div', { class: 'stage podium-stage', 'aria-hidden': 'true' }),
    h('ol', { class: 'podium-list' }, top.map((w, i) => h('li', {},
      h('span', { class: 'rank r' + (i + 1) }, (i + 1) + '위'),
      h('strong', { title: w.winner }, w.winner),
      h('span', { class: 'num' }, `${w.count.toLocaleString('ko-KR')}건 · ${money(w.amount)}`)))));
}

/** 자주 따낸 곳 10위까지 표 */
function winnersTable(list) {
  return h('div', { class: 'winners' }, h('h3', {}, `자주 따낸 곳 ${list.length}위까지`),
    h('div', { class: 'table-wrap' }, h('table', { class: 'table' },
      h('thead', {}, h('tr', {}, h('th', {}, '순위'), h('th', {}, '업체'), h('th', { class: 'r' }, '낙찰'), h('th', { class: 'r' }, '합계 금액'))),
      h('tbody', {}, list.map((w, i) => h('tr', {}, h('td', { class: 'num' }, i + 1), h('td', {}, w.winner),
        h('td', { class: 'r' }, w.count.toLocaleString('ko-KR') + '건'), h('td', { class: 'r' }, money(w.amount))))))));
}
