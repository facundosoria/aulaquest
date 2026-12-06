import { AVATAR_DANCES, type AvatarDanceId } from './avatar-dances';

/** Objects a dance puts in the character's hands while it plays; never saved as equipment. */
export type DancePropKind = 'guitar' | 'ball' | 'maracas' | 'flag' | 'fishing-rod';

/** The dances that carry an object, matched by what the dance is about. The rest dance empty. */
export const AVATAR_DANCE_PROPS: Partial<Record<AvatarDanceId, DancePropKind>> = {
  guitar: 'guitar',
  'goalkeeper-kick': 'ball',
  samba: 'maracas',
  salsa: 'maracas',
  // Belgrano created the flag: the pirate keeps it up while the patch goes on the other side.
  'belgrano-pirata': 'flag',
  fishing: 'fishing-rod',
};

export function dancePropFor(id: AvatarDanceId): DancePropKind | null {
  return AVATAR_DANCE_PROPS[id] ?? null;
}

/** The baked clips are named after their asset (`emote-guitar`), not after the dance id. */
export function dancePropForClip(clipName: string): DancePropKind | null {
  const dance = AVATAR_DANCES.find(item => item.asset === clipName);
  return dance ? dancePropFor(dance.id) : null;
}
