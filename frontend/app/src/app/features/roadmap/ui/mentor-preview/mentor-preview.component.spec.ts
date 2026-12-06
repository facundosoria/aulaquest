import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AvatarModularService, type AvatarBuild } from '../../engine/avatar-modular.service';
import { AvatarAnimationsService } from '../../../harbor/data-access/avatar-animations.service';
import {
  sanitizeModularConfig,
  type AvatarModularConfig,
} from '../../../harbor/data-access/avatar-config';
import * as THREE from 'three';

import { findBone, MentorPreviewComponent, relaxedArmDirection } from './mentor-preview.component';

describe('MentorPreviewComponent', () => {
  it('lets the player rotate the preview with keyboard and pointer drag', () => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: AvatarModularService, useValue: { buildAvatar: vi.fn() } },
      ],
    });
    const fixture = TestBed.createComponent(MentorPreviewComponent);
    fixture.componentRef.setInput('name', 'Ana');
    fixture.componentRef.setInput('avatarConfig', sanitizeModularConfig(null));
    fixture.detectChanges();
    const preview = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.preview')!;
    expect(preview.getAttribute('role')).toBe('group');
    expect(preview.getAttribute('tabindex')).toBe('0');
    expect(preview.querySelector('.preview-rotate-hint')).toBeNull();

    preview.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    const afterKeyboard = fixture.componentInstance.rotationY();
    expect(afterKeyboard).toBeGreaterThan(0);

    const down = new MouseEvent('pointerdown', { clientX: 100, bubbles: true });
    Object.defineProperty(down, 'pointerId', { value: 1 });
    Object.defineProperty(down, 'isPrimary', { value: true });
    Object.defineProperty(down, 'button', { value: 0 });
    preview.dispatchEvent(down);
    const move = new MouseEvent('pointermove', { clientX: 160, bubbles: true });
    Object.defineProperty(move, 'pointerId', { value: 1 });
    preview.dispatchEvent(move);
    expect(fixture.componentInstance.rotationY()).not.toBe(afterKeyboard);
    fixture.destroy();
  });

  it('releases the WebGL context of the preview when the component is destroyed', () => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: AvatarModularService, useValue: { buildAvatar: vi.fn() } },
      ],
    });
    const fixture = TestBed.createComponent(MentorPreviewComponent);
    fixture.componentRef.setInput('name', 'Ana');
    fixture.componentRef.setInput('avatarConfig', sanitizeModularConfig(null));
    fixture.detectChanges();
    const renderer = {
      forceContextLoss: vi.fn(),
      dispose: vi.fn(),
    } as unknown as THREE.WebGLRenderer;
    const component = fixture.componentInstance as unknown as {
      renderer: THREE.WebGLRenderer | null;
    };
    component.renderer = renderer;

    fixture.destroy();

    expect(renderer.forceContextLoss).toHaveBeenCalledOnce();
    expect(renderer.dispose).toHaveBeenCalledOnce();
  });

  it('evaluates Idle_A and initializes pet placement for a full player preview', async () => {
    const body = new THREE.Group();
    body.add(new THREE.Mesh(new THREE.BoxGeometry(1, 2, 1)));
    const group = new THREE.Group();
    group.add(body);
    // A large flying companion must never influence the player camera zoom.
    const flyingPet = new THREE.Mesh(new THREE.BoxGeometry(8, 8, 8));
    flyingPet.position.set(5, 10, 0);
    group.add(flyingPet);
    const tick = vi.fn();
    const detach = vi.fn();
    const clip = new THREE.AnimationClip('Idle_A', 1, [
      new THREE.NumberKeyframeTrack('.position[x]', [0, 1], [0.25, 0.25]),
    ]);
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: AvatarAnimationsService,
          useValue: { loadClips: (): Promise<THREE.AnimationClip[]> => Promise.resolve([clip]) },
        },
        {
          provide: AvatarModularService,
          useValue: {
            buildAvatar: (): Promise<AvatarBuild> =>
              Promise.resolve({ group, body, baseHeight: 2, groundPet: null, tick, detach }),
          },
        },
      ],
    });
    const fixture = TestBed.createComponent(MentorPreviewComponent);
    fixture.componentRef.setInput('name', 'Ana');
    fixture.componentRef.setInput('avatarConfig', sanitizeModularConfig(null));
    await (
      fixture.componentInstance as unknown as {
        show(): Promise<void>;
      }
    ).show();
    expect(body.position.x).toBeCloseTo(0.25);
    expect(tick).toHaveBeenCalledWith(0, 0);
    const camera = (fixture.componentInstance as unknown as { camera: THREE.PerspectiveCamera })
      .camera;
    expect(camera.position.z).toBeCloseTo((1 / Math.tan(Math.PI / 12)) * 1.15);
    fixture.destroy();
    expect(detach).toHaveBeenCalledOnce();
  });
  it('uses updateInPlace when modifying accessories or modular parts without changing class', async () => {
    const body = new THREE.Group();
    const group = new THREE.Group();
    group.add(body);
    const tick = vi.fn();
    const detach = vi.fn();
    const updateInPlace = vi.fn().mockResolvedValue({ groundPetChanged: false });
    const buildAvatar = vi.fn().mockResolvedValue({
      group,
      body,
      baseHeight: 2,
      groundPet: null,
      tick,
      detach,
      updateInPlace,
    });
    const clip = new THREE.AnimationClip('Idle_A', 1, []);

    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: AvatarAnimationsService,
          useValue: { loadClips: (): Promise<THREE.AnimationClip[]> => Promise.resolve([clip]) },
        },
        {
          provide: AvatarModularService,
          useValue: { buildAvatar },
        },
      ],
    });
    const fixture = TestBed.createComponent(MentorPreviewComponent);
    const initialConfig = sanitizeModularConfig({
      characterClass: 'Knight',
      rightHandItem: 'none',
    });
    fixture.componentRef.setInput('avatarConfig', initialConfig);
    const previewInstance = fixture.componentInstance as unknown as {
      show(): Promise<void>;
    };

    // First render: full build
    await previewInstance.show();
    expect(buildAvatar).toHaveBeenCalledTimes(1);
    expect(updateInPlace).not.toHaveBeenCalled();

    // Second render: equip an axe (class remains Knight) -> fast path updateInPlace
    const updatedConfig = { ...initialConfig, rightHandItem: '2H_Axe.gltf' };
    fixture.componentRef.setInput('avatarConfig', updatedConfig);
    await previewInstance.show();

    expect(updateInPlace).toHaveBeenCalledTimes(1);
    expect(buildAvatar).toHaveBeenCalledTimes(1);

    fixture.destroy();
  });

  it('does not re-mount a stale weapon when switching rapidly from weapon to none with deferred loads', async () => {
    const body = new THREE.Group();
    const group = new THREE.Group();
    group.add(body);
    const rHand = new THREE.Group();
    rHand.name = 'handr';
    body.add(rHand);
    const tick = vi.fn();
    const detach = vi.fn();

    let weaponResolve!: (val: { groundPetChanged: boolean }) => void;
    const weaponPromise = new Promise<{ groundPetChanged: boolean }>(resolve => {
      weaponResolve = resolve;
    });

    let handsGen = 0;
    const updateInPlace = vi
      .fn<
        (
          prev: AvatarModularConfig,
          next: AvatarModularConfig,
        ) => Promise<{ groundPetChanged: boolean }>
      >()
      .mockImplementation(
        (
          prev: AvatarModularConfig,
          next: AvatarModularConfig,
        ): Promise<{ groundPetChanged: boolean }> => {
          const handsChanged = prev.rightHandItem !== next.rightHandItem;
          if (handsChanged) {
            const myHandsGen = ++handsGen;
            const isStale = (): boolean => myHandsGen !== handsGen;
            if (next.rightHandItem && next.rightHandItem !== 'none') {
              return weaponPromise.then(res => {
                if (isStale()) return { groundPetChanged: false };
                while (rHand.children.length > 0) rHand.remove(rHand.children[0]);
                const weaponMesh = new THREE.Mesh();
                weaponMesh.name = 'axe';
                rHand.add(weaponMesh);
                return res;
              });
            } else {
              if (isStale()) return Promise.resolve({ groundPetChanged: false });
              while (rHand.children.length > 0) rHand.remove(rHand.children[0]);
              return Promise.resolve({ groundPetChanged: false });
            }
          }
          return Promise.resolve({ groundPetChanged: false });
        },
      );

    const buildAvatar = vi.fn().mockResolvedValue({
      group,
      body,
      baseHeight: 2,
      groundPet: null,
      tick,
      detach,
      updateInPlace,
    });
    const clip = new THREE.AnimationClip('Idle_A', 1, []);

    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: AvatarAnimationsService,
          useValue: { loadClips: (): Promise<THREE.AnimationClip[]> => Promise.resolve([clip]) },
        },
        {
          provide: AvatarModularService,
          useValue: { buildAvatar },
        },
      ],
    });
    const fixture = TestBed.createComponent(MentorPreviewComponent);
    const initialConfig = sanitizeModularConfig({
      characterClass: 'Knight',
      rightHandItem: 'none',
    });
    fixture.componentRef.setInput('avatarConfig', initialConfig);
    const previewInstance = fixture.componentInstance as unknown as {
      show(): Promise<void>;
    };

    // Initial build
    await previewInstance.show();
    expect(rHand.children).toHaveLength(0);

    // Rapid selection 1: select weapon (deferred load)
    const axeConfig = { ...initialConfig, rightHandItem: '2H_Axe.gltf' };
    fixture.componentRef.setInput('avatarConfig', axeConfig);
    const axePromise = previewInstance.show();

    // Rapid selection 2: select none before weapon finishes loading
    const noneConfig = { ...initialConfig, rightHandItem: 'none' };
    fixture.componentRef.setInput('avatarConfig', noneConfig);
    const nonePromise = previewInstance.show();

    // Call 2 completes quickly and clears hand
    await nonePromise;
    expect(rHand.children).toHaveLength(0);

    // Call 1 deferred load resolves LAST
    weaponResolve({ groundPetChanged: false });
    await axePromise;

    // Hand must remain empty; stale weapon must never be mounted
    expect(rHand.children).toHaveLength(0);

    fixture.destroy();
  });

  it('preserves a deferred weapon load when an intervening selection only changes the pet', async () => {
    const body = new THREE.Group();
    const group = new THREE.Group();
    group.add(body);
    const rHand = new THREE.Group();
    rHand.name = 'handr';
    body.add(rHand);
    const tick = vi.fn();
    const detach = vi.fn();

    let weaponResolve!: (val: { groundPetChanged: boolean }) => void;
    const weaponPromise = new Promise<{ groundPetChanged: boolean }>(resolve => {
      weaponResolve = resolve;
    });

    let handsGen = 0;
    const updateInPlace = vi
      .fn<
        (
          prev: AvatarModularConfig,
          next: AvatarModularConfig,
        ) => Promise<{ groundPetChanged: boolean }>
      >()
      .mockImplementation(
        (
          prev: AvatarModularConfig,
          next: AvatarModularConfig,
        ): Promise<{ groundPetChanged: boolean }> => {
          const handsChanged = prev.rightHandItem !== next.rightHandItem;
          const petChanged = prev.pet !== next.pet;
          if (handsChanged) {
            const myHandsGen = ++handsGen;
            const isStale = (): boolean => myHandsGen !== handsGen;
            if (next.rightHandItem && next.rightHandItem !== 'none') {
              return weaponPromise.then(res => {
                if (isStale()) return { groundPetChanged: false };
                while (rHand.children.length > 0) rHand.remove(rHand.children[0]);
                const weaponMesh = new THREE.Mesh();
                weaponMesh.name = 'axe';
                rHand.add(weaponMesh);
                return res;
              });
            } else {
              if (isStale()) return Promise.resolve({ groundPetChanged: false });
              while (rHand.children.length > 0) rHand.remove(rHand.children[0]);
              return Promise.resolve({ groundPetChanged: false });
            }
          }
          return Promise.resolve({ groundPetChanged: petChanged });
        },
      );

    const buildAvatar = vi.fn().mockResolvedValue({
      group,
      body,
      baseHeight: 2,
      groundPet: null,
      tick,
      detach,
      updateInPlace,
    });
    const clip = new THREE.AnimationClip('Idle_A', 1, []);

    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: AvatarAnimationsService,
          useValue: { loadClips: (): Promise<THREE.AnimationClip[]> => Promise.resolve([clip]) },
        },
        {
          provide: AvatarModularService,
          useValue: { buildAvatar },
        },
      ],
    });
    const fixture = TestBed.createComponent(MentorPreviewComponent);
    const initialConfig = sanitizeModularConfig({
      characterClass: 'Knight',
      rightHandItem: 'none',
      pet: 'none',
    });
    fixture.componentRef.setInput('avatarConfig', initialConfig);
    const previewInstance = fixture.componentInstance as unknown as {
      show(): Promise<void>;
    };

    // Initial build
    await previewInstance.show();
    expect(rHand.children).toHaveLength(0);

    // Call 1: select weapon (deferred load)
    const axeConfig = { ...initialConfig, rightHandItem: '2H_Axe.gltf' };
    fixture.componentRef.setInput('avatarConfig', axeConfig);
    const axePromise = previewInstance.show();

    // Call 2: user changes pet while weapon is still loading (keeping axe)
    const petConfig = { ...axeConfig, pet: 'robot' };
    fixture.componentRef.setInput('avatarConfig', petConfig);
    const petPromise = previewInstance.show();

    // Call 2 completes pet update
    await petPromise;

    // Call 1's deferred weapon load resolves
    weaponResolve({ groundPetChanged: false });
    await axePromise;

    // Weapon MUST be mounted because hands did not change in Call 2
    expect(rHand.children).toHaveLength(1);
    expect(rHand.children[0].name).toBe('axe');

    fixture.destroy();
  });

  it('describes the guide for screen readers and explains a missing WebGL', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: AvatarModularService, useValue: { buildAvatar: vi.fn() } },
      ],
    });
    const fixture = TestBed.createComponent(MentorPreviewComponent);
    fixture.componentRef.setInput('name', 'Marta');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    const canvas = el.querySelector('canvas');
    expect(canvas?.getAttribute('role')).toBe('img');
    expect(canvas?.getAttribute('aria-label')).toBe('Vista previa de Marta');
    // The test browser has no WebGL: the page says so instead of a blank box
    expect(el.textContent).toContain('no puede mostrar la vista previa 3D');
    fixture.destroy();
  });

  it('drops the box background only when transparent', () => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: AvatarModularService, useValue: { buildAvatar: vi.fn() } },
      ],
    });
    const fixture = TestBed.createComponent(MentorPreviewComponent);
    fixture.componentRef.setInput('name', 'Hernán');
    fixture.detectChanges();
    const box = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector('.preview');
    expect(box()?.classList.contains('transparent')).toBe(false);
    expect(box()?.classList.contains('companion')).toBe(false);

    fixture.componentRef.setInput('transparent', true);
    fixture.componentRef.setInput('waving', true);
    fixture.componentRef.setInput('companion', 'fox');
    fixture.detectChanges();
    expect(box()?.classList.contains('transparent')).toBe(true);
    expect(box()?.classList.contains('companion')).toBe(true);
    fixture.destroy();
  });
});

describe('findBone', () => {
  function rig(names: string[]): THREE.Group {
    const root = new THREE.Group();
    for (const name of names) {
      const bone = new THREE.Bone();
      bone.name = name;
      root.add(bone);
    }
    return root;
  }

  it('finds a bone by its runtime name (GLTFLoader drops the dots)', () => {
    const root = rig(['upperarml', 'lowerarmr', 'upperarmr', 'handr']);

    expect(findBone(root, 'upperarmr')?.name).toBe('upperarmr');
    expect(findBone(root, 'upperarm.r')?.name).toBe('upperarmr');
  });

  it('also matches the raw rig name, ignoring case, and tells left from right', () => {
    expect(findBone(rig(['UpperArm.R']), 'upperarmr')?.name).toBe('UpperArm.R');
    expect(findBone(rig(['upperarml', 'upperarm.l']), 'upperarmr')).toBeNull();
  });

  it('ignores nodes that are not bones', () => {
    const root = new THREE.Group();
    const node = new THREE.Object3D();
    node.name = 'head';
    root.add(node);

    expect(findBone(root, 'head')).toBeNull();
  });
});

describe('relaxedArmDirection', () => {
  it('points down and slightly away from the body on the given side', () => {
    const left = relaxedArmDirection(-1);
    const right = relaxedArmDirection(1);

    expect(left.y).toBeLessThan(-0.9);
    expect(left.x).toBeLessThan(0);
    expect(right.x).toBeCloseTo(-left.x);
    // About 17 degrees away from the body line by default, more when asked.
    expect(Math.atan2(Math.abs(left.x), -left.y)).toBeCloseTo(Math.atan(0.3));
    expect(relaxedArmDirection(-1, 0.42).x).toBeLessThan(left.x);
    expect(left.length()).toBeCloseTo(1);
  });
});
