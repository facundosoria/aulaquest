/**
 * One step of the podium as the 3D stage receives it. The page builds it from its own podium, so
 * the stage never ranks anyone: `label` is already the name the role may see (an alias for
 * anonymous rows, RF-RNK-03) and nothing here identifies somebody else.
 */
import type { AvatarDanceId } from '../../../harbor/data-access/avatar-dances';
import type { CelebrationLook } from '../../data-access/ranking.models';

export interface RankingPodiumStageStep {
  /** Nearby standings use their official row numbers and skip the ceremony. */
  variant?: 'podium' | 'nearby';
  /** Public aggregates already permitted in the ranking; no private badge records are fetched. */
  badges?: number;
  level?: number | null;
  celebrationDance?: AvatarDanceId;
  /** Look of the student's own character; null shows a stand-in made from the label. */
  celebrationAvatar?: CelebrationLook | null;
  /** Stable seed for an anonymous stand-in, distinct from its displayed label. */
  avatarSeed?: string;
  tier: 'gold' | 'silver' | 'bronze';
  /** Dictionary key of the medal name. */
  medalKey: string;
  /** Real place the step holds; null while nobody reached it. */
  position: number | null;
  /** Who holds the step; null while it is empty. */
  label: string | null;
  labelBlurred?: boolean;
  isMe: boolean;
  /** Rows that share the place with the one shown. */
  others: number;
  /** XP or grade, by the order the ranking is shown with; null while the step is empty. */
  value: number | null;
  metric: 'xp' | 'score';
}

/** A row of the ranking list that stands beside the podium (the places after it). */
export interface RankingPodiumListRow {
  /** Omitted rows can have an ordering hint without a known displayed position. */
  omitPosition?: boolean;
  /** The number shown in the 2D table. */
  position: number;
  /** Official rank for a row with the shared-place mark. */
  sharedPosition?: number | null;
  /** A position outside the compact student's visible neighborhood; no private fields are sent. */
  hidden?: boolean;
  /** Peer columns omitted by Roadmap and represented as blurred marks on the board. */
  blurredFields?: readonly ('NAME' | 'LEVEL' | 'XP' | 'BADGES' | 'PERCENTILE' | 'STATE')[];
  /** The name the role may see: an alias for anonymous rows (RF-RNK-03). */
  label: string;
  value: number | null;
  metric: 'xp' | 'score';
  isMe: boolean;
  /** Where the row stands for the course: promotion, regular or at risk (RF-RNK-04). */
  standing: 'promo' | 'regular' | 'risk';
  /** Places between this row and the one before are not shown. */
  gapBefore: boolean;
  /** Node of the map where the student stands; null when the level is not available. */
  level: number | null;
  badges: number | null;
  /** Share of the mandatory challenges passed, 0 to 100. */
  mandatoryPct: number | null;
  /** Percentile of the student in the course (RF-RNK-02); null while the zones are off (RF-RNK-09). */
  percentile: number | null;
}

export interface RankingPodiumCutoff {
  zone: 'p90' | 'p10';
  label: string;
  /** Index before which the caption is drawn. The row count places it after the last row. */
  beforeRow: number;
}

/** Rows the list beside the podium shows at most, the own row aside. */
export const PODIUM_LIST_ROWS = 10;
