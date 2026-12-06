import { DOCUMENT, NgTemplateOutlet } from '@angular/common';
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
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import { Observable, Subscription, concat, last, map, switchMap, tap } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericDrawer,
  GenericEmptyState,
  GenericInput,
  GenericModal,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { valueOr } from '../../../../core/http/safe-resource';
import {
  errorCode,
  errorDetail,
  errorStatus,
  userErrorMessage,
} from '../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ApiError } from '../../../../core/models/problem-details.model';
import { pollEvery } from '../../../../core/utils/poll-every';
import { ExportService } from '../../../../core/services/export.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { cohortIdSignal } from '../../data-access/cohort-route';
import { cohortDisplayName } from '../../data-access/cohort-settings.models';
import { NotebookService } from '../../data-access/notebook.service';
import { CourseContentService } from '../../data-access/course-content.service';
import { SectionsService } from '../../data-access/sections.service';
import { findMaterialSection, materialSectionOrder } from '../../data-access/notebook-material';
import {
  NotebookAddFailure,
  NotebookPdfFailure,
  NotebookPending,
  NotebookState,
  notebookPdfFailure,
  notebookPdfFailureMax,
  notebookPlanFailure,
} from '../../ui/course-notebook/notebook.state';
import {
  NOTEBOOK_CONVERSATION_TITLE_MAX,
  NotebookConversation,
  NotebookLabel,
  NotebookNote,
  NotebookNoteRequest,
  NotebookKeyReason,
  NotebookPdfRequest,
  NotebookProfile,
  NotebookSource,
  SummaryPlan,
  SummaryPlanInput,
  safeExternalUrl,
  isProcessing,
} from '../../data-access/notebook.models';
import { AgentChatMessage } from '../../data-access/agent-chat.models';
import { policyMessageKey } from '../../ui/course-agent-chat/course-agent-chat.state';
import {
  NotebookFailureDetail,
  isTurnInProgress,
  notebookAddFailure,
  notebookAddFailureMb,
  notebookFailure,
  notebookFailureDetail,
} from '../../ui/course-notebook/notebook.state';
import {
  isAhead,
  notebookCounter,
  notebookCredits,
  notebookKeyChoice,
  notebookKeyNotice,
  notebookLane,
  notebookStudentDailyLimit,
  resetMoment,
} from '../../data-access/notebook-usage';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';
import { elementFitHeight } from '../../../../core/ui/window-fit/window-fit';
import {
  NotebookAddSourceModalComponent,
  NotebookNewFile,
  NotebookNewLink,
} from '../../ui/course-notebook/notebook-add-source-modal/notebook-add-source-modal.component';
import {
  NO_CONVERSATION,
  NotebookChatComponent,
} from '../../ui/course-notebook/notebook-chat/notebook-chat.component';
import {
  NotebookHistoryComponent,
  NotebookHistoryRequest,
} from '../../ui/course-notebook/notebook-history/notebook-history.component';
import { NotebookNoteModalComponent } from '../../ui/course-notebook/notebook-note-modal/notebook-note-modal.component';
import {
  NotebookSettingsChanges,
  NotebookSettingsDrawerComponent,
  NotebookSettingsTab,
} from '../../ui/course-notebook/notebook-settings-drawer/notebook-settings-drawer.component';
import { NOTEBOOK_KEY_CHOICE_ENABLED } from '../../data-access/notebook-key-choice.flag';
import {
  forgetNotebookSelection,
  loadNotebookSelection,
  saveNotebookSelection,
} from '../../ui/course-notebook/notebook-selection';
import {
  NotebookSourceEdit,
  NotebookSourceEditModalComponent,
} from '../../ui/course-notebook/notebook-source-edit-modal/notebook-source-edit-modal.component';
import { NotebookSourceViewerModalComponent } from '../../ui/course-notebook/notebook-source-viewer-modal/notebook-source-viewer-modal.component';
import { NotebookSourceViewer } from '../../data-access/notebook-source-viewer';
import {
  NotebookLabelRename,
  NotebookLabelsModalComponent,
} from '../../ui/course-notebook/notebook-labels-modal/notebook-labels-modal.component';
import {
  NotebookSourceRequest,
  NotebookSourcesPanelComponent,
  NotebookSourcesTab,
} from '../../ui/course-notebook/notebook-sources-panel/notebook-sources-panel.component';
import { NotebookPdfModalComponent } from '../../ui/course-notebook/notebook-pdf-modal/notebook-pdf-modal.component';

/** How often the list is read again while a source is being processed. */
export const NOTEBOOK_POLL_MS = 3_000;

/** How long a question waits before it is sent, so one sent by mistake can be undone. */
export const NOTEBOOK_UNDO_MS = 5_000;

/** After this long the list stops being read on its own: a source stuck that long needs a retry. */
export const NOTEBOOK_POLL_LIMIT_MS = 10 * 60_000;

/** Screens up to this wide see the sources in a drawer instead of beside the chat. */
const NARROW_QUERY = '(width <= 820px)';

/** The idempotency key of an add, tied to what it was made for. */
interface AddAttempt {
  readonly key: string;
  /** What was sent: another file or link is another add and needs another key. */
  readonly payload: string;
}

/** How long the page waits for a question already being answered before offering to retry. */
export const NOTEBOOK_TURN_WAIT_MS = 2 * 60_000;

/**
 * Until when nothing can be sent after a 429: the reset the backend sends, or else `Retry-After`
 * counted from now; `null` when it says neither, and the counter of `GET /` decides alone.
 */
export function blockedInstant(detail: NotebookFailureDetail, now: Date): string | null {
  if (detail.resetsAt) return detail.resetsAt;
  const wait = detail.retryAfterSeconds;
  return wait ? new Date(now.getTime() + wait * 1000).toISOString() : null;
}

/** The calls "Guardar" of the settings makes, and the conversation they apply to. */
export interface NotebookSettingsTarget {
  readonly api: Pick<NotebookService, 'setKeyChoice' | 'saveProfile' | 'resetProfile'> &
    Partial<Pick<NotebookService, 'setKeyModel'>>;
  readonly cohortId: string;
  /** The conversation on screen; none for the default one. */
  readonly conversationId?: string;
}

/** What the page does as each part of "Guardar" succeeds. */
export interface NotebookSettingsEffects {
  /** The key was chosen: the notebook is read again. */
  readonly keySaved: () => void;
  readonly profileSaved: (profile: NotebookProfile) => void;
  /** The model of the own key was picked: the models and the notebook are read again. */
  readonly modelSaved?: () => void;
}

/**
 * The requests of "Guardar", in order: the key first, so a key that cannot be chosen (422) saves
 * nothing else; then the model of the own key, when the API can pick it; then the profile, or
 * what "Restablecer de cero" drops: the profile of the conversation, so it inherits the default
 * again, and the default too when asked. A conversation
 * that inherits the default has no profile of its own to drop. Run them one after another.
 */
export function notebookSettingsSteps(
  target: NotebookSettingsTarget,
  changes: NotebookSettingsChanges,
  effects: NotebookSettingsEffects,
): Observable<unknown>[] {
  const { api, cohortId, conversationId } = target;
  const steps: Observable<unknown>[] = [];
  if (changes.key) {
    steps.push(api.setKeyChoice(cohortId, changes.key).pipe(tap(() => effects.keySaved())));
  }
  if (changes.model && api.setKeyModel) {
    steps.push(
      api.setKeyModel(cohortId, changes.model.deploymentId).pipe(tap(() => effects.modelSaved?.())),
    );
  }
  if (changes.profile) {
    steps.push(
      api
        .saveProfile(cohortId, changes.profile, conversationId)
        .pipe(tap(profile => effects.profileSaved(profile))),
    );
  } else if (changes.restore) {
    if (conversationId && changes.restore.ownProfile) {
      steps.push(api.resetProfile(cohortId, conversationId));
    }
    if (changes.restore.everywhere || !conversationId) steps.push(api.resetProfile(cohortId));
  }
  return steps;
}

const KEY_REJECTIONS: readonly NotebookKeyReason[] = [
  'SWITCH_OFF',
  'NO_KEY',
  'NO_COURSE_MODEL',
  'PROVIDER_MISMATCH',
  'KEY_FAILING',
];

/**
 * Why `PUT .../key` refused the own key: the 422 names `source` with the reason in its params.
 * @param error what the request failed with
 * @returns the reason, or null for any other failure
 */
export function keyRejection(error: unknown): NotebookKeyReason | null {
  if (!(error instanceof ApiError)) return null;
  const reason = error.errors.find(item => item.field === 'source')?.params['reason'];
  return KEY_REJECTIONS.find(known => known === reason) ?? null;
}

const MODEL_FIELDS: readonly string[] = ['deployment_id', 'deploymentId'];

/** Why `PUT .../key/model` refused the model: it is no longer one the own key can use. */
export type NotebookModelRejection = 'MODEL_NOT_AVAILABLE';

/**
 * Why `PUT .../key/model` refused the model: the 422 names `deployment_id` (or its Java name,
 * `deploymentId`) with the reason.
 * @param error what the request failed with
 * @returns the reason, or null for any other failure
 */
export function modelRejection(error: unknown): NotebookModelRejection | null {
  if (!(error instanceof ApiError)) return null;
  const rejected = error.errors.some(
    item => MODEL_FIELDS.includes(item.field) && item.params['reason'] === 'MODEL_NOT_AVAILABLE',
  );
  return rejected ? 'MODEL_NOT_AVAILABLE' : null;
}

/**
 * The providers a key of which works in the course: the course model ones first, then the ones
 * of the models the teacher pinned for own keys, each once and in that order.
 */
export function notebookKeyProviders(
  courseProviders: readonly string[],
  pinnedProviders: readonly string[],
): string[] {
  return [...new Set([...courseProviders, ...pinnedProviders])];
}

/** Identifies what an add sends, so only the same file or link reuses a key. */
export function addPayload(request: NotebookNewFile | NotebookNewLink): string {
  if ('file' in request) {
    const { name, size, lastModified } = request.file;
    return `file:${name}:${size}:${lastModified}`;
  }
  return `link:${request.url.trim()}`;
}

/** The file name of a downloaded PDF: its source name, with `.pdf` once. */
export function pdfFileName(name: string): string {
  const base = name.trim() || 'resumen';
  return /\.pdf$/i.test(base) ? base : `${base}.pdf`;
}

/**
 * The `Idempotency-Key` of a PDF request: a kept key only repeats the same try (after a network
 * or server failure); another summary, name or layout is a new request with a new key.
 */
export function pdfKeyFor(
  kept: string | null,
  keptBody: string | null,
  body: string,
  newKey: () => string,
): string {
  return kept !== null && keptBody === body ? kept : newKey();
}

/** What a retouch changes of the plan on screen, to show it before the server answers. */
function retouched(input: SummaryPlanInput): Partial<SummaryPlan> {
  const sections = input.sections.filter(
    (section): section is SummaryPlan['sections'][number] => 'uncovered' in section,
  );
  return {
    title: input.title,
    ...(input.level ? { level: input.level } : {}),
    ...(input.emphasis ? { emphasis: input.emphasis } : {}),
    ...(input.exclude ? { exclude: input.exclude } : {}),
    ...(sections.length === input.sections.length ? { sections } : {}),
  };
}

/**
 * "Mi cuaderno": the chat of the course agent, answering only from the sources the student
 * chooses, among the course material and their own. Container: owns the HTTP resources, the
 * state and the actions; everything it shows is composed from `ui/course-notebook`.
 */
@Component({
  selector: 'app-course-notebook-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    OverlayFocusDirective,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericDrawer,
    GenericEmptyState,
    GenericInput,
    GenericModal,
    NgTemplateOutlet,
    NotebookAddSourceModalComponent,
    NotebookChatComponent,
    NotebookHistoryComponent,
    NotebookNoteModalComponent,
    NotebookPdfModalComponent,
    NotebookSettingsDrawerComponent,
    NotebookLabelsModalComponent,
    NotebookSourceEditModalComponent,
    NotebookSourceViewerModalComponent,
    NotebookSourcesPanelComponent,
    TPipe,
  ],
  providers: [NotebookSourceViewer],
  templateUrl: './course-notebook-page.component.html',
  styleUrl: './course-notebook-page.component.css',
  // The notebook fits the window under the course header: the page itself never scrolls.
  host: { 'data-fit-viewport': '' },
})
export class CourseNotebookPageComponent {
  /**
   * The notebook frame and the height that ends it at the window's edge (null until measured).
   * Measured again whenever the page changes height: the course header loading, a callout above.
   */
  private readonly frame = viewChild<ElementRef<HTMLElement>>('frame');
  private readonly pageResized = signal(0);
  protected readonly frameHeight = elementFitHeight(() => {
    this.pageResized();
    return this.frame();
  });

  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly service = inject(NotebookService);
  private readonly sections = inject(SectionsService);
  private readonly contents = inject(CourseContentService);
  private readonly facade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);
  private readonly document = inject(DOCUMENT);
  private readonly exporter = inject(ExportService);

  /**
   * The course comes from the route: this page sits in a child of `:cohortId`. It is a signal
   * because the router reuses the page when only the course changes.
   */
  private readonly routeCohortId = cohortIdSignal(this.route);
  readonly cohortId = computed(() => this.routeCohortId() ?? '');

  protected readonly state = new NotebookState();

  protected readonly courseName = computed(() => {
    const cohort = this.facade.cohort();
    return cohort?.id === this.cohortId() ? cohortDisplayName(cohort) : '';
  });
  protected readonly creditsLink = computed(() => ['/courses', this.cohortId(), 'my-ai-credits']);
  /** The student's own keys, in their profile, under the organization of the page. */
  protected readonly keysLink = computed(() =>
    scopeOrganizationPath(organizationPathPrefix(this.router.url), '/profile/assistant-key'),
  );

  // Reads: the first answer of each one fills the state; later ones (polling) refresh it.
  private readonly requestCohortId = (): string | undefined => this.cohortId() || undefined;
  protected readonly info = this.service.info(this.requestCohortId);
  /** Models the own key can answer with; a backend without them fails quietly and none show. */
  protected readonly keyModels = this.service.keyModels(this.requestCohortId);
  protected readonly sourcesRef = this.service.sources(this.requestCohortId);
  protected readonly conversationId = signal(NO_CONVERSATION);
  protected readonly history = this.service.history(
    this.requestCohortId,
    () => this.conversationId() || undefined,
  );
  protected readonly conversationsRef = this.service.conversations(this.requestCohortId);
  /** The tutor profile in force in the conversation on screen. */
  protected readonly profileRef = this.service.profile(
    this.requestCohortId,
    () => this.conversationId() || undefined,
  );

  // "Configuración": the assistant (tutor profile) and the key it answers with.
  protected readonly settingsOpen = signal(false);
  protected readonly settingsBusy = signal(false);
  protected readonly settingsError = signal<string | null>(null);
  /** The tab "Configuración" opens on: the key, when the chat offers the course key. */
  protected readonly settingsTab = signal<NotebookSettingsTab>('assistant');
  /** Choosing the key needs the backend that saves it (PUT .../key); the flag switches it. */
  protected readonly keyChoiceEnabled = inject(NOTEBOOK_KEY_CHOICE_ENABLED);

  // Clearing the chat and saving summaries.
  protected readonly clearOpen = signal(false);
  protected readonly savedSummaries = signal<ReadonlySet<string>>(new Set());

  protected readonly conversations = computed<readonly NotebookConversation[]>(() =>
    this.conversationsRef.hasValue() ? (this.conversationsRef.value() ?? []) : [],
  );

  /** The course has no notebook for the student: no AI, the agent or the notebook is off. */
  protected readonly unavailable = computed(
    () =>
      (this.info.hasValue() && this.info.value()?.available === false) ||
      errorStatus(this.info.error()) === 409 ||
      errorStatus(this.history.error()) === 409,
  );
  /** Any read failed for a reason other than "not available": the page offers to read again. */
  protected readonly loadFailed = computed(
    () =>
      !this.unavailable() &&
      (this.info.error() !== undefined ||
        this.sourcesRef.error() !== undefined ||
        this.history.error() !== undefined),
  );
  protected readonly firstLoad = computed(
    () => !this.sourcesRef.hasValue() && this.sourcesRef.isLoading(),
  );

  // Own sources: what is being added, edited or deleted, and what each try answered.
  protected readonly addOpen = signal(false);
  protected readonly adding = signal(false);
  protected readonly addFailure = signal<NotebookAddFailure | null>(null);
  /** The biggest file the backend said it takes on a 413, in MB. */
  protected readonly addFailureMb = signal<number | null>(null);
  /** Links and notes have a limit of their own (4.107.0), apart from the files. */
  private readonly splitLimits = (): boolean => this.state.limits().maxLinksAndNotes !== undefined;
  protected readonly editing = signal<NotebookSource | null>(null);
  protected readonly editOpen = signal(false);
  protected readonly editBusy = signal(false);
  protected readonly editFailed = signal(false);
  protected readonly deleting = signal<NotebookSource | null>(null);
  protected readonly deleteOpen = signal(false);
  protected readonly sourceActionFailed = signal(false);
  /** "Ver material" is looking the section up: the page says so, and a second click waits. */
  protected readonly materialBusy = signal(false);
  /** The section found for each content of the course on screen, so it is looked up once. */
  private readonly materialSections = new Map<string, string>();

  /** "Ver material" and "Ver": the source in a modal, read for it; a new one cancels the last. */
  protected readonly viewer = inject(NotebookSourceViewer);

  // Notes: written in the notebook, read like any other own source.
  protected readonly noteOpen = signal(false);
  /** The note being edited, once read; `null` while writing a new one or reading it. */
  protected readonly noteEditing = signal<NotebookNote | null>(null);
  protected readonly noteLoading = signal(false);
  protected readonly noteBusy = signal(false);
  protected readonly noteFailure = signal<NotebookAddFailure | null>(null);
  /** Id of the note being edited; `null` writes a new one. */
  private noteSourceId: string | null = null;

  // Conversations (F5): the history drawer, renaming and deleting.
  protected readonly conversationBusy = signal(false);
  protected readonly conversationFailed = signal(false);
  protected readonly historyOpen = signal(false);
  protected readonly deletingConversation = signal(false);
  protected readonly conversationToDelete = signal<NotebookConversation | null>(null);
  protected readonly renameOpen = signal(false);
  protected readonly renaming = signal<NotebookConversation | null>(null);
  protected readonly renameTitle = signal('');
  protected readonly renameBusy = signal(false);
  protected readonly renameFailed = signal(false);
  /** The last pin or unpin did not go through; the history says so. */
  protected readonly pinFailed = signal(false);
  /** A pin or unpin is on its way: the history menus wait. */
  protected readonly pinBusy = signal(false);
  protected readonly titleMax = NOTEBOOK_CONVERSATION_TITLE_MAX;

  // The summary and its PDF (SDD 22): the plan in the panel, "Crear PDF" and the download.
  protected readonly sourcesTab = signal<NotebookSourcesTab>('course');
  protected readonly planSaving = signal(false);
  protected readonly planError = signal<string | null>(null);
  protected readonly pdfOpen = signal(false);
  protected readonly pdfBusy = signal(false);
  protected readonly pdfFailure = signal<NotebookPdfFailure | null>(null);
  protected readonly pdfFailureMax = signal<number | null>(null);
  /** `/pdf` was typed with no summary in the conversation: the chat says to ask for one first. */
  protected readonly pdfNeedsSummary = signal(false);
  /** The key of the PDF being asked for: a retry of the same try reuses it (D11). */
  private pdfKey: string | null = null;
  /** The summary and request `pdfKey` was sent with. */
  private pdfKeyBody: string | null = null;
  /** The summary the panel shows: the latest of the conversation (D4). */
  protected readonly summaryMessage = this.state.latestSummaryMessage;
  /** The conversation has a summary: the panel widens to show it and its plan (R3). */
  protected readonly summarizing = computed(() => this.summaryMessage() !== null);
  protected readonly pdfFailureKey = computed(() => {
    const failure = this.pdfFailure();
    return failure ? `courses.notebook.pdfModal.errors.${failure}` : null;
  });
  protected readonly interactionsLeft = computed(() => {
    const counter = this.counter();
    return counter.kind === 'interactions' ? counter.remaining : null;
  });
  protected readonly interactionsTotal = computed(() => {
    const counter = this.counter();
    return counter.kind === 'interactions' ? counter.limit : null;
  });

  // Narrow screens: the sources open as a drawer.
  protected readonly narrow = signal(false);
  protected readonly drawerOpen = signal(false);

  /** Bumped when a source starts being read again, so a poll that gave up starts over. */
  private readonly pollRound = signal(0);

  private addAttempt: AddAttempt | null = null;
  private inFlight: Subscription | null = null;
  /** The question waiting its few seconds to be undone, before it is sent. */
  private queueTimer: ReturnType<typeof setTimeout> | null = null;

  protected readonly currentConversation = computed(
    () => this.conversations().find(item => item.id === this.conversationId()) ?? null,
  );

  /** The tutor profile, or undefined while it has none (loading or failed). */
  protected readonly profile = computed(() => valueOr(this.profileRef, undefined));

  /** The failure the chat tells; `forbidden` reads as "not available", as there is nothing to retry. */
  protected readonly chatFailure = computed(() => {
    const failure = this.state.failure();
    return failure === 'forbidden' ? 'unavailable' : failure;
  });
  /** Biggest own file the course allows, in MB, for the sources panel. */
  protected readonly maxFileMb = computed(() =>
    Math.round(this.state.limits().maxFileBytes / (1024 * 1024)),
  );
  /** What the last failed question carried: when it starts over, which key failed and why. */
  protected readonly failureDetail = signal<NotebookFailureDetail | null>(null);
  /** When the page started waiting for a question already being answered (409). */
  private readonly turnWaitStarted = signal(0);
  /** When the interactions ran out until a known time, the timer that lets the student ask again. */
  private unblockTimer: ReturnType<typeof setTimeout> | null = null;

  // The header: interactions left, credits and the student's own key.
  private readonly infoValue = computed(() =>
    this.info.hasValue() ? (this.info.value() ?? undefined) : undefined,
  );
  protected readonly counter = computed(() =>
    notebookCounter(this.infoValue(), this.state.remaining()),
  );
  protected readonly credits = computed(() => notebookCredits(this.infoValue()));
  /** Whose limit counts now: the course interactions, or the daily cap of the own key. */
  protected readonly lane = computed(() => notebookLane(this.infoValue()));
  protected readonly keyNotice = computed(() => notebookKeyNotice(this.infoValue()?.key));
  /** The key the student chose, as the settings show it. */
  protected readonly keySource = computed(() => notebookKeyChoice(this.infoValue()?.key));
  protected readonly hasOwnKey = computed(() => this.infoValue()?.key?.hasKey ?? false);
  protected readonly keyReason = computed(() => this.infoValue()?.key?.reason ?? null);
  /** Interactions a day with the own key, for "Mi key" in the settings. */
  protected readonly ownDailyLimit = computed(() => notebookStudentDailyLimit(this.infoValue()));
  /** "Interacciones 34/40 · créditos 12.50": what the course key gives, for the settings. */
  protected readonly courseKeySummary = computed(() => {
    const counter = this.counter();
    const parts: string[] = [];
    if (counter.kind === 'interactions' && counter.lane === 'COURSE') {
      parts.push(
        this.i18n.t('courses.notebook.usage.interactions', {
          remaining: counter.remaining,
          limit: counter.limit,
        }),
      );
    }
    const credits = this.credits();
    if (credits !== null) {
      parts.push(this.i18n.t('courses.notebook.settings.key.courseCredits', { amount: credits }));
    }
    return parts.join(' · ');
  });
  private readonly keyModelsValue = computed(() =>
    this.keyModels.hasValue() ? (this.keyModels.value() ?? undefined) : undefined,
  );
  protected readonly keyModelList = computed(() => this.keyModelsValue()?.models ?? []);
  /**
   * The student's choice for the own key, never the model that answers: a backend that does not
   * send it yet leaves "Predeterminado".
   */
  protected readonly chosenKeyModel = computed(
    () => this.keyModelsValue()?.chosenDeploymentId ?? null,
  );
  protected readonly courseProviders = computed(() =>
    notebookKeyProviders(
      this.infoValue()?.key?.courseProviders ?? [],
      this.keyModelsValue()?.pinnedProviders ?? [],
    ).join(', '),
  );
  /**
   * "mañana 00:00", "lunes 00:00" or "1 de diciembre": when the interactions start over, only as
   * the backend says it (`usage.resets_at`). Without it the header says nothing about it.
   */
  /** The minute now, so "hoy" and "mañana" turn over at midnight with the page open. */
  private readonly clock = signal(new Date());
  protected readonly resetsLabel = computed(() => {
    const counter = this.counter();
    return counter.kind === 'interactions' ? this.resetText(counter.resetsAt) : '';
  });
  /** When the interactions run out until a known time, the chat says until when. */
  protected readonly blockedLabel = computed(() => this.resetText(this.state.blockedUntil()));

  private resetText(resetsAt: string | null): string {
    const moment = resetMoment(resetsAt, this.clock(), this.i18n.locale());
    return moment
      ? this.i18n.t(`courses.notebook.usage.reset.${moment.when}`, {
          day: moment.day,
          time: moment.time,
        })
      : '';
  }

  constructor() {
    this.watchPageHeight();
    this.watchNarrowScreens();
    this.resetOnCourseChange();
    this.openMostRecent();
    this.keepSelectionPerConversation();
    const ticking = setInterval(() => this.clock.set(new Date()), 60_000);
    this.destroyRef.onDestroy(() => {
      clearInterval(ticking);
      this.clearQueue();
      this.clearUnblock();
    });

    effect(() => {
      if (this.info.hasValue()) {
        const info = this.info.value();
        if (info) untracked(() => this.state.loadInfo(info));
      }
    });
    effect(() => {
      if (!this.sourcesRef.hasValue()) return;
      const sources = this.sourcesRef.value();
      if (sources) untracked(() => this.state.loadSources(sources.items, sources.labels));
    });
    effect(() => {
      if (!this.history.hasValue()) return;
      const chat = this.history.value();
      if (chat) untracked(() => this.state.load(chat));
    });

    // A question already being answered (409): the history is read again until it has the
    // answer. Past the wait it becomes a failure whose retry replays the stored turn by its key.
    effect(onCleanup => {
      const started = this.turnWaitStarted();
      if (!this.state.awaitingTurn()) return;
      const stop = pollEvery(
        () => {
          if (Date.now() - started > NOTEBOOK_TURN_WAIT_MS) {
            stop();
            this.state.fail('failed');
          } else {
            this.history.reload();
          }
        },
        {
          intervalMs: NOTEBOOK_POLL_MS,
          isBusy: () => this.history.isLoading(),
          injector: this.injector,
        },
      );
      onCleanup(stop);
    });

    // While a source is being read the list is asked for again; it stops by itself, and starts
    // over when a source is added or retried.
    effect(onCleanup => {
      this.pollRound();
      if (!this.state.polling()) return;
      const started = Date.now();
      const stop = pollEvery(
        () => {
          if (Date.now() - started > NOTEBOOK_POLL_LIMIT_MS) stop();
          else this.sourcesRef.reload();
        },
        {
          intervalMs: NOTEBOOK_POLL_MS,
          isBusy: () => this.sourcesRef.isLoading(),
          injector: this.injector,
        },
      );
      onCleanup(stop);
    });
  }

  /** Another course in the same page: nothing of the previous one carries over. */
  private resetOnCourseChange(): void {
    let previous: string | null = null;
    effect(() => {
      const id = this.cohortId();
      untracked(() => {
        if (previous !== null && previous !== id) {
          this.inFlight?.unsubscribe();
          this.inFlight = null;
          this.clearQueue();
          this.clearUnblock();
          this.failureDetail.set(null);
          this.addAttempt = null;
          this.materialSections.clear();
          this.state.reset();
          this.conversationId.set(NO_CONVERSATION);
          this.addOpen.set(false);
          this.editOpen.set(false);
          this.deleteOpen.set(false);
          this.deletingConversation.set(false);
          this.historyOpen.set(false);
          this.settingsOpen.set(false);
          this.renameOpen.set(false);
          this.noteOpen.set(false);
          this.viewer.close();
          this.drawerOpen.set(false);
          this.sourceActionFailed.set(false);
          this.conversationFailed.set(false);
          this.pdfOpen.set(false);
          this.pdfNeedsSummary.set(false);
          this.planError.set(null);
          this.sourcesTab.set('course');
        }
        previous = id;
      });
    });
  }

  /** A fit that changes nothing leaves the page as tall as it was, so this never loops. */
  private watchPageHeight(): void {
    afterNextRender(() => {
      if (typeof ResizeObserver === 'undefined') return;
      const observer = new ResizeObserver(() => this.pageResized.update(n => n + 1));
      observer.observe(this.document.body);
      this.destroyRef.onDestroy(() => observer.disconnect());
    });
  }

  private watchNarrowScreens(): void {
    const query = this.document.defaultView?.matchMedia?.(NARROW_QUERY);
    if (!query) return;
    this.narrow.set(query.matches);
    const listener = (event: MediaQueryListEvent): void => {
      this.narrow.set(event.matches);
      if (!event.matches) this.drawerOpen.set(false);
    };
    query.addEventListener('change', listener);
    this.destroyRef.onDestroy(() => query.removeEventListener('change', listener));
  }

  protected reloadAll(): void {
    this.info.reload();
    this.sourcesRef.reload();
    this.history.reload();
  }

  /** Reads the list again and lets the poll start over, as a source is being read again. */
  private refreshProcessing(): void {
    this.pollRound.update(round => round + 1);
    this.sourcesRef.reload();
  }

  // ---- Choosing sources -------------------------------------------------------------------

  protected onSourceChange(change: { id: string; selected: boolean }): void {
    this.state.setSource(change.id, change.selected);
    this.rememberSelection();
  }

  protected onAllChange(selected: boolean): void {
    this.state.setAllSources(selected);
    this.rememberSelection();
  }

  protected onUnitChange(change: { unit: string | null; selected: boolean }): void {
    this.state.setUnit(change.unit, change.selected);
    this.rememberSelection();
  }

  protected onSourceRequest({ source, action }: NotebookSourceRequest): void {
    this.sourceActionFailed.set(false);
    if (action === 'view') {
      this.viewMaterial(source);
    } else if (action === 'edit') {
      this.editFailed.set(false);
      this.editing.set(source);
      this.editOpen.set(true);
    } else if (action === 'note') {
      this.editNote(source);
    } else if (action === 'delete') {
      this.deleting.set(source);
      this.deleteOpen.set(true);
    } else if (action === 'download') {
      this.downloadPdf(source);
    } else {
      this.service
        .retry(this.cohortId(), source.id)
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          next: () => this.refreshProcessing(),
          error: () => this.sourceActionFailed.set(true),
        });
    }
  }

  /**
   * Shows the real material of a course source in the modal, read as the viewer of Cursos reads it
   * (Cursos checks that the student can read it and hands a short-lived link). A file of a unit is
   * only found in its section's list (a student cannot list every section at once), so the section
   * is looked up first, as the course page links it.
   */
  private viewMaterial(source: NotebookSource): void {
    if (source.origin === 'own') {
      this.viewOwn(source);
      return;
    }
    const contentId = source.contentId;
    if (!contentId || this.materialBusy()) return;
    const known = this.materialSections.get(contentId);
    if (known) {
      this.showMaterial(source, known);
      return;
    }
    const cohortId = this.cohortId();
    const read = (sectionId: string): Observable<readonly { readonly id: string }[]> =>
      this.contents
        .readContentsBySection(cohortId, [sectionId])
        .pipe(map(bySection => bySection[sectionId] ?? []));
    this.materialBusy.set(true);
    this.sections
      .getAllActiveSections(cohortId)
      .pipe(
        switchMap(sections =>
          findMaterialSection(materialSectionOrder(sections, source.unit), read, contentId),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: sectionId => {
          this.materialBusy.set(false);
          if (sectionId && cohortId === this.cohortId()) {
            this.materialSections.set(contentId, sectionId);
          }
          this.showMaterial(source, sectionId);
        },
        // Without the section the viewer would not find a file of a unit: say it here instead.
        error: () => {
          this.materialBusy.set(false);
          this.sourceActionFailed.set(true);
        },
      });
  }

  private showMaterial(source: NotebookSource, sectionId: string | null): void {
    if (!source.contentId) return;
    this.drawerOpen.set(false);
    this.viewer.showCourse(this.cohortId(), source.contentId, sectionId, source.name);
  }

  /**
   * An own file shows its original PDF or the text read from it; an own link or video shows the
   * text read (or its player) and its original address. A note opens in its own editor.
   */
  private viewOwn(source: NotebookSource): void {
    if (!safeExternalUrl(source.url) && source.kind !== 'file' && source.kind !== 'pdf') return;
    this.drawerOpen.set(false);
    this.viewer.showOwn(this.cohortId(), source);
  }

  /** The modal closed by its X, Esc, the backdrop or "Cerrar": what it kept is released. */
  protected viewerOpenChange(open: boolean): void {
    if (!open) this.viewer.close();
  }

  // ---- Adding, editing and deleting an own source ----------------------------------------

  protected openAdd(): void {
    this.addFailure.set(null);
    this.addFailureMb.set(null);
    this.addAttempt = null;
    this.addOpen.set(true);
    this.drawerOpen.set(false);
  }

  protected addFile(request: NotebookNewFile): void {
    const key = this.addKeyFor(request);
    this.startAdding(this.service.addFile(this.cohortId(), request.file, key), request);
  }

  protected addLink(request: NotebookNewLink): void {
    const key = this.addKeyFor(request);
    this.startAdding(this.service.addLink(this.cohortId(), request.url, key), request);
  }

  /** The key of the last try when it sends the same file or link again; a new one otherwise. */
  private addKeyFor(request: NotebookNewFile | NotebookNewLink): string {
    const payload = addPayload(request);
    if (this.addAttempt?.payload !== payload) {
      this.addAttempt = { key: crypto.randomUUID(), payload };
    }
    return this.addAttempt.key;
  }

  private startAdding(
    added: ReturnType<NotebookService['addFile']>,
    extras: { name: string; labelIds: readonly string[] },
  ): void {
    this.adding.set(true);
    this.addFailure.set(null);
    added.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: source => {
        this.addAttempt = null;
        const changes = {
          ...(extras.name && extras.name !== source.name ? { name: extras.name } : {}),
          ...(extras.labelIds.length > 0 ? { labelIds: extras.labelIds } : {}),
        };
        if (Object.keys(changes).length === 0) return this.finishAdding();
        // The source exists already: a failure naming or labelling it does not undo the upload.
        this.service
          .change(this.cohortId(), source.id, changes)
          .pipe(takeUntilDestroyed(this.destroyRef))
          .subscribe({
            next: () => this.finishAdding(),
            // Told on the page: the source is there, but without the name or labels asked for.
            error: () => {
              this.finishAdding();
              this.sourceActionFailed.set(true);
            },
          });
      },
      error: (error: unknown) => {
        const failure = notebookAddFailure(error, this.splitLimits());
        this.addFailureMb.set(notebookAddFailureMb(error));
        // Only a network or server failure keeps the key: the same try may then be repeated.
        if (failure !== 'failed') this.addAttempt = null;
        this.addFailure.set(failure);
        this.adding.set(false);
      },
    });
  }

  private finishAdding(): void {
    this.adding.set(false);
    this.addOpen.set(false);
    this.refreshProcessing();
  }

  protected saveEdit(edit: NotebookSourceEdit): void {
    const source = this.editing();
    if (!source) return;
    this.editBusy.set(true);
    this.editFailed.set(false);
    this.service
      .change(this.cohortId(), source.id, { name: edit.name, labelIds: edit.labelIds })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.editBusy.set(false);
          this.editOpen.set(false);
          this.sourcesRef.reload();
        },
        error: () => {
          this.editBusy.set(false);
          this.editFailed.set(true);
        },
      });
  }

  // ---- Labels: create, rename and delete from "Etiquetas" ----------------------------------

  protected readonly labelsOpen = signal(false);
  protected readonly labelsBusy = signal(false);
  protected readonly labelsFailed = signal(false);

  protected openLabels(): void {
    this.labelsFailed.set(false);
    this.labelsOpen.set(true);
  }

  /** Runs one change on the labels and reads them again with the sources, which carry them. */
  protected labelAction(
    action: 'create' | 'rename' | 'remove',
    value: string | NotebookLabelRename | NotebookLabel,
  ): void {
    const cohort = this.cohortId();
    const call: Observable<unknown> =
      action === 'create'
        ? this.service.createLabel(cohort, value as string, null)
        : action === 'rename'
          ? this.service.changeLabel(cohort, (value as NotebookLabelRename).id, {
              name: (value as NotebookLabelRename).name,
            })
          : this.service.removeLabel(cohort, (value as NotebookLabel).id);
    this.labelsBusy.set(true);
    this.labelsFailed.set(false);
    call.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.labelsBusy.set(false);
        this.sourcesRef.reload();
      },
      error: () => {
        this.labelsBusy.set(false);
        this.labelsFailed.set(true);
        this.sourcesRef.reload();
      },
    });
  }

  protected createLabel(name: string): void {
    this.editFailed.set(false);
    this.service
      .createLabel(this.cohortId(), name, null)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.sourcesRef.reload(),
        error: () => this.editFailed.set(true),
      });
  }

  protected confirmDelete(): void {
    const source = this.deleting();
    if (!source) return;
    this.service
      .remove(this.cohortId(), source.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.sourcesRef.reload(),
        error: () => this.sourceActionFailed.set(true),
      });
  }

  // ---- Notes ------------------------------------------------------------------------------

  protected writeNote(): void {
    this.noteSourceId = null;
    this.noteEditing.set(null);
    this.noteLoading.set(false);
    this.noteFailure.set(null);
    this.noteOpen.set(true);
    this.drawerOpen.set(false);
  }

  /** Reads the note with its text and opens it in the editor; a failed read tells it on the list. */
  private editNote(source: NotebookSource): void {
    this.noteSourceId = source.id;
    this.noteEditing.set(null);
    this.noteFailure.set(null);
    this.noteLoading.set(true);
    this.noteOpen.set(true);
    this.drawerOpen.set(false);
    this.service
      .note(this.cohortId(), source.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: note => {
          this.noteEditing.set(note);
          this.noteLoading.set(false);
        },
        error: () => {
          this.noteLoading.set(false);
          this.noteOpen.set(false);
          this.sourceActionFailed.set(true);
        },
      });
  }

  protected saveNote(request: NotebookNoteRequest): void {
    const id = this.noteSourceId;
    const saved = id
      ? this.service.updateNote(this.cohortId(), id, request)
      : this.service.createNote(this.cohortId(), request);
    this.noteBusy.set(true);
    this.noteFailure.set(null);
    saved.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.noteBusy.set(false);
        this.noteOpen.set(false);
        this.refreshProcessing();
      },
      error: (error: unknown) => {
        this.noteBusy.set(false);
        this.noteFailure.set(notebookAddFailure(error, this.splitLimits()));
      },
    });
  }

  /**
   * Each conversation keeps its own checklist of sources in this browser. One that never had one
   * starts from the checklist on screen, and from then on it is its own.
   */
  private keepSelectionPerConversation(): void {
    effect(() => {
      const cohortId = this.cohortId();
      const conversationId = this.conversationId();
      if (!cohortId) return;
      untracked(() => {
        const saved = loadNotebookSelection(cohortId, conversationId);
        if (saved === null)
          saveNotebookSelection(cohortId, conversationId, this.state.unselected());
        else this.state.restoreSelection(saved);
      });
    });
  }

  /**
   * Every conversation is a real one and the student always has one (4.109.0): with none chosen,
   * or when the one on screen is gone, the page opens the most recent once the list is read.
   */
  private openMostRecent(): void {
    effect(() => {
      const list = this.conversations();
      const current = this.conversationId();
      if (this.conversationsRef.isLoading() || list.length === 0) return;
      if (current !== NO_CONVERSATION && list.some(item => item.id === current)) return;
      untracked(() => this.pickConversation(list[0].id));
    });
  }

  private rememberSelection(): void {
    saveNotebookSelection(this.cohortId(), this.conversationId(), this.state.unselected());
  }

  // ---- Conversations ----------------------------------------------------------------------

  protected pickConversation(id: string): void {
    if (id === this.conversationId()) return;
    this.clearQueue();
    this.inFlight?.unsubscribe();
    this.state.leaveConversation();
    this.pdfNeedsSummary.set(false);
    this.planError.set(null);
    this.conversationId.set(id);
  }

  /** Picks a conversation from the history, which closes. */
  protected pickFromHistory(id: string): void {
    this.historyOpen.set(false);
    this.pickConversation(id);
  }

  protected onHistoryRequest({ conversation, action }: NotebookHistoryRequest): void {
    if (action === 'delete') this.askDeleteConversation(conversation);
    else if (action === 'pin' || action === 'unpin') this.setPinned(conversation, action === 'pin');
    else this.openRename(conversation);
  }

  /** Pins a conversation, or takes it out of the pinned ones; the history shows it at once. */
  private setPinned(conversation: NotebookConversation, pinned: boolean): void {
    if (this.pinBusy()) return;
    this.pinBusy.set(true);
    this.pinFailed.set(false);
    const change = pinned
      ? this.service.pinConversation(this.cohortId(), conversation.id)
      : this.service.unpinConversation(this.cohortId(), conversation.id);
    change.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.pinBusy.set(false);
        this.conversationsRef.reload();
      },
      error: () => {
        this.pinBusy.set(false);
        this.pinFailed.set(true);
      },
    });
  }

  /** Opens the history without the notice of a pin that failed before. */
  protected openHistory(): void {
    this.pinFailed.set(false);
    this.historyOpen.set(true);
  }

  protected newConversation(): void {
    this.conversationBusy.set(true);
    this.conversationFailed.set(false);
    this.service
      .createConversation(this.cohortId(), this.i18n.t('courses.notebook.chat.newTitle'))
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: created => {
          this.conversationBusy.set(false);
          this.conversationsRef.reload();
          this.pickConversation(created.id);
        },
        error: () => {
          this.conversationBusy.set(false);
          this.conversationFailed.set(true);
        },
      });
  }

  /** Asks before deleting a conversation: the one on screen, or one picked in the history. */
  protected askDeleteConversation(target = this.currentConversation()): void {
    if (!target) return;
    this.conversationToDelete.set(target);
    this.deletingConversation.set(true);
  }

  protected confirmDeleteConversation(): void {
    const id = this.conversationToDelete()?.id;
    if (!id) return;
    this.conversationBusy.set(true);
    this.service
      .removeConversation(this.cohortId(), id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.conversationBusy.set(false);
          forgetNotebookSelection(this.cohortId(), id);
          // Leaves the deleted one at once (also its queue and the question on its way): even if
          // reading the list again fails, nothing is asked in a conversation that is gone. When the
          // list comes back, openMostRecent opens the next one (or the empty one the backend leaves).
          if (id === this.conversationId()) this.pickConversation(NO_CONVERSATION);
          this.conversationsRef.reload();
        },
        error: () => {
          this.conversationBusy.set(false);
          this.conversationFailed.set(true);
        },
      });
  }

  /** Opens the rename of a conversation: the one on screen, or one picked in the history. */
  protected openRename(target = this.currentConversation()): void {
    if (!target) return;
    this.renaming.set(target);
    this.renameTitle.set(target.title);
    this.renameFailed.set(false);
    this.renameOpen.set(true);
  }

  protected saveRename(): void {
    const target = this.renaming();
    const title = this.renameTitle().trim();
    if (!target || !title) return;
    this.renameBusy.set(true);
    this.renameFailed.set(false);
    this.service
      .renameConversation(this.cohortId(), target.id, title)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.renameBusy.set(false);
          this.renameOpen.set(false);
          this.conversationsRef.reload();
        },
        error: () => {
          this.renameBusy.set(false);
          this.renameFailed.set(true);
        },
      });
  }

  // ---- Asking -----------------------------------------------------------------------------

  /**
   * Sends the draft after a few seconds in which the student can undo it: a question sent by
   * mistake then never reaches the server and costs nothing.
   */
  protected send(): void {
    const pending = this.state.begin();
    if (!pending) return;
    this.state.queued.set(true);
    this.queueTimer = setTimeout(() => {
      this.queueTimer = null;
      this.state.queued.set(false);
      this.dispatch(pending);
    }, NOTEBOOK_UNDO_MS);
  }

  /** Retries the pending question with its key, at once: it was already sent once. */
  protected retry(): void {
    const pending = this.state.begin();
    if (pending) this.dispatch(pending);
  }

  /** Takes back the question still waiting: its text stays in the box. */
  protected undoSend(): void {
    this.clearQueue();
    this.state.undo();
  }

  /**
   * The interactions ran out: nothing is sent until they start over. At that time the counter is
   * read again and the box opens. Without a time, the counter of `GET /` decides alone.
   */
  private blockUntil(resetsAt: string | null): void {
    this.clearUnblock();
    if (resetsAt === null || !isAhead(resetsAt, new Date())) return;
    this.state.blockedUntil.set(resetsAt);
    // setTimeout overflows past ~24.8 days: wait that much at most, then check again.
    const wait = Math.min(new Date(resetsAt).getTime() - Date.now(), 2_147_000_000);
    this.unblockTimer = setTimeout(() => {
      this.unblockTimer = null;
      if (isAhead(resetsAt, new Date())) {
        this.blockUntil(resetsAt);
        return;
      }
      this.state.blockedUntil.set(null);
      if (this.state.failure() === 'interactionLimit') this.state.failure.set(null);
      this.info.reload();
    }, wait);
  }

  private clearUnblock(): void {
    if (this.unblockTimer !== null) clearTimeout(this.unblockTimer);
    this.unblockTimer = null;
  }

  private clearQueue(): void {
    if (this.queueTimer !== null) clearTimeout(this.queueTimer);
    this.queueTimer = null;
    this.state.undo();
  }

  private dispatch(pending: NotebookPending): void {
    this.inFlight = this.service
      .ask(this.cohortId(), pending.text, pending.key, {
        ...(pending.documentIds ? { documentIds: pending.documentIds } : {}),
        ...(pending.ownSourceIds.length > 0 ? { ownSourceIds: pending.ownSourceIds } : {}),
        ...(this.conversationId() ? { conversationId: this.conversationId() } : {}),
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: turn => {
          this.state.succeed(turn);
          this.failureDetail.set(null);
          if (this.conversationId()) this.conversationsRef.reload();
          // The interactions, the credits and the key are read again after every question.
          this.info.reload();
        },
        error: (error: unknown) => {
          // The same question is still being answered: no error, no second send; the history
          // brings its answer.
          if (isTurnInProgress(error)) {
            this.state.awaitTurn();
            this.turnWaitStarted.set(Date.now());
            this.history.reload();
            return;
          }
          const failure = notebookFailure(error);
          const detail = notebookFailureDetail(error);
          this.failureDetail.set(detail);
          this.state.fail(failure, errorDetail(error), policyMessageKey(error));
          if (failure === 'interactionLimit') this.blockUntil(blockedInstant(detail, new Date()));
          this.info.reload();
          // A chosen source is gone or not ready: the list comes again to pick another.
          if (failure === 'noSources' || failure === 'sourcesNotReady') this.sourcesRef.reload();
          // A 409 may mean the turn was being saved: the history then brings it back.
          if (failure === 'unavailable' || errorStatus(error) === 409) this.history.reload();
        },
      });
  }

  protected readonly isProcessing = isProcessing;

  // ---- Cancelling, clearing and saving summaries -----------------------------------------

  /**
   * Cancels the question already sent: the answer is dropped and the question goes back to the
   * quota. A turn that had just finished (409) comes back with the history.
   */
  protected cancelQuestion(): void {
    const pending = this.state.cancel();
    if (!pending) return;
    this.inFlight?.unsubscribe();
    this.inFlight = null;
    this.service
      .cancelQuestion(this.cohortId(), pending.key)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.info.reload(),
        error: (error: unknown) => {
          // The cancel did not take: never claim the question was given back. A turn that already
          // finished was answered and spent, so its text leaves the box; on any other failure the
          // history and the questions left tell what really happened.
          // Only while this question is still the one on screen: a late answer never touches a
          // question the student sent or started writing after the cancel.
          const untouched = !this.state.sending() && this.state.pending() === null;
          if (untouched && this.state.failure() === 'cancelled') this.state.failure.set(null);
          if (
            untouched &&
            errorCode(error) === 'LLM_NOTEBOOK_TURN_ALREADY_COMPLETED' &&
            this.state.draft().trim() === pending.text
          ) {
            this.state.draft.set('');
          }
          this.history.reload();
          this.info.reload();
        },
      });
  }

  /** Deletes the messages of the conversation on screen, once confirmed. */
  protected confirmClearChat(): void {
    this.service
      .clearChat(this.cohortId(), this.conversationId() || undefined)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.state.leaveConversation();
          this.history.reload();
        },
        error: () => this.conversationFailed.set(true),
      });
  }

  /** Saves a summary of the agent as an own note; it shows in the sources once it is read. */
  protected saveSummary(message: AgentChatMessage): void {
    this.sourceActionFailed.set(false);
    this.service
      .saveSummaryAsNote(this.cohortId(), message.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.savedSummaries.update(ids => new Set([...ids, message.id]));
          this.sourcesRef.reload();
        },
        error: () => this.sourceActionFailed.set(true),
      });
  }

  // ---- The plan of the summary and its PDF (SDD 22) --------------------------------------

  /**
   * Saves a retouch of the plan of the latest summary, at no cost (D3). The panel shows it at
   * once; a failure puts back what was there and says why (a newer version reads the chat again).
   */
  protected savePlan(input: SummaryPlanInput): void {
    const message = this.summaryMessage();
    const previous = this.state.summaryPlan();
    if (!message || !previous || this.planSaving()) return;
    const messageId = message.id;
    this.planError.set(null);
    this.planSaving.set(true);
    this.state.activePlanOverride.set({ messageId, plan: { ...previous, ...retouched(input) } });
    this.service
      .updateSummaryPlan(this.cohortId(), messageId, {
        ...input,
        sections: input.sections.map(({ id, title, focus, depth, examples }) => ({
          id,
          title,
          focus,
          depth,
          examples,
        })),
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: plan => {
          this.planSaving.set(false);
          this.state.activePlanOverride.set({ messageId, plan });
        },
        error: (error: unknown) => {
          this.planSaving.set(false);
          this.state.activePlanOverride.set(null);
          const failure = notebookPlanFailure(error);
          this.planError.set(`courses.notebook.summary.errors.${failure}`);
          // Someone else changed it, or a newer summary exists: the chat brings what rules now.
          if (failure === 'conflict' || failure === 'notLatest') this.history.reload();
        },
      });
  }

  /** "Crear PDF" of the panel: opens the modal on the latest summary (D4). */
  protected openPdf(): void {
    if (!this.summaryMessage() || !this.state.summaryPlan()) return;
    this.pdfFailure.set(null);
    this.pdfFailureMax.set(null);
    this.pdfKey = null;
    this.pdfNeedsSummary.set(false);
    this.drawerOpen.set(false);
    this.pdfOpen.set(true);
  }

  /**
   * `/pdf` in the composer: the same as the button, never sent to the server. Without a summary
   * in the conversation the chat says to ask the tutor for one first.
   */
  protected onPdfCommand(): void {
    if (!this.summaryMessage()) {
      this.pdfNeedsSummary.set(true);
      return;
    }
    this.sourcesTab.set('summary');
    if (this.state.summaryPlan() && this.state.pdfEnabled() && this.state.selectedCount() > 0) {
      this.openPdf();
    } else if (this.narrow()) {
      // The panel says why "Crear PDF" cannot be used: on a narrow screen it is in the drawer.
      this.drawerOpen.set(true);
    }
  }

  /** Asks for the PDF; it shows in "Mías" as "Generando PDF…" and the list is read until it is ready. */
  protected requestPdf(request: NotebookPdfRequest): void {
    const message = this.summaryMessage();
    if (!message || this.pdfBusy()) return;
    const body = JSON.stringify({ messageId: message.id, request });
    this.pdfKey = pdfKeyFor(this.pdfKey, this.pdfKeyBody, body, () => crypto.randomUUID());
    this.pdfKeyBody = body;
    this.pdfBusy.set(true);
    this.pdfFailure.set(null);
    this.pdfFailureMax.set(null);
    this.service
      .requestPdf(this.cohortId(), message.id, request, this.pdfKey)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.pdfKey = null;
          this.pdfBusy.set(false);
          this.pdfOpen.set(false);
          this.sourcesTab.set('own');
          this.refreshProcessing();
          this.info.reload();
        },
        error: (error: unknown) => {
          const failure = notebookPdfFailure(error);
          // Only a network or server failure keeps the key: the same try may then be repeated.
          if (failure !== 'failed') this.pdfKey = null;
          this.pdfBusy.set(false);
          this.pdfFailure.set(failure);
          this.pdfFailureMax.set(notebookPdfFailureMax(error));
          if (failure === 'fileLimit' || failure === 'inProgress') this.sourcesRef.reload();
          this.info.reload();
        },
      });
  }

  /** Downloads a ready PDF with the session of the page (the file needs it), as `<name>.pdf`. */
  private downloadPdf(source: NotebookSource): void {
    this.service
      .downloadPdf(this.cohortId(), source.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: blob => this.exporter.saveBlob(blob, pdfFileName(source.name)),
        error: () => this.sourceActionFailed.set(true),
      });
  }

  // ---- Settings: the assistant and the key ---------------------------------------------

  protected openSettings(tab: NotebookSettingsTab = 'assistant'): void {
    this.settingsTab.set(tab);
    this.settingsError.set(null);
    this.settingsOpen.set(true);
  }

  /**
   * "Guardar": the key first (`PUT .../key`), then the model of the own key (`PUT .../key/model`),
   * then the assistant of the conversation on screen (or the default one), and closes. A key that
   * cannot be chosen saves nothing else; a step that fails after the key leaves what came before
   * saved, the drawer open and the error on it. A model no longer available reads the list again.
   */
  protected saveSettings(changes: NotebookSettingsChanges): void {
    const steps = notebookSettingsSteps(
      {
        api: this.service,
        cohortId: this.cohortId(),
        conversationId: this.conversationId() || undefined,
      },
      changes,
      {
        keySaved: () => this.keySaved(),
        modelSaved: () => this.modelSaved(),
        profileSaved: profile => this.profileRef.set(profile),
      },
    );
    if (steps.length === 0) {
      this.settingsOpen.set(false);
      return;
    }
    this.settingsBusy.set(true);
    this.settingsError.set(null);
    concat(...steps)
      .pipe(last(), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.settingsBusy.set(false);
          if (changes.restore) this.profileRef.reload();
          this.settingsOpen.set(false);
        },
        error: (error: unknown) => {
          this.settingsBusy.set(false);
          if (modelRejection(error)) {
            // The model stopped serving since the list was read: read it again, say so.
            this.keyModels.reload();
            this.settingsError.set(this.i18n.t('courses.notebook.settings.key.modelUnavailable'));
            return;
          }
          const rejected = keyRejection(error);
          // The own key stopped serving since the notebook was read: read it again, say why.
          if (rejected) this.info.reload();
          this.settingsError.set(
            rejected ? this.keyRejectionText(rejected) : userErrorMessage(error, this.i18n),
          );
        },
      });
  }

  /** Why the own key cannot be chosen, in the words "Mi key" uses for it. */
  private keyRejectionText(reason: NotebookKeyReason): string {
    const keys: Partial<Record<NotebookKeyReason, string>> = {
      SWITCH_OFF: 'courses.notebook.settings.key.ownSwitchOff',
      NO_KEY: 'courses.notebook.settings.key.ownMissing',
      NO_COURSE_MODEL: 'courses.notebook.key.noCourseModel',
      PROVIDER_MISMATCH: 'courses.notebook.key.providerMismatch',
      KEY_FAILING: 'courses.notebook.settings.key.ownFailing',
    };
    return this.i18n.t(keys[reason] ?? 'courses.notebook.settings.key.ownFailing', {
      providers: this.courseProviders(),
    });
  }

  /**
   * The key was chosen: the notebook is read again (counter, credits and notices change with it),
   * and a failure of the own key on screen goes, since the student just chose what answers.
   */
  private keySaved(): void {
    this.info.reload();
    if (this.state.failure() === 'studentKeyFailed') this.state.failure.set(null);
  }

  /** The model of the own key was picked: the models and the notebook are read again. */
  private modelSaved(): void {
    this.keyModels.reload();
    this.info.reload();
  }

  /** Leaves for the student's keys in their profile; what was not saved is dropped. */
  protected manageKeys(): void {
    this.settingsOpen.set(false);
    void this.router.navigateByUrl(this.keysLink());
  }
}
