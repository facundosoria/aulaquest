import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericDisclosure,
  GenericEmptyState,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import {
  BreadcrumbService,
  PageCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { AppDateTimePipe } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { cohortDisplayName } from '../../../../courses/data-access/cohort-settings.models';
import { ChallengesService } from '../../../data-access/challenges.service';
import { readChallengeAuthoringContext } from '../../../utils/challenge-authoring-context.util';
import { CohortParticipant } from '../../../../courses/data-access/cohort-participant.models';
import { CohortParticipantsService } from '../../../../courses/data-access/cohort-participants.service';
import { ChallengeHistoryEntry } from '../../data-access/content-catalog.models';
import { QUIZ_RETURNS, quizReturnUrl } from '../../data-access/quiz-links';
import { PageComponent } from '../../../../../core/layout/page/page.component';
import { entryDetail, entryTitle, restoredEntry } from './quiz-history-detail';
import { formatCents, gradeScaleOf, toScaleCents } from '../../data-access/grade-scale';
import { ContentCatalogService } from '../../data-access/content-catalog.service';

/** Questions listed with their points before and after; past this the rest is a count, not more lines. */
const MAX_POINT_LINES = 5;

/** The roles that can edit a quiz, the only ones a history entry can name. */
const EDITOR_ROLES: readonly string[] = ['PROFESSOR', 'GESTOR'];

/** A question of a snapshot the backend saved with the entry. */
interface SnapshotQuestion {
  itemVersionId: number;
  order: number;
  points: number;
}

function snapshotQuestions(snapshot: unknown): SnapshotQuestion[] {
  const items = (snapshot as { items?: unknown } | null | undefined)?.items;
  return Array.isArray(items) ? (items as SnapshotQuestion[]) : [];
}

/** What the course calls a person: their full name, or the two names it holds apart. */
function personName(person: CohortParticipant): string {
  const full = person.fullName?.trim();
  if (full) return full;
  return `${person.firstName ?? ''} ${person.lastName ?? ''}`.trim();
}

@Component({
  selector: 'app-quiz-history-page',
  imports: [
    AppDateTimePipe,
    RouterLink,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericConfirmModal,
    GenericDisclosure,
    GenericEmptyState,
    GenericSkeleton,
    PageComponent,
    TPipe,
  ],
  template: `
    <section class="history-page" [attr.aria-busy]="history.isLoading() || restoring()">
      <app-page
        [title]="'quizHistory.title' | t"
        [backLink]="backTree()"
        [backLabel]="backLabelKey | t"
      />
      <p class="tpi-sr-only" role="status">
        @if (history.isLoading()) {
          {{ 'quizHistory.loading' | t }}
        }
      </p>
      @if (history.isLoading() && !history.value()) {
        <generic-skeleton variant="text" [lines]="4" />
      } @else if (history.error()) {
        <generic-callout tone="danger" [title]="'quizHistory.loadFailed' | t">
          <generic-button variant="secondary" (click)="history.reload()">
            {{ 'quizHistory.retry' | t }}
          </generic-button>
        </generic-callout>
      } @else if (!history.value()?.length) {
        <generic-empty-state [title]="'quizHistory.empty' | t" />
      } @else {
        <ol>
          @for (entry of history.value() ?? []; track entry.id) {
            <li>
              <generic-disclosure [title]="title(entry)" [summary]="detail(entry)">
                <p>{{ actorLine(entry) }}</p>
                <p>{{ entry.occurredAt | appDateTime }}</p>
                @for (line of pointLines(entry); track $index) {
                  <p class="point-change">{{ line }}</p>
                }
                <div class="entry-actions">
                  <a
                    genericButton
                    variant="secondary"
                    [routerLink]="['/challenges/theoretical/quizzes', entry.contentId, 'preview']"
                    [queryParams]="previewQuery()"
                  >
                    {{ 'quizHistory.viewVersion' | t }}
                  </a>
                  @if (canRestore() && entry.operation !== 'DEACTIVATE') {
                    <generic-button variant="primary" (click)="selected.set(entry)">
                      {{ 'quizHistory.restore' | t }}
                    </generic-button>
                  }
                </div>
              </generic-disclosure>
            </li>
          }
        </ol>
      }
      @if (error()) {
        <generic-callout tone="danger" [title]="'quizHistory.actionFailed' | t">
          <p>{{ error() }}</p>
        </generic-callout>
      }
      @if (selected(); as entry) {
        <generic-confirm-modal
          [open]="true"
          [title]="'quizHistory.confirmTitle' | t"
          [message]="'quizHistory.confirmMessage' | t: { number: entry.versionNumber }"
          [confirmLabel]="'quizHistory.restore' | t"
          [cancelLabel]="'quizHistory.cancel' | t"
          (confirmed)="restore(entry)"
          (cancelled)="selected.set(null)"
        />
      }
    </section>
  `,
  styles: [
    `
      .history-page {
        display: grid;
        gap: var(--page-gap);
      }

      .entry-actions {
        display: flex;
        flex-wrap: wrap;
        gap: var(--space-2);
        justify-content: flex-end;
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class QuizHistoryPageComponent implements OnInit {
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly participants = inject(CohortParticipantsService);
  /** What the entry link carried: the preview of a version hands it back to this screen. */
  private readonly entryContext = readChallengeAuthoringContext(this.route.snapshot.queryParamMap);
  readonly challengeId = input.required<string>();
  readonly courseCohortId = input<string>();
  private readonly catalog = inject(ContentCatalogService);
  private readonly context = inject(CohortContextFacade);
  private readonly permissions = inject(PermissionsService);
  private readonly challenges = inject(ChallengesService);
  private readonly i18n = inject(I18nPort);
  readonly history = this.catalog.historyResource(() => this.challengeId());
  readonly challenge = this.challenges.getChallengeResource(() => this.challengeId());
  readonly canRestore = computed(
    () =>
      !!this.courseCohortId() &&
      this.context.cohort()?.id === this.courseCohortId() &&
      (!this.context.membership() ||
        this.context.membership()?.courseCohortId === this.courseCohortId()) &&
      this.context.canWrite() &&
      this.permissions.can('writeTheoreticalQuizzes') &&
      this.challenge.hasValue() &&
      this.challenge.value()?.status !== 'ARCHIVED',
  );
  /** Who can edit the quiz in the course: the history names them, it only holds their ids. */
  private readonly editors = EDITOR_ROLES.map(role =>
    this.participants.getCohortParticipantsResource(
      () => this.courseCohortId(),
      () => '',
      () => role,
      () => 0,
      () => 100,
      { quiet: true },
    ),
  );
  private readonly editorNames = computed(
    () =>
      new Map(
        this.editors
          .flatMap(editors => (editors.hasValue() ? (editors.value()?.content ?? []) : []))
          .map((person): [string, string] => [person.userId, personName(person)])
          .filter(([, name]) => name !== ''),
      ),
  );
  /** The query of the link to a version's preview: where it came from, and which quiz and course. */
  protected readonly previewQuery = computed(() => ({
    from: 'history',
    challengeId: this.challengeId(),
    ...this.entryContext,
  }));
  /** Opened from the challenge steps: the way back is «Contenido» there, not the quiz's own page. */
  private readonly fromSteps =
    this.entryContext.returnTo === 'content' && !!this.entryContext.returnUrl;
  protected readonly backLabelKey = this.fromSteps
    ? 'challengeNodeCreate.editTitle'
    : QUIZ_RETURNS.editor.labelKey;
  /** Where the history goes back to: the link above the title and the crumb share it. */
  protected readonly backUrl = computed(() =>
    this.fromSteps && this.entryContext.returnUrl
      ? this.entryContext.returnUrl
      : quizReturnUrl(this.router, 'editor', this.challengeId(), this.entryContext),
  );
  /** The link needs a tree: as a string, routerLink would read its query as part of the path (404). */
  protected readonly backTree = computed(() => this.router.parseUrl(this.backUrl()));
  readonly selected = signal<ChallengeHistoryEntry | null>(null);
  readonly restoring = signal(false);
  readonly error = signal<string | null>(null);

  constructor() {
    // Place-based trail: Mis cursos > <Course> > Editar desafío / Mi cuestionario.
    inject(BreadcrumbService).bindParentCrumb(() => {
      this.i18n.lang();
      const courseId = this.courseCohortId();
      const cohort = this.context.cohort();
      const crumbs: PageCrumb[] = [];
      if (courseId) {
        crumbs.push({ label: this.i18n.t('navbar.items.courses'), path: '/courses' });
        if (cohort?.id === courseId) {
          crumbs.push({
            label: cohortDisplayName(cohort),
            path: `/courses/${encodeURIComponent(courseId)}/general`,
          });
        }
      }
      crumbs.push({ label: this.i18n.t(this.backLabelKey), path: this.backUrl() });
      return crumbs;
    });
  }

  ngOnInit(): void {
    const id = this.courseCohortId();
    if (id) this.context.loadCohort(id);
  }

  /** Who changed it: their name and, when they are a teacher or a manager, their role. */
  actorLine(entry: ChallengeHistoryEntry): string {
    const actor = this.editorNames().get(entry.actorId) ?? this.i18n.t('quizHistory.actorUnknown');
    const role = entry.actorRole && EDITOR_ROLES.includes(entry.actorRole) ? entry.actorRole : null;
    return role
      ? this.i18n.t('quizHistory.actor', { actor, role: this.i18n.t(`quizHistory.roles.${role}`) })
      : this.i18n.t('quizHistory.actorNoRole', { actor });
  }

  /** The questions whose points changed, as the professor reads them: by position, in the quiz scale. */
  pointLines(entry: ChallengeHistoryEntry): string[] {
    if (entry.operation !== 'EDIT_POINTS') return [];
    const before = new Map(
      snapshotQuestions(entry.detail['before']).map(question => [question.itemVersionId, question]),
    );
    const after = entry.detail['after'];
    const scale = gradeScaleOf((after as { gradeScale?: 10 | 100 } | undefined)?.gradeScale);
    const show = (points: number): string => formatCents(toScaleCents(points, scale));
    const changed = snapshotQuestions(after).filter(question => {
      const was = before.get(question.itemVersionId);
      return was !== undefined && Number(was.points) !== Number(question.points);
    });
    const lines = changed.slice(0, MAX_POINT_LINES).map(question =>
      this.i18n.t('quizHistory.pointChange', {
        position: question.order,
        from: show(before.get(question.itemVersionId)?.points ?? 0),
        to: show(question.points),
      }),
    );
    return changed.length > MAX_POINT_LINES
      ? [
          ...lines,
          this.i18n.t('quizHistory.pointChangesMore', { count: changed.length - MAX_POINT_LINES }),
        ]
      : lines;
  }

  operation(value: ChallengeHistoryEntry['operation']): string {
    return this.i18n.t(`quizHistory.operations.${value}`);
  }

  /** The title of the entry: its operation and version, told apart even when the numbers repeat. */
  title(entry: ChallengeHistoryEntry): string {
    return entryTitle(entry, this.i18n);
  }

  /** What the entry changed, told in words. */
  detail(entry: ChallengeHistoryEntry): string {
    const history = this.history.hasValue() ? (this.history.value() ?? []) : [];
    return entryDetail(entry, restoredEntry(entry, history), this.i18n);
  }

  restore(entry: ChallengeHistoryEntry): void {
    this.selected.set(null);
    if (!this.canRestore() || this.restoring()) return;
    this.restoring.set(true);
    this.error.set(null);
    this.catalog.restore(this.challengeId(), entry.contentId, entry.id).subscribe({
      next: () => {
        this.restoring.set(false);
        // The restored version is now the challenge's content: go where it can be seen, not
        // back to a list that only grew by one row.
        void this.router.navigateByUrl(this.backUrl());
      },
      error: () => {
        this.restoring.set(false);
        this.error.set(this.i18n.t('quizHistory.restoreFailed'));
      },
    });
  }
}
