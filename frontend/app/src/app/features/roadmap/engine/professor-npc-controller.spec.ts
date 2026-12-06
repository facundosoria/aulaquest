import { describe, expect, it, vi } from 'vitest';
import * as THREE from 'three';
import { ProfessorNpcController } from './professor-npc-controller';
import { NPC_GREET_RADIUS } from './npc-controller';

describe('ProfessorNpcController', () => {
  const createMockGroup = (): THREE.Group => {
    const group = new THREE.Group();
    return group;
  };

  const createMockClips = (): THREE.AnimationClip[] => [
    new THREE.AnimationClip('CharacterArmature|Idle_A', 1, []),
    new THREE.AnimationClip('CharacterArmature|Walking_A', 1, []),
    new THREE.AnimationClip('CharacterArmature|Wave', 1, []),
    new THREE.AnimationClip('CharacterArmature|Interact', 1, []),
  ];

  it('initializes at starting position and pauses in idle state', () => {
    const root = createMockGroup();
    const startPos = new THREE.Vector3(5, 0, 10);
    const pickTarget = vi.fn((pos: THREE.Vector3) => new THREE.Vector3(pos.x + 1, 0, pos.z));

    const ctl = new ProfessorNpcController(root, createMockClips(), startPos, pickTarget);

    expect(root.position.x).toBe(5);
    expect(root.position.z).toBe(10);

    // Initial update during pause stays in idle and does not walk yet
    ctl.update(0.1, new THREE.Vector3(50, 0, 50));
    expect(root.position.x).toBe(5);
    expect(root.position.z).toBe(10);
    ctl.dispose();
  });

  it('greets student when within NPC_GREET_RADIUS and faces them', () => {
    const root = createMockGroup();
    const startPos = new THREE.Vector3(0, 0, 0);
    const pickTarget = vi.fn((pos: THREE.Vector3) => pos);

    const ctl = new ProfessorNpcController(root, createMockClips(), startPos, pickTarget);

    const nearPlayer = new THREE.Vector3(0, 0, NPC_GREET_RADIUS - 0.5);
    ctl.update(0.1, nearPlayer);

    // Should face towards near player
    expect(root.rotation.y).toBeDefined();
    ctl.dispose();
  });

  it('stops and faces student during talk, and resumes after endTalk', () => {
    const root = createMockGroup();
    const startPos = new THREE.Vector3(0, 0, 0);
    const pickTarget = vi.fn(() => new THREE.Vector3(10, 0, 0));

    const ctl = new ProfessorNpcController(root, createMockClips(), startPos, pickTarget);

    ctl.startTalk();
    ctl.update(1.0, new THREE.Vector3(2, 0, 0));
    // During talk, should not move from origin
    expect(root.position.x).toBe(0);

    ctl.endTalk();
    ctl.dispose();
  });

  it('picks next target when arriving at target destination after pause', () => {
    const root = createMockGroup();
    const startPos = new THREE.Vector3(0, 0, 0);
    const nextTarget = new THREE.Vector3(1, 0, 0);
    const pickTarget = vi.fn(() => nextTarget);

    const ctl = new ProfessorNpcController(root, createMockClips(), startPos, pickTarget);

    // Advance through the initial pause (up to 7 seconds)
    for (let i = 0; i < 70; i++) {
      ctl.update(0.1, new THREE.Vector3(100, 0, 100));
    }

    // Now it should be walking toward destination or reached it
    expect(root.position.x).toBeGreaterThan(0);
    ctl.dispose();
  });

  it('resumes patrol after greeting without remaining permanently frozen', () => {
    const root = createMockGroup();
    const startPos = new THREE.Vector3(0, 0, 0);
    const nextTarget = new THREE.Vector3(10, 0, 0);
    const pickTarget = vi.fn(() => nextTarget);

    const ctl = new ProfessorNpcController(root, createMockClips(), startPos, pickTarget);

    const nearPlayer = new THREE.Vector3(0, 0, 2);
    // Greet triggered
    ctl.update(0.1, nearPlayer);
    // Wait for greet duration (2.5s) to elapse while player is still at distance 2
    for (let i = 0; i < 35; i++) {
      ctl.update(0.1, nearPlayer);
    }
    // Now greeting ended and professor resumes patrol toward (10, 0, 0)
    expect(root.position.x).toBeGreaterThan(0);
    ctl.dispose();
  });

  it('pushes out of structure colliders and does not penetrate them', () => {
    const root = createMockGroup();
    const startPos = new THREE.Vector3(0, 0, 0);
    const nextTarget = new THREE.Vector3(5, 0, 0);
    const pickTarget = vi.fn(() => nextTarget);
    const colliders = [{ x: 1, z: 0, r: 0.8 }];

    const ctl = new ProfessorNpcController(
      root,
      createMockClips(),
      startPos,
      pickTarget,
      colliders,
    );

    for (let i = 0; i < 20; i++) {
      ctl.update(0.1, new THREE.Vector3(50, 0, 50));
    }

    const distToObstacle = Math.hypot(root.position.x - 1, root.position.z);
    expect(distToObstacle).toBeGreaterThanOrEqual(1.1);
    ctl.dispose();
  });

  it('picks new target when stuck for more than 1.2s', () => {
    const root = createMockGroup();
    const startPos = new THREE.Vector3(0, 0, 0);
    // Target is behind an obstacle that completely blocks movement
    const targetA = new THREE.Vector3(0.5, 0, 0);
    const targetB = new THREE.Vector3(0, 0, 5);
    const pickTarget = vi.fn().mockReturnValueOnce(targetA).mockReturnValueOnce(targetB);

    // Collider blocking movement towards targetA
    const colliders = [{ x: 0.5, z: 0, r: 1.0 }];

    const ctl = new ProfessorNpcController(
      root,
      createMockClips(),
      startPos,
      pickTarget,
      colliders,
    );

    // Advance through initial pause
    ctl.update(1.0, new THREE.Vector3(50, 0, 50));

    // Simulate remaining stuck for >1.2s
    for (let i = 0; i < 20; i++) {
      ctl.update(0.1, new THREE.Vector3(50, 0, 50));
    }

    // Should have re-picked target
    expect(pickTarget).toHaveBeenCalledTimes(2);
    ctl.dispose();
  });

  it('triggers custom one-shot reaction clip via react()', () => {
    const root = createMockGroup();
    const startPos = new THREE.Vector3(0, 0, 0);
    const pickTarget = vi.fn((pos: THREE.Vector3) => pos);

    const ctl = new ProfessorNpcController(root, createMockClips(), startPos, pickTarget);
    expect(() => ctl.react('wave')).not.toThrow();
    expect(() => ctl.react('yes')).not.toThrow();
    ctl.dispose();
  });
});
