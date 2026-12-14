// 화면별 3D 장면 2차(2026-12-14): 수집 행성, 수주율 고리, 3일 안 마감 띠, 낙찰 시상대, 불러오는 중.
// 모두 공용 렌더러(stage.js) 위에서 돈다: 화면 밖·숨은 탭이면 멈춤, 움직임 줄이기면 멈춘 한 장.
import { THREE, mountStage, roundedBox, softLights, toScreen } from './stage.js';
import { C, glossy, textSprite, glowSprite, noticeCard, cardTexture } from './scenes.js';
import { h } from '../ui.js';

/** 3D 너비를 화면 칸에 맞추기: 카메라 거리 dist 에서 보이는 반폭 */
const halfWidthAt = (camera, dist) => Math.tan(THREE.MathUtils.degToRad(camera.fov / 2)) * dist * camera.aspect;

// ---------------------------------------------------------------- 수집 현황: 출처 행성
export const SOURCE_COLOR = { SUCCESS: C.green, FAILED: C.red, SKIPPED: 0xb0b8c1, RUNNING: C.blue, NONE: 0xd8dde3 };

/**
 * 가운데 핵(모은 공고) 둘레를 출처 행성이 돈다. 색 = 마지막 수집 결과. 수집 중이면 행성에서 공고 카드가 핵으로 날아든다.
 * 이름표는 HTML(.orbit-label)로 행성 옆에 붙인다(글자가 또렷하게).
 * 돌려준 api.set(sources, running) 으로 새 상태를 넣는다.
 */
export function sourceOrbit(container, sources, running) {
  container.dataset.scene = 'source-orbit';
  const labelLayer = h('div', { class: 'orbit-labels', 'aria-hidden': 'true' });
  container.append(labelLayer);
  return mountStage(container, ({ scene, camera, invalidate }) => {
    softLights(scene, { key: 2.4 });
    const world = new THREE.Group();
    scene.add(world);

    // 핵: 반짝이는 공 + 빛 번짐 + 도는 고리
    const core = new THREE.Mesh(new THREE.SphereGeometry(0.95, 48, 48), glossy(C.blue, { emissive: 0x0a2a66, emissiveIntensity: 0.35 }));
    const coreGlow = glowSprite('#6fb1ff', 4.2);
    const coreRing = new THREE.Mesh(new THREE.TorusGeometry(1.45, 0.05, 12, 96), glossy(C.sky));
    coreRing.rotation.x = Math.PI / 2.3;
    world.add(coreGlow, core, coreRing);

    // 궤도 두 줄(안·밖), 행성 반은 안, 반은 밖
    const orbits = [{ rx: 3.0, rz: 2.0, speed: 0.22 }, { rx: 5.2, rz: 3.1, speed: -0.14 }];
    const orbitLines = orbits.map(o => {
      const pts = [];
      for (let i = 0; i <= 128; i++) { const a = i / 128 * Math.PI * 2; pts.push(new THREE.Vector3(Math.cos(a) * o.rx, 0, Math.sin(a) * o.rz)); }
      const line = new THREE.LineLoop(new THREE.BufferGeometry().setFromPoints(pts), new THREE.LineBasicMaterial({ color: 0x9fb4d1, transparent: true, opacity: 0.45 }));
      world.add(line);
      return line;
    });
    let stretch = 1;   // 넓은 화면이면 궤도를 옆으로 늘린다

    let planets = [];
    const planetGeo = new THREE.SphereGeometry(0.36, 32, 32);
    function build(list) {
      planets.forEach(p => { world.remove(p.group); p.mat.dispose(); p.glow.material.map.dispose(); p.glow.material.dispose(); p.ring?.geometry.dispose(); p.label.remove(); });
      const half = Math.ceil(list.length / 2);
      planets = list.map((s, i) => {
        const inner = i < half;
        const idx = inner ? i : i - half;
        const n = inner ? half : list.length - half;
        const group = new THREE.Group();
        const mat = glossy(0xffffff);
        const ball = new THREE.Mesh(planetGeo, mat);
        const glow = glowSprite('#ffffff', 1.6);
        glow.material.opacity = 0;
        group.add(glow, ball);
        let ring = null;
        if (i % 3 === 1) {   // 몇 개는 고리를 달아 행성답게
          ring = new THREE.Mesh(new THREE.TorusGeometry(0.56, 0.04, 8, 48), mat);
          ring.rotation.x = Math.PI / 2.4;
          group.add(ring);
        }
        world.add(group);
        const label = h('span', { class: 'orbit-label' }, s.label);
        labelLayer.append(label);
        return { s, group, mat, ball, glow, ring, label, orbit: orbits[inner ? 0 : 1], phase: idx / n * Math.PI * 2 + (inner ? 0 : 0.4), status: '', scr: {} };
      });
    }
    function paint(list) {
      planets.forEach((p, i) => {
        p.s = list[i];
        const st = p.s.last?.status || 'NONE';
        p.status = st;
        p.mat.color.setHex(SOURCE_COLOR[st] ?? SOURCE_COLOR.NONE);
        p.glow.material.color.setHex(st === 'FAILED' ? 0xff6b78 : st === 'RUNNING' ? 0x6fb1ff : 0xffffff);
        p.label.className = 'orbit-label st-' + st;
      });
    }

    // 날아드는 공고 카드: 모양·그림은 하나를 같이 쓴다
    const tex = cardTexture({ dday: 'NEW', tone: '#3182f6', toneBg: '#e8f3ff', tag: '공고', tag2: null });
    const proto = noticeCard({ dday: 'NEW' }, 0.34);
    proto.children[1].material.map.dispose();
    proto.children[1].material.map = tex;
    const POOL = 16;
    const flyers = Array.from({ length: POOL }, () => {
      const c = new THREE.Group();
      proto.children.forEach(ch => c.add(new THREE.Mesh(ch.geometry, ch.material).copy(ch, false)));
      c.visible = false;
      world.add(c);
      return { c, t0: 0, from: new THREE.Vector3(), ctrl: new THREE.Vector3(), live: false, spin: 0 };
    });
    let isRunning = running;
    let nextSpawn = 0;
    let gulp = 0;

    function spawn(t, at = null) {
      const f = flyers.find(x => !x.live);
      if (!f) return;
      const pool = planets.filter(p => p.status !== 'SKIPPED');
      const p = (pool.length ? pool : planets)[Math.floor(Math.random() * (pool.length || planets.length))];
      if (!p) return;
      f.from.copy(p.group.position);
      f.ctrl.copy(f.from).multiplyScalar(0.5);
      f.ctrl.y += 1.8;
      f.t0 = at ?? t;
      f.live = true;
      f.spin = (Math.random() - 0.5) * 6;
      f.c.visible = true;
    }

    function placeFlyer(f, k) {
      // 두 점 사이 휘어진 길(2차 베지에), 핵에 가까울수록 작아진다
      const a = 1 - k;
      f.c.position.set(
        a * a * f.from.x + 2 * a * k * f.ctrl.x,
        a * a * f.from.y + 2 * a * k * f.ctrl.y,
        a * a * f.from.z + 2 * a * k * f.ctrl.z);
      f.c.scale.setScalar(Math.max(0.05, 1 - k * 0.85));
      f.c.rotation.set(-0.3, k * f.spin, Math.sin(k * 6) * 0.3);
    }

    function layout(t) {
      planets.forEach(p => {
        const a = p.phase + t * p.orbit.speed;
        p.group.position.set(Math.cos(a) * p.orbit.rx * stretch, Math.sin(t * 1.3 + p.phase) * 0.12, Math.sin(a) * p.orbit.rz);
        p.ball.rotation.y = t * 0.8;
        const pulse = p.status === 'RUNNING' ? 0.6 + Math.sin(t * 6) * 0.4 : p.status === 'FAILED' ? 0.45 + Math.sin(t * 2.4) * 0.2 : 0;
        p.glow.material.opacity = pulse;
      });
      orbitLines.forEach(l => { l.scale.x = stretch; });
    }

    let W = 1, H = 1;
    const coreEdge = new THREE.Object3D();
    coreEdge.position.set(1.3, 0, 0);
    world.add(coreEdge);
    const cs = {}, ce = {};
    function labels() {
      const narrow = W < 560;
      toScreen(core, camera, W, H, cs);
      toScreen(coreEdge, camera, W, H, ce);
      const coreR = Math.hypot(ce.x - cs.x, ce.y - cs.y);
      planets.forEach(p => toScreen(p.group, camera, W, H, p.scr));
      // 앞쪽 행성 이름표부터 자리를 잡는다. 아래 → 위 → 오른쪽 → 왼쪽 중 이미 놓인 이름표·핵과 안 겹치는 곳, 없으면 숨김
      const placed = [{ x: cs.x - coreR, y: cs.y - coreR, w: coreR * 2, h: coreR * 2 }];
      const hit = r => r.x < 2 || r.y < 2 || r.x + r.w > W - 2 || r.y + r.h > H - 2
        || placed.some(o => r.x < o.x + o.w + 4 && o.x < r.x + r.w + 4 && r.y < o.y + o.h + 2 && o.y < r.y + r.h + 2);
      [...planets].sort((a, b) => b.group.position.z - a.group.position.z).forEach(p => {
        if (!p.lw) { p.lw = p.label.offsetWidth; p.lh = p.label.offsetHeight; }
        const { x, y } = p.scr;
        const w = p.lw, hh = p.lh;
        const front = p.group.position.z;
        const cands = [[x - w / 2, y + 14], [x - w / 2, y - 14 - hh], [x + 16, y - hh / 2], [x - 16 - w, y - hh / 2]];
        const spot = (narrow && front < -0.4) ? null : cands.map(([cx, cy]) => ({ x: cx, y: cy, w, h: hh })).find(r => !hit(r));
        if (spot) placed.push(spot);
        p.label.style.transform = spot ? `translate(${Math.round(spot.x)}px, ${Math.round(spot.y)}px)` : p.label.style.transform;
        p.label.style.opacity = spot ? Math.max(0.75, Math.min(1, 0.9 + front / 6)).toFixed(2) : '0';
        p.label.style.zIndex = String(Math.round(50 + front * 10));
      });
    }

    build(sources);
    paint(sources);
    world.rotation.x = 0.08;
    return {
      stillTime: 2.2,
      set(list, run) {
        if (list.length !== planets.length) build(list);
        paint(list);
        isRunning = run;
        invalidate();
      },
      resize(w, hh) {
        W = w; H = hh;
        const a = w / hh;
        stretch = Math.min(2.3, Math.max(1, a / 1.7));
        // 밖 궤도가 다 보이게(옆·위아래 둘 다) 거리 맞추기
        const needHalfW = 5.2 * stretch + 1.2;
        const tanH = Math.tan(THREE.MathUtils.degToRad(camera.fov / 2));
        const dist = Math.max(needHalfW / (tanH * a), 3.4 / tanH);
        camera.position.set(0, dist * 0.5, dist);
        camera.lookAt(0, -0.35, 0);
      },
      update(t, dt) {
        layout(t);
        core.rotation.y = t * 0.4;
        coreRing.rotation.z = t * 0.6;
        gulp = Math.max(0, gulp - (dt || 0) * 2.5);
        const beat = (isRunning ? 0.06 * Math.sin(t * 5) : 0.02 * Math.sin(t * 1.5)) + gulp * 0.18;
        core.scale.setScalar(1 + beat);
        coreGlow.material.opacity = isRunning ? 0.95 : 0.55;
        coreGlow.scale.setScalar(4.2 * (1 + beat * 1.5));
        const DUR = 1.3;
        if (dt === 0) {
          // 멈춘 한 장: 수집 중이면 날아오는 카드 몇 장을 길 위에 세워 둔다
          flyers.forEach(f => { f.live = false; f.c.visible = false; });
          if (isRunning) {
            [0.2, 0.45, 0.7, 0.3, 0.6].forEach((k, i) => {
              const f = flyers[i];
              const p = planets[(i * 3 + 1) % planets.length];
              if (!p) return;
              f.from.copy(p.group.position); f.ctrl.copy(f.from).multiplyScalar(0.5); f.ctrl.y += 1.8; f.spin = 1.5;
              f.c.visible = true;
              placeFlyer(f, k);
            });
          }
        } else {
          if (isRunning && t >= nextSpawn) { spawn(t); nextSpawn = t + 0.28 + Math.random() * 0.2; }
          flyers.forEach(f => {
            if (!f.live) return;
            const k = (t - f.t0) / DUR;
            if (k >= 1) { f.live = false; f.c.visible = false; gulp = 1; return; }
            placeFlyer(f, Math.max(0, k));
          });
        }
        world.rotation.y = Math.sin(t * 0.1) * 0.05;
        world.updateMatrixWorld(true);
        labels();
      },
      dispose() {
        planets.forEach(p => p.label.remove());
        labelLayer.remove();
        tex.dispose();
        proto.traverse(o => { o.geometry?.dispose(); o.material?.dispose?.(); });
      },
    };
  });
}

// ---------------------------------------------------------------- 통계: 수주율 고리
/** 0..1 을 고리로. 고리가 0 에서 채워지고 끝에 구슬이 붙어 돈다. rate 가 null 이면 빈 고리. */
export function winGauge(container, rate) {
  container.dataset.scene = 'win-gauge';
  return mountStage(container, ({ scene, camera }) => {
    softLights(scene, { key: 2.4 });
    camera.position.set(0, 0, 9);
    const g = new THREE.Group();
    scene.add(g);
    const R = 1.75, TUBE = 0.3, RAD = 20, TUB = 160;
    const track = new THREE.Mesh(new THREE.TorusGeometry(R, TUBE * 0.82, RAD, TUB), new THREE.MeshPhysicalMaterial({ color: 0xe9edf2, roughness: 0.6, clearcoat: 0.3 }));
    // 채움 고리: 순서를 "둘레 방향 먼저"로 다시 짜서 drawRange 로 채운다
    const fillGeo = new THREE.TorusGeometry(R, TUBE, RAD, TUB);
    const idx = [];
    for (let i = 1; i <= TUB; i++) {
      for (let j = 1; j <= RAD; j++) {
        const a = (TUB + 1) * j + i - 1, b = (TUB + 1) * (j - 1) + i - 1, c = (TUB + 1) * (j - 1) + i, d = (TUB + 1) * j + i;
        idx.push(a, b, d, b, c, d);
      }
    }
    fillGeo.setIndex(idx);
    const fill = new THREE.Mesh(fillGeo, glossy(C.green, { emissive: 0x013d26, emissiveIntensity: 0.25 }));
    fill.geometry.setDrawRange(0, 0);
    const knob = new THREE.Mesh(new THREE.SphereGeometry(TUBE * 1.25, 32, 32), glossy(0xffffff));
    const knobGlow = glowSprite('#7ee2b0', 1.6);
    // 12시에서 시계 방향으로
    const dial = new THREE.Group();
    dial.add(track, fill, knob, knobGlow);
    dial.rotation.z = -Math.PI / 2;
    dial.scale.x = -1;
    g.add(dial);
    const target = rate == null ? 0 : Math.max(0, Math.min(1, rate));
    knob.visible = knobGlow.visible = target > 0;
    return {
      stillTime: 3,
      resize(w, hh) { camera.position.z = w / hh < 0.9 ? 10.5 : 8.6; },
      update(t) {
        const k = Math.min(1, Math.max(0, (t - 0.2) / 1.4));
        const v = target * (1 - Math.pow(1 - k, 3));
        const segs = Math.round(v * TUB);
        fill.geometry.setDrawRange(0, segs * RAD * 6);
        const ang = v * Math.PI * 2;
        knob.position.set(Math.cos(ang) * R, Math.sin(ang) * R, 0);
        knobGlow.position.copy(knob.position);
        knobGlow.material.opacity = 0.5 + Math.sin(t * 3) * 0.3;
        g.rotation.x = -0.35 + Math.sin(t * 0.6) * 0.08;
        g.rotation.y = Math.sin(t * 0.45) * 0.25;
      },
    };
  });
}

// ---------------------------------------------------------------- 일정: 3일 안 마감 띠
/**
 * days = [{count}] 4칸(오늘·내일·모레·3일 뒤). 마감이 있는 날은 빛나는 보석이 떠오르고, 없는 날은 작은 회색 받침만.
 * 칸 가운데는 HTML 칸(.strip-days)과 같은 자리에 오게 화면 폭으로 맞춘다.
 */
export function deadlineStrip(container, days) {
  container.dataset.scene = 'deadline-strip';
  return mountStage(container, ({ scene, camera }) => {
    softLights(scene, { key: 2.4 });
    // 띠 높이에 맞춰 가까이(보이는 높이 약 2.6): 넓은 화면에서도 보석이 작아지지 않게
    camera.position.set(0, 1.5, 7.6);
    camera.lookAt(0, -0.15, 0);
    const slots = days.map((d, i) => {
      const grp = new THREE.Group();
      const base = new THREE.Mesh(new THREE.CylinderGeometry(0.55, 0.62, 0.14, 40), new THREE.MeshPhysicalMaterial({ color: 0xffffff, roughness: 0.4, clearcoat: 0.5 }));
      base.position.y = -0.7;
      grp.add(base);
      let gem = null, glow = null;
      if (d.count > 0) {
        const col = i <= 1 ? C.red : C.orange;
        gem = new THREE.Mesh(new THREE.OctahedronGeometry(0.42, 0), glossy(col, { emissive: col, emissiveIntensity: 0.25, flatShading: true }));
        glow = glowSprite(i <= 1 ? '#ff7a86' : '#ffb35c', 2.2);
        grp.add(glow, gem);
      } else {
        const dot = new THREE.Mesh(new THREE.SphereGeometry(0.14, 20, 20), glossy(0xc9ced4));
        dot.position.y = -0.48;
        grp.add(dot);
      }
      scene.add(grp);
      return { grp, gem, glow, i };
    });
    return {
      stillTime: 1.4,
      resize() {
        const dist = camera.position.length();
        const half = halfWidthAt(camera, dist);
        const step = (half * 2) / slots.length;
        slots.forEach(s => { s.grp.position.x = -half + step * (s.i + 0.5); });
      },
      update(t) {
        slots.forEach(s => {
          if (!s.gem) return;
          s.gem.position.y = 0.05 + Math.sin(t * 1.8 + s.i) * 0.14;
          s.gem.rotation.y = t * 1.2 + s.i;
          s.glow.position.y = s.gem.position.y;
          const pulse = 0.65 + Math.sin(t * 2.6 + s.i) * 0.25;
          s.glow.material.opacity = pulse;
          s.glow.scale.setScalar(2.2 * (0.9 + pulse * 0.2));
        });
      },
    };
  }, { fov: 20 });   // 좁은 화각: 양끝 받침이 옆으로 늘어나 보이지 않게
}

// ---------------------------------------------------------------- 기관: 낙찰 시상대
/** 1~3위 시상대(왼쪽 2위·가운데 1위·오른쪽 3위). n = 실제 사람 수(1~3). 이름은 HTML 칸(.podium-names)이 맡는다. */
export function podium(container, n) {
  container.dataset.scene = 'podium';
  return mountStage(container, ({ scene, camera }) => {
    softLights(scene, { key: 2.6 });
    camera.position.set(0, 2.6, 13);
    camera.lookAt(0, 0.75, 0);
    const spec = [   // 화면 칸 순서: 2위, 1위, 3위
      { rank: 2, hgt: 1.25, col: 0xc9d2dc, medal: 0xdfe5ec },
      { rank: 1, hgt: 1.9, col: C.yellow, medal: C.yellow },
      { rank: 3, hgt: 0.9, col: 0xe0a36a, medal: 0xd88d4f },
    ];
    const items = spec.map((p, i) => {
      const grp = new THREE.Group();
      const block = new THREE.Mesh(roundedBox(2.0, p.hgt, 1.6, 0.16), new THREE.MeshPhysicalMaterial({ color: 0xffffff, roughness: 0.45, clearcoat: 0.6 }));
      block.position.y = p.hgt / 2 - 1;
      const top = new THREE.Mesh(roundedBox(2.04, 0.16, 1.64, 0.07), glossy(p.col));
      top.position.y = p.hgt - 1;
      const num = textSprite(String(p.rank), { fg: '#191f28', bg: null, size: 72, weight: 800, heightWorld: 0.85, pad: 8 });
      num.position.set(0, p.hgt / 2 - 1, 0.9);
      grp.add(block, top, num);
      const active = p.rank <= n;
      let medal = null;
      if (active) {
        medal = new THREE.Group();
        const disc = new THREE.Mesh(new THREE.CylinderGeometry(0.42, 0.42, 0.1, 40), glossy(p.medal, { metalness: 0.5 }));
        disc.rotation.x = Math.PI / 2;
        const rim = new THREE.Mesh(new THREE.TorusGeometry(0.42, 0.05, 10, 40), glossy(p.medal, { metalness: 0.6 }));
        medal.add(disc, rim);
        medal.position.y = p.hgt - 1 + 0.75;
        grp.add(medal);
        if (p.rank === 1) {
          const glow = glowSprite('#ffd36b', 2.6);
          glow.position.y = medal.position.y;
          grp.add(glow);
        }
      } else {
        block.material.opacity = 0.35;
        block.material.transparent = true;
      }
      scene.add(grp);
      return { grp, medal, i, rank: p.rank, hgt: p.hgt };
    });
    return {
      stillTime: 1.6,
      resize(w, hh) {
        // 칸 가운데를 HTML 이름 칸(3등분)에 맞춘다. 좁으면 뒤로 물러나 블록이 겹치지 않게
        const half = halfWidthAt(camera, camera.position.length());
        const step = (half * 2) / 3;
        items.forEach(it => {
          it.grp.position.x = -half + step * (it.i + 0.5);
          it.grp.scale.setScalar(Math.min(1.2, step / 2.7));
        });
      },
      update(t) {
        items.forEach(it => {
          const k = Math.min(1, Math.max(0, (t - (3 - it.rank) * 0.15) / 0.7));
          it.grp.position.y = -2.5 * (1 - (1 - Math.pow(1 - k, 3)));
          if (it.medal) {
            it.medal.rotation.y = t * 1.6 + it.i;
            it.medal.position.y = it.hgt - 1 + 0.75 + Math.sin(t * 2 + it.i) * 0.08;
          }
        });
      },
    };
  }, { fov: 20 });
}

// ---------------------------------------------------------------- 불러오는 중
/** 서류 더미가 돌며 맨 위 장이 한 장씩 넘어간다. */
export function loadingScene(container) {
  container.dataset.scene = 'loading';
  return mountStage(container, ({ scene, camera }) => {
    softLights(scene);
    camera.position.set(0, 2.6, 8);
    camera.lookAt(0, 0.2, 0);
    const stack = new THREE.Group();
    scene.add(stack);
    const paperGeo = roundedBox(2.2, 2.9, 0.06, 0.12);
    const paperMat = new THREE.MeshPhysicalMaterial({ color: 0xffffff, roughness: 0.5, clearcoat: 0.3 });
    const lineMat = new THREE.MeshBasicMaterial({ color: 0xd5dbe3, toneMapped: false });
    const lineGeo = new THREE.PlaneGeometry(1.5, 0.12);
    const tabMats = [C.blue, C.green, C.orange, C.purple, C.sky].map(c => new THREE.MeshBasicMaterial({ color: c, toneMapped: false }));
    const tabGeo = new THREE.PlaneGeometry(0.6, 0.22);
    const sheets = Array.from({ length: 5 }, (_, i) => {
      const s = new THREE.Group();
      const p = new THREE.Mesh(paperGeo, paperMat);
      s.add(p);
      for (let k = 0; k < 4; k++) {
        const l = new THREE.Mesh(lineGeo, lineMat);
        l.position.set(-0.1 + (k === 3 ? -0.25 : 0), 0.6 - k * 0.42, 0.035);
        if (k === 3) l.scale.x = 0.65;
        s.add(l);
      }
      const tab = new THREE.Mesh(tabGeo, tabMats[i]);
      tab.position.set(-0.55, 1.1, 0.036);
      s.add(tab);
      s.rotation.x = -Math.PI / 2;
      stack.add(s);
      return s;
    });
    return {
      stillTime: 0.6,
      update(t) {
        stack.rotation.y = t * 0.9;
        const cycle = 1.1;
        const ph = (t % cycle) / cycle;
        const top = Math.floor(t / cycle) % sheets.length;
        sheets.forEach((s, i) => {
          const order = (i - top + sheets.length) % sheets.length;   // 0 = 맨 위
          s.position.y = (sheets.length - order) * 0.12 - 0.4;
          s.rotation.z = order * 0.12;
          s.position.x = 0; s.rotation.x = -Math.PI / 2;
          if (order === 0) {
            // 맨 위 장이 들려 넘어간다
            const k = Math.sin(ph * Math.PI);
            s.position.y += k * 1.1;
            s.rotation.x = -Math.PI / 2 + Math.sin(ph * Math.PI) * 0.5;
            s.position.x = (ph - 0.5) * 0.8;
          }
        });
      },
    };
  });
}
