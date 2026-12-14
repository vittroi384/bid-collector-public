// 파이프라인 카드 움직임(CSS 3D + Web Animations, WebGL 아님).
// - 단계 옮기기: 카드가 뒤집히며 포물선을 그려 새 칸으로 날아간다(뒷면에 새 단계 이름)
// - 탈락: 카드가 살며시 앞으로 기울며 떨어지고 사라진다
// 움직임 줄이기면 아무것도 하지 않는다.
import { h } from './ui.js';
import { reducedMotion } from './three/stage.js';

/** el(카드)을 target(칸 또는 단계 탭)으로. 끝나면 resolve. */
export function flyCard(el, target, { label = '', status = '', fall = false } = {}) {
  if (!el || !el.isConnected || reducedMotion() || !el.animate) return Promise.resolve();
  const from = el.getBoundingClientRect();
  if (!from.width) return Promise.resolve();
  const front = el.cloneNode(true);
  front.removeAttribute('id');
  front.classList.add('face', 'front');
  const back = h('div', { class: 'face back' }, h('span', { class: 'status-pill st-' + status }, label));
  const inner = h('div', { class: 'fly-inner' }, front, back);
  const ghost = h('div', { class: 'fly-ghost', 'aria-hidden': 'true', style: {
    left: from.left + 'px', top: from.top + 'px', width: from.width + 'px', height: from.height + 'px' } }, inner);
  document.body.append(ghost);
  el.style.visibility = 'hidden';
  const done = () => { ghost.remove(); el.style.visibility = ''; };

  let anim;
  if (fall) {
    anim = inner.animate([
      { transform: 'translate3d(0,0,0) rotateX(0deg) rotateZ(0deg)', opacity: 1 },
      { transform: 'translate3d(4px,26px,-30px) rotateX(28deg) rotateZ(-3deg)', opacity: 0.85, offset: 0.4 },
      { transform: 'translate3d(14px,150px,-140px) rotateX(70deg) rotateZ(-9deg)', opacity: 0 },
    ], { duration: 950, easing: 'cubic-bezier(.45,0,.85,.55)', fill: 'forwards' });
  } else {
    const to = target?.getBoundingClientRect();
    if (!to || !to.width) { done(); return Promise.resolve(); }
    const dx = to.left + to.width / 2 - (from.left + from.width / 2);
    // 칸이면 머리 바로 아래, 탭이면 탭 가운데
    const ty = to.height > 120 ? to.top + 40 + from.height / 2 : to.top + to.height / 2;
    const dy = ty - (from.top + from.height / 2);
    const lift = -Math.min(160, 70 + Math.abs(dx) * 0.15);
    anim = inner.animate([
      { transform: 'translate3d(0,0,0) rotateY(0deg) scale(1)', offset: 0 },
      { transform: `translate3d(${dx * 0.5}px,${dy * 0.5 + lift}px,140px) rotateY(180deg) scale(1.06)`, offset: 0.5 },
      { transform: `translate3d(${dx}px,${dy}px,0) rotateY(360deg) scale(0.7)`, offset: 1 },
    ], { duration: 820, easing: 'cubic-bezier(.3,.1,.3,1)', fill: 'forwards' });
    // 투명도는 바깥 상자에(3D 를 품은 상자에 opacity 를 주면 앞뒤 면이 납작해져 뒤집힌 글자가 보인다)
    ghost.animate([{ opacity: 1, offset: 0.7 }, { opacity: 0.2 }], { duration: 820, fill: 'forwards' });
  }
  return anim.finished.then(done, done);
}
