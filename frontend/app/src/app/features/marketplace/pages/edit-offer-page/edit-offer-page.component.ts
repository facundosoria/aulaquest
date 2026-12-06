import { I18nPort, TPipe } from '../../../../core/i18n';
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
} from '@2026-p4-fe/ui';

import { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { OfferEditorHeadComponent } from '../../ui/offer-editor-head/offer-editor-head.component';
import { MARKETPLACE_HELP_TOPICS } from '../../help-topics';
import { OfferFormComponent } from '../../ui/offer-form/offer-form.component';
import { ManageForbiddenStateComponent } from '../../ui/manage-forbidden-state';
import { CourseClosedNoticeComponent } from '../../ui/course-closed-notice';
import { FormLeave } from '../../data-access/form-leave';
import { AutoDismiss } from '../../data-access/auto-dismiss';

import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import {
  ApiFieldErrors,
  CatalogManageService,
  mapApiError,
  mapOffer,
} from '../../data-access/catalog-manage.service';
import {
  isCourseClosedError,
  isMarketForbidden,
  isMarketNotFound,
  marketErrorMessage,
} from '../../data-access/market-api-error';
import {
  CatalogOfferPublishRequest,
  CatalogOfferUpdateRequest,
  CourseCatalogManageOffer,
} from '../../data-access/catalog-manage.models';

import { injectManageMarketLink } from '../../data-access/manage-market-link';

/**
 * Container for editing an existing catalog offer.
 * Reads `:offerId` with the management GET by id (the same row the catalog lists,
 * paused, expired and legacy offers included; 404 shows "offer not found"), then
 * PATCHes the change back on submit, then returns to the catalog with a toast. Both
 * route params bind to component inputs (`withComponentInputBinding`).
 */
@Component({
  selector: 'app-edit-offer-page',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericSkeleton,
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
          [title]="'marketplace.manage.editTitle' | t"
          [subtitle]="subtitle()"
          [helpTopic]="helpTopics.manageOffers"
          [backLink]="link(courseId())"
          [backLabel]="'marketplace.professor.store.backToSection' | t"
        />

        @if (errorDetail(); as message) {
          <generic-callout
            class="publish-error"
            tone="danger"
            [title]="'marketplace.manage.editFailedTitle' | t"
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
            {{ 'marketplace.manage.readOnlyEdit' | t }}
          </generic-callout>
        } @else if (contextFailed()) {
          <generic-callout tone="danger" [title]="'marketplace.manage.cohortFailedTitle' | t">
            <p>{{ 'marketplace.manage.cohortFailedEdit' | t }}</p>
            <generic-button variant="ghost" size="sm" (click)="retryContext()">
              {{ 'marketplace.manage.retry' | t }}
            </generic-button>
          </generic-callout>
        } @else if (offerResource.isLoading() || !canMutate()) {
          <div class="loading" aria-busy="true">
            <generic-skeleton variant="text" [lines]="6" aria-hidden="true" />
            <p class="tpi-sr-only" role="status">
              {{
                (canMutate()
                  ? 'marketplace.manage.loadingOffer'
                  : 'marketplace.manage.loadingCohort'
                ) | t
              }}
            </p>
          </div>
        } @else if (loadError(); as message) {
          <generic-callout tone="danger" [title]="'marketplace.manage.offerLoadFailedTitle' | t">
            <p>{{ message }}</p>
            <generic-button variant="ghost" size="sm" (click)="offerResource.reload()">
              {{ 'marketplace.manage.retry' | t }}
            </generic-button>
          </generic-callout>
        } @else if (!offer()) {
          <generic-empty-state
            [title]="'marketplace.manage.offerNotFoundTitle' | t"
            [description]="'marketplace.manage.offerNotFoundDescription' | t"
          />
        } @else {
          <app-offer-form
            layout="single"
            mode="edit"
            [initialValue]="offer()"
            [serverErrors]="fieldErrors()"
            [saving]="isSubmitting()"
            [cohortEndDate]="cohortEndDate()"
            [cohortName]="courseName()"
            (formSubmit)="onSubmit($event)"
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
  styleUrl: './edit-offer-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EditOfferPageComponent implements LeaveConfirmable {
  protected readonly helpTopics = MARKETPLACE_HELP_TOPICS;
  private readonly i18n = inject(I18nPort);
  private readonly manageService = inject(CatalogManageService);
  private readonly router = inject(Router);
  private readonly permissions = inject(PermissionsService);
  private readonly toast = inject(ToastService);

  /** Route params bound via `withComponentInputBinding`. */
  protected readonly link = injectManageMarketLink();

  readonly courseId = input.required<string>();

  readonly offerId = input.required<string>();

  private readonly context = inject(CourseMarketContextService);

  /** Courses archived the course: its catalog is read-only, so the form is not offered. */
  private readonly courseClosed = this.context.courseClosed(() => this.courseId());

  /** The professor holds read-only access to this cohort. */
  readonly professorReadOnly = this.context.professorReadOnly(() => this.courseId());

  /** Fails closed: nothing is saved until the cohort context says it may be. */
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
    return this.i18n.t('marketplace.manage.editSubtitle', {
      name: this.courseName() ?? this.i18n.t('marketplace.manage.cohortFallback'),
    });
  });

  /** Set when tpi-market itself rejects the request as `course-closed` (the cohort said open). */
  private readonly closedByServer = signal(false);

  readonly closed = computed(() => this.courseClosed() || this.closedByServer());

  readonly canEdit = computed(() => this.permissions.can('editCourseCatalog'));

  /** The route id as tpi-market knows it; anything but a positive integer cannot be an offer. */
  private readonly offerNumber = computed<number | undefined>(() => {
    const id = Number(this.offerId());
    return Number.isSafeInteger(id) && id > 0 ? id : undefined;
  });

  readonly offerResource = this.manageService.catalogOfferResource(
    () => (this.canEdit() ? this.courseId() : undefined),
    this.offerNumber,
  );
  // `.value()` throws while the resource is in error state (no previous data yet).
  readonly offer = computed<CourseCatalogManageOffer | undefined>(() => {
    if (this.offerResource.error()) return undefined;
    const raw = this.offerResource.value();
    return raw ? mapOffer(raw) : undefined;
  });

  /** Set when the update submission itself comes back 403, not just the load. */
  private readonly submitForbidden = signal(false);

  /** Whole page renders the forbidden state instead of its content when true. */
  readonly forbidden = computed(
    () =>
      !this.canEdit() || this.submitForbidden() || isMarketForbidden(this.offerResource.error()),
  );

  /** A 404 is no failure: the offer does not exist, so the "not found" state shows instead. */
  readonly loadError = computed(() => {
    const error = this.offerResource.error();
    if (!error || isMarketForbidden(error) || isMarketNotFound(error)) return undefined;
    this.i18n.lang();
    return marketErrorMessage(
      this.i18n,
      error,
      this.i18n.t('marketplace.manage.loadOfferFallback'),
    );
  });

  private readonly form = viewChild(OfferFormComponent);
  private readonly head = viewChild(OfferEditorHeadComponent);
  /** Asks before the form is discarded; also arms the browser's own prompt. */
  readonly leave = new FormLeave(() => this.form()?.isDirty() ?? false);

  /** Route guard hook: false while the unsaved-changes confirmation is shown. */
  canLeave(targetUrl: string): boolean {
    return this.leave.canLeave(targetUrl);
  }

  constructor() {
    // Reset a sticky forbidden state whenever the route navigates to a different course/offer.
    effect(() => {
      this.courseId();
      this.offerId();
      this.submitForbidden.set(false);
      this.closedByServer.set(false);
    });
  }

  goBack(): void {
    void this.router.navigate(this.link(this.courseId()));
  }

  readonly isSubmitting = signal(false);
  readonly errorDetail = signal<string | undefined>(undefined);
  readonly fieldErrors = signal<ApiFieldErrors>({});
  /** Closes the failure above the form after a while; the field errors stay. */
  protected readonly errorAutoDismiss = new AutoDismiss(this.errorDetail);

  /** Last update payload, kept so the error callout can retry it. */
  private lastPayload: CatalogOfferUpdateRequest | undefined;

  onSubmit(payload: CatalogOfferPublishRequest | CatalogOfferUpdateRequest): void {
    if (this.isSubmitting() || !this.canMutate()) {
      return;
    }
    const request = payload as CatalogOfferUpdateRequest;
    this.lastPayload = request;
    this.sendUpdate(request);
  }

  /** Closes the failure notice and keeps the keyboard focus on the page: the button that held it is gone. */
  closeError(): void {
    this.errorAutoDismiss.dismiss();
    this.head()?.focusTitle();
  }

  /** Sends the last request again; the notice goes away, so the focus moves to the page heading. */
  retry(): void {
    if (this.lastPayload && !this.isSubmitting()) {
      this.sendUpdate(this.lastPayload);
      this.head()?.focusTitle();
    }
  }

  private sendUpdate(payload: CatalogOfferUpdateRequest): void {
    this.isSubmitting.set(true);
    this.errorDetail.set(undefined);
    this.fieldErrors.set({});

    this.manageService.update(this.courseId(), Number(this.offerId()), payload).subscribe({
      next: updated => {
        this.isSubmitting.set(false);
        this.toast.success(this.i18n.t('marketplace.manage.saved', { name: updated.customName }));
        this.form()?.markSaved();
        this.leave.leaveAfterSave(this.link(this.courseId()));
      },
      error: (error: unknown) => {
        if (isCourseClosedError(error)) {
          this.closedByServer.set(true);
        } else if (isMarketForbidden(error)) {
          this.submitForbidden.set(true);
        } else {
          this.errorDetail.set(
            marketErrorMessage(this.i18n, error, this.i18n.t('marketplace.manage.saveFallback')),
          );
          this.fieldErrors.set(mapApiError(error).fieldErrors);
        }
        this.isSubmitting.set(false);
      },
    });
  }
}
