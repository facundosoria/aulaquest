import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { Router } from '@angular/router';

import { GenericButton, GenericCallout, GenericConfirmModal, GenericTitle } from '@2026-p4-fe/ui';

import { FormSkeletonComponent } from '../../../../core/ui/form-skeleton/form-skeleton.component';
import { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { BackLinkComponent } from '../../../../shared/ui/back-link/back-link.component';
import { CohortParticipantsService } from '../../../courses/data-access/cohort-participants.service';
import { FormLeave } from '../../data-access/form-leave';
import { CatalogManageService } from '../../data-access/catalog-manage.service';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { GoalCreateRequest, GoalUpdateRequest } from '../../data-access/course-goals-manage.models';
import {
  CourseGoalsManageService,
  mapGoalApiError,
} from '../../data-access/course-goals-manage.service';
import {
  isCourseClosedError,
  isMarketForbidden,
  marketErrorMessage,
} from '../../data-access/market-api-error';
import { offerPicker } from '../../data-access/offer-picker';
import { CourseClosedNoticeComponent } from '../../ui/course-closed-notice';
import { GOAL_REWARD_PICKER_SIZE, GoalFormComponent } from '../../ui/goal-form/goal-form.component';
import { ManageForbiddenStateComponent } from '../../ui/manage-forbidden-state';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { MARKETPLACE_HELP_TOPICS } from '../../help-topics';

import { injectManageMarketLink } from '../../data-access/manage-market-link';

/**
 * Container page for creating a collective goal (either as draft or immediately published).
 * US-9480, Taiga #9545.
 */
@Component({
  selector: 'app-publish-goal-page',
  standalone: true,
  imports: [
    HelpHintComponent,
    GenericButton,
    GenericCallout,
    FormSkeletonComponent,
    GenericConfirmModal,
    GenericTitle,
    BackLinkComponent,
    CourseClosedNoticeComponent,
    GoalFormComponent,
    ManageForbiddenStateComponent,
    TPipe,
  ],
  template: `
    @if (forbidden()) {
      <app-manage-forbidden-state />
    } @else {
      <section class="editor-page" [class.is-embedded]="embedded()">
        @if (embedded()) {
          <p class="tpi-sr-only" tabindex="-1">{{ subtitle() }}</p>
        } @else {
          <div class="head-block">
            <header>
              <app-back-link
                [to]="link(courseId(), 'goals')"
                [label]="'marketplace.professor.goals.backToSection' | t"
              />
              <div class="title-with-hint">
                <generic-title [level]="1">
                  {{ 'marketplace.goals.manage.createTitle' | t }}
                </generic-title>
                <app-help-hint [topic]="helpTopics.manageGoals" />
              </div>
              <p class="subtitle">{{ subtitle() }}</p>
            </header>
          </div>
        }

        @if (errorDetail(); as message) {
          <generic-callout tone="danger" [title]="'marketplace.goals.manage.createFailedTitle' | t">
            <p>{{ message }}</p>
            <generic-button variant="ghost" size="sm" (click)="retry()">
              {{ 'marketplace.manage.retry' | t }}
            </generic-button>
          </generic-callout>
        }

        @if (closed()) {
          <app-course-closed-notice audience="professor" />
        } @else if (professorReadOnly()) {
          <generic-callout tone="info" [title]="'marketplace.manage.readOnlyTitle' | t">
            {{ 'marketplace.goals.manage.readOnlyCreate' | t }}
          </generic-callout>
        } @else if (contextFailed()) {
          <generic-callout tone="danger" [title]="'marketplace.manage.cohortFailedTitle' | t">
            <p>{{ 'marketplace.goals.manage.cohortFailedCreate' | t }}</p>
            <generic-button variant="ghost" size="sm" (click)="retryContext()">
              {{ 'marketplace.manage.retry' | t }}
            </generic-button>
          </generic-callout>
        } @else if (!canMutate() || templates.isLoading()) {
          <app-form-skeleton
            layout="form"
            showActions
            [label]="
              (canMutate()
                ? 'marketplace.goals.manage.loadingTemplates'
                : 'marketplace.manage.loadingCohort'
              ) | t
            "
          />
        } @else if (templatesError(); as message) {
          <generic-callout tone="danger" [title]="'marketplace.manage.templatesFailedTitle' | t">
            <p>{{ message }}</p>
            <generic-button variant="ghost" size="sm" (click)="templates.reload()">
              {{ 'marketplace.manage.retry' | t }}
            </generic-button>
          </generic-callout>
        } @else {
          <app-goal-form
            [courseId]="courseId()"
            [templates]="templateList()"
            [rewardPicker]="rewardPicker"
            [enrolledStudents]="enrolledStudents()"
            [serverFieldErrors]="fieldErrors()"
            [submitting]="isSubmitting()"
            [layout]="embedded() ? 'single' : 'steps'"
            (saveDraft)="onSubmit({ request: $event, asDraft: true })"
            (publishGoal)="onSubmit({ request: $event, asDraft: false })"
            (cancelled)="goBack()"
          />
        }
      </section>
    }
    @if (leave.pendingUrl()) {
      <generic-confirm-modal
        destructive
        [open]="true"
        [title]="'marketplace.unsavedLeave.title' | t"
        [message]="'marketplace.unsavedLeave.message' | t"
        [confirmLabel]="'marketplace.unsavedLeave.confirm' | t"
        [cancelLabel]="'marketplace.unsavedLeave.stay' | t"
        (confirmed)="leave.confirm()"
        (cancelled)="leave.stay()"
      />
    }
  `,
  styleUrl: './publish-goal-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PublishGoalPageComponent implements LeaveConfirmable {
  protected readonly helpTopics = MARKETPLACE_HELP_TOPICS;
  private readonly i18n = inject(I18nPort);
  private readonly goalsService = inject(CourseGoalsManageService);
  private readonly catalogManage = inject(CatalogManageService);
  private readonly router = inject(Router);
  private readonly permissions = inject(PermissionsService);
  private readonly toast = inject(ToastService);
  private readonly context = inject(CourseMarketContextService);
  private readonly participants = inject(CohortParticipantsService);

  protected readonly link = injectManageMarketLink();

  readonly courseId = input.required<string>();
  /** Rendered inside the catalog's side panel (route data), not as a page of its own. */
  readonly embedded = input(false);
  /** Section to return to after save or close (`goals`, or empty for catalog). */
  readonly returnTo = input<string | undefined>(undefined);

  protected returnTarget(): (string | number)[] {
    const section = this.returnTo();
    if (section !== undefined) {
      return section ? this.link(this.courseId(), section) : this.link(this.courseId());
    }
    return this.embedded() ? this.link(this.courseId()) : this.link(this.courseId(), 'goals');
  }

  private readonly form = viewChild(GoalFormComponent);
  /** Asks before the form is discarded; also arms the browser's own prompt. */
  readonly leave = new FormLeave(() => this.form()?.isDirty() ?? false);

  /** Route guard hook: false while the unsaved-changes confirmation is shown. */
  canLeave(targetUrl: string): boolean {
    return this.leave.canLeave(targetUrl);
  }

  private readonly courseClosed = this.context.courseClosed(() => this.courseId());
  readonly professorReadOnly = this.context.professorReadOnly(() => this.courseId());
  readonly canMutate = this.context.canMutate(() => this.courseId());
  readonly courseName = this.context.courseName(() => this.courseId());

  /** The cohort lookup failed: without it nobody knows what may be changed here. */
  readonly contextFailed = this.context.courseFailed(() => this.courseId());

  retryContext(): void {
    this.context.retryCourse(this.courseId());
  }

  readonly canEdit = computed(() => this.permissions.can('editCourseCatalog'));

  /**
   * The offers that can be a reward, searched on the server (tpi-market#353). The form shows their
   * loading and their failure next to the select, so the other fields can be filled meanwhile.
   */
  readonly rewardPicker = offerPicker(
    () => (this.canEdit() ? this.courseId() : undefined),
    'GOAL_REWARD',
    GOAL_REWARD_PICKER_SIZE,
  );
  readonly templates = this.catalogManage.templatesResource(() => this.canEdit());
  // error-toast-exempt: enrolled student count is advisory for reachability warnings; failures degrade silently.
  readonly participantsResource = this.participants.getCohortParticipantsResource(
    () => (this.canEdit() ? this.courseId() : undefined),
    () => '',
    () => 'STUDENT',
    () => 0,
    () => 1,
    { quiet: true },
  );
  readonly enrolledStudents = computed<number | null>(() => {
    if (this.participantsResource.error()) return null;
    return this.participantsResource.value()?.totalElements ?? null;
  });
  /** A resource in error state throws on `value()`, so it is only read without one. */
  readonly templateList = computed(() =>
    this.templates.error() ? [] : (this.templates.value() ?? []),
  );

  /** Why the base templates could not be loaded; the form is only rendered without it. */
  readonly templatesError = computed(() => {
    const error = this.templates.error();
    if (!error || isMarketForbidden(error)) return undefined;
    this.i18n.lang();
    return marketErrorMessage(
      this.i18n,
      error,
      this.i18n.t('marketplace.manage.templatesFallback'),
    );
  });

  private readonly closedByServer = signal(false);
  readonly closed = computed(() => this.courseClosed() || this.closedByServer());

  private readonly submitForbidden = signal(false);
  readonly forbidden = computed(
    () =>
      !this.canEdit() ||
      this.submitForbidden() ||
      isMarketForbidden(this.rewardPicker.error()) ||
      isMarketForbidden(this.templates.error()),
  );

  readonly subtitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t('marketplace.goals.manage.createSubtitle', {
      name: this.courseName() ?? this.i18n.t('marketplace.manage.cohortFallback'),
    });
  });

  readonly isSubmitting = signal(false);
  readonly errorDetail = signal<string | undefined>(undefined);
  readonly fieldErrors = signal<Record<string, string>>({});

  private lastPayload: { request: GoalCreateRequest | GoalUpdateRequest; asDraft: boolean } | null =
    null;

  constructor() {
    effect(() => {
      this.courseId();
      this.submitForbidden.set(false);
      this.closedByServer.set(false);
    });
  }

  goBack(): void {
    void this.router.navigate(this.returnTarget());
  }

  onSubmit(event: { request: GoalCreateRequest | GoalUpdateRequest; asDraft: boolean }): void {
    if (this.isSubmitting() || !this.canMutate()) return;
    this.lastPayload = event;
    this.sendCreate(event);
  }

  retry(): void {
    if (this.lastPayload && !this.isSubmitting()) {
      this.sendCreate(this.lastPayload);
    }
  }

  private sendCreate(event: {
    request: GoalCreateRequest | GoalUpdateRequest;
    asDraft: boolean;
  }): void {
    this.isSubmitting.set(true);
    this.errorDetail.set(undefined);
    this.fieldErrors.set({});

    const req: GoalCreateRequest = {
      ...(event.request as GoalCreateRequest),
      publish: !event.asDraft,
    };

    this.goalsService.create(this.courseId(), req).subscribe({
      next: () => {
        this.isSubmitting.set(false);
        this.toast.success(
          this.i18n.t(
            event.asDraft
              ? 'marketplace.goals.manage.toasts.savedDraft'
              : 'marketplace.goals.manage.toasts.published',
          ),
        );
        this.leave.leaveAfterSave(this.returnTarget());
      },
      error: (err: unknown) => {
        this.isSubmitting.set(false);
        if (isCourseClosedError(err)) {
          this.closedByServer.set(true);
        } else if (isMarketForbidden(err)) {
          this.submitForbidden.set(true);
        } else {
          this.errorDetail.set(
            marketErrorMessage(
              this.i18n,
              err,
              this.i18n.t('marketplace.goals.manage.toasts.createError'),
            ),
          );
          this.fieldErrors.set(mapGoalApiError(err, this.i18n).fieldErrors);
        }
      },
    });
  }
}
