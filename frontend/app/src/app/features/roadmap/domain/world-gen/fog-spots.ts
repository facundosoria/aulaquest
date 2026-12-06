import type { WorldLayout } from './world-gen';

/** Anything the world draws with a fog of its own: a section attachment or a placed marker. */
export interface FogNodeOwner {
  /** Id of the node (world attachment). */
  readonly id?: string;
  /** Id of the node on a placed marker, where the world attachment's `id` becomes this one. */
  readonly attachmentId?: string;
  readonly prerequisites?: readonly string[];
}

/**
 * Each chest follows its own node, even without prerequisites. Grouping it with a blocked tower
 * must not hide the content needed to unlock that tower.
 */
export function fogNodeOf(attachment: FogNodeOwner, towerId: string): string {
  const ownId = attachment.id ?? attachment.attachmentId;
  return ownId ?? towerId;
}

/** A node under the fog, where the engine draws its puffs. */
export interface FogAnchor {
  /** Node the fog follows (a challenge id, or an attachment id with its own rule). */
  readonly nodeId: string;
  /** Challenge or content attachment drawn at this spot (`moduleId` or `attachmentId`). */
  readonly placementId: string;
  readonly q: number;
  readonly r: number;
  readonly ox: number;
  readonly oz: number;
  /** Larger over a blocked challenge, smaller over a content attachment. */
  readonly dense: boolean;
}

/**
 * Nodes the fog covers, without walling the road: every stretch stays visible and walkable, and the
 * fog only marks blocked challenges and content attachments. An attachment with its own rule is
 * evaluated by its own node id, so it can be revealed independently of its challenge.
 */
export function fogAnchorsOf(
  layout: Pick<WorldLayout, 'modules' | 'attachments'>,
  isOpen: (nodeId: string) => boolean,
): FogAnchor[] {
  const anchors: FogAnchor[] = [];
  for (const module of layout.modules) {
    // Start, market, flag and the unit-content stretch are never fogged.
    if (module.moduleId.startsWith('__') || isOpen(module.moduleId)) continue;
    anchors.push({
      nodeId: module.moduleId,
      placementId: module.moduleId,
      q: module.q,
      r: module.r,
      ox: module.ox,
      oz: module.oz,
      dense: true,
    });
  }
  for (const attachment of layout.attachments) {
    const nodeId = fogNodeOf(attachment, attachment.moduleId);
    if (isOpen(nodeId)) continue;
    anchors.push({
      nodeId,
      placementId: attachment.attachmentId,
      q: attachment.q,
      r: attachment.r,
      ox: attachment.ox,
      oz: attachment.oz,
      dense: false,
    });
  }
  return anchors;
}

/** One puff of the fog over a spot: where it sits, how big it is and how it drifts. */
export interface FogPuff {
  readonly bx: number;
  readonly by: number;
  readonly bz: number;
  readonly scale: number;
  readonly opacity: number;
  readonly phase: number;
  readonly rotSpeed: number;
}

/** How the fog is drawn over one spot: dense over a blocked tower or island, light over a chest. */
export interface FogSpot {
  /** World position of the spot the puffs gather around. */
  readonly x: number;
  readonly z: number;
  readonly dense: boolean;
  /** Puffs drawn over it. */
  readonly count: number;
  /** Added to the ring angle, so two neighbouring spots never line up. */
  readonly seed: number;
  /** Added to the drift phase; the seed when omitted. */
  readonly phaseSeed?: number;
  /** Radius of the ring, in the map's own world units. */
  readonly spread: number;
  /** Height of the lowest puff and how much each following one rises. */
  readonly baseY: number;
  readonly heightStep: number;
  /** Size of the first puff and how much each following one grows. */
  readonly scale: number;
  readonly scaleStep: number;
}

/**
 * Puffs of the fog over one spot, in world units. The hex world places them over every blocked node
 * and the archipelago over every locked island with the same recipe, so a blocked node and a locked
 * island read as the same thing: the fog is the world's, never a veil drawn on top of the page.
 */
export function fogPuffsOf(spot: FogSpot): FogPuff[] {
  const puffs: FogPuff[] = [];
  for (let puff = 0; puff < spot.count; puff++) {
    const angle = (puff / spot.count) * Math.PI * 2 + spot.seed;
    const radius = spot.spread * (0.3 + ((puff * 7) % 5) / 8);
    puffs.push({
      bx: spot.x + Math.cos(angle) * radius,
      bz: spot.z + Math.sin(angle) * radius,
      by: spot.baseY + (puff % 3) * spot.heightStep,
      scale: spot.scale + (puff % 3) * spot.scaleStep,
      opacity: spot.dense ? 0.62 : 0.32,
      phase: puff * 0.85 + (spot.phaseSeed ?? spot.seed),
      rotSpeed: (0.015 + (puff % 4) * 0.01) * (puff % 2 === 0 ? 1 : -1),
    });
  }
  return puffs;
}
