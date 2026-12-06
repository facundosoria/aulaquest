import * as THREE from 'three';

/** One pedestal: its parts, and what changes with the data (the number and the medal plate). */
export interface Pedestal {
  group: THREE.Group;
  /** Height of its top, where the figure stands. */
  top: number;
  /** Distance from the axis to the front face, where the name hangs. */
  front: number;
  /** An empty step keeps its pedestal, with a dull plate. */
  setOccupied(occupied: boolean, accent?: number): void;
  /** Slow shine of the medal plate; 0 leaves it at rest. */
  pulse(clock: number): void;
}

/** Broad front, shallow depth and clipped corners: a small ceremonial stone dais. */
const HALF_WIDTH = 1.48;
const HALF_DEPTH = 1.02;
const FOOT_OVERHANG = 0.12;

function slab(from: number, to: number, overhang: number, material: THREE.Material): THREE.Mesh {
  const x = HALF_WIDTH + overhang;
  const z = HALF_DEPTH + overhang;
  const corner = 0.24;
  const outline = new THREE.Shape();
  outline.moveTo(-x + corner, -z);
  outline.lineTo(x - corner, -z);
  outline.lineTo(x, -z + corner);
  outline.lineTo(x, z - corner);
  outline.lineTo(x - corner, z);
  outline.lineTo(-x + corner, z);
  outline.lineTo(-x, z - corner);
  outline.lineTo(-x, -z + corner);
  outline.closePath();
  const geometry = new THREE.ExtrudeGeometry(outline, {
    depth: to - from,
    bevelEnabled: false,
    steps: 1,
    curveSegments: 1,
  });
  geometry.rotateX(-Math.PI / 2);
  const mesh = new THREE.Mesh(geometry, material);
  mesh.position.y = from;
  mesh.castShadow = true;
  mesh.receiveShadow = true;
  return mesh;
}

/** A quiet stone body, two shallow steps and one fine metal reveal beneath the top. */
export function buildPedestal(height: number, medalColor: number): Pedestal {
  const group = new THREE.Group();
  const stone = (color: number): THREE.MeshStandardMaterial =>
    new THREE.MeshStandardMaterial({ color, roughness: 0.85, metalness: 0, flatShading: true });
  const base = stone(0x777b79);
  const body = stone(0xa7aaa4);
  const band = stone(0xc0c3ba);

  group.add(slab(0, 0.12, FOOT_OVERHANG, base));
  group.add(slab(0.12, 0.23, 0.055, band));
  group.add(slab(0.23, height - 0.13, -0.035, body));
  const plate = new THREE.MeshStandardMaterial({
    color: medalColor,
    roughness: 0.48,
    metalness: 0.45,
    emissive: medalColor,
    emissiveIntensity: 0.03,
    flatShading: true,
  });
  group.add(slab(height - 0.13, height - 0.085, 0.025, plate));
  group.add(slab(height - 0.085, height + 0.015, 0.055, band));

  return {
    group,
    top: height + 0.015,
    front: HALF_DEPTH + FOOT_OVERHANG + 0.08,
    setOccupied: (occupied, accent = medalColor) => {
      plate.color.setHex(occupied ? accent : 0x8c8a86);
      plate.emissive.setHex(occupied ? accent : 0x000000);
    },
    pulse: clock => {
      plate.emissiveIntensity = 0.03 + (clock ? 0.015 * Math.sin(clock * 1.6) : 0);
    },
  };
}
