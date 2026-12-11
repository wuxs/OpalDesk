/* ==========================================================================
   OpalDesk — Signature 3D Spatial Hardware & Wayland Compositor Stage
   - Precision Chamfered 3D Tablet (Xiaomi Pad 8 Pro) & Phone (Xiaomi 14 Pro)
   - Generated interactive workspace textures, light and dark
   - Exploded Z-Depth Wayland Multi-Window RenderNode Layers
   - Interactive VirtualDisplayPool Spatial Window Carousel (Live vs Snapshot)
   - Live Multi-Device Casting Desk with Optical Ribbon & Floating App Flight
   - Four-Wafer Isometric Silicon-Style Architecture Stack
   - Procedural Studio Softbox Environment Map + Interactive Orbit Inspect
   ========================================================================== */

import { loadThree } from './experience/scene_data.js';
import { createGuidePlayer, mountCanvasFallback } from './experience/guide_player.js';
import { chapterWeights, damp } from './experience/motion.js';
import { makeWorkspaceTexture, workspaceHit } from './experience/workspace_texture.js';
import {
  buildStageEntities,
  makeDockTexture,
  makeStudioEnvTexture,
  makeRoundedPlaneGeo,
} from './experience/window_sim.js';

const player = createGuidePlayer();
const { state, dom, callbacks } = player;
const { container, bootVeil, bootBarFill, cursorAura, cursorNodeLabel, scenes } = dom;

function lerp(a, b, k) { return a + (b - a) * k; }
function clamp01(v) { return Math.max(0, Math.min(1, v)); }
function smoothstep(a, b, x) { const t = clamp01((x - a) / (b - a)); return t * t * (3 - 2 * t); }

function mountSignature3D(THREE) {
  const renderer = new THREE.WebGLRenderer({ antialias: true, powerPreference: 'high-performance', alpha: false });
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, window.innerWidth < 960 ? 1.5 : 2));
  renderer.setSize(window.innerWidth, window.innerHeight);
  if ('toneMapping' in renderer) {
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = 1.08;
  }
  container.appendChild(renderer.domElement);

  const scene = new THREE.Scene();
  scene.environment = makeStudioEnvTexture(THREE, renderer);

  const camera = new THREE.PerspectiveCamera(35, window.innerWidth / window.innerHeight, 0.1, 100);
  camera.position.set(0, 0, 11.4);

  let targetBlend = state.theme === 'pure-frost' ? 1.0 : 0.0;
  let themeBlend = targetBlend;
  const darkBg = new THREE.Color(0x090c12);
  const lightBg = new THREE.Color(0xedf2fa);
  const liveBg = darkBg.clone().lerp(lightBg, themeBlend);
  scene.background = liveBg;

  const hemi = new THREE.HemisphereLight(0xf0f7ff, 0x1e293b, 1.35);
  scene.add(hemi);
  const keyLight = new THREE.DirectionalLight(0xffffff, 2.2);
  keyLight.position.set(5.5, 8.5, 7.5);
  scene.add(keyLight);
  const fillLight = new THREE.DirectionalLight(0x7dd3fc, 0.95);
  fillLight.position.set(-6.5, 2.5, 4.0);
  scene.add(fillLight);
  const rimLight = new THREE.DirectionalLight(0x6366f1, 1.15);
  rimLight.position.set(2.0, -4.0, -6.5);
  scene.add(rimLight);

  const entities = buildStageEntities(THREE, { scene, renderer, state, themeBlend });
  const {
    SHOTS, scrW, haloUniforms, raycastTargets,
    tabletRig, tabletScreenMat, layerClock, layerCalc, layerCtrl, layerDock, dockMat,
    phoneRig, phScreenMat, floatAppCard,
    macRig, macFrameMat, macScreenMat, standMat,
    poolCarousel, poolCards,
    waferGroup, waferRecords, pillarMat, archBeads,
  } = entities;

  // The screen materials are directly updated by the texture-switch code;
  // preserve their identity and clone just the shared bezel in the phone.
  const sharedPhoneBezel = phoneRig.children.find(node => node.material && tabletRig.children.some(other => other.material === node.material));
  if (sharedPhoneBezel) sharedPhoneBezel.material = sharedPhoneBezel.material.clone();
  function fadeHardware(group, weight) {
    group.children.forEach(node => {
      if (!node.isMesh || !node.material || node === layerDock || node === workspaceScreen || node === workspaceBack) return;
      const mat = node.material;
      const original = node.userData.baseOpacity ?? (node.userData.baseOpacity = mat.opacity);
      const originallyTransparent = node.userData.baseTransparent ?? (node.userData.baseTransparent = mat.transparent);
      const originalDepth = node.userData.baseDepthWrite ?? (node.userData.baseDepthWrite = mat.depthWrite);
      const transparent = originallyTransparent || weight < .995;
      if (mat.transparent !== transparent) { mat.transparent = transparent; mat.needsUpdate = true; }
      mat.opacity = original * weight;
      mat.depthWrite = originalDepth && weight >= .995;
    });
  }
  // Cross-fade a schematic workspace on the actual tablet mesh; do not
  // represent it as a new device screenshot or rebuild geometry on selection.
  const textures = new Map();
  const workspaceScreen = new THREE.Mesh(
    makeRoundedPlaneGeo(THREE, scrW, 2.72, .13),
    new THREE.MeshBasicMaterial({ transparent: true, opacity: 0, depthWrite: false })
  );
  workspaceScreen.position.z = .115;
  tabletRig.add(workspaceScreen);
  const workspaceBack = new THREE.Mesh(workspaceScreen.geometry,
    new THREE.MeshBasicMaterial({ transparent: true, opacity: 0, depthWrite: false }));
  workspaceBack.position.z = .113;
  tabletRig.add(workspaceBack);
  workspaceScreen.renderOrder = 4;
  workspaceBack.renderOrder = 3;
  let workspaceKey = '', workspaceMix = 1, workspaceAlpha = 0;
  function updateWorkspaceScreen(dt, weight) {
    const mode = state.workspaceMode;
    const key = [mode, state.theme, state.lang, state.demoActive, state.demoPicker, state.demoRatio.toFixed(2)].join(':');
    const target = mode === 'engine' ? 0 : weight;
    workspaceAlpha = state.reducedMotion ? target : damp(workspaceAlpha, target, dt, 9);
    if (mode !== 'engine' && key !== workspaceKey) {
      if (!textures.has(key)) textures.set(key, makeWorkspaceTexture(THREE, mode, state.theme === 'pure-frost', state.lang, {
        active: state.demoActive, picker: state.demoPicker, ratio: state.demoRatio
      }));
      workspaceBack.material.map = workspaceScreen.material.map;
      workspaceBack.material.needsUpdate = true;
      workspaceScreen.material.map = textures.get(key);
      workspaceScreen.material.needsUpdate = true;
      workspaceMix = state.reducedMotion || dividerDrag || !workspaceBack.material.map ? 1 : 0;
      workspaceKey = key;
      for (const [oldKey, tex] of textures) {
        if (textures.size <= 12) break;
        if (tex !== workspaceScreen.material.map && tex !== workspaceBack.material.map) {
          tex.dispose(); textures.delete(oldKey);
        }
      }
    }
    workspaceMix = Math.min(1, workspaceMix + dt * 3.5);
    const blend = workspaceMix * workspaceMix * (3 - 2 * workspaceMix);
    workspaceScreen.visible = workspaceAlpha > .005 && Boolean(workspaceScreen.material.map);
    workspaceBack.visible = workspaceAlpha > .005 && blend < .995 && Boolean(workspaceBack.material.map);
    workspaceScreen.material.opacity = workspaceAlpha * blend;
    workspaceBack.material.opacity = workspaceAlpha;
  }

  callbacks.onThemeChange = (nextTheme) => {
    targetBlend = nextTheme === 'pure-frost' ? 1.0 : 0.0;
    const isLight = nextTheme === 'pure-frost';
    dockMat.map = makeDockTexture(THREE, isLight);
    dockMat.needsUpdate = true;
    waferRecords.forEach((w) => {
      w.topMat.map = isLight ? w.topTexLight : w.topTexDark;
      w.topMat.needsUpdate = true;
    });
  };

  const raycaster = new THREE.Raycaster();
  const ptrVec = new THREE.Vector2();
  let dividerDrag = false, pressedHit = null, pressedPool = null;
  function hitPool(e) {
    if (state.activeScene !== 2) return null;
    const rect = renderer.domElement.getBoundingClientRect();
    ptrVec.set((e.clientX-rect.left)/rect.width*2-1, -(e.clientY-rect.top)/rect.height*2+1);
    raycaster.setFromCamera(ptrVec,camera);
    const hit=raycaster.intersectObjects(poolCards.map(card=>card.plane),false)
      .find(h=>h.object.material.opacity>.28 && poolCarousel.visible);
    return hit?.object.userData.index ?? null;
  }
  function hitScreen(e) {
    if (state.activeScene !== 1 || state.workspaceMode === 'engine' || workspaceAlpha < .65) return null;
    const rect = renderer.domElement.getBoundingClientRect();
    ptrVec.set((e.clientX-rect.left)/rect.width*2-1, -(e.clientY-rect.top)/rect.height*2+1);
    raycaster.setFromCamera(ptrVec, camera);
    return raycaster.intersectObject(workspaceScreen, false)[0] || null;
  }
  renderer.domElement.addEventListener('pointerdown', e => {
    pressedPool = hitPool(e);
    if (pressedPool !== null) {
      e.preventDefault(); e.stopPropagation();
      renderer.domElement.setPointerCapture(e.pointerId);
      return;
    }
    const found=hitScreen(e);
    const hit=found && workspaceHit(workspaceScreen.material.map?.image,found.uv.x,found.uv.y);
    if (!hit) return;
    e.preventDefault(); e.stopPropagation();
    pressedHit=hit;
    dividerDrag=hit.action==='divider';
    renderer.domElement.setPointerCapture(e.pointerId);
  });
  renderer.domElement.addEventListener('pointermove',e=>{
    const found=hitScreen(e);
    if(dividerDrag && found){
      state.demoRatio=Math.round(Math.max(.34,Math.min(.66,(found.uv.x*1440-244)/1164))*100)/100;
      e.preventDefault();
    }
    const hit=found&&workspaceHit(workspaceScreen.material.map?.image,found.uv.x,found.uv.y);
    renderer.domElement.style.cursor=dividerDrag||hit?.action==='divider'?'col-resize':hit||hitPool(e)!==null?'pointer':'grab';
  });
  renderer.domElement.addEventListener('pointerup',e=>{
    if (pressedPool !== null && hitPool(e) === pressedPool) state.togglePool(pressedPool);
    pressedPool = null;
    if(pressedHit&&!dividerDrag){
      const found=hitScreen(e);
      const released=found&&workspaceHit(workspaceScreen.material.map?.image,found.uv.x,found.uv.y);
      if(released?.action===pressedHit.action&&released.value===pressedHit.value) state.demoAction(released);
    }
    pressedHit=null;dividerDrag=false;
  });
  renderer.domElement.addEventListener('pointercancel',()=>{pressedHit=null;dividerDrag=false;pressedPool=null;});
  container.dataset.renderer='webgl';
  let lastHitUuid = null;

  function updateHover() {
    if (state.pointerOverUI) {
      lastHitUuid = null;
      cursorAura.classList.remove('hovering-node');
      return;
    }
    ptrVec.set(state.pointerX, state.pointerY);
    raycaster.setFromCamera(ptrVec, camera);
    const hits = raycaster.intersectObjects(raycastTargets, false).filter((h) => {
      let obj = h.object;
      while (obj) {
        if (!obj.visible) return false;
        obj = obj.parent;
      }
      const m = h.object.material;
      return !m.transparent || m.opacity > 0.28;
    });
    if (hits.length > 0) {
      const obj = hits[0].object;
      const ud = obj.userData || {};
      let text = ud.label || '';
      if (ud.kind === 'pool') text = state.lang === 'en' ? `${ud.slot.titleEn} · ${ud.slot.sub}` : `${ud.slot.titleZh} · ${ud.slot.sub}`;
      if (ud.kind === 'wafer') text = state.lang === 'en' ? ud.spec.en : ud.spec.zh;
      if (text) {
        cursorNodeLabel.textContent = text;
        cursorAura.classList.add('hovering-node');
        if (lastHitUuid !== obj.uuid) {
          lastHitUuid = obj.uuid;
          if (window.OpalSound) window.OpalSound.playHover(ud.index || 0);
        }
        return;
      }
    }
    lastHitUuid = null;
    cursorAura.classList.remove('hovering-node');
  }

  let safeBoxes = null;
  function measureSafeBoxes() {
    const W = Math.max(320, window.innerWidth);
    const H = Math.max(400, window.innerHeight);
    const isSplit = W > 960;
    const halfH0 = Math.tan(THREE.MathUtils.degToRad(camera.fov * 0.5)) * camera.position.z;
    const halfW0 = halfH0 * (W / H);

    const headerEl = document.querySelector('.header-capsule');
    const headerBottom = headerEl ? Math.max(54, headerEl.getBoundingClientRect().bottom) : 64;
    const topSafe = headerBottom + 14;

    const railEl = document.querySelector('.timecode-rail');
    const railLeft = (isSplit && railEl && railEl.offsetWidth > 0)
      ? Math.min(W - 56, railEl.getBoundingClientRect().left - 14)
      : W - 16;

    function toWorldBox(pxL, pxR, pxT, pxB) {
      const l = Math.max(12, pxL);
      const r = Math.max(l + 120, Math.min(W - 12, pxR));
      const t = Math.max(topSafe, pxT);
      const b = Math.max(t + 120, Math.min(H - 12, pxB));
      const ndcX = ((l + r) * 0.5 / W) * 2 - 1;
      const ndcY = 1 - ((t + b) * 0.5 / H) * 2;
      return {
        cx: ndcX * halfW0,
        cy: ndcY * halfH0,
        availW: ((r - l) / W) * (2 * halfW0),
        availH: ((b - t) / H) * (2 * halfH0)
      };
    }

    function measureSceneBox(secIdx, side) {
      const sec = scenes[secIdx];
      const copy = sec ? sec.querySelector('.scene-copy') : null;
      const cs = sec ? window.getComputedStyle(sec) : null;
      const padL = cs ? parseFloat(cs.paddingLeft) || 24 : 24;
      const padR = cs ? parseFloat(cs.paddingRight) || 24 : 24;
      const padB = cs ? parseFloat(cs.paddingBottom) || 24 : 24;
      const cardW = copy ? copy.offsetWidth : Math.min(460, W * 0.4);
      const cardH = copy ? copy.offsetHeight : 250;

      if (side === 'bottom' || !isSplit) {
        const bottomLimit = Math.max(topSafe + 140, H - padB - cardH - 14);
        return toWorldBox(16, isSplit ? railLeft : W - 16, topSafe, bottomLimit);
      }
      if (side === 'right') {
        return toWorldBox(padL + cardW + 24, railLeft, topSafe + 8, H - 24);
      }
      return toWorldBox(24, W - padR - cardW - 24, topSafe + 8, H - 24);
    }

    safeBoxes = {
      isSplit,
      b0: measureSceneBox(0, 'bottom'),
      b1: measureSceneBox(1, 'right'),
      b2: measureSceneBox(2, 'left'),
      b3: measureSceneBox(3, 'right'),
      b4: measureSceneBox(4, 'left'),
      b5: measureSceneBox(5, 'bottom')
    };
  }

  callbacks.onLayoutChange = measureSafeBoxes;
  measureSafeBoxes();
  if (document.fonts && document.fonts.ready) {
    document.fonts.ready.then(measureSafeBoxes).catch(() => {});
  }
  window.addEventListener('resize', () => {
    camera.aspect = window.innerWidth / window.innerHeight;
    camera.updateProjectionMatrix();
    renderer.setSize(window.innerWidth, window.innerHeight);
    measureSafeBoxes();
  });

  const clock = new THREE.Clock();
  let smoothMorph = state.morph;
  let smoothExplode = 0;
  let pointerX = 0, pointerY = 0;
  let floatBlend = 0, macBlend = 0;

  function animate() {
    requestAnimationFrame(animate);
    const dt = Math.min(clock.getDelta(), 0.05);
    const t = clock.elapsedTime;
    if (document.hidden) return;
    pointerX = state.reducedMotion ? 0 : damp(pointerX, state.pointerX, dt, 5);
    pointerY = state.reducedMotion ? 0 : damp(pointerY, state.pointerY, dt, 5);
    floatBlend = state.reducedMotion ? Number(state.topo === 'float') : damp(floatBlend, Number(state.topo === 'float'), dt, 8);
    macBlend = state.reducedMotion ? Number(state.topo === 'mac') : damp(macBlend, Number(state.topo === 'mac'), dt, 8);

    themeBlend = lerp(themeBlend, targetBlend, Math.min(1, dt * 6));
    liveBg.copy(darkBg).lerp(lightBg, themeBlend);
    scene.background = liveBg;

    if (!state.dragging) {
      state.orbitYaw = lerp(state.orbitYaw, 0, Math.min(1, dt * 2.2));
      state.orbitPitch = lerp(state.orbitPitch, 0, Math.min(1, dt * 2.2));
    }

    smoothMorph = state.reducedMotion ? state.morph : damp(smoothMorph, state.morph, dt, 8);
    state.explodePulse = Math.max(0, state.explodePulse - dt * 1.5);
    state.castPulse = Math.max(0, state.castPulse - dt * 1.1);

    haloUniforms.uMorph.value = smoothMorph;
    haloUniforms.uLight.value = themeBlend;
    haloUniforms.uPulse.value = state.explodePulse + state.castPulse * 0.5;

    if (!safeBoxes) measureSafeBoxes();
    const { b0, b1, b2, b3, b4, b5 } = safeBoxes;

    const s0 = Math.max(0.26, Math.min(0.95, b0.availW / 6.65, b0.availH / 3.35));
    const s1 = Math.max(0.26, Math.min(0.95, b1.availW / 5.75, b1.availH / 3.85));
    const s2 = Math.max(0.26, Math.min(0.98, b2.availW / 4.95, b2.availH / 4.15));
    const s3 = Math.max(0.26, Math.min(0.95, b3.availW / 5.95, b3.availH / 3.85));
    const s4 = Math.max(0.26, Math.min(0.98, b4.availW / 4.75, b4.availH / 4.35));
    const s5 = Math.max(0.26, Math.min(0.95, b5.availW / 6.65, b5.availH / 3.35));

    const [w0, w1, w2, w3, w4, w5] = chapterWeights(smoothMorph, 6);
    updateWorkspaceScreen(dt, w1);

    /* 1. Tablet Rig Choreography */
    const tabSum = w0 + w1 + w3 + w5;
    const tabVis = clamp01(tabSum - w3 * macBlend);
    tabletRig.visible = tabVis > 0.005;
    fadeHardware(tabletRig, tabVis);
    if (tabletRig.visible) {
      let desiredTex = state.theme === 'pure-frost' ? SHOTS.dexLight : SHOTS.dexDark;
      if (w3 > 0.45) desiredTex = state.topo === 'float' ? SHOTS.castFloat : SHOTS.castDesktop;
      else if (w1 > 0.45 && state.theme === 'prism-pulse') desiredTex = SHOTS.dexDark;
      if (tabletScreenMat.map !== desiredTex) {
        tabletScreenMat.map = desiredTex;
        tabletScreenMat.needsUpdate = true;
      }
      const winTex = state.theme === 'pure-frost' ? SHOTS.dexLight : SHOTS.dexDark;
      if (layerClock.screenMat.map !== winTex) {
        layerClock.screenMat.map = winTex;
        layerCalc.screenMat.map = winTex;
      }

      const n0 = w0 / tabSum, n1 = w1 / tabSum, n3 = w3 / tabSum, n5 = w5 / tabSum;
      const tx = n0 * (b0.cx - 0.82 * s0) + n1 * (b1.cx - 0.14 * s1) + n3 * (b3.cx + (0.50 - .20 * floatBlend) * s3) + n5 * (b5.cx - 0.82 * s5);
      const ty = n0 * (b0.cy + 0.02 * s0) + n1 * b1.cy + n3 * (b3.cy + 0.16 * s3) + n5 * (b5.cy + 0.02 * s5) + (state.reducedMotion ? 0 : Math.sin(t * .8) * .025);
      const tz = n0 * -0.35 + n1 * -0.38 + n3 * (-0.42 - .13 * floatBlend) + n5 * -0.35 - (1 - tabVis) * .65;
      const ry = (n0 * 0.12) + (n1 * -0.20) + (n3 * -0.16) + (n5 * 0.12) + pointerX * 0.085 + state.orbitYaw;
      const rx = (n0 * -0.04) + (n1 * 0.06) + (n3 * 0.04) + (n5 * -0.04) - pointerY * 0.045 + state.orbitPitch;
      const sc = (n0 * 0.92 * s0 + n1 * 0.97 * s1 + n3 * (0.86 - .02 * floatBlend) * s3 + n5 * 0.92 * s5) * (0.82 + 0.18 * tabVis);

      tabletRig.position.set(tx, ty, tz);
      tabletRig.rotation.set(rx, ry, 0);
      tabletRig.scale.setScalar(sc);

      const targetExp = clamp01((state.workspaceMode === 'engine' ? w1 : 0) + (w0 > 0.5 && state.explodeToggle ? 0.95 : 0) + state.explodePulse * 0.12);
      smoothExplode = lerp(smoothExplode, targetExp, Math.min(1, dt * 6.5));
      const showExp = smoothExplode > 0.04;
      layerClock.grp.visible = showExp;
      layerCalc.grp.visible = showExp;
      layerCtrl.grp.visible = showExp;
      layerDock.visible = showExp;

      layerClock.grp.position.z = 0.09 + smoothExplode * 0.56;
      layerClock.grp.position.x = -scrW * 0.248 - smoothExplode * 0.10;
      layerClock.screenMat.opacity = smoothExplode * 0.96 * tabVis;
      layerClock.backMat.opacity = smoothExplode * 0.72 * tabVis;
      layerClock.rimMat.opacity = smoothExplode * 0.78 * tabVis;

      layerCalc.grp.position.z = 0.09 + smoothExplode * 0.94;
      layerCalc.grp.position.x = scrW * 0.248 + smoothExplode * 0.08;
      layerCalc.screenMat.opacity = smoothExplode * 0.96 * tabVis;
      layerCalc.backMat.opacity = smoothExplode * 0.72 * tabVis;
      layerCalc.rimMat.opacity = smoothExplode * 0.78 * tabVis;

      layerCtrl.grp.position.z = 0.12 + smoothExplode * 1.36;
      layerCtrl.grp.position.x = scrW * 0.29 + smoothExplode * 0.12;
      layerCtrl.screenMat.opacity = smoothExplode * 0.94 * tabVis;
      layerCtrl.backMat.opacity = smoothExplode * 0.78 * tabVis;
      layerCtrl.rimMat.opacity = smoothExplode * 0.68 * tabVis;

      layerDock.position.z = 0.14 + smoothExplode * 1.66;
      dockMat.opacity = smoothExplode * 0.96 * tabVis;
    }

    /* 2. Phone Rig Choreography */
    const phSum = w0 + w3 + w5;
    const phVis = clamp01(phSum);
    phoneRig.visible = phVis > 0.005;
    fadeHardware(phoneRig, phVis);
    if (phoneRig.visible) {
      const desiredPh = (w3 > 0.4 && state.topo === 'float') ? SHOTS.phoneCasting : SHOTS.phoneTrackpad;
      if (phScreenMat.map !== desiredPh) {
        phScreenMat.map = desiredPh;
        phScreenMat.needsUpdate = true;
      }
      const p0 = w0 / phSum, p3 = w3 / phSum, p5 = w5 / phSum;
      const px = p0 * (b0.cx + 2.08 * s0) + p3 * (b3.cx - 1.62 * s3) + p5 * (b5.cx + 2.08 * s5);
      const py = p0 * (b0.cy - 0.04 * s0) + p3 * (b3.cy - 0.46 * s3) + p5 * (b5.cy - 0.04 * s5) + Math.cos(t * 1.25) * 0.035;
      const pz = p0 * 0.35 + p3 * 0.72 + p5 * 0.35;
      const prx = (p0 * -0.05) + (p3 * -0.40) + (p5 * -0.05) - state.pointerY * 0.07 + state.orbitPitch;
      const pry = (p0 * -0.22) + (p3 * 0.24) + (p5 * -0.22) + pointerX * 0.09 + state.orbitYaw;
      const psc = (p0 * 0.76 * s0 + p3 * 0.74 * s3 + p5 * 0.76 * s5) * (0.65 + 0.35 * phVis);

      phoneRig.position.set(px, py, pz);
      phoneRig.rotation.set(prx, pry, p3 * -0.06);
      phoneRig.scale.setScalar(psc);
    }

    /* 3. Floating App & External Mac Display */
    const fltW = w3 * floatBlend;
    floatAppCard.grp.visible = fltW > 0.03;
    if (floatAppCard.grp.visible) {
      floatAppCard.screenMat.opacity = fltW * 0.98;
      floatAppCard.backMat.opacity = fltW * 0.85;
      floatAppCard.rimMat.opacity = fltW * 0.90;
      floatAppCard.grp.scale.setScalar(0.82 * s3);
      floatAppCard.grp.position.set(
        b3.cx + 0.82 * s3 + Math.sin(t * 1.4) * 0.04,
        b3.cy + 0.16 * s3 + Math.cos(t * 1.6) * 0.04,
        0.90
      );
      floatAppCard.grp.rotation.set(0.05 - state.pointerY * 0.07, -0.20 + state.pointerX * 0.11 + state.orbitYaw, 0);
    }

    const macW = w3 * macBlend;
    macRig.visible = macW > 0.03;
    if (macRig.visible) {
      macFrameMat.opacity = macW * 0.95;
      macScreenMat.opacity = macW * 0.98;
      standMat.opacity = macW * 0.95;
      macRig.scale.setScalar(0.90 * s3);
      macRig.position.set(b3.cx + 0.44 * s3, b3.cy + 0.22 * s3 + Math.sin(t) * 0.035, -0.35);
      macRig.rotation.set(0.05 - state.pointerY * 0.06, -0.18 + state.pointerX * 0.11 + state.orbitYaw, 0);
    }

    /* 4. VirtualDisplayPool Carousel */
    poolCarousel.visible = w2 > 0.03;
    if (poolCarousel.visible) {
      poolCarousel.position.set(b2.cx + (w1 - w3) * .45, b2.cy - (1-w2) * .18, -(1-w2) * .7);
      poolCarousel.scale.setScalar(s2 * (.84 + .16 * w2));
      poolCarousel.rotation.y = 0.20 + pointerX * 0.08 + state.orbitYaw;
      poolCarousel.rotation.x = -0.04 - pointerY * 0.045 + state.orbitPitch;

      let liveRank = 0;
      let hibRank = 0;
      const totalLive = poolCards.filter((x) => x.slot.live).length;
      const totalHib = poolCards.length - totalLive;

      poolCards.forEach((c) => {
        const isLive = c.slot.live;
        let targetX, targetY, targetZ, targetRotY;
        if (isLive) {
          const centerShift = (liveRank - (totalLive - 1) * 0.5);
          targetX = centerShift * 0.52 + 0.32;
          targetY = centerShift * -0.34 + 0.34 + Math.sin(t * 1.1 + c.idx) * 0.03;
          targetZ = 0.88 - liveRank * 0.34;
          targetRotY = -0.14 + centerShift * 0.05;
          liveRank++;
        } else {
          const centerShift = (hibRank - (totalHib - 1) * 0.5);
          targetX = -0.82 + centerShift * 0.50;
          targetY = -1.06 + centerShift * -0.14 + Math.cos(t * 1.0 + c.idx) * 0.025;
          targetZ = -0.72 - hibRank * 0.32;
          targetRotY = 0.20;
          hibRank++;
        }

        c.grp.position.x = lerp(c.grp.position.x, targetX, Math.min(1, dt * 7));
        c.grp.position.y = lerp(c.grp.position.y, targetY, Math.min(1, dt * 7));
        c.grp.position.z = lerp(c.grp.position.z, targetZ, Math.min(1, dt * 7));
        c.grp.rotation.y = lerp(c.grp.rotation.y, targetRotY, Math.min(1, dt * 7));
        c.grp.scale.setScalar(lerp(c.grp.scale.x, isLive ? 1.0 : 0.78, Math.min(1, dt * 7)));

        c.screenMat.opacity = w2 * (isLive ? 0.98 : 0.68);
        c.backMat.opacity = w2 * (isLive ? 0.78 : 0.42);
        c.frostMat.opacity = w2 * (isLive ? 0.0 : 0.22);
        c.rimMat.color.setHex(isLive ? 0x2997ff : 0x30d158);
        c.rimMat.opacity = w2 * (isLive ? 0.94 : 0.80);
      });
    }

    /* 5. Architectural Glass Slabs */
    waferGroup.visible = w4 > 0.03;
    if (waferGroup.visible) {
      waferGroup.position.set(b4.cx + (w3-w5)*.42, b4.cy - (1-w4)*.2, .15-(1-w4)*.7);
      waferGroup.scale.setScalar(s4 * (.84 + .16*w4));
      waferGroup.rotation.set(
        0.04 - state.pointerY * 0.06 + state.orbitPitch,
        0.20 + state.pointerX * 0.13 + Math.sin(t * 0.35) * 0.035 + state.orbitYaw,
        0
      );
      pillarMat.opacity = w4 * 0.48;
      archBeads.forEach((b) => {
        b.mat.opacity = w4 * 0.90;
        const u = ((t * 0.42 + b.phase) % 1.0);
        b.mesh.position.set(b.x, -1.56 + u * 3.12, -0.46);
      });
      waferRecords.forEach((w, i) => {
        w.slabMat.opacity = w4 * (themeBlend > 0.5 ? 0.34 : 0.46);
        w.topMat.opacity = w4 * 0.98;
        w.rimMat.opacity = w4 * 0.65;
        w.grp.position.y = w.spec.y + Math.sin(t * 1.05 + i * 0.7) * 0.03;
        w.grp.position.z = w.spec.z;
      });
    }

    updateHover();
    renderer.render(scene, camera);
  }
  animate();
}

/* Boot */
player.applyLang(state.lang);
player.updateScrollState();
if (bootBarFill) bootBarFill.style.width = '72%';

loadThree()
  .then((THREE) => {
    if (THREE) {
      try { mountSignature3D(THREE); }
      catch (_) { mountCanvasFallback(container, state); }
    } else {
      mountCanvasFallback(container, state);
    }
  })
  .finally(() => {
    if (bootBarFill) bootBarFill.style.width = '100%';
    setTimeout(() => { if (bootVeil) bootVeil.classList.add('ready'); }, 220);
  });
