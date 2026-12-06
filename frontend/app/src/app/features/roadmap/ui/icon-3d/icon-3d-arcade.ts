import * as THREE from 'three';

import { ICON_CAMERA_POSITION } from './icon-3d-geometries';

// The icon as a pickup of an arcade game (the star of a platformer, the ring of a runner): it
// turns on its vertical axis under the fixed lights of the picker, so its faces catch the light
// and go dark as a solid does; it floats a little, leans toward the viewer, flashes every time
// a face swings past the camera, and a ring of sparks twinkles around it. Everything here is
// pure Three.js state with no renderer, so a test can build and advance a stage without WebGL.

/** Seconds one full turn takes. */
const TURN_SECONDS = 2.8;
/** Seconds one float up and down takes. */
const FLOAT_SECONDS = 2.1;
/** Height of the float, in icon units (the icons span about one unit). */
const FLOAT_HEIGHT = 0.05;
/** Lean toward the viewer, so the top bevel shows while it turns. */
const LEAN = -0.14;
/** Side-to-side sway of the whole stage. */
const SWAY = 0.07;
/** The stage is shrunk so the sparks ring fits the picker's frame. */
const STAGE_SCALE = 0.8;
const SPARK_COUNT = 6;
const SPARK_RADIUS = 0.64;
const SPARK_SIZE = 0.045;
const SPARK_COLOR = 0xfff3b0;
/** Emissive intensity of the icon at rest and at the peak of its flash. */
const GLEAM_MIN = 0.1;
const GLEAM_MAX = 0.6;
/** How sharp the flash is: higher is a shorter flash. */
const GLEAM_SHARPNESS = 8;

export interface ArcadeStage {
  /** What the scene adds: floats, leans and sways. */
  readonly root: THREE.Group;
  /** Turns on its vertical axis, holding the icon. */
  readonly spin: THREE.Group;
  /** The sparks that orbit the icon. */
  readonly sparks: readonly THREE.Mesh<THREE.BufferGeometry, THREE.MeshBasicMaterial>[];
  /** The materials of the icon that flash. */
  readonly glowing: readonly THREE.MeshStandardMaterial[];
  /** Turn at which the front of the icon faces the camera: where its flash peaks. */
  readonly facing: number;
  /** Whether the stage keeps still on its axis instead of swaying. */
  readonly upright: boolean;
}

/** How the sparks are cut: gems for the modelled icons, cubes for pixel art. */
export type SparkShape = 'gem' | 'cube';

export interface ArcadeStageOptions {
  readonly sparks?: SparkShape;
  /** The icon turns straight up, without leaning toward the viewer or swaying: for pixel art. */
  readonly upright?: boolean;
  /** Where the camera looks from, so the flash peaks when the icon faces it. */
  readonly cameraPosition?: THREE.Vector3;
}

/** Puts an icon, freshly built and face-first, on its arcade stage at the start of its turn. */
export function buildArcadeStage(
  icon: THREE.Object3D,
  options: ArcadeStageOptions = {},
): ArcadeStage {
  const sparkShape = options.sparks ?? 'gem';
  const upright = options.upright ?? false;
  const root = new THREE.Group();
  root.rotation.x = upright ? 0 : LEAN;
  root.scale.setScalar(STAGE_SCALE);

  const spin = new THREE.Group();
  root.add(spin);
  spin.add(icon);

  const glowing = new Set<THREE.MeshStandardMaterial>();
  icon.traverse(node => {
    const mesh = node as THREE.Mesh;
    if (!mesh.isMesh) return;
    const materials = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
    for (const material of materials) {
      if (material instanceof THREE.MeshStandardMaterial) {
        material.emissive.copy(material.color);
        material.emissiveIntensity = GLEAM_MIN;
        glowing.add(material);
      }
    }
  });

  const sparkGeometry =
    sparkShape === 'cube'
      ? new THREE.BoxGeometry(SPARK_SIZE * 1.4, SPARK_SIZE * 1.4, SPARK_SIZE * 1.4)
      : new THREE.OctahedronGeometry(SPARK_SIZE);
  const sparks = Array.from({ length: SPARK_COUNT }, () => {
    const spark = new THREE.Mesh(
      sparkGeometry,
      new THREE.MeshBasicMaterial({ color: SPARK_COLOR, transparent: true }),
    );
    root.add(spark);
    return spark;
  });

  // The icons are built face-first along +z; the camera sits off that axis.
  const cameraPosition = options.cameraPosition ?? ICON_CAMERA_POSITION;
  const facing = Math.atan2(cameraPosition.x, cameraPosition.z);
  const stage: ArcadeStage = { root, spin, sparks, glowing: [...glowing], facing, upright };
  animateArcadeStage(stage, 0);
  return stage;
}

/**
 * Seconds the stage plays on its own, a turn and a half: under five, so the motion stops by itself
 * and needs no pause control (WCAG 2.2.2). A pointer over the icon plays it again.
 */
export const ARCADE_PLAY_SECONDS = TURN_SECONDS * 1.5;

/** The moment to draw `elapsed` seconds after the stage started playing, or null once it rests. */
export function arcadeMoment(elapsed: number): number | null {
  return elapsed < ARCADE_PLAY_SECONDS ? elapsed : null;
}

/** Moves the stage to the given moment of its animation, in seconds since it started. */
export function animateArcadeStage(stage: ArcadeStage, seconds: number): void {
  const turn = (seconds / TURN_SECONDS) * Math.PI * 2;
  stage.spin.rotation.y = turn;
  stage.root.position.y = Math.sin((seconds / FLOAT_SECONDS) * Math.PI * 2) * FLOAT_HEIGHT;
  stage.root.rotation.z = stage.upright
    ? 0
    : Math.sin((seconds / (FLOAT_SECONDS * 1.7)) * Math.PI * 2) * SWAY;

  // Both faces flash as they pass the viewer: the cosine peaks at the front and at the back.
  const gleam = Math.abs(Math.cos(turn - stage.facing)) ** GLEAM_SHARPNESS;
  const intensity = GLEAM_MIN + (GLEAM_MAX - GLEAM_MIN) * gleam;
  for (const material of stage.glowing) material.emissiveIntensity = intensity;

  stage.sparks.forEach((spark, index) => {
    const phase = (index / stage.sparks.length) * Math.PI * 2;
    // The sparks orbit against the turn of the icon, each bobbing on its own.
    const orbit = phase - seconds * 1.3;
    spark.position.set(
      Math.cos(orbit) * SPARK_RADIUS,
      Math.sin(seconds * 2.4 + phase * 2) * 0.16,
      Math.sin(orbit) * SPARK_RADIUS,
    );
    const twinkle = 0.5 + 0.5 * Math.sin(seconds * 6 + phase * 3);
    spark.scale.setScalar(0.45 + twinkle);
    spark.rotation.set(seconds * 2, seconds * 3 + phase, 0);
    spark.material.opacity = 0.35 + 0.65 * twinkle;
  });
}

/** Releases the geometries and materials of a stage once it leaves the scene. */
export function disposeArcadeStage(stage: ArcadeStage): void {
  stage.root.traverse(node => {
    const mesh = node as THREE.Mesh;
    if (!mesh.isMesh) return;
    mesh.geometry.dispose();
    const materials = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
    for (const material of materials) material.dispose();
  });
}
