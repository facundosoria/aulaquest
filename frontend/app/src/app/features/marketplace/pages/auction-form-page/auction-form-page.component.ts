import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import { Observable, switchMap, tap } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
} from '@2026-p4-fe/ui';

import { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { FormSkeletonComponent } from '../../../../core/ui/form-skeleton/form-skeleton.component';
import {
  AuctionFormValue,
  AuctionOfferOption,
  auctionOfferOptions,
  formFromAuction,
  toAuctionPatch,
  toLaunchRequest,
  toAuctionStart,
} from '../../data-access/auction-form';
import {} from '../../data-access/ai-credits-mock.flag';
import { AuctionResponse } from '../../data-access/auction-manage.models';
import { AuctionManageService } from '../../data-access/auction-manage.service';
import { formatAuctionDateTime } from '../../data-access/auction-manage-view';
import { CatalogManageService } from '../../data-access/catalog-manage.service';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { FormLeave } from '../../data-access/form-leave';
import {
  isMarketForbidden,
  marketErrorMessage,
  marketProblemOf,
} from '../../data-access/market-api-error';
import {
  AuctionFormComponent,
  AuctionTemplateOption,
} from '../../ui/auction-form/auction-form.component';
import { CourseClosedNoticeComponent } from '../../ui/course-closed-notice';
import { ManageForbiddenStateComponent } from '../../ui/manage-forbidden-state';
import { OfferEditorHeadComponent } from '../../ui/offer-editor-head/offer-editor-head.component';
import { MARKETPLACE_HELP_TOPICS } from '../../help-topics';

import { injectManageMarketLink } from '../../data-access/manage-market-link';

/**
 * Creates an auction (`manage/:courseId/auctions/new`, in the drawer over the auctions list, or
 * `manage/:courseId/publish/auction`, in the catalog's) or edits a draft or a scheduled one
 * (`manage/:courseId/auctions/:auctionId/edit`). The last step decides how it starts: saved as a
 * draft, scheduled (draft + schedule) or opened now (direct launch, or open for an edited draft).
 */
@Component({
  selector: 'app-auction-form-page',
  imports: [
    AuctionFormComponent,
    CourseClosedNoticeComponent,
    ErrorStateComponent,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericConfirmModal,
    FormSkeletonComponent,
    ManageForbiddenStateComponent,
    OfferEditorHeadComponent,
    RouterLink,
    TPipe,
  ],
  template: `
    @if (forbidden()) {
      <app-manage-forbidden-state />
    } @else {
      <section class="page" [class.is-embedded]="embedded()">
        <app-offer-editor-head
          [embedded]="embedded()"
          [title]="
            (editing()
              ? 'marketplace.professor.auctions.form.editTitle'
              : 'marketplace.professor.auctions.form.createTitle'
            ) | t
          "
          [subtitle]="subtitle()"
          [helpTopic]="helpTopics.manageAuctions"
          [backLink]="sectionLink()"
          [backLabel]="'marketplace.professor.auctions.backToSection' | t"
        />

        @if (courseClosed()) {
          <app-course-closed-notice audience="professor" />
        }

        @if (loading()) {
          <app-form-skeleton
            layout="form"
            showActions
            [label]="'marketplace.professor.auctions.form.templatesLoading' | t"
          />
        }

        @if (loadError(); as message) {
          <app-error-state
            [title]="'marketplace.professor.auctions.form.templatesFailed' | t"
            [description]="message"
            [retryLabel]="'common.actions.retry' | t"
            (retry)="retry()"
          />
        } @else if (notEditable()) {
          <generic-callout tone="warning" [live]="false">
            <p>{{ 'marketplace.professor.auctions.form.notEditable' | t }}</p>
            <a action genericButton variant="ghost" size="sm" [routerLink]="sectionLink()">
              {{ 'marketplace.professor.auctions.backToSection' | t }}
            </a>
          </generic-callout>
        } @else if (professorReadOnly()) {
          <generic-callout tone="info" [title]="'marketplace.manage.readOnlyTitle' | t">
            {{
              (editing() ? 'marketplace.manage.readOnlyEdit' : 'marketplace.manage.readOnlyPublish')
                | t
            }}
          </generic-callout>
        } @else if (contextFailed()) {
          <generic-callout tone="danger" [title]="'marketplace.manage.cohortFailedTitle' | t">
            <p>
              {{
                (editing()
                  ? 'marketplace.manage.cohortFailedEdit'
                  : 'marketplace.manage.cohortFailedPublish'
                ) | t
              }}
            </p>
            <generic-button variant="ghost" size="sm" (click)="retryContext()">
              {{ 'marketplace.manage.retry' | t }}
            </generic-button>
          </generic-callout>
        } @else if (ready()) {
          <app-auction-form
            [layout]="embedded() ? 'single' : 'steps'"
            [templates]="templateOptions()"
            [offers]="offerOptions()"
            [offersLoading]="shopOffers.isLoading()"
            [offersFailed]="!!shopOffers.error()"
            (offersRetry)="shopOffers.reload()"
            [initial]="initial()"
            [editing]="editing()"
            [sourceLocked]="sourceLocked()"
            [saving]="saving()"
            (submitted)="save($event)"
            (cancelled)="backToSection()"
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
  styles: `
    :host {
      display: block;
      min-width: 0;
    }

    .page.is-embedded {
      gap: var(--space-3);
      margin-block: calc(-1 * var(--space-4));
    }

    .page {
      display: grid;
      grid-template-columns: minmax(0, 1fr);
      gap: var(--page-gap);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuctionFormPageComponent implements LeaveConfirmable {
  protected readonly helpTopics = MARKETPLACE_HELP_TOPICS;
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly service = inject(AuctionManageService);
  private readonly catalog = inject(CatalogManageService);
  private readonly permissions = inject(PermissionsService);
  private readonly context = inject(CourseMarketContextService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);

  protected readonly link = injectManageMarketLink();

  readonly courseId = input.required<string>();
  /** Rendered inside the catalog's side panel (route data), not as a page of its own. */
  readonly embedded = input(false);
  /** Section to return to after save or close (`auctions`, or empty for catalog). */
  readonly returnTo = input<string | undefined>(undefined);
  /** Set on the edit route only. */
  readonly auctionId = input<string | undefined>(undefined);

  protected returnTarget(): (string | number)[] {
    const section = this.returnTo();
    if (section !== undefined) {
      return section ? this.link(this.courseId(), section) : this.link(this.courseId());
    }
    return this.embedded() ? this.link(this.courseId()) : this.sectionLink();
  }

  readonly editing = computed(() => !!this.auctionId());
  readonly courseClosed = this.context.courseClosed(() => this.courseId());
  private readonly canMutate = this.context.canMutate(() => this.courseId());
  /** A professor with read-only access sees the vitrina but cannot publish or edit. */
  readonly professorReadOnly = this.context.professorReadOnly(() => this.courseId());
  /** The lookup of the course failed, so the page cannot tell whether the user may edit. */
  readonly contextFailed = this.context.courseFailed(() => this.courseId());

  retryContext(): void {
    this.context.retryCourse(this.courseId());
  }
  private readonly courseName = this.context.courseName(() => this.courseId());
  private readonly canEdit = computed(() => this.permissions.can('editCourseCatalog'));

  readonly templates = this.catalog.templatesResource(() => this.canEdit());
  /**
   * The course shop, to auction one of its offers as it is. The form shows its loading and its
   * failure next to the list of offers, so the template path keeps working meanwhile.
   */
  readonly shopOffers = this.catalog.catalogResource(() =>
    this.canEdit() ? this.courseId() : undefined,
  );
  readonly offerOptions = computed((): AuctionOfferOption[] =>
    this.shopOffers.error() ? [] : auctionOfferOptions(this.shopOffers.value() ?? []),
  );
  readonly saved = this.service.auction(
    () => (this.canEdit() ? this.courseId() : undefined),
    () => this.auctionId(),
  );
  /**
   * A draft can move its lot between a template and a shop offer; a scheduled auction keeps the
   * source it has (tpi-market#450).
   */
  readonly sourceLocked = computed(() => this.editing() && this.auction()?.status === 'SCHEDULED');

  private readonly form = viewChild(AuctionFormComponent);
  /** Asks before the form is discarded; also arms the browser's own prompt. */
  readonly leave = new FormLeave(() => this.form()?.isDirty() ?? false);

  /** Route guard hook: false while the unsaved-changes confirmation is shown. */
  canLeave(targetUrl: string): boolean {
    return this.leave.canLeave(targetUrl);
  }

  readonly saving = signal(false);
  /**
   * The draft a first save created. If the second request (schedule) fails, the retry edits this
   * draft instead of creating another one.
   */
  private readonly created = signal<AuctionResponse | null>(null);

  protected readonly sectionLink = computed(() => this.link(this.courseId(), 'auctions'));

  protected readonly subtitle = computed(() => {
    this.i18n.lang();
    return this.editing()
      ? this.i18n.t('marketplace.professor.auctions.form.editSubtitle')
      : this.i18n.t('marketplace.professor.auctions.form.createSubtitle', {
          name: this.courseName() ?? this.i18n.t('marketplace.manage.cohortFallback'),
        });
  });

  /**
   * Lives cannot be auctioned (tpi-market rejects them), and neither can AI credits (auctions with
   * credits are out of scope: the server keeps them off), so none of them is offered.
   */
  readonly templateOptions = computed((): AuctionTemplateOption[] => {
    const listed = (this.templates.error() ? [] : (this.templates.value() ?? [])).filter(
      template => template.itemType !== 'LIFE' && template.itemType !== 'AI_CREDITS',
    );
    this.i18n.lang();
    return listed.map(template => ({
      templateId: template.templateId,
      itemType: template.itemType,
      name: template.name,
      description: template.description,
      defaultApplicableChallenges: template.defaultConfiguration.applicableChallenges,
      defaultUsableInExams: template.defaultConfiguration.usableInExams,
      defaultCreditsQuantity: template.defaultConfiguration.creditsQuantity,
    }));
  });

  private readonly auction = computed((): AuctionResponse | undefined =>
    this.saved.error() ? undefined : this.saved.value(),
  );

  readonly initial = computed((): AuctionFormValue | null => {
    const auction = this.auction();
    return auction ? formFromAuction(auction) : null;
  });

  readonly forbidden = computed(
    () =>
      !this.canEdit() ||
      isMarketForbidden(this.templates.error()) ||
      isMarketForbidden(this.saved.error()),
  );

  readonly loading = computed(
    () =>
      (this.templates.isLoading() && !this.templates.hasValue()) ||
      (this.editing() && this.saved.isLoading() && !this.saved.hasValue()),
  );

  readonly loadError = computed(() => {
    const error = this.templates.error() ?? (this.editing() ? this.saved.error() : undefined);
    if (!error || isMarketForbidden(error)) return undefined;
    this.i18n.lang();
    return marketErrorMessage(
      this.i18n,
      error,
      this.i18n.t('marketplace.professor.auctions.loadFallback'),
    );
  });

  /** Only drafts and scheduled auctions can be edited. */
  readonly notEditable = computed(() => {
    const auction = this.auction();
    return (
      this.editing() && !!auction && auction.status !== 'DRAFT' && auction.status !== 'SCHEDULED'
    );
  });

  readonly ready = computed(
    () =>
      this.templates.hasValue() && (!this.editing() || this.saved.hasValue()) && this.canMutate(),
  );

  retry(): void {
    this.templates.reload();
    if (this.editing()) this.saved.reload();
  }

  /** Cancel: goes back to the list, through the guard when there are changes. */
  backToSection(): void {
    void this.router.navigate(this.returnTarget());
  }

  save(value: AuctionFormValue): void {
    if (this.saving() || !this.canMutate()) return;
    this.saving.set(true);
    this.request(value).subscribe({
      next: () => {
        this.saving.set(false);
        this.toast.success(this.successMessage(value));
        this.leave.leaveAfterSave(this.returnTarget());
      },
      error: (error: unknown) => {
        this.saving.set(false);
        // A toast, as every other market save: it goes away by itself and leaves the form in place.
        // A server failure carries the gateway's own text, in English: it gets ours instead.
        const status = marketProblemOf(error)?.status ?? 0;
        this.toast.error(
          this.i18n.t('marketplace.professor.auctions.form.saveFailedTitle'),
          status >= 500
            ? this.i18n.t('marketplace.professor.auctions.form.saveServerFailed')
            : marketErrorMessage(
                this.i18n,
                error,
                this.i18n.t('marketplace.professor.auctions.form.saveFallback'),
              ),
        );
      },
    });
  }

  /** The requests that make the form true, chained when it takes two. */
  private request(value: AuctionFormValue): Observable<AuctionResponse> {
    const course = this.courseId();
    // A draft created by an earlier try of this same form is edited, never created twice.
    const saved = this.auction() ?? this.created();
    // The version of a response is read from `GET /{id}` when it is missing, never guessed.
    const versionOf = (auction: AuctionResponse): Observable<number> =>
      this.service.versionOf(course, auction.id, auction.version);
    const then = (first: Observable<AuctionResponse>): Observable<AuctionResponse> =>
      first.pipe(
        switchMap(auction => {
          if (value.launch === 'OPEN') {
            return versionOf(auction).pipe(
              switchMap(version => this.service.openNow(course, auction.id, { version })),
            );
          }
          if (value.launch === 'SCHEDULED' && auction.status !== 'SCHEDULED') {
            return versionOf(auction).pipe(
              switchMap(version =>
                this.service.schedule(course, auction.id, {
                  scheduledStartAt: toAuctionStart(value.start),
                  version,
                }),
              ),
            );
          }
          return [auction];
        }),
      );
    if (saved) {
      return then(
        versionOf(saved).pipe(
          switchMap(version =>
            this.service.update(
              course,
              saved.id,
              toAuctionPatch(value, version, saved.status === 'SCHEDULED'),
            ),
          ),
        ),
      );
    }
    if (value.launch === 'OPEN') {
      return this.service.launch(course, toLaunchRequest(value));
    }
    return then(
      this.service
        .createDraft(course, toLaunchRequest(value))
        .pipe(tap(draft => this.created.set(draft))),
    );
  }

  private successMessage(value: AuctionFormValue): string {
    switch (value.launch) {
      case 'OPEN':
        return this.i18n.t('marketplace.professor.auctions.toasts.opened');
      case 'SCHEDULED':
        return this.i18n.t('marketplace.professor.auctions.toasts.scheduled', {
          date: formatAuctionDateTime(toAuctionStart(value.start), this.format),
        });
      default:
        return this.i18n.t(
          this.editing()
            ? 'marketplace.professor.auctions.toasts.saved'
            : 'marketplace.professor.auctions.toasts.draftSaved',
        );
    }
  }
}
