import { forkJoin, map, of, switchMap, throwError, type Observable } from 'rxjs';
import { isHiddenFromStudent } from '../../domain/node-visibility';

import { RoadmapDataPort } from './roadmap-data.port';
import {
  activitiesOf,
  isBoundaryNode,
  isEditableActivity,
  withSubsections,
} from './roadmap.models';
import { blocksOnlyTheAttempt } from '../../domain/unlock-rules';
import type {
  Activity,
  LivesPolicy,
  NodeBlockReason,
  NodeDetail,
  NodeStatus,
  MissingRule,
  NodeType,
  Progress,
  Roadmap,
  RuleGroup,
  Section,
  UnlockedNodeDetail,
} from './roadmap.models';

/** Content nodes of a unit as the student sees them (HU-05, T-05.4). */
export interface UnitContent {
  unitId: string;
  unitName: string;
  /** One detail per content node, in the unit's order, with the same visibility as the detail. */
  nodes: NodeDetail[];
}

/** How many of the visible content nodes the student already marked as read. */
export interface ReadingSummary {
  read: number;
  available: number;
}

/** The unit asked for is not in the course-cohort's roadmap. */
export class UnitNotFoundError extends Error {
  readonly status = 404;

  constructor(sectionId: string) {
    super(`Unit ${sectionId} is not in the roadmap`);
    this.name = 'UnitNotFoundError';
  }
}

/** Ids of the content ('theory') nodes of a unit, in the order the teacher left them. */
export function contentNodeIdsOf(section: Section): string[] {
  return section.activities.filter(activity => activity.type === 'theory').map(({ id }) => id);
}

/**
 * Lists the content nodes of a unit with their status. Each node goes through the node detail
 * endpoint (`getNodeDetail`, T-05.1/T-05.2), so the list applies exactly the backend's visibility
 * rule: a locked node never brings its title (CA2) and an unmarked one reads as pending (CA3).
 */
export function loadUnitContent(
  port: RoadmapDataPort,
  courseCohortId: string,
  sectionId: string,
  // Group the student chose (HU-44, T-33.1): the units of the roadmap depend on it.
  groupId?: string,
): Observable<UnitContent> {
  // Read by the student's unit page, which explains a failure itself: no global toast.
  return port.getRoadmap(courseCohortId, groupId, { quiet: true }).pipe(
    switchMap(roadmap => {
      // A zone (HU-58) has its own island and its own contents, like a unit
      const section = withSubsections(roadmap.sections).find(({ id }) => id === sectionId);
      if (!section) {
        return throwError(() => new UnitNotFoundError(sectionId));
      }
      const nodeIds = contentNodeIdsOf(section);
      const details$: Observable<NodeDetail[]> = nodeIds.length
        ? forkJoin(nodeIds.map(nodeId => port.getNodeDetail(courseCohortId, nodeId)))
        : of([]);
      return details$.pipe(
        map((nodes): UnitContent => ({ unitId: section.id, unitName: section.name, nodes })),
      );
    }),
  );
}

/** Reads only node details when the page already resolved the roadmap elsewhere. */
export function loadUnitContentFromRoadmapRead(
  roadmap$: Observable<Roadmap>,
  port: RoadmapDataPort,
  courseCohortId: string,
  sectionId: string,
): Observable<UnitContent> {
  return roadmap$.pipe(
    switchMap(roadmap => loadUnitContentFromRoadmap(port, roadmap, courseCohortId, sectionId)),
  );
}

/** Builds the same unit list from the roadmap already held by the page's store. */
export function loadUnitContentFromRoadmap(
  port: RoadmapDataPort,
  roadmap: Roadmap,
  courseCohortId: string,
  sectionId: string,
): Observable<UnitContent> {
  const section = withSubsections(roadmap.sections).find(({ id }) => id === sectionId);
  if (!section) return throwError(() => new UnitNotFoundError(sectionId));
  const nodeIds = contentNodeIdsOf(section);
  const details$: Observable<NodeDetail[]> = nodeIds.length
    ? forkJoin(nodeIds.map(nodeId => port.getNodeDetail(courseCohortId, nodeId)))
    : of([]);
  return details$.pipe(map(nodes => ({ unitId: section.id, unitName: section.name, nodes })));
}

/**
 * A unit is locked for the student when it has nodes and none of them can be started: every one
 * only reveals it exists. It reads the merged entries, so it covers every node type — units without
 * content nodes included, which the old content-only check missed.
 *
 * A single startable node opens the whole unit: another node still locked by its own prerequisite
 * is not a reason to keep the student out. A lock that only blocks the attempt — no lives, or the
 * unit's mandatory reading still pending — is not a reason either, because the student can walk in
 * and read or look around. The entry lock derived from the unit's own rules lives in
 * `sectionLockState`.
 */
export function isUnitLocked(entries: readonly UnitNodeEntry[]): boolean {
  return (
    entries.length > 0 &&
    !entries.some(entry => entry.status !== 'locked' || blocksOnlyTheAttempt(entry.blockReason))
  );
}

/** Read vs visible content nodes, for the summary line above the list. */
export function readingSummaryOf(nodes: readonly NodeDetail[]): ReadingSummary {
  const visible = nodes.filter((node): node is UnlockedNodeDetail => node.status === 'unlocked');
  return {
    read: visible.filter(node => node.readByMe).length,
    available: visible.length,
  };
}

/**
 * One node of the unit's list (HU-14), already merged from the roadmap, the student's progress and
 * the content node detail. A locked node carries no `title` (HU-05 CA2) but always a `blockReason`.
 */
export interface UnitNodeEntry {
  id: string;
  type: NodeType;
  status: NodeStatus;
  /** Backend's student-specific completion metric; older responses fall back to local metadata. */
  completionCountable?: boolean;
  /** Absent while the node is locked: a locked node never reveals its title. */
  title?: string;
  isMandatory: boolean;
  /** Absent reads as STANDARD. */
  livesPolicy?: LivesPolicy;
  /** Only for content nodes the student can see; absent reads as pending (HU-05 CA3). */
  readByMe?: boolean;
  /** Present when locked; `unknown` when the backend sent none, so the list never shows it blank. */
  blockReason?: NodeBlockReason;
  /** When status is locked due to date_restricted: formatted unlock timestamp / ISO date (T-49.12). */
  availableAt?: string;
  /** Effective opening bound: the later one between the unit and this node. */
  availableFrom?: string;
  /** Effective closing bound: the earlier one between the unit and this node. */
  availableUntil?: string;
  /** The full rule, when supplied by the roadmap, and the missing requirements from progress. */
  rule?: RuleGroup;
  missing?: MissingRule;
}

export type AvailabilityWindowState =
  'scheduled' | 'open' | 'expires-soon' | 'last-hours' | 'expired';

const LAST_HOURS_MS = 24 * 60 * 60 * 1000;
const EXPIRES_SOON_MS = 72 * 60 * 60 * 1000;

/** A valid ISO instant in milliseconds, or undefined for absent/malformed legacy values. */
function instantOf(value: string | undefined): number | undefined {
  if (!value) return undefined;
  const instant = Date.parse(value);
  return Number.isNaN(instant) ? undefined : instant;
}

/** Later valid opening bound of the unit and node. */
function effectiveOpeningBound(section: Section, activity: Activity): string | undefined {
  const bounds = [section.availableFrom, activity.availableFrom].flatMap(value => {
    const instant = instantOf(value);
    return value && instant !== undefined ? [{ value, instant }] : [];
  });
  return bounds.sort((left, right) => right.instant - left.instant)[0]?.value;
}

/** Earlier valid closing bound of the unit and node. */
function effectiveClosingBound(section: Section, activity: Activity): string | undefined {
  const bounds = [section.availableUntil, activity.availableUntil].flatMap(value => {
    const instant = instantOf(value);
    return value && instant !== undefined ? [{ value, instant }] : [];
  });
  return bounds.sort((left, right) => left.instant - right.instant)[0]?.value;
}

/** Effective window after applying both the unit and node bounds. */
export function effectiveAvailabilityWindowOf(
  section: Section,
  activity: Activity,
): Pick<UnitNodeEntry, 'availableFrom' | 'availableUntil'> {
  const availableFrom = effectiveOpeningBound(section, activity);
  const availableUntil = effectiveClosingBound(section, activity);
  return {
    ...(availableFrom ? { availableFrom } : {}),
    ...(availableUntil ? { availableUntil } : {}),
  };
}

/** Student-facing phase of an effective availability window. */
export function availabilityWindowStateOf(
  window: Pick<UnitNodeEntry, 'availableFrom' | 'availableUntil'>,
  now = Date.now(),
): AvailabilityWindowState | undefined {
  const opensAt = instantOf(window.availableFrom);
  const closesAt = instantOf(window.availableUntil);
  if (opensAt !== undefined && now < opensAt) return 'scheduled';
  if (closesAt === undefined) return opensAt === undefined ? undefined : 'open';
  if (now >= closesAt) return 'expired';
  const remaining = closesAt - now;
  if (remaining <= LAST_HOURS_MS) return 'last-hours';
  if (remaining <= EXPIRES_SOON_MS) return 'expires-soon';
  return 'open';
}

/** Student-facing notice of an availability window, written once for every view. */
export interface AvailabilityNotice {
  state: AvailabilityWindowState;
  /** Full sentence with the exact date; for detail views and assistive technology. */
  label: string;
  /** Few words for tight rows; the exact date stays in `label`. */
  shortLabel: string;
  tone: 'neutral' | 'gold' | 'danger';
  icon: 'calendar' | 'clock' | 'alert';
}

/** What the notice needs from the host: translation and regional date formatting. */
export interface AvailabilityNoticeFormat {
  translate: (key: string, params?: Record<string, string>) => string;
  dateTime: (value: string) => string;
  date: (value: string) => string;
}

/**
 * The notice of a node's effective window, or undefined when there is nothing to say.
 * The list, the map panel and the node detail all read it, so they cannot drift apart.
 */
export function availabilityNoticeOf(
  window: Pick<UnitNodeEntry, 'availableFrom' | 'availableUntil'>,
  format: AvailabilityNoticeFormat,
  now = Date.now(),
): AvailabilityNotice | undefined {
  const state = availabilityWindowStateOf(window, now);
  if (!state) return undefined;
  const t = (key: string, params?: Record<string, string>): string =>
    format.translate(`unitNodeList.availability.${key}`, params);
  if (state === 'scheduled' && window.availableFrom) {
    const dateTime = format.dateTime(window.availableFrom);
    return {
      state,
      label: t('availableFrom', { dateTime }),
      shortLabel: t('short.availableFrom', { dateTime }),
      tone: 'neutral',
      icon: 'calendar',
    };
  }
  if (!window.availableUntil) return undefined;
  const dateTime = format.dateTime(window.availableUntil);
  switch (state) {
    case 'expired':
      return {
        state,
        label: t('expired', { dateTime }),
        shortLabel: t('short.expired', { date: format.date(window.availableUntil) }),
        tone: 'neutral',
        icon: 'clock',
      };
    case 'last-hours':
      return {
        state,
        label: t('lastHours', { dateTime }),
        shortLabel: t('short.lastHours'),
        tone: 'danger',
        icon: 'alert',
      };
    case 'expires-soon':
      return {
        state,
        label: t('expiresSoon', { dateTime }),
        shortLabel: t('short.expiresSoon'),
        tone: 'gold',
        icon: 'clock',
      };
    default:
      return {
        state,
        label: t('availableUntil', { dateTime }),
        shortLabel: t('short.availableUntil', { dateTime }),
        tone: 'neutral',
        icon: 'calendar',
      };
  }
}

/**
 * Names of the nodes the student can see in the whole roadmap, by id, so a rule can name a
 * prerequisite of another unit. A node that is locked or hidden for the student is left out
 * (HU-05 CA2), and so is one the roadmap gives no name.
 */
export function visibleNodeNamesOf(
  sections: readonly Section[],
  progress: Progress | undefined,
): Map<string, string> {
  const progressById = new Map((progress?.nodes ?? []).map(node => [node.nodeId, node]));
  const names = new Map<string, string>();
  for (const activity of activitiesOf(sections)) {
    // A boundary is not a node a rule can name (HU-64): it is system bookkeeping.
    if (isBoundaryNode(activity)) continue;
    const row = progressById.get(activity.id);
    if (row && row.status !== 'locked' && !row.hidden && activity.name) {
      names.set(activity.id, activity.name);
    }
  }
  return names;
}

/**
 * Names available to student rule explanations: visible units and subsections as well as
 * visible nodes. A unit can be unfinished without concealing its name. Explicitly hidden
 * section branches, however, must not reveal either their titles or their descendants.
 * The supplied sections already belong to the student's selected cohort/group projection.
 */
export function visibleRuleNamesOf(
  sections: readonly Section[],
  progress: Progress | undefined,
): Map<string, string> {
  const visibleSections = (items: readonly Section[]): Section[] =>
    items
      .filter(section => section.visible !== false)
      .map(section => ({ ...section, subsections: visibleSections(section.subsections ?? []) }));
  const visible = visibleSections(sections);
  const names = visibleNodeNamesOf(visible, progress);
  for (const section of withSubsections(visible)) {
    if (section.name.trim()) names.set(section.id, section.name);
  }
  return names;
}

/**
 * Merges every node of a unit, in the teacher's order, with the student's progress. A node with no
 * progress row reads as locked; a content node is also locked when its detail says so (HU-05).
 * Nodes marked with hidden === true (e.g., from on_unmet HIDDEN restriction) are filtered out (T-49.10).
 *
 * A content node is the exception: its visibility is the detail's (HU-05 CA2), so a momentarily
 * missing row — the progress resource reloading, or the detail not yet loaded — must not hide it.
 * Only an explicit lock (the detail or the progress row) locks it. Non-content nodes keep the old
 * rule: a node with no progress row is locked.
 *
 * The start/end boundaries of a unit (HU-64) are not listed: they are not something the student can
 * enter, so they are neither a pending node nor a reason to call the whole unit locked.
 */
export function unitNodeEntriesOf(
  section: Section,
  progress: Progress | undefined,
  contentDetails: readonly NodeDetail[],
): UnitNodeEntry[] {
  const progressById = new Map((progress?.nodes ?? []).map(node => [node.nodeId, node]));
  const detailById = new Map(contentDetails.map(detail => [detail.id, detail]));
  return section.activities
    .filter(isEditableActivity)
    .filter(activity => {
      const nodeProgress = progressById.get(activity.id);
      // Hidden by a restriction, switched off by the teacher or with its challenge archived
      return !nodeProgress?.hidden && !isHiddenFromStudent(activity);
    })
    .map((activity): UnitNodeEntry => {
      const nodeProgress = progressById.get(activity.id);
      const detail = detailById.get(activity.id);
      const base = {
        id: activity.id,
        type: activity.type,
        isMandatory: activity.isMandatory,
        livesPolicy: activity.livesPolicy,
        ...(nodeProgress?.completionCountable === undefined
          ? {}
          : { completionCountable: nodeProgress.completionCountable }),
        ...effectiveAvailabilityWindowOf(section, activity),
      };
      // What the student already completed is never locked again: the detail may still say so while
      // it reloads, and one stale node must not hide a way into the unit.
      const completed = nodeProgress?.status === 'completed';
      const locked =
        !completed &&
        (activity.type === 'theory'
          ? detail?.status === 'locked' || nodeProgress?.status === 'locked'
          : (nodeProgress?.status ?? 'locked') === 'locked' || detail?.status === 'locked');
      if (locked) {
        return {
          ...base,
          status: 'locked',
          // Recovery nodes are deliberately recognizable before they open: students need to know
          // where they can get a life back. Other locked nodes keep their title private (HU-05).
          ...(activity.livesPolicy === 'RECOVERY' ? { title: activity.name } : {}),
          blockReason:
            nodeProgress?.status === 'locked' ? (nodeProgress.blockReason ?? 'unknown') : 'unknown',
          availableAt: nodeProgress?.availableAt,
          ...(activity.rule ? { rule: activity.rule } : {}),
          ...(nodeProgress?.missing ? { missing: nodeProgress.missing } : {}),
        };
      }
      return {
        ...base,
        status: nodeProgress?.status ?? 'enabled',
        title: detail?.status === 'unlocked' ? detail.title : activity.name,
        readByMe: detail?.status === 'unlocked' ? detail.readByMe : undefined,
      };
    });
}
