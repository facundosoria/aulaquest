import * as THREE from 'three';

/** How long the unlocked target pulses its ring after the camera arrives. */
export const UNLOCK_PULSE_SECONDS = 4;
/** How long the sky-blue ring of a picked node stays on the map before it goes away. */
export const SELECTION_RING_SECONDS = 10;
/** How long the camera takes to reach the target of an unlock. */
export const UNLOCK_TRAVEL_SECONDS = 1.6;

/** Unlock, selection and navigation guide use distinct colors so their roles stay clear. */
export const UNLOCK_RING_COLOR = 0xe879f9;
export const SELECTION_RING_COLOR = 0x38bdf8;

/** Magenta ring on the base of an unlocked target, pulsing while the sign is on screen. */
export interface UnlockRing {
  readonly mesh: THREE.Mesh;
  /** Seconds it has been pulsing. */
  life: number;
}

/**
 * Size and opacity of the ring at `progress` (0 at its start, 1 at its end): two slow pulses and a
 * fade at the very end. Motion is decorative: `prefers-reduced-motion` keeps the ring (it is the
 * mark of the unlocked target) but the world can draw it without the camera trip.
 */
export function unlockRingPulse(progress: number): { scale: number; opacity: number } {
  const clamped = Math.min(1, Math.max(0, progress));
  const beat = 0.5 - 0.5 * Math.cos(clamped * Math.PI * 4);
  const scale = 1 + 0.18 * beat;
  const opacity = clamped < 0.8 ? 0.9 : 0.9 * (1 - (clamped - 0.8) / 0.2);
  return { scale, opacity: Math.max(0, opacity) };
}

/** Creates the ring lying on the ground at `point`; it must be added to the scene by the caller. */
export function createUnlockRing(point: THREE.Vector3, radius: number): UnlockRing {
  const geometry = new THREE.RingGeometry(radius * 0.86, radius, 48);
  geometry.rotateX(-Math.PI / 2);
  const material = new THREE.MeshBasicMaterial({
    color: UNLOCK_RING_COLOR,
    transparent: true,
    opacity: 0.9,
    side: THREE.DoubleSide,
    depthWrite: false,
    blending: THREE.NormalBlending,
  });
  const mesh = new THREE.Mesh(geometry, material);
  mesh.position.set(point.x, point.y + 0.07, point.z);
  mesh.renderOrder = 26;
  return { mesh, life: 0 };
}

/** A steady selection marker; it is removed only when selection changes or the scene closes. */
export function createSelectionRing(point: THREE.Vector3, radius: number): UnlockRing {
  const ring = createUnlockRing(point, radius);
  const material = ring.mesh.material as THREE.MeshBasicMaterial;
  material.color.setHex(SELECTION_RING_COLOR);
  material.blending = THREE.NormalBlending;
  ring.mesh.name = 'selection-ring';
  return ring;
}

/** Advances the pulse; returns true once the ring finished its time. */
export function advanceUnlockRing(ring: UnlockRing, dt: number): boolean {
  ring.life += dt;
  const { scale, opacity } = unlockRingPulse(ring.life / UNLOCK_PULSE_SECONDS);
  ring.mesh.scale.set(scale, scale, scale);
  (ring.mesh.material as THREE.MeshBasicMaterial).opacity = opacity;
  return ring.life >= UNLOCK_PULSE_SECONDS;
}

/** Releases the ring and takes it out of its scene. */
export function disposeUnlockRing(ring: UnlockRing): void {
  ring.mesh.removeFromParent();
  ring.mesh.geometry.dispose();
  (ring.mesh.material as THREE.Material).dispose();
}

/**
 * Screen position (canvas pixels) of a world point, to anchor the DOM sign over its target.
 * Null when the point is behind the camera or outside its frustum.
 */
export function projectToCanvas(
  camera: THREE.PerspectiveCamera,
  point: THREE.Vector3,
  width: number,
  height: number,
): { x: number; y: number } | null {
  if (width <= 0 || height <= 0) return null;
  const projected = point.clone().project(camera);
  if (projected.z < -1 || projected.z > 1) return null;
  return {
    x: Math.round((projected.x * 0.5 + 0.5) * width),
    y: Math.round((-projected.y * 0.5 + 0.5) * height),
  };
}
