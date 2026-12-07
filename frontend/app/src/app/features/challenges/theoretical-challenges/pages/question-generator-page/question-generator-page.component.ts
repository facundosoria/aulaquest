import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericEmptyState,
  GenericIcon,
  GenericIconButton,
  GenericSkeleton,
  GenericTabItem,
  GenericTabs,
  GenericTitle,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { MascotVisibilityService } from '../../../../../core/mascot/mascot-visibility.service';
import { MascotMood } from '../../../../../core/mascot/mascot.models';
import { PlatformMascotComponent } from '../../../../../core/ui/mascot/platform-mascot.component';
import { TheoryTranslate } from '../../data-access/theory-translate';

import {
  GenerationRequest,
  GenerationRequestPayload,
  GenerationRequestStatus,
  isFinishedGeneration,
} from '../../data-access/question-generator.models';
import {
  AdjustmentReason,
  AdjustmentRemovals,
  DEFAULT_GENERATION_FORM,
  withDrawnPlans,
  GenerationFormErrors,
  GenerationFormValue,
  GeneratorErrorView,
  adjustmentReasonOf,
  describeGeneratorError,
  failureMessage,
  formatIsoDate,
  httpFailureOf,
  isRetryableFailure,
  nextPollDelay,
  toAdjustedForm,
  toGenerationPayload,
  toRetryPayload,
  validateGenerationForm,
} from '../../data-access/question-generator.rules';
import {
  QuestionGeneratorService,
  generatorCohortsOf,
} from '../../data-access/question-generator.service';
import { bindCourseBankCrumbs } from '../../data-access/course-bank';
import { saveViewMode, savedViewMode } from '../../data-access/saved-view';
import { GenerationProgressComponent } from '../../ui/generation-progress/generation-progress.component';
import { GenerationRequestFormComponent } from '../../ui/generation-request-form/generation-request-form.component';
import {
  GENERATION_STATUS_LABELS,
  GenerationRequestListComponent,
} from '../../ui/generation-request-list/generation-request-list.component';
import { GeneratorStepsComponent } from '../../ui/generator-steps/generator-steps.component';
import { bankUrl } from '../../data-access/course-bank';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { cohortDisplayName } from '../../../../courses/data-access/cohort-settings.models';

/** UI preference: the view of the requests the professor chose last (`list-views` skill). */
export const REQUESTS_VIEW_KEY = 'tpi.view.challenges.generatorRequests';

/** The tabs of the page: the form of a new request, and the professor's requests. */
export type GeneratorTab = 'new' | 'history';

/** The steps of a request that goes well; a `FAILED` one has none. */
const FOLLOWED_STEPS: readonly GenerationRequestStatus[] = ['PENDING', 'GENERATING', 'READY'];

/**
 * How the mascot looks while a request is followed: thinking until it is done, happy when the
 * draft is ready, switched off when the course does not use AI and startled by any other failure.
 * @param status the current status of the request
 * @param failureCode why it failed, when it did
 * @returns the mood of the mascot
 */
export const generationMood = (
  status: GenerationRequestStatus,
  failureCode?: string,
): MascotMood => {
  switch (status) {
    case 'PENDING':
    case 'GENERATING':
      return 'thinking';
    case 'READY':
      return 'happy';
    case 'FAILED':
      return failureCode === 'AI_DISABLED' ? 'offline' : 'oops';
  }
};

/**
 * Says where a followed request stands, for the live region (HU85 CA1).
 * @param status the current status of the request
 * @param failureCode why it failed, when it did
 * @param canAdjust whether the page offers "Ajustar el pedido" for this request
 * @returns the sentence the page shows and screen readers announce
 */
export const followedStatusMessage = (
  status: GenerationRequestStatus,
  failureCode?: string,
  t: TheoryTranslate = key => key,
  canAdjust = false,
): string => {
  switch (status) {
    case 'PENDING':
      return t('theoretical.generator.followed.pending');
    case 'GENERATING':
      return t('theoretical.generator.followed.generating');
    case 'READY':
      return t('theoretical.generator.followed.ready');
    case 'FAILED':
      return failureMessage(failureCode, t, canAdjust);
  }
};

/**
 * "Generar con IA" (HU85): the professor asks llm-service (Servicio de LLM / Inteligencia Artificial) for theory
 * questions about the material of a cohort and follows the request until the
 * draft is ready. Nothing here is saved in Desafíos teóricos: the bank only receives the
 * questions the professor approves and imports later (HU87).
 */
/** How long the card of the request just created stays lit. */
const JUST_CREATED_MS = 8000;

@Component({
  selector: 'app-question-generator-page',
  imports: [
    TPipe,
    GenerationRequestFormComponent,
    GenerationRequestListComponent,
    GeneratorStepsComponent,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericEmptyState,
    GenericIcon,
    GenericIconButton,
    GenerationProgressComponent,
    GenericSkeleton,
    GenericTabs,
    GenericViewToggle,
    GenericTitle,
    PlatformMascotComponent,
    RouterLink,
  ],
  template: `
    <section class="generator-page">
      <header #pageHeader class="header">
        <!-- HU120: the page is about one course, so it is named after it; the trail says "generator". -->
        <generic-title [level]="1">
          {{ cohort()?.label ?? ('theoretical.generator.title' | t) }}
        </generic-title>
      </header>
      <app-generator-steps [current]="0" />

      <!-- Always in the DOM: a live region created together with its text may not be announced. -->
      <p id="followed-status" class="visually-hidden" aria-live="polite">{{ followedMessage() }}</p>

      @if (cohorts.isLoading()) {
        <div aria-busy="true">
          <generic-skeleton variant="text" [lines]="2" />
          <p class="visually-hidden" role="status">
            {{ 'theoretical.generator.cohortsLoading' | t }}
          </p>
        </div>
      } @else if (cohorts.error()) {
        <generic-empty-state
          role="status"
          [title]="'theoretical.generator.cohortsError' | t"
          [description]="'theoretical.generator.connectionHint' | t"
        >
          @if (mascotKind() !== 'NONE') {
            <app-platform-mascot
              inline
              icon
              class="state-mascot"
              [kind]="mascotKind()"
              mood="oops"
            />
          }
          <generic-button action variant="secondary" (click)="cohorts.reload()">
            {{ 'theoretical.generator.retry' | t }}
          </generic-button>
        </generic-empty-state>
      } @else if (!cohort()) {
        <!-- HU120: no course picker, so without a course of its own the generator asks for one. -->
        <generic-empty-state
          [title]="
            (course() ? 'theoretical.generator.courseNotAllowed' : 'theoretical.generator.noCourse')
              | t
          "
          [description]="
            (course()
              ? 'theoretical.generator.courseNotAllowedHint'
              : 'theoretical.generator.noCourseHint'
            ) | t
          "
        >
          @if (mascotKind() !== 'NONE') {
            <app-platform-mascot
              inline
              icon
              class="state-mascot"
              [kind]="mascotKind()"
              mood="idle"
            />
          }
          <a action genericButton variant="secondary" [routerLink]="coursesLink">
            {{ 'theoretical.generator.goToCourses' | t }}
          </a>
        </generic-empty-state>
      } @else {
        <!-- Above the tabs: the followed request stays in sight from the form and from the history. -->
        @if (followedShown() || followedError() || (followedRequest() && retryError())) {
          <section class="section" aria-labelledby="followed-heading">
            <h2 #followedHeading id="followed-heading" class="section-title" tabindex="-1">
              {{ 'theoretical.generator.followedHeading' | t }}
            </h2>
            @if (followedShown() ? followedRequest() : undefined; as request) {
              <!-- Decorative: #followed-status already announces this message. -->
              <div class="followed">
                <generic-callout
                  [tone]="followedTone()"
                  [title]="statusLabels[request.status] | t"
                  [live]="false"
                >
                  <p>{{ followedMessage() }}</p>
                  <!-- One cell of the callout grid: each [action] takes its own, so apart they wrap. -->
                  <div action class="notice-actions">
                    @if (request.status === 'READY') {
                      <generic-button variant="primary" (click)="review(request)">
                        {{ 'theoretical.generator.review' | t }}
                      </generic-button>
                    }
                    @if (retryPayload() && !retryError()?.rejected) {
                      <generic-button
                        variant="secondary"
                        [disabled]="submitting()"
                        (click)="retry()"
                      >
                        {{ 'theoretical.generator.retryRequest' | t }}
                      </generic-button>
                    }
                    @if (failureAdjustReason(); as reason) {
                      <generic-button
                        variant="secondary"
                        [disabled]="submitting()"
                        (click)="adjust(reason)"
                      >
                        {{ 'theoretical.generator.adjustRequest' | t }}
                      </generic-button>
                    }
                    <!-- HU120: closed until the request changes status; it stays in "Tus pedidos". -->
                    <button
                      genericIconButton
                      type="button"
                      [attr.aria-label]="'theoretical.generator.dismiss' | t"
                      (click)="dismissFollowed()"
                    >
                      <generic-icon name="close" />
                    </button>
                  </div>
                </generic-callout>
              </div>
              @if (followedStepIndex() >= 0 && request.status !== 'READY') {
                <!-- Read-only run (queued, generating); #followed-status announces the changes. -->
                <app-generation-progress
                  [createdAt]="request.createdAt"
                  [status]="request.status"
                />
              }
            }
            @if (followedError(); as failure) {
              <generic-callout tone="danger" [title]="'theoretical.generator.followedError' | t">
                <p>{{ failure.message }}</p>
                <generic-button action variant="secondary" (click)="checkAgain()">
                  {{ 'theoretical.generator.checkAgain' | t }}
                </generic-button>
              </generic-callout>
            }
            @if (retryError(); as failure) {
              <generic-callout tone="danger" [title]="'theoretical.generator.submitError' | t">
                <p>{{ failure.message }}</p>
                @if (failure.rejected && adjustableRequest()) {
                  <generic-button
                    action
                    variant="secondary"
                    [disabled]="submitting()"
                    (click)="adjust('invalid')"
                  >
                    {{ 'theoretical.generator.adjustRequest' | t }}
                  </generic-button>
                }
              </generic-callout>
            }
          </section>
        }

        <generic-tabs
          [idPrefix]="tabsId"
          align="start"
          [tabs]="tabs()"
          [activeId]="activeTab()"
          (activeIdChange)="selectTab($event)"
        />

        @if (activeTab() === 'new') {
          <section
            class="section"
            role="tabpanel"
            [id]="tabsId + '-panel-new'"
            [attr.aria-labelledby]="tabsId + '-tab-new'"
          >
            <!-- The tab names the panel; the heading stays for the focus of "Ajustar el pedido". -->
            <h2
              #requestHeading
              id="request-heading"
              class="visually-hidden"
              tabindex="-1"
              [attr.aria-describedby]="adjustmentNotice() ? 'adjust-notice' : null"
            >
              {{ 'theoretical.generator.newRequest' | t }}
            </h2>
            @if (material.isLoading()) {
              <div aria-busy="true">
                <generic-skeleton variant="card" />
                <p class="visually-hidden" role="status">
                  {{ 'theoretical.generator.materialLoading' | t }}
                </p>
              </div>
            } @else if (material.error()) {
              <generic-empty-state
                role="status"
                [title]="'theoretical.generator.materialError' | t"
                [description]="materialErrorMessage()"
              >
                @if (mascotKind() !== 'NONE') {
                  <app-platform-mascot
                    inline
                    icon
                    class="state-mascot"
                    [kind]="mascotKind()"
                    mood="oops"
                  />
                }
                <generic-button action variant="secondary" (click)="material.reload()">
                  {{ 'theoretical.generator.retry' | t }}
                </generic-button>
              </generic-empty-state>
            } @else if (documents().length === 0) {
              <generic-empty-state
                [title]="'theoretical.generator.materialEmpty' | t"
                [description]="'theoretical.generator.materialHint' | t"
              >
                @if (mascotKind() !== 'NONE') {
                  <app-platform-mascot
                    inline
                    icon
                    class="state-mascot"
                    [kind]="mascotKind()"
                    mood="idle"
                  />
                }
              </generic-empty-state>
            } @else {
              @if (adjustmentNotice(); as notice) {
                <!-- Announced when the heading gets the focus (described by it), not as a live region. -->
                <generic-callout
                  id="adjust-notice"
                  tone="info"
                  [title]="'theoretical.generator.adjust.title' | t"
                  [live]="false"
                >
                  <p>{{ notice.hint }}</p>
                  @for (line of notice.removed; track line) {
                    <p>{{ line }}</p>
                  }
                  <button
                    action
                    genericIconButton
                    type="button"
                    [attr.aria-label]="'theoretical.generator.dismiss' | t"
                    (click)="dismissAdjustment()"
                  >
                    <generic-icon name="close" />
                  </button>
                </generic-callout>
              }
              @if (submitError(); as failure) {
                <!-- Focused when it shows, so it is read from the top: no live region on top of that. -->
                <div #submitErrorBox class="focus-target" tabindex="-1">
                  <generic-callout
                    tone="danger"
                    [title]="'theoretical.generator.submitError' | t"
                    [live]="false"
                  >
                    <p>{{ failure.message }}</p>
                  </generic-callout>
                </div>
              }
              <app-generation-request-form
                [(value)]="form"
                [material]="documents()"
                [errors]="visibleErrors()"
                [violations]="submitError()?.violations ?? []"
                [submitting]="submitting()"
                (submitted)="submit()"
              />
            }
          </section>
        } @else {
          <section
            class="section"
            role="tabpanel"
            [id]="tabsId + '-panel-history'"
            [attr.aria-labelledby]="tabsId + '-tab-history'"
          >
            @if (requests.isLoading() && !requests.hasValue()) {
              <div aria-busy="true">
                <generic-skeleton variant="text" [lines]="3" />
                <p class="visually-hidden" role="status">
                  {{ 'theoretical.generator.historyLoading' | t }}
                </p>
              </div>
            } @else if (requests.error()) {
              <generic-empty-state
                role="status"
                [title]="'theoretical.generator.historyError' | t"
                [description]="'theoretical.generator.historyRetry' | t"
              >
                @if (mascotKind() !== 'NONE') {
                  <app-platform-mascot
                    inline
                    icon
                    class="state-mascot"
                    [kind]="mascotKind()"
                    mood="oops"
                  />
                }
                <generic-button action variant="secondary" (click)="requests.reload()">
                  {{ 'theoretical.generator.retry' | t }}
                </generic-button>
              </generic-empty-state>
            } @else if (requestList().length === 0) {
              <generic-empty-state
                [title]="'theoretical.generator.historyEmpty' | t"
                [description]="'theoretical.generator.historyHint' | t"
              >
                @if (mascotKind() !== 'NONE') {
                  <app-platform-mascot
                    inline
                    icon
                    class="state-mascot"
                    [kind]="mascotKind()"
                    mood="idle"
                  />
                }
              </generic-empty-state>
            } @else {
              <div class="view-bar">
                <generic-view-toggle
                  [mode]="viewMode()"
                  [groupLabel]="'theoretical.generator.view.label' | t"
                  [cardsLabel]="'theoretical.generator.view.cards' | t"
                  [cardsTitle]="'theoretical.generator.view.cardsTitle' | t"
                  [listLabel]="'theoretical.generator.view.list' | t"
                  [listTitle]="'theoretical.generator.view.listTitle' | t"
                  (modeChange)="setViewMode($event)"
                />
              </div>
              <app-generation-request-list
                [requests]="requestList()"
                [documents]="documents()"
                [view]="viewMode()"
                [followedId]="followedId()"
                [highlightId]="justCreatedId()"
                (followed)="follow($event)"
                (reviewed)="review($event)"
              />
            }
          </section>
        }
      }
    </section>
  `,
  styleUrl: './question-generator-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class QuestionGeneratorPageComponent {
  private readonly i18n = inject(I18nPort);
  protected readonly mascotKind = inject(MascotVisibilityService).appMascot;
  private readonly t: TheoryTranslate = (key, params) => {
    this.i18n.lang();
    return this.i18n.t(key, params);
  };

  private readonly generator = inject(QuestionGeneratorService);
  private readonly courseContext = inject(CohortContextFacade);
  private readonly router = inject(Router);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly statusLabels = GENERATION_STATUS_LABELS;

  /** Cohorts where the user is a full professor. */
  protected readonly cohorts = this.generator.cohortsResource();

  /** HU111: the course whose bank opened the generator (`?course=`), so its questions land there. */
  readonly course = input<string | undefined>();

  /**
   * HU120: the course of the generator, only the one of `?course=` and only if the user is a full
   * professor there. There is no picker, so it never falls back to another course: without one,
   * the page asks to open the generator from a course.
   */
  protected readonly cohort = computed(() => {
    const found = generatorCohortsOf(
      this.cohorts.hasValue() ? this.cohorts.value() : undefined,
    ).find(candidate => candidate.id === this.course());
    if (!found) {
      return undefined;
    }
    // The name the rest of the app shows, when the course context of this cohort is loaded.
    const named = this.courseContext.cohort();
    return {
      id: found.id,
      label:
        named?.id === found.id
          ? cohortDisplayName(named)
          : this.t('theoretical.generator.cohortOption', {
              name: found.courseBaseName,
              date: formatIsoDate(found.startDate),
            }),
    };
  });

  protected readonly cohortId = computed(() => this.cohort()?.id);

  /** Where the courses are listed, to open the generator from one of them. */
  protected readonly coursesLink = bankUrl(undefined);

  /** HU120: the open tab (`?tab=history`), so the history can be linked and survives a reload. */
  readonly tab = input<string | undefined>();

  protected readonly tabsId = 'generator-tabs';
  protected readonly activeTab = linkedSignal<GeneratorTab>(() =>
    this.tab() === 'history' ? 'history' : 'new',
  );
  protected readonly tabs = computed<GenericTabItem[]>(() => [
    { id: 'new', label: this.t('theoretical.generator.newRequest') },
    {
      id: 'history',
      label: this.t('theoretical.generator.history'),
      count: this.requestList().length || undefined,
    },
  ]);

  /** Documents the generator can read for the selected cohort (E10). */
  protected readonly material = this.generator.materialResource(() => this.cohortId());

  protected readonly documents = computed(() =>
    this.material.hasValue() ? (this.material.value()?.items ?? []) : [],
  );

  /** The professor's requests of the selected cohort, newest first (E2). */
  protected readonly requests = this.generator.requestsResource(() => this.cohortId());

  protected readonly requestList = computed(() =>
    this.requests.hasValue() ? (this.requests.value()?.items ?? []) : [],
  );

  /** What the professor filled in. Changing the cohort clears the chosen documents. */
  protected readonly form = linkedSignal<string | undefined, GenerationFormValue>({
    source: this.cohortId,
    computation: (_cohort, previous) => ({
      ...(previous?.value ?? withDrawnPlans(DEFAULT_GENERATION_FORM)),
      documents: [],
    }),
  });

  /** Whether the professor already tried to send: errors show from then on. */
  private readonly attempted = signal(false);

  protected readonly errors = computed<GenerationFormErrors>(() =>
    validateGenerationForm(this.form(), this.documents(), this.t),
  );

  protected readonly visibleErrors = computed<GenerationFormErrors>(() =>
    this.attempted() ? this.errors() : {},
  );

  protected readonly submitting = signal(false);

  protected readonly submitError = signal<GeneratorErrorView | null>(null);

  /** The request whose status is followed. */
  protected readonly followedId = signal<string | undefined>(undefined);

  /** The request just created: «Tus pedidos» opens on it and its card lights up for a few seconds. */
  protected readonly justCreatedId = signal<string | undefined>(undefined);
  private justCreatedTimer?: ReturnType<typeof setTimeout>;
  private readonly _clearJustCreated = this.destroyRef.onDestroy(() =>
    clearTimeout(this.justCreatedTimer),
  );

  /** The followed request (E3), checked again until it is ready or failed. */
  protected readonly followed = this.generator.requestResource(
    () => this.cohortId(),
    () => this.followedId(),
  );

  /**
   * The followed request, read safely: `value()` of a resource in error state
   * throws, so a failed check (503, network, 404) must never reach the template or
   * an effect through it. While the check fails, the last request read for the same
   * id stays here, so the professor still sees where the request stood.
   */
  protected readonly followedRequest = linkedSignal<
    { id: string | undefined; request: GenerationRequest | undefined },
    GenerationRequest | undefined
  >({
    source: () => ({
      id: this.followedId(),
      request: this.followed.hasValue() ? this.followed.value() : undefined,
    }),
    computation: (source, previous) =>
      source.request ?? (previous?.source.id === source.id ? previous?.value : undefined),
  });

  /** Why the last check of the followed request failed, shown with a way to check again. */
  protected readonly followedError = computed<GeneratorErrorView | null>(() => {
    const error = this.followed.error();
    return error ? describeGeneratorError(error, this.t) : null;
  });

  /**
   * HU120: the request and status whose notice the professor closed. A new status is a new key,
   * so the notice shows again when the request moves on (ready, failed).
   */
  private readonly dismissedFollowed = signal<string | undefined>(undefined);
  private readonly followedKey = computed(() => {
    const request = this.followedRequest();
    return request ? `${request.id}:${request.status}` : undefined;
  });
  protected readonly followedShown = computed(
    () => this.followedKey() !== undefined && this.followedKey() !== this.dismissedFollowed(),
  );

  protected readonly followedMessage = computed(() => {
    const request = this.followedRequest();
    return request
      ? followedStatusMessage(
          request.status,
          request.failureCode,
          this.t,
          this.failureAdjustReason() !== undefined,
        )
      : '';
  });

  /** How many steps a request that goes well has, the end of the progress bar. */
  /** List or grid of the requests; the list is the default. */
  protected readonly viewMode = signal<ViewMode>(savedViewMode(REQUESTS_VIEW_KEY));

  protected setViewMode(mode: ViewMode): void {
    this.viewMode.set(mode);
    saveViewMode(REQUESTS_VIEW_KEY, mode);
  }

  /** Where the followed request stands in the steps; -1 once it failed, when there is no bar. */
  protected readonly followedStepIndex = computed(() => {
    const status = this.followedRequest()?.status;
    return status ? FOLLOWED_STEPS.indexOf(status) : -1;
  });

  protected readonly followedTone = computed(() => {
    const status = this.followedRequest()?.status;
    if (status === 'READY') {
      return 'success';
    }
    return status === 'FAILED' ? 'danger' : 'info';
  });

  /**
   * Why the last retry could not be sent, shown next to the retry button.
   * `rejected` means the service answered 400: the request cannot be repeated as it is.
   */
  protected readonly retryError = signal<{ message: string; rejected: boolean } | null>(null);

  /**
   * The followed request when the professor can correct it in the form: it failed,
   * the service returned its parameters and the form is on the page. Its server
   * `violations` are never read: they may quote the professor's instructions.
   */
  protected readonly adjustableRequest = computed<GenerationRequest | undefined>(() => {
    const request = this.followedRequest();
    return request?.status === 'FAILED' && request.parameters && this.documents().length > 0
      ? request
      : undefined;
  });

  /**
   * Why the followed request is adjusted instead of retried: its failure would
   * happen again as it is (not enough material, or something no longer valid).
   * Undefined when it cannot be adjusted or the plain retry is the way.
   */
  protected readonly failureAdjustReason = computed<AdjustmentReason | undefined>(() =>
    adjustmentReasonOf(this.adjustableRequest()?.failureCode),
  );

  /** What "Ajustar el pedido" loaded into the form, until the adjusted request is sent. */
  private readonly adjustment = signal<{
    reason: AdjustmentReason;
    removals: AdjustmentRemovals;
  } | null>(null);

  /** The hint and the removals the professor reads next to the preloaded form. */
  protected readonly adjustmentNotice = computed<{ hint: string; removed: string[] } | null>(() => {
    const adjustment = this.adjustment();
    if (!adjustment) {
      return null;
    }
    const { documents, pageRanges } = adjustment.removals;
    const removed: string[] = [];
    if (documents > 0) {
      removed.push(
        documents === 1
          ? this.t('theoretical.generator.adjust.removedDocumentOne')
          : this.t('theoretical.generator.adjust.removedDocuments', { count: documents }),
      );
    }
    for (const name of pageRanges) {
      removed.push(this.t('theoretical.generator.adjust.removedPages', { name }));
    }
    return { hint: this.t(`theoretical.generator.adjust.${adjustment.reason}`), removed };
  });

  private readonly requestHeading = viewChild<ElementRef<HTMLElement>>('requestHeading');
  private readonly pageHeader = viewChild<ElementRef<HTMLElement>>('pageHeader');
  private readonly followedHeading = viewChild<ElementRef<HTMLElement>>('followedHeading');
  private readonly submitErrorBox = viewChild<ElementRef<HTMLElement>>('submitErrorBox');
  private readonly requestForm = viewChild(GenerationRequestFormComponent);

  /**
   * The body to send again when the followed request failed and retrying makes
   * sense. It is built from what the service returned for that request, so it
   * works for requests of earlier visits too. Without `parameters` (llm-service
   * not upgraded yet) there is nothing to send and no retry is offered (HU92 CA4).
   */
  protected readonly retryPayload = computed<GenerationRequestPayload | undefined>(() => {
    const request = this.followedRequest();
    if (request?.status !== 'FAILED' || !isRetryableFailure(request.failureCode)) {
      return undefined;
    }
    return toRetryPayload(request);
  });

  protected readonly materialErrorMessage = computed(() => {
    const error = this.material.error();
    const status = httpFailureOf(error)?.status;
    return status !== undefined && [403, 429, 503].includes(status)
      ? describeGeneratorError(error, this.t).message
      : this.i18n.t('theoretical.generator.materialLoadFailed');
  });

  /**
   * The key of the submission being sent. It is reused while the same form is
   * retried, so a lost answer never creates a second request (HU85 CA7).
   */
  private submission: { form: GenerationFormValue; key: string } | null = null;

  /**
   * The key of the retry being sent, per failed request. Like `submission`, it is
   * reused while the same retry is clicked again, so a lost answer never creates
   * a second request.
   */
  private retryAttempt: { requestId: string; key: string } | null = null;

  /** When the professor started following the current request, for the poll rhythm. */
  private followStartedAt = 0;

  /** Last status seen, to refresh the list only when it changes. */
  private lastStatus: GenerationRequestStatus | undefined;

  constructor() {
    // Load the course detail on cold entry so the generator uses cohortDisplayName consistently.
    effect(() => {
      const courseId = this.course();
      if (courseId && this.courseContext.cohort()?.id !== courseId) {
        untracked(() => this.courseContext.loadCohort(courseId));
      }
    });
    bindCourseBankCrumbs(
      () => this.cohort()?.id ?? this.course(),
      () => {
        const courseId = this.cohort()?.id ?? this.course();
        const named = this.courseContext.cohort();
        if (courseId && named?.id === courseId) return cohortDisplayName(named);
        return this.courseContext.error() ? this.cohort()?.label : undefined;
      },
    );
    // Check the followed request again until it is ready or failed: every 3 s
    // for a minute, then every 10 s. Leaving the page clears the timer. While a
    // check fails the polling stops: retrying a 404 or a dead connection by itself
    // only hides the problem, so the professor decides with "check again".
    effect(onCleanup => {
      const request = this.followedRequest();
      if (
        !request ||
        isFinishedGeneration(request.status) ||
        this.followed.isLoading() ||
        this.followed.error()
      ) {
        return;
      }
      const timer = setTimeout(
        () => this.followed.reload(),
        nextPollDelay(Date.now() - this.followStartedAt),
      );
      onCleanup(() => clearTimeout(timer));
    });

    // When the followed request changes status, the list shows the new one too.
    // A request followed from its start that fails takes the professor back to the top, where
    // its status says why; one already failed when picked from the history does not.
    effect(() => {
      const status = this.followedRequest()?.status;
      if (status && status !== this.lastStatus) {
        const previous = this.lastStatus;
        this.lastStatus = status;
        untracked(() => {
          this.requests.reload();
          if (status === 'FAILED' && previous !== undefined) {
            this.showFollowed();
          }
        });
      }
    });

    // A change of cohort stops following a request of the previous one.
    effect(() => {
      this.cohortId();
      untracked(() => {
        this.followedId.set(undefined);
        this.submitError.set(null);
        this.retryError.set(null);
        this.adjustment.set(null);
        this.attempted.set(false);
      });
    });
  }

  /**
   * Opens a tab and writes it in the URL without a new history entry, so a reload or a shared
   * link opens the same tab and the back button still leaves the page.
   */
  protected selectTab(id: string): void {
    const tab: GeneratorTab = id === 'history' ? 'history' : 'new';
    this.activeTab.set(tab);
    void this.router.navigate([], {
      queryParams: { tab: tab === 'history' ? 'history' : null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  /** Opens the review of a ready request (HU86). */
  protected review(request: GenerationRequest): void {
    const cohortId = this.cohortId();
    if (cohortId) {
      void this.router.navigate([
        '/challenges/theoretical/generator',
        cohortId,
        'requests',
        request.id,
      ]);
    }
  }

  /** Asks again for the status of the followed request after a failed check. */
  protected checkAgain(): void {
    this.followed.reload();
  }

  /** Closes the notice of the followed request; the focus goes to the open tab, next in line. */
  protected dismissFollowed(): void {
    this.dismissedFollowed.set(this.followedKey());
    this.focusAfterRender(`${this.tabsId}-tab-${this.activeTab()}`);
  }

  /** Closes the notice of "Ajustar el pedido"; the focus goes back to the heading of the form. */
  protected dismissAdjustment(): void {
    this.adjustment.set(null);
    this.focusAfterRender('request-heading');
  }

  private focusAfterRender(id: string): void {
    afterNextRender(() => document.getElementById(id)?.focus(), { injector: this.injector });
  }

  protected follow(request: GenerationRequest): void {
    // What went wrong with the previous request does not belong to the one followed now.
    this.retryError.set(null);
    // A request picked from the history shows its notice again, even if it was closed before.
    this.dismissedFollowed.set(undefined);
    this.lastStatus = undefined;
    this.followStartedAt = Date.now();
    this.followedId.set(request.id);
  }

  /** Validates the form and asks for the generation (E1). */
  protected submit(): void {
    const cohortId = this.cohortId();
    if (!cohortId || this.submitting()) {
      return;
    }
    this.attempted.set(true);
    if (Object.keys(this.errors()).length > 0) {
      // HU120: the professor lands on what to fix, not on a button that did nothing.
      this.requestForm()?.focusFirstError(this.errors());
      return;
    }
    const form = this.form();
    if (this.submission?.form !== form) {
      this.submission = { form, key: crypto.randomUUID() };
    }
    this.dispatch(cohortId, toGenerationPayload(form), this.submission.key, 'submit');
  }

  /**
   * Sends the parameters of the failed request again as a new request: its own
   * key, so the service creates another one and the failed one stays as it is
   * (HU92 scenario 3). The key stays the same until the retry succeeds or the
   * service rejects it, so clicking again after a lost answer is safe.
   */
  protected retry(): void {
    const cohortId = this.cohortId();
    const failedId = this.followedRequest()?.id;
    const payload = this.retryPayload();
    if (!cohortId || !failedId || !payload || this.submitting()) {
      return;
    }
    if (this.retryAttempt?.requestId !== failedId) {
      this.retryAttempt = { requestId: failedId, key: crypto.randomUUID() };
    }
    this.dispatch(cohortId, payload, this.retryAttempt.key, 'retry');
  }

  /**
   * Loads the failed request into the form so the professor corrects it (HU92 CA4).
   * Nothing is sent: the adjusted form goes through the normal submit as a new
   * request with its own key, and the failed one stays in the history. What the
   * material no longer has is left out and said next to the form, where the focus
   * goes so keyboard and screen reader users start at the form. The instructions
   * only live in the form: they are not logged nor stored.
   * @param reason what the hint next to the form explains
   */
  protected adjust(reason: AdjustmentReason): void {
    const request = this.adjustableRequest();
    const adjusted = request ? toAdjustedForm(request, this.documents()) : undefined;
    if (!adjusted || this.submitting()) {
      return;
    }
    this.form.set(adjusted.value);
    this.attempted.set(false);
    this.submitError.set(null);
    this.retryError.set(null);
    this.adjustment.set({ reason, removals: adjusted.removals });
    // The adjusted request goes back to the form, wherever it was adjusted from.
    this.selectTab('new');
    // After the render, so the heading already carries the description of the notice.
    afterNextRender(() => this.requestHeading()?.nativeElement.focus(), {
      injector: this.injector,
    });
  }

  /**
   * Back to the top of the page, where the status of the new request is: the header comes into
   * view and the focus goes to the status heading, so a screen reader starts there too.
   */
  private showFollowed(): void {
    this.showFromTop(() => this.followedHeading());
  }

  /**
   * Brings the top of the page into view and moves the focus to what has to be read first.
   * @param target the element that takes the focus, read after the render
   */
  private showFromTop(target: () => ElementRef<HTMLElement> | undefined): void {
    afterNextRender(
      () => {
        this.pageHeader()?.nativeElement.scrollIntoView({ block: 'start' });
        target()?.nativeElement.focus({ preventScroll: true });
      },
      { injector: this.injector },
    );
  }

  /**
   * Takes the professor to the request just sent, in «Tus pedidos», and lights its card up. The
   * form stays behind: it was the button that was one click away, inviting to send the same
   * request again while the first one was still being written.
   * @param requestId the request the service just created
   */
  private showCreated(requestId: string): void {
    clearTimeout(this.justCreatedTimer);
    this.justCreatedId.set(requestId);
    this.selectTab('history');
    this.justCreatedTimer = setTimeout(() => this.justCreatedId.set(undefined), JUST_CREATED_MS);
  }

  /**
   * Asks for the generation (E1) and follows the request it creates. A failure is
   * shown where the professor acted: next to the form, or next to the retry button.
   */
  private dispatch(
    cohortId: string,
    payload: GenerationRequestPayload,
    key: string,
    origin: 'submit' | 'retry',
  ): void {
    this.submitting.set(true);
    this.submitError.set(null);
    this.retryError.set(null);
    // Each flow only drops its own key: the other one may belong to a send whose answer was lost.
    const forget = (): void => {
      if (origin === 'retry') {
        this.retryAttempt = null;
      } else {
        this.submission = null;
      }
    };
    this.generator.createRequest(cohortId, payload, key).subscribe({
      next: request => {
        this.submitting.set(false);
        forget();
        this.attempted.set(false);
        this.adjustment.set(null);
        this.follow(request);
        // E1 already answers the new request: its status shows (and takes the focus) right away,
        // instead of waiting for the first check of the followed request.
        this.followedRequest.set(request);
        this.requests.reload();
        if (origin === 'submit') {
          this.showCreated(request.id);
        }
        this.showFollowed();
      },
      error: (error: unknown) => {
        this.submitting.set(false);
        const status = httpFailureOf(error)?.status;
        if (origin === 'retry') {
          // The service checks a retry like any request: 400 means it cannot be repeated as it is.
          // Only the message is kept: the violations may quote the professor's instructions.
          this.retryError.set(
            status === 400
              ? { message: this.t('theoretical.generator.errors.retryRejected'), rejected: true }
              : { message: describeGeneratorError(error, this.t).message, rejected: false },
          );
        } else {
          this.submitError.set(describeGeneratorError(error, this.t));
        }
        // HU120: an error takes the professor back to the top of the page, to the message.
        if (origin === 'retry') {
          this.showFollowed();
        } else {
          this.showFromTop(() => this.submitErrorBox());
        }
        // 422 idempotency_key_reused: the key went with another body, so the next try needs a new one.
        // A rejected retry (400) created nothing and sends the same body, so it also starts over.
        if (status === 422 || (origin === 'retry' && status === 400)) {
          forget();
        }
      },
    });
  }
}
