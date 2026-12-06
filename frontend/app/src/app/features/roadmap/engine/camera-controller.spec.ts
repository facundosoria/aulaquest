import { describe, expect, it, vi } from 'vitest';
import * as THREE from 'three';
import { CameraController, sizeWorldRenderer, yawMovement } from './camera-controller';

function ctrl(): CameraController {
  const c = new CameraController(16 / 9);
  c.eyeHeight = 1;
  return c;
}

function character(): THREE.Group {
  const g = new THREE.Group();
  g.position.set(2, 0, 4);
  return g;
}

describe('CameraController (views)', () => {
  it('free: orbital behind and above like the previous third (default)', () => {
    const c = ctrl();
    expect(c.view).toBe('free');
    c.yaw = 0;
    c.dist = 10;
    c.height = 6;
    c.update(1, character());
    expect(c.camera.position.toArray()).toEqual([2, 6, 14]);
  });

  it('first: eyes on the head looking toward the view', () => {
    const c = ctrl();
    c.toggleView(); // switches to third
    expect(c.toggleView()).toBe('first');
    c.yaw = 0;
    c.update(1, character());
    expect(c.camera.position.toArray()).toEqual([2, 1, 3.5]);
    const dir = c.camera.getWorldDirection(new THREE.Vector3());
    expect(dir.x).toBeCloseTo(0);
    expect(dir.y).toBeCloseTo(0);
    expect(dir.z).toBeCloseTo(-1);
  });

  it('third is like free but close, behind and not responding to yaw/dist', () => {
    const c = ctrl();
    expect(c.toggleView()).toBe('third');
    // yaw/dist/height are only used by free: in third they do not move the output.
    c.yaw = 1.2;
    c.dist = 16;
    c.height = 12;
    const pj = character();
    pj.rotation.y = 0; // facing +z: camera close behind (-z)
    c.update(1, pj);
    expect(c.camera.position.toArray()).toEqual([2, 3.2, 4 - 5.5]);
    // Looks at the character with the same formula as free.
    const dir = c.camera.getWorldDirection(new THREE.Vector3());
    expect(dir.y).toBeCloseTo(-0.371, 2);
    expect(Math.hypot(dir.x, dir.z)).toBeCloseTo(0.928, 2);
  });

  it('third follows the turn with delay (no whiplash)', () => {
    const c = ctrl();
    c.toggleView(); // switches to third
    const pj = character();
    pj.rotation.y = Math.PI / 2;
    c.update(1, pj); // first frame: it hooks on
    pj.rotation.y = 0;
    c.update(0.001, pj); // sharp turn: it barely moved (k≈0.003)
    const partial = c.camera.position.toArray();
    expect(partial[0]).toBeCloseTo(2 - 5.5, 1);
    for (let i = 0; i < 300; i++) c.update(0.05, pj);
    const final = c.camera.position.toArray();
    expect(final[0]).toBeCloseTo(2, 2);
    expect(final[2]).toBeCloseTo(4 - 5.5, 2);
  });

  it('toggleView cycles Free → Third → First → Free', () => {
    const c = ctrl();
    expect(c.view).toBe('free');
    expect(c.toggleView()).toBe('third');
    expect(c.toggleView()).toBe('first');
    expect(c.toggleView()).toBe('free');
  });

  it('setView assigns the specified view directly', () => {
    const c = ctrl();
    expect(c.setView('first')).toBe('first');
    expect(c.view).toBe('first');
    expect(c.setView('third')).toBe('third');
    expect(c.view).toBe('third');
    expect(c.setView('free')).toBe('free');
    expect(c.view).toBe('free');
  });

  it('snapTo aligns third-person camera immediately without smoothing delay', () => {
    const c = ctrl();
    c.setView('third');
    const pj = character();
    pj.rotation.y = Math.PI / 2;
    c.update(1, pj); // smoothYaw is now PI / 2

    // Rotate character and snap immediately
    pj.position.set(10, 0, 20);
    pj.rotation.y = 0; // facing +z
    c.snapTo(pj);

    // Camera must immediately be at (10, 3.2, 20 - 5.5) without delay
    expect(c.camera.position.toArray()).toEqual([10, 3.2, 20 - 5.5]);
    expect(c.mode).toBe('follow');
  });
});

describe('CameraController focus (unlock trip)', () => {
  it('travels to the target, reports arrival once, holds and goes back', () => {
    const c = ctrl();
    c.yaw = 0;
    c.dist = 10;
    c.height = 6;
    c.update(1, character());
    const onArrive = vi.fn();
    const onDone = vi.fn();
    c.focusOn(new THREE.Vector3(0, 0, 0), { duration: 1, hold: 0.5, onArrive, onDone });
    expect(c.mode).toBe('focus');
    expect(c.isFocused).toBe(true);

    c.update(0.5, character());
    expect(onArrive).not.toHaveBeenCalled();
    c.update(0.5, character());
    expect(onArrive).toHaveBeenCalledOnce();
    expect(onArrive).toHaveBeenCalledTimes(1);
    expect(onDone).not.toHaveBeenCalled();

    c.update(0.2, character());
    expect(onDone).not.toHaveBeenCalled();
    c.update(0.4, character());
    expect(onDone).toHaveBeenCalledOnce();
    expect(c.mode).toBe('returning');
  });

  it('duration 0 arrives at once and never animates the trip', () => {
    const c = ctrl();
    c.yaw = 0;
    c.dist = 10;
    c.height = 6;
    c.update(1, character());
    const onArrive = vi.fn();
    c.focusOn(new THREE.Vector3(4, 0, 4), { duration: 0, hold: 1, onArrive });
    expect(onArrive).toHaveBeenCalledOnce();
    expect(c.mode).toBe('focus');
  });

  it('cancelFocus goes back without calling the pending callbacks', () => {
    const c = ctrl();
    const onArrive = vi.fn();
    const onDone = vi.fn();
    c.focusOn(new THREE.Vector3(0, 0, 0), { duration: 1, hold: 1, onArrive, onDone });
    c.cancelFocus();
    expect(c.mode).toBe('returning');
    expect(onArrive).not.toHaveBeenCalled();
    expect(onDone).not.toHaveBeenCalled();
  });

  it('starting a reading drops the focus and tells the caller it ended', () => {
    const c = ctrl();
    const onDone = vi.fn();
    c.focusOn(new THREE.Vector3(0, 0, 0), { duration: 1, hold: 1, onDone });
    c.startReading();
    expect(c.mode).toBe('reading');
    expect(onDone).toHaveBeenCalledOnce();
  });
});

describe('the canvas size', () => {
  it('leaves the size of the canvas to the CSS and follows the screen density', () => {
    const renderer = { setPixelRatio: vi.fn(), setSize: vi.fn() };
    vi.stubGlobal('devicePixelRatio', 3);

    sizeWorldRenderer(renderer, 1434, 1044);
    vi.unstubAllGlobals();

    expect(renderer.setPixelRatio).toHaveBeenCalledWith(2);
    // With inline pixels the canvas could never grow again after a browser zoom out.
    expect(renderer.setSize).toHaveBeenCalledWith(1434, 1044, false);
  });

  it('follows a canvas the layout resized, and stops when disposed', () => {
    let notify: () => void = () => undefined;
    const disconnect = vi.fn();
    vi.stubGlobal(
      'ResizeObserver',
      class {
        constructor(callback: () => void) {
          notify = callback;
        }
        observe = vi.fn();
        disconnect = disconnect;
      },
    );
    const canvas = document.createElement('canvas');
    Object.defineProperty(canvas, 'clientWidth', { value: 1400, configurable: true });
    Object.defineProperty(canvas, 'clientHeight', { value: 700, configurable: true });
    const onResize = vi.fn();
    const camera = ctrl();
    camera.bindInput(canvas, onResize);

    notify();
    camera.dispose();
    vi.unstubAllGlobals();

    expect(onResize).toHaveBeenCalledWith(1400, 700);
    expect(camera.camera.aspect).toBe(2);
    expect(disconnect).toHaveBeenCalledOnce();
  });
});

describe('yawMovement', () => {
  it('in third it inverts the front (Forward = where it looks)', () => {
    expect(yawMovement('third', 1.2, 0.3)).toBeCloseTo(0.3 + Math.PI, 10);
  });

  it('in first and free it uses the camera yaw', () => {
    expect(yawMovement('first', 1.2, 0.3)).toBe(1.2);
    expect(yawMovement('free', 1.2, 0.3)).toBe(1.2);
  });
});
