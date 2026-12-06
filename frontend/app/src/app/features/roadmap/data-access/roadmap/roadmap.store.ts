import { computed, DestroyRef, inject, Injectable, signal } from '@angular/core';
import { Router } from '@angular/router';
import { takeUntilDestroyed, toObservable, toSignal } from '@angular/core/rxjs-interop';
import {
  catchError,
  distinctUntilChanged,
  forkJoin,
  map,
  of,
  switchMap,
  tap,
  type Observable,
  type Subscription,
} from 'rxjs';
import { BadgeAwardAnnouncer } from '../badges/badge-award-announcer';
import { RoadmapDataPort, type RelationPatch } from './roadmap-data.port';
import { roadmapErrorMessage, roadmapPartialErrorMessage } from './roadmap-error-message';
import {
  Activity,
  type BoundaryText,
  activitiesOf,
  CONTENT_LINK_FAILED,
  type CreatedActivity,
  type CatalogRelationType,
  CourseOverview,
  CourseSummary,
  GroupOption,
  GroupSelection,
  ItemEffect,
  ITEM_EFFECTS,
  MaterialChoices,
  MaterialSection,
  NewActivity,
  NodeAiMode,
  type AiMode,
  type AgentLevel,
  NewSection,
  PrerequisiteMode,
  RuleGroup,
  isEditableActivity,
  countableActivityCountOf,
  prerequisiteModeOf,
  Progress,
  RetiredUnit,
  Roadmap,
  Section,
  SectionMaterials,
  SectionSyncOptions,
  SectionSyncState,
  sortOrderOf,
  withSubsections,
} from './roadmap.models';
import { canBePrerequisite } from '../../domain/prerequisite-policy';
import { savedNodeRuleOf } from '../../domain/graph-editor-projection';
import { requirersOf as findRequirers, ruleWithoutRequirement } from '../../domain/node-requirers';
import { isRecoveryNode, spendsLives } from '../../domain/lives-recovery';
import {
  combinedRuleOf,
  hasMinXp,
  needsRuleTree,
  replaceElement,
  ruleLeaves,
  withoutElement,
} from '../../domain/rule-tree';
import { connectionsWithoutBoundary, prerequisitesOf } from '../../domain/unlock-rules';
import { SaveFeedbackService } from '../feedback/save-feedback.service';
import { SyncChannelService } from './sync-channel.service';
import { RoadmapSelection } from './roadmap-selection';
import { AuthService } from '../../../../core/auth/auth.service';
import { I18nPort } from '../../../../core/i18n';
import { LoggerService } from '../../../../core/logger/logger.service';

/**
 * Graph state shared between the editor (PROFESOR) and the map (ALUMNO): when adding
 * or removing a section in the editor, the map updates itself — it is the Phase 1 vertical
 * slice ("I add a section → the island appears"). Every mutation goes through the `RoadmapDataPort`,
 * so the Phase 3 swap to HTTP does not touch this.
 *
 * Each mutation reports to `SaveFeedbackService` (05 §6: "no invisible autosave")
 * — it is the only place that calls the port, so no screen forgets the feedback.
 */
const noop = (): void => undefined;

/**
 * Whether a port error is a 404. The backend's problem+json carries no `type` (always
 * `about:blank`), so the status is the only signal that the course has no roadmap yet.
 */
function isNotFound(err: unknown): boolean {
  return statusOf(err) === 404;
}

/**
 * Groups to choose from when the backend needs the student to pick one (HU-44, T-33.1): the 400
 * `group.selection-required` lists them. Its problem+json has no `type` (see `isNotFound`), so the
 * 400 with a list of groups is what tells it apart. Null for any other error.
 */
export function groupChoicesOf(err: unknown): GroupOption[] | null {
  if (typeof err !== 'object' || err === null || statusOf(err) !== 400) return null;
  const { availableGroups } = err as { availableGroups?: unknown };
  if (!Array.isArray(availableGroups)) return null;
  const groups = availableGroups.filter(
    (group): group is GroupOption =>
      typeof group === 'object' &&
      group !== null &&
      typeof (group as { id?: unknown }).id === 'string' &&
      typeof (group as { name?: unknown }).name === 'string',
  );
  // No valid group to offer is not "pick a group": the student would be left with an empty picker.
  return groups.length > 0 ? groups : null;
}

/** A plain 400 from a roadmap read means the route id is malformed; group-selection 400s are handled separately. */
function isMissingRoadmap(err: unknown): boolean {
  return isNotFound(err) || (statusOf(err) === 400 && !groupChoicesOf(err));
}

/** Why a roadmap read was refused (403): only an enrolment refusal is named as such. */
export type RoadmapDenial = 'not-enrolled' | 'other';

/** `RoadmapErrorCode.ROADMAP_STUDENT_NOT_ENROLLED` of the backend. */
const STUDENT_NOT_ENROLLED = 'ROADMAP_STUDENT_NOT_ENROLLED';

function denialOf(err: unknown): RoadmapDenial | null {
  if (statusOf(err) !== 403) return null;
  return codeOf(err) === STUDENT_NOT_ENROLLED ? 'not-enrolled' : 'other';
}

function statusOf(err: unknown): number | undefined {
  return typeof err === 'object' &&
    err !== null &&
    'status' in err &&
    typeof err.status === 'number'
    ? err.status
    : undefined;
}

/**
 * `RoadmapErrorCode.ROADMAP_COURSES_SECTION_ORDER_INVALID` of the backend: Courses answered the
 * units with a position the backend rejects. A 400 alone is not enough — request validation or
 * the gateway also answer 400 — so the sync failure is told apart by this code.
 */
const SECTION_ORDER_INVALID_CODE = 'ROADMAP_COURSES_SECTION_ORDER_INVALID';

/** The `code` of a port error, read structurally like the status (see `traceIdOf`). */
function codeOf(err: unknown): string | undefined {
  return typeof err === 'object' && err !== null && 'code' in err && typeof err.code === 'string'
    ? err.code
    : undefined;
}

/**
 * The `trace_id` the backend stamps on a rejected request. It is read structurally (like the
 * status) so the store does not depend on the HTTP adapter, and it is the only handle support
 * has to correlate a sync failure with the backend logs.
 */
function traceIdOf(err: unknown): string | undefined {
  return typeof err === 'object' &&
    err !== null &&
    'traceId' in err &&
    typeof err.traceId === 'string'
    ? err.traceId
    : undefined;
}

/**
 * What to tell the teacher when the sync with Courses fails (HU-37, T-37.2). Only the status and
 * the backend code are read, for the same reason as `isNotFound`. Nothing was changed in any of
 * these cases.
 */
function syncFailure(i18n: I18nPort, err: unknown): SectionSyncState {
  switch (statusOf(err)) {
    case 409:
      return {
        status: 'error',
        message: i18n.t('roadmapStore.syncArchived'),
        retryable: false,
      };
    case 404:
      return {
        status: 'error',
        message: i18n.t('roadmapStore.syncNothing'),
        retryable: false,
      };
    case 403:
      return {
        status: 'error',
        message: i18n.t('roadmapStore.syncForbidden'),
        retryable: false,
      };
    case 503:
      return {
        status: 'error',
        message: i18n.t('roadmapStore.syncDown'),
        retryable: true,
      };
    // A 400 is the subject being inconsistent only when the backend stamps its own code (Courses
    // answered the units with an invalid or duplicated position). Any other 400 — request
    // validation or the gateway — gets a generic message instead of blaming the subject. Neither
    // is worth a retry: asking again would fail the same way.
    case 400:
      return {
        status: 'error',
        message:
          codeOf(err) === SECTION_ORDER_INVALID_CODE
            ? i18n.t('roadmapStore.syncInconsistent')
            : i18n.t('roadmapStore.syncRejected'),
        retryable: false,
      };
    default:
      return {
        status: 'error',
        message: i18n.t('roadmapStore.syncFailed'),
        retryable: true,
      };
  }
}

/**
 * Units to warn the teacher about after a sync (HU-37, T-37.3). The answer of the sync does not
 * name the retired sections, so they are the units with nodes that were open and are no longer
 * there. A notice still on screen is kept, unless its unit came back (reactivated in Courses).
 */
function retiredUnitsAfterSync(
  before: Roadmap | null,
  after: Roadmap,
  noticed: RetiredUnit[],
): RetiredUnit[] {
  const kept = new Set(after.sections.map(section => section.id));
  const gone = (before?.sections ?? [])
    .filter(section => !kept.has(section.id) && section.activities.length > 0)
    .map(section => ({
      id: section.id,
      name: section.name,
      nodeCount: section.activities.length,
    }));
  return [...noticed.filter(unit => !kept.has(unit.id)), ...gone];
}

/**
 * Whether a port error means "the node was saved, only its material was not linked" (HU-04).
 * The screen must then show the saved node instead of acting as if nothing had been stored.
 */
function isContentLinkFailure(err: unknown): boolean {
  return (
    typeof err === 'object' && err !== null && 'code' in err && err.code === CONTENT_LINK_FAILED
  );
}

/**
 * The mode half of `PATCH /nodes/{id}/ai` for a node setting. Only a node that uses the AI carries
 * one. A creation path that knows the AI is on but never asked how (a challenge created with its
 * tutor on) keeps what the node did until now: the tutor. The editor never reaches that fallback,
 * it does not let the form be saved without a choice.
 */
export function nodeAiModeOf(source: {
  usesAi?: boolean | null;
  aiMode?: AiMode | null;
  agentLevel?: AgentLevel | null;
}): NodeAiMode {
  if (source.usesAi !== true) return { aiMode: null, agentLevel: null };
  const aiMode = source.aiMode ?? 'TUTOR';
  return { aiMode, agentLevel: aiMode === 'AGENT' ? (source.agentLevel ?? null) : null };
}

/**
 * Whether the AI endpoint is not there yet: the backend answers 404 (route absent) or 405 (method
 * not allowed) until it ships `PATCH /nodes/{id}/ai`. The node is already saved by then.
 */
function isAiEndpointUnavailable(err: unknown): boolean {
  return (
    typeof err === 'object' &&
    err !== null &&
    'status' in err &&
    (err.status === 404 || err.status === 405)
  );
}

/**
 * Whether two values read from the port say the same: equal primitives, or arrays and objects
 * with the same entries at any depth, whatever their key order. A key holding `undefined` counts
 * as absent, as it does on the wire.
 */
function sameData(left: unknown, right: unknown): boolean {
  if (left === right) return true;
  if (typeof left !== 'object' || typeof right !== 'object' || left === null || right === null) {
    return false;
  }
  if (Array.isArray(left) !== Array.isArray(right)) return false;
  const definedEntries = (value: object): [string, unknown][] =>
    Object.entries(value).filter(([, entry]) => entry !== undefined);
  const leftEntries = definedEntries(left);
  const rightEntries = new Map(definedEntries(right));
  return (
    leftEntries.length === rightEntries.size &&
    leftEntries.every(
      ([key, entry]) => rightEntries.has(key) && sameData(entry, rightEntries.get(key)),
    )
  );
}

/**
 * How a save reports a failure. By default the store says it in a toast. A screen that shows it
 * next to its own form passes `inlineError`: the store stays silent, `onError` gets the error and
 * the screen words it with {@link RoadmapStore.failureMessage}, so the failure is told once.
 */
export interface SaveFailureOptions {
  inlineError?: boolean;
}

/**
 * How a node create reports its success. The store says «node added» in a toast; a screen that
 * says it on its own, once its whole flow is saved, passes `silent` so the teacher reads it once.
 * Failures are always told.
 */
export interface AddActivityOptions {
  silent?: boolean;
  /**
   * Calls `onOk` only once the roadmap reload has finished (or failed), so a following add at
   * `'__end'` reads the refreshed list and computes the next `sort_order`. Off by default.
   */
  awaitReload?: boolean;
}

/** Identity of one progress read: the fields that make the store ask for it again. */
function progressKeyOf(query: {
  courseCohortId: string | null;
  studentId: string | undefined;
  tick: number;
  groupId: string | null;
}): string {
  return [query.courseCohortId, query.studentId, query.tick, query.groupId].join('|');
}

@Injectable({ providedIn: 'root' })
export class RoadmapStore {
  private reloadAfterReorder = false;
  private readonly reorderQueues = new Map<
    string,
    {
      active: boolean;
      jobs: {
        courseCohortId: string;
        sectionId: string;
        activityId: string;
        targetActivityId: string;
        before: boolean;
        onOk: () => void;
        onError: () => void;
      }[];
    }
  >();
  private readonly port = inject(RoadmapDataPort);
  private readonly badgeAwards = inject(BadgeAwardAnnouncer);
  private readonly i18n = inject(I18nPort);
  private readonly feedback = inject(SaveFeedbackService);
  private readonly syncChannel = inject(SyncChannelService, { optional: true });
  private readonly auth = inject(AuthService);
  private readonly logger = inject(LoggerService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly router = inject(Router);
  private readonly selection = inject(RoadmapSelection, { optional: true });

  /** Real id of the logged-in student, or undefined if no session is active. */
  private get studentId(): string | undefined {
    return this.auth.currentUser()?.id;
  }

  /**
   * Whether a student reads the roadmap: the student-only reads (level, progress, avatar) go out
   * only for them.
   */
  private get studentReading(): boolean {
    // `roles()`, like RoadmapRoleService: it is the session role and the one test sessions provide.
    return this.auth.roles() === 'student';
  }

  // Course whose roadmap is open. Starts at null, and its roadmap/sections are not
  // loaded until something calls `open()` — see `_hasOpened` below.
  private readonly _courseCohortId = signal<string | null>(null);
  readonly courseCohortId = this._courseCohortId.asReadonly();
  // Non-primary roadmap the teacher map opened (`?roadmap=<id>`, T-57.3); null is the primary one.
  private readonly _roadmapId = signal<string | null>(null);
  readonly roadmapId = this._roadmapId.asReadonly();
  // Gates `progress` so it does not fetch before a screen calls
  // `open()` with the real courseCohortId of its route.
  private readonly _hasOpened = signal(false);
  private readonly _roadmap = signal<Roadmap | null>(null);
  readonly roadmap = this._roadmap.asReadonly();
  // True when the backend answered 404 for the open course: it has no roadmap yet, so the teacher
  // can build it from the template. Any other failure keeps it false.
  private readonly _roadmapMissing = signal(false);
  readonly roadmapMissing = this._roadmapMissing.asReadonly();
  // Why the backend answered 403 for the open course, or null. 'not-enrolled' only for
  // ROADMAP_STUDENT_NOT_ENROLLED; any other 403 (a commission that is not the student's,
  // ROADMAP_GROUP_NOT_MEMBER, among them) is 'other', so no screen claims a cause it cannot know.
  // The status stays 'error' so every other screen keeps its behavior; the student map reads it
  // to say so instead of asking to check the connection, which a retry never fixes.
  private readonly _roadmapDenied = signal<RoadmapDenial | null>(null);
  readonly roadmapDenied = this._roadmapDenied.asReadonly();
  // How the read of the open course ended, so a screen tells "still loading" from "it failed":
  // without it, a failure other than 404 looked the same as a read still in flight.
  // 'group-required': the student is in several groups and has to pick one first (HU-44).
  private readonly _roadmapStatus = signal<
    'idle' | 'loading' | 'ready' | 'missing' | 'error' | 'group-required'
  >('idle');
  readonly roadmapStatus = this._roadmapStatus.asReadonly();
  // Group the student chose (HU-44, T-33.1); null while the backend picks it or none applies.
  private readonly _chosenGroupId = signal<string | null>(null);
  /** Group the student picked in the selector; null while the backend's default applies. */
  readonly chosenGroupId = this._chosenGroupId.asReadonly();
  // Latest roadmap request: a newer reload() cancels it and ignores its late answer (T-33.1).
  private reloadRequest?: Subscription;
  private pendingReloadFailure?: () => void;
  private reloadSeq = 0;
  // Latest materials request: a newer loadMaterials() cancels it and ignores its late answer.
  private materialsRequest?: Subscription;
  private materialsSeq = 0;
  private readonly _groupSelection = signal<GroupSelection | null>(null);
  /** Groups of the student in the open course; empty when the roadmap is not filtered by group. */
  readonly availableGroups = computed(() => this._groupSelection()?.availableGroups ?? []);
  /** Group the roadmap and the progress are read with. */
  readonly selectedGroupId = computed(
    () => this._chosenGroupId() ?? this._groupSelection()?.selectedGroupId ?? null,
  );
  readonly sections = computed(() => this._roadmap()?.sections ?? []);
  readonly connections = computed(() => this._roadmap()?.connections ?? []);
  // Courses files each unit can link to its content nodes (HU-04, T-04.3), by section id. Only
  // the teacher's editor loads them, with `loadMaterials()`.
  private readonly _materials = signal<Record<string, SectionMaterials>>({});
  private readonly _materialsStatus = signal<'idle' | 'loading' | 'ready' | 'error'>('idle');
  // Sync of the units with Courses (HU-37, T-37.2), asked by the teacher from the list editor.
  private readonly _sectionSync = signal<SectionSyncState>({ status: 'idle' });
  readonly sectionSync = this._sectionSync.asReadonly();
  // Syncs asked while one was running. Courses may have changed after the running one read it (a
  // subsection hidden right after the page opened), so they run once more when it answers.
  private queuedSyncs: SectionSyncOptions[] = [];
  // Units with nodes a sync took out (HU-37, T-37.3), until the teacher dismisses the notice.
  private readonly _retiredUnits = signal<RetiredUnit[]>([]);
  readonly retiredUnits = this._retiredUnits.asReadonly();
  // Bumped after addProgress()/markContentRead() so `progress` refetches without waiting for
  // open() to change the course. `courseCohortId` re-fetches it on its own when the course changes.
  private readonly _progressTick = signal(0);
  private readonly progressQuery = computed(() => ({
    courseCohortId: this._courseCohortId(),
    // Tracked so switching accounts refetches instead of keeping the previous student's XP/level.
    // Only a student has a progress: Roadmap answers it to the STUDENT role, a teacher gets 403.
    studentId: this.studentReading ? this.studentId : undefined,
    tick: this._progressTick(),
    opened: this._hasOpened(),
    // The same group the roadmap is read with (the chosen one or the backend's).
    // Dispatched in parallel with getRoadmap without waiting for roadmap resolution unless a group is required.
    groupId: this.selectedGroupId(),
    // With no selected group, wait for the roadmap response: the server may require one and
    // progress without it is an invalid request. A selected group is already safe to query while
    // that group's roadmap reloads.
    groupKnown:
      !['idle', 'loading', 'group-required'].includes(this._roadmapStatus()) ||
      this.selectedGroupId() !== null,
  }));
  private readonly _progressFailed = signal(false);
  /** The student's progress could not be read (not a missing enrollment): the HUD offers a retry. */
  readonly progressFailed = this._progressFailed.asReadonly();
  /**
   * Key of the last progress read that answered, whatever the answer was. An expected
   * 401/403/404 also settles it: a screen waiting on `progress()` must not stay loading forever.
   * It is a key, not a flag, so a new query reads as loading in the same tick it changes.
   */
  private readonly _progressSettledKey = signal<string | null>(null);
  readonly progress = toSignal(
    toObservable(this.progressQuery).pipe(
      distinctUntilChanged(
        (a, b) =>
          a.courseCohortId === b.courseCohortId &&
          a.studentId === b.studentId &&
          a.tick === b.tick &&
          a.opened === b.opened &&
          a.groupId === b.groupId &&
          a.groupKnown === b.groupKnown,
      ),
      switchMap(query => {
        const { courseCohortId, studentId, opened, groupId, groupKnown } = query;
        this._progressFailed.set(false);
        if (!opened || !studentId || !courseCohortId || !groupKnown) return of(undefined);
        const settle = (): void => this._progressSettledKey.set(progressKeyOf(query));
        return this.port.getProgress(studentId, courseCohortId, groupId ?? undefined).pipe(
          // A course with no progress yet (or, against the real backend, a
          // student.not-enrolled 403 until Cursos/Tema 02 exists) must not crash every
          // screen that reads `progress()`.
          tap(settle),
          catchError((error: unknown) => {
            this.logger.error('Roadmap progress load failed', {
              status: statusOf(error),
              code: codeOf(error),
              traceId: traceIdOf(error),
            });
            // 401/403/404 are the expected cases above; anything else is worth a retry.
            this._progressFailed.set(![401, 403, 404].includes(statusOf(error) ?? 0));
            settle();
            return of(undefined);
          }),
        );
      }),
    ),
  );
  /**
   * Whether a student's progress is still being read: the screens that lock nodes by it must wait
   * instead of treating every node as open. False for a teacher or before the course is opened.
   */
  readonly progressLoading = computed(() => {
    const query = this.progressQuery();
    return (
      query.opened &&
      !!query.studentId &&
      !!query.courseCohortId &&
      query.groupKnown &&
      this._progressSettledKey() !== progressKeyOf(query)
    );
  });
  /**
   * Student's level in the open course (HU-38), resolved by the backend. `undefined` until loaded
   * or when it is not available (teachers/admins get 403, so does a student not enrolled yet):
   * the level HUD simply stays hidden instead of crashing the screen.
   */
  // The level is the cohort's, not the group's: switching groups must not refetch it (T-33.1).
  private readonly _levelFailed = signal(false);
  readonly levelFailed = this._levelFailed.asReadonly();
  private readonly levelRetry = signal(0);
  private readonly levelQuery = computed(() => ({
    retry: this.levelRetry(),
    // `LevelController.myLevel` is `hasRole('STUDENT')`: a teacher opening the map does not ask.
    courseCohortId: this.studentReading ? this._courseCohortId() : null,
    tick: this._progressTick(),
    opened: this._hasOpened(),
  }));
  readonly level = toSignal(
    toObservable(this.levelQuery).pipe(
      switchMap(({ courseCohortId, opened }) => {
        this._levelFailed.set(false);
        return !opened || !courseCohortId
          ? of(undefined)
          : this.port.getMyLevel(courseCohortId).pipe(
              catchError((error: unknown) => {
                this.logger.error('Roadmap level load failed', {
                  status: statusOf(error),
                  code: codeOf(error),
                  traceId: traceIdOf(error),
                });
                this._levelFailed.set(statusOf(error) !== 403 && statusOf(error) !== 401);
                return of(undefined);
              }),
            );
      }),
    ),
  );
  /**
   * Nodes the backend reports as `completed` for the student: contents already read (HU-06) and
   * challenges the Motor approved (HU-03). The archipelago and the island count readings and
   * passed towers only from here, so what they show is the student's real progress.
   */
  readonly completedNodeIds = computed(
    () =>
      new Set(
        (this.progress()?.nodes ?? [])
          .filter(node => node.status === 'completed')
          .map(node => node.nodeId),
      ),
  );
  // Courses with the size of their roadmap (teacher home, student's "my courses").
  private readonly _courses = signal<CourseOverview[]>([]);
  readonly courses = this._courses.asReadonly();

  constructor() {
    // No precarga el curso semilla al construirse: cada pantalla de curso llama
    // a open(id) con el courseCohortId real de la ruta.
    this.syncChannel?.events$.subscribe(msg => {
      if (msg.type === 'roadmap_updated') {
        this.reload();
        this.refreshProgress();
      }
    });
  }

  addProgress(
    earnedXp: number,
    nodeId?: string,
    lives?: number,
    onOk: (progress: Progress) => void = noop,
    onError: () => void = noop,
  ): void {
    const studentId = this.studentId;
    if (!studentId) {
      this.feedback.error(this.i18n.t('roadmapStore.sessionRequired'));
      void this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
      onError();
      return;
    }
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError();
      return;
    }
    this.port.registerProgress(studentId, courseCohortId, earnedXp, nodeId, lives).subscribe({
      next: progress => {
        this._progressTick.update(n => n + 1);
        onOk(progress);
      },
      error: () => {
        this.feedback.error(this.i18n.t('roadmapStore.progressFailed'));
        onError();
      },
    });
  }

  markContentRead(nodeId: string, onOk: () => void = noop, onError: () => void = noop): void {
    const studentId = this.studentId;
    if (!studentId) {
      this.feedback.error(this.i18n.t('roadmapStore.sessionRequired'));
      void this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
      onError();
      return;
    }
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError();
      return;
    }
    this.port.markContentRead(studentId, courseCohortId, nodeId).subscribe({
      next: () => {
        this._progressTick.update(n => n + 1);
        this.feedback.ok(this.i18n.t('roadmapStore.readingOk'));
        onOk();
      },
      error: err => {
        this.feedback.error(this.message(err, this.i18n.t('roadmapStore.readingFailed')));
        onError();
      },
    });
  }

  /** Retries only the level/XP read, without reloading the graph or submitting a mutation. */
  retryLevel(): void {
    this.levelRetry.update(value => value + 1);
  }

  /** Re-reads student progress and level without reopening the course. */
  refreshProgress(): void {
    this._progressTick.update(n => n + 1);
  }

  /**
   * Opens the roadmap of another course-cohort; every later read and mutation targets it.
   * `roadmapId` opens one of its non-primary roadmaps instead (T-57.3); without it, the primary.
   * The previous course's roadmap is cleared right away, so a screen never shows it under the
   * new course while loading, nor if the new course has no roadmap yet.
   */
  open(courseCohortId: string, roadmapId: string | null = null): void {
    this._hasOpened.set(true);
    this.badgeAwards.setActiveCourse(courseCohortId);
    // Reopening the same course keeps previous data (stale-while-revalidate) to prevent blank flashes
    const sameCourse = this._courseCohortId() === courseCohortId && this._roadmapId() === roadmapId;
    if (!sameCourse) {
      // A read of the previous course's files must not land after the new course is open.
      this.materialsRequest?.unsubscribe();
      this.materialsSeq++;
      this._chosenGroupId.set(null);
      this._groupSelection.set(null);
      this._roadmap.set(null);
      this._roadmapMissing.set(false);
      this._roadmapDenied.set(null);
      this._materials.set({});
      this._materialsStatus.set('idle');
      this._sectionSync.set({ status: 'idle' });
      this.dropQueuedSyncs();
      this._retiredUnits.set([]);
    }
    // Set the gate before publishing the new course id: progressQuery observes both signals and
    // must never see a new course paired with the previous roadmap's `ready` status.
    if (!sameCourse || !this._roadmap()) {
      this._roadmapStatus.set('loading');
    }
    this._courseCohortId.set(courseCohortId);
    this._roadmapId.set(roadmapId);
    this.selection?.select(courseCohortId, roadmapId);
    this.reload();
  }

  /** Opens the course from a roadmap already read by the same navigation. */
  openWithRoadmap(courseCohortId: string, roadmap: Roadmap, roadmapId: string | null = null): void {
    this._hasOpened.set(true);
    this.badgeAwards.setActiveCourse(courseCohortId);
    const sameCourse = this._courseCohortId() === courseCohortId && this._roadmapId() === roadmapId;
    if (!sameCourse) {
      this.materialsRequest?.unsubscribe();
      this.materialsSeq++;
      this._chosenGroupId.set(null);
      this._materials.set({});
      this._materialsStatus.set('idle');
      this._sectionSync.set({ status: 'idle' });
      this.dropQueuedSyncs();
      this._retiredUnits.set([]);
    }
    this._courseCohortId.set(courseCohortId);
    this._roadmapId.set(roadmapId);
    this._groupSelection.set(roadmap.groupSelection ?? null);
    this._roadmap.set(roadmap);
    this._roadmapMissing.set(false);
    this._roadmapDenied.set(null);
    this._roadmapStatus.set('ready');
    this.selection?.select(courseCohortId, roadmapId);
  }

  /**
   * Opens the course only if it is not the one already open: lets several widgets of one page ask
   * for the same course without each one clearing and refetching the roadmap.
   */
  ensureOpen(courseCohortId: string): void {
    if (this._hasOpened() && this._courseCohortId() === courseCohortId) return;
    this.open(courseCohortId);
  }

  /**
   * Brings the units of the open course in line with the sections of Courses (HU-37, T-37.2).
   * The answer is the roadmap already reconciled, so it replaces the open one without a second
   * read. A failure is not a toast: the editor shows it above the units, with a retry.
   *
   * @param options.quiet the editor syncs on its own when it opens: no success toast, and a 404
   *   (sync turned off or no units in Courses yet) is not an error, there was just nothing to do.
   * @param onDone runs once the sync answered and the roadmap is in memory, so the caller can look
   *   up a section it just created in Courses. It never runs when the sync is skipped or fails.
   *
   * A sync asked while another one runs is not dropped: the running one may have read Courses
   * before the change that asked for this one (a subsection hidden right after the page opened
   * would stay visible in the student's world). It runs once more when the running one answers,
   * with every request asked meanwhile folded into that single follow-up.
   */
  syncSections(options: SectionSyncOptions = {}): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      options.onError?.();
      return;
    }
    // The endpoint reconciles every COURSE roadmap but returns the primary one. Never replace
    // an open secondary roadmap with that response; re-read the selected roadmap instead.
    const selectedRoadmapId = this._roadmapId();
    if (selectedRoadmapId && !options.includeSecondary) {
      options.onError?.();
      return;
    }
    if (this._sectionSync().status === 'syncing') {
      this.queuedSyncs.push(options);
      return;
    }
    this._sectionSync.set({ status: 'syncing' });
    this.port.syncSections(courseCohortId).subscribe({
      next: roadmap => {
        if (this.courseCohortId() !== courseCohortId) return;
        if (this._roadmapId() !== selectedRoadmapId) {
          this._sectionSync.set({ status: 'idle' });
          options.onError?.();
          this.runQueuedSyncs();
          return;
        }
        if (selectedRoadmapId) {
          // The sync is not over until the secondary roadmap is read again: a queued sync sent
          // meanwhile would race that read. Still 'syncing', so requests asked now queue too.
          // `reload` always answers one of the two callbacks (a newer read fails the older one).
          const settle = (done?: () => void): void => {
            if (this.courseCohortId() !== courseCohortId) return;
            this._sectionSync.set({ status: 'idle' });
            done?.();
            this.runQueuedSyncs();
          };
          this.reloadConfirmed(
            () => settle(options.onOk),
            () => settle(options.onError),
          );
          return;
        }
        this._retiredUnits.set(
          retiredUnitsAfterSync(this._roadmap(), roadmap, this._retiredUnits()),
        );
        this._roadmap.set(roadmap);
        this._roadmapMissing.set(false);
        this._roadmapDenied.set(null);
        this._roadmapStatus.set('ready');
        this._sectionSync.set({ status: 'idle' });
        if (!options.quiet) this.feedback.ok(this.i18n.t('roadmapStore.syncOk'));
        options.onOk?.();
        this.runQueuedSyncs();
      },
      error: (err: unknown) => {
        if (this.courseCohortId() !== courseCohortId) return;
        const traceId = traceIdOf(err);
        if (traceId) {
          this.logger.error('Courses unit sync was rejected with a trace id', {
            courseCohortId,
            status: statusOf(err),
            traceId,
          });
        }
        this._sectionSync.set(
          options.quiet && isNotFound(err) ? { status: 'idle' } : syncFailure(this.i18n, err),
        );
        options.onError?.();
        this.runQueuedSyncs();
      },
    });
  }

  /** Runs the syncs asked while one was running as one follow-up sync (see `syncSections`). */
  private runQueuedSyncs(): void {
    const queued = this.queuedSyncs;
    if (queued.length === 0) return;
    this.queuedSyncs = [];
    this.syncSections({
      // One follow-up answers them all: if any caller wanted the success toast, it is shown
      // (once), since that caller would otherwise lose it; quiet callers just see it too.
      quiet: queued.every(request => request.quiet),
      includeSecondary: queued.some(request => request.includeSecondary),
      onOk: () => queued.forEach(request => request.onOk?.()),
      onError: () => queued.forEach(request => request.onError?.()),
    });
  }

  /** Another course opened: the syncs queued for the previous one no longer apply. */
  private dropQueuedSyncs(): void {
    const queued = this.queuedSyncs;
    this.queuedSyncs = [];
    queued.forEach(request => request.onError?.());
  }

  /** Closes the notice of the units retired in Courses (HU-37, T-37.3). */
  dismissRetiredUnits(): void {
    this._retiredUnits.set([]);
  }

  /**
   * Reads from Courses the files the units of the open roadmap can link (HU-04, T-04.3). A
   * failure is not a toast: the editor shows it next to the selector, with a retry.
   */
  loadMaterials(): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) return;
    const sections = withSubsections(this.sections()).map(
      ({ id, name, courseSectionId, parentSectionId }): MaterialSection => ({
        id,
        name,
        courseSectionId,
        parentSectionId,
      }),
    );
    // A newer read (another course, or another retry) wins: the previous request is cancelled,
    // so its late answer never overwrites the materials on screen.
    this.materialsRequest?.unsubscribe();
    const request = ++this.materialsSeq;
    const stale = (): boolean =>
      request !== this.materialsSeq || this.courseCohortId() !== courseCohortId;
    this._materialsStatus.set('loading');
    this.materialsRequest = this.port
      .listSectionMaterials(courseCohortId, sections)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: materials => {
          if (stale()) return;
          this._materials.set(materials);
          this._materialsStatus.set('ready');
        },
        error: (error: unknown) => {
          this.logger.error('Roadmap materials load failed', {
            status: statusOf(error),
            code: codeOf(error),
            traceId: traceIdOf(error),
          });
          if (stale()) return;
          this._materialsStatus.set('error');
        },
      });
  }

  /** Materials the editor can offer for the content nodes of a unit. */
  materialChoicesOf(sectionId: string): MaterialChoices {
    const status = this._materialsStatus();
    if (status === 'idle' || status === 'loading') return { status: 'loading', materials: [] };
    if (status === 'error') return { status: 'error', materials: [] };
    const unit = this._materials()[sectionId];
    if (!unit?.matched) return { status: 'unmatched', materials: [] };
    return { status: 'ready', materials: unit.materials };
  }

  /** Title Courses gives to a linked material; undefined while unknown or no longer listed. */
  materialTitle(sectionId: string, contentId: string): string | undefined {
    return this._materials()[sectionId]?.materials.find(m => m.contentId === contentId)?.title;
  }

  /**
   * Re-reads the open course. A course without roadmap (404) leaves it empty (`null`), and a
   * late answer for a course that is no longer open is ignored.
   */
  reload(onConfirmed?: () => void, onFailed?: () => void): void {
    if (this.reorderQueues.size > 0) {
      onFailed?.();
      this.reloadAfterReorder = true;
      return;
    }
    this.reloadAfterReorder = false;
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onFailed?.();
      return;
    }
    // Only the latest request counts: switching groups (or courses) quickly cancels the previous
    // one, so an answer for group A arriving after B was chosen never paints A's units (T-33.1).
    // A late answer for another course or for another picked roadmap is ignored too (T-57.3).
    this.reloadRequest?.unsubscribe();
    this.pendingReloadFailure?.();
    this.pendingReloadFailure = onFailed;
    const request = ++this.reloadSeq;
    const roadmapId = this._roadmapId();
    const stale = (): boolean =>
      request !== this.reloadSeq ||
      this.courseCohortId() !== courseCohortId ||
      this._roadmapId() !== roadmapId;
    const groupId = this._chosenGroupId() ?? undefined;
    // Every screen that opens the store shows the outcome in place: the group picker, the course
    // without roadmap (404, expected) or the error with a retry. A toast would repeat it (T-33.1).
    this.reloadRequest = this.port
      .getRoadmap(courseCohortId, groupId, { quiet: true })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: r => {
          if (stale()) return;
          this._groupSelection.set(r.groupSelection ?? null);
          this._roadmap.set(r);
          this._roadmapMissing.set(false);
          this._roadmapDenied.set(null);
          this._roadmapStatus.set('ready');
          this.pendingReloadFailure = undefined;
          onConfirmed?.();
        },
        error: (err: unknown) => {
          if (stale()) return;
          this.pendingReloadFailure = undefined;
          if (onFailed) {
            onFailed();
            return;
          }
          this._roadmap.set(null);
          const choices = groupChoicesOf(err);
          if (choices) {
            this._groupSelection.set({ availableGroups: choices, selectedGroupId: null });
            this._roadmapMissing.set(false);
            this._roadmapDenied.set(null);
            this._roadmapStatus.set('group-required');
            return;
          }
          this._roadmapMissing.set(isMissingRoadmap(err));
          this._roadmapDenied.set(denialOf(err));
          this._roadmapStatus.set(isMissingRoadmap(err) ? 'missing' : 'error');
        },
      });
  }

  /** Re-read the authoritative graph before acknowledging a graph-editor command. */
  reloadConfirmed(onConfirmed: () => void, onFailed: () => void): void {
    this.reload(onConfirmed, onFailed);
  }

  /**
   * Reads the roadmap and the progress with another group of the student (HU-44, T-33.1). The
   * XP is the cohort's, so it stays; the units are the ones open for that group.
   */
  selectGroup(groupId: string): void {
    if (!groupId || groupId === this.selectedGroupId()) return;
    this._chosenGroupId.set(groupId);
    this._roadmapStatus.set('loading');
    this.reload();
  }

  /**
   * Staff only: reads the open roadmap with just the units one commission sees, so a course with
   * a single roadmap can still be looked at per commission. The backend keeps the hidden units for
   * the teacher. `null` goes back to the whole roadmap. The current roadmap stays on screen while
   * the filtered one loads, and every later reload keeps the filter until it is cleared.
   */
  filterByGroup(groupId: string | null): void {
    // The «all commissions» option of the picker is an empty string: it means no filter.
    const next = groupId === '' ? null : groupId;
    if (next === this._chosenGroupId()) return;
    this._chosenGroupId.set(next);
    if (this.courseCohortId()) this.reload();
  }

  /**
   * `onOk` closes the form that triggered the mutation — only when the save was
   * confirmed. That way an error leaves the form open with what the teacher typed, instead
   * of discarding it (05 §6: "do not lose the user's change in the form/canvas").
   */
  /**
   * Creates a unit (section) at `position` (`__start`, the id of the unit to follow, or `__end`).
   * The created section goes to `onOk`, so the caller can chain its unit rules.
   */
  addSection(
    dto: NewSection,
    position = '__end',
    onOk: (section: Section) => void = noop,
    onError: () => void = noop,
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError();
      return;
    }
    const siblings = dto.parentSectionId
      ? (this.sectionById(dto.parentSectionId)?.subsections ?? [])
      : this.sections();
    const sortOrder = this.sectionSortOrder(
      [...siblings].sort((left, right) => left.order - right.order),
      position,
    );
    this.port.addSection(courseCohortId, dto, sortOrder).subscribe({
      next: created => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.sectionAdded'));
        onOk(created);
      },
      error: err => {
        this.feedback.error(this.message(err, this.i18n.t('roadmapStore.sectionAddFailed')));
        onError();
      },
    });
  }

  /** `sort_order` a new unit lands at, from the chosen position (`sort_order` may have gaps). */
  private sectionSortOrder(sections: Section[], position: string): number {
    const lastOrder = (): number =>
      sections.length ? (sections[sections.length - 1].order ?? sections.length) + 1 : 1;
    if (position === '__start') return sections.length ? (sections[0].order ?? 1) : 1;
    if (position === '__end') return lastOrder();
    const after = sections.findIndex(section => section.id === position);
    if (after < 0) return lastOrder();
    return (sections[after].order ?? after + 1) + 1;
  }

  editSection(
    sectionId: string,
    dto: NewSection,
    onOk: () => void = noop,
    onError: () => void = noop,
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError();
      return;
    }
    this.port.updateSection(courseCohortId, sectionId, dto).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.sectionSaved'));
        onOk();
      },
      error: err => {
        this.feedback.error(this.message(err, this.i18n.t('roadmapStore.sectionSaveFailed')));
        onError();
      },
    });
  }

  /** Changes visibility on an OWN roadmap section; Courses-backed sections cannot use this API. */
  updateSectionVisibility(
    sectionId: string,
    isVisible: boolean,
    onOk: () => void = noop,
    onError: (error: unknown) => void = noop,
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError(undefined);
      return;
    }
    this.port.updateSectionVisibility(courseCohortId, sectionId, isVisible).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.sectionSaved'));
        onOk();
      },
      error: error => {
        this.feedback.error(this.message(error, this.i18n.t('roadmapStore.sectionSaveFailed')));
        onError(error);
      },
    });
  }

  removeSection(sectionId: string, onOk: () => void = noop, onError: () => void = noop): void {
    // The unit takes its nodes with it: deleting it cannot remove the last recovery node either. This counts
    // every RECOVERY node, empty ones included, because that is what the backend counts when it decides;
    // editing a node uses the stricter «way back» rule (a node with a challenge) on purpose.
    const removed = this.sectionById(sectionId)?.activities ?? [];
    const recoveries = withSubsections(this.sections())
      .flatMap(section => section.activities)
      .filter(isRecoveryNode);
    const keepsOne = recoveries.some(
      recovery => !removed.some(activity => activity.id === recovery.id),
    );
    if (removed.some(activity => activity.livesPolicy === 'RECOVERY') && !keepsOne) {
      this.feedback.error(this.i18n.t('roadmapStore.lastRecoveryNode'));
      onError();
      return;
    }
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError();
      return;
    }
    this.port.removeSection(courseCohortId, sectionId).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.sectionRemoved'));
        onOk();
      },
      error: err => {
        this.feedback.error(this.message(err, this.i18n.t('roadmapStore.sectionRemoveFailed')));
        onError();
      },
    });
  }

  moveSection(sectionId: string, direction: 'up' | 'down'): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) return;
    this.port.moveSection(courseCohortId, sectionId, direction).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.orderSaved'));
      },
      error: err =>
        this.feedback.error(this.message(err, this.i18n.t('roadmapStore.sectionMoveFailed'))),
    });
  }

  reorderSections(orderedIds: string[], onOk: () => void = noop, onError: () => void = noop): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError();
      return;
    }
    this.port.reorderSections(courseCohortId, orderedIds).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.orderSaved'));
        onOk();
      },
      error: err => {
        this.feedback.error(this.message(err, this.i18n.t('roadmapStore.sectionMoveFailed')));
        onError();
      },
    });
  }

  /** A unit or one of its subsections (HU-58), by id. */
  sectionById(sectionId: string): Section | undefined {
    return withSubsections(this.sections()).find(u => u.id === sectionId);
  }

  /**
   * Unit or zone of the open roadmap that a Courses section became (HU-36, HU-58). Zones hold
   * their own nodes at any depth, so the lookup covers the whole tree. The anchor is the
   * Courses id when the backend sends it (`courseSectionId`); otherwise the name, which the
   * sync keeps equal to its section. Undefined when nothing matches or more than one does, so a
   * wrong section is never guessed.
   */
  unitOfCourseSection(sectionTitle: string, courseSectionId?: string): Section | undefined {
    const sections = withSubsections(this.sections());
    if (courseSectionId) {
      const anchored = sections.filter(section => section.courseSectionId === courseSectionId);
      if (anchored.length > 0) return anchored.length === 1 ? anchored[0] : undefined;
    }
    const name = sectionTitle.trim().toLowerCase();
    const named = sections.filter(section => section.name.trim().toLowerCase() === name);
    return named.length === 1 ? named[0] : undefined;
  }

  addActivity(
    sectionId: string,
    dto: NewActivity,
    onOk: () => void = noop,
    callbacks: {
      onCreated?: (id: string) => void;
      onCreatedDetails?: (created: CreatedActivity) => void;
      onPartialCreated?: (created: CreatedActivity, error: unknown) => void;
      onError?: (error: unknown) => void;
      rule?: RuleGroup;
      sortOrder?: number;
    } = {},
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      callbacks.onError?.(undefined);
      return;
    }
    // A recovery node has no prerequisites, whichever flow creates it.
    const rule = dto.livesPolicy === 'RECOVERY' ? undefined : callbacks.rule;
    this.port.addActivity(courseCohortId, sectionId, dto, callbacks.sortOrder, rule).subscribe({
      next: created => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.nodeAdded'));
        onOk();
        callbacks.onCreated?.(created.id);
        callbacks.onCreatedDetails?.({
          id: created.id,
          sectionId: created.sectionId ?? sectionId,
          sortOrder: created.sortOrder,
          activity: created,
        });
      },
      error: (err: unknown) => {
        if (isContentLinkFailure(err)) {
          // The node exists: show it and close the form, so saving again does not duplicate it.
          this.reload();
          this.feedback.error(this.partialMessage(err, 'roadmapStore.linkFailedOnCreate'));
          onOk();
          if (typeof err === 'object' && err !== null && 'createdActivity' in err) {
            const created = err.createdActivity as Activity;
            callbacks.onPartialCreated?.(
              {
                id: created.id,
                sectionId: created.sectionId ?? sectionId,
                sortOrder: created.sortOrder,
                activity: created,
              },
              err,
            );
          } else callbacks.onError?.(err);
          return;
        }
        this.feedback.error(this.message(err, this.i18n.t('roadmapStore.nodeAddFailed')));
        callbacks.onError?.(err);
      },
    });
  }

  /**
   * Adds a node at the end of its unit without prerequisites: the teacher asks for them, and a
   * node that has none opens as soon as it exists. An optional or recovery node is skipped when
   * the node that follows is re-chained, because it can never be a prerequisite.
   */
  addActivityAfterPrevious(
    sectionId: string,
    dto: NewActivity,
    onOk: (created?: Activity) => void = noop,
    onError: (error?: unknown) => void = noop,
    options: AddActivityOptions = {},
  ): void {
    this.addActivityAt(sectionId, dto, '__end', onOk, onError, undefined, options);
  }

  /**
   * Adds a node to a position of its unit and keeps the linear order: `position` is `__start`,
   * `__end` or the id of the node it goes after. The new node is born with the rule it is given,
   * or without prerequisites when it has none, and the next node that can own a rule requires the
   * new one (preserving its prerequisite mode and any other prerequisites, replacing the previous
   * node), so the unit still unlocks in order unless the teacher sets other rules. Optional and
   * recovery nodes are skipped on both sides: neither can be a prerequisite, and a recovery node
   * can own no rule either. The node is appended first and then moved to its index. If a rule
   * cannot be saved the node stays (it is shown and the form closes) and the teacher is told, so
   * saving again does not duplicate it.
   *
   * `rule` is the unlock rule the teacher built for the new node («Prerrequisitos»). It travels in
   * the create with `dto.available`, so the node is born with its rule and its availability or not
   * at all. Without a rule the node has no prerequisites: the unit order is not imposed on it. The
   * node that follows is re-chained either way. A recovery node is the exception: it has no
   * prerequisites and cannot be one, so its rule is never sent.
   * `onOk` receives the created node. With `options.silent` the success is not toasted.
   */
  addActivityAt(
    sectionId: string,
    dto: NewActivity,
    position: string,
    onOk: (created?: Activity) => void = noop,
    onError: (error?: unknown) => void = noop,
    rule?: RuleGroup,
    options: AddActivityOptions = {},
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError();
      return;
    }
    // Boundary nodes are the system's: they never anchor a rule or receive one.
    const activities = (this.sectionById(sectionId)?.activities ?? []).filter(isEditableActivity);
    const total = activities.length;
    // A recovery node only opens when the student has no lives left, so it never blocks the unit
    // order: the node after it is chained to the last node before it that can be a prerequisite.
    const recovery = dto.livesPolicy === 'RECOVERY';
    const blockableBefore = (index: number): string | undefined => {
      for (let i = index; i >= 0; i--) {
        if (canBePrerequisite(activities[i])) return activities[i].id;
      }
      return undefined;
    };
    // A recovery node can have no prerequisites either, so the next node that keeps the unit order
    // is the first following one that can own a rule.
    const ruleOwnerAfter = (index: number): Activity | undefined => {
      for (let i = index + 1; i < activities.length; i++) {
        if (activities[i].livesPolicy !== 'RECOVERY') return activities[i];
      }
      return undefined;
    };
    // Insert by the neighbors' own order (`sort_order` may have gaps after a delete), not by index.
    let targetOrder: number;
    let previousId: string | undefined;
    let nextId: string | undefined;
    let nextActivity: Activity | undefined;
    if (position === '__start') {
      targetOrder = total ? sortOrderOf(activities[0], 0) : 1;
      nextActivity = ruleOwnerAfter(-1);
      nextId = nextActivity?.id;
    } else if (position === '__end') {
      targetOrder = total ? sortOrderOf(activities[total - 1], total - 1) + 1 : 1;
      previousId = blockableBefore(total - 1);
    } else {
      const after = activities.findIndex(activity => activity.id === position);
      if (after < 0) {
        targetOrder = total ? sortOrderOf(activities[total - 1], total - 1) + 1 : 1;
        previousId = blockableBefore(total - 1);
      } else {
        targetOrder = sortOrderOf(activities[after], after) + 1;
        previousId = blockableBefore(after);
        nextActivity = ruleOwnerAfter(after);
        nextId = nextActivity?.id;
      }
    }

    const nextMode = nextActivity ? prerequisiteModeOf(nextActivity) : 'AND';
    const nextCurrentPrereqs = nextId ? prerequisitesOf(this.connections(), nextId) : [];

    // The teacher's own rule is the node's only rule: without one the node starts with no
    // prerequisites, since the unit order is no longer imposed on it. It travels in the create with
    // `available`, in one transaction: a node that has to wait is never startable without its
    // prerequisites.
    const ownRule = recovery
      ? undefined
      : rule
        ? needsRuleTree(rule) || rule.operands.length > 0
          ? rule
          : undefined
        : undefined;

    // With `awaitReload` the caller continues only after the list is fresh; otherwise it continues
    // right away, as it always did.
    const reloadThen = (done: () => void): void => {
      if (!options.awaitReload) {
        this.reload();
        done();
        return;
      }
      let called = false;
      const once = (): void => {
        if (called) return;
        called = true;
        done();
      };
      this.reload(once, once);
    };

    // The backend inserts at `sort_order` and shifts the following nodes, so one request is enough
    // (no step-by-step moves) and the position is exactly the one the teacher picked.
    this.port
      .addActivity(courseCohortId, sectionId, dto, targetOrder, ownRule)
      .pipe(
        switchMap(created => {
          const rules: Observable<unknown>[] = [];
          // A recovery node has no prerequisites of its own and cannot be one either, so the
          // following node is never re-chained to it. The created node's own rule already travelled
          // in the create, so only the node after it may need a follow-up request.
          if (!recovery && canBePrerequisite(created)) {
            const nextCombined = nextActivity && combinedRuleOf(nextActivity);
            if (nextId && nextCombined) {
              // A rule with groups is never flattened: the new node takes the place of the previous
              // one inside it, and a rule that did not name the previous one stays as it is.
              if (previousId && ruleLeaves(nextCombined).includes(previousId)) {
                rules.push(
                  this.port.updateRuleTree(
                    courseCohortId,
                    nextId,
                    replaceElement(nextCombined, previousId, created.id),
                  ),
                );
              }
            } else if (nextId) {
              const nextPrereqs =
                previousId && nextCurrentPrereqs.includes(previousId)
                  ? nextCurrentPrereqs.map(id => (id === previousId ? created.id : id))
                  : [created.id, ...nextCurrentPrereqs];
              rules.push(
                this.port.updateRules(courseCohortId, nextId, nextMode, [...new Set(nextPrereqs)]),
              );
            }
          }
          // An empty list is sent too: it means "no item", while leaving the field out means no
          // override, which the Motor reads as every item allowed.
          if (dto.allowedItemEffects !== undefined && dto.allowedItemEffects !== null) {
            rules.push(
              this.port.updateItemEffects(courseCohortId, created.id, dto.allowedItemEffects).pipe(
                catchError((err: unknown) => {
                  this.feedback.error(
                    this.message(err, this.i18n.t('roadmapStore.itemEffectsFailed')),
                  );
                  return of(undefined);
                }),
              ),
            );
          }
          // The AI flag has its own endpoint; a backend that does not offer it yet must not undo
          // the node that was just created.
          if (dto.usesAi !== undefined) {
            rules.push(
              this.port
                .updateAiUsage(courseCohortId, created.id, dto.usesAi, nodeAiModeOf(dto))
                .pipe(
                  map((): unknown => undefined),
                  catchError((err: unknown) => {
                    this.feedback.error(
                      this.i18n.t(
                        isAiEndpointUnavailable(err)
                          ? 'roadmapStore.aiNotSupported'
                          : 'roadmapStore.aiFailed',
                      ),
                    );
                    return of(undefined);
                  }),
                ),
            );
          }
          const chain = rules.length
            ? forkJoin(rules).pipe(
                map(() => true),
                catchError((error: unknown) => {
                  this.feedback.error(
                    this.partialMessage(error, 'roadmapStore.nodeAddedUnchained'),
                  );
                  return of(false);
                }),
              )
            : of(true);
          return chain.pipe(map(chained => ({ chained, created })));
        }),
      )
      .subscribe({
        next: ({ chained, created }) => {
          reloadThen(() => {
            if (chained && !options.silent) this.feedback.ok(this.i18n.t('roadmapStore.nodeAdded'));
            onOk(created);
          });
        },
        error: err => {
          if (isContentLinkFailure(err)) {
            reloadThen(() => {
              this.feedback.error(this.partialMessage(err, 'roadmapStore.linkFailedOnCreate'));
              onOk();
            });
            return;
          }
          this.feedback.error(this.message(err, this.i18n.t('roadmapStore.nodeAddFailed')));
          onError(err);
        },
      });
  }

  /** Saves the node and its independently persisted settings in order. */
  saveNodeEdit(
    sectionId: string,
    current: Activity,
    dto: NewActivity,
    changes: {
      available?: boolean;
      usesAi?: boolean | null;
      aiMode?: AiMode | null;
      agentLevel?: AgentLevel | null;
      allowedItemEffects?: ItemEffect[] | null;
      ruleIds?: string[];
      ruleMode?: PrerequisiteMode;
      rule?: RuleGroup;
    },
    onOk: () => void,
    onError: (error: unknown) => void,
    options: {
      inlineError?: boolean;
      /** The screen says the success itself, once its whole flow is saved. */
      silent?: boolean;
      onInlineError?: (error: unknown) => void;
      onTurnOffError?: (error: unknown) => void;
    } = {},
  ): void {
    const id = current.id;
    const saveAi = (): void => {
      const next = changes.usesAi === undefined ? (current.usesAi ?? null) : changes.usesAi;
      // A caller that sends no mode leaves the one the node has.
      const mode = nodeAiModeOf({
        usesAi: next,
        ...(changes.aiMode === undefined
          ? { aiMode: current.aiMode, agentLevel: current.agentLevel }
          : { aiMode: changes.aiMode, agentLevel: changes.agentLevel }),
      });
      // The mode travels with the flag, so a changed mode on a node that keeps using the AI is
      // also a change.
      const sameMode =
        !next ||
        (mode.aiMode === (current.aiMode ?? null) &&
          mode.agentLevel === (current.agentLevel ?? null));
      if (next === (current.usesAi ?? null) && sameMode) onOk();
      else this.updateAiUsage(id, next, onOk, onError, mode);
    };
    const saveEffects = (): void => {
      const effects = changes.allowedItemEffects;
      const previous = current.allowedItemEffects ?? ITEM_EFFECTS;
      // A node that inherits and picks a list sets an override even when the list is every effect:
      // its challenge may allow fewer, so «all» is not the same as «inherit».
      if (
        effects === undefined ||
        (effects === null && current.allowedItemEffects == null) ||
        (effects !== null &&
          current.allowedItemEffects != null &&
          effects.length === previous.length &&
          effects.every(effect => previous.includes(effect)))
      )
        saveAi();
      else this.updateItemEffects(id, effects, saveAi, onError);
    };
    const saveRules = (): void => {
      if (dto.livesPolicy === 'RECOVERY' || changes.ruleIds === undefined) return saveEffects();
      this.saveRules(
        id,
        {
          mode: changes.ruleMode ?? 'AND',
          prerequisiteIds: [...changes.ruleIds],
          ...(changes.rule ? { rule: changes.rule } : {}),
        },
        saveEffects,
        options.onInlineError ?? onError,
        { inlineError: options.inlineError },
      );
    };
    const saveAvailability = (): void => {
      if (changes.available === undefined || changes.available === (current.available ?? true))
        saveRules();
      else if (!changes.available)
        this.turnOff(id, saveRules, options.onTurnOffError ?? onError, {
          silent: options.inlineError,
          inlineError: options.inlineError,
        });
      else this.updateAvailability(id, true, saveRules, onError);
    };
    // A recovery node's rules are cleared by editActivity itself, before the node is saved.
    this.editActivity(sectionId, id, dto, saveAvailability, options.onInlineError ?? onError, {
      inlineError: options.inlineError,
      silent: options.silent,
    });
  }

  /**
   * Saves the name and the text of a unit's start or end node (HU-64). With `inlineError` a failure
   * is left to the screen, which shows it next to its form.
   */
  editBoundaryText(
    sectionId: string,
    activityId: string,
    text: BoundaryText,
    onOk: () => void = noop,
    onError: (err: unknown) => void = noop,
    options: SaveFailureOptions = {},
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError(undefined);
      return;
    }
    this.port.updateBoundaryText(courseCohortId, sectionId, activityId, text).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.nodeSaved'));
        onOk();
      },
      error: err => {
        this.reportFailure(err, 'roadmapStore.nodeSaveFailed', options);
        onError(err);
      },
    });
  }

  /** Creates again the start and the end the teacher deleted from a unit (HU-64). */
  restoreBoundaries(
    sectionId: string,
    onOk: () => void = noop,
    onError: (err: unknown) => void = noop,
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError(undefined);
      return;
    }
    this.port.restoreBoundaries(courseCohortId, sectionId).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.boundariesRestored'));
        onOk();
      },
      error: err => {
        this.feedback.error(this.message(err, this.i18n.t('roadmapStore.boundariesRestoreFailed')));
        onError(err);
      },
    });
  }

  /**
   * Saves the edit of a node. With `inlineError` a plain failure is left to the screen; a node
   * saved without its material, or a last recovery node that cannot stop being one, still says so
   * in a toast, since neither is a failed save. With `silent` the success is not toasted: the screen
   * says it once its whole flow is saved.
   */
  editActivity(
    sectionId: string,
    activityId: string,
    dto: NewActivity,
    onOk: () => void = noop,
    onError: (err: unknown) => void = noop,
    options: SaveFailureOptions & { silent?: boolean } = {},
  ): void {
    // The last recovery node cannot stop being one: the course would lose its only way back.
    if (this.isLastRecoveryWayBack(activityId) && dto.livesPolicy !== 'RECOVERY') {
      this.feedback.error(this.i18n.t('roadmapStore.lastRecoveryNode'));
      onError(undefined);
      return;
    }
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError(undefined);
      return;
    }
    const before = activitiesOf(this.sections()).find(activity => activity.id === activityId);
    // A recovery node can own no rule and cannot be a prerequisite. The backend refuses the edit
    // while other nodes still require it, so the rules that mention it are removed first; then the
    // node is saved with the new profile.
    const cleanup =
      dto.livesPolicy === 'RECOVERY' && this.recoveryCleanupNeeded(activityId, before);
    // Every rule the cleanup is about to change, as it is now: if the node is then not saved, they
    // are put back, so a failed save leaves the roadmap as it was.
    const touched = cleanup ? this.recoveryRulesSnapshot(activityId, before) : [];
    const failWithRestore = (err: unknown): void =>
      this.restoreRules(courseCohortId, touched, () => onError(err));
    const update = (): void => {
      this.port.updateActivity(courseCohortId, sectionId, activityId, dto).subscribe({
        next: saved => {
          // An edit with nothing to write comes back as the node already on screen: it was not
          // saved, so there is nothing to re-read nor to confirm. The caller still closes its save.
          if (before && sameData(saved, before) && !cleanup) {
            onOk();
            return;
          }
          this.reload();
          if (!options.silent) this.feedback.ok(this.i18n.t('roadmapStore.nodeSaved'));
          onOk();
        },
        error: err => {
          if (isContentLinkFailure(err)) {
            // The rest of the edit is stored: show it. The form stays open to pick the material again.
            // The node is saved as a recovery one, so the rules it cleared are not put back.
            this.reload();
            this.feedback.error(this.partialMessage(err, 'roadmapStore.linkFailedOnEdit'));
            onError(err);
            return;
          }
          this.reportFailure(err, 'roadmapStore.nodeSaveFailed', options);
          failWithRestore(err);
        },
      });
    };
    if (!cleanup) {
      update();
      return;
    }
    this.clearRecoveryRules(activityId, update, err => {
      this.feedback.error(this.message(err, 'roadmapStore.recoveryRulesFailed'));
      // Some of the clears may have gone through: they are put back too.
      failWithRestore(err);
    });
  }

  /**
   * The rules a recovery cleanup changes, as they are now: the node's own one and those of the
   * other nodes that require it, each with its tree or its flat rule.
   */
  private recoveryRulesSnapshot(
    activityId: string,
    before: Activity | undefined,
  ): { nodeId: string; rule: RuleGroup }[] {
    const snapshot: { nodeId: string; rule: RuleGroup }[] = [];
    if (before)
      snapshot.push({ nodeId: activityId, rule: savedNodeRuleOf(before, this.connections()) });
    for (const other of withSubsections(this.sections()).flatMap(section => section.activities)) {
      if (other.id === activityId) continue;
      const rule = combinedRuleOf(other);
      const flat = prerequisitesOf(this.connections(), other.id);
      const inTree = !!rule && ruleLeaves(rule).includes(activityId);
      if (!inTree && !flat.includes(activityId)) continue;
      snapshot.push({ nodeId: other.id, rule: savedNodeRuleOf(other, this.connections()) });
    }
    return snapshot;
  }

  /**
   * Puts back the rules a failed recovery save had already changed, then runs `done`. When they
   * cannot be put back, says so: the teacher has to add them again.
   */
  private restoreRules(
    courseCohortId: string,
    rules: readonly { nodeId: string; rule: RuleGroup }[],
    done: () => void,
  ): void {
    if (rules.length === 0) {
      done();
      return;
    }
    forkJoin(
      rules.map(({ nodeId, rule }) => this.port.updateRuleTree(courseCohortId, nodeId, rule)),
    ).subscribe({
      next: () => {
        this.reload();
        done();
      },
      error: () => {
        this.reload();
        this.feedback.error(this.i18n.t('roadmapStore.recoveryRuleNotRestored'));
        done();
      },
    });
  }

  /**
   * Whether a recovery node still carries rules a legacy edit left behind: its own, or the rules
   * of other nodes that require it. A recovery node may have none of those.
   */
  private recoveryCleanupNeeded(activityId: string, before: Activity | undefined): boolean {
    // A flat rule lives only in the connections; the tree lives in the activity.
    if (prerequisitesOf(this.connections(), activityId).length > 0) return true;
    const ownTree = before ? combinedRuleOf(before) : undefined;
    // A minimum XP is a requirement too, even with no element: the roadmap refuses it on a recovery.
    if (ownTree && (ruleLeaves(ownTree).length > 0 || hasMinXp(ownTree))) return true;
    return withSubsections(this.sections()).some(other => {
      if (other.id === activityId) return false;
      const rule = combinedRuleOf(other);
      return (
        prerequisitesOf(this.connections(), other.id).includes(activityId) ||
        (!!rule && ruleLeaves(rule).includes(activityId))
      );
    });
  }

  /**
   * Removes the rules that a recovery node cannot keep: its own prerequisites and every reference
   * to it as a prerequisite of another node. The backend refuses the profile change while those
   * references exist, so this runs before the node update. The tree body is used for both cases:
   * the backend accepts it for a flat rule too, and the flat rules request is refused (400).
   */
  private clearRecoveryRules(
    activityId: string,
    onOk: () => void,
    onError: (err: unknown) => void,
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError(undefined);
      return;
    }
    const requests: Observable<unknown>[] = [
      this.port.updateRuleTree(courseCohortId, activityId, { op: 'AND', operands: [] }),
    ];
    for (const other of withSubsections(this.sections()).flatMap(section => section.activities)) {
      if (other.id === activityId) continue;
      const rule = combinedRuleOf(other);
      const flat = prerequisitesOf(this.connections(), other.id);
      const inTree = !!rule && ruleLeaves(rule).includes(activityId);
      if (!inTree && !flat.includes(activityId)) continue;
      const repaired = inTree
        ? withoutElement(rule, activityId)
        : {
            op: other.prerequisiteMode ?? 'AND',
            operands: flat.filter(id => id !== activityId).map(id => ({ elementId: id })),
          };
      requests.push(this.port.updateRuleTree(courseCohortId, other.id, repaired));
    }
    forkJoin(requests).subscribe({ next: onOk, error: onError });
  }

  /**
   * Whether this node is the only recovery one of the roadmap. Turning it into something else, or
   * removing its unit, would leave a student without lives with no way back, so both are refused.
   * Removing the node itself is the teacher's call: they may not want lives to come back.
   * Every recovery node counts, empty or not, because the backend counts them all.
   */
  isLastRecoveryNode(activityId: string): boolean {
    const recoveries = withSubsections(this.sections())
      .flatMap(section => section.activities)
      .filter(isRecoveryNode);
    return recoveries.length === 1 && recoveries[0]?.id === activityId;
  }

  /**
   * Whether this node is the only one that gives a student a way back: the last recovery node, or
   * the only one with a challenge when empty ones remain. The backend only counts the first case,
   * so the second is kept here: turning it into something else would leave no way back.
   */
  isLastRecoveryWayBack(activityId: string): boolean {
    if (this.isLastRecoveryNode(activityId)) return true;
    const usable = withSubsections(this.sections())
      .flatMap(section => section.activities)
      .filter(activity => isRecoveryNode(activity) && !!activity.challengeId);
    return usable.length === 1 && usable[0]?.id === activityId;
  }

  /**
   * Top-level units without a recovery node that can be taken. The rule is per unit, so every
   * unit gives a student without lives a way back; a roadmap still loading, empty or archived has
   * nothing to warn about.
   */
  readonly sectionsMissingRecovery = computed<readonly Section[]>(() => {
    const roadmap = this.roadmap();
    if (!roadmap || roadmap.archived || roadmap.sections.length === 0) return [];
    return this.sections().filter(
      section =>
        !section.activities.some(
          activity => activity.livesPolicy === 'RECOVERY' && !!activity.challengeId,
        ),
    );
  });

  /**
   * Whether the roadmap has at least one challenge a failed attempt can cost a life on. Until it
   * does, a recovery node has nothing to recover and the warning stays out of the way.
   */
  readonly hasLifeSpendingChallenge = computed(() =>
    withSubsections(this.sections()).some(section => section.activities.some(spendsLives)),
  );

  /**
   * Whether the open roadmap still owes the teacher a recovery node in some unit, once the roadmap
   * has a challenge that can spend a life. The list itself keeps every unit: the warning asks for
   * one recovery node per unit, not only in the units that already have a challenge.
   */
  readonly needsRecoveryNode = computed(
    () => this.hasLifeSpendingChallenge() && this.sectionsMissingRecovery().length > 0,
  );

  removeActivity(
    sectionId: string,
    activityId: string,
    onOk: () => void = noop,
    onError: (error: unknown) => void = noop,
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError(undefined);
      return;
    }
    this.port.removeActivity(courseCohortId, sectionId, activityId).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.nodeRemoved'));
        onOk();
      },
      error: err => {
        this.feedback.error(this.message(err, this.i18n.t('roadmapStore.nodeRemoveFailed')));
        onError(err);
      },
    });
  }

  moveActivity(
    sectionId: string,
    activityId: string,
    direction: 'up' | 'down',
    onOk: () => void = noop,
    onError: () => void = noop,
  ): void {
    // One step is the same as dropping the node next to its neighbor.
    const activities = this.sectionById(sectionId)?.activities ?? [];
    const from = activities.findIndex(activity => activity.id === activityId);
    const neighbor = from < 0 ? undefined : activities[direction === 'up' ? from - 1 : from + 1];
    if (!neighbor) {
      onError();
      return;
    }
    this.moveActivityTo(sectionId, activityId, neighbor.id, direction === 'up', onOk, onError);
  }

  /**
   * Moves a node next to another one of its unit, before or after it, in one request. The backend
   * shifts the siblings; the target's own order is used, so it works even when `sort_order` has
   * gaps after a delete.
   */
  moveActivityTo(
    sectionId: string,
    activityId: string,
    targetActivityId: string,
    before: boolean,
    onOk: () => void = noop,
    onError: () => void = noop,
  ): void {
    const activities = this.sectionById(sectionId)?.activities ?? [];
    const from = activities.findIndex(activity => activity.id === activityId);
    const to = activities.findIndex(activity => activity.id === targetActivityId);
    const courseCohortId = this.courseCohortId();
    if (from < 0 || to < 0 || from === to || !courseCohortId) {
      onError();
      return;
    }

    const previousSection = this.sectionById(sectionId);
    if (!previousSection) {
      onError();
      return;
    }
    const reorderedActivities = [...activities];
    // A read started before this move must not overwrite its local order after the save.
    this.reloadRequest?.unsubscribe();
    this.reloadSeq++;
    const [movedActivity] = reorderedActivities.splice(from, 1);
    const targetIndexAfterRemoval = from < to ? to - 1 : to;
    reorderedActivities.splice(
      before ? targetIndexAfterRemoval : targetIndexAfterRemoval + 1,
      0,
      movedActivity,
    );
    const reorderedSection: Section = {
      ...previousSection,
      activities: reorderedActivities.map((activity, index) => ({
        ...activity,
        sortOrder: index + 1,
      })),
    };
    this.replaceRoadmapSection(reorderedSection);

    const queue = this.reorderQueues.get(sectionId) ?? { active: false, jobs: [] };
    queue.jobs.push({
      courseCohortId,
      sectionId,
      activityId,
      targetActivityId,
      before,
      onOk,
      onError,
    });
    this.reorderQueues.set(sectionId, queue);
    this.processNextReorder(sectionId);
  }

  private processNextReorder(sectionId: string): void {
    const queue = this.reorderQueues.get(sectionId);
    if (!queue || queue.active) return;
    const job = queue.jobs[0];
    if (!job) {
      this.reorderQueues.delete(sectionId);
      if (this.reorderQueues.size === 0 && this.reloadAfterReorder) this.reload();
      return;
    }
    queue.active = true;
    this.port
      .reorderActivity(
        job.courseCohortId,
        job.sectionId,
        job.activityId,
        job.targetActivityId,
        job.before,
      )
      .subscribe({
        next: () => {
          queue.jobs.shift();
          queue.active = false;
          this.feedback.ok(this.i18n.t('roadmapStore.orderSaved'));
          job.onOk();
          this.processNextReorder(sectionId);
        },
        error: err => {
          queue.jobs.shift();
          const failedJobs = queue.jobs.splice(0);
          queue.active = false;
          this.reorderQueues.delete(sectionId);
          this.reload();
          this.feedback.error(this.message(err, this.i18n.t('roadmapStore.nodeMoveFailed')));
          job.onError();
          failedJobs.forEach(failed => failed.onError());
        },
      });
  }

  /** Replaces one unit/zone without disturbing its siblings or the rest of the roadmap. */
  private replaceRoadmapSection(updated: Section): void {
    const roadmap = this._roadmap();
    if (!roadmap) return;
    const replace = (sections: readonly Section[]): Section[] =>
      sections.map(section =>
        section.id === updated.id
          ? updated
          : { ...section, subsections: replace(section.subsections ?? []) },
      );
    this._roadmap.set({ ...roadmap, sections: replace(roadmap.sections) });
  }

  /**
   * Drops a node on a sibling: both exchange their display order and nothing else. Rules and
   * connections stay with their nodes (R05), so no rule is saved and nothing is unlinked; the
   * roadmap is read once at the end.
   */
  swapSiblingOrder(
    sectionId: string,
    firstActivityId: string,
    secondActivityId: string,
    onOk: () => void = noop,
    onError: (err: unknown) => void = noop,
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError(new Error('roadmap.closed'));
      return;
    }
    this.port
      .swapActivityOrder(courseCohortId, sectionId, firstActivityId, secondActivityId)
      .subscribe({
        next: () => {
          this.reload();
          this.feedback.ok(this.i18n.t('courseMap.swapSaved'));
          onOk();
        },
        error: (err: unknown) => {
          // The order may already be saved: reread it instead of showing a map that no longer matches.
          this.reload();
          this.feedback.error(this.message(err, this.i18n.t('courseMap.swapFailed')));
          onError(err);
        },
      });
  }

  /**
   * Moves a node to another unit, as dropping it inside one does. When the backend still has no
   * `PATCH /nodes/{id}/section`, the message says the move is not available yet instead of
   * pretending the node moved.
   */
  moveActivityToSection(
    activityId: string,
    sectionId: string,
    onOk: () => void = noop,
    onError: (err: unknown) => void = noop,
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError(new Error('roadmap.closed'));
      return;
    }
    this.port.moveActivityToSection(courseCohortId, activityId, sectionId).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('courseMap.moveSaved'));
        onOk();
      },
      error: (err: unknown) => {
        const status = statusOf(err);
        // Only a missing route means "not supported"; any other failure carries its own reason.
        const unsupported = status === 405 || status === 501;
        this.feedback.error(
          unsupported
            ? this.i18n.t('courseMap.moveUnsupported')
            : this.message(err, this.i18n.t('courseMap.moveFailed')),
        );
        onError(err);
      },
    });
  }

  /**
   * Relocates a node in the graphic editor. There is no need to wait for `reload()` for the
   * drag to feel solid: the canvas already keeps its own local position while dragging
   * and only discards it when the store confirms it was saved.
   */
  moveNode(
    sectionId: string,
    activityId: string,
    x: number,
    y: number,
    onOk: () => void = noop,
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) return;
    this.port.moveNode(courseCohortId, sectionId, activityId, x, y).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.positionSaved'));
        onOk();
      },
      error: err =>
        this.feedback.error(this.message(err, this.i18n.t('roadmapStore.positionFailed'))),
    });
  }

  addConnection(
    nodeOriginId: string,
    nodeDestinationId: string,
    onOk?: () => void,
    onError?: (err: unknown) => void,
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError?.(undefined);
      return;
    }
    this.port.addConnection(courseCohortId, nodeOriginId, nodeDestinationId).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.connectionAdded'));
        onOk?.();
      },
      error: err => {
        this.feedback.error(this.message(err, this.i18n.t('roadmapStore.connectionAddFailed')));
        onError?.(err);
      },
    });
  }

  removeConnection(connectionId: string): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) return;
    this.port.removeConnection(courseCohortId, connectionId).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.connectionRemoved'));
      },
      error: err =>
        this.feedback.error(this.message(err, this.i18n.t('roadmapStore.connectionRemoveFailed'))),
    });
  }

  /**
   * Saves a typed relation chosen on the map (HU-65). Only the informative types come through
   * here: `requires` is a node rule and keeps using {@link addConnection}. Reloads the roadmap on
   * success, which also re-reads the graph view so the edge appears without leaving the page.
   */
  addRelation(
    nodeOriginId: string,
    nodeDestinationId: string,
    relationType: CatalogRelationType,
    onOk?: () => void,
    onError?: (err: unknown) => void,
    options: SaveFailureOptions = {},
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError?.(undefined);
      return;
    }
    this.port
      .addRelation(courseCohortId, {
        sourceId: nodeOriginId,
        targetId: nodeDestinationId,
        relationType,
      })
      .subscribe({
        next: () => {
          this.reload();
          this.feedback.ok(this.i18n.t('roadmapStore.relationAdded'));
          onOk?.();
        },
        error: err => {
          this.reportFailure(err, 'roadmapStore.relationAddFailed', options);
          onError?.(err);
        },
      });
  }

  /** Edits a typed relation of the map: its type, its own label or its visibility (HU-65). */
  updateRelation(
    relationId: string,
    patch: RelationPatch,
    onOk?: () => void,
    onError?: (err: unknown) => void,
    options: SaveFailureOptions = {},
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError?.(undefined);
      return;
    }
    this.port.updateRelation(courseCohortId, relationId, patch).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.relationUpdated'));
        onOk?.();
      },
      error: (err: unknown) => {
        this.reportFailure(err, 'roadmapStore.relationUpdateFailed', options);
        onError?.(err);
      },
    });
  }

  /** Removes a typed relation of the map; the backend keeps it as a logical deletion (HU-65). */
  removeRelation(
    relationId: string,
    onOk?: () => void,
    onError?: (err: unknown) => void,
    options: SaveFailureOptions = {},
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError?.(undefined);
      return;
    }
    this.port.removeRelation(courseCohortId, relationId).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.relationRemoved'));
        onOk?.();
      },
      error: err => {
        this.reportFailure(err, 'roadmapStore.relationRemoveFailed', options);
        onError?.(err);
      },
    });
  }

  /** Replaces the relation types the student does not see (HU-65 CA3). */
  setHiddenRelationTypes(
    types: readonly CatalogRelationType[],
    onOk?: () => void,
    onError?: (err: unknown) => void,
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError?.(undefined);
      return;
    }
    this.port.setHiddenRelationTypes(courseCohortId, types).subscribe({
      next: () => onOk?.(),
      error: err => {
        this.feedback.error(this.message(err, this.i18n.t('roadmapStore.hiddenTypesFailed')));
        onError?.(err);
      },
    });
  }

  /**
   * Saves the unlock rules of a node (HU-13): the mode and the full list of prerequisites.
   * `onError` lets the form keep what the teacher chose and show why it was rejected.
   */
  updateRules(
    nodeId: string,
    mode: PrerequisiteMode,
    prerequisiteNodeIds: string[],
    onOk: () => void = noop,
    onError: (err: unknown) => void = noop,
    options: SaveFailureOptions = {},
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError(undefined);
      return;
    }
    this.port.updateRules(courseCohortId, nodeId, mode, prerequisiteNodeIds).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.rulesSaved'));
        onOk();
      },
      error: err => {
        this.reportFailure(err, 'roadmapStore.rulesFailed', options);
        onError(err);
      },
    });
  }

  /**
   * Saves a rule with groups (HU-59, `A y (B o C)`). Same feedback as {@link updateRules}; a flat
   * rule goes through `updateRules` instead, so the flat body the backend already knows is kept.
   */
  updateRuleTree(
    nodeId: string,
    rule: RuleGroup,
    onOk: () => void = noop,
    onError: (err: unknown) => void = noop,
    options: SaveFailureOptions = {},
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError(undefined);
      return;
    }
    this.port.updateRuleTree(courseCohortId, nodeId, rule).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.rulesSaved'));
        onOk();
      },
      error: err => {
        this.reportFailure(err, 'roadmapStore.rulesFailed', options);
        onError(err);
      },
    });
  }

  /** Saves what the rules editor produced: the tree when it has groups, the flat rule otherwise. */
  saveRules(
    nodeId: string,
    choice: { mode: PrerequisiteMode; prerequisiteIds: string[]; rule?: RuleGroup },
    onOk: () => void = noop,
    onError: (err: unknown) => void = noop,
    options: SaveFailureOptions = {},
  ): void {
    if (choice.rule) this.updateRuleTree(nodeId, choice.rule, onOk, onError, options);
    else this.updateRules(nodeId, choice.mode, choice.prerequisiteIds, onOk, onError, options);
  }

  /**
   * Replaces the rules of a unit: the units the student has to complete (every mandatory node
   * passed) before entering it. Reloads the roadmap on success; on error the editor stays open.
   */
  updateSectionRules(
    sectionId: string,
    mode: PrerequisiteMode,
    prerequisiteSectionIds: string[],
    onOk: () => void = noop,
    onError: (err: unknown) => void = noop,
    options: SaveFailureOptions = {},
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError(undefined);
      return;
    }
    this.finishUnitRules(
      this.port.updateSectionRules(courseCohortId, sectionId, mode, prerequisiteSectionIds),
      onOk,
      onError,
      options,
    );
  }

  /**
   * Saves a unit rule that a flat one cannot say (HU-58): units plus a minimum XP. Same feedback as
   * {@link updateSectionRules}.
   */
  updateSectionRuleTree(
    sectionId: string,
    rule: RuleGroup,
    onOk: () => void = noop,
    onError: (err: unknown) => void = noop,
    options: SaveFailureOptions = {},
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError(undefined);
      return;
    }
    this.finishUnitRules(
      this.port.updateSectionRuleTree(courseCohortId, sectionId, rule),
      onOk,
      onError,
      options,
    );
  }

  /** Saves what the rules editor produced for a unit: the tree with a minimum XP, the flat rule otherwise. */
  saveUnitRules(
    sectionId: string,
    choice: { mode: PrerequisiteMode; prerequisiteIds: string[]; rule?: RuleGroup },
    onOk: () => void = noop,
    onError: (err: unknown) => void = noop,
    options: SaveFailureOptions = {},
  ): void {
    if (choice.rule) this.updateSectionRuleTree(sectionId, choice.rule, onOk, onError, options);
    else
      this.updateSectionRules(
        sectionId,
        choice.mode,
        choice.prerequisiteIds,
        onOk,
        onError,
        options,
      );
  }

  /** Reloads and tells the teacher when a unit rule was saved, or why it was not. */
  private finishUnitRules(
    request: Observable<void>,
    onOk: () => void,
    onError: (err: unknown) => void,
    options: SaveFailureOptions,
  ): void {
    request.subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.unitRulesSaved'));
        onOk();
      },
      error: err => {
        this.reportFailure(err, 'roadmapStore.unitRulesFailed', options);
        onError(err);
      },
    });
  }

  /**
   * Marks a node available or not (T-41.3): visible but not startable while false. With
   * `options.silent` the caller explains the outcome (the setup screen already toasts «added»).
   */
  updateAvailability(
    nodeId: string,
    available: boolean,
    onOk: () => void = noop,
    onError: (err: unknown) => void = noop,
    options: { silent?: boolean } = {},
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError(undefined);
      return;
    }
    this.port.updateAvailability(courseCohortId, nodeId, available).subscribe({
      next: () => {
        this.reload();
        if (!options.silent) this.feedback.ok(this.i18n.t('roadmapStore.availabilitySaved'));
        onOk();
      },
      error: err => {
        if (!options.silent) {
          this.feedback.error(this.message(err, this.i18n.t('roadmapStore.availabilityFailed')));
        }
        onError(err);
      },
    });
  }

  /** Nodes whose saved rule requires this node, including requirements inside a group. */
  requirersOf(nodeId: string): Activity[] {
    return findRequirers(this.sections(), this.connections(), nodeId);
  }

  /** Removes a node from every dependent rule before making it unavailable. */
  turnOff(
    nodeId: string,
    onOk: () => void = noop,
    onError: (err: unknown) => void = noop,
    options: SaveFailureOptions & { silent?: boolean } = {},
  ): void {
    const requirers = this.requirersOf(nodeId);
    const fail = (err: unknown): void => {
      this.reload();
      this.reportFailure(err, 'roadmapStore.turnOffFailed', options);
      onError(err);
    };
    const availabilityFailed = (err: unknown): void => {
      this.reload();
      onError(err);
    };
    if (requirers.length === 0) {
      this.updateAvailability(nodeId, false, onOk, availabilityFailed, options);
      return;
    }
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      fail(undefined);
      return;
    }
    const connections = connectionsWithoutBoundary(this.sections(), this.connections());
    const requests = requirers.flatMap(requirer => {
      const rule = ruleWithoutRequirement(requirer, connections, nodeId);
      return rule ? [this.port.updateRuleTree(courseCohortId, requirer.id, rule)] : [];
    });
    if (requests.length !== requirers.length) {
      fail(undefined);
      return;
    }
    forkJoin(requests).subscribe({
      next: () => this.updateAvailability(nodeId, false, onOk, availabilityFailed, options),
      error: fail,
    });
  }

  /**
   * Turns the platform AI on or off for one node (PATCH /nodes/{id}/ai). A backend that does not
   * offer the endpoint yet (404/405) is told in words instead of failing the whole save: the rest of
   * the node is already stored, so the editor closes and only the AI flag waits for the backend.
   */
  updateAiUsage(
    nodeId: string,
    usesAi: boolean | null,
    onOk: () => void = noop,
    onError: (err: unknown) => void = noop,
    mode?: NodeAiMode,
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError(undefined);
      return;
    }
    this.port.updateAiUsage(courseCohortId, nodeId, usesAi, mode).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.aiSaved'));
        onOk();
      },
      error: err => {
        if (isAiEndpointUnavailable(err)) {
          this.feedback.error(this.i18n.t('roadmapStore.aiNotSupported'));
          onOk();
          return;
        }
        this.feedback.error(this.message(err, this.i18n.t('roadmapStore.aiFailed')));
        onError(err);
      },
    });
  }

  /** Effects of the items the node allows; empty means none. */
  updateItemEffects(
    nodeId: string,
    effects: readonly ItemEffect[] | null,
    onOk: () => void = noop,
    onError: (err: unknown) => void = noop,
  ): void {
    const courseCohortId = this.courseCohortId();
    if (!courseCohortId) {
      onError(undefined);
      return;
    }
    this.port.updateItemEffects(courseCohortId, nodeId, effects).subscribe({
      next: () => {
        this.reload();
        this.feedback.ok(this.i18n.t('roadmapStore.itemEffectsSaved'));
        onOk();
      },
      error: err => {
        this.feedback.error(this.message(err, this.i18n.t('roadmapStore.itemEffectsFailed')));
        onError(err);
      },
    });
  }

  /**
   * Loads the courses with the size of their roadmap. A course without a roadmap yet (404) is
   * listed with 0 sections; one whose roadmap cannot be read is still listed, but flagged
   * `loadFailed` (its size is unknown, not zero) and the teacher is told once.
   */
  loadCourses(): void {
    this.port
      .listCourses()
      .pipe(
        switchMap(courses =>
          courses.length === 0 ? of([]) : forkJoin(courses.map(course => this.overviewOf(course))),
        ),
      )
      .subscribe({
        next: courses => {
          this._courses.set(courses);
          if (courses.some(course => course.loadFailed)) {
            this.feedback.error(this.i18n.t('roadmapStore.courseStructureFailed'));
          }
        },
        error: err => {
          // D6: listCourses() del port siempre da courses.not-owned-by-roadmap a propósito
          // (listar cursos es de Cursos/Tema 02, no de Roadmap) — no es una falla real, no
          // corresponde alarmar con un toast; la lista real la trae CohortFacade aparte.
          if (this.isNotOwnedByRoadmap(err)) {
            this._courses.set([]);
            return;
          }
          this.feedback.error(this.message(err, this.i18n.t('roadmapStore.coursesFailed')));
        },
      });
  }

  private isNotOwnedByRoadmap(err: unknown): boolean {
    return (
      typeof err === 'object' &&
      err !== null &&
      'code' in err &&
      (err as { code?: unknown }).code === 'courses.not-owned-by-roadmap'
    );
  }

  /** Creates a course (mock only, see `RoadmapDataPort.createCourse`) and reloads the list. */
  createCourse(name: string, onOk: (course: CourseSummary) => void = noop): void {
    this.port.createCourse(name).subscribe({
      next: course => {
        this.loadCourses();
        this.feedback.ok(this.i18n.t('roadmapStore.courseAdded'));
        onOk(course);
      },
      error: err =>
        this.feedback.error(this.message(err, this.i18n.t('roadmapStore.courseAddFailed'))),
    });
  }

  /** Removes a course (mock only, see `RoadmapDataPort.removeCourse`) and reloads the list. */
  removeCourse(courseCohortId: string): void {
    this.port.removeCourse(courseCohortId).subscribe({
      next: () => {
        this.loadCourses();
        this.feedback.ok(this.i18n.t('roadmapStore.courseRemoved'));
      },
      error: err =>
        this.feedback.error(this.message(err, this.i18n.t('roadmapStore.courseRemoveFailed'))),
    });
  }

  private overviewOf(course: CourseSummary): Observable<CourseOverview> {
    return this.port.getRoadmap(course.courseCohortId).pipe(
      map(roadmap => ({
        ...course,
        sections: roadmap.sections.length,
        nodes: countableActivityCountOf(roadmap.sections),
        firstBiome: roadmap.sections[0]?.biome,
      })),
      // A course without a roadmap yet is really empty; any other failure is not "0 units".
      catchError((err: unknown) =>
        of(
          isNotFound(err)
            ? { ...course, sections: 0, nodes: 0 }
            : { ...course, sections: 0, nodes: 0, loadFailed: true },
        ),
      ),
    );
  }

  /** Message for a failed request: never the adapter's technical text (see `roadmapErrorMessage`). */
  private partialMessage(err: unknown, key: string): string {
    this.logger.error('Roadmap partially saved; follow-up step failed', {
      status: statusOf(err),
      code: codeOf(err),
      traceId: traceIdOf(err),
    });
    return roadmapPartialErrorMessage(err, this.i18n.t(key), this.i18n);
  }

  /**
   * What a failed save says, the same text the store's toast would show: the backend code through
   * the shared dictionary, or `fallback` with what is known. For a screen that shows it inline.
   */
  failureMessage(err: unknown, fallback: string): string {
    return this.message(err, fallback);
  }

  /** Tells a failed save in a toast, unless the screen shows it next to its form. */
  private reportFailure(err: unknown, fallbackKey: string, options: SaveFailureOptions): void {
    if (!options.inlineError) this.feedback.error(this.message(err, this.i18n.t(fallbackKey)));
  }

  private message(err: unknown, fallback: string): string {
    this.logger.error('Roadmap operation failed', {
      status: statusOf(err),
      code: codeOf(err),
      traceId: traceIdOf(err),
    });
    return roadmapErrorMessage(err, fallback, this.i18n);
  }
}
