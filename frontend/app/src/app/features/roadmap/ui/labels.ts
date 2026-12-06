import type { I18nPort } from '../../../core/i18n';
import type { BadgeOrigin } from '../data-access/badges/badges.models';
import type {
  IconKey,
  LivesPolicy,
  NodeBlockReason,
  NodeType,
} from '../data-access/roadmap/roadmap.models';
import type { AttachmentType } from '../domain/world-gen/world-types';
import type { Biome } from '../data-access/roadmap/biomes';
import type { GenericIconName } from '@2026-p4-fe/ui';

/** Never a decorative name (trophy, medal…): GenericIcon hides those in the sober appearance. */
export const NODE_TYPE_LIST_ICON: Record<NodeType, GenericIconName> = {
  theory: 'book',
  'theoretical-challenge': 'quiz',
  'practical-challenge': 'swords',
  boss: 'survey',
  milestone: 'star',
};

/** Biome of a section (3D world setting), as the teacher sees it in the list editor; the label is a dictionary key. */
export const BIOME_LABEL: Record<Biome, { icon: string; label: string }> = {
  Desert: { icon: '🏜️', label: 'roadmapLabels.biome.Desert' },
  Forest: { icon: '🌲', label: 'roadmapLabels.biome.Forest' },
  Sandstone: { icon: '🏰', label: 'roadmapLabels.biome.Sandstone' },
  Snow: { icon: '❄️', label: 'roadmapLabels.biome.Snow' },
  Nether: { icon: '🌋', label: 'roadmapLabels.biome.Nether' },
  Space: { icon: '🚀', label: 'roadmapLabels.biome.Space' },
  Japan: { icon: '⛩️', label: 'roadmapLabels.biome.Japan' },
  Zombie: { icon: '🧟', label: 'roadmapLabels.biome.Zombie' },
  Cyberpunk: { icon: '🌃', label: 'roadmapLabels.biome.Cyberpunk' },
  Cemetery: { icon: '🪦', label: 'roadmapLabels.biome.Cemetery' },
  pirate: { icon: '🏴‍☠️', label: 'roadmapLabels.biome.pirate' },
};

/**
 * Biomes a teacher can choose: the ones that have a world of their own. Sandstone only exists in
 * the mock data and the backend has no value for it, so it would be saved as meadow; it stays in
 * {@link BIOME_LABEL} to name a stored value, but it is not offered.
 */
export const SELECTABLE_BIOMES: readonly Biome[] = (Object.keys(BIOME_LABEL) as Biome[]).filter(
  biome => biome !== 'Sandstone',
);

export const DIFFICULTY_LABEL: Record<string, string> = {
  easy: 'roadmapLabels.difficulty.easy',
  medium: 'roadmapLabels.difficulty.medium',
  hard: 'roadmapLabels.difficulty.hard',
  BASIC: 'roadmapLabels.difficulty.easy',
  MEDIUM: 'roadmapLabels.difficulty.medium',
  ADVANCED: 'roadmapLabels.difficulty.hard',
};

export const ATTACHMENT_TYPE_LABEL: Record<AttachmentType, string> = {
  document: 'document',
  video: 'video',
  link: 'link',
  image: 'image',
  exercise: 'exercise',
};

export const BADGE_ORIGIN_LABEL: Record<BadgeOrigin, string> = {
  SYSTEM: 'SYSTEM',
  TEACHER: 'TEACHER',
};

export const ENTITY_KIND_LABEL: Record<string, string> = {
  course: 'roadmapLabels.entityKind.course',
  subject: 'roadmapLabels.entityKind.subject',
  section: 'roadmapLabels.entityKind.section',
  module: 'roadmapLabels.entityKind.module',
  attachment: 'roadmapLabels.entityKind.attachment',
  node: 'roadmapLabels.entityKind.node',
};

export const NODE_TYPE_LABEL: Record<NodeType, string> = {
  theory: 'roadmapLabels.nodeType.theory',
  'theoretical-challenge': 'roadmapLabels.nodeType.theoretical-challenge',
  'practical-challenge': 'roadmapLabels.nodeType.practical-challenge',
  boss: 'roadmapLabels.nodeType.boss',
  milestone: 'roadmapLabels.nodeType.milestone',
};

/** Lives policy of a challenge node (T-41.3), as the teacher sees it in the node editor. */
export const LIVES_POLICY_LABEL: Record<LivesPolicy, string> = {
  STANDARD: 'roadmapLabels.livesPolicy.STANDARD',
  RECOVERY: 'roadmapLabels.livesPolicy.RECOVERY',
  LLM: 'roadmapLabels.livesPolicy.LLM',
};

/** Icon of a challenge node (HU-43, T-43.3), as the teacher sees it in the icon picker. */
export const ICON_KEY_LABEL: Record<IconKey, string> = {
  generic_star: 'roadmapLabels.iconKey.generic_star',
  generic_gem: 'roadmapLabels.iconKey.generic_gem',
  generic_sword: 'roadmapLabels.iconKey.generic_sword',
  generic_book: 'roadmapLabels.iconKey.generic_book',
  generic_lightning: 'roadmapLabels.iconKey.generic_lightning',
  generic_medal: 'roadmapLabels.iconKey.generic_medal',
  generic_key: 'roadmapLabels.iconKey.generic_key',
  generic_skull: 'roadmapLabels.iconKey.generic_skull',
};

/** Why a locked node cannot be entered, as the student reads it (HU-14); dictionary keys, the copy lives in the dictionaries. */
export const NODE_BLOCK_REASON_LABEL: Record<NodeBlockReason, string> = {
  prerequisite_pending: 'roadmapLabels.blockReason.prerequisite_pending',
  unit_prerequisite_pending: 'roadmapLabels.blockReason.unit_prerequisite_pending',
  content_not_read: 'roadmapLabels.blockReason.content_not_read',
  no_lives: 'roadmapLabels.blockReason.no_lives',
  lives_available: 'roadmapLabels.blockReason.lives_available',
  node_unavailable: 'roadmapLabels.blockReason.node_unavailable',
  course_archived: 'roadmapLabels.blockReason.course_archived',
  not_enrolled: 'roadmapLabels.blockReason.not_enrolled',
  origin_unavailable: 'roadmapLabels.blockReason.origin_unavailable',
  challenge_unavailable: 'roadmapLabels.blockReason.challenge_unavailable',
  challenge_not_published: 'roadmapLabels.blockReason.challenge_not_published',
  date_restricted: 'roadmapLabels.blockReason.date_restricted',
  exam_date_restricted: 'roadmapLabels.blockReason.exam_date_restricted',
  group_restricted: 'roadmapLabels.blockReason.group_restricted',
  unknown: 'roadmapLabels.blockReason.unknown',
};

/**
 * Name of a material type Courses reports today (T-42.3). The type is an opaque text (it can be
 * any other), so an unknown one gets a neutral name instead of the raw identifier.
 * @param i18n translation port
 * @param type the type Courses sent
 * @returns its name in the active language, or a neutral one when the type is unknown
 */
export function materialTypeLabel(i18n: I18nPort, type: string): string {
  if (type === 'VIDEO_EXTERNAL') return i18n.t('roadmapLabels.material.video');
  const key = `roadmapLabels.material.${type}`;
  return i18n.t(i18n.has(key) ? key : 'roadmapLabels.material.other');
}
