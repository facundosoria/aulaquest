import {
  ChangeDetectionStrategy,
  DestroyRef,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { Router } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { catchError, finalize, of, Subscription } from 'rxjs';

import {
  GenericButton,
  GenericStatusLabel,
  GenericCallout,
  GenericIcon,
  type GenericIconName,
} from '@2026-p4-fe/ui';

import { PermissionsService } from '../../../../core/services/permissions.service';
import { LoggerService } from '../../../../core/logger/logger.service';
import { ToastService } from '../../../../core/services/toast.service';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { httpStatusOf } from '../../../../core/models/problem-details.model';

import { contentPreviewKindOf } from '../../data-access/content-preview';
import { ChallengeIntroService } from '../../data-access/challenge-intro.service';
import { CourseContent } from '../../data-access/course-content.models';
import { indexingOf } from '../../data-access/course-content-indexing';
import { CourseContentService } from '../../data-access/course-content.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { errorStatus } from '../../data-access/http-error.utils';
import { isHtmlPage } from '../../data-access/html-page';
import { SectionsService } from '../../data-access/sections.service';
import { ChallengeAudienceService } from '../../../challenges/theoretical-challenges/data-access/challenge-audience.service';
import { SectionLoadTracker } from './section-load-tracker';
import { studentSegmentsOf } from './student-node-segments';
import { RepositoryFolderTreeComponent } from '../../ui/repository-folder-tree/repository-folder-tree.component';
import { RepositorySelectionDrawerComponent } from '../repository-selection-page/repository-selection-drawer.component';
import {
  contentDetails,
  contentIconName,
  SectionResourceListComponent,
  type DependencyRole,
  type ResourceEntry,
} from '../../ui/section-resource-list/section-resource-list.component';
import {
  RoadmapSectionNodesComponent,
  nodeRequirementsOf,
  type ResourceTarget,
  type SectionResource,
} from '../../../roadmap/embeds';
import { OpenAttemptCommand } from '../../../roadmap/data-access/challenge-attempt/challenge-attempt.models';
import { isHiddenFromStudent } from '../../../roadmap/domain/node-visibility';
import {
  challengeIntroQueryParams,
  isChallengeNode,
} from '../../data-access/challenge-intro-route';
import {
  availabilityNoticeOf,
  effectiveAvailabilityWindowOf,
} from '../../../roadmap/data-access/roadmap/unit-content';
import { ChallengeAttemptService } from '../../../roadmap/data-access/challenge-attempt/challenge-attempt.service';
import { ChallengeEntryConfirmComponent } from '../../../roadmap/ui/challenge-entry-confirm/challenge-entry-confirm.component';
import {
  NodeFeedbackService,
  type NodeCountedAttempt,
} from '../../../challenges/data-access/node-feedback.service';
import type {
  Activity,
  NodeBlockReason,
} from '../../../roadmap/data-access/roadmap/roadmap.models';
import {
  isEditableActivity,
  prerequisiteModeOf,
  withSubsections,
} from '../../../roadmap/data-access/roadmap/roadmap.models';
import { RoadmapStore } from '../../../roadmap/data-access/roadmap/roadmap.store';
import { LivesNoticeService } from '../../../roadmap/data-access/lives/lives-notice.service';
import { VisitService } from '../../../roadmap/data-access/roadmap/visit.service';
import {
  resolveStudentNodeStatus,
  type StudentNodeBadge,
} from '../../../roadmap/domain/node-student-status';
import { combinedRuleOf } from '../../../roadmap/domain/rule-tree';
import { entryBlockReasonOf, prerequisitesOf } from '../../../roadmap/domain/unlock-rules';
import { prerequisiteRuleMetOf } from '../../../roadmap/domain/world-unlock';
import {
  LIVES_POLICY_LABEL,
  NODE_BLOCK_REASON_LABEL,
  NODE_TYPE_LABEL,
} from '../../../roadmap/ui/labels';
import {
  type PrerequisiteChip,
  PrerequisiteChipsComponent,
} from '../../../roadmap/ui/prerequisite-chips/prerequisite-chips.component';
import { PrerequisiteJumpService } from '../../../roadmap/ui/prerequisite-chips/prerequisite-jump.service';

/** Focus key of a listed content that has no node in the roadmap. */
const looseContentKey = (contentId: string): string => `content:${contentId}`;

/** Opened through Courses, by its id: a file or a repository, each in its own viewer. */
function opensThroughCourses(content: CourseContent): boolean {
  return (
    content.type === 'FILE' || content.type === 'HTML_INTERACTIVE' || content.type === 'GITHUB_REPO'
  );
}

/** How a roadmap node reads a resource: a repository is read in Courses, like a file. */
function roadmapKindOf(content: CourseContent): SectionResource['kind'] {
  if (opensThroughCourses(content)) return 'FILE';
  if (content.type === 'VIDEO_EXTERNAL') return 'VIDEO';
  return 'LINK';
}

/**
 * Smart section-level resource loader used by the cohort overview. For whoever edits the course,
 * the resources are the reading nodes of the section's roadmap unit, listed with its challenges.
 */
@Component({
  selector: 'app-section-resources-container',
  standalone: true,
  imports: [
    GenericButton,
    GenericStatusLabel,
    GenericCallout,
    GenericIcon,
    PrerequisiteChipsComponent,
    RepositoryFolderTreeComponent,
    RepositorySelectionDrawerComponent,
    RoadmapSectionNodesComponent,
    SectionResourceListComponent,
    TPipe,
    ChallengeEntryConfirmComponent,
  ],
  templateUrl: './section-resources-container.component.html',
  styleUrl: './section-resources-container.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SectionResourcesContainerComponent {
  private readonly contentService = inject(CourseContentService);
  private readonly sectionsService = inject(SectionsService, { optional: true });
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);
  private readonly logger = inject(LoggerService);
  private readonly toast = inject(ToastService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly jump = inject(PrerequisiteJumpService);
  /** Cohort of the page: its AI switch decides whether a node may use the platform AI. */
  private readonly cohortFacade = inject(CohortContextFacade, { optional: true });

  /** Whether the course has the AI on; absent context keeps it on (the cohort never said no). */
  readonly aiEnabled = computed(() => this.cohortFacade?.cohort()?.aiEnabled !== false);

  readonly courseCohortId = input.required<string>();
  readonly courseSectionId = input.required<string>();
  readonly roadmapOnly = input(false);
  /** Set only for a top-level card that represents an OWN roadmap unit. */
  readonly roadmapUnitId = input<string | null>(null);
  /** Courses section a unit of a non-primary roadmap follows; it hosts its pages and repositories. */
  readonly linkedCourseSectionId = input<string | undefined>(undefined);
  readonly showCompletion = input(false);
  readonly completionLabel = input('');
  readonly completionDescription = input('');
  readonly completionChecked = input(false);
  readonly completionDisabled = input(false);
  readonly completionRequested = output<void>();
  /**
   * Contents of every section, read once by the overview page: `undefined` when no page shares
   * them (this card reads its own), `null` while that shared read is loading.
   */
  readonly contentsBySection = input<ReadonlyMap<string, readonly CourseContent[]> | null>();
  /**
   * A material of this section was deleted or published while the overview supplies the contents:
   * the page reloads its shared read, which also keeps its resource counts right.
   */
  readonly contentsChanged = output<void>();

  /** Attempts service: the same entry the 3D world uses, so the student opens the challenge here. */
  private readonly attempts = inject(ChallengeAttemptService);
  private readonly challengeIntro = inject(ChallengeIntroService);
  private readonly nodeFeedback = inject(NodeFeedbackService, { optional: true });
  private readonly visits = inject(VisitService, { optional: true });
  /** True while the gate + attempt round-trip is in flight. */
  readonly opening = this.attempts.opening;
  /**
   * Entry this card asked for. Every section card has this container and the question lives in a
   * shared service, so only the card that asked shows it, and only it drops it when it goes.
   */
  private readonly askedEntry = signal<OpenAttemptCommand | null>(null);
  /** The challenge being opened would reserve equipped items: the student is asked first. */
  readonly entryConfirmation = computed(() => {
    const pending = this.attempts.entryConfirmation();
    return pending?.command === this.askedEntry() ? pending : null;
  });
  readonly entryItems = computed(() =>
    this.entryConfirmation() ? this.attempts.entryConfirmationItems() : [],
  );
  readonly entryBlocked = computed(() =>
    this.entryConfirmation() ? this.attempts.entryConfirmationBlocked() : [],
  );
  /** The student enters with the items the challenge reserves. */
  confirmEntry(): void {
    if (this.entryConfirmation()) this.attempts.confirmEntry();
  }

  /** The student enters without the items: nothing is equipped or reserved. */
  enterWithoutItems(): void {
    if (this.entryConfirmation()) this.attempts.enterWithoutItems();
  }
  /** The student does not enter: no attempt is asked for. */
  cancelEntry(): void {
    const asked = this.askedEntry();
    if (asked) this.attempts.cancelEntry(asked);
  }
  /** A question left open when the screen goes would keep every challenge locked. */
  private readonly cancelEntryOnLeave = inject(DestroyRef).onDestroy(() => this.cancelEntry());
  /** A challenge waits while another opens, but its own pending attempt can be re-entered. */
  isChallengeLocked(nodeId: string): boolean {
    return this.attempts.isLocked(nodeId);
  }
  /** Roadmap unit store, provided on the courses route; absent on pages that only read resources. */
  private readonly store = inject(RoadmapStore, { optional: true });
  private readonly livesNotice = inject(LivesNoticeService);
  private readonly permissions = inject(PermissionsService);

  /** Only a student registers readings, like the 3D world's «Finalizar». */
  readonly canMarkRead = computed(() => !!this.store && this.permissions.can('markContentRead'));

  readonly markedKeys = signal<ReadonlySet<string>>(new Set());
  readonly markingKeys = signal<ReadonlySet<string>>(new Set());

  /** Registers the reading of a theory node; the store reloads the progress, so the row turns «Leído». */
  markRead(nodeId: string): void {
    if (!this.store || this.markingKeys().has(nodeId) || this.completedNodeIds().has(nodeId))
      return;
    this.markingKeys.update(ids => new Set(ids).add(nodeId));
    const clear = (): void => {
      this.markingKeys.update(ids => {
        const next = new Set(ids);
        next.delete(nodeId);
        return next;
      });
    };
    this.store.markContentRead(
      nodeId,
      () => {
        this.markedKeys.update(ids => new Set(ids).add(nodeId));
        clear();
      },
      clear,
    );
  }

  readonly countedAttempts = signal<ReadonlyMap<string, NodeCountedAttempt>>(new Map());
  /** Course the badges on screen belong to, so a change of course starts them from scratch. */
  private countedCourse: string | null = null;

  /**
   * Counted attempts the engine refused with 403/404, keyed by course, node and challenge. A denial is an
   * answer, not a transient failure: re-running this effect would repeat the same refused request.
   */
  private readonly refusedCountedAttempts = new Set<string>();
  /** Counted-attempt reads in flight: a re-run of the effect meanwhile does not repeat them. */
  private readonly countedAttemptsInFlight = new Set<string>();
  /** Course the badges belong to: a new course starts with none of the previous one's. */
  private countedAttemptsCourseId: string | null = null;

  /**
   * Own-roadmap cards map by id; primary/Courses sections pair by `courseSectionId`, and by name
   * only when the id is missing (same rule as the editor's node list).
   */
  readonly unit = computed(() => {
    if (this.roadmapOnly()) {
      const unitId = this.roadmapUnitId();
      return unitId ? this.store?.sectionById(unitId) : undefined;
    }
    return this.store?.unitOfCourseSection(this.sectionTitle(), this.courseSectionId());
  });

  /** The unit's nodes as this viewer sees them: a student does not see the ones switched off. */
  private readonly viewerActivities = computed<readonly Activity[]>(() => {
    const activities = this.unit()?.activities ?? [];
    return this.cohortFacade?.isStudent() === true
      ? activities.filter(node => !isHiddenFromStudent(node))
      : activities;
  });

  /** Challenge nodes of the unit, in order: the student's direct entry to each one. */
  readonly challengeNodes = computed<readonly Activity[]>(() =>
    this.viewerActivities().filter(isChallengeNode),
  );

  /**
   * The theoretical challenges of this unit that the student's audience leaves out, read once for
   * the unit. A student only: a teacher or an author is not checked and sees no lock.
   */
  private readonly audienceRestricted = inject(ChallengeAudienceService).restrictedChallenges(() =>
    this.cohortFacade?.isStudent() === true && !this.permissions.can('authorChallenges')
      ? this.challengeNodes().flatMap(node =>
          node.type === 'theoretical-challenge' && node.challengeId ? [node.challengeId] : [],
        )
      : [],
  );

  /** Completed roadmap nodes do not open a new attempt until the student chooses to repeat them. */
  readonly completedNodeIds = computed(
    () => new Set([...(this.store?.completedNodeIds() ?? []), ...this.markedKeys()]),
  );
  readonly progressNodesById = computed(
    () =>
      new Map((this.store?.progress()?.nodes ?? []).map(progress => [progress.nodeId, progress])),
  );

  studentNodeState(node: Activity): 'resolved' | 'available' | 'blocked' | 'loading' {
    if (this.completedNodeIds().has(node.id)) return 'resolved';
    if (this.isAudienceRestricted(node)) return 'blocked';
    const progress = this.store?.progress();
    // Until the student's progress arrives every node reads as available: opening one would let
    // them into a challenge that is actually locked. The store knows whether that read is in
    // flight; a store that was never opened (a teacher preview, a unit test) is not loading.
    if (!progress && this.store?.progressLoading()) return 'loading';
    if (!progress && this.store?.progressFailed()) return 'blocked';
    const nodeProgress = this.progressNodesById().get(node.id);
    if (
      node.available === false ||
      node.challengeUnavailable ||
      node.challengePublished === false ||
      nodeProgress?.status === 'locked' ||
      (!!progress && !nodeProgress)
    ) {
      return 'blocked';
    }
    // The backend keeps a completed node as COMPLETED with no reason, so the lives rule is
    // repeated here with the same gate as the world: a stale read must not let the student into a
    // challenge they cannot start.
    if (this.entryRefusalOf()(node)) return 'blocked';
    // The server keeps open a node created before its prerequisites were saved, so the saved
    // rule is checked here too: a node whose prerequisites are pending reads as blocked.
    if (!this.ruleMetOf()(node)) return 'blocked';
    return 'available';
  }

  /** Why a completed challenge cannot be opened again right now; null when it can. */
  repeatRefusalOf(node: Activity): NodeBlockReason | null {
    return this.entryRefusalOf()(node);
  }

  /** Whether the node is a recovery challenge: the only completed one that can be played again. */
  isRecovery(node: Activity): boolean {
    return node.livesPolicy === 'RECOVERY';
  }

  /** Whether the student's audience leaves this challenge out: it is locked, not merely unread. */
  isAudienceRestricted(node: Activity): boolean {
    return node.challengeId !== undefined && this.audienceRestricted().has(node.challengeId);
  }

  /** Why a blocked node is blocked, from the student's progress; empty when the server does not say. */
  blockedDetail(node: Activity): string {
    if (this.isAudienceRestricted(node)) {
      this.i18n.lang();
      return this.i18n.t('challengeAudience.restrictedLocked');
    }
    const progressNode = this.progressNodesById().get(node.id);
    const reason = progressNode?.blockReason ?? this.entryRefusalOf()(node);
    if (node.livesPolicy === 'RECOVERY' && reason === 'lives_available') {
      return this.i18n.t('unitNodeList.recoveryWaiting');
    }
    // A pure XP gate has no missing element to name: show the XP it still needs, as the world does.
    if (reason === 'prerequisite_pending' || reason === 'unit_prerequisite_pending') {
      const missing = progressNode?.missing ?? progressNode?.unitMissing;
      const xp = missing?.missingXp ?? 0;
      const elements = missing?.missingElements?.length ?? 0;
      const groups = missing?.missingGroups?.length ?? 0;
      if (xp > 0 && elements === 0 && groups === 0) {
        return this.i18n.t('unitNodeList.missingXp', { xp });
      }
    }
    return reason ? this.blockReasonLabel(reason) : '';
  }

  /** The reason a node cannot be entered, in the words the student already knows. */
  blockReasonLabel(reason: NodeBlockReason): string {
    this.i18n.lang();
    return this.i18n.t(NODE_BLOCK_REASON_LABEL[reason]);
  }

  isCompleted(node: Activity): boolean {
    return this.completedNodeIds().has(node.id);
  }

  private readonly unblockedChallengeNodes = computed(() =>
    this.challengeNodes().filter(node => {
      if (!node.challengeId) return false;
      const state = this.studentNodeState(node);
      // A resolved node still asks for its counted attempt: the badge must keep the grade.
      return state === 'available' || state === 'resolved';
    }),
  );

  private readonly sectionLoadTracker = inject(SectionLoadTracker, { optional: true });

  private readonly loadCountedAttemptsEffect = effect(onCleanup => {
    if (!(this.sectionLoadTracker?.settled() ?? true)) return;
    // A counted attempt is the signed-in student's own. Engine answers 403 to `students/me`
    // from a professor, a manager or any viewer who is not a student of this course, and a
    // dual-role account is resolved per course: the cohort membership decides, not the global role.
    if (this.cohortFacade && !this.cohortFacade.isStudent()) return;
    const service = this.nodeFeedback;
    const courseId = this.courseCohortId();
    const nodes = this.unblockedChallengeNodes();
    // The counted attempt is the student's own: a professor would only get a 403 for each node.
    if (this.cohortFacade?.isStudent() === false) return;
    if (!service || !courseId || nodes.length === 0) return;
    // A later run supersedes this one: its answers are dropped instead of landing on a newer map.
    const run = new Subscription();
    onCleanup(() => run.unsubscribe());
    untracked(() => {
      if (this.countedAttemptsCourseId !== courseId) {
        this.countedAttemptsCourseId = courseId;
        this.countedAttempts.set(new Map());
        this.countedAttemptsInFlight.clear();
      }
      // Each badge fills in as its own answer arrives, instead of waiting for the slowest one.
      // A later run (the progress refreshed after an attempt) asks again, so the badge updates;
      // the shown badge stays meanwhile instead of blinking.
      for (const node of nodes) {
        const key = `${courseId}:${node.id}:${node.challengeId}`;
        if (this.refusedCountedAttempts.has(key) || this.countedAttemptsInFlight.has(key)) {
          continue;
        }
        this.countedAttemptsInFlight.add(key);
        service
          .countedAttempt(courseId, node.id, node.challengeId!, { quiet: true })
          .pipe(
            catchError((error: unknown) => {
              // Only a denial is remembered: a transient failure may succeed on the next run.
              const status = httpStatusOf(error);
              if (status === 403 || status === 404) this.refusedCountedAttempts.add(key);
              return of(null);
            }),
            finalize(() => this.countedAttemptsInFlight.delete(key)),
          )
          .subscribe(attempt => {
            // An answer for a course left meanwhile does not land on the new course's badges.
            if (!attempt || this.countedAttemptsCourseId !== courseId) return;
            this.countedAttempts.update(prev => new Map(prev).set(node.id, attempt));
          });
      }
    });
  });

  challengeBadge(node: Activity): StudentNodeBadge | null {
    // A recovery node rotates its challenge on every attempt: it is a utility, not a progress
    // badge, so it never shows as approved here.
    if (this.isRecovery(node)) return null;
    const state = this.studentNodeState(node);
    if (state === 'blocked' || state === 'loading') return null;
    const counted = this.countedAttempts().get(node.id);
    const isVisited = this.visits?.isChallengeOpened(this.courseCohortId(), node.id) ?? false;
    const progress = this.progressNodesById().get(node.id);
    return resolveStudentNodeStatus({
      nodeType: node.type ?? '',
      progressStatus: progress?.status ?? (this.isCompleted(node) ? 'completed' : 'enabled'),
      countedAttempt: counted,
      livesPolicy: node.livesPolicy,
      isVisited,
    });
  }

  /** The state of a row: the word first, and what follows it (the grade) on a second line. */
  protected challengeStatus(
    node: Activity,
  ): { label: string; detail: string; tone: 'success' | 'danger' | 'warning' | 'neutral' } | null {
    const badge = this.challengeBadge(node);
    if (!badge) return null;
    const [label, ...detail] = this.i18n.t(badge.labelKey, badge.labelParams).split(' · ');
    return {
      label,
      detail: detail.join(' · '),
      tone: badge.tone === 'gold' ? 'warning' : badge.tone,
    };
  }

  /** Reading nodes of the unit: the contents the student sees listed under «Recursos». */
  private readonly readingNodes = computed<readonly Activity[]>(() =>
    this.viewerActivities().filter(
      node => !!node.contentId || (node.type === 'theory' && !!node.resourceUrl),
    ),
  );

  /** Nodes that can list prerequisites: the challenges and the readings. */
  private readonly chipNodes = computed(() => [...this.challengeNodes(), ...this.readingNodes()]);

  /**
   * Whether a node's saved prerequisites are met by what the student completed. The server may
   * keep a node open anyway (an unlock reached before its rules were set is never reverted).
   */
  private readonly ruleMetOf = computed(() => {
    const connections = this.store?.connections() ?? [];
    const completed = this.completedNodeIds();
    const xpTotal = this.store?.progress()?.xpTotal ?? 0;
    return (node: Activity): boolean =>
      prerequisiteRuleMetOf(node.id, {
        connections,
        completed,
        xpTotal,
        modeOf: () => prerequisiteModeOf(node),
        ruleOf: () => combinedRuleOf(node),
      });
  });

  /** Reason the front itself sees for entering a node (lives and saved rules), or null. */
  private readonly entryRefusalOf = computed(() => {
    const roadmap = this.store?.roadmap();
    const progress = this.store?.progress();
    return (node: Activity): NodeBlockReason | null =>
      roadmap && progress ? entryBlockReasonOf(roadmap, node, progress) : null;
  });

  /**
   * The rows of «Recursos»: one per reading node, because several nodes may point to the same
   * file, and the plain file when it has none. A row is keyed by its node (or its content).
   */
  readonly resourceEntries = computed<readonly ResourceEntry[]>(() => {
    const chips = this.prerequisiteChips();
    const readings = this.readingNodes();
    return this.contents().flatMap((content): ResourceEntry[] => {
      const nodes = readings.filter(
        node =>
          node.contentId === content.id ||
          (!!content.externalUrl && node.resourceUrl === content.externalUrl),
      );
      if (!nodes.length) return [{ key: content.id, content }];
      return nodes.map(node => ({
        key: node.id,
        content,
        info: {
          name: node.name,
          description: node.description?.trim(),
          state: this.studentNodeState(node),
          chips: chips.get(node.id)?.chips ?? [],
          modeKey: chips.get(node.id)?.modeKey ?? null,
          availability: this.availabilityOf(node),
        },
      }));
    });
  });

  /** Role of each row while a node is in focus, so «Recursos» marks what it needs. */
  readonly resourceRoles = computed(() => {
    const focused = this.focusedNodeId();
    return new Map<string, DependencyRole>(
      this.resourceEntries().map(entry => {
        // A file with no node has nothing to need, but it is marked like any other node.
        if (entry.info) return [entry.key, this.dependencyRoleOf(entry.key)];
        const loose = focused === looseContentKey(entry.key) ? 'focus' : 'dimmed';
        return [entry.key, focused ? loose : null];
      }),
    );
  });

  /**
   * What the student sees: the nodes of the unit as one list in the order of the roadmap, like the
   * professor, split only where challenges give way to readings or the other way round.
   */
  readonly studentSegments = computed(() =>
    studentSegmentsOf(this.viewerActivities(), this.challengeNodes(), this.resourceEntries()),
  );

  /**
   * The student's list waits for the files, the roadmap and the progress together: drawn as each
   * arrives, it showed the bare files first and only then the challenges and their states.
   */
  readonly studentLoading = computed(() => {
    if (this.contentsLoading()) return true;
    const store = this.store;
    if (!store) return false;
    const status = store.roadmapStatus();
    if ((status === 'idle' || status === 'loading') && !store.sections().length) return true;
    return !store.progress() && store.progressLoading();
  });

  /** Index of the first run of readings: the completion checkbox belongs to its first row. */
  readonly firstReadingSegment = computed(() =>
    this.studentSegments().findIndex(segment => segment.kind === 'resources'),
  );

  /** Focus coming from the resource list: the node behind that row, or the file itself. */
  onResourceFocus(key: string | null): void {
    if (key === null) {
      this.clearFocus();
      return;
    }
    const isNode = this.readingNodes().some(node => node.id === key);
    this.focusNode(isNode ? key : looseContentKey(key));
  }

  /** Saved prerequisites of each challenge as chips, including nodes that live in another unit. */
  readonly prerequisiteChips = computed(() => {
    const sections = withSubsections(this.store?.sections() ?? []);
    const unitOf = new Map<string, string>();
    const byId = new Map<string, Activity>();
    for (const section of sections) {
      for (const activity of section.activities.filter(isEditableActivity)) {
        unitOf.set(activity.id, section.id);
        byId.set(activity.id, activity);
      }
    }
    const unitNames = new Map(sections.map(section => [section.id, section.name]));
    const currentUnitId = this.unit()?.id;
    const connections = this.store?.connections() ?? [];
    const completed = this.completedNodeIds();
    const byNode = new Map<
      string,
      { readonly chips: readonly PrerequisiteChip[]; readonly modeKey: string | null }
    >();
    for (const node of this.chipNodes()) {
      const mode = prerequisiteModeOf(node);
      const chips = prerequisitesOf(connections, node.id).flatMap(id => {
        const prerequisite = byId.get(id);
        if (!prerequisite) return [];
        const unitId = unitOf.get(id);
        return [
          {
            id,
            name: prerequisite.name,
            type: prerequisite.type ?? null,
            unit: unitId && unitId !== currentUnitId ? (unitNames.get(unitId) ?? null) : null,
            mode,
            completed: completed.has(id),
          },
        ];
      });
      if (!chips.length) continue;
      let modeKey: string | null = null;
      if (combinedRuleOf(node)) modeKey = 'roadmapNodes.dependency.modeCombined';
      else if (chips.length > 1) {
        modeKey =
          mode === 'OR' ? 'roadmapNodes.dependency.modeAny' : 'roadmapNodes.dependency.modeAll';
      }
      byNode.set(node.id, { chips, modeKey });
    }
    return byNode;
  });

  /** Node whose prerequisites are marked (pointer over or focus inside its row); null at rest. */
  readonly focusedNodeId = signal<string | null>(null);

  private readonly focusedPrerequisiteIds = computed(
    () =>
      new Set(
        (this.prerequisiteChips().get(this.focusedNodeId() ?? '')?.chips ?? []).map(c => c.id),
      ),
  );

  /** Role of a row while a node is in focus: the node, one it needs, or neither; null at rest. */
  dependencyRoleOf(nodeId: string): 'focus' | 'prerequisite' | 'dimmed' | null {
    const focused = this.focusedNodeId();
    // Like the teacher's list: the node in focus is marked even when it needs nothing.
    if (!focused) return null;
    if (nodeId === focused) return 'focus';
    return this.focusedPrerequisiteIds().has(nodeId) ? 'prerequisite' : 'dimmed';
  }

  focusNode(nodeId: string): void {
    if (!this.jump.isMovingFocus) this.focusedNodeId.set(nodeId);
  }

  clearFocus(): void {
    this.focusedNodeId.set(null);
  }

  onRowFocusOut(event: FocusEvent): void {
    const row = event.currentTarget as HTMLElement;
    if (!row.contains(event.relatedTarget as Node | null)) this.clearFocus();
  }

  /** Moves to the prerequisite's challenge, or to its course section when it is reading content. */
  goToPrerequisite(nodeId: string): void {
    const sections = withSubsections(this.store?.sections() ?? []);
    const unit = sections.find(section => section.activities.some(node => node.id === nodeId));
    if (!unit) return;
    const isReading = sections
      .flatMap(section => section.activities)
      .some(node => node.id === nodeId && (!!node.contentId || !!node.resourceUrl));
    this.clearFocus();
    this.jump.go(
      [unit.name],
      isReading ? `course-resource-${nodeId}` : `student-roadmap-node-${nodeId}`,
    );
  }

  /**
   * Opens the student's attempts of this course with the attempts of the challenge already open
   * (the eye of its card), without starting or resuming an attempt.
   * @param node the challenge node whose attempts the student asked for
   */
  viewAttempts(node: Activity): void {
    const courseId = this.courseCohortId();
    if (!courseId || !node.challengeId) {
      void this.router.navigate(['/attempts']);
      return;
    }
    void this.router.navigate(['/courses', courseId, 'progress', 'attempts'], {
      queryParams: { challengeId: node.challengeId },
    });
  }

  /**
   * Opens the challenge introduction from the simplified view: the student reads the statement and
   * the rules there, and starts the attempt from it (row 83). The node, its type, its unit and its
   * lives policy travel with it, so the attempt opens exactly as the node used to open it.
   * @param node the challenge node tapped
   */
  openChallenge(node: Activity): void {
    const unit = this.unit();
    if (!node.challengeId || !unit) return;
    const state = this.studentNodeState(node);
    if (state === 'loading' || state === 'blocked') return;
    if (state === 'resolved') {
      const refusal = this.repeatRefusalOf(node);
      if (refusal) {
        this.toast.info(this.blockReasonLabel(refusal));
        return;
      }
      // Only a recovery challenge can be played again once it was passed.
      if (!this.isRecovery(node)) return;
    }
    this.visits?.openChallenge(this.courseCohortId(), node.id);
    if (this.attempts.canReattach(node.id)) {
      // The student left this node's attempt while it was being created: go straight back to it.
      this.openDirectly(node, unit.id);
      return;
    }
    if (this.isRecovery(node)) {
      // The gate names the challenge a recovery node opens (it may be one the student already
      // passed), so the introduction shows the same statement the attempt will use.
      this.attempts
        .challengeOfNode(this.courseCohortId(), node.id)
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe(challengeId =>
          this.navigateToIntro(node, unit.id, challengeId ?? node.challengeId!),
        );
      return;
    }
    this.navigateToIntro(node, unit.id, node.challengeId);
  }

  /** Opens the introduction of the challenge the attempt will use, with the node's own settings. */
  private navigateToIntro(node: Activity, sectionId: string, challengeId: string): void {
    void this.router.navigate(
      ['/courses', this.courseCohortId(), 'challenges', challengeId, 'intro'],
      {
        queryParams: {
          ...challengeIntroQueryParams(node, sectionId),
          // This page, with its unit and its fragment: the attempt and the introduction return
          // here and not to the 3D world, which they were not opened from.
          returnUrl: this.returnUrlOf(sectionId),
          sectionTitle: this.sectionTitle().trim() || undefined,
        },
      },
    );
  }

  /**
   * This page's own address, pointing at the unit the student opened and at its card, so the page
   * goes back to the unit it left (the address of the origin, not a guessed route).
   * @param sectionId unit the challenge is opened from
   */
  private returnUrlOf(sectionId: string): string {
    const url = this.router.parseUrl(this.router.url);
    url.queryParams = { ...url.queryParams, sectionId };
    url.fragment = `section-${sectionId}`;
    return this.router.serializeUrl(url);
  }

  /**
   * Opens the attempt without the introduction, for an attempt that is already being created.
   * An exam node (boss) reads its modality from the Motor first: guessing would open a practical
   * exam as theoretical, so it is refused when the type cannot be read.
   * @param node the challenge node tapped
   * @param sectionId unit the attempt is opened from
   */
  private openDirectly(node: Activity, sectionId: string): void {
    const courseId = this.courseCohortId();
    const lives = this.store?.progress()?.currentLives ?? null;
    const open = (nodeType: 'theoretical-challenge' | 'practical-challenge'): void => {
      const command: OpenAttemptCommand = {
        courseId,
        nodeId: node.id,
        challengeId: node.challengeId!,
        nodeType,
        sectionId,
        livesPolicy: node.livesPolicy,
        // The attempt returns to this page, not to the world it was not opened from.
        returnUrl: this.returnUrlOf(sectionId),
        ...(node.type === 'boss' ? { isExam: true } : {}),
        ...(node.allowedItemEffects ? { allowedItemEffects: node.allowedItemEffects } : {}),
        // Recorded only once the student really enters, not when they decline the question.
        entering: () => {
          // If this attempt spends the last life, the world explains it when the student comes back.
          this.livesNotice.markAttemptOpened(courseId, sectionId, lives);
        },
      };
      this.askedEntry.set(command);
      this.attempts.open(command);
    };
    if (node.type === 'theoretical-challenge' || node.type === 'practical-challenge') {
      open(node.type);
      return;
    }
    // A student may read the introduction, not the staff catalog: the catalog lookup answers 403.
    this.challengeIntro.modality(courseId, node.challengeId!).subscribe({
      next: modality =>
        open(modality === 'PRACTICAL' ? 'practical-challenge' : 'theoretical-challenge'),
      error: error => {
        this.logger.warn('Could not read the challenge type; the attempt is not opened', error);
        this.toast.error(this.i18n.t('challengePool.modalityUnknown'));
      },
    });
  }

  /**
   * Opens the challenge of a node read-only for whoever edits the course, with a way back to this
   * section once the professor leaves the challenge.
   * @param node the challenge node clicked in the roadmap nodes list
   */
  viewChallenge(node: Activity): void {
    if (!node.challengeId) return;
    const roadmapUnitId = this.roadmapUnitId();
    const roadmapId = this.store?.roadmapId();
    void this.router.navigate(['/challenges', node.challengeId, 'view'], {
      queryParams: {
        origin: 'course',
        courseCohortId: this.courseCohortId(),
        sectionId: this.courseSectionId(),
        nodeId: node.id,
        ...(roadmapUnitId ? { nodeUnitId: roadmapUnitId } : {}),
        ...(roadmapId ? { roadmapId } : {}),
        returnUrl: this.router.url,
      },
    });
  }

  challengeIconName(node: Activity): GenericIconName {
    // The recovery challenge gives lives back: the heart is the same cue the map list uses.
    if (node.livesPolicy === 'RECOVERY') return 'heart';
    return node.type === 'practical-challenge' ? 'swords' : 'quiz';
  }

  /** Line under the challenge name: kind of challenge, obligatoriedad, and prerequisites (#581). */
  challengeDetails(node: Activity): string {
    this.i18n.lang();
    const parts: string[] = [];
    if (node.type) {
      parts.push(this.i18n.t(NODE_TYPE_LABEL[node.type]));
    }
    // A recovery challenge opens only without lives: the student must see what kind it is.
    if (node.livesPolicy === 'RECOVERY') parts.push(this.i18n.t(LIVES_POLICY_LABEL.RECOVERY));
    if (this.store) {
      const summary = nodeRequirementsOf(node, this.store, this.i18n);
      parts.push(summary.mandatoryLabel);
      parts.push(summary.ruleText);
    }
    const availability = this.availabilityOf(node);
    if (availability) parts.push(availability.label);
    return parts.join(' · ');
  }

  /** The effective unit/node window, written by the same helper as the node lists and the 3D detail. */
  private availabilityOf(
    node: Activity,
  ): { readonly label: string; readonly tone: 'neutral' | 'gold' | 'danger' } | undefined {
    this.i18n.lang();
    const section = this.unit();
    if (!section) return undefined;
    const notice = availabilityNoticeOf(effectiveAvailabilityWindowOf(section, node), {
      translate: (key, params) => this.i18n.t(key, params),
      dateTime: value => this.regional.dateTime(value),
      date: value => this.regional.date(value),
    });
    return notice ? { label: notice.label, tone: notice.tone } : undefined;
  }

  /** Map of course content id to formatted obligatoriedad and requirements for reading nodes (#581). */
  readonly resourceRequirements = computed<ReadonlyMap<string, string>>(() => {
    const store = this.store;
    const unit = this.unit();
    if (!store || !unit) return new Map();
    const map = new Map<string, string>();
    const theoryNodes = unit.activities.filter(a => a.type === 'theory');
    for (const content of this.contents()) {
      const node = theoryNodes.find(n =>
        content.type === 'FILE' || content.type === 'HTML_INTERACTIVE'
          ? n.contentId === content.id
          : !!content.externalUrl && n.resourceUrl === content.externalUrl,
      );
      if (node) {
        const summary = nodeRequirementsOf(node, store, this.i18n);
        map.set(content.id, summary.formatted);
      }
    }
    return map;
  });
  /**
   * Contents the overview shares (see `contentsBySection`). A roadmap-only unit lists every file of
   * the course, not one section's, so it always reads its own.
   */
  private readonly sharedContents = computed(() =>
    this.roadmapOnly() ? undefined : this.contentsBySection(),
  );
  private readonly usesSharedContents = computed(() => this.sharedContents() !== undefined);
  // Quiet: a failed read is the callout of this section, with its retry, not also a toast.
  // Idle while the overview shares its read, so an expanded card does not repeat the request.
  readonly contentsResource = this.contentService.listContents(
    () => (this.usesSharedContents() ? undefined : this.courseCohortId()),
    () => (this.roadmapOnly() ? undefined : this.courseSectionId()),
    () => this.roadmapOnly(),
    { quiet: true },
  );
  readonly contents = computed<readonly CourseContent[]>(() => {
    const shared = this.sharedContents();
    const contents =
      shared !== undefined
        ? (shared?.get(this.courseSectionId()) ?? [])
        : this.contentsResource.error()
          ? []
          : (this.contentsResource.value() ?? []);
    return contents.filter(content => content.status === 'READY');
  });
  /** Whether the section's files are still loading, from whichever read supplies them. */
  private readonly contentsLoading = computed(() =>
    this.usesSharedContents() ? this.sharedContents() === null : this.contentsResource.isLoading(),
  );

  /** Reads the section's files again after a change, from whichever read supplies them. */
  protected reloadContents(): void {
    if (this.usesSharedContents()) {
      this.contentsChanged.emit();
    } else {
      this.contentsResource.reload();
    }
  }

  /** Whether the section is edited: its resources are then listed as roadmap nodes. */
  readonly editNodes = input(false);
  /** Title of the section, which names its roadmap unit. */
  readonly sectionTitle = input('');

  /** The ready resources as the roadmap nodes list shows them. */
  readonly resources = computed<SectionResource[]>(() => {
    this.i18n.lang();
    return this.contents().map(content => {
      const htmlPage = isHtmlPage(content);
      const richContentFormat =
        content.type === 'HTML_INTERACTIVE'
          ? 'interactive'
          : htmlPage
            ? 'html'
            : contentPreviewKindOf(content) === 'markdown'
              ? 'markdown'
              : undefined;
      const indexing = indexingOf(content);
      return {
        id: content.id,
        courseSectionId: content.courseSectionId,
        title: content.title,
        kind: roadmapKindOf(content),
        // The icon of the kind as the resource assistant shows it: a file, a text page, a link.
        icon: richContentFormat
          ? 'book'
          : content.type === 'FILE'
            ? 'pdf'
            : contentIconName(content),
        detail: htmlPage
          ? this.i18n.t('courses.htmlPage.kind')
          : contentDetails(this.i18n, content),
        url: opensThroughCourses(content) ? null : content.externalUrl,
        ...(richContentFormat ? { richContentFormat } : {}),
        ...(indexing ? { indexing } : {}),
        // A repository opens its folders under its own row, without leaving the page.
        ...(content.type === 'GITHUB_REPO'
          ? {
              repository: true,
              expandable: true,
              kindLabel: this.i18n.t('courses.resourceList.repositoryUnnamed'),
            }
          : {}),
      };
    });
  });

  private readonly nodes = viewChild(RoadmapSectionNodesComponent);

  /** Opens the editor on a saved page, with its code already loaded. */
  editHtmlPage(contentId: string): void {
    this.openHtmlPageEditor(contentId);
  }

  /**
   * The HTML page editor of the section: a new page for the reading being created (which waits in
   * its draft and links the page on the way back), or a saved page to change.
   */
  private openHtmlPageEditor(contentId?: string): void {
    // A unit of its own roadmap has no Courses section: the page is the course's.
    const sectionId = this.roadmapOnly() ? this.linkedCourseSectionId() : this.courseSectionId();
    void this.router.navigate(
      [
        '/courses',
        this.courseCohortId(),
        'general',
        ...(sectionId ? ['sections', sectionId] : []),
        'html-page',
      ],
      { queryParams: { ...(contentId ? { contentId } : {}), returnUrl: this.router.url } },
    );
  }

  /** «Añadir contenido → Desafío»: opens the node dialog of the section's roadmap nodes. */
  addChallenge(): void {
    this.nodes()?.addChallenge();
  }

  /**
   * «Añadir contenido → Actividad o recurso»: opens the node dialog on a new reading. False when
   * the section is not a roadmap unit yet, so the card falls back to the resources page.
   */
  addContent(): boolean {
    return this.nodes()?.addContent() ?? false;
  }

  /** Whether the repository side sheet of a unit of its own roadmap is open. */
  readonly repositoryDrawerOpen = signal(false);

  /**
   * The repository side sheet published, saved or was discarded: the node dialog opens again with
   * its draft, and the repository published meanwhile gets linked to the new reading.
   */
  onRepositoryFinished(): void {
    this.repositoryDrawerOpen.set(false);
    this.reloadContents();
    this.nodes()?.resumeAfterResource();
  }

  /** «Añadir contenido → Repositorio de GitHub» in a unit of its own roadmap. */
  addRepository(): void {
    this.nodes()?.addRepository();
  }

  /**
   * Takes the teacher to make the resource a new reading needs, with the way back to this page,
   * where the node dialog opens again with the draft: the resources of the section to upload a
   * file, or the HTML page editor.
   */
  openSectionResources(target: ResourceTarget = 'file'): void {
    if (target === 'html') {
      this.openHtmlPageEditor();
      return;
    }
    if (this.roadmapOnly()) {
      // Only a unit of its own roadmap asks for a repository here; it is published for the course,
      // in a side sheet over this page.
      if (target === 'repository') {
        this.repositoryDrawerOpen.set(true);
        return;
      }
      void this.router.navigate(
        ['/courses', this.courseCohortId(), 'general', 'resources', 'new'],
        {
          queryParams: { returnUrl: this.router.url },
        },
      );
      return;
    }
    void this.router.navigate(['/courses', this.courseCohortId(), 'general', 'resources', 'new'], {
      queryParams: {
        sectionId: this.courseSectionId(),
        nodeDraft: true,
        returnUrl: this.router.url,
      },
    });
  }

  /** Opens the rules of the section's roadmap unit, as its own unit head used to. */
  openUnitRules(): void {
    this.nodes()?.openUnitRules();
  }

  /**
   * Deletes a material of the section listed as a pending node (a Courses content). A one-off
   * action: a failure is the global toast.
   */
  removeResource(contentId: string): void {
    this.contentService.deleteContent(contentId).subscribe({
      next: () => this.reloadContents(),
      // Handled: the global toast already told why.
      error: () => undefined,
    });
  }

  /** Opens a file the roadmap nodes list points at by its content id. */
  openFileById(contentId: string): void {
    const content = this.contents().find(item => item.id === contentId);
    if (content) {
      this.openFile(content);
      return;
    }

    // The roadmap can emit the click just before the contents resource finishes refreshing. Rich
    // resources already carry enough metadata to keep Markdown/HTML navigation responsive.
    const resource = this.resources().find(item => item.id === contentId);
    if (!resource?.richContentFormat) return;
    if (resource.richContentFormat === 'interactive') {
      const tree = this.router.createUrlTree(
        ['/courses', this.courseCohortId(), 'general', 'interactive', contentId],
        { queryParams: { sectionId: resource.courseSectionId ?? undefined } },
      );
      window.open(this.router.serializeUrl(tree), '_blank', 'noopener,noreferrer');
      return;
    }
    const sectionId = resource.courseSectionId ?? this.courseSectionId();
    const returnUrl = sectionId ? this.returnUrlOf(sectionId) : this.router.url;
    const sectionTitle = this.sectionTitle().trim() || undefined;
    if (resource.richContentFormat === 'html') {
      void this.router.navigate(
        ['/courses', this.courseCohortId(), 'general', 'pages', contentId],
        { queryParams: { sectionId: sectionId || undefined, returnUrl, sectionTitle } },
      );
      return;
    }
    void this.router.navigate(['/courses', this.courseCohortId(), 'files', contentId], {
      queryParams: {
        sectionId: sectionId || undefined,
        returnUrl,
        sectionTitle,
      },
    });
  }

  constructor() {
    // The page's loading screen waits for this card's files too.
    const loads = this.sectionLoadTracker;
    if (loads) {
      // Only the first read: a later reload keeps the course on screen.
      effect(() => {
        const first = this.usesSharedContents()
          ? this.sharedContents() === null
          : this.contentsResource.isLoading() && !this.contentsResource.hasValue();
        untracked(() => loads.set(this, first));
      });
      inject(DestroyRef).onDestroy(() => loads.set(this, false));
    }
    // Read-only viewers have no course status widget opening the store: open it here so the
    // student sees the unit's challenges too. A no-op when the page already opened this course.
    // Quiet both ways: every screen embedding this container (course General, section detail)
    // renders its own loading/failure/missing state, so the global toast would only repeat it.
    effect(() => {
      const id = this.courseCohortId();
      untracked(() => this.store?.ensureOpen(id));
    });

    effect(() => {
      if (this.usesSharedContents()) return;
      // The interceptor rethrows the answer as an `ApiError`: read the status with `errorStatus`.
      const status = errorStatus(this.contentsResource.error());
      if (status === 403 || status === 404) {
        this.sectionsService?.invalidateListingCache();
      }
    });
  }

  /**
   * Opens a file, or a YouTube or Vimeo video, in the viewer page of the course, with the way back
   * to this page. The viewer shows it inside the page when the browser can, and offers the new tab
   * and the download. A GitHub repository opens in its own browser.
   */
  openFile(content: CourseContent): void {
    // A reading the server locks does not open from the list either.
    const rows = this.resourceEntries().filter(entry => entry.content.id === content.id);
    // Roadmap progress is only an access restriction for the student viewing the course. Editors
    // and professors may open course materials even when the corresponding reading is locked.
    if (
      this.cohortFacade?.isStudent() === true &&
      rows.length > 0 &&
      rows.every(entry => entry.info?.state === 'blocked')
    ) {
      return;
    }
    const sectionId = content.courseSectionId ?? this.courseSectionId();
    const returnUrl = sectionId ? this.returnUrlOf(sectionId) : this.router.url;
    const sectionTitle = this.sectionTitle().trim() || undefined;
    if (content.type === 'GITHUB_REPO') {
      void this.router.navigate(['/courses', this.courseCohortId(), 'repositories', content.id], {
        queryParams: {
          sectionId: sectionId || undefined,
          returnUrl,
          sectionTitle,
        },
      });
      return;
    }
    if (content.type === 'HTML_INTERACTIVE') {
      const tree = this.router.createUrlTree(
        ['/courses', this.courseCohortId(), 'general', 'interactive', content.id],
        { queryParams: { sectionId: content.courseSectionId ?? undefined } },
      );
      window.open(this.router.serializeUrl(tree), '_blank', 'noopener,noreferrer');
      return;
    }
    const previewKind = contentPreviewKindOf(content);
    // External links render as anchors that open themselves: opening them here too would double up.
    if (content.type !== 'FILE' && previewKind !== 'video') return;
    // An HTML page is never opened as a raw file: on the app's origin it would run as the user.
    if (isHtmlPage(content)) {
      void this.router.navigate(
        ['/courses', this.courseCohortId(), 'general', 'pages', content.id],
        { queryParams: { sectionId: sectionId || undefined, returnUrl, sectionTitle } },
      );
      return;
    }
    void this.router.navigate(['/courses', this.courseCohortId(), 'files', content.id], {
      queryParams: { sectionId: sectionId || undefined, returnUrl, sectionTitle },
    });
  }
}
