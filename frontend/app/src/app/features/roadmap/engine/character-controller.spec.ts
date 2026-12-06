import { describe, expect, it, vi } from 'vitest';
import * as THREE from 'three';
import { CharacterController } from './character-controller';
import type { View } from './camera-controller';

const ctrl = (): CharacterController => new CharacterController({} as never, 2, 1.73);

const wideWalk = (): Set<string> => {
  const s = new Set<string>();
  for (let q = -12; q <= 12; q++) for (let r = -12; r <= 12; r++) s.add(`${q},${r}`);
  return s;
};

const step = (c: CharacterController, frames: number, view: View = 'free'): void => {
  for (let i = 0; i < frames; i++) {
    c.update(0.05, i * 0.05, -Math.PI / 2, false, [], wideWalk(), 1000, null, undefined, view);
  }
};

describe('character-controller click-to-move', () => {
  it.each(['click', 'keyboard'] as const)(
    'cannot cross the full building footprint using %s',
    mode => {
      const c = ctrl();
      c.char = new THREE.Group();
      c.char.position.set(-4, 0, 0);
      const building = { x: 0, z: 0, r: 0.84, bounds: { minX: -2, maxX: 2, minZ: -1, maxZ: 1 } };
      if (mode === 'click') c.setTarget(4, 0);
      else {
        c.bindInput();
        window.dispatchEvent(new KeyboardEvent('keydown', { key: 'w' }));
        window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Shift' }));
      }
      try {
        for (let i = 0; i < 90; i++) {
          c.update(0.05, i * 0.05, -Math.PI / 2, false, [building], wideWalk(), 1000, null);
          expect(c.char.position.x).toBeLessThanOrEqual(-2.49);
        }
      } finally {
        c.dispose();
      }
    },
  );

  it('stands and walks at terrain height rather than falling to the base plane', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.terrainHeight = (x, z) => 3 + x * 0.1 + z * 0.05;
    step(c, 1);
    expect(c.char.position.y).toBeCloseTo(3);
    c.setTarget(5, 0);
    step(c, 5);
    expect(c.char.position.y).toBeGreaterThanOrEqual(
      c.terrainHeight(c.char.position.x, c.char.position.z),
    );
  });
  it('rejects climbing an unconnected cliff but allows a gradual ramp', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.terrainHeight = x => (x > 0.1 ? 3 : 0);
    c.setTarget(5, 0);
    step(c, 3);
    expect(c.char.position.x).toBeLessThanOrEqual(0.1);
    c.terrainHeight = x => x * 0.1;
    c.setTarget(5, 0);
    step(c, 10);
    expect(c.char.position.x).toBeGreaterThan(1);
  });
  it.each(['blur', 'hidden', 'outside', 'dispose'])(
    'stops a click route on %s and does not resume it on return',
    reason => {
      const c = ctrl();
      c.char = new THREE.Group();
      const canvas = document.createElement('canvas');
      document.body.append(canvas);
      c.bindInput(canvas);
      c.setRoute([
        { x: 10, z: 0 },
        { x: 20, z: 0 },
      ]);
      try {
        step(c, 2);
        if (reason === 'blur') window.dispatchEvent(new Event('blur'));
        if (reason === 'hidden') {
          vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden');
          document.dispatchEvent(new Event('visibilitychange'));
        }
        if (reason === 'outside')
          document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }));
        if (reason === 'dispose') c.dispose();
        const position = c.char.position.clone();
        expect(c.hasTarget()).toBe(false);
        window.dispatchEvent(new Event('focus'));
        step(c, 10);
        expect(c.char.position.x).toBe(position.x);
        expect(c.char.position.z).toBe(position.z);
      } finally {
        c.dispose();
        canvas.remove();
        vi.restoreAllMocks();
      }
    },
  );

  it('releases movement keys when focus is lost without a keyup', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.bindInput();
    try {
      window.dispatchEvent(new KeyboardEvent('keydown', { key: 'w' }));
      step(c, 2);
      window.dispatchEvent(new Event('blur'));
      const position = c.char.position.clone();
      step(c, 10);
      expect(c.char.position.x).toBe(position.x);
      expect(c.char.position.z).toBe(position.z);
      window.dispatchEvent(new KeyboardEvent('keydown', { key: 'w' }));
      step(c, 2);
      expect(c.char.position).not.toEqual(position);
    } finally {
      c.dispose();
    }
  });

  it('preserves the route on a map click and removes outside-click listeners on dispose', () => {
    const c = ctrl();
    const canvas = document.createElement('canvas');
    document.body.append(canvas);
    c.bindInput(canvas);
    try {
      c.setTarget(10, 0);
      canvas.dispatchEvent(new Event('pointerdown', { bubbles: true }));
      expect(c.hasTarget()).toBe(true);
      c.dispose();
      c.setTarget(10, 0);
      document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }));
      window.dispatchEvent(new Event('blur'));
      expect(c.hasTarget()).toBe(true);
    } finally {
      c.dispose();
      canvas.remove();
    }
  });

  it('cancels an active route when pressing a HUD button over the map, while allowing its click handler to assign a new route', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    const canvas = document.createElement('canvas');
    const hudButton = document.createElement('button');
    document.body.append(canvas, hudButton);
    c.bindInput(canvas);
    try {
      c.setRoute([
        { x: 10, z: 0 },
        { x: 20, z: 0 },
      ]);
      hudButton.dispatchEvent(new Event('pointerdown', { bubbles: true }));
      expect(c.hasTarget()).toBe(false);

      hudButton.addEventListener('click', () => c.setRoute([{ x: 6, z: 0 }]), { once: true });
      hudButton.dispatchEvent(new Event('pointerdown', { bubbles: true }));
      hudButton.click();
      expect(c.hasTarget()).toBe(true);
      step(c, 5);
      expect(c.char.position.x).toBeGreaterThan(0);
    } finally {
      c.dispose();
      canvas.remove();
      hudButton.remove();
    }
  });

  it('preserves Space activation when a HUD button keeps focus', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.bindInput();
    const button = document.createElement('button');
    document.body.append(button);
    button.focus();
    try {
      const event = new KeyboardEvent('keydown', { key: ' ', bubbles: true, cancelable: true });
      button.dispatchEvent(event);
      expect(event.defaultPrevented).toBe(false);
      step(c, 10);
      expect(c.char.position.length()).toBe(0);
    } finally {
      button.remove();
      c.dispose();
    }
  });
  it.each(['w', 'ArrowUp'])('moves with %s after clicking a HUD button', key => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.bindInput();
    const button = document.createElement('button');
    document.body.append(button);
    button.click();
    button.focus();
    try {
      button.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
      step(c, 10);
      expect(c.char.position.length()).toBeGreaterThan(0);
    } finally {
      button.remove();
      c.dispose();
    }
  });
  it.each(['input', 'textarea', 'select'])('keeps movement disabled while editing %s', tag => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.bindInput();
    const field = document.createElement(tag);
    document.body.append(field);
    try {
      field.dispatchEvent(new KeyboardEvent('keydown', { key: 'w', bubbles: true }));
      step(c, 10);
      expect(c.char.position.length()).toBe(0);
    } finally {
      field.remove();
      c.dispose();
    }
  });
  it('plays footsteps more frequently when running than walking', () => {
    const footstep = vi.fn();
    const c = new CharacterController({} as never, 2, 1.73, footstep);
    c.char = new THREE.Group();
    c.bindInput();
    try {
      window.dispatchEvent(new KeyboardEvent('keydown', { key: 'w' }));
      step(c, 20);
      const walking = footstep.mock.calls.length;
      footstep.mockClear();
      window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Shift' }));
      step(c, 20);
      expect(footstep.mock.calls.length).toBeGreaterThan(walking);
      expect(footstep).toHaveBeenLastCalledWith(true);
      c.setInputBlocked(true);
      footstep.mockClear();
      step(c, 20);
      expect(footstep).not.toHaveBeenCalled();
    } finally {
      c.dispose();
    }
  });
  it('plays footsteps only while actually advancing and stops when movement is locked', () => {
    const footstep = vi.fn();
    const c = new CharacterController({} as never, 2, 1.73, footstep);
    c.char = new THREE.Group();
    c.setTarget(30, 0);
    step(c, 20);
    expect(footstep).toHaveBeenCalled();
    const walkingSteps = footstep.mock.calls.length;
    c.update(0.05, 2, 0, true, [], wideWalk(), 1000, null);
    step(c, 20);
    expect(footstep).toHaveBeenCalledTimes(walkingSteps);
  });

  it('does not play footsteps when the character cannot advance into water', () => {
    const footstep = vi.fn();
    const c = new CharacterController({} as never, 2, 1.73, footstep);
    c.char = new THREE.Group();
    c.setTarget(30, 0);
    for (let i = 0; i < 20; i++) c.update(0.05, i * 0.05, 0, false, [], new Set(), 1000, null);
    expect(footstep).not.toHaveBeenCalled();
  });
  it('rounds hex coordinates without changing the visible axes when the hidden axis is largest', () => {
    const c = ctrl();
    expect(c.hexAt(2 * (0.2 + 0.2 / 2), 1.73 * 0.2)).toBe('0,0');
    expect(c.hexAt(2 * (0.3 + 0.4 / 2), 1.73 * 0.4)).toBe('0,1');
  });

  it('preserves the requested destination when a node menu releases its input block', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.setInputBlocked(true);
    c.setTarget(5, 0);
    c.setInputBlocked(false);
    step(c, 10);
    expect(c.char.position.x).toBeGreaterThan(0);
  });

  it('without a destination it does not move', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    step(c, 10);
    expect(c.char.position.x).toBe(0);
    expect(c.char.position.z).toBe(0);
    expect(c.hasTarget()).toBe(false);
  });

  it('advances toward the destination and stops on arrival', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.setTarget(5, 0);
    expect(c.hasTarget()).toBe(true);
    step(c, 60);
    expect(c.hasTarget()).toBe(false);
    expect(Math.hypot(c.char.position.x - 5, c.char.position.z)).toBeLessThan(0.35);
  });

  it('clearTarget cancels the destination', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.setTarget(5, 0);
    c.clearTarget();
    step(c, 10);
    expect(c.hasTarget()).toBe(false);
    expect(c.char.position.x).toBe(0);
  });

  it('setRoute walks through every point in order and stops at the last one', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.setRoute([
      { x: 3, z: 0 },
      { x: 3, z: 3 },
    ]);
    // Going straight to (3,3) would never get near (3,0): track how close the walk passes by it
    let closestToCorner = Infinity;
    for (let i = 0; i < 120; i++) {
      step(c, 1);
      closestToCorner = Math.min(
        closestToCorner,
        Math.hypot(c.char.position.x - 3, c.char.position.z),
      );
    }
    expect(closestToCorner).toBeLessThan(0.5);
    expect(c.hasTarget()).toBe(false);
    expect(Math.hypot(c.char.position.x - 3, c.char.position.z - 3)).toBeLessThan(0.35);
  });

  it('clearTarget also drops the rest of a route', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.setRoute([
      { x: 3, z: 0 },
      { x: 3, z: 3 },
    ]);
    c.clearTarget();
    step(c, 10);
    expect(c.hasTarget()).toBe(false);
    expect(c.char.position.x).toBe(0);
  });

  it('setTarget replaces a route that was being walked', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.setRoute([
      { x: 3, z: 0 },
      { x: 3, z: 3 },
    ]);
    c.setTarget(-3, 0);
    step(c, 80);
    expect(c.hasTarget()).toBe(false);
    expect(Math.hypot(c.char.position.x + 3, c.char.position.z)).toBeLessThan(0.35);
  });

  it('an empty route leaves the character without a destination', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.setRoute([]);
    expect(c.hasTarget()).toBe(false);
  });

  it('a spot outside a collider plus the character radius is reached, not given up as stuck', () => {
    // Tower at (6,0) with the world's collider (sx 0.42 = 0.84); the push-out adds sx 0.25 = 0.5
    const tower = [{ x: 6, z: 0, r: 0.84 }];
    // The spot sits beside the tower (1.49 from its center, outside 0.84 + 0.5), not in front
    const spot = { x: 6, z: 1.49 };
    const c = ctrl();
    c.char = new THREE.Group();
    c.setTarget(spot.x, spot.z);
    for (let i = 0; i < 120; i++) {
      c.update(0.05, i * 0.05, -Math.PI / 2, false, tower, wideWalk(), 1000, null);
    }
    expect(c.hasTarget()).toBe(false);
    expect(Math.hypot(c.char.position.x - spot.x, c.char.position.z - spot.z)).toBeLessThan(0.35);
  });

  it('unreachable destination is cancelled after getting stuck', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.setTarget(5, 0);
    // only the initial hex is walkable: every step bounces
    for (let i = 0; i < 80; i++) {
      c.update(0.05, i * 0.05, -Math.PI / 2, false, [], new Set(['0,0']), 1000, null);
    }
    expect(c.hasTarget()).toBe(false);
  });

  it('base speed: advances 1.92*sx per second (+20%)', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.setTarget(50, 0);
    step(c, 10);
    // 10 frames × 0.05s × 1.92 × sx(2) = 1.92
    expect(c.char.position.x).toBeCloseTo(1.92, 2);
  });

  it('with Shift it runs 1.75 times faster', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.bindInput();
    try {
      window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Shift' }));
      window.dispatchEvent(new KeyboardEvent('keydown', { key: 'w' }));
      step(c, 10);
      // 10 × 0.05 × 1.92 × 2 × 1.75 = 3.36
      expect(c.char.position.x).toBeCloseTo(3.36, 2);
      window.dispatchEvent(new KeyboardEvent('keyup', { key: 'Shift' }));
      window.dispatchEvent(new KeyboardEvent('keyup', { key: 'w' }));
    } finally {
      c.dispose();
    }
  });

  it('in third A turns in place without moving', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.bindInput();
    try {
      window.dispatchEvent(new KeyboardEvent('keydown', { key: 'a' }));
      step(c, 20, 'third');
      window.dispatchEvent(new KeyboardEvent('keyup', { key: 'a' }));
      // 20 × 0.05 × 2.6 rad/s turned, null displacement (it used to pirouette).
      expect(c.char.rotation.y).toBeCloseTo(2.6, 2);
      expect(Math.hypot(c.char.position.x, c.char.position.z)).toBe(0);
    } finally {
      c.dispose();
    }
  });

  it("in third W advances toward the character's front", () => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.char.rotation.y = Math.PI / 2; // front +x
    c.bindInput();
    try {
      window.dispatchEvent(new KeyboardEvent('keydown', { key: 'w' }));
      step(c, 10, 'third');
      window.dispatchEvent(new KeyboardEvent('keyup', { key: 'w' }));
      expect(c.char.position.x).toBeCloseTo(1.92, 2);
      expect(c.char.position.z).toBeCloseTo(0, 2);
    } finally {
      c.dispose();
    }
  });

  it('in third S moves back without flipping the character (no flip-flop)', () => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.char.rotation.y = Math.PI / 2; // front +x
    c.bindInput();
    try {
      window.dispatchEvent(new KeyboardEvent('keydown', { key: 's' }));
      step(c, 10, 'third');
      window.dispatchEvent(new KeyboardEvent('keyup', { key: 's' }));
      // Moves back facing forward: same distance as W but in -x, front intact.
      expect(c.char.position.x).toBeCloseTo(-1.92, 2);
      expect(c.char.position.z).toBeCloseTo(0, 2);
      expect(c.char.rotation.y).toBeCloseTo(Math.PI / 2, 6);
    } finally {
      c.dispose();
    }
  });
});

describe('character-controller emotes', () => {
  const emoteClip = (): THREE.AnimationClip => new THREE.AnimationClip('emote', 1, []);
  const withMixer = (): CharacterController => {
    const c = ctrl();
    c.char = new THREE.Group();
    c.mixer = new THREE.AnimationMixer(c.char);
    return c;
  };

  it('plays an emote while standing and returns to idle when it ends', () => {
    const c = withMixer();
    expect(c.playEmote(emoteClip())).toBe(true);
    expect(c.isEmoting()).toBe(true);
    step(c, 10);
    expect(c.isEmoting()).toBe(true);
    step(c, 12);
    expect(c.isEmoting()).toBe(false);
    c.dispose();
  });

  it('does not slide the character while the emote runs', () => {
    const c = withMixer();
    c.playEmote(emoteClip());
    step(c, 5);
    expect(c.char?.position.length()).toBe(0);
    c.dispose();
  });

  it('cuts the emote short when the student moves', () => {
    const c = withMixer();
    c.bindInput();
    c.playEmote(emoteClip());
    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'w' }));
    step(c, 2);
    window.dispatchEvent(new KeyboardEvent('keyup', { key: 'w' }));
    expect(c.isEmoting()).toBe(false);
    expect(c.char?.position.length()).toBeGreaterThan(0);
    c.dispose();
  });

  it('refuses an emote while walking to a destination or without a rig', () => {
    const c = withMixer();
    c.setTarget(5, 5);
    expect(c.playEmote(emoteClip())).toBe(false);
    expect(ctrl().playEmote(emoteClip())).toBe(false);
    c.dispose();
  });

  it('stops the emote when an overlay locks the controls', () => {
    const c = withMixer();
    c.playEmote(emoteClip());
    c.setInputBlocked(true);
    step(c, 1);
    expect(c.isEmoting()).toBe(false);
    expect(c.playEmote(emoteClip())).toBe(false);
    c.dispose();
  });
});
