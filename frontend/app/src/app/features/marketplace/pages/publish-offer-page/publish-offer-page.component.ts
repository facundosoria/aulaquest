import { FormSkeletonComponent } from '../../../../core/ui/form-skeleton/form-skeleton.component';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { toSignal } from '@angular/core/rxjs-interop';

import { GenericButton, GenericCallout, GenericConfirmModal } from '@2026-p4-fe/ui';

import { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { OfferEditorHeadComponent } from '../../ui/offer-editor-head/offer-editor-head.component';
import { MARKETPLACE_HELP_TOPICS } from '../../help-topics';
import { OfferFormComponent } from '../../ui/offer-form/offer-form.component';
import { ManageForbiddenStateComponent } from '../../ui/manage-forbidden-state';
import { CourseClosedNoticeComponent } from '../../ui/course-closed-notice';
import { FormLeave } from '../../data-access/form-leave';
import { CourseAiCreditsService } from '../../../courses/data-access/course-ai-credits.service';
import { AiCreditsPoolRead, aiCreditsPoolView } from '../../data-access/ai-credits-reserve';
import {
  AiCreditsPublishError,
  AiCreditsPublishService,
  aiCreditsReserveMessage,
} from '../../data-access/ai-credits-publish.service';
import { AutoDismiss } from '../../data-access/auto-dismiss';
import {
  AI_CREDITS_MOCK_ENABLED,
  AI_CREDITS_MOCK_TEMPLATE_ID,
  aiCreditsMockListed,
  withAiCreditsMock,
} from '../../data-access/ai-credits-mock.flag';
import { withoutRobotSkins } from '../../data-access/robot-skin';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import {
  ApiFieldErrors,
  CatalogManageService,
  mapApiError,
} from '../../data-access/catalog-manage.service';
import {
  isCourseClosedError,
  isMarketForbidden,
  marketErrorMessage,
} from '../../data-access/market-api-error';
import {
  AiCreditsPublishSubmit,
  CatalogOfferPublishRequest,
  CatalogOfferUpdateRequest,
} from '../../data-access/catalog-manage.models';

import { injectManageMarketLink } from '../../data-access/manage-market-link';

/**
 * Container for publishing a new catalog offer.
 * Submits the create request to tpi-market via `CatalogManageService`; once it
 * succeeds it goes back to the catalog and says so with a toast. A closed course
 * or a read-only professor gets a notice instead of the form.
 */
@Component({
  selector: 'app-publish-offer-page',
  standalone: true,
  imports: [
    GenericCallout,
    GenericButton,
    FormSkeletonComponent,
    GenericConfirmModal,
    OfferEditorHeadComponent,
    OfferFormComponent,
    ManageForbiddenStateComponent,
    CourseClosedNoticeComponent,
    TPipe,
  ],
  template: `
    @if (forbidden()) {
      <app-manage-forbidden-state />
    } @else {
      <section class="editor-page">
        <app-offer-editor-head
          [embedded]="true"
          [title]="'marketplace.manage.publishTitle' | t"
          [subtitle]="subtitle()"
          [helpTopic]="helpTopics.manageOffers"
          [backLink]="link(courseId())"
          [backLabel]="'marketplace.professor.store.backToSection' | t"
        />

        @if (errorDetail(); as message) {
          <generic-callout
            class="publish-error"
            tone="danger"
            [title]="'marketplace.manage.publishFailedTitle' | t"
            (mouseenter)="errorAutoDismiss.pointerEnter()"
            (mouseleave)="errorAutoDismiss.pointerLeave()"
            (focusin)="errorAutoDismiss.focusIn()"
            (focusout)="errorAutoDismiss.focusOut($event)"
          >
            <p>{{ message }}</p>
            <div class="publish-error-actions">
              <generic-button variant="ghost" size="sm" (click)="retry()">
                {{ 'marketplace.manage.retry' | t }}
              </generic-button>
              <generic-button variant="ghost" size="sm" (click)="closeError()">
                {{ 'marketplace.manage.dismissError' | t }}
              </generic-button>
            </div>
          </generic-callout>
        }

        @if (closed()) {
          <app-course-closed-notice audience="professor" />
        } @else if (professorReadOnly()) {
          <generic-callout tone="info" [title]="'marketplace.manage.readOnlyTitle' | t">
            {{ 'marketplace.manage.readOnlyPublish' | t }}
          </generic-callout>
        } @else if (contextFailed()) {
          <generic-callout tone="danger" [title]="'marketplace.manage.cohortFailedTitle' | t">
            <p>{{ 'marketplace.manage.cohortFailedPublish' | t }}</p>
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
                ? 'marketplace.manage.loadingTemplates'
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
          <app-offer-form
            layout="single"
            mode="create"
            [templates]="formTemplates()"
            [serverErrors]="fieldErrors()"
            [saving]="isSubmitting()"
            [aiCreditsSimulated]="aiCreditsSimulated()"
            [preferredType]="preferredType()"
            [aiCreditsPool]="aiCreditsPool()"
            [cohortEndDate]="cohortEndDate()"
            [cohortName]="courseName()"
            (formSubmit)="onSubmit($event)"
            (aiCreditsPublish)="onAiCreditsPublish($event)"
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
  styleUrl: './publish-offer-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PublishOfferPageComponent implements LeaveConfirmable {
  protected readonly helpTopics = MARKETPLACE_HELP_TOPICS;
  private readonly i18n = inject(I18nPort);
  private readonly manageService = inject(CatalogManageService);
  private readonly aiPublish = inject(AiCreditsPublishService);
  private readonly credits = inject(CourseAiCreditsService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly queryParams = toSignal(this.route.queryParamMap);
  /** `?type=AI_CREDITS` (from Créditos) opens the form on that type; any other value is ignored. */
  protected readonly preferredType = computed(() =>
    this.queryParams()?.get('type') === 'AI_CREDITS' ? ('AI_CREDITS' as const) : null,
  );
  private readonly permissions = inject(PermissionsService);
  private readonly toast = inject(ToastService);

  /** Route param `:courseId` bound via `withComponentInputBinding`. */
  protected readonly link = injectManageMarketLink();

  readonly courseId = input.required<string>();

  private readonly context = inject(CourseMarketContextService);

  /** Courses archived the course: its catalog is read-only, so the form is not offered. */
  private readonly courseClosed = this.context.courseClosed(() => this.courseId());

  /** The professor holds read-only access to this cohort. */
  readonly professorReadOnly = this.context.professorReadOnly(() => this.courseId());

  /** Fails closed: nothing is published until the cohort context says it may be. */
  readonly canMutate = this.context.canMutate(() => this.courseId());

  readonly courseName = this.context.courseName(() => this.courseId());
  readonly cohortEndDate = this.context.courseEndDate(() => this.courseId());

  /** The cohort lookup failed: without it nobody knows what may be changed here. */
  readonly contextFailed = this.context.courseFailed(() => this.courseId());

  retryContext(): void {
    this.context.retryCourse(this.courseId());
  }

  readonly subtitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t('marketplace.manage.publishSubtitle', {
      name: this.courseName() ?? this.i18n.t('marketplace.manage.cohortFallback'),
    });
  });

  /** Set when tpi-market itself rejects the request as `course-closed` (the cohort said open). */
  private readonly closedByServer = signal(false);

  readonly closed = computed(() => this.courseClosed() || this.closedByServer());

  readonly canEdit = computed(() => this.permissions.can('editCourseCatalog'));

  readonly templates = this.manageService.templatesResource(() => this.canEdit());

  private readonly aiCreditsMockEnabled = inject(AI_CREDITS_MOCK_ENABLED);

  /** Templates the form offers: the ones of tpi-market plus, in a review build, the AI credits mock. */
  readonly formTemplates = computed(() => {
    this.i18n.lang();
    return withAiCreditsMock(
      withoutRobotSkins(this.templates.value() ?? []),
      this.aiCreditsMockEnabled,
      this.i18n,
    );
  });

  /** The AI credits template on offer is the mock, whose save creates nothing. */
  readonly aiCreditsSimulated = computed(() =>
    aiCreditsMockListed(this.templates.value() ?? [], this.aiCreditsMockEnabled),
  );

  /**
   * What the course pool lets an AI credits package reserve. The pool endpoint is keyed by the
   * cohort alone; the shared scope type also asks for a subject, which is never sent.
   * A read that fails or lacks a field leaves it unknown, and unknown blocks nothing.
   */
  private readonly pool = this.credits.poolResource(() => {
    const cohortId = this.courseId();
    return this.canEdit() && cohortId ? { subjectId: cohortId, cohortId } : undefined;
  });

  readonly aiCreditsPool = computed(() =>
    aiCreditsPoolView(
      this.pool.hasValue() ? (this.pool.value() as unknown as AiCreditsPoolRead) : undefined,
    ),
  );

  /** Set when the publish submission itself comes back 403, not just the load. */
  private readonly submitForbidden = signal(false);

  /** Whole page renders the forbidden state instead of its content when true. */
  readonly forbidden = computed(
    () => !this.canEdit() || this.submitForbidden() || isMarketForbidden(this.templates.error()),
  );

  /**
   * Why the base templates could not be loaded. The form is only rendered
   * without it: a resource in error state throws on `value()`.
   */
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

  readonly isSubmitting = signal(false);
  readonly errorDetail = signal<string | undefined>(undefined);
  readonly fieldErrors = signal<ApiFieldErrors>({});
  /** Closes the failure above the form after a while; the field errors stay. */
  protected readonly errorAutoDismiss = new AutoDismiss(this.errorDetail);

  private readonly form = viewChild(OfferFormComponent);
  private readonly head = viewChild(OfferEditorHeadComponent);
  /** Asks before the form is discarded; also arms the browser's own prompt. */
  readonly leave = new FormLeave(() => this.form()?.isDirty() ?? false);

  /** Route guard hook: false while the unsaved-changes confirmation is shown. */
  canLeave(targetUrl: string): boolean {
    return this.leave.canLeave(targetUrl);
  }

  constructor() {
    // The route keeps this page for another course: drop sticky states and the failure of the
    // previous one, so Retry cannot send its payload to the new course.
    effect(() => {
      this.courseId();
      untracked(() => {
        this.submitForbidden.set(false);
        this.closedByServer.set(false);
        this.errorDetail.set(undefined);
        this.fieldErrors.set({});
        this.lastPayload = undefined;
        this.aiPlan = undefined;
      });
    });
  }

  goBack(): void {
    void this.router.navigate(this.link(this.courseId()));
  }

  /** Last request payload, kept so the error callout can retry it. */
  private lastPayload: CatalogOfferPublishRequest | undefined;

  onSubmit(payload: CatalogOfferPublishRequest | CatalogOfferUpdateRequest): void {
    if (this.isSubmitting() || !this.canMutate()) {
      return;
    }
    const request = payload as CatalogOfferPublishRequest;
    if (request.templateId === AI_CREDITS_MOCK_TEMPLATE_ID && this.aiCreditsSimulated()) {
      // shortcut: the mock offer is not saved and never shows in the catalog (tpi-market would answer
      // 400); delete the mock when tpi-market turns market.ai-credits.enabled on.
      this.toast.info(
        this.i18n.t('marketplace.manage.aiCreditsMockTitle', { name: request.customName }),
        this.i18n.t('marketplace.manage.aiCreditsMockDetail'),
      );
      this.form()?.markSaved();
      this.leave.leaveAfterSave(this.link(this.courseId()));
      return;
    }
    this.lastPayload = request;
    this.sendPublish(request);
  }

  /** Closes the failure notice and keeps the keyboard focus on the page: the button that held it is gone. */
  closeError(): void {
    this.errorAutoDismiss.dismiss();
    this.head()?.focusTitle();
  }

  /** Sends the last request again; the notice goes away, so the focus moves to the page heading. */
  retry(): void {
    if (this.isSubmitting()) return;
    if (this.aiPlan) {
      this.sendAiCredits();
      this.head()?.focusTitle();
    } else if (this.lastPayload) {
      this.sendPublish(this.lastPayload);
      this.head()?.focusTitle();
    }
  }

  /** The AI credits package being published: once its offer exists, a retry only finishes it. */
  private aiPlan: { submit: AiCreditsPublishSubmit; offerId?: number } | undefined;

  /**
   * Publishes an AI credits package: the offer is saved paused, LLM reserves its quota and the offer
   * is activated. When an earlier attempt already saved the offer, this finishes that one instead
   * of creating another.
   */
  onAiCreditsPublish(submit: AiCreditsPublishSubmit): void {
    if (this.isSubmitting() || !this.canMutate()) return;
    this.aiPlan = {
      submit: this.aiPlan?.offerId === undefined ? submit : this.aiPlan.submit,
      offerId: this.aiPlan?.offerId,
    };
    this.sendAiCredits();
  }

  private sendAiCredits(): void {
    const plan = this.aiPlan;
    if (!plan) return;
    this.isSubmitting.set(true);
    this.errorDetail.set(undefined);
    this.fieldErrors.set({});
    const sentCourseId = this.courseId();
    const sentCohort = this.inCohort();
    const { request, packages } = plan.submit;
    const run =
      plan.offerId === undefined
        ? this.aiPublish.publish(sentCourseId, request, packages)
        : this.aiPublish.resume(sentCourseId, {
            offerId: plan.offerId,
            packageCredits:
              request.configuration.itemType === 'AI_CREDITS'
                ? request.configuration.creditsQuantity
                : 0,
            packages,
          });
    run.subscribe({
      next: offer => {
        this.isSubmitting.set(false);
        this.aiPlan = undefined;
        this.toast.success(
          this.i18n.t('marketplace.manage.published', {
            name: offer.customName,
            cohort: sentCohort,
          }),
        );
        if (this.courseId() !== sentCourseId) return;
        this.form()?.markSaved();
        this.leave.leaveAfterSave(this.link(sentCourseId));
      },
      error: (error: unknown) => {
        if (!(error instanceof AiCreditsPublishError)) {
          this.failPublish(error, sentCourseId);
          return;
        }
        if (error.stage === 'create') {
          this.failPublish(error.cause, sentCourseId);
          return;
        }
        // The offer exists, paused: the retry finishes it, never publishes a second one.
        if (this.aiPlan) this.aiPlan.offerId = error.offerId;
        this.isSubmitting.set(false);
        if (this.courseId() !== sentCourseId) return;
        const reason =
          (error.stage === 'reserve' ? aiCreditsReserveMessage(this.i18n, error.cause) : '') ||
          marketErrorMessage(
            this.i18n,
            error.cause,
            this.i18n.t('marketplace.manage.publishFallback'),
          );
        this.errorDetail.set(
          `${reason} ${this.i18n.t('marketplace.manage.aiCreditsPublish.savedPaused')}`,
        );
      },
    });
  }

  private inCohort(): string {
    const name = this.courseName();
    return name ? this.i18n.t('marketplace.manage.inCohort', { name }) : '';
  }

  private sendPublish(payload: CatalogOfferPublishRequest): void {
    this.isSubmitting.set(true);
    this.errorDetail.set(undefined);
    this.fieldErrors.set({});
    // The course may change before the answer: the route keeps this page for another course.
    const sentCourseId = this.courseId();
    const sentCohort = this.inCohort();

    this.manageService.publish(sentCourseId, payload).subscribe({
      next: offer => {
        this.isSubmitting.set(false);
        this.toast.success(
          this.i18n.t(
            payload.active === false
              ? 'marketplace.manage.savedUnpublished'
              : 'marketplace.manage.published',
            {
              name: offer.customName,
              cohort: sentCohort,
            },
          ),
        );
        if (this.courseId() !== sentCourseId) return;
        this.form()?.markSaved();
        this.leave.leaveAfterSave(this.link(sentCourseId));
      },
      error: (error: unknown) => this.failPublish(error, sentCourseId),
    });
  }

  /** Tells why the offer could not be saved: on the form, as a closed or forbidden course, or a toast. */
  private failPublish(error: unknown, sentCourseId: string): void {
    if (this.courseId() !== sentCourseId) {
      // The form on screen belongs to another course: tell the failure with a toast instead.
      this.isSubmitting.set(false);
      this.toast.error(
        this.i18n.t('marketplace.manage.publishFailedTitle'),
        marketErrorMessage(this.i18n, error, this.i18n.t('marketplace.manage.publishFallback')),
      );
      return;
    }
    if (isCourseClosedError(error)) {
      this.closedByServer.set(true);
    } else if (isMarketForbidden(error)) {
      this.submitForbidden.set(true);
    } else {
      this.errorDetail.set(
        marketErrorMessage(this.i18n, error, this.i18n.t('marketplace.manage.publishFallback')),
      );
      this.fieldErrors.set(mapApiError(error).fieldErrors);
    }
    this.isSubmitting.set(false);
  }
}
