/** Emotes available to every student. Dance identifiers stay stable for saved avatars. */
export const AVATAR_DANCES = [
  {
    id: 'belgrano-pirata',
    nameKey: 'courses.harbor.dances.belgranoPirata',
    asset: 'emote-belgrano-pirata',
  },
  { id: 'six-seven', nameKey: 'courses.harbor.dances.sixSeven', asset: 'emote-six-seven' },
  { id: 'samba', nameKey: 'courses.harbor.dances.samba', asset: 'winner-samba' },
  { id: 'thriller', nameKey: 'courses.harbor.dances.thriller', asset: 'silver-thriller' },
  { id: 'breakdance', nameKey: 'courses.harbor.dances.breakdance', asset: 'winner-breakdance' },
  { id: 'thriller-3', nameKey: 'courses.harbor.dances.thriller3', asset: 'emote-thriller-3' },
  { id: 'thriller-4', nameKey: 'courses.harbor.dances.thriller4', asset: 'emote-thriller-4' },
  { id: 'salsa', nameKey: 'courses.harbor.dances.salsa', asset: 'emote-salsa' },
  { id: 'swing', nameKey: 'courses.harbor.dances.swing', asset: 'emote-swing' },
  { id: 'headspin', nameKey: 'courses.harbor.dances.headspin', asset: 'emote-headspin' },
  {
    id: 'breakdance-ending',
    nameKey: 'courses.harbor.dances.breakdanceEnding',
    asset: 'emote-breakdance-ending',
  },
  {
    id: 'chapa-giratoria',
    nameKey: 'courses.harbor.dances.chapaGiratoria',
    asset: 'emote-chapa-giratoria',
  },
  { id: 'taunt', nameKey: 'courses.harbor.dances.taunt', asset: 'emote-taunt' },
  { id: 'pain-gesture', nameKey: 'courses.harbor.dances.painGesture', asset: 'emote-pain-gesture' },
  { id: 'guitar', nameKey: 'courses.harbor.dances.guitar', asset: 'emote-guitar' },
  { id: 'strut', nameKey: 'courses.harbor.dances.strut', asset: 'emote-strut' },
  { id: 'fishing', nameKey: 'courses.harbor.dances.fishing', asset: 'emote-fishing' },
  { id: 'shooting', nameKey: 'courses.harbor.dances.shooting', asset: 'emote-shooting' },
  {
    id: 'goalkeeper-kick',
    nameKey: 'courses.harbor.dances.goalkeeperKick',
    asset: 'emote-goalkeeper-kick',
  },
  {
    id: 'soccer-header',
    nameKey: 'courses.harbor.dances.soccerHeader',
    asset: 'emote-soccer-header',
  },
  {
    id: 'hit-backwards',
    nameKey: 'courses.harbor.dances.hitBackwards',
    asset: 'emote-hit-backwards',
  },
  { id: 'flip-kick', nameKey: 'courses.harbor.dances.flipKick', asset: 'emote-flip-kick' },
] as const;

export type AvatarDanceId = (typeof AVATAR_DANCES)[number]['id'];
/** Hidden in the selector. Saved avatars with these IDs use the default dance. */
const RETIRED_DANCES: readonly AvatarDanceId[] = [
  'six-seven',
  'belgrano-pirata',
  'samba',
  'salsa',
  'guitar',
  'fishing',
  'goalkeeper-kick',
  'soccer-header',
  'shooting',
];
export const SELECTABLE_AVATAR_DANCES = AVATAR_DANCES.filter(
  dance => !RETIRED_DANCES.includes(dance.id),
);
export function isSelectableAvatarDanceId(value: unknown): value is AvatarDanceId {
  return SELECTABLE_AVATAR_DANCES.some(dance => dance.id === value);
}
/** Invalidates cached clips after changing the offline retargeting/contact correction. */
export const AVATAR_ANIMATION_REVISION = 'contact-3';
export const DEFAULT_AVATAR_DANCE: AvatarDanceId = 'thriller';

export function isAvatarDanceId(value: unknown): value is AvatarDanceId {
  return AVATAR_DANCES.some(dance => dance.id === value);
}

export function sanitizeAvatarDance(value: unknown): AvatarDanceId {
  return isSelectableAvatarDanceId(value) ? value : DEFAULT_AVATAR_DANCE;
}
