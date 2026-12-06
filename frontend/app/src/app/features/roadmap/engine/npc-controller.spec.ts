import * as THREE from 'three';
import { describe, expect, it } from 'vitest';
import { NPC_GREET_RADIUS, NpcController } from './npc-controller';

const FAR = new THREE.Vector3(100, 0, 100);

function npc(): NpcController {
  // No clips: animation calls are no-ops, so this checks movement and behaviour only
  return new NpcController(
    new THREE.Group(),
    [],
    [new THREE.Vector3(0, 0, 0), new THREE.Vector3(2, 0, 0)],
  );
}

/** Runs `seconds` of frames at 60 fps. */
function run(c: NpcController, seconds: number, player: THREE.Vector3): void {
  for (let i = 0; i < seconds * 60; i++) c.update(1 / 60, player);
}

describe('NpcController', () => {
  it('starts at the first end and walks to the other one after its pause', () => {
    const c = npc();
    expect(c.root.position.x).toBe(0);
    run(c, 1, FAR);
    expect(c.root.position.x).toBe(0); // still looking around
    run(c, 4, FAR);
    expect(c.root.position.x).toBeGreaterThan(0.5);
  });

  it('stops patrolling and turns to the student when they come close', () => {
    const c = npc();
    run(c, 3.5, FAR); // on its way
    const x = c.root.position.x;
    const player = new THREE.Vector3(x, 0, NPC_GREET_RADIUS - 1);
    run(c, 2, player);
    expect(c.root.position.x).toBeCloseTo(x, 5);
    // Facing +Z means looking at the student, who stands straight ahead on Z
    expect(Math.abs(c.root.rotation.y)).toBeLessThan(0.1);
  });

  it('keeps still while talking and resumes the patrol once the student leaves', () => {
    const c = npc();
    const near = new THREE.Vector3(0, 0, 1);
    run(c, 1, near);
    c.startTalk();
    run(c, 5, near);
    expect(c.root.position.x).toBe(0);
    c.endTalk();
    run(c, 6, FAR);
    expect(c.root.position.x).toBeGreaterThan(0.5);
  });

  it('ignores reactions the model has no clip for', () => {
    expect(() => npc().react('yes')).not.toThrow();
  });
});
