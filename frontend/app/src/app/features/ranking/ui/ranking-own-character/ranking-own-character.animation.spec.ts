import { TestBed } from '@angular/core/testing';
import * as THREE from 'three';
import { GLTFLoader, type GLTF } from 'three/examples/jsm/loaders/GLTFLoader.js';
import {
  afterEach,
  beforeEach,
  describe,
  expect,
  it,
  vi,
  type Mock,
  type MockInstance,
} from 'vitest';

import {
  AvatarModularService,
  type AvatarBuild,
} from '../../../harbor/data-access/avatar-modular.service';
import { RankingOwnCharacterComponent } from './ranking-own-character.component';

const graphics = vi.hoisted(() => ({ render: vi.fn(), dispose: vi.fn() }));

/** Exercise the rendering lifecycle with real Three animation bindings, without a GPU. */
describe('Ranking character idle animation', () => {
  let body: THREE.Group;
  let group: THREE.Group;
  let arm: THREE.Object3D;
  let detach: Mock<AvatarBuild['detach']>;
  let tick: Mock<AvatarBuild['tick']>;
  let loadAnimations: MockInstance<GLTFLoader['loadAsync']>;
  let buildAvatar: Mock<() => Promise<AvatarBuild>>;
  let reduced: boolean;
  let frame: FrameRequestCallback | undefined;
  let component: {
    draw(): Promise<void>;
    cleanup(): void;
    canvas: () => { nativeElement: HTMLCanvasElement };
    ready(): boolean;
    frame: number;
    camera: THREE.Camera;
    frameBody(objects: THREE.Object3D[]): void;
    viewAspect: number;
  };

  const clip = (name = 'Idle_A', value = 0.7): THREE.AnimationClip =>
    new THREE.AnimationClip(name, 1, [
      new THREE.NumberKeyframeTrack('Arm.rotation[z]', [0, 1], [value, value + 0.2]),
    ]);
  const gltf = (animations: THREE.AnimationClip[]): GLTF =>
    ({ animations, scene: new THREE.Group(), scenes: [] }) as unknown as GLTF;

  beforeEach(() => {
    vi.clearAllMocks();
    graphics.render.mockReset();
    reduced = false;
    frame = undefined;
    vi.stubGlobal('WebGL2RenderingContext', class {});
    const renderer = {
      setPixelRatio: vi.fn(),
      setSize: vi.fn(),
      render: graphics.render,
      forceContextLoss: vi.fn(),
      dispose: graphics.dispose,
    } as unknown as THREE.WebGLRenderer;
    vi.spyOn(
      RankingOwnCharacterComponent.prototype as unknown as {
        createRenderer(canvas: HTMLCanvasElement): THREE.WebGLRenderer;
      },
      'createRenderer',
    ).mockReturnValue(renderer);
    vi.stubGlobal('matchMedia', () => ({ matches: reduced }));
    vi.stubGlobal(
      'requestAnimationFrame',
      vi.fn((callback: FrameRequestCallback) => {
        frame = callback;
        return 42;
      }),
    );
    vi.stubGlobal('cancelAnimationFrame', vi.fn());
    body = new THREE.Group();
    group = new THREE.Group();
    arm = new THREE.Object3D();
    arm.name = 'Arm';
    body.add(arm, new THREE.Mesh(new THREE.BoxGeometry(1, 2, 1)));
    group.add(body);
    detach = vi.fn<AvatarBuild['detach']>();
    tick = vi.fn<AvatarBuild['tick']>();
    buildAvatar = vi
      .fn<() => Promise<AvatarBuild>>()
      .mockResolvedValue({ group, body, baseHeight: 2, groundPet: null, tick, detach });
    loadAnimations = vi
      .spyOn(GLTFLoader.prototype, 'loadAsync')
      .mockResolvedValue(gltf([clip('Walk', 2), clip()]));
    TestBed.configureTestingModule({
      imports: [RankingOwnCharacterComponent],
      providers: [
        {
          provide: AvatarModularService,
          useValue: {
            load: vi.fn().mockResolvedValue(undefined),
            read: (): object => ({}),
            buildAvatar,
          },
        },
      ],
    });
    const fixture = TestBed.createComponent(RankingOwnCharacterComponent);
    const instance = fixture.componentInstance as unknown as typeof component;
    instance.canvas = (): { nativeElement: HTMLCanvasElement } => ({
      nativeElement: document.createElement('canvas'),
    });
    const draw = instance.draw.bind(instance);
    vi.spyOn(instance, 'draw').mockResolvedValue(undefined);
    component = {
      draw,
      cleanup: (): void => instance.cleanup(),
      ready: (): boolean => instance.ready(),
      canvas: instance.canvas,
      get frame(): number {
        return instance.frame;
      },
      get camera(): THREE.Camera {
        return instance.camera;
      },
      frameBody: (objects: THREE.Object3D[]): void => instance.frameBody(objects),
      get viewAspect(): number {
        return instance.viewAspect;
      },
      set viewAspect(value: number) {
        instance.viewAspect = value;
      },
    };
  });

  afterEach(() => {
    component.cleanup();
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('applies Idle_A to the body before the first visible render', async () => {
    graphics.render.mockImplementation(() => expect(arm.rotation.z).toBeCloseTo(0.7));
    await component.draw();
    expect(loadAnimations).toHaveBeenCalledWith(
      'assets/harbor/world/characters/Rig_Medium_General.glb',
    );
    expect(graphics.render).toHaveBeenCalledOnce();
    expect(component.ready()).toBe(true);
    expect(group.rotation.y).toBe(0);
  });

  it('reuses animation clips when the ranking character is mounted again', async () => {
    await component.draw();
    component.cleanup();
    const next = TestBed.createComponent(RankingOwnCharacterComponent);
    const instance = next.componentInstance as unknown as typeof component;
    instance.canvas = (): { nativeElement: HTMLCanvasElement } => ({
      nativeElement: document.createElement('canvas'),
    });
    const draw = instance.draw.bind(instance);
    vi.spyOn(instance, 'draw').mockResolvedValue(undefined);
    try {
      await draw();
      expect(loadAnimations).toHaveBeenCalledOnce();
    } finally {
      instance.cleanup();
    }
  });

  it('advances the idle and cosmetics on animation frames', async () => {
    await component.draw();
    tick.mockClear();
    frame?.(performance.now() + 50);
    expect(arm.rotation.z).toBeGreaterThan(0.7);
    expect(tick).toHaveBeenCalledOnce();
  });

  it('keeps the relaxed pose static with reduced motion', async () => {
    reduced = true;
    await component.draw();
    expect(arm.rotation.z).toBeCloseTo(0.7);
    expect(component.frame).toBe(0);
  });

  it('uses the first animation when Idle_A is absent', async () => {
    loadAnimations.mockResolvedValue(gltf([clip('Idle', 0.4)]));
    await component.draw();
    expect(arm.rotation.z).toBeCloseTo(0.4);
  });

  it('still displays the avatar if the animation request fails', async () => {
    loadAnimations.mockRejectedValue(new Error('offline'));
    await component.draw();
    expect(component.ready()).toBe(true);
  });

  it('still displays the avatar when no clips are available', async () => {
    loadAnimations.mockResolvedValue(gltf([]));
    await component.draw();
    expect(component.ready()).toBe(true);
  });

  it('stops and unbinds the mixer when leaving the screen', async () => {
    const stop = vi.spyOn(THREE.AnimationMixer.prototype, 'stopAllAction');
    const uncache = vi.spyOn(THREE.AnimationMixer.prototype, 'uncacheRoot');
    await component.draw();
    component.cleanup();
    expect(stop).toHaveBeenCalledOnce();
    expect(uncache).toHaveBeenCalledWith(body);
    expect(detach).toHaveBeenCalledOnce();
    expect(cancelAnimationFrame).toHaveBeenCalledWith(42);
  });

  it('detaches an avatar that finishes building after destruction', async () => {
    let finish!: (value: AvatarBuild) => void;
    buildAvatar.mockImplementation(
      () =>
        new Promise(resolve => {
          finish = resolve;
        }),
    );
    const drawing = component.draw();
    await vi.waitFor(() => expect(buildAvatar).toHaveBeenCalled());
    component.cleanup();
    finish({ group, body, baseHeight: 2, groundPet: null, tick, detach });
    await drawing;
    expect(detach).toHaveBeenCalledOnce();
    expect(loadAnimations).not.toHaveBeenCalled();
  });

  it('does not render when animation loading finishes after destruction', async () => {
    let finish!: (value: GLTF) => void;
    loadAnimations.mockImplementation(
      () =>
        new Promise(resolve => {
          finish = resolve;
        }),
    );
    const drawing = component.draw();
    await vi.waitFor(() => expect(loadAnimations).toHaveBeenCalled());
    component.cleanup();
    finish(gltf([clip()]));
    await drawing;
    expect(graphics.render).not.toHaveBeenCalled();
    expect(component.ready()).toBe(false);
  });

  it('anchors the feet to the bottom of the canvas instead of centering empty space', () => {
    component.frameBody([group]);
    const feet = new THREE.Vector3(0, -1, 0).project(component.camera);
    const head = new THREE.Vector3(0, 1, 0).project(component.camera);
    expect(feet.y).toBeCloseTo(-1, 4);
    expect(head.y).toBeGreaterThan(0.5);
    expect(head.y).toBeLessThan(1);
  });

  it('excludes hidden modular parts from the visible framing', () => {
    const hiddenPart = new THREE.Mesh(new THREE.BoxGeometry(100, 100, 100));
    hiddenPart.visible = false;
    group.add(hiddenPart);
    component.frameBody([group]);
    const head = new THREE.Vector3(0, 1, 0).project(component.camera);
    const feet = new THREE.Vector3(0, -1, 0).project(component.camera);
    expect(head.y - feet.y).toBeGreaterThan(1.5);
  });

  it('keeps a ground pet in frame while retaining the shared floor', () => {
    const pet = new THREE.Mesh(new THREE.BoxGeometry(0.6, 0.6, 0.6));
    pet.position.set(1, -0.7, 0);
    component.frameBody([group, pet]);
    const feet = new THREE.Vector3(0, -1, 0).project(component.camera);
    const petEdge = new THREE.Vector3(1.3, -1, 0).project(component.camera);
    expect(feet.y).toBeCloseTo(-1, 4);
    expect(petEdge.x).toBeLessThan(1);
    expect(petEdge.x).toBeGreaterThan(-1);
  });

  it('initializes pet positioning before the first visible render', async () => {
    graphics.render.mockImplementation(() => expect(tick).toHaveBeenCalled());
    await component.draw();
  });

  it('reserves room for a flying pet on both sides and above its initial position', () => {
    const pet = new THREE.Group();
    pet.name = 'pet_ovni';
    pet.position.set(1, 1.5, 0);
    pet.add(new THREE.Mesh(new THREE.BoxGeometry(0.6, 0.6, 0.6)));
    group.add(pet);
    component.frameBody([group]);
    const oppositeEdge = new THREE.Vector3(-1.5, 2.2, 0).project(component.camera);
    expect(oppositeEdge.x).toBeGreaterThan(-1);
    expect(oppositeEdge.y).toBeLessThan(1);
    const feet = new THREE.Vector3(0, -1, 0).project(component.camera);
    expect(feet.y).toBeCloseTo(-1, 4);
  });

  it('keeps the character prominent without reserving an inverted tractor beam above the pet', () => {
    const pet = new THREE.Group();
    pet.name = 'pet_ovni';
    pet.position.set(1, 1.2, 0);
    const beam = new THREE.Mesh(new THREE.BoxGeometry(0.8, 1.4, 0.8));
    beam.position.y = -0.7;
    pet.add(beam);
    group.add(pet);
    component.viewAspect = 1.8;
    component.frameBody([group]);
    const feet = new THREE.Vector3(0, -1, 0).project(component.camera);
    const head = new THREE.Vector3(0, 1, 0).project(component.camera);
    expect(Math.round(((head.y - feet.y) / 2) * 100)).toBeGreaterThanOrEqual(52);
    expect(feet.y).toBeCloseTo(-1, 4);
  });

  it('reduces the podium projection by twenty percent while keeping the feet on the floor', () => {
    component.frameBody([group]);
    const feet = new THREE.Vector3(0, -1, 0).project(component.camera);
    const head = new THREE.Vector3(0, 1, 0).project(component.camera);
    expect((head.y - feet.y) / 2).toBeCloseTo(0.8 / 1.04, 4);
    expect(feet.y).toBeCloseTo(-1, 4);
  });
});
