// 수집 현황: 출처 행성(3D) + 출처별 마지막 수집 결과 표. 관리자는 "지금 수집".
import { api } from '../api.js';
import { h, icon, toast, relTime, fmtDate, s2bNote, pageHead, compactEmpty } from '../ui.js';
import { sourceOrbit } from '../three/more.js';

const STATUS = {
  SUCCESS: ['성공', 'ok'], FAILED: ['실패', 'fail'], SKIPPED: ['건너뜀', 'skip'], RUNNING: ['수집 중', 'run'],
};

const STALE_MS = 24 * 3600 * 1000;

export async function render(root, ctx) {
  let poll = null;
  const isAdmin = ctx.me.role === 'ADMIN';
  const runBtn = isAdmin && h('button', { class: 'btn primary', onclick: run }, icon('play', 'sm'), '지금 수집');
  root.append(pageHead('수집 현황', '6시간마다(0·6·12·18시) 출처를 하나씩 돌아요. 인증키가 없는 출처는 건너뛰어요', runBtn));
  const emptyWrap = h('div', {});
  // 3D 띠: 출처 행성이 핵 둘레를 돈다. 글(출처 표)은 띠 아래에 따로
  const orbitStage = h('div', { class: 'stage orbit-stage', role: 'img' });
  const orbitNote = h('span', { class: 'band-status', 'aria-live': 'polite' });
  const band = h('section', { class: 'scene-band', 'aria-label': '출처별 수집 상태 그림', hidden: true }, orbitStage,
    h('div', { class: 'band-foot' },
      h('div', { class: 'legend' }, [['성공', 'var(--green)'], ['실패', 'var(--red)'], ['건너뜀', '#b0b8c1'], ['기록 없음', '#d8dde3'], ['수집 중', 'var(--primary)']]
        .map(([l, c]) => h('span', {}, h('i', { style: { background: c, borderRadius: '50%' } }), l))),
      orbitNote));
  let orbit = null;
  const tbody = h('tbody', {});
  const table = h('section', { class: 'card flush', 'aria-label': '출처별 수집 결과' }, h('div', { class: 'table-wrap' },
    h('table', { class: 'table src-table' },
      h('thead', {}, h('tr', {}, h('th', {}, '출처'), h('th', {}, '상태'), h('th', { class: 'r' }, '받음'), h('th', { class: 'r' }, '새로'),
        h('th', { class: 'r' }, '바뀜'), h('th', { class: 'r' }, '모은 공고'), h('th', {}, '마지막 성공'), h('th', { class: 'msg-col' }, '메시지'))),
      tbody)));
  root.append(band, emptyWrap, table, s2bNote());

  function drawOrbit(st) {
    const show = st.running || st.sources.some(s => s.last);
    band.hidden = !show;
    const counts = { SUCCESS: 0, FAILED: 0, SKIPPED: 0 };
    st.sources.forEach(s => { if (s.last && s.last.status in counts) counts[s.last.status]++; });
    orbitStage.setAttribute('aria-label', `출처 ${st.sources.length}곳: 성공 ${counts.SUCCESS}, 실패 ${counts.FAILED}, 건너뜀 ${counts.SKIPPED}`);
    orbitNote.textContent = st.running ? '수집하고 있어요. 새 공고가 가운데로 모여요' : `출처 ${st.sources.length}곳 · 성공 ${counts.SUCCESS} · 실패 ${counts.FAILED} · 건너뜀 ${counts.SKIPPED}`;
    orbitNote.classList.toggle('live', st.running);
    if (!show) { orbit?.dispose(); orbit = null; return; }
    if (orbit) orbit.api.set?.(st.sources, st.running);
    else requestAnimationFrame(() => { if (!orbit && orbitStage.isConnected && !band.hidden) orbit = sourceOrbit(orbitStage, st.sources, st.running); });
  }

  async function run() {
    runBtn.disabled = true;
    try {
      const r = await api('/api/collect/run', { method: 'POST' });
      toast(r.message);
      load();
    } catch (e) { toast(e.message, 'err'); runBtn.disabled = false; }
  }

  function row(s) {
    const l = s.last;
    const [label, tone] = l ? STATUS[l.status] || [l.status, 'skip'] : ['기록 없음', 'none'];
    // 꺼 둔(건너뜀) 출처가 아닌데 24시간 넘게 성공이 없으면 알림(목록 화면 관리자 띠와 같은 기준)
    const stale = l && !['SKIPPED', 'FAILED'].includes(l.status) && (!s.lastSuccessAt || Date.now() - new Date(s.lastSuccessAt) > STALE_MS);
    const msg = l?.status === 'FAILED' ? l.message : stale ? (s.lastSuccessAt ? '24시간 넘게 성공한 수집이 없어요' : '아직 성공한 수집이 없어요')
      : l?.status === 'SKIPPED' ? l.message : '';
    const n = v => l ? v.toLocaleString('ko-KR') : '-';
    return h('tr', { class: (l?.status === 'FAILED' || stale) ? 'warn' : '' },
      h('td', { class: 'src-name' }, s.label),
      h('td', {}, h('span', { class: 'st-chip ' + tone }, label)),
      h('td', { class: 'r' }, n(l?.fetched ?? 0)), h('td', { class: 'r' }, n(l?.inserted ?? 0)), h('td', { class: 'r' }, n(l?.updated ?? 0)),
      h('td', { class: 'r muted' }, s.notices.toLocaleString('ko-KR')),
      h('td', { class: 'when', title: s.lastSuccessAt ? fmtDate(s.lastSuccessAt, true) : '' }, s.lastSuccessAt ? relTime(s.lastSuccessAt) : '없음'),
      h('td', { class: 'msg msg-col' + (l?.status === 'FAILED' || stale ? ' bad' : '') }, msg || ''));
  }

  async function load() {
    let st;
    try { st = await api('/api/collect/status'); } catch (e) { toast(e.message, 'err'); return; }
    if (runBtn) {
      runBtn.disabled = st.running;
      runBtn.replaceChildren(icon(st.running ? 'loader-circle' : 'play', 'sm'), st.running ? '수집하고 있어요' : '지금 수집');
    }
    const any = st.sources.some(s => s.last);
    emptyWrap.replaceChildren(any || st.running ? '' : compactEmpty(isAdmin ? '아직 수집 기록이 없어요. 지금 수집을 누르거나 다음 정기 수집을 기다려 주세요' : '아직 수집 기록이 없어요. 다음 정기 수집(6시간마다)이 돌면 여기에 보여요'));
    tbody.replaceChildren(...st.sources.map(row));
    // 메시지가 하나도 없으면 빈 칸을 접는다
    table.classList.toggle('no-msg', ![...tbody.querySelectorAll('td.msg')].some(td => td.textContent));
    drawOrbit(st);
    clearTimeout(poll);
    if (st.running) poll = setTimeout(load, 3000);
  }

  await load();
  return () => { clearTimeout(poll); orbit?.dispose(); };
}
