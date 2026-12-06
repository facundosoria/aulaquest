import { InjectionToken, Injector, inject } from '@angular/core';

import { WorldAudioPreferences } from '../../../../core/services/world-audio-preferences.service';
import type { PodiumAvatar } from './podium-scene/podium-avatar';
import type { PodiumSceneContent } from './podium-scene/scene';
import type { PodiumPresentationFrame } from './podium-scene/presentation';
import type { RankingPodiumStageStep } from './ranking-podium-3d.models';
import type { AvatarDanceId } from '../../../harbor/data-access/avatar-dances';
import { sanitizeAvatarDance } from '../../../harbor/data-access/avatar-dances';
import type { CelebrationLook } from '../../data-access/ranking.models';

export type PodiumDanceLoader = (id: AvatarDanceId) => Promise<import('three').AnimationClip>;
export const PODIUM_DANCE_LOADER = new InjectionToken<PodiumDanceLoader>('PODIUM_DANCE_LOADER', {
  providedIn: 'root',
  factory: () => async id =>
    (await import('../../../harbor/data-access/avatar-dance-loader')).loadAvatarDance(id),
});

/** What the stage needs of the scene: new steps, the camera controls, and a way to free it. */
export interface PodiumSceneHandle {
  /** Settles once everything the scene loads by itself is in; absent means it is ready now. */
  readonly ready?: Promise<void>;
  setSteps(steps: readonly RankingPodiumStageStep[]): void;
  /** One step of the arrows around the podium: -1 to the left, 1 to the right. */
  rotate(direction: -1 | 1): void;
  /** One step of the zoom buttons: -1 comes closer, 1 backs away. */
  zoomStep(direction: -1 | 1): void;
  resetCamera(): void;
  replayIntro(): void;
  startPresentation(): boolean;
  skipPresentation(): void;
  setPresentationListener(listener: ((frame: PodiumPresentationFrame | null) => void) | null): void;
  viewTable(): void;
  inspectCharacter(tier: RankingPodiumStageStep['tier'] | null): void;
  playStepDance(
    tier: RankingPodiumStageStep['tier'],
    clip: import('three').AnimationClip,
    repeat?: boolean,
  ): void;
  setDanceStateListener(listener: ((available: boolean, dancing: boolean) => void) | null): void;
  setTableViewListener(listener: ((active: boolean) => void) | null): void;
  /** Title, course, the list beside the podium and the words of the page. */
  setContent(content: PodiumSceneContent): void;
  /** A click on a step of the podium; null stops telling. */
  setStepClickListener(listener: ((tier: RankingPodiumStageStep['tier']) => void) | null): void;
  /** The avatar of a step; null takes it away and 'figure' shows the abstract figure. */
  setStepAvatar(tier: RankingPodiumStageStep['tier'], avatar: PodiumAvatar | 'figure' | null): void;
  dispose(): void;
}

export type PodiumSceneFactory = (
  host: HTMLElement,
  steps: readonly RankingPodiumStageStep[],
) => Promise<PodiumSceneHandle>;

/**
 * Loads the scene on demand: `three` and the scene code travel in their own chunk, fetched only
 * when a podium is on screen. It rejects when the browser cannot create a WebGL context. A token,
 * so the specs can give the stage a fake scene instead of a GPU.
 */
export const PODIUM_SCENE_FACTORY = new InjectionToken<PodiumSceneFactory>('PODIUM_SCENE_FACTORY', {
  providedIn: 'root',
  factory: () => {
    const preferences = inject(WorldAudioPreferences);
    return async (host, steps): Promise<PodiumSceneHandle> => {
      // No WebGL at all (old browsers, jsdom): do not even fetch the chunk.
      if (typeof WebGLRenderingContext === 'undefined') throw new Error('WebGL is not available');
      const { PodiumScene } = await import('./podium-scene/scene');
      return new PodiumScene(host, steps, (): number => preferences.music() / 100);
    };
  },
});

/** Who an avatar is asked for: the own one, the look the ranking published, or a stand-in. */
export interface PodiumAvatarRequest {
  celebrationDance?: AvatarDanceId;
  /** Look of somebody else's character on the podium, from the ranking; null for a stand-in. */
  celebrationAvatar?: CelebrationLook | null;
  own: boolean;
  tier: RankingPodiumStageStep['tier'];
  /** The name shown on the step (an alias for the others): it picks the stand-in character. */
  seed: string;
}

/**
 * Loads the avatar of a step, fitted to the height of the figure it replaces. For the student's
 * own step it is their character of "My character" (or a stand-in when they have none). For the
 * others it is the look the ranking publishes for the podium (catalog pieces and colors, no
 * identity, RF-RNK-03), over a stand-in picked from the alias that fills what it leaves out. It
 * goes through the avatar service of the harbor, which owns the assembly and its caches, and is
 * fetched on demand, apart from the scene. Null when no avatar could be built.
 */
export type PodiumAvatarLoader = (request: PodiumAvatarRequest) => Promise<PodiumAvatar | null>;

/** Classes the stand-ins are made of: the human ones, not the skeletons nor the mannequin. */
const STAND_IN_CLASSES = ['Knight', 'Barbarian', 'Mage', 'Ranger', 'Rogue'] as const;
const STAND_IN_HAIR = ['#2b1d16', '#7a4a2a', '#d9a066', '#f4e4c1', '#3b3b4f', '#c0392b'];

function hashOf(text: string): number {
  let hash = 2166136261;
  for (let i = 0; i < text.length; i++) hash = Math.imul(hash ^ text.charCodeAt(i), 16777619);
  return hash >>> 0;
}

/** A stand-in character for a seed: always the same one for the same alias, nobody's own. */
export function standInConfig(seed: string): Record<string, unknown> {
  const hash = hashOf(seed);
  const characterClass = STAND_IN_CLASSES[hash % STAND_IN_CLASSES.length];
  return {
    characterClass,
    headStyle: characterClass,
    topStyle: characterClass,
    pantsStyle: characterClass,
    shoesStyle: characterClass,
    hairColor: STAND_IN_HAIR[(hash >>> 4) % STAND_IN_HAIR.length],
    showCape: ((hash >>> 8) & 1) === 1,
    backItem: 'none',
    headItem: 'none',
    rightHandItem: 'none',
    leftHandItem: 'none',
    pet: 'none',
  };
}

export const PODIUM_AVATAR_LOADER = new InjectionToken<PodiumAvatarLoader>('PODIUM_AVATAR_LOADER', {
  providedIn: 'root',
  factory: () => {
    const injector = inject(Injector);
    return async ({ own, seed, tier, celebrationDance, celebrationAvatar }) => {
      const [
        { AvatarModularService },
        { AvatarAnimationsService },
        { sanitizeModularConfig },
        { fitPodiumAvatar },
        { OPERATOR_HEIGHT },
      ] = await Promise.all([
        import('../../../harbor/data-access/avatar-modular.service'),
        import('../../../harbor/data-access/avatar-animations.service'),
        import('../../../harbor/data-access/avatar-config'),
        import('./podium-scene/podium-avatar'),
        import('./podium-scene/operator'),
      ]);
      const avatars = injector.get(AvatarModularService);
      let config = null;
      if (own) {
        await avatars.load();
        config = avatars.read();
      }
      config ??= sanitizeModularConfig({ ...standInConfig(seed), ...(celebrationAvatar ?? {}) });
      // On the podium the character stands alone: no pet and nothing in the hands.
      const build = await avatars.buildAvatar({
        ...config,
        pet: 'none',
        rightHandItem: 'none',
        leftHandItem: 'none',
      });
      let clips: import('three').AnimationClip[] = [];
      try {
        clips = await injector.get(AvatarAnimationsService).loadClips();
      } catch {
        // The animations are optional: the avatar stays, in the pose the assembler leaves it.
      }
      const { loadAvatarDance } = await import('../../../harbor/data-access/avatar-dance-loader');
      const danceId = own ? config.danceId : celebrationDance;
      let dance = await (await import('./podium-scene/winner-animation')).loadPodiumAnimation(tier);
      if (danceId) {
        try {
          dance = await loadAvatarDance(sanitizeAvatarDance(danceId));
        } catch {
          /* Keep the default clip on asset failure. */
        }
      }
      return fitPodiumAvatar(build, clips, OPERATOR_HEIGHT, dance);
    };
  },
});
