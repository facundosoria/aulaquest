import * as THREE from 'three';

export type CameraMode = 'follow' | 'reading' | 'dialogue' | 'returning' | 'focus';

/** Camera view: third (from behind), first (on the head) or free (orbital). */
export type View = 'third' | 'first' | 'free';

/** What a camera trip to a point does, and when the caller hears about it. */
export interface CameraFocusOptions {
  /** Seconds it takes to reach the point; 0 snaps there. Defaults to 0.9. */
  duration?: number;
  /** Seconds it stays framing the point before going back to the character. */
  hold?: number;
  /** Called once, when the camera reaches the point (or right away when duration is 0). */
  onArrive?: () => void;
  /** Called once, when the focus ends and the camera goes back to the character. */
  onDone?: () => void;
}

const FOCUS_DURATION = 0.9;
/** Radians/second the camera drifts around a held focus target (view "3", free/orbital). */
const FOCUS_ORBIT_SPEED = 0.18;

/**
 * Sizes the drawing buffer of a world. The CSS keeps sizing the canvas: inline pixels would pin it,
 * and after a browser zoom out it could never grow back to its container.
 */
export function sizeWorldRenderer(
  renderer: Pick<THREE.WebGLRenderer, 'setPixelRatio' | 'setSize'>,
  width: number,
  height: number,
): void {
  renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2));
  renderer.setSize(width, height, false);
}

/**
 * Base movement yaw: in third it moves relative to the character's front
 * (the +π inverts the camera yaw convention, which looks toward the character);
 * in the rest, relative to the camera as always.
 */
export function yawMovement(view: View, camYaw: number, facingYaw: number): number {
  return view === 'third' ? facingYaw + Math.PI : camYaw;
}

// Close, fixed framing of the third (free uses the user's yaw/dist/height).
const THIRD_PERSON_DIST = 5.5;
const THIRD_PERSON_HEIGHT = 3.2;

export class CameraController {
  public camera: THREE.PerspectiveCamera;
  public yaw = -Math.PI / 2; // look east by default
  public dist = 10;
  public height = 6;
  public mode: CameraMode = 'follow';
  public view: View = 'free';
  /** Eye height above the feet (set by the world according to the real scale). */
  public eyeHeight = 1.2;

  private returnT = 0;
  private fromPos = new THREE.Vector3();
  private savedCam = { yaw: -Math.PI / 2, dist: 10, height: 6 };
  /** Who the character talks to (dialogue mode) and which side of the pair the camera takes. */
  private talkTo = new THREE.Vector3();
  private talkSide = 1;
  private disposers: (() => void)[] = [];
  /** Smoothed facing for third: the camera stays behind without whiplash. */
  private smoothYaw: number | null = null;
  private tmp = new THREE.Vector3();
  // Trip to a point of the map (an unlock): where it starts and ends, and how it is going.
  private focusFrom = new THREE.Vector3();
  private focusFromLook = new THREE.Vector3();
  private focusTo = new THREE.Vector3();
  private focusLook = new THREE.Vector3();
  private focusT = 0;
  private focusDuration = FOCUS_DURATION;
  private focusHold = 0;
  private focusHoldT = 0;
  private focusArrived = false;
  private focusOnArrive?: () => void;
  private focusOnDone?: () => void;
  // Orbit around the target while held (view "3" / free's own motion), picked up where the
  // approach left the camera so the hold does not jump to a different angle.
  private focusOrbitCenter = new THREE.Vector3();
  private focusOrbitDist = 0;
  private focusOrbitHeight = 0;
  private focusOrbitYaw = 0;

  constructor(aspect: number) {
    this.camera = new THREE.PerspectiveCamera(55, aspect, 0.1, 300);
  }

  bindInput(canvas: HTMLCanvasElement, onResize?: (w: number, h: number) => void): void {
    let drag = false;
    let lx = 0;
    let ly = 0;

    // Camera with left button (or touch): the right one moves the character
    const pd = (e: PointerEvent): void => {
      if (e.pointerType === 'mouse' && e.button !== 0) return;
      drag = true;
      lx = e.clientX;
      ly = e.clientY;
      canvas.setPointerCapture(e.pointerId);
    };

    const pm = (e: PointerEvent): void => {
      // Third is fixed at the shoulder: it does not move. First rotates the view (yaw);
      // free also raises/lowers the height.
      if (!drag || this.mode !== 'follow' || this.view === 'third') return;
      this.yaw -= (e.clientX - lx) * 0.005;
      if (this.view === 'free') {
        this.height = Math.min(12, Math.max(2, this.height + (e.clientY - ly) * 0.02));
      }
      lx = e.clientX;
      ly = e.clientY;
    };

    const pu = (): void => {
      drag = false;
    };

    const wh = (e: WheelEvent): void => {
      if (this.mode !== 'follow' || this.view !== 'free') return;
      e.preventDefault();
      this.dist = Math.min(16, Math.max(4, this.dist + (e.deltaY > 0 ? 1 : -1)));
    };

    const rs = (): void => {
      // Read from the layout: the CSS sizes the canvas, the renderer only follows it.
      const w = canvas.clientWidth || window.innerWidth;
      const h = canvas.clientHeight || window.innerHeight;
      this.camera.aspect = w / h;
      this.camera.updateProjectionMatrix();
      onResize?.(w, h);
    };

    // No browser menu: the right button moves the character
    const cm = (e: MouseEvent): void => {
      e.preventDefault();
    };

    canvas.addEventListener('pointerdown', pd);
    canvas.addEventListener('pointermove', pm);
    canvas.addEventListener('pointerup', pu);
    canvas.addEventListener('wheel', wh, { passive: false });
    canvas.addEventListener('contextmenu', cm);
    window.addEventListener('resize', rs);
    // The layout can change the canvas without a window resize (the side menu opening).
    const observer = typeof ResizeObserver === 'undefined' ? null : new ResizeObserver(rs);
    observer?.observe(canvas);

    this.disposers.push(() => {
      observer?.disconnect();
      canvas.removeEventListener('pointerdown', pd);
      canvas.removeEventListener('pointermove', pm);
      canvas.removeEventListener('pointerup', pu);
      canvas.removeEventListener('wheel', wh);
      canvas.removeEventListener('contextmenu', cm);
      window.removeEventListener('resize', rs);
    });
  }

  /** Toggles in order Free → Third → First; returns the active view. */
  toggleView(): View {
    const next = this.view === 'free' ? 'third' : this.view === 'third' ? 'first' : 'free';
    return this.setView(next);
  }

  /** Sets a specific camera view; returns the active view. */
  setView(view: View): View {
    this.view = view;
    return this.view;
  }

  /** Snaps the camera immediately behind/around the character with no swoop or smoothing delay. */
  snapTo(char: THREE.Object3D): void {
    this.mode = 'follow';
    this.smoothYaw = char.rotation.y;
    this.update(0, char);
  }

  startReading(): void {
    this.dropFocus();
    this.savedCam = { yaw: this.yaw, dist: this.dist, height: this.height };
    this.mode = 'reading';
  }

  /**
   * Conversation framing: side shot of the character and `other` facing each other. The camera
   * takes the side of the pair it is already on, so it does not swing across the board.
   */
  startDialogue(char: THREE.Object3D, other: THREE.Vector3): void {
    this.dropFocus();
    this.savedCam = { yaw: this.yaw, dist: this.dist, height: this.height };
    this.talkTo.copy(other);
    const a = char.position;
    const px = -(other.z - a.z);
    const pz = other.x - a.x;
    const cx = this.camera.position.x - (a.x + other.x) / 2;
    const cz = this.camera.position.z - (a.z + other.z) / 2;
    this.talkSide = px * cx + pz * cz >= 0 ? 1 : -1;
    this.mode = 'dialogue';
  }

  /** Back to the normal view after a conversation (same smooth return as after reading). */
  finishDialogue(): void {
    this.finishReading();
  }

  finishReading(): void {
    this.mode = 'returning';
    this.returnT = 0;
    this.fromPos.copy(this.camera.position);
    this.yaw = this.savedCam.yaw;
    this.dist = this.savedCam.dist;
    this.height = this.savedCam.height;
  }

  /**
   * Takes the camera to `target` (the base of a node or an island) and holds the framing for
   * `hold` seconds, then goes back to the character. Used by the unlock celebration; the caller
   * is told when the camera gets there (to show the sign) and when the trip is over.
   */
  focusOn(target: THREE.Vector3, options: CameraFocusOptions = {}): void {
    this.focusFrom.copy(this.camera.position);
    // The gaze leaves from where it was looking: interpolating it avoids a jump in the first frame.
    this.camera.getWorldDirection(this.tmp);
    this.focusFromLook.copy(this.camera.position).addScaledVector(this.tmp, 6);
    this.focusLook.set(target.x, target.y + 1, target.z);
    const dist =
      this.view === 'third' ? THIRD_PERSON_DIST + 1.2 : Math.max(5, Math.min(9, this.dist));
    const height =
      this.view === 'third' ? THIRD_PERSON_HEIGHT + 1.2 : Math.max(3.5, this.height * 0.75);
    this.focusTo.set(
      target.x + Math.sin(this.yaw) * dist,
      target.y + height,
      target.z + Math.cos(this.yaw) * dist,
    );
    // The hold orbits around the same framing the approach arrives at: same center, radius and
    // height, starting at the approach's own yaw so it picks up smoothly instead of snapping.
    this.focusOrbitCenter.set(target.x, target.y + 1, target.z);
    this.focusOrbitDist = dist;
    this.focusOrbitHeight = target.y + height;
    this.focusOrbitYaw = this.yaw;
    this.focusDuration = options.duration ?? FOCUS_DURATION;
    this.focusHold = options.hold ?? 0;
    this.focusHoldT = 0;
    this.focusT = 0;
    this.focusArrived = false;
    this.focusOnArrive = options.onArrive;
    this.focusOnDone = options.onDone;
    this.mode = 'focus';
    // No travel (duration 0): the camera is there at once and the caller hears about it now.
    if (this.focusDuration <= 0) this.updateFocus(0, this.focusLook);
  }

  /** Whether the camera is on its way to (or framing) a point of the map. */
  get isFocused(): boolean {
    return this.mode === 'focus';
  }

  /** Ends the trip and goes back to the character without calling the pending callbacks. */
  cancelFocus(): void {
    if (this.mode !== 'focus') return;
    this.finishFocus(false);
  }

  /** Leaves the focus for another framing (reading, dialogue), telling the caller it ended. */
  private dropFocus(): void {
    if (this.mode !== 'focus') return;
    this.finishFocus(true);
  }

  /** Goes back to the character; `notify` says whether the caller's onDone runs. */
  private finishFocus(notify: boolean): void {
    this.mode = 'returning';
    this.returnT = 0;
    this.fromPos.copy(this.camera.position);
    this.focusOnArrive = undefined;
    const done = this.focusOnDone;
    this.focusOnDone = undefined;
    if (notify) done?.();
  }

  /** One frame of the trip: travel to the point, report arrival, hold, then go back. */
  private updateFocus(dt: number, look: THREE.Vector3): void {
    if (this.focusT < 1) {
      this.focusT =
        this.focusDuration <= 0 ? 1 : Math.min(1, this.focusT + dt / this.focusDuration);
      const k = this.focusT * this.focusT * (3 - 2 * this.focusT); // smoothstep
      this.camera.position.lerpVectors(this.focusFrom, this.focusTo, k);
      look.lerpVectors(this.focusFromLook, this.focusLook, k);
      this.camera.lookAt(look);
    } else {
      // Held: drift slowly around the target (view "3" / free's own motion) instead of staying
      // locked in one framing, so the reveal keeps a little life to it.
      this.focusOrbitYaw += dt * FOCUS_ORBIT_SPEED;
      this.camera.position.set(
        this.focusOrbitCenter.x + Math.sin(this.focusOrbitYaw) * this.focusOrbitDist,
        this.focusOrbitHeight,
        this.focusOrbitCenter.z + Math.cos(this.focusOrbitYaw) * this.focusOrbitDist,
      );
      this.camera.lookAt(this.focusLook);
    }
    if (!this.focusArrived && this.focusT >= 1) {
      this.focusArrived = true;
      const arrive = this.focusOnArrive;
      this.focusOnArrive = undefined;
      arrive?.();
      return;
    }
    if (!this.focusArrived) return;
    this.focusHoldT += dt;
    if (this.focusHoldT >= this.focusHold) this.finishFocus(true);
  }

  update(dt: number, char: THREE.Object3D): void {
    const cam = this.camera;
    const charPos = char.position;

    if (this.mode === 'focus') {
      this.updateFocus(dt, this.tmp);
    } else if (this.mode === 'reading') {
      const ry = char.rotation.y;
      const fx = Math.sin(ry);
      const fz = Math.cos(ry);
      const k = 1 - Math.exp(-5 * dt);
      cam.position.x += (charPos.x + fx * 2.6 - cam.position.x) * k;
      cam.position.y += (charPos.y + 1.6 - cam.position.y) * k;
      cam.position.z += (charPos.z + fz * 2.6 - cam.position.z) * k;
      cam.lookAt(charPos.x, charPos.y + 1, charPos.z);
    } else if (this.mode === 'dialogue') {
      const b = this.talkTo;
      const mx = (charPos.x + b.x) / 2;
      const mz = (charPos.z + b.z) / 2;
      const len = Math.hypot(b.x - charPos.x, b.z - charPos.z) || 1;
      const px = (-(b.z - charPos.z) / len) * this.talkSide;
      const pz = ((b.x - charPos.x) / len) * this.talkSide;
      const dist = Math.max(3.2, len * 1.7);
      const k = 1 - Math.exp(-4 * dt);
      cam.position.x += (mx + px * dist - cam.position.x) * k;
      cam.position.y += (charPos.y + 1.5 - cam.position.y) * k;
      cam.position.z += (mz + pz * dist - cam.position.z) * k;
      cam.lookAt(mx, charPos.y + 0.9, mz);
    } else if (this.mode === 'returning') {
      this.returnT = Math.min(1, this.returnT + dt / 0.9);
      const k = this.returnT * this.returnT * (3 - 2 * this.returnT); // smoothstep
      this.positionView(this.tmp, char, dt);
      cam.position.set(
        this.fromPos.x + (this.tmp.x - this.fromPos.x) * k,
        this.fromPos.y + (this.tmp.y - this.fromPos.y) * k,
        this.fromPos.z + (this.tmp.z - this.fromPos.z) * k,
      );
      cam.lookAt(charPos.x, charPos.y + 1, charPos.z);
      if (this.returnT >= 1) this.mode = 'follow';
    } else if (this.view === 'first') {
      // First person: eyes on the head looking at the view (moving is
      // relative to the camera). The body is hidden from the
      // CharacterController; the pet stays visible.
      const fx = -Math.sin(this.yaw);
      const fz = -Math.cos(this.yaw);
      const ox = charPos.x + fx * 0.5;
      const oy = charPos.y + this.eyeHeight;
      const oz = charPos.z + fz * 0.5;
      cam.position.set(ox, oy, oz);
      cam.lookAt(ox + fx * 10, oy, oz + fz * 10);
    } else {
      // Third and free share tracking (position + gaze at the character):
      // the difference lives in positionView (close and fixed vs the user's orbital).
      this.positionView(this.tmp, char, dt);
      cam.position.copy(this.tmp);
      cam.lookAt(charPos.x, charPos.y + 1, charPos.z);
    }
  }

  /**
   * Tracking position (third and free look at the character +1).
   * Third: same as free but close and behind your facing with delay,
   * not responding to drag or zoom. Free: user's orbital.
   */
  private positionView(out: THREE.Vector3, char: THREE.Object3D, dt: number): THREE.Vector3 {
    const charPos = char.position;
    if (this.view === 'third') {
      const ry = char.rotation.y;
      this.smoothYaw ??= ry;
      let d = ry - this.smoothYaw;
      while (d > Math.PI) d -= Math.PI * 2;
      while (d < -Math.PI) d += Math.PI * 2;
      this.smoothYaw += d * (1 - Math.exp(-3 * dt));
      // Negated: the camera goes BEHIND (free goes at the user's angle).
      return out.set(
        charPos.x - Math.sin(this.smoothYaw) * THIRD_PERSON_DIST,
        charPos.y + THIRD_PERSON_HEIGHT,
        charPos.z - Math.cos(this.smoothYaw) * THIRD_PERSON_DIST,
      );
    }
    return out.set(
      charPos.x + Math.sin(this.yaw) * this.dist,
      charPos.y + this.height,
      charPos.z + Math.cos(this.yaw) * this.dist,
    );
  }

  dispose(): void {
    this.disposers.forEach(d => d());
    this.disposers = [];
  }
}
