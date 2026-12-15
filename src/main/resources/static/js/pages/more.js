// 좁은 화면의 "더보기": 아래 메뉴에 못 넣은 화면과 로그아웃.
import { h, icon, initials } from '../ui.js';

export async function render(root, ctx) {
  const me = ctx.me;
  const link = (href, ic, label) => h('a', { class: 'nav-item', href }, icon(ic), h('span', { style: { flex: 1 } }, label), icon('chevron-right', 'sm'));
  root.append(
    h('section', { class: 'card', style: { display: 'flex', gap: '12px', alignItems: 'center' } },
      h('span', { class: 'avatar', style: { width: '44px', height: '44px', fontSize: '16px' } }, initials(me.displayName)),
      h('div', {}, h('h2', {}, me.displayName), h('div', { class: 'muted', style: { fontSize: '14px' } }, me.username, ' · ', me.role === 'ADMIN' ? '관리자' : '영업팀'))),
    h('section', { class: 'card', style: { padding: '8px' } },
      link('#/keywords', 'tags', '키워드'),
      link('#/collect', 'database', '수집 현황'),
      me.role === 'ADMIN' && link('#/activity', 'history', '활동 기록'),
      me.role === 'ADMIN' && link('#/users', 'users', '사용자 관리'),
      me.role === 'ADMIN' && link('#/company', 'building-2', '회사 정보·보고'),
      me.role === 'ADMIN' && h('a', { class: 'nav-item', href: '/grafana/', target: '_blank', rel: 'noopener' }, icon('external-link'), h('span', { style: { flex: 1 } }, '서버 감시'), icon('chevron-right', 'sm')),
      h('button', { class: 'nav-item', style: { width: '100%', border: 0, background: 'none', cursor: 'pointer' }, onclick: ctx.logout }, icon('log-out'), h('span', { style: { flex: 1, textAlign: 'left' } }, '로그아웃'))));
}
