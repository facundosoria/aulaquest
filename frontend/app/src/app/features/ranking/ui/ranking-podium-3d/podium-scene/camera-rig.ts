import * as THREE from 'three';

export const CAMERA_FOV = 46;
const BASE_DISTANCE = 11.8;
/** Half the width of the podium and the list beside it, so a narrow stage backs the camera up. */
const HALF_WIDTH = 9.0;
const DEFAULT_PHI = 1.22;
const MAX_THETA = 1;
const MIN_PHI = 0.85;
const MAX_PHI = 1.52;
/** How close and how far the wheel brings the camera, as a share of its usual distance. */
const MIN_ZOOM = 0.45;
const MAX_ZOOM = 1.9;

function clamp(value: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, value));
}

/** Orbit of the camera around the podium: a small arc to look around, never behind it. */
export class CameraRig {
  private theta = 0;
  private phi = DEFAULT_PHI;
  private goalTheta = 0;
  private goalPhi = DEFAULT_PHI;
  private zoomed = 1;
  private goalZoom = 1;
  private minZoom = MIN_ZOOM;
  private maxZoom = MAX_ZOOM;
  private readonly home: THREE.Vector3;
  private readonly goalTarget: THREE.Vector3;

  constructor(
    private readonly camera: THREE.PerspectiveCamera,
    private readonly target = new THREE.Vector3(3.7, 2.7, 0),
  ) {
    this.home = target.clone();
    this.goalTarget = target.clone();
  }

  /** Distance that keeps the three pedestals inside the width of the stage. */
  distance(aspect: number): number {
    const tan = Math.tan(THREE.MathUtils.degToRad(CAMERA_FOV / 2));
    return Math.max(BASE_DISTANCE, HALF_WIDTH / (tan * Math.max(aspect, 0.1)));
  }

  /** A drag of the pointer, in pixels, moves the goal of the camera. */
  drag(dx: number, dy: number): void {
    this.goalTheta = clamp(this.goalTheta - dx * 0.006, -MAX_THETA, MAX_THETA);
    this.goalPhi = clamp(this.goalPhi - dy * 0.004, MIN_PHI, MAX_PHI);
  }

  /** A step of the arrows: turns the goal a little around the podium, within the arc. */
  nudge(direction: -1 | 1): void {
    this.goalTheta = clamp(this.goalTheta + direction * 0.35, -MAX_THETA, MAX_THETA);
  }

  /** The wheel: a positive amount backs away, a negative one comes closer. */
  zoom(amount: number): void {
    this.goalZoom = clamp(this.goalZoom * Math.exp(amount * 0.0012), this.minZoom, this.maxZoom);
  }

  /** A step of the zoom buttons: -1 closer, 1 farther. */
  zoomStep(direction: -1 | 1): void {
    this.goalZoom = clamp(this.goalZoom * (direction > 0 ? 1.25 : 0.8), this.minZoom, this.maxZoom);
  }

  /**
   * Flies to look at one thing: `at` is the point to look at and `zoom` how close, as a share of
   * the usual distance. It eases there with the same damping as every other move.
   */
  focus(at: THREE.Vector3, zoom: number): void {
    this.goalTarget.copy(at);
    this.goalTheta = 0;
    this.goalPhi = DEFAULT_PHI - 0.12;
    this.minZoom = MIN_ZOOM;
    this.maxZoom = MAX_ZOOM;
    this.goalZoom = clamp(zoom, MIN_ZOOM, MAX_ZOOM);
  }

  /** Keeps the zoom near the current goal until the next focus or reset. */
  limitZoom(margin: number): void {
    this.minZoom = this.goalZoom * (1 - margin);
    this.maxZoom = this.goalZoom * (1 + margin);
  }

  reset(): void {
    this.goalTarget.copy(this.home);
    this.goalTheta = 0;
    this.goalPhi = DEFAULT_PHI;
    this.minZoom = MIN_ZOOM;
    this.maxZoom = MAX_ZOOM;
    this.goalZoom = 1;
  }

  /** A single-character shot, fitted independently of the full board width on narrow screens. */
  present(at: THREE.Vector3, progress: number, winner: boolean): void {
    this.goalTarget.copy(at);
    // Approach side places from the outside so the taller winner stays behind the subject.
    const ease = 1 - Math.pow(1 - progress, 3);
    this.goalTheta = winner ? -0.32 + ease * 0.48 : Math.sign(at.x) * (0.65 - ease * 0.27);
    // Crane down into a hero portrait; no shake, roll or visible light cones.
    this.goalPhi = winner ? 1.24 + ease * 0.22 : 1.18 + ease * 0.16;
    const tan = Math.tan(THREE.MathUtils.degToRad(CAMERA_FOV / 2));
    const distance = Math.max(
      (winner ? 6.1 : 6.3) - ease * 1.35,
      1.65 / (tan * Math.max(0.1, this.camera.aspect)),
    );
    this.goalZoom = distance / this.distance(this.camera.aspect);
  }

  /**
   * Moves the camera toward its goal; `damping` of 1 jumps to it. `intro` (0 to 1) holds it back
   * and above while the podium rises. Returns true while it still has somewhere to go.
   */
  update(damping: number, intro = 1): boolean {
    this.theta += (this.goalTheta - this.theta) * damping;
    this.phi += (this.goalPhi - this.phi) * damping;
    this.zoomed += (this.goalZoom - this.zoomed) * damping;
    this.target.lerp(this.goalTarget, damping);
    const r = this.distance(this.camera.aspect) * this.zoomed + (1 - intro) * 2;
    const phi = this.phi - (1 - intro) * 0.08;
    this.camera.position.set(
      this.target.x + r * Math.sin(phi) * Math.sin(this.theta),
      this.target.y + r * Math.cos(phi),
      this.target.z + r * Math.sin(phi) * Math.cos(this.theta),
    );
    this.camera.lookAt(this.target);
    return (
      intro < 1 ||
      Math.abs(this.goalTheta - this.theta) > 1e-3 ||
      Math.abs(this.goalPhi - this.phi) > 1e-3 ||
      Math.abs(this.goalZoom - this.zoomed) > 1e-3 ||
      this.target.distanceToSquared(this.goalTarget) > 1e-6
    );
  }
}
