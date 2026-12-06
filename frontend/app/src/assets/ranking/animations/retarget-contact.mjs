import * as THREE from 'three';
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js';

/** Load the real skin offline, without textures, browser APIs, GPU or external requests. */
export async function loadContactRig(bytes) {
  const jsonLength = bytes.readUInt32LE(12);
  const json = JSON.parse(bytes.toString('utf8', 20, 20 + jsonLength));
  json.buffers[0].uri = `data:application/octet-stream;base64,${bytes.subarray(28 + jsonLength).toString('base64')}`;
  delete json.images;
  delete json.textures;
  delete json.materials;
  json.meshes.forEach(mesh => mesh.primitives.forEach(primitive => delete primitive.material));
  globalThis.ProgressEvent ??= class extends Event {
    constructor(type, init = {}) {
      super(type);
      Object.assign(this, init);
    }
  };
  return (await new GLTFLoader().parseAsync(JSON.stringify(json), '')).scene;
}

/** Offline contact hull: real skinned surface points, selected around every joint. */
export function createContactSampler(root, exclude = /$^/, exact = false) {
  const directions = [];
  for (let x = -1; x <= 1; x++) {
    for (let y = -1; y <= 1; y++) {
      for (let z = -1; z <= 1; z++) {
        if (x || y || z) directions.push(new THREE.Vector3(x, y, z).normalize());
      }
    }
  }
  const samples = [];
  const skeletons = new Set();
  const point = new THREE.Vector3();
  const local = new THREE.Vector3();
  root.updateMatrixWorld(true);
  root.traverse(mesh => {
    if (!mesh.isSkinnedMesh || exclude.test(mesh.name)) return;
    const skeleton = mesh.skeleton;
    skeleton.update();
    skeletons.add(skeleton);
    if (exact) {
      samples.push({
        mesh,
        vertices: new Set(
          Array.from({ length: mesh.geometry.attributes.position.count }, (_, i) => i),
        ),
      });
      return;
    }
    const inverses = skeleton.bones.map(bone => bone.matrixWorld.clone().invert());
    const groups = new Map();
    const weights = mesh.geometry.attributes.skinWeight;
    const indices = mesh.geometry.attributes.skinIndex;
    for (let index = 0; index < mesh.geometry.attributes.position.count; index++) {
      let dominant = 0;
      for (let component = 1; component < 4; component++) {
        if (weights.getComponent(index, component) > weights.getComponent(index, dominant)) {
          dominant = component;
        }
      }
      const joint = indices.getComponent(index, dominant);
      if (!groups.has(joint))
        groups.set(
          joint,
          directions.map(() => ({ dot: -Infinity, index: 0 })),
        );
      mesh.getVertexPosition(index, point).applyMatrix4(mesh.matrixWorld);
      local.copy(point).applyMatrix4(inverses[joint]);
      const extrema = groups.get(joint);
      directions.forEach((direction, directionIndex) => {
        const dot = local.dot(direction);
        if (dot > extrema[directionIndex].dot) extrema[directionIndex] = { dot, index };
      });
    }
    const vertices = new Set([...groups.values()].flat().map(sample => sample.index));
    samples.push({ mesh, vertices });
  });
  if (!samples.length) throw new Error('Contact sampling requires a skinned character surface');
  return {
    count: samples.reduce((sum, sample) => sum + sample.vertices.size, 0),
    minY() {
      skeletons.forEach(skeleton => skeleton.update());
      let floor = Infinity;
      for (const { mesh, vertices } of samples) {
        for (const index of vertices) {
          mesh.getVertexPosition(index, point).applyMatrix4(mesh.matrixWorld);
          floor = Math.min(floor, point.y);
        }
      }
      return floor;
    },
  };
}

/** Preserve source airtime while keeping the target's deformed surface above the platform. */
export function contactLift(sourceFloor, sourceBindFloor, scale, targetFloor) {
  const clearance = Math.max(0, (sourceFloor - sourceBindFloor) * scale - 0.002);
  return clearance - targetFloor;
}
