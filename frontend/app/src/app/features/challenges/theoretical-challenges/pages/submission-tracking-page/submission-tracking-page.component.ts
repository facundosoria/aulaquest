import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';

import { catchError, from, map, mergeMap, of, toArray } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericDrawer,
  GenericEmptyState,
  GenericIcon,
  GenericModal,
  GenericPagination,
  GenericSearchField,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericSpinner,
  GenericStat,
  GenericSwitch,
  GenericTable,
  GenericTableCell,
  GenericTableRow,
  GenericTableRowDetail,
  GenericTextarea,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { AnnouncePaginationDirective } from '../../../../../core/a11y/pagination-announcer.directive';
import { RegionalFormatService } from '../../../../../core/format/regional-format.service';
import { valueOr } from '../../../../../core/http/safe-resource';
import { TPipe } from '../../../../../core/i18n';
import { PageComponent } from '../../../../../core/layout/page/page.component';
import { ChallengeAudienceService } from '../../data-access/challenge-audience.service';
import { ContentCatalogService } from '../../data-access/content-catalog.service';
import { StudentExceptionDrawerComponent } from '../../ui/student-exception-drawer/student-exception-drawer.component';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import { MiniProfileService, sameIds } from '../../../../../core/services/mini-profile.service';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { ErrorStateComponent } from '../../../../../core/ui/error-state/error-state.component';
import { pollEvery } from '../../../../../core/utils/poll-every';
import { ListFilterBarComponent } from '../../../../../shared/ui/list-filter-bar/list-filter-bar.component';
import { UserMiniProfileComponent } from '../../../../../shared/ui/user-mini-profile/user-mini-profile.component';
import {
  CohortParticipant,
  participantBelongsToGroup,
} from '../../../../courses/data-access/cohort-groups.models';
import { CohortGroupsService } from '../../../../courses/data-access/cohort-groups.service';
import {
  StudentException,
  StudentExceptionFailure,
  StudentExceptionRequest,
} from '../../../../roadmap/data-access/student-exceptions/student-exception.models';
import { StudentExceptionsService } from '../../../../roadmap/data-access/student-exceptions/student-exceptions.service';
import { ChallengesService } from '../../../data-access/challenges.service';
import { TrackingRow, isDelivered } from '../../../data-access/submission-tracking.models';
import { SubmissionTrackingPageComponent } from '../../../pages/submission-tracking-page/submission-tracking-page.component';
import { EvidenceEntryLinkComponent } from '../../../practical-challenges/evidence/ui/evidence-entry-link/evidence-entry-link.component';
import { AppealsCountService } from '../../data-access/appeals-count.service';
import {
  CorrectionProgress,
  correctionProgress,
  waitingAnswersByStudent,
} from '../../data-access/correction-progress.rules';
import { ManualCorrectionService } from '../../data-access/manual-correction.service';
import { injectTheoreticalContentResources } from '../../data-access/theoretical-content';

/**
 * Why the backend refused a student exception, from the HTTP status: a refused value (400), a role
 * the backend does not give (403) or a student who is not in the cohort (422). Anything else is
 * shown as an unknown failure.
 * @param status the HTTP status of the failed request, or null when unknown
 * @returns the drawer's failure key
 */
function reopenFailureOf(status: number | null): StudentExceptionFailure {
  switch (status) {
    case 400:
      return 'badRequest';
    case 403:
      return 'forbidden';
    case 422:
      return 'notEnrolled';
    default:
      return 'unknown';
  }
}

/** Human name carried by a cohort roster entry, or null when missing. */
function participantFullName(participant: CohortParticipant): string | null {
  const user = participant.user;
  const full = participant.fullName?.trim() ?? user?.fullName?.trim();
  if (full) return full;
  const composed = [
    participant.firstName ?? participant.firstNames ?? user?.firstName ?? user?.firstNames,
    participant.lastName ?? participant.lastNames ?? user?.lastName ?? user?.lastNames,
  ]
    .map(part => part?.trim())
    .filter((part): part is string => Boolean(part))
    .join(' ');
  return composed || null;
}

/** Reopenings written at the same time: a few at a time, so the backend is not flooded. */
const REOPEN_BATCH_CONCURRENCY = 5;

/** A student of a batch reopening the backend refused, with the reason the drawer would show. */
interface BatchReopenFailure {
  studentId: string;
  name: string;
  reason: StudentExceptionFailure;
}

/** Outcome of a batch reopening: how many students got their exception and who did not. */
interface BatchReopenSummary {
  created: number;
  failed: BatchReopenFailure[];
}

/** Own view: keeps the reads and actions of the shared tracking and adds the theoretical metrics. */
@Component({
  selector: 'app-theoretical-submission-tracking-page',
  imports: [
    AnnouncePaginationDirective,
    ErrorStateComponent,
    ListFilterBarComponent,
    PageComponent,
    OverlayFocusDirective,
    StudentExceptionDrawerComponent,
    GenericConfirmModal,
    GenericDrawer,
    TPipe,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericEmptyState,
    GenericIcon,
    GenericModal,
    GenericPagination,
    GenericSearchField,
    GenericSelect,
    RouterLink,
    GenericSkeleton,
    GenericSpinner,
    GenericStat,
    GenericSwitch,
    GenericTable,
    GenericTableCell,
    GenericTableRowDetail,
    GenericTextarea,
    GenericTooltip,
    EvidenceEntryLinkComponent,
    UserMiniProfileComponent,
  ],
  templateUrl: './submission-tracking-page.component.html',
  styleUrl: './submission-tracking-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TheoreticalSubmissionTrackingPageComponent extends SubmissionTrackingPageComponent {
  private readonly rectificationRouter = inject(Router);
  private readonly challenges = inject(ChallengesService);
  private readonly appealsService = inject(AppealsCountService);
  private readonly contentCatalog = inject(ContentCatalogService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly studentNames = inject(MiniProfileService);
  private readonly correctionService = inject(ManualCorrectionService);
  private readonly sessionPermissions = inject(PermissionsService);
  private readonly audienceService = inject(ChallengeAudienceService);
  private readonly audienceFormat = inject(RegionalFormatService);
  private readonly exceptionsService = inject(StudentExceptionsService);
  private readonly toastService = inject(ToastService);
  private readonly cohortGroups = inject(CohortGroupsService);

  /**
   * Rows whose name came back null (e.g. a student absent from the roster) are named by their
   * account in one batch read per visible page.
   */
  private readonly accountNames = rxResource({
    params: computed(
      () => {
        const ids = [
          ...new Set(
            this.rows()
              .filter(row => !row.name)
              .map(row => row.studentId),
          ),
        ].sort();
        return ids.length ? ids : undefined;
      },
      { equal: sameIds },
    ),
    stream: ({ params }) => this.studentNames.names(params),
  });

  /** The row's name, else the name of the account; null while neither is known. */
  private nameOf(row: TrackingRow): string | null {
    return row.name ?? this.accountNames.value()?.get(row.studentId) ?? null;
  }

  override studentLabel(row: TrackingRow): string {
    return this.nameOf(row) ?? super.studentLabel(row);
  }

  readonly challengeId = computed(() => this.context()?.challengeId);
  readonly audienceCohortId = computed(() => this.context()?.cohortId ?? null);
  private readonly audienceDestroy = inject(DestroyRef);
  /**
   * The audience, read once with the page and read again each time the drawer opens, so the drawer
   * shows the one stored now. QA H-07 filters the table with it: a student out of a restricted
   * audience has nothing to start, and counting them as "not started" mixes "did not do it" with
   * "was not theirs".
   */
  readonly audience = this.audienceService.audienceResource(() => this.challengeId());
  /**
   * The audience read, or undefined while unknown or after a failed read. The resource's `value()`
   * throws while it is in error, and the drawer's content is evaluated even when it is closed: a
   * failed read must leave the page as it is (everyone counted), not break its render.
   */
  readonly currentAudience = computed(() =>
    this.audience.hasValue() ? this.audience.value() : undefined,
  );
  /** The students admitted, or null while unknown or when the challenge is for everyone. */
  private readonly admitted = computed<ReadonlySet<string> | null>(() => {
    const audience = this.currentAudience();
    if (audience?.mode !== 'RESTRICTED' || !audience.admittedStudentIds) return null;
    return new Set(audience.admittedStudentIds);
  });

  /**
   * Leaves out the students the audience does not admit, unless they have an attempt: what they did
   * still counts. While the audience is unknown, everyone stays.
   * @param row the row of one student
   * @returns true to show and count it
   */
  protected override isTracked(row: TrackingRow): boolean {
    const admitted = this.admitted();
    return !admitted || admitted.has(row.studentId) || row.attempt !== null;
  }

  private readonly contentResources = injectTheoreticalContentResources(
    this.challenges,
    this.challengeId,
  );
  readonly hasQuiz = this.contentResources.hasQuiz;
  private readonly quizHistory = this.contentCatalog.historyResource(() =>
    this.hasQuiz() ? this.challengeId() : undefined,
  );
  /**
   * The version of the quiz the students answer: the engine keeps its own number for the challenge
   * (it only moves when the challenge is published again), while editing or restoring the quiz moves
   * this one, the same number the rectification and the history show.
   */
  protected readonly quizVersion = computed(() => {
    // A failed history read leaves the version unknown (the engine's number is shown): value() would throw.
    const numbers = (valueOr(this.quizHistory, undefined) ?? []).map(entry => entry.versionNumber);
    return numbers.length > 0 ? Math.max(...numbers) : undefined;
  });

  /** The correction queue and its counts in the course of the URL, for who may correct. */
  private readonly courseCorrections = this.correctionService.courseCorrections(() =>
    this.sessionPermissions.can('correctTheoreticalAnswers') ? this.context()?.cohortId : undefined,
  );

  /**
   * Where the correction of each student's attempt stands, by student. Empty while the course queue
   * is unknown or could not be read: each row then keeps the engine's state.
   */
  readonly progressByStudent = computed<ReadonlyMap<string, CorrectionProgress>>(() => {
    const queue = this.courseCorrections.queue;
    const challengeId = this.challengeId();
    if (!challengeId || !queue.hasValue()) return new Map();
    const waiting = waitingAnswersByStudent(queue.value() ?? [], challengeId);
    const progress = new Map<string, CorrectionProgress>();
    for (const row of this.rows()) {
      const value = correctionProgress(row.attempt, waiting.get(row.studentId) ?? []);
      if (value) progress.set(row.studentId, value);
    }
    return progress;
  });

  /** Some correction is still running: the screen reads its data again until none is. */
  readonly correctionsInProgress = computed(() =>
    [...this.progressByStudent().values()].includes('inProgress'),
  );

  /** Polite announcement of the corrections that just became ready, for screen readers. */
  readonly progressAnnouncement = signal('');

  /** The students whose correction was in progress at the previous read. */
  private inProgressBefore = new Set<string>();

  constructor() {
    super();
    // Documented exception (Plan 05): manual-correction queue state comes from tpi-theoretical-challenge
    // (out of scope for engine SSE invalidations) and only triggers reloads while corrections run.
    pollEvery(() => this.refreshCorrections(), {
      isBusy: () =>
        this.courseCorrections.queue.isLoading() ||
        this.courseCorrections.pendingByContent.isLoading() ||
        this.pageResource.isLoading(),
    });
    effect(() => {
      const progress = this.progressByStudent();
      untracked(() => this.announceReady(progress));
    });
  }

  /**
   * One tick of the poll: while some correction runs, reads the course queue and its counts again,
   * and the attempts too while some delivered attempt has not reached the queue yet.
   */
  private refreshCorrections(): void {
    if (!this.correctionsInProgress()) return;
    this.courseCorrections.queue.reload();
    this.courseCorrections.pendingByContent.reload();
    const waiting = this.courseCorrections.queue.hasValue()
      ? waitingAnswersByStudent(
          this.courseCorrections.queue.value() ?? [],
          this.challengeId() ?? '',
        )
      : new Map();
    const dispatching = this.rows().some(
      row =>
        this.progressByStudent().get(row.studentId) === 'inProgress' && !waiting.has(row.studentId),
    );
    if (dispatching) this.reloadInBackground();
  }

  /** Names the students whose correction went from in progress to ready since the last read. */
  private announceReady(progress: ReadonlyMap<string, CorrectionProgress>): void {
    const ready = this.rows()
      .filter(
        row => this.inProgressBefore.has(row.studentId) && progress.get(row.studentId) === 'ready',
      )
      .map(row => this.studentLabel(row));
    this.inProgressBefore = new Set(
      [...progress].filter(([, value]) => value === 'inProgress').map(([studentId]) => studentId),
    );
    if (ready.length) {
      this.progressAnnouncement.set(
        this.i18n.t('submissionTracking.correctionProgress.readyAnnouncement', {
          names: ready.join(', '),
        }),
      );
    }
  }

  /** The correction progress of a row's attempt, or null when the engine's state applies. */
  progressOf(row: TrackingRow): CorrectionProgress | null {
    return this.progressByStudent().get(row.studentId) ?? null;
  }

  override stateLabel(row: TrackingRow): string {
    const progress = this.progressOf(row);
    return progress
      ? this.i18n.t('submissionTracking.correctionProgress.' + progress)
      : super.stateLabel(row);
  }

  override stateTone(row: TrackingRow): 'primary' | 'gold' | 'success' | 'danger' | 'neutral' {
    return this.progressOf(row) === 'ready' ? 'primary' : super.stateTone(row);
  }
  // Counted per challenge, so the appeals of every version add up; without a quiz there is none.
  readonly appealsResource = this.appealsService.resource(
    () => (this.hasQuiz() ? this.challengeId() : undefined),
    () => this.context()?.cohortId,
  );

  readonly appealsCount = computed(() => this.appealsResource.value()?.pending);

  readonly isAppealsLoading = computed(
    () =>
      this.appealsResource.isLoading() ||
      this.contentResources.challenge.isLoading() ||
      this.contentResources.versions.isLoading(),
  );

  readonly hasAppealsError = computed(
    () =>
      !!this.appealsResource.error() ||
      !!this.contentResources.challenge.error() ||
      !!this.contentResources.versions.error(),
  );

  readonly appealsValue = computed<string | number>(() => {
    if (this.isAppealsLoading()) return '—';
    if (this.hasAppealsError() || !this.hasQuiz()) return '—';
    return this.appealsCount() ?? '—';
  });

  readonly appealsTone = computed<'gold' | 'neutral'>(() => {
    const count = this.appealsCount();
    return count !== undefined && count > 0 && !this.isAppealsLoading() && !this.hasAppealsError()
      ? 'gold'
      : 'neutral';
  });

  readonly appealsTooltipText = computed(() => {
    if (this.hasAppealsError()) {
      return this.i18n.t('submissionTracking.appealsError');
    }
    if (!this.hasQuiz()) {
      return this.i18n.t('submissionTracking.appealsNoContent');
    }
    return this.i18n.t('submissionTracking.appealsTooltip');
  });

  readonly appealsAriaLabel = computed(() => {
    const label = this.i18n.t('submissionTracking.appealedQuestions');
    const value = this.appealsValue();
    const tip = this.appealsTooltipText();
    return `${label}: ${value}. ${tip}`;
  });

  /** Back to the actual entry screen, else the Entregas tab of the cohort, else the courses list. */
  readonly courseTree = computed(() => this.backTree());

  /**
   * The grading of this challenge in this course, for who may correct. It is offered only once the
   * pending answers of the challenge are known and there is at least one: the grading page needs its
   * content, and without it the page would send the professor back to the gradebook. The counts are
   * the course's, read again while some correction is in progress, so it shows up without a reload.
   */
  readonly correctionsTarget = computed(() => {
    const cohortId = this.context()?.cohortId;
    const challengeId = this.challengeId();
    if (!cohortId || !challengeId || !this.sessionPermissions.can('correctTheoreticalAnswers')) {
      return null;
    }
    const groups = this.courseCorrections.pendingByContent;
    const group = groups.hasValue()
      ? (groups.value() ?? []).find(item => item.challengeId === challengeId && item.pending > 0)
      : undefined;
    return group
      ? {
          commands: ['/courses', cohortId, 'grades', 'corrections'],
          queryParams: { content: group.contentId },
        }
      : null;
  });

  /** Only a delivered attempt has a view to open: the others answer 404. */
  protected readonly isDelivered = isDelivered;

  /**
   * The theoretical delivery of an attempt (10.2): offered to whoever the screen it opens lets in
   * (the PROFESSOR role of the session, the same check as its route). The cohort role is not read:
   * the cohort does not always carry it, and the back still decides what each role may change.
   */
  override readonly showsTeacherReview = computed(
    () =>
      this.header()?.challenge.type === 'THEORETICAL' && this.tokenStore.hasAnyRole(['PROFESSOR']),
  );

  /**
   * Opens the professor view of one delivered attempt, keeping the course it was opened from. The
   * challenge and the student travel in the URL so the view can list the student's other attempts.
   * The student's name travels in the navigation state, so the view does not look the student up.
   */
  openTeacherReview(attemptId: string, row: TrackingRow): void {
    const context = this.context();
    void this.rectificationRouter.navigate(
      ['/challenges/theoretical/teacher/attempts', attemptId],
      {
        queryParams: {
          cohortId: context?.cohortId,
          challengeId: context?.challengeId,
          studentId: row.studentId,
          from: 'tracking',
        },
        state: { studentName: this.nameOf(row) },
      },
    );
  }

  /**
   * Reopening for one student is the roadmap's write (`roadmap.graph.write`, the same code the
   * node editor needs). The screen offers it only where the backend lets the role write.
   */
  readonly canEditReopenings = computed(
    () => this.sessionPermissions.can('editRoadmap') && !!this.challengeId(),
  );

  /** The roadmap nodes that hold this challenge in the course, read once per challenge. */
  readonly challengeNodes = rxResource({
    params: computed(() => {
      const cohortId = this.audienceCohortId();
      const challengeId = this.challengeId();
      return this.canEditReopenings() && cohortId && challengeId
        ? { cohortId, challengeId }
        : undefined;
    }),
    stream: ({ params }) =>
      this.exceptionsService.nodesOfChallenge(params.cohortId, params.challengeId),
  });

  /** The node the exceptions are read and written by: only a challenge placed once has one. */
  readonly reopenNodeId = computed(() => {
    const nodes = this.challengeNodes.value() ?? [];
    return nodes.length === 1 ? nodes[0] : null;
  });

  /** A challenge on more than one node cannot be reopened per student yet: the screen says so. */
  readonly multipleNodes = computed(() => (this.challengeNodes.value()?.length ?? 0) > 1);

  readonly reopenings = rxResource({
    params: computed(() =>
      this.canEditReopenings() ? (this.reopenNodeId() ?? undefined) : undefined,
    ),
    stream: ({ params }) => this.exceptionsService.listStudentExceptions(params),
  });

  /** The exception of each student on this node, by student id. */
  readonly reopeningByStudent = computed(
    () =>
      new Map<string, StudentException>(
        (this.reopenings.value() ?? []).map(item => [item.studentId, item]),
      ),
  );

  /** The live exceptions with the name of their student, for the list. */
  readonly reopeningRows = computed(() =>
    (this.reopenings.value() ?? []).map(item => ({
      item,
      name: this.reopeningStudentName(item.studentId),
    })),
  );

  /** The student whose exception the drawer edits, or null while it is closed. */
  readonly reopenTarget = signal<{ studentId: string; name: string } | null>(null);
  readonly reopenSaving = signal(false);
  readonly reopenFailure = signal<StudentExceptionFailure | null>(null);
  /** The student whose exception the professor is about to remove, or null. */
  readonly removalTarget = signal<{ studentId: string; name: string } | null>(null);
  readonly removalFailed = signal(false);

  /** The cohort of the reopenings, read only for who may edit the map; the batch picks from it. */
  private readonly reopenCohortId = (): string | undefined =>
    this.canEditReopenings() ? (this.audienceCohortId() ?? undefined) : undefined;
  readonly groups = this.cohortGroups.listGroups(() => this.reopenCohortId(), { quiet: true });
  /** The whole roster of students, every page of it, as the audience picker reads it. */
  readonly roster = this.cohortGroups.listAllStudents(() => this.reopenCohortId(), {
    quiet: true,
  });
  /** A group is picked only from the complete roster: a partial one would tick part of it. */
  readonly rosterReady = computed(() => !this.roster.loading() && !this.roster.error());
  readonly groupOptions = computed<GenericSelectOption[]>(() =>
    (this.groups.value() ?? []).map(group => ({ value: group.id, label: group.name })),
  );
  /** The students picked for a batch reopening, by student id (persisted across server pages). */
  readonly batchPicked = signal<ReadonlySet<string>>(new Set());
  readonly batchCount = computed(() => this.batchPicked().size);
  /** The batch is offered where a single reopening is: who may edit the map, one node. */
  readonly canReopenBatch = computed(() => this.canEditReopenings() && !!this.reopenNodeId());
  /** The batch counts the reopenings it would replace from the list: it waits until the list is read. */
  readonly batchReady = computed(
    () => this.reopenings.hasValue() && !this.reopenings.isLoading() && !this.reopenings.error(),
  );
  /** The students the batch drawer reopens, or null while it is closed. */
  readonly batchTargets = signal<{ studentId: string; name: string }[] | null>(null);
  readonly batchTargetNames = computed(() =>
    (this.batchTargets() ?? []).map(target => target.name),
  );
  readonly batchSaving = signal(false);
  readonly batchSummary = signal<BatchReopenSummary | null>(null);
  /** The group of the selector; it is cleared after each pick so the same group can be chosen again. */
  readonly groupPick = signal('');

  /** Resolves a student's name across the current page, full roster, and account names cache. */
  private reopeningStudentName(studentId: string): string {
    const row = this.rows().find(candidate => candidate.studentId === studentId);
    const fromRow = row ? this.nameOf(row) : null;
    if (fromRow) return fromRow;
    const participant = this.roster.students().find(candidate => candidate.userId === studentId);
    const fromRoster = participant ? participantFullName(participant) : null;
    return (
      fromRoster ??
      this.accountNames.value()?.get(studentId) ??
      this.i18n.t('studentException.unknownStudent')
    );
  }

  /** A date of the list, in the regional format of the session. */
  dateOf(instant: string): string {
    return this.audienceFormat.dateTime(instant);
  }

  openReopen(row: TrackingRow): void {
    this.reopenFailure.set(null);
    this.reopenTarget.set({ studentId: row.studentId, name: this.studentLabel(row) });
  }

  openReopenFromList(studentId: string): void {
    this.reopenFailure.set(null);
    this.reopenTarget.set({ studentId, name: this.reopeningStudentName(studentId) });
  }

  closeReopen(): void {
    this.reopenTarget.set(null);
  }

  /** Writes the exception of the student the drawer is for. */
  saveReopen(request: StudentExceptionRequest): void {
    const target = this.reopenTarget();
    const nodeId = this.reopenNodeId();
    if (!target || !nodeId) return;
    this.reopenSaving.set(true);
    this.reopenFailure.set(null);
    this.exceptionsService
      .putStudentException(nodeId, target.studentId, request)
      .pipe(takeUntilDestroyed(this.audienceDestroy))
      .subscribe({
        next: () => {
          this.reopenSaving.set(false);
          this.reopenTarget.set(null);
          this.reopenings.reload();
          this.toastService.success(this.i18n.t('studentException.saved', { name: target.name }));
        },
        error: (error: unknown) => {
          this.reopenSaving.set(false);
          this.reopenFailure.set(reopenFailureOf(httpStatusOf(error)));
        },
      });
  }

  /** Asks to remove the exception the drawer is editing; the professor confirms it next. */
  askRemoval(): void {
    const target = this.reopenTarget();
    if (!target) return;
    this.reopenTarget.set(null);
    this.removalFailed.set(false);
    this.removalTarget.set(target);
  }

  askRemovalFromList(studentId: string): void {
    this.removalFailed.set(false);
    this.removalTarget.set({ studentId, name: this.reopeningStudentName(studentId) });
  }

  cancelRemoval(): void {
    this.removalTarget.set(null);
  }

  /** Removes the exception of the student asked for, after the professor confirmed it. */
  confirmRemoval(): void {
    const target = this.removalTarget();
    const nodeId = this.reopenNodeId();
    if (!target || !nodeId) return;
    this.removalFailed.set(false);
    // The modal closes itself when confirmed: forget the target now, so the next ask opens a new
    // one even after a failure (the flag of the page says what went wrong).
    this.removalTarget.set(null);
    this.exceptionsService
      .deleteStudentException(nodeId, target.studentId)
      .pipe(takeUntilDestroyed(this.audienceDestroy))
      .subscribe({
        next: () => {
          this.reopenings.reload();
          this.toastService.success(this.i18n.t('studentException.removed'));
        },
        error: () => this.removalFailed.set(true),
      });
  }

  /**
   * The table's own selection (UI Kit): every visible row whose student id is in `batchPicked` is
   * ticked. Students picked on other pages keep their pick in `batchPicked`.
   */
  readonly selectedRowKeys = computed(() => {
    const picked = this.batchPicked();
    return this.rows()
      .filter(row => picked.has(row.studentId))
      .map(row => row.id);
  });

  /** Names the checkbox of each row by its student, without repeating the name on screen. */
  readonly selectRowLabel = (row: GenericTableRow): string =>
    this.i18n.t('studentException.batch.pickFor', { name: this.studentLabel(this.rowFor(row)) });

  readonly selectionAnnouncement = (count: number): string =>
    this.i18n.t('studentException.batch.selected', { count });

  /**
   * Updates `batchPicked` for the students currently shown on this page (`row.id === studentId`),
   * preserving every student picked on other server pages.
   * @param keys the ticked row keys reported by the table for the current page
   */
  selectTableRows(keys: string[]): void {
    const ticked = new Set(keys);
    const next = new Set(this.batchPicked());
    for (const row of this.rows()) {
      if (ticked.has(row.id)) next.add(row.studentId);
      else next.delete(row.studentId);
    }
    this.batchPicked.set(next);
  }

  /** Whether the checkbox of a student is ticked for the batch. */
  isBatchPicked(studentId: string): boolean {
    return this.batchPicked().has(studentId);
  }

  /** Ticks or unticks one student for the batch. */
  toggleBatchStudent(studentId: string, picked: boolean): void {
    const next = new Set(this.batchPicked());
    if (picked) next.add(studentId);
    else next.delete(studentId);
    this.batchPicked.set(next);
  }

  /**
   * Ticks every student of the chosen group across the full cohort roster (all pages, not only the
   * visible rows). Adds to the existing pick.
   * @param groupId the group of the selector, or an empty value
   */
  pickGroup(groupId: string): void {
    this.groupPick.set('');
    if (!groupId || !this.rosterReady()) return;
    const members = this.roster
      .students()
      .filter(participant => participantBelongsToGroup(participant, groupId))
      .map(participant => participant.userId)
      .filter((id): id is string => !!id);
    if (!members.length) return;
    const next = new Set(this.batchPicked());
    for (const studentId of members) next.add(studentId);
    this.batchPicked.set(next);
  }

  /** Opens the batch drawer for every picked student across pages, naming them from the roster. */
  openBatch(): void {
    const pickedIds = [...this.batchPicked()];
    if (!pickedIds.length || !this.batchReady()) return;
    this.batchSummary.set(null);
    this.reopenFailure.set(null);
    this.batchTargets.set(
      pickedIds.map(studentId => ({
        studentId,
        name: this.reopeningStudentName(studentId),
      })),
    );
  }

  /** Closes the batch drawer, unless the batch is being written: the progress stays in view. */
  closeBatch(): void {
    if (this.batchSaving()) return;
    this.batchTargets.set(null);
  }

  /** How many of the students of the batch already have a reopening that the batch would replace. */
  readonly batchOverwriteCount = computed(
    () =>
      (this.batchTargets() ?? []).filter(target => this.reopeningByStudent().has(target.studentId))
        .length,
  );

  /**
   * Writes the same values to every student of the batch, a few at a time. One refusal does not stop
   * the rest: each failure is kept with its name and reason, and the summary reports them at the end.
   * @param request the values the professor confirmed
   */
  saveBatch(request: StudentExceptionRequest): void {
    const targets = this.batchTargets();
    const nodeId = this.reopenNodeId();
    if (!targets || !nodeId || this.batchSaving()) return;
    this.batchSaving.set(true);
    from(targets)
      .pipe(
        mergeMap(
          target =>
            this.exceptionsService.putStudentException(nodeId, target.studentId, request).pipe(
              map((): BatchReopenFailure | null => null),
              catchError((error: unknown) =>
                of<BatchReopenFailure | null>({
                  studentId: target.studentId,
                  name: target.name,
                  reason: reopenFailureOf(httpStatusOf(error)),
                }),
              ),
            ),
          REOPEN_BATCH_CONCURRENCY,
        ),
        toArray(),
        takeUntilDestroyed(this.audienceDestroy),
      )
      .subscribe(outcomes => this.finishBatch(targets.length, outcomes));
  }

  /** Shows the summary of a batch and keeps ticked only the students who were not reopened. */
  private finishBatch(total: number, outcomes: (BatchReopenFailure | null)[]): void {
    const failed = outcomes.filter((item): item is BatchReopenFailure => item !== null);
    this.batchSaving.set(false);
    this.batchTargets.set(null);
    this.batchPicked.set(new Set(failed.map(item => item.studentId)));
    this.batchSummary.set({ created: total - failed.length, failed });
    this.reopenings.reload();
  }

  /** One line of the batch summary: the student who was not reopened and why. */
  batchFailureText(item: BatchReopenFailure): string {
    return this.i18n.t('studentException.batch.failure', {
      name: item.name,
      reason: this.i18n.t('studentException.failure.' + item.reason),
    });
  }

  /** Title of the batch summary: all created, or how many were and how many were not. */
  batchSummaryTitle(summary: BatchReopenSummary): string {
    return summary.failed.length
      ? this.i18n.t('studentException.batch.partial', {
          created: summary.created,
          failed: summary.failed.length,
        })
      : this.i18n.t('studentException.batch.done', { created: summary.created });
  }

  openIntegrity(): void {
    const context = this.context();
    if (context)
      void this.rectificationRouter.navigate(['/challenges/theoretical/integrity'], {
        queryParams: { cohortId: context.cohortId, challengeId: context.challengeId },
      });
  }

  rectify(): void {
    const challengeId = this.context()?.challengeId;
    if (challengeId)
      void this.rectificationRouter.navigate(['/challenges/theoretical', challengeId, 'rectify'], {
        queryParams: { cohortId: this.context()?.cohortId },
      });
  }
}
