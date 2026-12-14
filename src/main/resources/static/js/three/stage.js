// 3D 무대 하나의 수명 관리.
// - WebGL 렌더러(=WebGL 컨텍스트)는 앱 전체에 하나만 만든다. 무대마다 2D 캔버스를 두고,
//   공용 렌더러로 그린 그림을 그 캔버스로 옮겨 그린다(drawImage). 화면을 몇 번 옮겨도 컨텍스트는 1개.
// - 화면 밖이거나 탭이 숨겨지면 그리기를 멈춘다(IntersectionObserver + visibilitychange).
// - 움직임 줄이기(prefers-reduced-motion)면 한 장만 그리고 멈춘다.
// - 크기가 바뀌면 다시 맞춘다. dispose() 로 장면의 GPU 자원(모양·재질·그림)을 돌려준다.
import * as THREE from '/vendor/three/three.module.js';

export { THREE };

const motionQuery = matchMedia('(prefers-reduced-motion: reduce)');
export const reducedMotion = () => motionQuery.matches;

// ---- 공용 렌더러 ----
let shared;            // { renderer, w, h, pr } | null(WebGL 없음)
function sharedRenderer() {
  if (shared !== undefined) return shared;
  try {
    const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true, powerPreference: 'low-power' });
    renderer.outputColorSpace = THREE.SRGBColorSpace;
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = 1.05;
    renderer.setClearColor(0x000000, 0);
    renderer.setScissorTest(true);
    shared = { renderer, w: 0, h: 0, pr: 0 };
    window.__glRenderers = (window.__glRenderers || 0) + 1;
  } catch {
    shared = null;
  }
  return shared;
}

export function webglAvailable() {
  return !!sharedRenderer();
}

/** 공용 렌더러 버퍼가 w×h(CSS px)를 담을 만큼 크게. 줄이지는 않는다(자꾸 다시 만들지 않게). */
function ensureSize(w, hgt, pr) {
  const s = shared;
  if (w <= s.w && hgt <= s.h && pr === s.pr) return;
  s.w = Math.max(s.w, w);
  s.h = Math.max(s.h, hgt);
  s.pr = pr;
  s.renderer.setPixelRatio(pr);
  s.renderer.setSize(s.w, s.h, false);
}

// 확인용: 지금 살아 있는 무대와 그린 장 수, 공용 렌더러의 GPU 자원 수 (Playwright 로 멈춤·새는 것 확인)
window.__stages = window.__stages || new Set();
window.__glMemory = () => shared ? { ...shared.renderer.info.memory, contexts: window.__glRenderers || 0 } : null;

function disposeObject(o) {
  o.geometry?.dispose?.();
  const m = o.material;
  for (const x of Array.isArray(m) ? m : m ? [m] : []) {
    for (const v of Object.values(x)) if (v && v.isTexture) v.dispose();
    x.dispose();
  }
  o.dispose?.();   // InstancedMesh 등
}

/**
 * @param container 캔버스를 넣을 요소(크기는 CSS 가 정함)
 * @param build ({THREE, scene, camera, renderer, container, invalidate}) => ({ update(t, dt), resize?(), dispose?(), stillTime? })
 * @returns { info, dispose(), api, invalidate() }  api = build 가 돌려준 것(장면을 바깥에서 바꿀 때)
 */
export function mountStage(container, build, { fov = 35, z = 10, maxFrames = Infinity, onDone, maxPixelRatio = 2 } = {}) {
  const sh = sharedRenderer();
  if (!sh) {
    container.classList.add('no-webgl');
    return { dispose() {}, invalidate() {}, api: {}, info: { frames: 0, running: false } };
  }
  const renderer = sh.renderer;
  const canvas = document.createElement('canvas');
  canvas.setAttribute('aria-hidden', 'true');
  // 그림이 상자 크기를 밀어 올리지 않게: 상자 높이 → 그림 크기 → 상자 높이 … 로 끝없이 커지던 것(12-14 로그인 화면) 막기.
  // .stage 클래스가 없는 상자(로그인 hero 등)에서도 같게 동작하도록 CSS 가 아니라 여기서 정한다.
  canvas.style.cssText = 'position:absolute;inset:0;width:100%;height:100%;display:block;pointer-events:none';
  if (getComputedStyle(container).position === 'static') container.style.position = 'relative';
  const ctx2d = canvas.getContext('2d');
  container.prepend(canvas);

  const scene = new THREE.Scene();
  const camera = new THREE.PerspectiveCamera(fov, 1, 0.1, 200);
  camera.position.set(0, 0, z);

  const info = { frames: 0, running: false, name: container.dataset.scene || '' };
  let w = 1, hgt = 1;
  let visible = true;
  let raf = 0;
  let last = 0;
  let t = 0;
  let disposed = false;
  let pending = 0;   // 움직임이 멈춰 있을 때 한 장만 다시 그리기

  function draw() {
    const pr = Math.min(devicePixelRatio || 1, maxPixelRatio);
    ensureSize(w, hgt, pr);
    renderer.setViewport(0, 0, w, hgt);
    renderer.setScissor(0, 0, w, hgt);
    renderer.render(scene, camera);
    const pw = Math.round(w * sh.pr), ph = Math.round(hgt * sh.pr);
    if (canvas.width !== pw || canvas.height !== ph) { canvas.width = pw; canvas.height = ph; }
    ctx2d.clearRect(0, 0, pw, ph);
    // GL 은 아래에서 위로 센다: 쓴 칸은 버퍼의 왼쪽 아래
    ctx2d.drawImage(renderer.domElement, 0, renderer.domElement.height - ph, pw, ph, 0, 0, pw, ph);
    info.frames++;
  }

  const api = build({ THREE, scene, camera, renderer, container, invalidate: () => invalidate() }) || {};

  function size() {
    w = Math.max(1, Math.round(container.clientWidth));
    hgt = Math.max(1, Math.round(container.clientHeight));
    camera.aspect = w / hgt;
    camera.updateProjectionMatrix();
    api.resize?.(w, hgt, camera);
  }

  function frame(now) {
    raf = 0;
    if (disposed) return;
    const dt = last ? Math.min(0.05, (now - last) / 1000) : 0.016;
    last = now;
    t += dt;
    api.update?.(t, dt);
    draw();
    if (info.frames >= maxFrames) { info.running = false; onDone?.(); return; }
    schedule();
  }

  function shouldRun() {
    return !disposed && visible && !document.hidden && !reducedMotion();
  }

  function schedule() {
    info.running = shouldRun();
    if (info.running && !raf) raf = requestAnimationFrame(frame);
  }

  function still() {
    // 움직임 줄이기: 마지막 모습(t 를 충분히 보낸 상태) 한 장
    api.update?.(api.stillTime ?? 2, 0);
    draw();
  }

  /** 바깥에서 장면을 바꿨을 때. 돌고 있으면 다음 장에 반영되고, 멈춰 있으면 한 장만 다시 그린다. */
  function invalidate() {
    if (disposed || info.running || pending) return;
    pending = requestAnimationFrame(() => {
      pending = 0;
      if (disposed || info.running) return;
      if (reducedMotion()) still(); else { api.update?.(t, 0); draw(); }
    });
  }

  function wake() {
    if (raf) { cancelAnimationFrame(raf); raf = 0; }
    last = 0;
    if (reducedMotion()) { info.running = false; still(); return; }
    schedule();
  }

  const ro = new ResizeObserver(() => { size(); if (!info.running) { if (reducedMotion()) still(); else draw(); } });
  ro.observe(container);
  const io = new IntersectionObserver(es => { visible = es[es.length - 1].isIntersecting; wake(); });
  io.observe(container);
  const onVis = () => wake();
  document.addEventListener('visibilitychange', onVis);
  motionQuery.addEventListener('change', onVis);

  size();
  wake();
  window.__stages.add(info);

  return {
    info,
    api,
    invalidate,
    dispose() {
      if (disposed) return;
      disposed = true;
      if (raf) cancelAnimationFrame(raf);
      if (pending) cancelAnimationFrame(pending);
      ro.disconnect();
      io.disconnect();
      document.removeEventListener('visibilitychange', onVis);
      motionQuery.removeEventListener('change', onVis);
      api.dispose?.();
      scene.traverse(disposeObject);
      canvas.width = canvas.height = 0;
      canvas.remove();
      window.__stages.delete(info);
    },
  };
}

/** 모서리가 둥근 판(공고 카드·막대에 씀) */
export function roundedBox(w, h, d, r) {
  const s = new THREE.Shape();
  const x = -w / 2, y = -h / 2;
  s.moveTo(x + r, y);
  s.lineTo(x + w - r, y); s.quadraticCurveTo(x + w, y, x + w, y + r);
  s.lineTo(x + w, y + h - r); s.quadraticCurveTo(x + w, y + h, x + w - r, y + h);
  s.lineTo(x + r, y + h); s.quadraticCurveTo(x, y + h, x, y + h - r);
  s.lineTo(x, y + r); s.quadraticCurveTo(x, y, x + r, y);
  const bevel = Math.min(r * 0.5, d * 0.45);
  const g = new THREE.ExtrudeGeometry(s, { depth: d - bevel * 2, bevelEnabled: true, bevelThickness: bevel, bevelSize: bevel * 0.9, bevelSegments: 4, curveSegments: 8 });
  g.translate(0, 0, -(d - bevel * 2) / 2);
  g.computeVertexNormals();
  return g;
}

export function softLights(scene, { key = 2.2, fill = 0.9, sky = 0xffffff, ground = 0xdfe6f2 } = {}) {
  scene.add(new THREE.HemisphereLight(sky, ground, 1.6));
  const k = new THREE.DirectionalLight(0xffffff, key);
  k.position.set(4, 6, 8);
  scene.add(k);
  const f = new THREE.DirectionalLight(0xcfe0ff, fill);
  f.position.set(-6, -2, 4);
  scene.add(f);
}

/** 3D 점 → 무대 안 화면 좌표(px). HTML 이름표를 붙일 때 쓴다. */
const _v = new THREE.Vector3();
export function toScreen(obj, camera, w, hgt, out = {}) {
  obj.getWorldPosition(_v);
  _v.project(camera);
  out.x = (_v.x * 0.5 + 0.5) * w;
  out.y = (-_v.y * 0.5 + 0.5) * hgt;
  out.z = _v.z;
  return out;
}

/** 손가락·마우스로 끌어 돌리기(직접 만든 OrbitControls 비슷한 것). 세로 스크롤은 막지 않는다(touch-action: pan-y). */
export function dragRotate(el, target, { minX = -0.15, maxX = 0.6, onChange } = {}) {
  const st = { yaw: target.rotation.y, pitch: target.rotation.x, vy: 0, dragging: false, touched: false };
  let px = 0, py = 0, id = null;
  el.style.touchAction = 'pan-y';
  el.classList.add('draggable-3d');
  const down = e => { id = e.pointerId; px = e.clientX; py = e.clientY; st.dragging = true; st.touched = true; st.vy = 0; el.setPointerCapture?.(id); el.classList.add('grabbing'); };
  const move = e => {
    if (!st.dragging || e.pointerId !== id) return;
    const dx = (e.clientX - px) / Math.max(200, el.clientWidth) * Math.PI * 1.4;
    const dy = (e.clientY - py) / Math.max(160, el.clientHeight) * 1.2;
    px = e.clientX; py = e.clientY;
    st.yaw += dx; st.vy = dx;
    if (e.pointerType === 'mouse') st.pitch = Math.min(maxX, Math.max(minX, st.pitch + dy));
    onChange?.();
  };
  const up = e => { if (e.pointerId !== id) return; st.dragging = false; id = null; el.classList.remove('grabbing'); };
  const key = e => {
    if (e.key === 'ArrowLeft') st.yaw -= 0.2; else if (e.key === 'ArrowRight') st.yaw += 0.2; else return;
    st.touched = true; e.preventDefault(); onChange?.();
  };
  el.addEventListener('pointerdown', down);
  el.addEventListener('pointermove', move);
  el.addEventListener('pointerup', up);
  el.addEventListener('pointercancel', up);
  el.addEventListener('keydown', key);
  st.step = dt => {
    if (!dt) st.vy = 0;   // 멈춘 한 장(움직임 줄이기)에는 관성 없음
    if (!st.dragging && Math.abs(st.vy) > 0.0001) { st.yaw += st.vy; st.vy *= Math.pow(0.04, dt); }
    target.rotation.y = st.yaw;
    target.rotation.x = st.pitch;
  };
  st.dispose = () => {
    el.removeEventListener('pointerdown', down);
    el.removeEventListener('pointermove', move);
    el.removeEventListener('pointerup', up);
    el.removeEventListener('pointercancel', up);
    el.removeEventListener('keydown', key);
  };
  return st;
}
