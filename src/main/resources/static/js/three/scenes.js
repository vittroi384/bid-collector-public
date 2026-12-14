// 3D 장면들. 모두 mountStage 위에서 돈다(멈춤·움직임 줄이기·정리는 stage.js 가 맡음).
import { THREE, mountStage, roundedBox, softLights, reducedMotion, dragRotate } from './stage.js';
import { h } from '../ui.js';

export const C = {
  blue: 0x3182f6, sky: 0x6fb1ff, navy: 0x1b64da, green: 0x03b26c, orange: 0xffa24c,
  red: 0xf04452, purple: 0x8a6cf8, yellow: 0xffc342, white: 0xffffff, gray: 0xd8dde3,
};

export const FONT = '"Pretendard Variable", Pretendard, system-ui, sans-serif';

function rr(ctx, x, y, w, hh, r) {
  ctx.beginPath();
  ctx.roundRect ? ctx.roundRect(x, y, w, hh, r) : ctx.rect(x, y, w, hh);
}

/** 공고 카드 앞면 그림(캔버스 → 텍스처). 실제 공고가 아닌 꾸밈용 글귀만 쓴다. */
export function cardTexture({ dday = 'D-3', tone = '#f04452', toneBg = '#ffeeee', tag = '강원제한', tag2 = '소액수의', lines = 3 }) {
  const cv = document.createElement('canvas');
  cv.width = 512; cv.height = 340;
  const g = cv.getContext('2d');
  g.fillStyle = '#ffffff';
  g.fillRect(0, 0, cv.width, cv.height);
  g.font = `700 34px ${FONT}`;
  g.fillStyle = toneBg; rr(g, 36, 34, 112, 54, 14); g.fill();
  g.fillStyle = tone; g.textBaseline = 'middle'; g.textAlign = 'center';
  g.fillText(dday, 92, 62);
  g.textAlign = 'left';
  for (let i = 0; i < lines; i++) {
    g.fillStyle = i === 0 ? '#191f28' : '#e5e8eb';
    rr(g, 36, 118 + i * 44, i === 0 ? 400 : 330 - i * 50, 24, 12); g.fill();
  }
  g.font = `700 26px ${FONT}`;
  const pill = (x, text, bg, fg) => {
    const w = g.measureText(text).width + 36;
    g.fillStyle = bg; rr(g, x, 262, w, 46, 12); g.fill();
    g.fillStyle = fg; g.fillText(text, x + 18, 286);
    return x + w + 12;
  };
  let x = pill(36, tag, '#e8f3ff', '#3182f6');
  if (tag2) pill(x, tag2, '#e5f8ef', '#03a66a');
  const tex = new THREE.CanvasTexture(cv);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.anisotropy = 4;
  return tex;
}

export function noticeCard(opts, scale = 1) {
  const group = new THREE.Group();
  const w = 3.2 * scale, hh = 2.12 * scale, d = 0.16 * scale;
  const body = new THREE.Mesh(roundedBox(w, hh, d, 0.22 * scale),
    new THREE.MeshPhysicalMaterial({ color: 0xffffff, roughness: 0.35, clearcoat: 0.6, clearcoatRoughness: 0.3 }));
  const face = new THREE.Mesh(new THREE.PlaneGeometry(w * 0.9, hh * 0.86),
    new THREE.MeshBasicMaterial({ map: cardTexture(opts), toneMapped: false }));
  face.position.z = d / 2 + 0.002;
  group.add(body, face);
  return group;
}

export const glossy = (color, extra = {}) => new THREE.MeshPhysicalMaterial({ color, roughness: 0.22, metalness: 0.05, clearcoat: 1, clearcoatRoughness: 0.15, ...extra });

function pointerTilt(container) {
  const p = { x: 0, y: 0, tx: 0, ty: 0 };
  const move = e => {
    const r = container.getBoundingClientRect();
    p.tx = ((e.clientX - r.left) / r.width - 0.5) * 2;
    p.ty = ((e.clientY - r.top) / r.height - 0.5) * 2;
  };
  window.addEventListener('pointermove', move, { passive: true });
  p.step = k => { p.x += (p.tx - p.x) * k; p.y += (p.ty - p.y) * k; };
  p.dispose = () => window.removeEventListener('pointermove', move);
  return p;
}

/** 로그인 첫 화면: 떠다니는 공고 카드·구슬·고리, 마우스를 따라 살짝 기운다. */
export function loginHero(container) {
  container.dataset.scene = 'login-hero';
  return mountStage(container, ({ scene, camera }) => {
    softLights(scene);
    camera.position.set(0, 0, 16);
    const world = new THREE.Group();
    scene.add(world);
    const items = [];
    const add = (obj, x, y, z, rot = [0, 0, 0], amp = 0.25, speed = 0.8) => {
      obj.position.set(x, y, z);
      obj.rotation.set(...rot);
      obj.userData = { base: obj.position.clone(), rot: obj.rotation.clone(), amp, speed, phase: Math.random() * 6.28 };
      world.add(obj);
      items.push(obj);
      return obj;
    };
    add(noticeCard({ dday: 'D-3', tag: '강원제한', tag2: '소액수의' }, 1.25), -1.2, 1.2, 1.2, [-0.12, 0.38, 0.06], 0.22, 0.7);
    add(noticeCard({ dday: 'D-9', tone: '#3182f6', toneBg: '#e8f3ff', tag: 'AI교육', tag2: null }, 1.05), 2.6, -1.2, -0.6, [0.1, -0.32, -0.08], 0.28, 0.9);
    add(noticeCard({ dday: '오늘', tone: '#f08c00', toneBg: '#fff3e0', tag: '영상제작', tag2: '강원' }, 0.9), -3.6, -2.4, -1.6, [0.18, 0.5, 0.12], 0.3, 1.1);
    add(new THREE.Mesh(new THREE.SphereGeometry(1.15, 48, 48), glossy(C.blue)), 3.6, 2.6, -1.4, [0, 0, 0], 0.35, 0.6);
    add(new THREE.Mesh(new THREE.TorusGeometry(0.9, 0.3, 32, 64), glossy(C.orange)), -4.4, 2.9, -2.2, [0.9, 0.3, 0], 0.3, 0.8);
    add(new THREE.Mesh(new THREE.SphereGeometry(0.42, 32, 32), glossy(C.green)), 1.2, -3.4, 0.8, [0, 0, 0], 0.4, 1.3);
    add(new THREE.Mesh(new THREE.SphereGeometry(0.3, 32, 32), glossy(C.purple)), -0.4, 3.9, -2.5, [0, 0, 0], 0.4, 1.0);
    add(new THREE.Mesh(roundedBox(1.1, 1.1, 1.1, 0.28), glossy(C.sky)), 4.8, -3.6, -2.8, [0.5, 0.6, 0], 0.3, 0.7);
    add(new THREE.Mesh(new THREE.TorusGeometry(0.5, 0.17, 24, 48), glossy(C.yellow, { metalness: 0.3 })), 0.6, 0.0, 3.6, [1.2, 0, 0.4], 0.25, 1.2);
    const tilt = pointerTilt(container);
    return {
      stillTime: 1.2,
      resize(w, hh) {
        // 좁은 화면이면 뒤로 물러나 다 보이게, 물건들은 위쪽(글귀 위)으로
        camera.position.z = w / hh < 1 ? 22 : w / hh < 1.4 ? 18 : 16;
        camera.position.y = w / hh > 0.9 && w / hh < 1.4 ? -2.2 : 0;
      },
      update(t) {
        tilt.step(0.05);
        world.rotation.y = tilt.x * 0.18 + Math.sin(t * 0.15) * 0.06;
        world.rotation.x = tilt.y * 0.12;
        for (const o of items) {
          const u = o.userData;
          o.position.y = u.base.y + Math.sin(t * u.speed + u.phase) * u.amp;
          o.rotation.y = u.rot.y + Math.sin(t * u.speed * 0.6 + u.phase) * 0.15;
          o.rotation.z = u.rot.z + Math.cos(t * u.speed * 0.5 + u.phase) * 0.06;
        }
      },
      dispose: () => tilt.dispose(),
    };
  });
}

/** 공고 목록 머리: 부채꼴로 펼쳐진 카드 더미와 그 둘레를 도는 구슬. */
export function headerCards(container) {
  container.dataset.scene = 'header-cards';
  return mountStage(container, ({ scene, camera }) => {
    softLights(scene);
    camera.position.set(0, 0.2, 13);
    const fan = new THREE.Group();
    scene.add(fan);
    const specs = [
      { dday: 'D-12', tone: '#3182f6', toneBg: '#e8f3ff', tag: 'SW사업', tag2: null },
      { dday: 'D-6', tone: '#f08c00', toneBg: '#fff3e0', tag: '행사운영', tag2: '강원' },
      { dday: 'D-2', tag: '강원제한', tag2: '소액수의' },
    ];
    const cards = specs.map((s, i) => {
      const c = noticeCard(s, 1);
      c.userData.i = i;
      fan.add(c);
      return c;
    });
    const orbit = new THREE.Group();
    scene.add(orbit);
    const balls = [C.blue, C.green, C.orange, C.purple].map((col, i) => {
      const m = new THREE.Mesh(new THREE.SphereGeometry(i === 0 ? 0.42 : 0.26, 32, 32), glossy(col));
      m.userData.a = (i / 4) * Math.PI * 2;
      orbit.add(m);
      return m;
    });
    return {
      stillTime: 1.6,
      resize(w, hh) { const a = w / hh; camera.position.z = a < 1.2 ? 16 : a > 2.2 ? 8.2 : 10.5; },
      update(t) {
        const open = Math.min(1, t / 1.2);
        const ease = 1 - Math.pow(1 - open, 3);
        cards.forEach(c => {
          const k = c.userData.i - 1;
          c.position.set(k * 1.25 * ease, Math.sin(t * 0.9 + k) * 0.12 - k * 0.15, k * 0.35);
          c.rotation.set(-0.15, -0.35 + Math.sin(t * 0.4) * 0.08, -k * 0.16 * ease);
        });
        fan.rotation.y = Math.sin(t * 0.3) * 0.12;
        balls.forEach((b, i) => {
          const a = b.userData.a + t * (0.5 + i * 0.08);
          b.position.set(Math.cos(a) * 3.4, Math.sin(a * 1.3) * 1.1, Math.sin(a) * 1.6);
        });
      },
    };
  });
}


/** 글자 판(스프라이트). 3D 안에서 늘 카메라를 본다. heightWorld = 3D 에서의 높이 */
export function textSprite(text, { fg = '#191f28', bg = 'rgba(255,255,255,0.94)', size = 44, weight = 700, heightWorld = 0.42, pad = 18 } = {}) {
  const cv = document.createElement('canvas');
  const g = cv.getContext('2d');
  g.font = `${weight} ${size}px ${FONT}`;
  const tw = Math.ceil(g.measureText(text).width);
  cv.width = tw + pad * 2;
  cv.height = Math.ceil(size * 1.5);
  g.font = `${weight} ${size}px ${FONT}`;
  if (bg) { g.fillStyle = bg; rr(g, 0, 0, cv.width, cv.height, cv.height / 2); g.fill(); }
  g.fillStyle = fg; g.textBaseline = 'middle'; g.textAlign = 'center';
  g.fillText(text, cv.width / 2, cv.height / 2 + 1);
  const tex = new THREE.CanvasTexture(cv);
  tex.colorSpace = THREE.SRGBColorSpace;
  const sp = new THREE.Sprite(new THREE.SpriteMaterial({ map: tex, depthTest: false, depthWrite: false, toneMapped: false }));
  sp.scale.set(heightWorld * cv.width / cv.height, heightWorld, 1);
  sp.renderOrder = 10;
  return sp;
}

/** 빛 번짐(가운데가 밝은 동그라미) 그림 */
export function glowTexture(color = '#ffffff') {
  const cv = document.createElement('canvas');
  cv.width = cv.height = 128;
  const g = cv.getContext('2d');
  const gr = g.createRadialGradient(64, 64, 0, 64, 64, 64);
  gr.addColorStop(0, color);
  gr.addColorStop(0.35, color + '88');
  gr.addColorStop(1, color + '00');
  g.fillStyle = gr;
  g.fillRect(0, 0, 128, 128);
  const tex = new THREE.CanvasTexture(cv);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

export function glowSprite(color, scale = 2) {
  const sp = new THREE.Sprite(new THREE.SpriteMaterial({ map: glowTexture(color), blending: THREE.AdditiveBlending, depthWrite: false, transparent: true, toneMapped: false }));
  sp.scale.set(scale, scale, 1);
  return sp;
}

/**
 * 통계 머리: 단계별 딜 수를 3D 기둥으로. 끌어서 돌려 볼 수 있다(손을 떼면 관성, 안 만지면 살살 흔들림).
 * counts = [{label, count, color}]
 */
export function stageBars(container, counts) {
  container.dataset.scene = 'stage-bars';
  return mountStage(container, ({ scene, camera, invalidate }) => {
    softLights(scene, { key: 2.4 });
    camera.position.set(0, 3.4, 12.5);
    const look = () => camera.lookAt(0, 1.5, 0);
    look();
    const max = Math.max(1, ...counts.map(c => c.count));
    const g = new THREE.Group();
    scene.add(g);
    const gap = 1.35;
    const base = new THREE.Mesh(roundedBox(counts.length * gap + 0.9, 2.4, 0.3, 0.5),
      new THREE.MeshPhysicalMaterial({ color: 0xffffff, roughness: 0.5, clearcoat: 0.4 }));
    base.rotation.x = -Math.PI / 2;
    base.position.y = -0.15;
    g.add(base);
    const hex = n => '#' + n.toString(16).padStart(6, '0');
    const bars = counts.map((c, i) => {
      const hgt = 0.25 + (c.count / max) * 3.6;
      const geo = roundedBox(0.84, hgt, 0.84, 0.2);
      geo.translate(0, hgt / 2, 0);
      const m = new THREE.Mesh(geo, glossy(c.color));
      const x = (i - (counts.length - 1) / 2) * gap;
      m.position.x = x;
      m.scale.y = 0.001;
      g.add(m);
      const num = textSprite(String(c.count), { fg: hex(c.color), size: 56, heightWorld: 0.78 });
      num.position.set(x, 0.2, 0);
      g.add(num);
      const lab = textSprite(c.label, { fg: '#191f28', size: 44, weight: 700, heightWorld: 0.58, bg: 'rgba(255,255,255,0.94)' });
      lab.position.set(x, -0.35, 0.95);
      g.add(lab);
      return { m, num, hgt };
    });
    const drag = dragRotate(container, g, { onChange: invalidate });
    drag.pitch = 0;
    return {
      stillTime: 3,
      resize(w, hh) { const a = w / hh; camera.position.z = a < 1.3 ? 16 : a > 2.2 ? 10.5 : 12.5; look(); },
      update(t, dt) {
        bars.forEach((b, i) => {
          const k = Math.min(1, Math.max(0, (t - i * 0.12) / 0.9));
          const s = Math.max(0.001, 1 - Math.pow(1 - k, 3) + Math.sin(t * 1.4 + i) * 0.015 * k);
          b.m.scale.y = s;
          b.num.position.y = b.hgt * s + 0.55;
          b.num.material.opacity = k;
        });
        if (!drag.touched) drag.yaw = Math.sin(t * 0.35) * 0.35 - 0.1;
        drag.step(dt);
      },
      dispose: () => drag.dispose(),
    };
  });
}

/** 빈 화면: 빈 받은편지함(서류함)이 놓인 책상. 종이비행기가 한 바퀴씩 돌다 내려앉지 못하고 다시 난다. */
export function emptyScene(container) {
  container.dataset.scene = 'empty';
  return mountStage(container, ({ scene, camera }) => {
    softLights(scene);
    camera.position.set(0, 3.0, 10.5);
    camera.lookAt(0, 0, 0);
    const desk = new THREE.Mesh(roundedBox(7.4, 3.6, 0.34, 0.5), new THREE.MeshPhysicalMaterial({ color: 0xf6efe6, roughness: 0.55, clearcoat: 0.4 }));
    desk.rotation.x = -Math.PI / 2;
    desk.position.y = -1.3;
    scene.add(desk);
    // 서류함: 바닥 + 벽 네 개(속이 빈 것이 보이게 앞벽은 낮게)
    const tray = new THREE.Group();
    const trayMat = glossy(C.sky);
    const part = (w, hh, d, x, y, z) => { const m = new THREE.Mesh(roundedBox(w, hh, d, Math.min(w, hh, d) * 0.45), trayMat); m.position.set(x, y, z); tray.add(m); };
    part(2.8, 0.16, 2.0, 0, 0, 0);
    part(2.8, 0.9, 0.16, 0, 0.45, -0.92);
    part(2.8, 0.5, 0.16, 0, 0.25, 0.92);
    part(0.16, 0.9, 2.0, -1.32, 0.45, 0);
    part(0.16, 0.9, 2.0, 1.32, 0.45, 0);
    tray.position.set(-0.6, -1.05, -0.2);
    tray.rotation.y = 0.22;
    scene.add(tray);
    // 머그잔
    const mug = new THREE.Group();
    const cup = new THREE.Mesh(new THREE.CylinderGeometry(0.42, 0.36, 0.9, 32), glossy(C.orange));
    const handle = new THREE.Mesh(new THREE.TorusGeometry(0.24, 0.07, 12, 24), glossy(C.orange));
    handle.position.x = 0.46;
    mug.add(cup, handle);
    mug.position.set(2.5, -0.68, 0.2);
    scene.add(mug);
    // 종이비행기(삼각형 두 장)
    const planeGeo = new THREE.BufferGeometry();
    planeGeo.setAttribute('position', new THREE.Float32BufferAttribute([
      0, 0, 0.9, -0.55, 0, -0.5, 0, 0.05, -0.3,
      0, 0, 0.9, 0, 0.05, -0.3, 0.55, 0, -0.5,
      0, 0, 0.9, 0, 0.05, -0.3, 0, -0.22, -0.4,
    ], 3));
    planeGeo.computeVertexNormals();
    const plane = new THREE.Mesh(planeGeo, new THREE.MeshStandardMaterial({ color: 0xffffff, roughness: 0.5, side: THREE.DoubleSide }));
    scene.add(plane);
    const glass = new THREE.Group();
    const ring = new THREE.Mesh(new THREE.TorusGeometry(0.55, 0.11, 24, 48), glossy(C.blue));
    const lens = new THREE.Mesh(new THREE.CircleGeometry(0.55, 40), new THREE.MeshPhysicalMaterial({ color: 0xcfe4ff, transparent: true, opacity: 0.45, roughness: 0.05, clearcoat: 1 }));
    const hd = new THREE.Mesh(new THREE.CapsuleGeometry(0.11, 0.7, 8, 16), glossy(C.navy));
    hd.position.set(0.62, -0.62, 0);
    hd.rotation.z = Math.PI / 4;
    glass.add(ring, lens, hd);
    scene.add(glass);
    const prev = new THREE.Vector3();
    return {
      stillTime: 1.3,
      update(t) {
        const a = t * 0.9;
        prev.copy(plane.position);
        plane.position.set(Math.cos(a) * 2.6 - 0.3, 0.9 + Math.sin(a * 2) * 0.35, Math.sin(a) * 1.3);
        const nx = Math.cos(a + 0.05) * 2.6 - 0.3, nz = Math.sin(a + 0.05) * 1.3, ny = 0.9 + Math.sin((a + 0.05) * 2) * 0.35;
        plane.lookAt(nx, ny, nz);
        plane.rotateZ(-0.35);
        glass.position.set(-0.6 + Math.sin(t * 0.7) * 0.5, 0.2 + Math.sin(t * 1.5) * 0.12, 0.1);
        glass.rotation.set(-0.5, Math.sin(t * 0.7) * 0.4, Math.sin(t * 0.6) * 0.15);
        mug.rotation.y = Math.sin(t * 0.5) * 0.3;
      },
    };
  });
}

/** 빈 화면 블록: 3D + 문구 + (있으면) 버튼. dispose 는 돌려준 함수로. */
export function emptyState(title, body, action) {
  const stage = h('div', { class: 'stage' });
  const el = h('div', { class: 'empty' }, stage, h('h3', {}, title), body && h('p', {}, body), action);
  let s = null;
  let gone = false;
  requestAnimationFrame(() => { if (!gone && el.isConnected) s = emptyScene(stage); });
  return { el, dispose: () => { gone = true; s?.dispose(); } };
}

/** 수주 축하: 큰 트로피가 솟고, 뒤로 빛줄기가 돌고, 색종이가 두 번 터진다. 움직임 줄이기면 멈춘 한 장 + 문구. */
export function celebrate(title = '수주했어요!', sub = '') {
  const stage = h('div', { class: 'stage' });
  const overlay = h('div', { class: 'celebrate', role: 'status', 'aria-live': 'polite' }, stage,
    h('div', { class: 'msg' }, h('strong', {}, title), sub && h('span', { class: 'sub' }, sub)));
  document.body.append(overlay);
  const DURATION = 4.2;
  let s;
  let done = false;
  const finish = () => {
    if (done) return;
    done = true;
    overlay.classList.add('out');
    setTimeout(() => { s?.dispose(); overlay.remove(); }, 420);
  };
  overlay.addEventListener('click', finish, { once: true });
  stage.dataset.scene = 'celebrate';
  s = mountStage(stage, ({ scene, camera }) => {
    softLights(scene, { key: 2.6 });
    camera.position.set(0, 1.8, 18);
    const gold = new THREE.MeshPhysicalMaterial({ color: C.yellow, metalness: 0.55, roughness: 0.22, clearcoat: 1 });
    const trophy = new THREE.Group();
    const pts = [];
    for (let i = 0; i <= 12; i++) {
      const y = i / 12;
      pts.push(new THREE.Vector2(0.15 + Math.sin(y * Math.PI * 0.5) * 1.15, y * 1.9));
    }
    const cup = new THREE.Mesh(new THREE.LatheGeometry(pts, 48), gold);
    cup.material.side = THREE.DoubleSide;
    cup.position.y = 0.6;
    const handleL = new THREE.Mesh(new THREE.TorusGeometry(0.45, 0.1, 16, 32, Math.PI), gold);
    handleL.position.set(-1.25, 1.75, 0);
    handleL.rotation.z = Math.PI / 2;
    const handleR = new THREE.Mesh(handleL.geometry.clone(), gold);
    handleR.position.set(1.25, 1.75, 0);
    handleR.rotation.z = -Math.PI / 2;
    const stem = new THREE.Mesh(new THREE.CylinderGeometry(0.16, 0.24, 0.7, 24), gold);
    stem.position.y = 0.25;
    const base = new THREE.Mesh(roundedBox(1.7, 0.45, 1.7, 0.14), glossy(C.blue));
    base.position.y = -0.25;
    const plinth = new THREE.Mesh(roundedBox(2.3, 0.5, 2.3, 0.16), glossy(C.navy));
    plinth.position.y = -0.7;
    const star = new THREE.Mesh(new THREE.OctahedronGeometry(0.34, 0), gold);
    star.position.y = 3.0;
    trophy.add(cup, handleL, handleR, stem, base, plinth, star);
    trophy.scale.setScalar(1.45);
    trophy.position.y = -9;
    scene.add(trophy);

    // 빛줄기: 가운데에서 뻗는 쐐기 여러 장(더하기 섞기), 천천히 돈다
    const rays = new THREE.Group();
    const RAYS = 14;
    const rayGeo = new THREE.BufferGeometry();
    rayGeo.setAttribute('position', new THREE.Float32BufferAttribute([0, 0, 0, -0.55, 9, 0, 0.55, 9, 0], 3));
    rayGeo.setAttribute('color', new THREE.Float32BufferAttribute([1, 1, 1, 1, 0.85, 0.4, 1, 0.85, 0.4], 3));
    const rayMat = new THREE.MeshBasicMaterial({ vertexColors: true, transparent: true, opacity: 0, blending: THREE.AdditiveBlending, depthWrite: false, side: THREE.DoubleSide, toneMapped: false });
    for (let i = 0; i < RAYS; i++) {
      const r = new THREE.Mesh(rayGeo, rayMat);
      r.rotation.z = (i / RAYS) * Math.PI * 2;
      rays.add(r);
    }
    rays.position.set(0, 3.2, -3);
    const halo = glowSprite('#ffd36b', 9);
    halo.position.set(0, 3.2, -2.5);
    halo.material.opacity = 0;
    scene.add(rays, halo);

    const N = 420;
    const confetti = new THREE.InstancedMesh(new THREE.PlaneGeometry(0.22, 0.13), new THREE.MeshStandardMaterial({ side: THREE.DoubleSide, roughness: 0.6 }), N);
    const palette = [C.blue, C.green, C.orange, C.red, C.purple, C.yellow, C.sky].map(c => new THREE.Color(c));
    const parts = [];
    const m4 = new THREE.Matrix4();
    const q = new THREE.Quaternion();
    const e = new THREE.Euler();
    const one = new THREE.Vector3(1, 1, 1);
    const launch = (c, y, power) => {
      const a = Math.random() * Math.PI * 2;
      const sp = (4 + Math.random() * 7) * power;
      c.p.set(0, y, 0);
      c.v.set(Math.cos(a) * sp * 0.6, (6 + Math.random() * 8) * power, Math.sin(a) * sp * 0.4);
    };
    for (let i = 0; i < N; i++) {
      confetti.setColorAt(i, palette[i % palette.length]);
      const c = {
        p: new THREE.Vector3(0, -20, 0), v: new THREE.Vector3(),
        r: new THREE.Vector3(Math.random() * 6, Math.random() * 6, Math.random() * 6),
        w: new THREE.Vector3(Math.random() * 8 - 4, Math.random() * 8 - 4, Math.random() * 8 - 4),
        wave: i < N * 0.6 ? 0 : 1,
      };
      if (c.wave === 0) launch(c, 0.5, 1);
      parts.push(c);
    }
    scene.add(confetti);
    let simT = 0;
    let second = false;
    const step = dt => {
      simT += dt;
      if (!second && simT > 0.95) {
        // 트로피가 다 올라온 순간 위에서 한 번 더
        second = true;
        parts.forEach(c => { if (c.wave === 1) launch(c, 5.2, 0.8); });
      }
      for (let i = 0; i < N; i++) {
        const c = parts[i];
        c.v.y -= 9.8 * dt;
        c.v.multiplyScalar(1 - 1.1 * dt);
        c.p.addScaledVector(c.v, dt);
        c.r.addScaledVector(c.w, dt);
        e.set(c.r.x, c.r.y, c.r.z);
        q.setFromEuler(e);
        m4.compose(c.p, q, one);
        confetti.setMatrixAt(i, m4);
      }
      confetti.instanceMatrix.needsUpdate = true;
    };
    return {
      stillTime: 1.3,
      resize(w, hh) { camera.position.z = w / hh < 1 ? 27 : 18; },
      update(t, dt) {
        const rise = Math.min(1, t / 0.9);
        trophy.position.y = -9 + (1 - Math.pow(1 - rise, 3)) * 9.8;   // 문구(화면 아래쪽) 위로 올라와 선다
        trophy.rotation.y = t * 1.4;
        star.rotation.y = -t * 3;
        const glow = Math.min(1, Math.max(0, (t - 0.5) / 0.6));
        rayMat.opacity = 0.32 * glow;
        rays.rotation.z = t * 0.25;
        rays.scale.setScalar(0.6 + glow * 0.5 + Math.sin(t * 2) * 0.03);
        halo.material.opacity = 0.8 * glow;
        if (dt === 0) {
          // 움직임 줄이기: t 만큼 한 번에 흘린다(멈춘 한 장)
          while (simT < t) step(1 / 60);
        } else {
          step(dt);
        }
      },
    };
  });
  setTimeout(finish, reducedMotion() ? 2200 : DURATION * 1000);
  return finish;
}
