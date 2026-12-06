import type {
  Attachment,
  AttachmentType,
  Biome as WorldBiome,
  Module,
  Section as WorldSection,
} from './world-types';
import type { Biome } from '../../data-access/roadmap/biomes';
import { isHiddenFromStudent } from '../node-visibility';
import {
  defaultIconKeyOf,
  isBoundaryNode,
  isEditableActivity,
  type Activity,
  type Connection,
  type EditableActivity,
  type IconKey,
  type NodeType,
  type Section,
  zonesOf,
} from '../../data-access/roadmap/roadmap.models';

/**
 * A zone (subsection) as a small island of its own (HU-58): its own towers and chests, with the
 * biome of its unit (a zone has none of its own, S4), the path of sections that hold it, a portal
 * to each of its own zones and one back to the section it hangs from, the way the student came in.
 * @param zone the zone
 * @param ancestors sections that hold it, from the unit down to its parent
 */
export function worldZoneOf(
  zone: Section,
  ancestors: readonly Section[],
  input: WorldSectionInput = {},
): WorldSection {
  const unit = ancestors[0];
  const parent = ancestors[ancestors.length - 1];
  return {
    ...worldSectionOf({ ...zone, biome: zone.biome ?? unit.biome }, input),
    parentId: parent.id,
    parentTitle: ancestors.map(section => section.name).join(' › '),
    portals: [
      { id: parent.id, title: parent.name, back: true },
      ...zonePortalsOf(zone, input.hideUnavailable),
    ],
  };
}

/**
 * Whether the section is hidden from the student (mirror of Courses). The student's roadmap
 * already comes without them; this keeps the world from drawing one if a stale copy slips in.
 */
export function isSectionHidden(section: Section): boolean {
  return section.visible === false;
}

/** Zones of a section the world draws: for the student, without the hidden ones. */
function drawnZonesOf(section: Section, hideUnavailable = false): Section[] {
  const zones = zonesOf(section);
  return hideUnavailable ? zones.filter(zone => !isSectionHidden(zone)) : zones;
}

/**
 * Portals of a section's island to its own zones (HU-58), in their order. With `hideUnavailable`
 * (the student), a hidden zone gets no portal.
 */
export function zonePortalsOf(
  section: Section,
  hideUnavailable = false,
): { id: string; title: string }[] {
  return drawnZonesOf(section, hideUnavailable).map(zone => ({ id: zone.id, title: zone.name }));
}

/** The island's portals without those leading to a hidden zone of `zone`; the way back stays. */
function withoutHiddenZonePortals(island: WorldSection, zone: Section): WorldSection['portals'] {
  const hidden = new Set(
    zonesOf(zone)
      .filter(isSectionHidden)
      .map(inner => inner.id),
  );
  return island.portals?.filter(portal => portal.back === true || !hidden.has(portal.id));
}

/**
 * Every island of the archipelago (HU-58): one per unit, with how many zones it has, and then one
 * small island per zone of a unit, next to its unit's. Deeper zones are reached only through the
 * portals of the zone that holds them, so the sea does not fill up with islets. With
 * `hideUnavailable` (the student), hidden units and zones get no island.
 */
export function archipelagoSectionsOf(
  sections: readonly Section[],
  input: Pick<WorldSectionInput, 'hideUnavailable'> = {},
): WorldSection[] {
  const hide = input.hideUnavailable ?? false;
  const shown = hide ? sections.filter(unit => !isSectionHidden(unit)) : sections;
  const units = shown.map(unit => {
    const zoneCount = drawnZonesOf(unit, hide).length;
    return { ...worldSectionOf(unit), ...(zoneCount > 0 ? { zoneCount } : {}) };
  });
  const zones = shown.flatMap(unit =>
    drawnZonesOf(unit, hide).map(zone => {
      const island = worldZoneOf(zone, [unit]);
      // Only the portals follow `hide` here: the archipelago draws every node, as before.
      return hide ? { ...island, portals: withoutHiddenZonePortals(island, zone) } : island;
    }),
  );
  return [...units, ...zones];
}

// Phase 4b of the move to nodes: the student worlds (archipelago and hexagonal world) keep their
// game and their generator, and only this translates a section of nodes into the towers and chests
// they draw. The world types live in `world-types.ts` next to it.

/** Node types that are a tower (a challenge to beat); the rest are chests (material to read). */
const TOWER_TYPES: ReadonlySet<NodeType> = new Set([
  'theoretical-challenge',
  'practical-challenge',
  'boss',
]);

/**
 * Nodes of a unit the student's world draws: the editable activities only. A start/end boundary
 * (HU-64) is system bookkeeping for the map, not content of the unit, so it is neither a chest nor
 * a tower; `milestone` is also left out because the backend's `/read` only accepts CONTENT nodes.
 */
function drawnNodesOf(section: Section, hideUnavailable = false): EditableActivity[] {
  return section.activities
    .filter(isEditableActivity)
    .filter(node => node.type !== 'milestone')
    .filter(node => !hideUnavailable || !isHiddenFromStudent(node));
}

/**
 * Prerequisite edges the student's world may use: those that touch no boundary node. The backend
 * wires a unit's START to its first node, and an edge to a node the student can never complete
 * would fog the very first node forever; the boundary is system bookkeeping, not a prerequisite.
 * The same goes for a node the student does not see (`hideUnavailable`): one that is switched off or
 * whose challenge was archived can never be completed, so it must not fog the next one either.
 */
export function drawableConnections(
  sections: readonly Section[],
  connections: readonly Connection[],
  hideUnavailable = false,
): Connection[] {
  const skippedIds = new Set(
    sections.flatMap(section =>
      section.activities
        .filter(node => isBoundaryNode(node) || (hideUnavailable && isHiddenFromStudent(node)))
        .map(({ id }) => id),
    ),
  );
  return connections.filter(
    edge => !skippedIds.has(edge.nodeOriginId) && !skippedIds.has(edge.nodeDestinationId),
  );
}

/** Roadmap biome (3D asset folder) to the palette of the worlds; the rest look like meadow. */
export function worldBiomeOf(biome: Biome | undefined): WorldBiome {
  if (biome === 'Desert') return 'desert';
  if (biome === 'Snow') return 'snow';
  if (biome === 'Nether') return 'lava';
  if (biome === 'Space') return 'space';
  if (biome === 'Japan') return 'japan';
  if (biome === 'Zombie') return 'zombie';
  if (biome === 'Cyberpunk') return 'cyberpunk';
  if (biome === 'Cemetery') return 'cemetery';
  if (biome === 'pirate') return 'pirate';
  return 'meadow';
}

/**
 * Prefix of the id of the stretch that holds the chests of a unit without challenges. It starts
 * with `__` like the start and end stretches: the engine keeps those always open and never treats
 * them as towers, and the generator draws their road and chests but no tower.
 */
export const CONTENT_STRETCH_PREFIX = '__content_';

/** Whether a module is the tower-less stretch of a unit without challenges. */
export function isContentStretch(moduleId: string): boolean {
  return moduleId.startsWith(CONTENT_STRETCH_PREFIX);
}

/** Prerequisite edges the world uses to order the unit and to carry each node's own rule. */
export interface WorldSectionInput {
  /** Prerequisite edges of the roadmap (`Roadmap.connections`). */
  readonly connections?: readonly Connection[];
  /** The viewer is a student: nodes switched off or with an archived challenge are not drawn. */
  readonly hideUnavailable?: boolean;
}

/**
 * A section of nodes as the world draws it: every challenge is a tower, and the chests are grouped
 * with the tower their own rule leads to (see `topologicalOrderOf`), not just with the contents
 * that happen to sit before them in the section's order. A section without challenges gets a single
 * stretch with its chests and no tower. Towers and chests keep the node ids, so the student's
 * progress is saved per node. `milestone` nodes (the section's non-evaluated opening marker, e.g.
 * "Fundamentos") get no chest at all: they have no material to read and the backend's `/read` only
 * accepts CONTENT nodes — a chest for one would 409 as soon as the student tried to "read" it.
 *
 * When the roadmap's connections are known, towers are topologically ordered inside the unit: a
 * tower comes after the nodes it needs, so a later available node is never left behind a blocked
 * one. External-unit prerequisites do not impose internal order; a graph with no internal edges or
 * with a cycle falls back to the section's order, which is what the world has always drawn.
 */
export function worldSectionOf(section: Section, input: WorldSectionInput = {}): WorldSection {
  const nodes = drawnNodesOf(section, input.hideUnavailable);
  const nodeIds = new Set(nodes.map(node => node.id));
  const connections = drawableConnections(
    [section],
    input.connections ?? [],
    input.hideUnavailable,
  );
  const internalEdges = connections.filter(
    edge => nodeIds.has(edge.nodeOriginId) && nodeIds.has(edge.nodeDestinationId),
  );
  const ordered = topologicalOrderOf(nodes, internalEdges);

  /** All prerequisites of a node, including those from another unit (they still gate its fog). */
  const prerequisitesOf = (nodeId: string): readonly string[] => {
    const ids = connections
      .filter(edge => edge.nodeDestinationId === nodeId)
      .map(edge => edge.nodeOriginId);
    return [...new Set(ids)];
  };
  const metadataOf = (nodeId: string): { prerequisites?: readonly string[] } => {
    const prerequisites = prerequisitesOf(nodeId);
    return prerequisites.length > 0 ? { prerequisites } : {};
  };

  const towerNodes = ordered.filter(node => TOWER_TYPES.has(node.type));
  const towerIds = new Set(towerNodes.map(node => node.id));
  const nextOf = edgesByOrigin(internalEdges);
  const contentStretchId = `${CONTENT_STRETCH_PREFIX}${section.id}`;
  /** Tower each chest belongs to: the one its rule leads to, else the next one in the order. */
  const towerOfChest = new Map<string, string>();
  const positionOf = new Map(ordered.map((node, index) => [node.id, index]));
  ordered
    .filter(node => !TOWER_TYPES.has(node.type))
    .forEach(node => {
      const byGraph = nearestTower(node.id, nextOf, towerIds);
      const byOrder =
        towerNodes.find(
          tower => (positionOf.get(tower.id) ?? 0) > (positionOf.get(node.id) ?? 0),
        ) ?? towerNodes.at(-1);
      towerOfChest.set(node.id, byGraph ?? byOrder?.id ?? contentStretchId);
    });

  const chestsByTower = new Map<string, Attachment[]>();
  for (const node of ordered) {
    if (TOWER_TYPES.has(node.type)) continue;
    const towerId = towerOfChest.get(node.id) ?? contentStretchId;
    const list = chestsByTower.get(towerId) ?? [];
    list.push({ ...chest(node), ...metadataOf(node.id) });
    chestsByTower.set(towerId, list);
  }

  const modules: Module[] = towerNodes.map((node, index) => {
    const iconKey = node.iconKey ?? defaultIconKeyOf(node.type);
    const built = tower(
      node.id,
      node.name,
      node.description,
      index,
      chestsByTower.get(node.id) ?? [],
      iconKey,
    );
    built.challenge = node.type === 'theoretical-challenge' ? 'theoretical' : 'practical';
    // The recovery node gives a life back: its ring and heart come from the policy, not the icon.
    if (node.livesPolicy === 'RECOVERY') built.recovery = true;
    return { ...built, ...metadataOf(node.id) };
  });
  if (modules.length === 0 && (chestsByTower.get(contentStretchId)?.length ?? 0) > 0) {
    modules.push(
      tower(
        contentStretchId,
        'Contenido de la unidad',
        '',
        0,
        chestsByTower.get(contentStretchId) ?? [],
        'generic_book',
      ),
    );
  }
  return {
    id: section.id,
    title: section.name,
    description: '',
    order: section.order,
    modules,
    biome: worldBiomeOf(section.biome),
  };
}

/**
 * First and last node of a unit's route as its world draws it (HU-64), the nodes its start and end
 * signs are tied to. The route is the towers in their order, each with its chests before it, so it
 * already respects the prerequisites. The recovery tower is a utility, not a step of the route, and
 * the tower-less stretch of a unit without challenges is no node: only its chests count.
 * @param section the unit as the world draws it
 * @returns the ids of both ends; absent when the unit draws no node
 */
export function routeEndsOf(section: Pick<WorldSection, 'modules'>): {
  first?: string;
  last?: string;
} {
  const route = section.modules.flatMap(module => [
    ...module.attachments.map(attachment => attachment.id),
    ...(module.recovery || isContentStretch(module.id) ? [] : [module.id]),
  ]);
  return route.length > 0 ? { first: route[0], last: route[route.length - 1] } : {};
}

/**
 * Nodes of a unit in an order that respects their internal prerequisites (Kahn's algorithm, stable
 * by section order). Edges to another unit are not internal order: a unit does not wait for the
 * layout of another one. A cycle (never valid in the roadmap, which keeps a DAG) leaves the
 * section's own order as is, so the world still draws something instead of dropping nodes.
 */
function topologicalOrderOf(
  nodes: readonly EditableActivity[],
  edges: readonly Connection[],
): EditableActivity[] {
  const byId = new Map(nodes.map(node => [node.id, node]));
  const position = new Map(nodes.map((node, index) => [node.id, index]));
  const indegree = new Map(nodes.map(node => [node.id, 0]));
  const nextOf = new Map<string, string[]>();
  const seen = new Set<string>();
  for (const edge of edges) {
    const key = `${edge.nodeOriginId}>${edge.nodeDestinationId}`;
    if (edge.nodeOriginId === edge.nodeDestinationId || seen.has(key)) continue;
    seen.add(key);
    nextOf.set(edge.nodeOriginId, [
      ...(nextOf.get(edge.nodeOriginId) ?? []),
      edge.nodeDestinationId,
    ]);
    indegree.set(edge.nodeDestinationId, (indegree.get(edge.nodeDestinationId) ?? 0) + 1);
  }
  const queue = nodes.filter(node => indegree.get(node.id) === 0).map(node => node.id);
  const out: string[] = [];
  while (queue.length > 0) {
    const id = queue.shift()!;
    out.push(id);
    const ready = (nextOf.get(id) ?? []).flatMap(destination => {
      const left = (indegree.get(destination) ?? 0) - 1;
      indegree.set(destination, left);
      return left === 0 ? [destination] : [];
    });
    // Keep the ready nodes in section order, so the result is stable for the same input.
    for (const idToAdd of ready.sort((a, b) => (position.get(a) ?? 0) - (position.get(b) ?? 0))) {
      const at = queue.findIndex(
        queued => (position.get(queued) ?? 0) > (position.get(idToAdd) ?? 0),
      );
      if (at === -1) queue.push(idToAdd);
      else queue.splice(at, 0, idToAdd);
    }
  }
  return out.length === nodes.length ? out.map(id => byId.get(id)!) : [...nodes];
}

/** Destinations of each node inside the unit. */
function edgesByOrigin(edges: readonly Connection[]): Map<string, string[]> {
  const nextOf = new Map<string, string[]>();
  for (const edge of edges) {
    nextOf.set(edge.nodeOriginId, [
      ...(nextOf.get(edge.nodeOriginId) ?? []),
      edge.nodeDestinationId,
    ]);
  }
  return nextOf;
}

/**
 * First tower reachable from a node through internal edges (breadth first). It is the tower the
 * node's content feeds, so its chest travels with that tower even when it is drawn after another
 * one in the section's order.
 */
function nearestTower(
  nodeId: string,
  nextOf: ReadonlyMap<string, string[]>,
  towerIds: ReadonlySet<string>,
): string | undefined {
  const visited = new Set<string>([nodeId]);
  let layer = [...(nextOf.get(nodeId) ?? [])];
  while (layer.length > 0) {
    const towers = layer.filter(id => towerIds.has(id));
    if (towers.length > 0) return towers[0];
    const following: string[] = [];
    for (const id of layer) {
      if (visited.has(id)) continue;
      visited.add(id);
      following.push(...(nextOf.get(id) ?? []));
    }
    layer = following.filter(id => !visited.has(id));
  }
  return undefined;
}

function tower(
  id: string,
  title: string,
  description: string | undefined,
  order: number,
  attachments: Attachment[],
  iconKey: IconKey,
): Module {
  return { id, title, description: description ?? '', order, attachments, iconKey };
}

function chest(node: Activity): Attachment {
  return {
    id: node.id,
    title: node.name,
    type: chestType(node),
    description: node.description,
  };
}

function chestType(node: Activity): AttachmentType {
  if (node.resourceType === 'video') return 'video';
  if (node.resourceType === 'pdf' || node.resourceType === 'ppt') return 'document';
  return 'document';
}
