import { AnimationLoader, type AnimationClip } from 'three';

import { AVATAR_DANCES, AVATAR_ANIMATION_REVISION, type AvatarDanceId } from './avatar-dances';

const pending = new Map<AvatarDanceId, Promise<AnimationClip>>();

/** Animation-only baked clips; no FBX models or Three.js work until a celebration is requested. */
export function loadAvatarDance(id: AvatarDanceId): Promise<AnimationClip> {
  const cached = pending.get(id);
  if (cached) return cached;
  const dance = AVATAR_DANCES.find(item => item.id === id);
  if (!dance) return Promise.reject(new Error('Unknown avatar dance'));
  const result = new AnimationLoader()
    .loadAsync(`assets/ranking/animations/${dance.asset}.json?v=${AVATAR_ANIMATION_REVISION}`)
    .then(clips => {
      if (!clips[0]) throw new Error('Empty avatar dance');
      // Single-frame FBX poses need time to blend in, remain visible and blend out.
      if (clips[0].duration < 0.1) clips[0].duration = 3;
      return clips[0];
    })
    .catch((error: unknown) => {
      pending.delete(id);
      throw error;
    });
  pending.set(id, result);
  return result;
}
