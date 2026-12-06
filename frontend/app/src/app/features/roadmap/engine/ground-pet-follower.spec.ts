import * as THREE from 'three';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { GroundPetFollower } from './ground-pet-follower';

describe('ground pet freedom near an idle player', () => {
  afterEach(() => vi.restoreAllMocks());

  it('explores a bounded area without crowding the player or snapping between positions', () => {
    vi.spyOn(Math, 'random').mockReturnValue(0.7);
    const player = new THREE.Group(),
      pet = new THREE.Group();
    const follower = new GroundPetFollower(
      1,
      3.84,
      () => 0,
      () => true,
    );
    follower.update(pet, player, 0.05);
    const start = pet.position.clone();
    let explored = 0;
    for (let frame = 0; frame < 400; frame++) {
      const previous = pet.position.clone();
      follower.update(pet, player, 0.05);
      explored = Math.max(explored, pet.position.distanceTo(start));
      expect(pet.position.distanceTo(player.position)).toBeGreaterThanOrEqual(0.65 - 1e-6);
      expect(pet.position.distanceTo(player.position)).toBeLessThanOrEqual(1.8);
      expect(pet.position.distanceTo(previous)).toBeLessThan(0.15);
    }
    expect(explored).toBeGreaterThan(0.4);
  });

  it('keeps its excursions on walkable ground and away from buildings and cliffs', () => {
    vi.spyOn(Math, 'random').mockReturnValue(0.2);
    const player = new THREE.Group(),
      pet = new THREE.Group();
    const height = (x: number): number => (x > 0.15 ? -3 : 0);
    const canStand = (x: number, z: number): boolean => x <= 0.15 && !(x < -0.6 && z < -0.3);
    const follower = new GroundPetFollower(1, 3.84, height, canStand);
    follower.update(pet, player, 0.05);
    let travelled = 0;
    for (let frame = 0; frame < 500; frame++) {
      const before = pet.position.clone();
      follower.update(pet, player, 0.05);
      travelled += pet.position.distanceTo(before);
      expect(canStand(pet.position.x, pet.position.z)).toBe(true);
      expect(pet.position.y).toBe(0);
    }
    expect(travelled).toBeGreaterThan(0.5);
  });

  it('returns along its safe excursion before following the player down the stairs', () => {
    vi.spyOn(Math, 'random').mockReturnValue(0.7);
    const player = new THREE.Group(),
      pet = new THREE.Group();
    const height = (x: number, z: number): number =>
      z >= 2 ? Math.max(0, Math.min(2, 2 - x)) : x <= 0 ? 2 : 0;
    const follower = new GroundPetFollower(1, 3.84, height, () => true);
    player.position.set(-1, 2, 0);
    follower.update(pet, player, 0.05);
    const start = pet.position.clone();
    for (let frame = 0; frame < 55; frame++) follower.update(pet, player, 0.05);
    expect(pet.position.distanceTo(start)).toBeGreaterThan(0.2);
    const advance = (x: number, z: number): void => {
      const before = pet.position.clone();
      player.position.set(x, height(x, z), z);
      follower.update(pet, player, 0.05);
      expect(pet.position.distanceTo(before)).toBeLessThan(0.7);
      expect(pet.position.y).toBeCloseTo(height(pet.position.x, pet.position.z));
      if (pet.position.x > 0.1 && pet.position.x < 1.9)
        expect(pet.position.z).toBeGreaterThanOrEqual(2);
    };
    for (let z = 0.1; z <= 2.5; z += 0.1) advance(-1, z);
    for (let x = -0.9; x <= 2.5; x += 0.1) advance(x, 2.5);
    for (let z = 2.4; z >= 0; z -= 0.1) advance(2.5, z);
    expect(pet.position.distanceTo(player.position)).toBeLessThan(1.3);
  });
});
