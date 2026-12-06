/**
 * World shapes drawn by the student worlds (archipelago, hexagonal map, 3D).
 * Moved here from the deleted legacy subject model (phase 5): the
 * worlds keep drawing these exact shapes, only the import path changed.
 * `from-nodes.ts` translates node-model sections into these types.
 */

import type { IconKey } from '../../data-access/roadmap/roadmap.models';

export type AttachmentType = 'document' | 'video' | 'link' | 'image' | 'exercise';

export type Biome =
  | 'meadow'
  | 'desert'
  | 'snow'
  | 'lava'
  | 'space'
  | 'japan'
  | 'zombie'
  | 'cemetery'
  | 'cyberpunk'
  | 'pirate';

/** Kind of challenge a tower stands for (a boss counts as practical). */
export type ChallengeKind = 'theoretical' | 'practical';

export interface Attachment {
  id: string;
  title: string;
  type: AttachmentType;
  description?: string;
  /**
   * Nodes this chest waits for (`Roadmap.connections` origins). Absent when it has no rule of its
   * own, so the world keeps revealing it with its tower.
   */
  prerequisites?: readonly string[];
}

export interface Module {
  id: string;
  title: string;
  description: string;
  order: number;
  attachments: Attachment[];
  estimatedDuration?: number;
  objectives?: string[];
  /** Icon of the challenge node this tower represents (HU-43, T-43.4) — chosen or type default. */
  iconKey: IconKey;
  /**
   * Kind of challenge the tower is; absent for the synthetic "unit content" tower of a section
   * without challenges. In the space biome a character guards every challenge.
   */
  challenge?: ChallengeKind;
  /**
   * Nodes this tower waits for (`Roadmap.connections` origins). Absent when it has no rule of its
   * own and keeps the linear reveal.
   */
  prerequisites?: readonly string[];
  /**
   * The node gives a life back (`livesPolicy === 'RECOVERY'`). The world rings it in red and its
   * icon is the heart: both are derived from the policy, never chosen by the teacher.
   */
  recovery?: boolean;
}

export interface Section {
  id: string;
  title: string;
  description: string;
  order: number;
  modules: Module[];
  color?: string;
  biome?: Biome; // absent = meadow
  /**
   * Unit of a zone (subsection, HU-58): a zone is a small island of its own, next to its unit's
   * island in the archipelago and reached through a portal. Absent on a unit.
   */
  parentId?: string;
  /** Name of that unit, for the zone's cards and its header. */
  parentTitle?: string;
  /** Zones of a unit, for its card; absent on a zone. */
  zoneCount?: number;
  /**
   * Portals of the island (HU-58): a unit's lead to its zones, in their order; a zone's one leads
   * back to its unit (`back`).
   */
  portals?: readonly { id: string; title: string; back?: boolean }[];
}

export interface Subject {
  id: string;
  name: string;
  description: string;
  sections: Section[];
  creationDate: string; // ISO string for direct JSON
  modificationDate: string;
}
