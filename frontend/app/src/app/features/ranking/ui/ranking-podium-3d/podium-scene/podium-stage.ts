import * as THREE from 'three';

import type { RankingPodiumStageStep } from '../ranking-podium-3d.models';
import { buildOperator, type Operator } from './operator';
import { buildPedestal, type Pedestal } from './pedestal';
import { buildPlaque, type Plaque } from './plaque';

type Tier = RankingPodiumStageStep['tier'];

/** Words the stage writes in the world, in the language of the page. */
export interface PodiumStageTexts {
  xp: string;
  score: string;
  empty: string;
}

interface TierLayout {
  x: number;
  height: number;
  medalColor: number;
  /** Turn of the figure toward the middle, in radians. */
  turn: number;
  scale: number;
  /** Seconds, from the start of the entrance: the pedestal rises, then the figure appears. */
  rise: [number, number];
  appear: [number, number];
}

const LAYOUT: Record<Tier, TierLayout> = {
  gold: {
    x: 0,
    height: 1.65,
    medalColor: 0xf5c542,
    turn: 0,
    scale: 1.12,
    rise: [0.5, 1.0],
    appear: [1.0, 1.35],
  },
  silver: {
    x: -3.35,
    height: 1.4,
    medalColor: 0xc9d1dd,
    turn: 0.25,
    scale: 1,
    rise: [0.3, 0.8],
    appear: [0.8, 1.15],
  },
  bronze: {
    x: 3.35,
    height: 1.3,
    medalColor: 0xd98a4b,
    turn: -0.25,
    scale: 1,
    rise: [0.1, 0.6],
    appear: [0.6, 0.95],
  },
};

const TIERS: Tier[] = ['gold', 'silver', 'bronze'];

/** Where the pedestals stand along the stage, gold first. */
export const PEDESTAL_X = TIERS.map(tier => LAYOUT[tier].x);

const easeOutCubic = (t: number): number => 1 - Math.pow(1 - t, 3);
/** Overshoots a little before it settles: the figures pop onto their step. */
const easeOutBack = (t: number): number =>
  1 + 2.70158 * Math.pow(t - 1, 3) + 1.70158 * Math.pow(t - 1, 2);
const progress = (t: number, [from, to]: [number, number]): number =>
  Math.min(1, Math.max(0, (t - from) / (to - from)));

interface Step {
  layout: TierLayout;
  group: THREE.Group;
  pedestal: Pedestal;
  operator: Operator;
  /** The place, who holds it and what they have, on the front of the pedestal. */
  plaque: Plaque;
  occupied: boolean;
}

/**
 * The three pedestals and the figures that stand on them. It is only a drawing of the steps the
 * page gives it: who holds each place, the number of the place and whether the step is the
 * student's. It has no clock of its own: whoever drives it passes the time to `pose`.
 */
export class PodiumStage {
  readonly group = new THREE.Group();

  private readonly steps = new Map<Tier, Step>();
  /** The avatar standing on each step, and the steps that fall back to the abstract figure. */
  private readonly avatars = new Map<Tier, THREE.Object3D>();
  private readonly fallbacks = new Set<Tier>();
  private texts: PodiumStageTexts = { xp: 'XP', score: '', empty: '' };
  private lastSteps: readonly RankingPodiumStageStep[] = [];

  constructor() {
    for (const tier of TIERS) {
      const layout = LAYOUT[tier];
      const group = new THREE.Group();
      group.position.set(layout.x, 0, tier === 'gold' ? 0.85 : -0.25);
      const pedestal = buildPedestal(layout.height, layout.medalColor);
      const operator = buildOperator(layout.medalColor);
      operator.group.position.y = pedestal.top;
      operator.group.rotation.y = layout.turn;
      operator.group.visible = false;
      const plaque = buildPlaque(layout.medalColor);
      plaque.group.position.set(0, layout.height * 0.51, pedestal.front + 0.03);
      group.add(pedestal.group, operator.group, plaque.group);
      this.group.add(group);
      this.steps.set(tier, { layout, group, pedestal, operator, plaque, occupied: false });
    }
  }

  /** Draws the steps the page gives: figure and number only where somebody holds the place. */
  update(steps: readonly RankingPodiumStageStep[]): void {
    this.lastSteps = steps;
    for (const tier of TIERS) {
      const own = this.steps.get(tier);
      if (!own) continue;
      const data = steps.find(step => step.tier === tier);
      own.occupied = !!data?.label;
      own.pedestal.setOccupied(own.occupied);
      own.plaque.setContent(
        data?.label
          ? {
              position: data.position ?? null,
              label: data.label,
              labelBlurred: data.labelBlurred,
              value:
                data.value === null
                  ? ''
                  : `${data.value} ${data.metric === 'score' ? this.texts.score : this.texts.xp}`,
              isMe: data.isMe,
            }
          : null,
        this.texts.empty,
      );
    }
    this.placeFigures();
  }

  /** Words to write (units, empty step); redraws the names with them. */
  setTexts(texts: PodiumStageTexts): void {
    this.texts = texts;
    this.update(this.lastSteps);
  }

  /** The step an object of the scene belongs to (a pedestal, its figure), for a click. */
  tierOf(object: THREE.Object3D | null): Tier | null {
    for (let node = object; node; node = node.parent) {
      for (const [tier, step] of this.steps) if (step.group === node) return tier;
    }
    return null;
  }

  /** What a click can land on: the three steps. */
  get pickables(): THREE.Object3D[] {
    return [...this.steps.values()].map(step => step.group);
  }

  /**
   * Stands an avatar on a step: the student's own one on theirs, a stand-in character on the
   * others. `null` takes it away; `'figure'` shows the abstract figure instead, when no avatar
   * could be built. The stage only parents the avatar and never disposes it.
   */
  attachAvatar(tier: Tier, avatar: THREE.Object3D | 'figure' | null): void {
    this.avatars.get(tier)?.removeFromParent();
    this.avatars.delete(tier);
    this.fallbacks.delete(tier);
    if (avatar === 'figure') this.fallbacks.add(tier);
    else if (avatar) {
      this.avatars.set(tier, avatar);
      this.steps.get(tier)?.operator.mount.add(avatar);
    }
    this.placeFigures();
  }

  private placeFigures(): void {
    for (const [tier, step] of this.steps) {
      step.operator.figure.visible = !this.avatars.has(tier) && this.fallbacks.has(tier);
    }
  }

  /**
   * Puts everything where it is `seconds` after the entrance started (Infinity: the final
   * pose). `clock`, in seconds, only moves the idle sway of the figures, off when `sway` is false.
   */
  pose(seconds: number, clock: number, sway: boolean): void {
    TIERS.forEach((tier, index) => {
      const step = this.steps.get(tier);
      if (!step) return;
      const { layout, pedestal, operator } = step;
      const rise = easeOutCubic(progress(seconds, layout.rise));
      step.group.visible = seconds >= layout.rise[0];
      step.group.position.y = -(layout.height + 0.25) * (1 - rise);

      const appear = easeOutBack(progress(seconds, layout.appear));
      operator.group.visible = step.occupied && seconds >= layout.appear[0];
      const scale = layout.scale * (0.001 + 0.999 * appear);
      operator.group.scale.setScalar(scale);
      pedestal.pulse(sway ? clock : 0);
      if (sway && appear >= 1) {
        const phase = clock * 1.4 + index;
        operator.group.scale.y = scale * (1 + Math.sin(phase) * 0.004);
        operator.armLeft.rotation.z = -0.12 - Math.sin(phase) * 0.02;
        operator.armRight.rotation.z = 0.12 + Math.sin(phase) * 0.02;
      }
    });
  }
}
