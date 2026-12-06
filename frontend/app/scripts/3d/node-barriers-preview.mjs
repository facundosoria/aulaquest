import * as THREE from 'three';
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js';
import { NodeBarriers } from '../../src/app/features/roadmap/engine/node-barriers.ts';
import { genSectionWorld } from '../../src/app/features/roadmap/domain/world-gen/world-gen.ts';
import {
  fitSnowBuilding,
  stripSnowBuildingScenery,
} from '../../src/app/features/roadmap/engine/snow-buildings.ts';
import { fitDesertBuilding } from '../../src/app/features/roadmap/engine/desert-buildings.ts';
import { fitLavaBuilding } from '../../src/app/features/roadmap/engine/lava-buildings.ts';
import { japanFitOf } from '../../src/app/features/roadmap/domain/world-gen/japan-kit.ts';
import { cyberFitOf } from '../../src/app/features/roadmap/domain/world-gen/cyberpunk-kit.ts';
import { buildProcedural } from '../../src/app/features/roadmap/engine/world-3d.procedural.ts';
import { seededRand } from '../../src/app/features/roadmap/engine/zombie-props.ts';

const themes = [
  ['desert', 'Lejano Oeste', 0xc9a06b, 0x8f6242],
  ['meadow', 'Pradera', 0x7fa264, 0x375443],
  ['pirate', 'Pirata', 0xd5bd83, 0x4c929c],
  ['snow', 'Nieve', 0xa2bdd7, 0x617d9b],
  ['lava', 'Lava', 0x474047, 0x422d31],
  ['space', 'Espacio', 0x7d8790, 0x182334],
  ['japan', 'Japón', 0xa3ae98, 0x6c7c80],
  ['cyberpunk', 'Cyberpunk', 0x343646, 0x202536],
  ['zombie', 'Zombi', 0x747b61, 0x444e43],
  ['cemetery', 'Cementerio', 0x6a6c76, 0x343c4d],
];
const selected = new URLSearchParams(location.search).get('biome');
if (selected) document.body.classList.add('single');
const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true });
renderer.setPixelRatio(Math.min(devicePixelRatio, 1.5));
const loader = new GLTFLoader();
const views = [];
const load = async path => (await loader.loadAsync('/src' + path)).scene;

for (const [biome, label, ground, sky] of themes.filter(
  theme => !selected || theme[0] === selected,
)) {
  const section = document.createElement('section');
  const heading = document.createElement('h2');
  heading.textContent = label;
  const canvas = document.createElement('canvas');
  canvas.setAttribute('aria-label', label);
  section.append(heading, canvas);
  document.querySelector('main').append(section);
  const scene = new THREE.Scene();
  scene.background = new THREE.Color(sky);
  scene.add(new THREE.HemisphereLight(0xe8f4ff, 0x49443c, 1.4));
  const sun = new THREE.DirectionalLight(0xdcecff, 2);
  sun.position.set(-4, 8, 5);
  scene.add(sun);
  const layout = genSectionWorld(
    {
      id: 'barrier-preview',
      title: 'Preview',
      description: '',
      order: 1,
      biome,
      modules: [
        {
          id: 'node',
          title: 'Node',
          description: '',
          order: 1,
          iconKey: 'generic_sword',
          challenge: 'practical',
          attachments: [],
        },
      ],
    },
    'preview',
  );
  const placement = layout.modules.find(module => module.moduleId === 'node');
  const model = placement.model.startsWith('proc:')
    ? buildProcedural(placement.model, seededRand(12))
    : await load(placement.model);
  for (const path of placement.parts ?? []) {
    const part = await load(path);
    if (path.includes('crypt_small_roof'))
      part.position.y += new THREE.Box3().setFromObject(model).max.y;
    model.add(part);
  }
  if (placement.s) model.scale.setScalar(placement.s);
  if (biome === 'snow') {
    stripSnowBuildingScenery(model, placement.model);
    fitSnowBuilding(model, placement.model, 0);
  }
  if (biome === 'desert') fitDesertBuilding(model, placement.model);
  if (biome === 'lava') fitLavaBuilding(model, placement.model);
  if (biome === 'space') model.scale.multiplyScalar(0.29);
  if (biome === 'japan') {
    const fit = japanFitOf(placement.model);
    if (fit.childOffset)
      for (const child of model.children) {
        child.position.x += fit.childOffset.x;
        child.position.z += fit.childOffset.z;
      }
    model.scale.multiplyScalar(fit.s);
    model.position.y += fit.lift * model.scale.x;
  }
  if (biome === 'cyberpunk') {
    const fit = cyberFitOf(placement.model);
    model.scale.multiplyScalar(fit.s);
    model.scale.y *= fit.height ?? 1;
    model.position.y += fit.lift;
  }
  if (biome === 'cemetery') model.scale.multiplyScalar(0.8);
  scene.add(model);
  const bounds = new THREE.Box3().setFromObject(model);
  const center = bounds.getCenter(new THREE.Vector3());
  const size = bounds.getSize(new THREE.Vector3());
  const stageRadius = Math.max(4.5, size.x * 2, size.z * 2);
  const tileMat = new THREE.MeshStandardMaterial({
    color: ground,
    roughness: 1,
    flatShading: true,
  });
  for (let q = -4; q <= 4; q++)
    for (let r = -4; r <= 4; r++) {
      if (Math.abs(q + r) > 4) continue;
      const tile = new THREE.Mesh(new THREE.CylinderGeometry(0.99, 0.99, 0.15, 6), tileMat);
      tile.rotation.y = Math.PI / 6;
      tile.position.set(q * 1.73, bounds.min.y - 0.08, (r + q * 0.5) * 2);
      scene.add(tile);
    }
  if (biome === 'snow') {
    const pine = await load(
      '/assets/roadmap/world/Hexagon/Assets/gltf/decoration/nature/pine_snow.glb',
    );
    const pineHeight = new THREE.Box3().setFromObject(pine).getSize(new THREE.Vector3()).y;
    for (const [x, z, scale] of [
      [-3, -2, 1.4],
      [2.5, -3, 1.8],
      [-4, 1, 1],
    ]) {
      const tree = pine.clone();
      tree.scale.setScalar((scale * size.y * 0.26) / pineHeight);
      tree.position.set(x, bounds.min.y, z);
      scene.add(tree);
    }
  }
  const camera = new THREE.PerspectiveCamera(36, 1, 0.1, 120);
  const distance = Math.max(size.y * 2, stageRadius * 1.25);
  camera.position.set(center.x + distance * 0.48, center.y + distance * 0.4, center.z + distance);
  camera.lookAt(center.x, center.y * 0.95, center.z);
  const barriers = new NodeBarriers(scene);
  const target = { id: 'preview', nodeId: 'preview', model };
  let open = false;
  barriers.sync(biome, [target], () => open, false);
  const framing = new THREE.Box3()
    .setFromObject(scene.getObjectByName('node-barrier:preview'))
    .getBoundingSphere(new THREE.Sphere());
  const toggle = () => {
    open = !open;
    barriers.sync(
      biome,
      [target],
      () => open,
      !matchMedia('(prefers-reduced-motion: reduce)').matches,
    );
  };
  section.addEventListener('click', toggle);
  section.tabIndex = 0;
  section.setAttribute('role', 'button');
  section.setAttribute('aria-label', label + ': alternar bloqueo');
  section.addEventListener('keydown', event => {
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      toggle();
    }
  });
  views.push({ scene, camera, barriers, canvas, section, framing, model });
}
window.barrierPreview = views;
let last = performance.now();
function draw(now) {
  const dt = Math.min(0.1, (now - last) / 1000);
  last = now;
  for (const view of views) {
    const { width, height } = view.section.getBoundingClientRect();
    const w = Math.round(width),
      h = Math.round(height);
    if (view.canvas.width !== w || view.canvas.height !== h) {
      view.canvas.width = w;
      view.canvas.height = h;
    }
    renderer.setSize(w, h, false);
    view.camera.aspect = w / h;
    view.camera.updateProjectionMatrix();
    const halfFov = Math.min(
      (view.camera.fov * Math.PI) / 360,
      Math.atan((Math.tan((view.camera.fov * Math.PI) / 360) * w) / h),
    );
    const distance = (view.framing.radius / Math.sin(halfFov)) * 1.18;
    view.camera.position
      .copy(view.framing.center)
      .add(new THREE.Vector3(0.42, 0.3, 1).normalize().multiplyScalar(distance));
    view.camera.lookAt(view.framing.center);
    view.barriers.update(dt, view.camera, !matchMedia('(prefers-reduced-motion: reduce)').matches);
    renderer.render(view.scene, view.camera);
    view.canvas.getContext('2d').drawImage(renderer.domElement, 0, 0, w, h);
  }
  window.barrierPreviewReady = true;
  requestAnimationFrame(draw);
}
requestAnimationFrame(draw);
