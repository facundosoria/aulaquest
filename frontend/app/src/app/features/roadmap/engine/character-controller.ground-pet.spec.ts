import * as THREE from 'three';
import { describe, expect, it, vi } from 'vitest';
import type { AvatarBuild } from './avatar-modular.service';
import { CharacterController } from './character-controller';

type GroundMotion = (pet: THREE.Group, time: number, delta: number) => boolean;

async function world(height: (x: number, z: number) => number): Promise<{
  controller: CharacterController;
  player: THREE.Group;
  pet: THREE.Group;
  advance(x: number, z: number, dt?: number): void;
}> {
  const controller = new CharacterController({} as never, 2, 1.73);
  controller.terrainHeight = height;
  const player = new THREE.Group();
  const pet = new THREE.Group();
  const avatar: AvatarBuild = {
    group: player,
    body: player,
    baseHeight: 2,
    groundPet: pet,
    detach: vi.fn(),
    // Reproduce the shared flat-world follower unless the map supplies terrain-aware motion.
    tick: (time: number, delta: number, motion?: GroundMotion): void => {
      if (motion) motion(pet, time, delta);
      else pet.position.copy(player.position);
    },
  };
  await controller.setAvatar(avatar, new THREE.Scene());
  let time = 0;
  const advance = (x: number, z: number, dt = 0.05): void => {
    player.position.set(x, height(x, z), z);
    time += dt;
    controller.tickFx(time, dt);
  };
  return { controller, player, pet, advance };
}

const ramp = (x: number): number => Math.max(0, Math.min(2, 2 - x));
const bentStairs = (x: number, z: number): number => (z >= 2 ? ramp(x) : x <= 0 ? 2 : 0);

describe('ground pet follows the map terrain and the player trail', () => {
  it('leaves comfortable space around the player', async () => {
    const { pet, player, advance } = await world(() => 0);
    advance(0, 0);
    expect(pet.position.distanceTo(player.position)).toBeGreaterThan(0.85);
    expect(pet.position.distanceTo(player.position)).toBeLessThan(1.3);
  });

  it('stays on the upper landing until its own position reaches the descent', async () => {
    const { pet, player, advance } = await world(ramp);
    advance(-1, 0);
    for (let x = -0.9; x <= 0.3; x += 0.1) advance(x, 0);
    expect(player.position.y).toBeLessThan(2);
    expect(pet.position.x).toBeLessThan(0);
    expect(pet.position.y).toBeCloseTo(2);
  });

  it('walks around the corner and down the stairs instead of cutting across the cliff', async () => {
    const { pet, advance } = await world(bentStairs);
    const positions: THREE.Vector3[] = [];
    const sample = (x: number, z: number): void => {
      advance(x, z);
      positions.push(pet.position.clone());
      expect(pet.position.y).toBeCloseTo(bentStairs(pet.position.x, pet.position.z));
      if (pet.position.x > 0.1 && pet.position.x < 1.9)
        expect(pet.position.z).toBeGreaterThanOrEqual(2);
    };
    sample(-1, 0);
    for (let z = 0.1; z <= 2.5; z += 0.1) sample(-1, z);
    for (let x = -0.9; x <= 2.5; x += 0.1) sample(x, 2.5);
    for (let z = 2.4; z >= 0; z -= 0.1) sample(2.5, z);
    expect(pet.position.y).toBeCloseTo(0);
    for (let i = 1; i < positions.length; i++) {
      expect(Math.abs(positions[i].y - positions[i - 1].y)).toBeLessThan(0.3);
    }
  });

  it.each([30, 60, 120])(
    'keeps up while running at %i FPS without a catch-up teleport',
    async fps => {
      const { pet, player, advance } = await world(() => 0);
      advance(0, 0, 1 / fps);
      let last = pet.position.clone();
      for (let frame = 1; frame <= fps * 20; frame++) {
        advance((frame * 6.72) / fps, 0, 1 / fps);
        expect(pet.position.distanceTo(last)).toBeLessThan(9 / fps);
        expect(pet.position.distanceTo(player.position)).toBeLessThan(1.3);
        expect(pet.position.distanceTo(player.position)).toBeGreaterThan(0.3);
        last = pet.position.clone();
      }
    },
  );

  it('returns uphill along the same stairs without jumping to the player elevation', async () => {
    const { pet, advance } = await world(ramp);
    advance(3, 0);
    for (let x = 2.9; x >= -1.3; x -= 0.1) {
      const before = pet.position.y;
      advance(x, 0);
      expect(pet.position.y).toBeCloseTo(ramp(pet.position.x));
      expect(Math.abs(pet.position.y - before)).toBeLessThan(0.3);
    }
    expect(pet.position.y).toBeCloseTo(2);
  });

  it.each([
    { x: 2, z: 0 },
    { x: 40, z: 30 },
  ])('relocates with a real teleport to $x,$z and discards the old trail', async ({ x, z }) => {
    const { pet, player, advance } = await world(() => 1);
    advance(0, 0);
    advance(x, z);
    expect(pet.position.distanceTo(player.position)).toBeLessThan(1.3);
    expect(pet.position.z).toBeCloseTo(z - 1);
    expect(pet.position.y).toBe(1);
    advance(x + 0.1, z);
    expect(pet.position.x).toBeGreaterThan(x - 1);
  });
});
