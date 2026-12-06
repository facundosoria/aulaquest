import * as THREE from 'three';

const MOTES = 45;
/** Height the motes climb before they start again from the floor. */
const MOTE_CEILING = 7;

export interface Effects {
  group: THREE.Group;
  /** `clock` in seconds. Without `animate` everything rests in its base pose. */
  update(clock: number, animate: boolean): void;
}

interface Mote {
  x: number;
  y: number;
  z: number;
  speed: number;
  phase: number;
}

/**
 * The pollen over the podium: a few
 * motes that drift up. The motes are one `Points` object, so they cost a draw call whatever
 * their number; with reduced motion they hang still. `random` is a parameter so a spec can
 * give it a fixed seed.
 */
export function buildEffects(random: () => number = Math.random): Effects {
  const group = new THREE.Group();

  const motes: Mote[] = Array.from({ length: MOTES }, () => ({
    x: (random() - 0.5) * 16,
    y: random() * MOTE_CEILING,
    z: -3 + random() * 9,
    speed: 0.05 + random() * 0.08,
    phase: random() * Math.PI * 2,
  }));
  const positions = new Float32Array(MOTES * 3);
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.BufferAttribute(positions, 3));
  const points = new THREE.Points(
    geometry,
    new THREE.PointsMaterial({
      color: 0xfff3a8,
      size: 0.06,
      transparent: true,
      opacity: 0.8,
      depthWrite: false,
      sizeAttenuation: true,
      fog: false,
      toneMapped: false,
    }),
  );
  points.frustumCulled = false;
  group.add(points);

  const place = (clock: number, animate: boolean): void => {
    motes.forEach((mote, i) => {
      positions[i * 3] = mote.x + (animate ? Math.sin(clock * 0.3 + mote.phase) * 0.4 : 0);
      positions[i * 3 + 1] = animate ? (mote.y + clock * mote.speed) % MOTE_CEILING : mote.y;
      positions[i * 3 + 2] = mote.z + (animate ? Math.cos(clock * 0.25 + mote.phase) * 0.3 : 0);
    });
    geometry.attributes['position'].needsUpdate = true;
  };
  place(0, false);

  return { group, update: place };
}
