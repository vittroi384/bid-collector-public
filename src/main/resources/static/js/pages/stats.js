// 통계: 3D 단계 막대 머리, 수주율, 단계별 수·머문 날, 분야별, 달별.
import { api } from '../api.js';
import { h, pct, pageHead, compactEmpty } from '../ui.js';
import { stageBars } from '../three/scenes.js';
import { winGauge } from '../three/more.js';

const STAGE_COLOR = { INTEREST: 0xf04452, REVIEW: 0xf08c00, SUBMITTED: 0x3182f6, WON: 0x03a66a, LOST: 0x8b95a1, DROPPED: 0xc9ced4 };
const SERIES = [['deals', '새 영업', '#3182f6'], ['submitted', '제출', '#f08c00'], ['won', '수주', '#03a66a']];
const SVGNS = 'http://www.w3.org/2000/svg';

function s(tag, attrs = {}, ...kids) {
  const el = document.createElementNS(SVGNS, tag);
  for (const [k, v] of Object.entries(attrs)) el.setAttribute(k, v);
  kids.forEach(k => el.append(k instanceof Node ? k : document.createTextNode(String(k))));
  return el;
}

/** 달별 묶은 막대(한 축). 막대마다 마우스를 올리면 값이 보이고, 아래 표로도 볼 수 있다. */
function monthChart(months, W) {
  const H = 240, L = 32, B = 28, T = 12;
  const max = Math.max(1, ...months.flatMap(m => SERIES.map(([k]) => m[k])));
  const step = Math.max(1, Math.ceil(max / 4));
  const top = step * 4;
  const gw = (W - L) / months.length;
  const bw = Math.min(14, (gw - 10) / SERIES.length);
  const y = v => T + (H - T - B) * (1 - v / top);
  const svg = s('svg', { viewBox: `0 0 ${W} ${H}`, role: 'img', 'aria-label': '달별 새 영업·제출·수주 수' });
  for (let i = 0; i <= 4; i++) {
    const v = step * i;
    svg.append(s('line', { x1: L, x2: W, y1: y(v), y2: y(v), stroke: '#eef0f3', 'stroke-width': 1 }),
      s('text', { x: L - 8, y: y(v) + 4, 'text-anchor': 'end', 'font-size': 11, fill: '#8b95a1' }, v));
  }
  months.forEach((m, i) => {
    const x0 = L + i * gw + (gw - bw * SERIES.length - 2 * (SERIES.length - 1)) / 2;
    SERIES.forEach(([k, label, color], j) => {
      const v = m[k];
      const hh = Math.max(v ? 2 : 0, y(0) - y(v));
      const x = x0 + j * (bw + 2);
      const r = Math.min(4, bw / 2, hh);
      // 위쪽만 둥글게(바닥에 붙은 쪽은 각지게)
      const d = `M${x},${y(0)} V${y(0) - hh + r} Q${x},${y(0) - hh} ${x + r},${y(0) - hh} H${x + bw - r} Q${x + bw},${y(0) - hh} ${x + bw},${y(0) - hh + r} V${y(0)} Z`;
      if (v) svg.append(s('path', { d, fill: color }, s('title', {}, `${m.month} ${label} ${v}건`)));
    });
    if (gw < 34 && i % 2 === 0 && i !== months.length - 1) return;   // 좁으면 달 이름은 하나 걸러
    svg.append(s('text', { x: L + i * gw + gw / 2, y: H - 8, 'text-anchor': 'middle', 'font-size': 11, fill: '#8b95a1' }, Number(m.month.slice(5)) + '월'));
  });
  return svg;
}

function categoryCard(st) {
  return h('section', { class: 'card' },
    h('div', { class: 'card-title' }, h('h2', {}, '분야별')),
    st.categories.length ? h('div', { class: 'table-wrap' }, h('table', { class: 'table' },
      h('thead', {}, h('tr', {}, h('th', {}, '분야'), h('th', { class: 'r' }, '공고'), h('th', { class: 'r' }, '영업'), h('th', { class: 'r' }, '수주'), h('th', { class: 'r' }, '수주율'))),
      h('tbody', {}, st.categories.map(c => h('tr', {}, h('td', {}, c.category), h('td', { class: 'r' }, c.notices.toLocaleString('ko-KR')),
        h('td', { class: 'r' }, c.deals), h('td', { class: 'r' }, c.won), h('td', { class: 'r' }, pct(c.winRate)))))))
      : h('p', { class: 'muted' }, '분야로 나뉜 공고가 아직 없어요'));
}

export async function render(root) {
  const disposers = [];
  let st;
  try {
    st = await api('/api/stats');
  } catch (e) {
    root.append(pageHead('통계'), compactEmpty('통계를 불러오지 못했어요. ' + e.message));
    return;
  }
  const totalDeals = st.stages.reduce((a, x) => a + x.count, 0);
  root.append(pageHead('통계', '수주율은 수주 ÷ (수주 + 탈락)이에요. 포기는 넣지 않아요'));
  if (!totalDeals) {
    root.append(compactEmpty('아직 영업 기록이 없어요. 공고에 하트를 누르고 단계를 옮기면 여기에 쌓여요',
      h('a', { class: 'btn primary', href: '#/notices' }, '공고 보러 가기')));
    root.append(categoryCard(st));
    return () => {};
  }

  // 3D 단계 기둥: 단계별 수(데이터)를 보여 주는 띠
  const stage = h('div', { class: 'stage bars-stage', role: 'img', tabindex: '0',
    'aria-label': '단계별 영업 수 3D 기둥: ' + st.stages.map(x => `${x.label} ${x.count}`).join(', ') + '. 왼쪽·오른쪽 화살표로 돌릴 수 있어요' },
    h('span', { class: 'stage-hint', 'aria-hidden': 'true' }, '끌어서 돌려 보세요'));
  root.append(h('section', { class: 'scene-band', 'aria-label': '단계별 영업 수' },
    h('div', { class: 'band-head' }, '단계별 영업', h('span', { class: 'muted' }, `전체 ${totalDeals}건 · 진행 중 ${st.activeDeals}건`)), stage));
  requestAnimationFrame(() => {
    if (stage.isConnected) disposers.push(stageBars(stage, st.stages.map(x => ({ label: x.label, count: x.count, color: STAGE_COLOR[x.status] }))).dispose);
  });

  const maxStage = Math.max(1, ...st.stages.map(x => x.count));
  const hex = n => '#' + n.toString(16).padStart(6, '0');
  const gaugeStage = h('div', { class: 'stage gauge-stage', 'aria-hidden': 'true' });
  const decided = st.won + st.lost;
  const gaugeCard = (h('section', { class: 'card gauge-card', 'aria-label': '수주율' },
    decided ? gaugeStage : '',
    h('div', { class: 'gauge-copy' },
      h('div', { class: 'k' }, '수주율'),
      decided ? h('div', { class: 'v num' }, pct(st.winRate)) : '',
      h('p', { class: 'sub' }, decided ? `결과가 난 ${decided}건 가운데 ${st.won}건을 따냈어요` : '아직 결과가 난 영업이 없어요. 수주나 탈락이 나오면 여기에 보여요'),
      decided && h('div', { class: 'gauge-legend' },
        h('span', {}, h('i', { style: { background: 'var(--green)' } }), `수주 ${st.won}`),
        h('span', {}, h('i', { style: { background: '#e9edf2', boxShadow: 'inset 0 0 0 1px #c9ced4' } }), `탈락 ${st.lost}`)))));
  if (decided) requestAnimationFrame(() => { if (gaugeStage.isConnected) disposers.push(winGauge(gaugeStage, st.winRate).dispose); });

  root.append(h('div', { class: 'grid k2' }, gaugeCard,
    h('section', { class: 'card' },
      h('div', { class: 'card-title' }, h('h2', {}, '단계별'), h('span', { class: 'muted', style: { fontSize: '13px' } }, '평균 머문 날')),
      st.stages.map(x => h('div', { class: 'bar-row' },
        h('span', { class: 'status-pill st-' + x.status, style: { justifySelf: 'start' } }, x.label),
        h('div', { class: 'bar-track' }, h('div', { class: 'bar-fill', style: { width: (x.count / maxStage * 100) + '%', background: hex(STAGE_COLOR[x.status]) } })),
        h('span', { class: 'num', style: { textAlign: 'right', fontWeight: 700 } }, x.count),
        h('span', { class: 'num muted', style: { textAlign: 'right' } }, x.avgDays == null ? '-' : x.avgDays + '일'))))));
  root.append(categoryCard(st));

  const tableView = h('details', {}, h('summary', {}, '표로 보기'), h('div', { class: 'table-wrap', style: { marginTop: '10px' } }, h('table', { class: 'table' },
    h('thead', {}, h('tr', {}, h('th', {}, '달'), h('th', { class: 'r' }, '새 공고'), ...SERIES.map(([, l]) => h('th', { class: 'r' }, l)), h('th', { class: 'r' }, '탈락'))),
    h('tbody', {}, st.months.map(m => h('tr', {}, h('td', {}, m.month), h('td', { class: 'r' }, m.notices), ...SERIES.map(([k]) => h('td', { class: 'r' }, m[k])), h('td', { class: 'r' }, m.lost)))))));
  const chartBox = h('div', { class: 'chart' });
  root.append(h('section', { class: 'card' },
    h('div', { class: 'card-title' }, h('h2', {}, '최근 12달'),
      h('div', { class: 'legend' }, SERIES.map(([, l, c]) => h('span', {}, h('i', { style: { background: c } }), l)))),
    chartBox,
    tableView));
  // 글자 크기가 화면 폭 따라 커지지 않게 실제 폭으로 그린다
  const drawChart = () => chartBox.replaceChildren(monthChart(st.months, Math.max(300, chartBox.clientWidth)));
  drawChart();
  const ro = new ResizeObserver(() => { if (Math.abs(chartBox.clientWidth - (chartBox.firstChild?.viewBox.baseVal.width || 0)) > 8) drawChart(); });
  ro.observe(chartBox);
  disposers.push(() => ro.disconnect());

  return () => disposers.forEach(d => d());
}
