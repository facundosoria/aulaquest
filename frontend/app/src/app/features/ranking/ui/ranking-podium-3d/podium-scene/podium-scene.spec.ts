import * as THREE from 'three';
import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from 'vitest';

import type { RankingPodiumListRow, RankingPodiumStageStep } from '../ranking-podium-3d.models';
import { CameraRig } from './camera-rig';
import { buildEffects } from './effects';
import { buildBoard } from './board';
import { buildTitleBanner } from './title-banner';
import { fitPodiumAvatar } from './podium-avatar';
import type { AvatarBuild } from '../../../../harbor/data-access/avatar-modular.service';
import { disposeObject } from './dispose';
import { PodiumStage } from './podium-stage';
import { AdaptiveQuality, MAX_PIXEL_RATIO, MIN_PIXEL_RATIO, startingPixelRatio } from './quality';

const step = (
  tier: RankingPodiumStageStep['tier'],
  over: Partial<RankingPodiumStageStep> = {},
): RankingPodiumStageStep => ({
  tier,
  medalKey: `ranking.page.topThree.${tier}`,
  position: 1,
  label: 'Compilador Ágil',
  isMe: false,
  others: 0,
  value: 100,
  metric: 'xp',
  ...over,
});

/** A 2D context that only records what is written, since jsdom draws nothing. */
function stubCanvasContext(): Mock<(text: string) => void> {
  const fillText = vi.fn<(text: string) => void>();
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue({
    clearRect: vi.fn(),
    fillRect: vi.fn(),
    save: vi.fn(),
    restore: vi.fn(),
    beginPath: vi.fn(),
    moveTo: vi.fn(),
    lineTo: vi.fn(),
    closePath: vi.fn(),
    arc: vi.fn(),
    fill: vi.fn(),
    stroke: vi.fn(),
    fillText,
    measureText: (text: string) => ({ width: text.length * 4 }),
    createImageData: (w: number, h: number) => ({ data: new Uint8ClampedArray(w * h * 4) }),
    putImageData: vi.fn(),
  } as unknown as RenderingContext);
  return fillText;
}

describe('AdaptiveQuality', () => {
  const feed = (quality: AdaptiveQuality, frameMs: number, frames: number): boolean[] =>
    Array.from({ length: frames }, () => quality.sample(frameMs));

  it('starts at the screen pixel ratio, capped', () => {
    expect(startingPixelRatio(3)).toBe(MAX_PIXEL_RATIO);
    expect(startingPixelRatio(1)).toBe(1);
    expect(startingPixelRatio(0.2)).toBe(MIN_PIXEL_RATIO);
  });

  it('keeps its quality while frames are fast', () => {
    const quality = new AdaptiveQuality(2);

    expect(feed(quality, 16, 90).some(Boolean)).toBe(false);
    expect(quality.pixelRatio).toBe(MAX_PIXEL_RATIO);
    expect(quality.level).toBe('high');
  });

  it('lowers the resolution first, then the shadows, and never goes back up', () => {
    const quality = new AdaptiveQuality(2);

    // 30 slow frames = one notch.
    feed(quality, 40, 30);
    expect(quality.pixelRatio).toBeCloseTo(MAX_PIXEL_RATIO - 0.15);
    feed(quality, 40, 30 * 9);
    expect(quality.pixelRatio).toBe(MIN_PIXEL_RATIO);
    expect(quality.level).toBe('high');

    feed(quality, 40, 30);
    expect(quality.level).toBe('medium');
    feed(quality, 40, 30);
    expect(quality.level).toBe('low');
    expect(feed(quality, 40, 30).some(Boolean)).toBe(false);

    feed(quality, 10, 300);
    expect(quality.level).toBe('low');
    expect(quality.pixelRatio).toBe(MIN_PIXEL_RATIO);
  });

  it('does not count a frame after a pause as a slow scene', () => {
    const quality = new AdaptiveQuality(2);

    feed(quality, 5000, 60);
    expect(quality.pixelRatio).toBe(MAX_PIXEL_RATIO);
  });
});

describe('CameraRig', () => {
  const rig = (): { camera: THREE.PerspectiveCamera; rig: CameraRig } => {
    const camera = new THREE.PerspectiveCamera(46, 2, 0.1, 100);
    return { camera, rig: new CameraRig(camera) };
  };

  it('backs the camera up on a narrow stage so the three pedestals fit', () => {
    const { rig: wide } = rig();

    expect(wide.distance(2)).toBeCloseTo(11.8);
    expect(wide.distance(0.8)).toBeGreaterThan(wide.distance(2));
  });

  it('never goes around behind the podium and comes back on reset', () => {
    const { camera, rig: orbit } = rig();
    orbit.drag(-100000, -100000);
    orbit.update(1);

    expect(camera.position.x).toBeGreaterThan(3);
    expect(camera.position.z).toBeGreaterThan(0);
    orbit.reset();
    orbit.update(1);
    expect(camera.position.x).toBeCloseTo(3.7);
  });

  it('reports whether it is still moving, and holds back during the entrance', () => {
    const { rig: orbit } = rig();

    expect(orbit.update(1)).toBe(false);
    expect(orbit.update(1, 0.5)).toBe(true);
    orbit.drag(50, 0);
    expect(orbit.update(0.1)).toBe(true);
    expect(orbit.update(1)).toBe(false);
  });
});

describe('PodiumStage', () => {
  beforeEach(() => {
    stubCanvasContext();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('stands a figure only on the steps somebody holds, at the final pose', () => {
    const stage = new PodiumStage();
    stage.update([step('gold'), step('silver', { label: null, position: null }), step('bronze')]);
    stage.pose(Infinity, 0, false);

    const visible = stage.group.children
      .filter(child => child.type === 'Group')
      .map(group => group.children[1]?.visible);
    expect(visible).toEqual([true, false, true]);
  });

  it('writes the place, the name and the points on each plaque, and the empty text on a free step', () => {
    const fillText = stubCanvasContext();
    const stage = new PodiumStage();
    stage.setTexts({ xp: 'XP', score: 'Nota', empty: 'Libre' });
    fillText.mockClear();
    stage.update([
      step('gold', { position: 1, label: 'Ana', value: 120 }),
      step('silver', { position: 2, value: 90, metric: 'score' }),
      step('bronze', { label: null, position: null }),
    ]);

    const written = fillText.mock.calls.map(([text]) => text);
    expect(written).toEqual(
      expect.arrayContaining(['1', 'Ana', '120 XP', '2', 'Compilador Ágil', '90 Nota', 'Libre']),
    );
  });

  it('omits the score line entirely when the teacher hides XP', () => {
    const fillText = stubCanvasContext();
    const stage = new PodiumStage();
    stage.setTexts({ xp: 'XP', score: 'Nota', empty: 'Libre' });
    fillText.mockClear();
    stage.update([step('gold', { label: 'Alumno oculto', value: null })]);

    const written = fillText.mock.calls.map(([text]) => text);
    expect(written).toContain('Alumno oculto');
    expect(written).not.toContain('— XP');
    expect(written).not.toContain('XP');
  });

  it('rises step by step and holds still at the start of the entrance', () => {
    const stage = new PodiumStage();
    stage.update([step('gold'), step('silver'), step('bronze')]);
    const [gold, silver, bronze] = stage.group.children.filter(child => child.type === 'Group');

    stage.pose(0, 0, false);
    expect([gold, silver, bronze].map(g => g?.visible)).toEqual([false, false, false]);
    stage.pose(0.4, 0, false);
    expect([gold?.visible, silver?.visible, bronze?.visible]).toEqual([false, true, true]);
    stage.pose(Infinity, 0, false);
    expect([gold, silver, bronze].map(g => Math.abs(g?.position.y ?? 1))).toEqual([0, 0, 0]);
  });

  it('uses the same medal-platform dimensions and placement for the nearby and full podiums', () => {
    const stage = new PodiumStage();
    const nearby = (['gold', 'silver', 'bronze'] as const).map((tier, index) =>
      step(tier, { variant: 'nearby', position: index + 86, isMe: tier === 'gold' }),
    );
    const platforms = stage.group.children.filter(child => child.type === 'Group');
    const heights = (): number[] => {
      stage.group.updateMatrixWorld(true);
      return platforms.map(group => new THREE.Box3().setFromObject(group.children[0]).max.y);
    };

    stage.update([step('gold'), step('silver'), step('bronze')]);
    stage.pose(Infinity, 0, false);
    const fullHeights = heights();
    const fullDepths = platforms.map(group => group.position.z);
    const [gold, silver, bronze] = fullHeights;
    expect(gold).toBeGreaterThan(silver);
    expect(silver).toBeGreaterThan(bronze);

    stage.update(nearby);
    stage.pose(Infinity, 0, false);
    expect(heights()).toEqual(fullHeights);
    expect(platforms.map(group => group.position.z)).toEqual(fullDepths);
  });

  it('keeps every standard in front of the stone and clear of the floor and top', () => {
    const stage = new PodiumStage();
    stage.update([step('gold'), step('silver'), step('bronze')]);
    stage.pose(Infinity, 0, false);
    stage.group.updateMatrixWorld(true);
    for (const tier of stage.group.children) {
      const stone = new THREE.Box3().setFromObject(tier.children[0]);
      const standard = new THREE.Box3().setFromObject(tier.children[2]);
      expect(standard.min.z).toBeGreaterThan(stone.max.z + 0.04);
      expect(standard.min.y).toBeGreaterThan(stone.min.y + 0.2);
      expect(standard.max.y).toBeLessThan(stone.max.y - 0.15);
      expect(standard.min.x).toBeGreaterThan(stone.min.x);
      expect(standard.max.x).toBeLessThan(stone.max.x);
    }
  });

  it('keeps its draw calls low: instanced parts, not a mesh per piece', () => {
    const stage = new PodiumStage();
    let meshes = 0;
    stage.group.traverse(object => {
      if (object instanceof THREE.Mesh) meshes += 1;
    });

    // Three pedestals with their figures and a floor, well under the ~75 meshes per pedestal
    // the prototype used.
    expect(meshes).toBeLessThan(150);
  });
});

describe('disposeObject', () => {
  it('frees geometries, materials, their textures and the instanced parts', () => {
    const geometry = new THREE.BoxGeometry();
    const texture = new THREE.Texture();
    const material = new THREE.MeshBasicMaterial({ map: texture });
    const instanced = new THREE.InstancedMesh(geometry, material, 2);
    const root = new THREE.Group();
    root.add(new THREE.Mesh(geometry, material), instanced);
    const spies = [
      vi.spyOn(geometry, 'dispose'),
      vi.spyOn(material, 'dispose'),
      vi.spyOn(texture, 'dispose'),
      vi.spyOn(instanced, 'dispose'),
    ];

    disposeObject(root);

    spies.forEach(spy => expect(spy).toHaveBeenCalled());
  });
});

describe('CameraRig arrows', () => {
  it('turns around the podium a step at a time and stops at the end of the arc', () => {
    const camera = new THREE.PerspectiveCamera(46, 2, 0.1, 100);
    const rig = new CameraRig(camera);

    rig.nudge(1);
    rig.update(1);
    const oneStep = camera.position.x;
    expect(oneStep).toBeGreaterThan(3);

    for (let i = 0; i < 10; i++) rig.nudge(1);
    rig.update(1);
    const atTheEnd = camera.position.x;
    expect(atTheEnd).toBeGreaterThan(oneStep);

    rig.nudge(1);
    rig.update(1);
    expect(camera.position.x).toBeCloseTo(atTheEnd);
    rig.nudge(-1);
    rig.reset();
    rig.update(1);
    expect(camera.position.x).toBeCloseTo(3.7);
  });
});

describe('CameraRig focus', () => {
  it('flies to look at a point, closer, and comes back on reset', () => {
    const camera = new THREE.PerspectiveCamera(46, 2, 0.1, 100);
    const rig = new CameraRig(camera);
    rig.update(1);
    const far = camera.position.distanceTo(new THREE.Vector3(3, 1.8, 0));

    rig.focus(new THREE.Vector3(10, 3, 0), 0.5);
    expect(rig.update(0.3)).toBe(true);
    for (let i = 0; i < 80; i++) rig.update(0.3);
    expect(rig.update(0.3)).toBe(false);
    expect(camera.position.x).toBeCloseTo(10, 0);
    expect(camera.position.distanceTo(new THREE.Vector3(10, 3, 0))).toBeLessThan(far);

    rig.reset();
    rig.update(1);
    expect(camera.position.x).toBeCloseTo(3.7);
  });
});

describe('buildEffects', () => {
  const seeded = (): (() => number) => {
    let seed = 7;
    return () => {
      seed = (seed * 16807) % 2147483647;
      return seed / 2147483647;
    };
  };
  const positionsOf = (group: THREE.Group): Float32Array => {
    const points = group.children.find(child => child instanceof THREE.Points) as THREE.Points;
    return points.geometry.attributes['position'].array as Float32Array;
  };

  it('has 45 motes in a single draw call without a visible light cone', () => {
    const { group } = buildEffects(seeded());

    expect(group.children.filter(child => child instanceof THREE.Points)).toHaveLength(1);
    expect(group.children.filter(child => child instanceof THREE.Mesh)).toHaveLength(0);
    expect(positionsOf(group)).toHaveLength(45 * 3);
  });

  it('hangs the motes still without animation, and lifts them with it', () => {
    const effects = buildEffects(seeded());
    effects.update(0, false);
    const rest = Array.from(positionsOf(effects.group));

    effects.update(50, false);
    expect(Array.from(positionsOf(effects.group))).toEqual(rest);

    effects.update(50, true);
    const moved = Array.from(positionsOf(effects.group));
    expect(moved).not.toEqual(rest);
    expect(moved.every(Number.isFinite)).toBe(true);
  });
});

describe('PodiumStage avatars', () => {
  beforeEach(() => {
    stubCanvasContext();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  /** [figure, mount] of each tier group, gold first. */
  const slots = (stage: PodiumStage): { figure: THREE.Object3D; mount: THREE.Object3D }[] =>
    stage.group.children
      .filter(child => child.type === 'Group')
      .map(tierGroup => {
        const operator = tierGroup.children[1];
        return { figure: operator.children[0], mount: operator.children[1] };
      });

  it('stands an avatar on its step, with no figure there', () => {
    const stage = new PodiumStage();
    stage.update([step('gold'), step('silver'), step('bronze')]);
    const gold = new THREE.Group();
    const silver = new THREE.Group();
    stage.attachAvatar('gold', gold);
    stage.attachAvatar('silver', silver);

    expect(gold.parent).toBe(slots(stage)[0].mount);
    expect(silver.parent).toBe(slots(stage)[1].mount);
    expect(slots(stage).map(slot => slot.figure.visible)).toEqual([false, false, false]);
  });

  it('shows no robot unless a step falls back to the figure, and takes avatars away', () => {
    const stage = new PodiumStage();
    const gold = new THREE.Group();
    stage.attachAvatar('gold', gold);
    stage.attachAvatar('bronze', 'figure');

    expect(slots(stage).map(slot => slot.figure.visible)).toEqual([false, false, true]);
    stage.attachAvatar('gold', null);
    expect(gold.parent).toBeNull();
  });
});

describe('fitPodiumAvatar', () => {
  /** A body two units tall, centered on the origin, in a group the avatar service would give. */
  const buildOf = (): {
    build: AvatarBuild;
    tick: ReturnType<typeof vi.fn>;
    detach: ReturnType<typeof vi.fn>;
  } => {
    const body = new THREE.Group();
    body.add(new THREE.Mesh(new THREE.BoxGeometry(1, 2, 1), new THREE.MeshBasicMaterial()));
    const group = new THREE.Group();
    group.add(body);
    const tick = vi.fn();
    const detach = vi.fn();
    return {
      build: { group, body, groundPet: null, tick, detach } as unknown as AvatarBuild,
      tick,
      detach,
    };
  };

  it('scales the avatar to the height asked and stands its feet on the floor', () => {
    const { build } = buildOf();

    const avatar = fitPodiumAvatar(build, [], 1);

    expect(build.group.scale.y).toBeCloseTo(0.5);
    const feet = build.group.position.y + -1 * build.group.scale.y;
    expect(feet).toBeCloseTo(0);
    expect(avatar.group.children).toContain(build.group);
  });

  it('waits for a dance request, returns to idle and can be replayed or stopped', () => {
    const { build } = buildOf();
    const chest = new THREE.Bone();
    chest.name = 'chest';
    build.body.add(chest);
    const idle = new THREE.AnimationClip('Idle_A', 1, [
      new THREE.NumberKeyframeTrack('chest.rotation[z]', [0, 1], [0, 0]),
    ]);
    const celebration = new THREE.AnimationClip('WinnerBreakdance', 2, [
      new THREE.NumberKeyframeTrack('chest.rotation[z]', [0, 2], [0.5, 0.5]),
    ]);
    const avatar = fitPodiumAvatar(build, [idle], 1, celebration);
    avatar.tick(0, 0, false);
    for (let i = 0; i < 20; i++) avatar.tick(i / 10, 0.1);
    expect(chest.rotation.z).toBeCloseTo(0);
    avatar.setDancing(true);
    for (let i = 0; i < 8; i++) avatar.tick(i / 10 + 1, 0.1);
    expect(chest.rotation.z).toBeGreaterThan(0.4);
    for (let i = 0; i < 100; i++) avatar.tick(i / 10 + 3, 0.1);
    expect(chest.rotation.z).toBeCloseTo(0);
    expect(avatar.isDancing()).toBe(false);
    avatar.setDancing(true);
    expect(avatar.isDancing()).toBe(true);
    avatar.tick(14, 0.4);
    avatar.setDancing(false);
    avatar.tick(15, 0.5);
    expect(chest.rotation.z).toBeCloseTo(0);
    avatar.dispose();
    const reduced = fitPodiumAvatar(build, [idle], 1, celebration);
    reduced.setDancing(true);
    reduced.tick(1, 0, false);
    for (let i = 0; i < 20; i++) reduced.tick(i / 10 + 2, 0.1);
    expect(chest.rotation.z).toBeCloseTo(0);
    reduced.dispose();
  });

  it('moves the animations of the build, and lets it go without disposing its parts', () => {
    const { build, tick, detach } = buildOf();
    const avatar = fitPodiumAvatar(build, [new THREE.AnimationClip('Idle_A', 1, [])], 1);

    avatar.tick(2, 0.016);
    expect(tick).toHaveBeenLastCalledWith(2, 0.016);

    const geometry = (build.body.children[0] as THREE.Mesh).geometry;
    const spy = vi.spyOn(geometry, 'dispose');
    avatar.dispose();
    expect(detach).toHaveBeenCalledTimes(1);
    expect(spy).not.toHaveBeenCalled();
  });
});

describe('buildTitleBanner', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('writes the title and, under it, the course', () => {
    const fillText = stubCanvasContext();
    const banner = buildTitleBanner();
    banner.setContent('Ranking', 'Programación IV');

    expect(fillText.mock.calls.map(call => call[0])).toEqual(['Ranking', 'Programación IV']);
  });

  it('writes only the title when there is no course', () => {
    const fillText = stubCanvasContext();
    buildTitleBanner().setContent('Ranking', null);

    expect(fillText.mock.calls.map(call => call[0])).toEqual(['Ranking']);
  });
});

describe('buildBoard', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  const row = (
    position: number,
    over: Partial<RankingPodiumListRow> = {},
  ): RankingPodiumListRow => ({
    position,
    label: 'Alias ' + position,
    value: 300 - position,
    metric: 'xp',
    isMe: false,
    standing: 'regular',
    gapBefore: false,
    level: 7,
    badges: 2,
    mandatoryPct: 80,
    percentile: 70,
    ...over,
  });
  const texts = {
    title: 'Clasificación',
    xp: 'XP',
    score: 'Nota',
    level: 'Nivel',
    badges: 'Insignias',
    mandatory: 'Obligatorios',
    percentile: 'Percentil',
  };
  const faceHeight = (board: ReturnType<typeof buildBoard>): number => {
    const face = board.group.children.find(
      child => child instanceof THREE.Mesh && child.geometry instanceof THREE.PlaneGeometry,
    ) as THREE.Mesh<THREE.PlaneGeometry> | undefined;
    return face?.geometry.parameters.height ?? 0;
  };

  it('writes the header, the columns and then every row: place, points, level, badges, progress and name', () => {
    const fillText = stubCanvasContext();
    const board = buildBoard();
    board.setRows([row(4), row(5, { value: 77, metric: 'score', level: null, badges: 0 })], texts);

    expect(fillText.mock.calls.map(call => call[0])).toEqual([
      'Clasificación',
      'NIVEL',
      'INSIGNIAS',
      'OBLIGATORIOS',
      'PERCENTIL',
      'XP',
      '4',
      '296 XP',
      '7',
      '2',
      '80 %',
      '70',
      'Alias 4',
      '5',
      '77 Nota',
      '—',
      '0',
      '80 %',
      '70',
      'Alias 5',
    ]);
  });

  it('leaves the percentile out while the zones are off (RF-RNK-09)', () => {
    const fillText = stubCanvasContext();
    buildBoard().setRows([row(4, { percentile: null })], texts);

    const written = fillText.mock.calls.map(call => call[0]);
    expect(written).not.toContain('PERCENTIL');
    expect(written).not.toContain('70');
  });

  it('draws the displayed row number and a shared-place mark on the ranking board', () => {
    const fillText = stubCanvasContext();
    const context = document.createElement('canvas').getContext('2d')!;
    buildBoard().setRows([row(17, { sharedPosition: 16 })], texts);

    const written = fillText.mock.calls.map(call => call[0]);
    expect(written).toContain('17');
    expect(written).not.toContain('16');
    expect(context.stroke).toHaveBeenCalledOnce();
  });

  it('blurs configured peer columns on the 3D board while keeping the own row readable', () => {
    const fillText = stubCanvasContext();
    buildBoard().setRows(
      [
        row(4, {
          label: 'Private peer',
          value: 296,
          level: null,
          badges: null,
          mandatoryPct: null,
          percentile: null,
          blurredFields: ['NAME', 'LEVEL', 'XP', 'BADGES', 'PERCENTILE', 'STATE'],
        }),
        row(5, { label: 'Own student', value: 295, isMe: true }),
      ],
      texts,
    );

    const written = fillText.mock.calls.map(call => call[0]);
    expect(written).not.toContain('Private peer');
    expect(written).not.toContain('296 XP');
    expect(written).toContain('Own student');
    expect(written).toContain('295 XP');
    expect(written).not.toContain('—');
  });

  it('is one plane that grows with the rows, the gaps and the cutoffs, with no piece on another', () => {
    stubCanvasContext();
    const board = buildBoard();
    board.setRows([row(4), row(5)], texts);
    const plain = faceHeight(board);
    board.setRows([row(4), row(5), row(12, { gapBefore: true })], texts, [
      { zone: 'p90', beforeRow: 1, label: 'P90 · hasta el puesto 4 de 30' },
    ]);

    expect(faceHeight(board)).toBeGreaterThan(plain + 0.5);
    expect(board.group.children.filter(child => child instanceof THREE.Mesh)).toHaveLength(4);
  });

  it('marks the cutoffs with their captions and writes the own row', () => {
    const fillText = stubCanvasContext();
    const board = buildBoard();
    board.setRows(
      [row(3), row(5, { isMe: true }), row(28, { gapBefore: true, hidden: true })],
      texts,
      [
        { zone: 'p90', beforeRow: 2, label: 'P90 · hasta el puesto 10 de 30' },
        { zone: 'p10', beforeRow: 2, label: 'P10 · desde el puesto 28 de 30' },
      ],
    );

    const written = fillText.mock.calls.map(call => call[0]);
    expect(written.slice(-5)).toEqual([
      'Alias 5',
      'P90 · hasta el puesto 10 de 30',
      '⋮',
      'P10 · desde el puesto 28 de 30',
      '28',
    ]);
  });
});

describe('PodiumStage clicks', () => {
  beforeEach(() => {
    stubCanvasContext();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('tells which step a part of the scene belongs to', () => {
    const stage = new PodiumStage();
    const [gold, silver] = stage.pickables;
    const deep = silver?.children[0]?.children[0] ?? null;

    expect(stage.tierOf(gold ?? null)).toBe('gold');
    expect(stage.tierOf(deep)).toBe('silver');
    expect(stage.tierOf(new THREE.Object3D())).toBeNull();
  });
});
