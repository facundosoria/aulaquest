import { AnimationLoader, type AnimationClip } from 'three';
import { AVATAR_ANIMATION_REVISION } from '../../../../harbor/data-access/avatar-dances';
import type { RankingPodiumStageStep } from '../ranking-podium-3d.models';

const pending = new Map<string, Promise<AnimationClip | null>>();
const assets = {
  gold: 'winner-samba',
  silver: 'silver-thriller',
  bronze: 'winner-breakdance',
} as const;

/** Each occupied step loads only its own baked dance. */
export function loadPodiumAnimation(
  tier: RankingPodiumStageStep['tier'],
): Promise<AnimationClip | null> {
  const cached = pending.get(tier);
  if (cached) return cached;
  const result = new AnimationLoader()
    .loadAsync(`assets/ranking/animations/${assets[tier]}.json?v=${AVATAR_ANIMATION_REVISION}`)
    .then(clips => clips[0] ?? null)
    .catch(() => {
      pending.delete(tier);
      return null;
    });
  pending.set(tier, result);
  return result;
}
