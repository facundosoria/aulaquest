import type { I18nPort } from '../../../../core/i18n';
import type { Biome } from '../roadmap/biomes';
import { type BadgeCriterion, type BadgeType, isBuiltDescription } from './badges.models';

/** What the texts of a badge are built from; a catalog badge and a student's badge both fit. */
export interface BadgeTextSource {
  /** Icon code. The 8 fixed badges of the platform have theirs in `SYSTEM_SEED_NAMES`. */
  code: string;
  name: string;
  description?: string;
  type: BadgeType;
  criterion?: BadgeCriterion;
  valueCriterion?: number;
  /** The node the badge is tied to, when the caller knows it (the roadmap of the course). */
  node?: BadgeNodeRef;
}

/** A node of the roadmap and the unit it belongs to. */
export interface BadgeNodeRef {
  name: string;
  unit: string;
  /** Biome of the unit, which the celebration of its badges is staged in. */
  biome?: Biome;
}

/**
 * The node a badge was earned with: the one the roadmap has now, or, when that node was deleted,
 * the name it had when the badge was awarded, so an earned badge keeps saying what it was won with.
 * @param badge the badge, with the node name the backend kept when it was awarded
 * @param nodes every node of the course by its id
 * @returns the node, or undefined when the badge is not tied to one
 */
export function nodeOfBadge(
  badge: { nodeId?: string; nodeName?: string; unitName?: string },
  nodes: ReadonlyMap<string, BadgeNodeRef>,
): BadgeNodeRef | undefined {
  const current = badge.nodeId ? nodes.get(badge.nodeId) : undefined;
  if (current) return current;
  return badge.nodeName ? { name: badge.nodeName, unit: badge.unitName ?? '' } : undefined;
}

/**
 * Name each fixed badge of the platform was seeded with (Spanish), by icon code. A badge is one of
 * them when it has that icon and that name: a teacher can pick the same icon but not the same name
 * (names are unique in a course), so a badge of the course is never taken for a fixed one.
 */
const SYSTEM_SEED_NAMES: Record<string, string> = {
  badge_first_steps: 'Primeros pasos',
  badge_explorer: 'Explorador',
  badge_marathon: 'Maratón',
  badge_pioneer: 'Pionero',
  badge_perfect_section: 'Sección perfecta',
  badge_first_try: 'A la primera',
  badge_second_chance: 'Segunda oportunidad',
  badge_elite_zone: 'Zona de élite',
  badge_ide_tutorial: 'Bienvenido al IDE',
};

function systemKey(badge: BadgeTextSource, field: 'name' | 'description'): string | null {
  const code = badge.code?.toLowerCase();
  return code && SYSTEM_SEED_NAMES[code] === badge.name ? `badges.system.${code}.${field}` : null;
}

/**
 * Name of a badge in the active language. The fixed badges of the platform are stored in Spanish;
 * the others are the teacher's own text and are shown as written.
 * @param i18n translation port
 * @param badge the badge
 * @returns the name to show
 */
export function badgeName(i18n: I18nPort, badge: BadgeTextSource): string {
  const key = systemKey(badge, 'name');
  return key && i18n.has(key) ? i18n.t(key) : badge.name;
}

/**
 * Description of a badge in the active language. A fixed badge of the platform is translated; one
 * of a teacher whose description is the one built from its rule (not something they wrote) says
 * its rule in the active language; any other text is shown as written.
 * @param i18n translation port
 * @param badge the badge
 * @returns the description to show
 */
export function badgeDescription(i18n: I18nPort, badge: BadgeTextSource): string {
  const key = systemKey(badge, 'description');
  if (key && i18n.has(key)) return i18n.t(key);
  const stored = badge.description ?? '';
  if (stored === '' || !isBuiltDescription(stored, badge)) return stored;
  return ruleText(i18n, badge) || stored;
}

/**
 * The sentence of a rule tied to a node: it names the node and, when known, its unit.
 * @param i18n translation port
 * @param kind a badge of a node, or one of the specific mandatory node
 * @param node the node and its unit
 * @returns the sentence, e.g. «Se gana al completar el nodo «A» de la unidad «B».»
 */
export function nodeRule(
  i18n: I18nPort,
  kind: 'perNode' | 'SPECIFIC_MANDATORY_NODE',
  node: BadgeNodeRef,
): string {
  const params = { node: node.name, unit: node.unit };
  if (!node.unit) return i18n.t(`badges.rule.${kind}`, params);
  return i18n.t(
    kind === 'perNode' ? 'badges.rule.perNodeInUnit' : 'badges.rule.specificNodeInUnit',
    params,
  );
}

/**
 * Key of the sentence that says the rule of a criterion. A streak of one day takes the singular,
 * so the rule reads «racha de 1 día seguido» and not «1 días seguidos».
 * @param criterion the criterion of the badge
 * @param value the value of the criterion, when it has one
 * @returns the i18n key under `badges.rule`
 */
export function ruleKey(criterion: BadgeCriterion, value: unknown): string {
  return criterion === 'MAX_STREAK' && value === 1
    ? 'badges.rule.MAX_STREAKOne'
    : `badges.rule.${criterion}`;
}

/** The rule of a badge as a sentence, for a description the system built. */
function ruleText(i18n: I18nPort, badge: BadgeTextSource): string {
  const node = badge.node?.name.trim() ? badge.node : undefined;
  if (badge.type === 'PER_NODE') {
    return node ? nodeRule(i18n, 'perNode', node) : i18n.t('badges.rule.perNodeAuto');
  }
  const criterion = badge.criterion;
  if (!criterion) return '';
  if (criterion === 'SPECIFIC_MANDATORY_NODE') {
    return node ? nodeRule(i18n, criterion, node) : i18n.t(`badges.criteria.${criterion}`);
  }
  const key = ruleKey(criterion, badge.valueCriterion);
  return i18n.has(key) ? i18n.t(key, { value: badge.valueCriterion ?? '', node: '' }) : '';
}
