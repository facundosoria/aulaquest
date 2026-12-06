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

import {
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericEmptyState,
  GenericSkeleton,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { BackLinkComponent } from '../../../../shared/ui/back-link/back-link.component';
import { CohortParticipantsService } from '../../../courses/data-access/cohort-participants.service';
import { FormLeave } from '../../data-access/form-leave';
import { CatalogManageService, mapOffer } from '../../data-access/catalog-manage.service';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { GoalProfessorView, GoalUpdateRequest } from '../../data-access/course-goals-manage.models';
import {
  CourseGoalsManageService,
  mapGoalApiError,
} from '../../data-access/course-goals-manage.service';
import {
  isCourseClosedError,
  isMarketForbidden,
  isMarketNotFound,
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
 * Container page for editing an existing collective goal (with D12 restricted edit support).
 * US-9480, Taiga #9545.
 */
@Component({
  selector: 'app-edit-goal-page',
  standalone: true,
  imports: [
    HelpHintComponent,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericEmptyState,
    GenericSkeleton,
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
                  {{ 'marketplace.goals.manage.editTitle' | t }}
                </generic-title>
                <app-help-hint [topic]="helpTopics.manageGoals" />
              </div>
              <p class="subtitle">{{ subtitle() }}</p>
            </header>
          </div>
        }

        @if (errorDetail(); as message) {
          <generic-callout tone="danger" [title]="'marketplace.goals.manage.editFailedTitle' | t">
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
            {{ 'marketplace.goals.manage.readOnlyEdit' | t }}
          </generic-callout>
        } @else if (contextFailed()) {
          <generic-callout tone="danger" [title]="'marketplace.manage.cohortFailedTitle' | t">
            <p>{{ 'marketplace.goals.manage.cohortFailedEdit' | t }}</p>
            <generic-button variant="ghost" size="sm" (click)="retryContext()">
              {{ 'marketplace.manage.retry' | t }}
            </generic-button>
          </generic-callout>
        } @else if (
          !canMutate() ||
          goalResource.isLoading() ||
          storedOfferResource.isLoading() ||
          templates.isLoading()
        ) {
          <div class="loading" aria-busy="true">
            <generic-skeleton variant="text" [lines]="6" aria-hidden="true" />
            <p class="tpi-sr-only" role="status">
              {{
                (canMutate()
                  ? 'marketplace.goals.manage.loadingDetail'
                  : 'marketplace.manage.loadingCohort'
                ) | t
              }}
            </p>
          </div>
        } @else if (loadError(); as message) {
          <generic-callout
            tone="danger"
            [title]="'marketplace.goals.manage.goalLoadFailedTitle' | t"
          >
            <p>{{ message }}</p>
            <generic-button variant="ghost" size="sm" (click)="goalResource.reload()">
              {{ 'marketplace.manage.retry' | t }}
            </generic-button>
          </generic-callout>
        } @else if (catalogError(); as message) {
          <generic-callout tone="danger" [title]="'marketplace.manage.loadFailedTitle' | t">
            <p>{{ message }}</p>
            <generic-button variant="ghost" size="sm" (click)="storedOfferResource.reload()">
              {{ 'marketplace.manage.retry' | t }}
            </generic-button>
          </generic-callout>
        } @else if (templatesError(); as message) {
          <generic-callout tone="danger" [title]="'marketplace.manage.templatesFailedTitle' | t">
            <p>{{ message }}</p>
            <generic-button variant="ghost" size="sm" (click)="templates.reload()">
              {{ 'marketplace.manage.retry' | t }}
            </generic-button>
          </generic-callout>
        } @else if (!goal()) {
          <generic-empty-state
            [title]="'marketplace.goals.manage.notFoundTitle' | t"
            [description]="'marketplace.goals.manage.notFoundDescription' | t"
          />
        } @else {
          <app-goal-form
            [courseId]="courseId()"
            [initialGoal]="goal()"
            [templates]="templateList()"
            [rewardPicker]="rewardPicker"
            [enrolledStudents]="enrolledStudents()"
            [storedOffer]="storedOffer()"
            [storedOfferMissing]="storedOfferMissing()"
            [serverFieldErrors]="fieldErrors()"
            [submitting]="isSubmitting()"
            [layout]="embedded() ? 'single' : 'steps'"
            (saveChanges)="onSubmit({ request: $event })"
            (saveAndPublish)="onSaveAndPublish({ request: $event })"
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
  styleUrl: './edit-goal-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EditGoalPageComponent implements LeaveConfirmable {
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
  /** Rendered inside the section's side panel (route data), not as a page of its own. */
  readonly embedded = input(false);
  /** Section to return to after save or close (`goals`, or empty for catalog). */
  readonly returnTo = input<string | undefined>(undefined);

  protected returnTarget(): (string | number)[] {
    const section = this.returnTo();
    if (section !== undefined) {
      return section ? this.link(this.courseId(), section) : this.link(this.courseId());
    }
    return this.link(this.courseId(), 'goals');
  }

  private readonly form = viewChild(GoalFormComponent);
  /** Asks before the form is discarded; also arms the browser's own prompt. */
  readonly leave = new FormLeave(() => this.form()?.isDirty() ?? false);

  /** Route guard hook: false while the unsaved-changes confirmation is shown. */
  canLeave(targetUrl: string): boolean {
    return this.leave.canLeave(targetUrl);
  }
  readonly goalId = input.required<string>();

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

  readonly goalResource = this.goalsService.get(
    () => (this.canEdit() ? this.courseId() : undefined),
    () => Number(this.goalId()),
  );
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

  readonly goal = computed<GoalProfessorView | undefined>(() => {
    if (this.goalResource.error()) return undefined;
    return this.goalResource.value();
  });

  /**
   * The offers that can be a reward, searched on the server (tpi-market#353). The form shows their
   * loading and their failure next to the select.
   */
  readonly rewardPicker = offerPicker(
    () => (this.canEdit() ? this.courseId() : undefined),
    'GOAL_REWARD',
    GOAL_REWARD_PICKER_SIZE,
  );

  /** The live offer the stored reward came from, read by id: its name, price and state today. */
  readonly storedOfferResource = this.catalogManage.catalogOfferResource(
    () => (this.canEdit() ? this.courseId() : undefined),
    () => {
      const goal = this.goal();
      return goal?.benefitType === 'ITEM' ? goal.rewardItem?.sourceOfferId : undefined;
    },
  );
  /** A resource in error state throws on `value()`, so it is only read without one. */
  readonly storedOffer = computed(() => {
    if (this.storedOfferResource.error()) return null;
    const raw = this.storedOfferResource.value();
    return raw ? mapOffer({ ...raw, configuration: raw.configuration ?? {} }) : null;
  });
  /** The stored reward's offer is gone: the form keeps it as a "missing" option. */
  readonly storedOfferMissing = computed(() => isMarketNotFound(this.storedOfferResource.error()));

  readonly templates = this.catalogManage.templatesResource(() => this.canEdit());
  /** A resource in error state throws on `value()`, so it is only read without one. */
  readonly templateList = computed(() =>
    this.templates.error() ? [] : (this.templates.value() ?? []),
  );

  /**
   * Why the stored reward's offer could not be read (other than a 404). Without it the select
   * could not name the current reward, so the form waits for a retry.
   */
  readonly catalogError = computed(() => {
    const error = this.storedOfferResource.error();
    if (!error || isMarketForbidden(error) || isMarketNotFound(error)) return undefined;
    this.i18n.lang();
    return marketErrorMessage(
      this.i18n,
      error,
      this.i18n.t('marketplace.manage.loadCatalogFallback'),
    );
  });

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
      isMarketForbidden(this.goalResource.error()) ||
      isMarketForbidden(this.rewardPicker.error()) ||
      isMarketForbidden(this.storedOfferResource.error()) ||
      isMarketForbidden(this.templates.error()),
  );

  readonly loadError = computed(() => {
    const err = this.goalResource.error();
    if (!err || isMarketForbidden(err)) return undefined;
    this.i18n.lang();
    return marketErrorMessage(this.i18n, err, this.i18n.t('marketplace.goals.manage.toasts.error'));
  });

  readonly subtitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t('marketplace.goals.manage.editSubtitle', {
      name: this.courseName() ?? this.i18n.t('marketplace.manage.cohortFallback'),
    });
  });

  readonly isSubmitting = signal(false);
  readonly errorDetail = signal<string | undefined>(undefined);
  readonly fieldErrors = signal<Record<string, string>>({});

  private lastPayload: GoalUpdateRequest | null = null;

  constructor() {
    effect(() => {
      this.courseId();
      this.goalId();
      this.submitForbidden.set(false);
      this.closedByServer.set(false);
      this.lastPayload = null;
      this.errorDetail.set(undefined);
      this.fieldErrors.set({});
    });
  }

  goBack(): void {
    void this.router.navigate(this.returnTarget());
  }

  onSubmit(event: { request: GoalUpdateRequest; asDraft?: boolean }): void {
    if (this.isSubmitting() || !this.canMutate()) return;
    this.lastPayload = event.request;
    this.sendUpdate(event.request);
  }

  /** Saves and publishes in one transaction, so a publication failure saves no partial changes. */
  onSaveAndPublish(event: { request: GoalUpdateRequest }): void {
    this.onSubmit({ request: { ...event.request, publish: true } });
  }

  retry(): void {
    if (this.lastPayload && !this.isSubmitting()) {
      this.sendUpdate(this.lastPayload);
    }
  }

  private sendUpdate(req: GoalUpdateRequest): void {
    const courseId = this.courseId();
    const goalId = this.goalId();
    this.isSubmitting.set(true);
    this.errorDetail.set(undefined);
    this.fieldErrors.set({});

    this.goalsService.update(courseId, Number(goalId), req).subscribe({
      next: () => {
        this.isSubmitting.set(false);
        if (this.courseId() !== courseId || this.goalId() !== goalId) return;
        this.toast.success(
          this.i18n.t(
            req.publish
              ? 'marketplace.goals.manage.toasts.published'
              : 'marketplace.goals.manage.toasts.saved',
          ),
        );
        this.leave.leaveAfterSave(this.returnTarget());
      },
      error: (err: unknown) => {
        this.isSubmitting.set(false);
        if (this.courseId() !== courseId || this.goalId() !== goalId) return;
        this.onRequestError(err);
      },
    });
  }

  private onRequestError(err: unknown): void {
    if (isCourseClosedError(err)) {
      this.closedByServer.set(true);
    } else if (isMarketForbidden(err)) {
      this.submitForbidden.set(true);
    } else {
      this.errorDetail.set(
        marketErrorMessage(this.i18n, err, this.i18n.t('marketplace.goals.manage.toasts.error')),
      );
      this.fieldErrors.set(mapGoalApiError(err, this.i18n).fieldErrors);
    }
  }
}
