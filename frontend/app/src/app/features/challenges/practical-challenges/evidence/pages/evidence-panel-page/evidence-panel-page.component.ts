import {
  ChangeDetectionStrategy,
  afterRenderEffect,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { HttpContext } from '@angular/common/http';

import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericEmptyState,
  GenericPageLoading,
  GenericText,
  GenericTabs,
  type GenericTabItem,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { HttpGenericService } from '../../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../../core/interceptors/auth.interceptor';
import { AiUsage, evidenceAiUsageEndpoint } from '../../data-access/evidence-ai-usage';
import { turnQuestions } from '../../data-access/evidence-ai-spend';
import { ToastService } from '../../../../../../core/services/toast.service';
import { CreateReviewMark } from '../../data-access/review-marks.models';
import { ReviewMarksService } from '../../data-access/review-marks.service';
import { formatEvidenceTime } from '../../evidence-timestamps';
import { EvidenceQuickMarkModalComponent } from '../../ui/evidence-quick-mark-modal/evidence-quick-mark-modal.component';
import {
  isErasedPayloadMarker,
  resolveEvidenceDetailState,
} from '../../evidence-event-detail.state';
import {
  ConfidenceLabel,
  ErasureAuditPayload,
  EvidenceFlag,
  TimelineItem,
} from '../../evidence-panel.models';
import { EvidencePanelService, EVIDENCE_DEFAULT_LIMIT } from '../../evidence-panel.service';
import { EvidenceStudentService } from '../../data-access/evidence-student.service';
import {
  evidenceErrorSlug,
  evidenceErrorStatus,
  resolveEvidencePanelState,
} from '../../evidence-panel.state';

import { EvidenceReviewMarksComponent } from '../evidence-review-marks/evidence-review-marks.component';
import { EvidenceSummaryHeaderComponent } from '../../ui/evidence-summary-header/evidence-summary-header.component';
import {
  EvidenceTimelineComponent,
  type EvidenceReference,
} from '../../ui/evidence-timeline/evidence-timeline.component';
import { EvidenceProcessExplorerComponent } from '../../ui/evidence-process-explorer/evidence-process-explorer.component';
import { EvidenceWorkProfileComponent } from '../../ui/evidence-work-profile/evidence-work-profile.component';
import { EvidenceOriginOverviewComponent } from '../../ui/evidence-origin-overview/evidence-origin-overview.component';
import { EvidenceSimilarityComponent } from '../../ui/evidence-similarity/evidence-similarity.component';
import {
  EVIDENCE_TELEMETRY_CONFIG,
  EVIDENCE_UUID,
} from '../../data-access/evidence-telemetry-query';
import { EvidenceDrilldown } from '../../data-access/evidence-drilldown';
import { EvidenceTimelineSnapshot } from '../../data-access/evidence-timeline-snapshot';
import { EvidenceTelemetryRange } from '../../data-access/evidence-telemetry.models';
import { EvidenceGroup, evidenceEventGroup } from '../../evidence-catalog';
import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort } from '../../../../../../core/i18n';
import { evidenceEventText, evidenceValueText } from '../../evidence-catalog';
import { EvidenceChallengeInfoComponent } from '../evidence-challenge-info/evidence-challenge-info.component';
import { EvidenceAttemptInfoService } from '../../data-access/evidence-attempt-info.service';
import { BackLinkComponent } from '../../../../../../shared/ui/back-link/back-link.component';
import { CohortGradesService } from '../../../../../courses/data-access/cohort-grades.service';
import { CoursesService } from '../../../../../courses/data-access/courses.service';
import { cohortDisplayName } from '../../../../../courses/data-access/cohort-settings.models';
import {
  BreadcrumbService,
  PageCrumb,
  ParentCrumb,
} from '../../../../../../core/layout/breadcrumb/breadcrumb.service';
import { rxResource } from '@angular/core/rxjs-interop';
import { catchError, map, of, switchMap } from 'rxjs';
import {
  EvidenceAttemptTab,
  EvidenceAttemptTabsComponent,
} from '../../ui/evidence-attempt-tabs/evidence-attempt-tabs.component';

/**
 * The teacher evidence panel container (DSH-001, DSH-007). It resolves the panel
 * state from the summary read, offers a retry on transient failures, hosts the
 * summary header and the timeline, and opens the inline detail of one fact
 * (#6437) with its lazy payload read.
 */
@Component({
  selector: 'app-evidence-panel-page',
  providers: [EvidenceTimelineSnapshot, EvidenceAttemptInfoService],
  imports: [
    GenericTabs,
    EvidenceChallengeInfoComponent,
    BackLinkComponent,
    EvidenceAttemptTabsComponent,
    EvidenceQuickMarkModalComponent,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericEmptyState,
    GenericPageLoading,
    GenericText,
    TPipe,
    EvidenceSummaryHeaderComponent,
    EvidenceReviewMarksComponent,
    EvidenceTimelineComponent,
    EvidenceProcessExplorerComponent,
    EvidenceSimilarityComponent,
    EvidenceOriginOverviewComponent,
    EvidenceWorkProfileComponent,
  ],
  template: `
    @if (!embedded() && cohortId() && studentId() && challengeId()) {
      <app-back-link
        [to]="['/courses', cohortId(), 'grades']"
        [queryParams]="{ studentId: studentId(), challengeId: challengeId() }"
        [label]="'courses.grades.breakdown.backToStudent' | t"
      />
    }
    @if (intentoId(); as current) {
      @if (attemptTabs().length > 1) {
        <app-evidence-attempt-tabs
          [attempts]="attemptTabs()"
          [activeId]="current"
          [navLabel]="'evidencePanel.attempts.navLabel' | t"
          [queryParams]="{
            cohortId: cohortId(),
            studentId: studentId(),
            challengeId: challengeId(),
          }"
        />
      }
    }
    <generic-page-loading
      [title]="'evidencePanel.loading' | t"
      [level]="2"
      [loading]="state() === 'loading'"
    />
    @switch (state()) {
      @case ('loading') {
        <!-- The page loading above covers the first load. -->
      }
      @case ('forbidden') {
        <generic-callout tone="danger" [title]="'evidencePanel.states.forbidden.title' | t">
          <generic-text [muted]="false">
            {{ 'evidencePanel.states.forbidden.description' | t }}
          </generic-text>
        </generic-callout>
      }
      @case ('disabled') {
        <generic-callout tone="warning" [title]="'evidencePanel.states.disabled.title' | t">
          <generic-text [muted]="false">
            {{ 'evidencePanel.states.disabled.description' | t }}
          </generic-text>
          <generic-button variant="ghost" size="sm" (click)="reload()">
            {{ 'evidencePanel.retry' | t }}
          </generic-button>
        </generic-callout>
      }
      @case ('not-found') {
        <generic-empty-state
          [title]="'evidencePanel.states.notFound.title' | t"
          [description]="'evidencePanel.states.notFound.description' | t"
        />
      }
      @case ('error') {
        <generic-callout tone="danger" [title]="'evidencePanel.states.error.title' | t">
          <generic-text [muted]="false">
            {{ 'evidencePanel.states.error.description' | t }}
          </generic-text>
          <generic-button variant="ghost" size="sm" (click)="reload()">
            {{ 'evidencePanel.retry' | t }}
          </generic-button>
        </generic-callout>
      }
      @case ('empty') {
        <generic-empty-state
          [title]="'evidencePanel.states.empty.title' | t"
          [description]="'evidencePanel.states.empty.description' | t"
        />
      }
      @case ('ready') {
        <div class="evidence-page">
          @if (summary(); as data) {
            @if (!embedded()) {
              <app-evidence-summary-header
                [summary]="data"
                [embedded]="embedded()"
                [studentName]="studentName()"
                [timeRange]="selectedRange()"
                [attemptLabel]="attemptLabel()"
                (flagClicked)="onFlagClicked($event)"
              />
            }
            <generic-tabs idPrefix="professor-review" [tabs]="tabs()" [(activeId)]="activeTab" />
            <section
              class="evidence-tab"
              role="tabpanel"
              id="professor-review-panel-summary"
              aria-labelledby="professor-review-tab-summary"
              [hidden]="activeTab() !== 'summary'"
              tabindex="0"
            >
              <header class="tab-intro tpi-sr-only">
                <h2>{{ 'evidencePanel.tabs.summary.title' | t }}</h2>
              </header>
              @if (legacyTrail()) {
                <section class="trail" aria-labelledby="evidence-timeline-title">
                  <header class="trail__intro">
                    <div>
                      <h3 #recordsTitle id="evidence-timeline-title" tabindex="-1">
                        {{ 'evidencePanel.process.trail.title' | t }}
                      </h3>
                      <span class="palette-rule" aria-hidden="true"></span>
                      <p>{{ 'evidencePanel.process.trail.description' | t }}</p>
                    </div>
                    @if (trailScope()) {
                      <p class="trail__scope">{{ trailScope() }}</p>
                    }
                  </header>
                  @if (chartSelection()) {
                    <div class="evidence-page__selection" role="status" aria-live="polite">
                      <p>{{ selectionLabel() }}</p>
                      <generic-button variant="ghost" size="sm" (click)="clearChartSelection()">
                        {{ 'evidencePanel.dashboard.clearFilters' | t }}
                      </generic-button>
                    </div>
                  }
                  <app-evidence-timeline
                    [attemptId]="data.attemptId"
                    [items]="items()"
                    [gaps]="visibleGaps()"
                    [sessions]="summary()?.sessions ?? []"
                    [typeFilter]="typeFilter()"
                    [typeSelections]="typeSelections()"
                    [groupSelections]="groupSelections()"
                    [availableTypes]="recordedTypes()"
                    [turnQuestions]="questions()"
                    [timeRange]="chartSelection()?.eventId ? null : selectedRange()"
                    [confidenceFilter]="confidenceFilter()"
                    [loading]="loading()"
                    [hasMore]="hasMore()"
                    [pageFailed]="pageFailed()"
                    [highlightEventId]="highlightEventId()"
                    [selectedItem]="selectedItem()"
                    [detailState]="detailState()"
                    [detailPayload]="detailPayload()"
                    [detailAudit]="detailAudit()"
                    [flags]="data.flags"
                    (filtersChanged)="onFiltersChanged($event)"
                    (loadMore)="loadNextPage()"
                    (retryPage)="loadNextPage(true)"
                    (detailRequested)="onDetailRequested($event)"
                    (referenceRequested)="openReference($event)"
                    (rowSelected)="onRowSelected()"
                    (detailClosed)="onDetailClosed()"
                    (detailRetry)="onDetailRetry()"
                    (markRequested)="onMarkRequested($event)"
                  />
                </section>
                <app-evidence-quick-mark-modal
                  [open]="markFact() !== null"
                  [context]="markContext()"
                  [saving]="markSaving()"
                  [failed]="markFailed()"
                  [draft]="markDraft()"
                  (saved)="saveQuickMark($event)"
                  (closed)="closeQuickMark($event)"
                />
              } @else {
                <app-evidence-process-explorer
                  [attemptId]="data.attemptId"
                  [items]="snapshotItems()"
                  [gaps]="data.gaps"
                  [sessions]="data.sessions"
                  [flags]="data.flags"
                  [aiUsage]="aiUsageValue()"
                  [loading]="snapshotLoading()"
                  [failed]="snapshotFailed()"
                  [complete]="snapshotComplete()"
                  [selectedItem]="selectedItem()"
                  [detailState]="detailState()"
                  [detailPayload]="detailPayload()"
                  [detailAudit]="detailAudit()"
                  [revealEventId]="explorerReveal()"
                  [markSaving]="markSaving()"
                  [markFailed]="markFailed()"
                  [markSavedTick]="markSavedTick()"
                  (detailRequested)="onDetailRequested($event)"
                  (detailClosed)="onDetailClosed()"
                  (detailRetry)="onDetailRetry()"
                  (referenceRequested)="openReference($event)"
                  (markSubmitted)="saveMark($event)"
                  (retryLoad)="retrySnapshot()"
                  (revealHandled)="onRevealHandled($event)"
                  (revealUnresolved)="onRevealUnresolved($event)"
                />
              }
            </section>
            @if (!embedded()) {
              <section
                class="evidence-tab"
                role="tabpanel"
                id="professor-review-panel-challenge"
                aria-labelledby="professor-review-tab-challenge"
                [hidden]="activeTab() !== 'challenge'"
                tabindex="0"
              >
                <header class="tab-intro">
                  <h2 class="tpi-sr-only">{{ 'evidencePanel.tabs.challenge.title' | t }}</h2>
                  <p>{{ 'evidencePanel.tabs.challenge.description' | t }}</p>
                </header>
                @if (challengeInfoRequested()) {
                  <app-evidence-challenge-info
                    [attemptId]="data.attemptId"
                    [embedded]="embedded()"
                    [reviewQueryParams]="{
                      cohortId: cohortId(),
                      studentId: studentId(),
                      challengeId: challengeId(),
                      tab: 'technical',
                    }"
                  />
                }
              </section>
            }
            <section
              class="evidence-tab"
              role="tabpanel"
              id="professor-review-panel-similarity"
              aria-labelledby="professor-review-tab-similarity"
              [hidden]="activeTab() !== 'similarity'"
              tabindex="0"
            >
              <header class="tab-intro">
                <h2 class="tpi-sr-only">{{ 'evidencePanel.tabs.similarity.title' | t }}</h2>
                <p>{{ 'evidencePanel.tabs.similarity.description' | t }}</p>
              </header>
              @if (activeTab() === 'similarity') {
                <app-evidence-similarity
                  [attemptId]="data.attemptId"
                  [cohortId]="courseCohortId()"
                  [ownerName]="studentName() ?? null"
                  [attemptNumber]="currentAttemptNumber()"
                />
              }
            </section>
            <section
              class="evidence-tab"
              role="tabpanel"
              id="professor-review-panel-origin"
              aria-labelledby="professor-review-tab-origin"
              [hidden]="activeTab() !== 'origin'"
              tabindex="0"
            >
              <header class="tab-intro">
                <h2 class="tpi-sr-only">{{ 'evidencePanel.tabs.origin.title' | t }}</h2>
                <p>{{ 'evidencePanel.tabs.origin.description' | t }}</p>
              </header>
              @if (activeTab() === 'origin') {
                <!-- The AI use and the origin of the code side by side, the build-up of the code below. -->
                <app-evidence-origin-overview [attemptId]="data.attemptId" />
                <generic-card>
                  <app-evidence-work-profile
                    [attemptId]="data.attemptId"
                    (eventSelected)="onTelemetryReference($event)"
                  />
                </generic-card>
              }
            </section>
          }
          <section
            class="evidence-tab"
            role="tabpanel"
            id="professor-review-panel-marks"
            aria-labelledby="professor-review-tab-marks"
            [hidden]="activeTab() !== 'marks'"
            tabindex="0"
          >
            <header class="tab-intro">
              <h2 class="tpi-sr-only">{{ 'evidencePanel.tabs.marks.title' | t }}</h2>
              <p>{{ 'evidencePanel.tabs.marks.description' | t }}</p>
            </header>
            @if (intentoId(); as marked) {
              <generic-card class="evidence-page__marks">
                <app-evidence-review-marks
                  [eventMetadata]="eventMetadata()"
                  (eventSelected)="onTelemetryReference($event)"
                  (countChanged)="markCount.set($event)"
                  [attemptId]="marked"
                  [selectedFact]="selectedItem()"
                  [candidates]="citationCandidates()"
                  [hasMoreCandidates]="hasMoreCitationCandidates()"
                  [candidatesLoading]="loading()"
                  (moreCandidates)="loadNextPage(true)"
                />
              </generic-card>
            }
          </section>
        </div>
      }
    }
  `,
  styles: `
    :host {
      /* Identity palette of the process screen: one color per kind of event, shared by the
         trail, the chronology and the distribution. Marks and tints only, never text. It reads
         the kit's categorical tokens; the fallbacks cover the installed kit until a release
         ships them. TODO(ui-kit#222): drop the fallbacks once that release is installed. */
      --evidence-sky: var(--category-1, #38bdf8);
      --evidence-pink: var(--category-2, #f472b6);
      --evidence-lime: var(--category-3, #a3e635);
      --evidence-orange: var(--category-4, #f97316);
      display: block;
      min-width: 0;
      color: var(--tpi-text);
    }
    .evidence-page {
      display: flex;
      flex-direction: column;
      gap: var(--page-gap);
      width: 100%;
    }
    .evidence-tab:not([hidden]) {
      display: grid;
      gap: var(--page-gap);
      min-width: 0;
    }
    .evidence-tab[hidden] {
      display: none;
    }
    .tab-intro h2 {
      margin: 0;
      font-family: var(--font-ui);
      font-size: var(--fs-h2);
    }
    /* The tab already names the panel: its title is only for screen readers, and the description is one
       quiet line, so the panel starts close to the tabs. */
    .tab-intro p {
      margin: 0;
      max-width: 90ch;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }
    .tab-description {
      margin: var(--space-2) 0 0;
      max-width: 70ch;
      color: var(--tpi-text-secondary);
    }
    /* The screen's palette under the title that leads the reading. */
    .palette-rule {
      display: block;
      width: 3.5rem;
      height: 4px;
      margin-block-start: var(--space-2);
      border-radius: var(--radius-pill);
      background: linear-gradient(
        90deg,
        var(--evidence-sky) 0 25%,
        var(--evidence-pink) 25% 50%,
        var(--evidence-lime) 50% 75%,
        var(--evidence-orange) 75% 100%
      );
    }
    .trail {
      display: grid;
      gap: var(--space-4);
      min-width: 0;
      margin-block-start: var(--space-4);
    }
    .trail__intro {
      display: flex;
      flex-wrap: wrap;
      align-items: flex-end;
      justify-content: space-between;
      gap: var(--space-2) var(--space-4);
    }
    .trail__intro h3 {
      margin: 0;
      font-family: var(--font-ui);
      font-size: var(--fs-h2);
      scroll-margin-block-start: 6rem;
      text-wrap: balance;
    }
    .trail__intro h3:focus-visible {
      outline: 2px solid var(--tpi-primary);
      outline-offset: 4px;
    }
    .trail__intro p {
      margin: var(--space-1) 0 0;
      max-width: 65ch;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }
    .trail__intro .trail__scope {
      margin: 0;
      font-size: var(--fs-micro);
    }
    .evidence-page__selection {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 0.75rem;
      padding-block: 0.75rem;
      color: var(--tpi-text);
    }
    .evidence-page__selection p {
      margin: 0;
      overflow-wrap: anywhere;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidencePanelPageComponent {
  /** The attempt id, from the route (`withComponentInputBinding`). */
  readonly intentoId = input<string | undefined>(undefined);
  /**
   * Inside the teacher review of an attempt, which already shows its own header and back link:
   * this panel then hides its page header, the summary title and the back link.
   */
  readonly embedded = input(false);
  readonly cohortId = input<string>();
  readonly studentId = input<string>();
  readonly challengeId = input<string>();
  readonly activeTab = linkedSignal<string | undefined, string>({
    source: this.intentoId,
    computation: () => 'summary',
  });
  readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    // Inside the teacher review the challenge and the delivery are already the tab above.
    const ids = this.embedded()
      ? ['summary', 'similarity', 'origin', 'marks']
      : ['summary', 'challenge', 'similarity', 'origin', 'marks'];
    return ids.map(id => ({
      id,
      label: this.i18n.t(`evidencePanel.tabs.${id}.tab`),
      ...(id === 'marks' ? { count: this.markCount() } : {}),
    }));
  });
  /**
   * The AI usage read of the attempt, to name each turn of the timeline by its question. It
   * follows the telemetry switch, like the other analytical reads of the panel.
   */
  private readonly aiUsage = inject(EVIDENCE_TELEMETRY_CONFIG).enabled
    ? inject(HttpGenericService).resource<AiUsage>(() => {
        const id = this.intentoId();
        return id
          ? {
              url: evidenceAiUsageEndpoint(id),
              context: new HttpContext().set(SKIP_ERROR_TOAST, true),
            }
          : undefined;
      })
    : null;
  readonly aiUsageValue = computed(() =>
    this.aiUsage?.hasValue() ? (this.aiUsage.value() ?? null) : null,
  );
  /** The question of each AI turn, by turn id, to name its row in the timeline. */
  readonly questions = computed(() => turnQuestions(this.aiUsageValue()));
  /** The challenge and attempt, as the grades name them, e.g. "Loops TP · Intento 2". */
  readonly attemptLabel = computed(() => {
    const tab = this.attemptTabs().find(attempt => attempt.id === this.intentoId());
    return [this.currentChallenge()?.title, tab?.label].filter(Boolean).join(' · ');
  });
  /** The day the trail covers, under its title. */
  readonly trailScope = computed(() => {
    this.i18n.lang();
    const starts = (this.summary()?.sessions ?? [])
      .map(session => Date.parse(session.startedAt))
      .filter(Number.isFinite);
    if (!starts.length) return '';
    const date = this.regionalFormat.date(Math.min(...starts));
    return this.i18n.t('evidencePanel.process.trail.scope', { date });
  });
  readonly challengeInfoRequested = linkedSignal({
    source: () => ({ id: this.intentoId(), tab: this.activeTab() }),
    computation: (source, previous): boolean =>
      source.tab === 'challenge' || (previous?.source.id === source.id && previous?.value === true),
  });
  private readonly pendingRecordsFocus = signal(false);
  private readonly hostElement = inject<ElementRef<HTMLElement>>(ElementRef);

  openTab(id: string): void {
    if (!this.tabs().some(tab => tab.id === id)) return;
    this.activeTab.set(id);
    this.hostElement.nativeElement
      .querySelector<HTMLElement>(`#professor-review-tab-${id}`)
      ?.focus();
  }

  private readonly service = inject(EvidencePanelService);
  private readonly students = inject(EvidenceStudentService);
  private readonly snapshot = inject(EvidenceTimelineSnapshot);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);
  private readonly grades = inject(CohortGradesService);
  private readonly breadcrumbs = inject(BreadcrumbService);
  private readonly courses = inject(CoursesService);

  readonly courseCohortId = computed(
    () => this.cohortId() ?? this.studentIdentity()?.cohortId ?? null,
  );

  private readonly crumbCourse = rxResource({
    params: () => this.courseCohortId() ?? undefined,
    stream: ({ params }) =>
      this.courses.getCohortById(params).pipe(catchError(() => of(undefined))),
  });

  readonly parentCrumb = computed<ParentCrumb>(() => {
    const cohortId = this.courseCohortId();
    if (cohortId) {
      const course = this.crumbCourse.hasValue() ? this.crumbCourse.value() : undefined;
      const courseLabel = course ? cohortDisplayName(course) : null;
      const crumbs: PageCrumb[] = [
        { label: this.i18n.t('navbar.items.courses'), path: '/courses' },
      ];
      if (courseLabel) {
        crumbs.push({
          label: courseLabel,
          path: `/courses/${encodeURIComponent(cohortId)}/general`,
        });
      }
      const studentId = this.studentId() ?? this.studentIdentity()?.studentId;
      const challengeId = this.challengeId();
      const studentName = this.studentName();
      if (studentId && challengeId) {
        const query = new URLSearchParams({ studentId, challengeId }).toString();
        crumbs.push({
          label: studentName ?? this.i18n.t('courses.routes.grades.title'),
          path: `/courses/${encodeURIComponent(cohortId)}/grades?${query}`,
        });
      } else {
        crumbs.push({
          label: this.i18n.t('courses.routes.grades.title'),
          path: `/courses/${encodeURIComponent(cohortId)}/grades`,
        });
      }
      return crumbs;
    }
    return null;
  });
  private readonly recordsTitle = viewChild<ElementRef<HTMLElement>>('recordsTitle');
  readonly chartSelection = signal<EvidenceDrilldown | null>(null);
  /** The chronology of the legacy trail stands in for the explorer while a chart selection is active. */
  readonly legacyTrail = computed(() => this.chartSelection() !== null);
  /** The event the process explorer was asked to show; the explorer empties it once it answers. */
  readonly explorerReveal = signal<string | null>(null);
  /** Changes each time a mark is saved from the explorer, so it can empty its tray and form. */
  readonly markSavedTick = signal(0);
  readonly snapshotItems = computed(() => this.snapshot.items());
  readonly snapshotLoading = computed(() => this.snapshot.loading());
  readonly snapshotFailed = computed(
    () => Boolean(this.snapshot.error()) || this.snapshot.cursorError(),
  );
  readonly snapshotComplete = computed(() => this.snapshot.complete());

  /** Stream/origin are not in timeline metadata; never infer their predicates locally. */
  private readonly usesRemoteTimeline = computed(() => {
    const selection = this.chartSelection();
    if (!selection) return false;
    return (
      selection.type === 'TUTOR_INTERACTION' ||
      selection.stream != null ||
      selection.origin != null ||
      selection.outcome != null
    );
  });
  readonly selectionLabel = computed(() => {
    const selection = this.chartSelection();
    if (!selection) return '';
    if (selection.eventId) {
      const event = this.snapshot.items().find(item => item.eventId === selection.eventId);
      return this.i18n.t('evidencePanel.linkedEvents.selection', {
        name: event
          ? evidenceEventText(this.i18n, event.type)
          : this.i18n.t('evidencePanel.linkedEvents.title'),
      });
    }
    const parts: string[] = [];
    if (selection.type) parts.push(evidenceEventText(this.i18n, selection.type));
    if (selection.origin) parts.push(evidenceValueText(this.i18n, 'source', selection.origin));
    if (selection.outcome)
      parts.push(this.i18n.t(`evidencePanel.charts.outcomes.${selection.outcome}`));
    if (selection.sessionId) parts.push(this.i18n.t('evidencePanel.dashboard.selectedSession'));
    return this.i18n.t('evidencePanel.dashboard.appliedFilters', {
      filters: parts.length ? parts.join(' · ') : this.i18n.t('evidencePanel.dashboard.allEvents'),
    });
  });

  /** The timeline child, used to scroll to a specific event. */
  private readonly timeline = viewChild(EvidenceTimelineComponent);
  /** The marks list, reloaded after a mark is added from the trail. */
  private readonly reviewMarks = viewChild(EvidenceReviewMarksComponent);
  private readonly reviewMarksService = inject(ReviewMarksService);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);
  /** The fact "Agregar marca" was pressed on, while its dialog is open. */
  readonly markFact = signal<TimelineItem | null>(null);
  readonly markSaving = signal(false);
  readonly markFailed = signal(false);
  /**
   * Observations written and left without saving, by fact: closing the dialog (Cancel, X or
   * Escape) keeps the text, and marking the same fact again gives it back.
   */
  private readonly markDrafts = new Map<string, string>();
  /** What was written before for the fact being marked. */
  readonly markDraft = computed(() => {
    const fact = this.markFact();
    return fact ? (this.markDrafts.get(fact.eventId) ?? '') : '';
  });
  /** How many marks the attempt has, shown on the "Mis marcas" tab. */
  readonly markCount = signal(0);
  /** What the dialog is about, as the inspector names it: the subject and its time. */
  readonly markContext = computed(() => {
    this.i18n.lang();
    const fact = this.markFact();
    if (!fact) return '';
    const name = fact.preview?.subject ?? evidenceEventText(this.i18n, fact.type);
    return `${name} · ${formatEvidenceTime(fact.serverTs, this.regionalFormat)}`;
  });

  /** The accumulated timeline items. */
  readonly items = signal<readonly TimelineItem[]>([]);

  /** The active filters. */
  readonly typeFilter = signal<string | null>(null);
  readonly typeSelections = signal<readonly string[]>([]);
  readonly groupSelections = signal<readonly EvidenceGroup[]>([]);
  /**
   * Every type the attempt recorded, from its full snapshot, so the filters do not shrink with a filtered
   * page.
   */
  readonly recordedTypes = linkedSignal<readonly string[] | null>(() => {
    const items = this.snapshot.items();
    return items.length ? [...new Set(items.map(item => item.type))] : null;
  });
  readonly confidenceFilter = signal<ConfidenceLabel | null>(null);

  /** Whether a timeline page is in flight; drives the "Cargando más" affordance. */
  readonly loading = signal(false);

  /** Whether the timeline has more pages to fetch (the last cursor was not null). */
  readonly hasMore = signal(false);

  /** Whether the last page request failed; drives the retry affordance. */
  readonly pageFailed = signal(false);

  /** Filtering is over all hydrated metadata, never just the rendered slice. */
  private readonly visibleLimit = signal(EVIDENCE_DEFAULT_LIMIT);
  private readonly localItems = computed(() => {
    const types = this.typeSelections();
    const groups = this.groupSelections();
    const confidence = this.confidenceFilter();
    const selection = this.chartSelection();
    const range = selection?.eventId ? null : this.selectedRange();
    const from = selection?.fromTs ?? range?.fromTs;
    const to = selection?.toTs ?? range?.toTs;
    const fromTime = from ? Date.parse(from) : -Infinity;
    const toTime = to ? Date.parse(to) : Infinity;
    return this.snapshot.items().filter(item => {
      const time = Date.parse(item.serverTs);
      return (
        (!types.length || types.includes(item.type)) &&
        (!groups.length || groups.includes(evidenceEventGroup(item.type))) &&
        (!confidence || item.confidence === confidence) &&
        time >= fromTime &&
        time < toTime &&
        (!selection?.eventId || item.eventId === selection.eventId) &&
        (!selection?.sessionId || item.sessionId === selection.sessionId)
      );
    });
  });
  readonly citationCandidates = computed(() =>
    this.usesRemoteTimeline() ? this.items() : this.localItems(),
  );
  readonly eventMetadata = computed(() => this.snapshot.items());
  readonly hasMoreCitationCandidates = computed(() =>
    this.usesRemoteTimeline() ? this.hasMore() : !this.snapshot.complete(),
  );

  /** The event id to highlight and scroll to, set when a flag is clicked. */
  readonly highlightEventId = signal<string | null>(null);

  /** The item whose detail drawer is open, or null while the drawer is closed. */
  readonly selectedItem = signal<TimelineItem | null>(null);

  /**
   * The event id being searched. When set, the timeline effect checks after
   * each page append whether the event is now loaded.
   */
  private searchTargetEventId: string | null = null;

  /**
   * The cursor of the next page. `null` before the first page and after the last
   * one, so it cannot tell "not started" from "finished"; {@link exhausted} does.
   */
  private cursor: string | null = null;

  /** Whether the backend returned a null cursor: the timeline is complete. */
  private exhausted = false;

  /**
   * The panel state, resolved from the summary resource. The resource value is
   * only read when it has one: reading `value()` in an error state throws (see
   * `attempt-workspace-page.ts`), which would break the error states themselves.
   */
  readonly state = computed(() => {
    const hasValue = this.service.summaryValue !== undefined;
    return resolveEvidencePanelState({
      attemptIdPresent: Boolean(this.intentoId()),
      summaryStatus: hasValue ? 200 : this.errorStatus(),
      hasSessions: this.sessionCount() > 0,
      errorType: this.errorType(),
    });
  });

  /** The current summary value, or undefined when the resource has no value. */
  readonly summary = computed(() => this.service.summaryValue);
  private readonly studentIdentity = computed(() => {
    const summary = this.summary();
    return this.state() === 'ready' &&
      summary &&
      summary.attemptId === this.intentoId() &&
      summary.studentId &&
      summary.courseCohortId
      ? {
          attemptId: summary.attemptId,
          studentId: summary.studentId,
          cohortId: summary.courseCohortId,
        }
      : undefined;
  });
  private readonly studentResource = this.students.nameResource(this.studentIdentity);
  readonly studentName = computed(() =>
    this.studentIdentity() && this.studentResource.hasValue() ? this.studentResource.value() : null,
  );
  /**
   * The student's other attempts at the same challenge, read from the gradebook breakdown narrowed
   * to that challenge. Only asked when the panel was opened from the grades, which name the course,
   * the student and the challenge; a failed read just leaves the tabs out.
   */
  private readonly challengeBreakdown = this.grades.breakdown(() => {
    const cohortId = this.cohortId();
    const studentId = this.studentId();
    const challengeId = this.challengeId();
    return cohortId && studentId && challengeId
      ? {
          cohortId,
          studentId,
          columns: [
            {
              challengeId,
              title: '',
              sectionId: '',
              sectionName: '',
              mandatory: false,
              approvalThreshold: null,
            },
          ],
        }
      : undefined;
  });
  private readonly currentChallenge = computed(() => {
    const breakdown = this.challengeBreakdown.hasValue() ? this.challengeBreakdown.value() : null;
    return breakdown?.challenges.find(item => item.challengeId === this.challengeId());
  });
  /**
   * The number of the attempt being read among the ones of its student, when the panel was opened from
   * the grades (which name the course, the student and the challenge); null otherwise.
   */
  readonly currentAttemptNumber = computed<number | null>(() => {
    const attemptId = this.summary()?.attemptId;
    const attempt = this.currentChallenge()?.attempts.find(item => item.attemptId === attemptId);
    return attempt?.attemptNumber ?? null;
  });
  readonly attemptTabs = computed<EvidenceAttemptTab[]>(() => {
    this.i18n.lang();
    const challenge = this.currentChallenge();
    if (!challenge) {
      return [];
    }
    const t = (key: string, params?: Record<string, number>): string =>
      this.i18n.t('courses.grades.breakdown.' + key, params);
    const numbers = challenge.attempts
      .map(attempt => attempt.attemptNumber)
      .filter((number): number is number => number !== null);
    // The same number on two attempts cannot tell them apart: they are numbered by when they
    // started, and each tab says when, instead of showing "Intento 1" over and over.
    const repeated = new Set(numbers).size !== numbers.length;
    const started = (attempt: (typeof challenge.attempts)[number]): number =>
      Date.parse(attempt.startedAt ?? attempt.submittedAt ?? '') || Number.MAX_SAFE_INTEGER;
    const ordered = [...challenge.attempts].sort(
      repeated
        ? (a, b): number => started(a) - started(b)
        : (a, b): number =>
            (a.attemptNumber ?? Number.MAX_SAFE_INTEGER) -
            (b.attemptNumber ?? Number.MAX_SAFE_INTEGER),
    );
    return ordered.map((attempt, index) => {
      let title: string;
      if (repeated) {
        title = t('attempt', { number: index + 1 });
        const at = Date.parse(attempt.startedAt ?? attempt.submittedAt ?? '');
        if (!Number.isNaN(at)) title = `${title} · ${this.regionalFormat.dateTime(at)}`;
      } else {
        title =
          attempt.attemptNumber === null
            ? t('attemptOther')
            : t('attempt', { number: attempt.attemptNumber });
      }
      return {
        id: attempt.attemptId,
        label:
          attempt.attemptId === challenge.countedAttemptId ? `${title} · ${t('counted')}` : title,
      };
    });
  });
  readonly selectedRange = linkedSignal<EvidenceTelemetryRange | null>(() => {
    this.intentoId();
    return null;
  });
  readonly visibleGaps = computed(() => {
    if (
      this.chartSelection() ||
      this.typeSelections().length ||
      (this.groupSelections().length && !this.groupSelections().includes('quality'))
    )
      return [];
    const range = this.selectedRange();
    return (this.summary()?.gaps ?? []).filter(
      gap =>
        !range ||
        (gap.fromAt &&
          gap.toAt &&
          Date.parse(gap.fromAt) < Date.parse(range.toTs) &&
          Date.parse(gap.toAt) >= Date.parse(range.fromTs)),
    );
  });

  private readonly errorStatus = computed(() => evidenceErrorStatus(this.service.summaryError));

  private readonly errorType = computed(() => evidenceErrorSlug(this.service.summaryError));

  private readonly sessionCount = computed(() => {
    const value = this.summary();
    return value ? value.sessions.length : 0;
  });

  /**
   * The detail state of the open fact, resolved from the lazy payload read. The
   * payload getter is safe on error, so the denied / not-found / disabled /
   * error states themselves are reachable instead of throwing.
   */
  readonly detailState = computed(() => {
    const payload = this.service.payloadValue;
    return resolveEvidenceDetailState({
      hasValue: payload !== undefined,
      isErasedMarker: isErasedPayloadMarker(payload),
      errorSlug: evidenceErrorSlug(this.service.payloadError),
      errorStatus: evidenceErrorStatus(this.service.payloadError),
    });
  });

  /** The payload of the open fact, or undefined while it is loading or failed. */
  readonly detailPayload = computed(() => this.service.payloadValue);

  /** The permitted erasure audit of the open fact, or null when absent or failed. */
  readonly detailAudit = computed<ErasureAuditPayload | null>(
    () => this.service.auditValue ?? null,
  );

  constructor() {
    this.breadcrumbs.bindParentCrumb(() => (this.embedded() ? null : this.parentCrumb()));
    afterRenderEffect(() => {
      if (!this.pendingRecordsFocus() || this.activeTab() !== 'summary') return;
      const title = this.recordsTitle()?.nativeElement;
      if (!title) return;
      title.focus();
      title.scrollIntoView?.({ block: 'start', behavior: 'instant' });
      this.pendingRecordsFocus.set(false);
    });
    effect(() => {
      const attemptId = this.intentoId();
      // Reset the timeline and close the detail whenever the attempt changes:
      // without this, a route change from one attempt to another would keep the
      // previous attempt's items, cursor and open detail.
      untracked(() => {
        this.chartSelection.set(null);
        this.explorerReveal.set(null);
        this.typeFilter.set(null);
        this.typeSelections.set([]);
        this.groupSelections.set([]);
        this.recordedTypes.set(null);
        this.confidenceFilter.set(null);
        this.resetTimeline();
        this.resetDetail();
        this.snapshot.select(undefined);
        this.service.clearTimelineQuery();
      });
      this.service.select(attemptId);
    });
    // Hydrate once after the authorized summary. Filter/range changes do not
    // participate in the metadata request and cannot restart its cursor chain.
    effect(() => {
      const id = this.intentoId();
      const ready = this.state() === 'ready' && this.summary()?.attemptId === id;
      untracked(() => this.snapshot.select(ready ? id : undefined));
    });
    effect(() => {
      if (this.usesRemoteTimeline()) return;
      const items = this.localItems();
      const limit = this.visibleLimit();
      const loading = this.snapshot.loading();
      const failed = Boolean(this.snapshot.error()) || this.snapshot.cursorError();
      const complete = this.snapshot.complete();
      untracked(() => {
        this.timeline()?.savePosition();
        this.items.set(items.slice(0, limit));
        this.loading.set(loading);
        this.pageFailed.set(failed);
        this.hasMore.set(items.length > limit || !complete);
        this.revealSearchTarget(items, complete);
      });
    });
    // Watch for timeline page responses. When a page arrives, append its items
    // and update the cursor. This effect runs in the constructor's injection
    // context, so it is safe to call `effect()` here.
    effect(() => {
      if (!this.usesRemoteTimeline()) return;
      const page = this.service.timelinePageValue;
      const error = this.service.timelinePageError;
      if (error && this.loading()) {
        this.loading.set(false);
        this.pageFailed.set(true);
        return;
      }
      if (!page || !this.loading()) {
        return;
      }
      this.timeline()?.savePosition();
      this.items.update(current => [...current, ...page.items]);
      this.cursor = page.nextCursor;
      this.exhausted = this.cursor === null;
      this.hasMore.set(!this.exhausted);
      this.loading.set(false);
      // If searching for a specific event, check if it is now loaded. Once it is,
      // the child's highlight effect scrolls to it when the appended items reach
      // its input; only the page fetch continues here.
      if (this.searchTargetEventId) {
        const found = this.items().some(item => item.eventId === this.searchTargetEventId);
        if (found) {
          this.searchTargetEventId = null;
        } else if (!this.exhausted) {
          this.loadNextPage();
        } else {
          this.searchTargetEventId = null;
        }
      }
    });
  }

  /**
   * Reloads the summary and resets the timeline.
   */
  reload(): void {
    this.chartSelection.set(null);
    this.resetTimeline();
    this.resetDetail();
    this.service.clearTimelineQuery();
    this.snapshot.select(undefined);
    this.service.reload();
  }

  /**
   * Applies local filters without restarting metadata hydration or payload reads.
   * @param filters the new filters
   */
  onFiltersChanged(filters: {
    type: string | null;
    confidence: ConfidenceLabel | null;
    types?: readonly string[];
    groups?: readonly EvidenceGroup[];
  }): void {
    this.chartSelection.set(null);
    this.service.clearTimelineQuery();
    this.resetDetail();
    this.clearFlagHighlight();
    this.typeFilter.set(filters.type);
    this.typeSelections.set(filters.types ?? (filters.type ? [filters.type] : []));
    this.groupSelections.set(filters.groups ?? []);
    this.confidenceFilter.set(filters.confidence);
    this.resetTimeline();
    this.loadFirstPage();
  }

  /**
   * Loads the next page of the timeline and appends it.
   *
   * Local rows reveal another cached slice; hydration advances independently.
   * Remote chart queries retain cursor pagination. Only an explicit retry may
   * restart a failed read; scrolling or changing filters must not retry it.
   */
  loadNextPage(retry = false): void {
    const id = this.intentoId();
    if (!this.usesRemoteTimeline()) {
      if (!id) return;
      if (retry) this.snapshot.retry();
      this.visibleLimit.update(limit => limit + EVIDENCE_DEFAULT_LIMIT);
      return;
    }
    if (!id || this.loading() || this.exhausted || (this.pageFailed() && !retry)) {
      return;
    }
    this.loading.set(true);
    this.pageFailed.set(false);
    this.service.setTimelineQuery({
      ...this.selectedRange(),
      ...this.chartSelection(),
      cursor: this.cursor,
      limit: EVIDENCE_DEFAULT_LIMIT,
      type: this.typeFilter(),
      ...(this.typeSelections().length ? { types: this.typeSelections() } : {}),
      confidence: this.confidenceFilter(),
    });
  }

  onRangeChanged(range: EvidenceTelemetryRange): void {
    this.selectedRange.set(range);
    this.chartSelection.set(null);
    this.service.clearTimelineQuery();
    this.resetDetail();
    this.resetTimeline();
    this.clearFlagHighlight();
    this.loadFirstPage();
  }

  /**
   * Resets presentation and the remote chart cursor, never the metadata cache.
   * Callers that leave a remote selection cancel its query separately.
   */
  private resetTimeline(): void {
    this.items.set([]);
    this.cursor = null;
    this.exhausted = false;
    this.loading.set(false);
    this.hasMore.set(false);
    this.pageFailed.set(false);
    this.searchTargetEventId = null;
    this.visibleLimit.set(EVIDENCE_DEFAULT_LIMIT);
  }

  /** Reveal a referenced row even when it lies beyond the current local slice. */
  private revealSearchTarget(items: readonly TimelineItem[], complete: boolean): void {
    if (!this.searchTargetEventId) return;
    const index = items.findIndex(item => item.eventId === this.searchTargetEventId);
    if (index >= 0) {
      this.visibleLimit.update(limit => Math.max(limit, index + 1));
      this.searchTargetEventId = null;
    } else if (complete) {
      this.searchTargetEventId = null;
    }
  }

  /**
   * Closes the detail drawer and discards its selection, dropping any in-flight
   * payload read when it resolves. The timeline state is not touched.
   */
  private resetDetail(): void {
    this.selectedItem.set(null);
    this.service.clearDetailEvent();
  }

  /** Loads the first page of the current query, unless it is already started. */
  private loadFirstPage(): void {
    if (!this.usesRemoteTimeline()) return;
    if (this.exhausted || this.loading() || this.items().length > 0) {
      return;
    }
    this.loadNextPage();
  }

  /**
   * Opens the detail of the requested fact (#6437): the inline panel renders and the
   * service starts the lazy payload read of exactly that event. Nothing is read
   * before this call, so opening the page or paging the timeline never
   * pre-downloads payloads.
   * @param item the timeline item whose detail was requested
   */
  onDetailRequested(item: TimelineItem): void {
    const attemptId = this.intentoId();
    if (!attemptId) {
      return;
    }
    this.selectedItem.set(item);
    if (item.recordKind === 'TUTOR_INTERACTION') {
      this.service.selectDetailEvent(attemptId, item.eventId, true);
    } else {
      this.service.selectDetailEvent(attemptId, item.eventId);
    }
  }

  /**
   * Closes the inline detail and discards its selection. The timeline keeps its
   * items, cursor, filters and highlight untouched.
   */
  onDetailClosed(): void {
    this.resetDetail();
  }

  /**
   * Retries the failed detail read only; the timeline is not re-fetched.
   */
  onDetailRetry(): void {
    this.service.reloadDetail();
  }

  /**
   * Handles a flag click: shows the moment of the process explorer that stands for the first
   * evidence event of the flag. Without such an event there is nothing to show.
   * @param flag the flag that was clicked
   */
  onFlagClicked(flag: EvidenceFlag): void {
    const targetEventId = flag.evidenceEventIds[0];
    this.activeTab.set('summary');
    if (!targetEventId) return;
    this.revealInExplorer(targetEventId);
  }

  /**
   * Asks the process explorer to show an event. Whatever legacy filter could keep the explorer
   * from being the view is dropped first; the explorer answers through {@link onRevealHandled}.
   */
  private revealInExplorer(eventId: string): void {
    this.activeTab.set('summary');
    this.clearFlagHighlight();
    this.showWholeTrail();
    this.explorerReveal.set(eventId);
  }

  /**
   * The explorer answered a reveal. When no moment stands for the event, the chronology of the
   * legacy fallback finds it on its own.
   */
  onRevealHandled(found: boolean): void {
    const eventId = this.explorerReveal();
    this.explorerReveal.set(null);
    if (!found && eventId) this.onChartSelection({ type: null, eventId });
  }

  /**
   * A signal of the explorer named an event no moment stands for: the chronology of the legacy
   * fallback finds it on its own.
   */
  onRevealUnresolved(eventId: string): void {
    this.onChartSelection({ type: null, eventId });
  }

  /** Reads the timeline snapshot again after a failed hydration. */
  retrySnapshot(): void {
    this.snapshot.retry();
  }

  /** Drops every filter that could hide a row the professor is sent to. */
  private showWholeTrail(): void {
    if (
      this.chartSelection() ||
      this.typeSelections().length ||
      this.groupSelections().length ||
      this.typeFilter() ||
      this.confidenceFilter()
    ) {
      this.chartSelection.set(null);
      this.service.clearTimelineQuery();
      this.typeFilter.set(null);
      this.typeSelections.set([]);
      this.groupSelections.set([]);
      this.confidenceFilter.set(null);
      this.resetDetail();
      this.resetTimeline();
    }
    this.timeline()?.showExternalSelection();
  }

  /** "Agregar marca" in the trail: a short observation about that fact, without leaving it. */
  onMarkRequested(item: TimelineItem): void {
    this.markFailed.set(false);
    this.markFact.set(item);
  }

  closeQuickMark(written = ''): void {
    if (this.markSaving()) return;
    const fact = this.markFact();
    if (fact) {
      if (written.trim()) this.markDrafts.set(fact.eventId, written);
      else this.markDrafts.delete(fact.eventId);
    }
    this.markFact.set(null);
    this.markFailed.set(false);
  }

  /**
   * Stores the observation as an open mark that cites the inspected fact. It stays with the
   * teachers (it is not confirmed), so the student sees nothing until someone affirms it.
   */
  saveQuickMark(rationale: string): void {
    const fact = this.markFact();
    if (!fact) return;
    this.storeMark(
      {
        motive: 'OTHER',
        severity: 'OBSERVATION',
        rationale,
        evidenceEventIds: [fact.eventId],
        confirm: false,
      },
      () => {
        this.markDrafts.delete(fact.eventId);
        this.markFact.set(null);
      },
    );
  }

  /** Stores the mark the explorer composed from the moments the teacher cited. */
  saveMark(mark: CreateReviewMark): void {
    this.storeMark(mark, () => this.markSavedTick.update(tick => tick + 1));
  }

  /** The one write of a mark: reloads "Mis marcas" and tells it, then lets the caller close its form. */
  private storeMark(mark: CreateReviewMark, onSaved: () => void): void {
    const attemptId = this.intentoId();
    if (!attemptId || this.markSaving()) return;
    this.markSaving.set(true);
    this.markFailed.set(false);
    this.reviewMarksService
      .create(attemptId, mark, true)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.markSaving.set(false);
          onSaved();
          this.reviewMarks()?.reload();
          this.toast.success(
            this.i18n.t('evidencePanel.review.quickMark.saved'),
            this.i18n.t('evidencePanel.review.quickMark.savedDetail'),
          );
        },
        error: () => {
          this.markSaving.set(false);
          this.markFailed.set(true);
        },
      });
  }

  /** References only select timeline context; payload remains an explicit, authorized action. */
  /**
   * Opens the event a link of a detail points at, beside the list: the list, its filters and the open
   * turn stay as they are, so the inspector's Volver returns to them. For an output it opens the first
   * chunk the command printed, else the command, which shows its whole output. When the event cannot be
   * read it falls back to finding it in the process.
   * @param reference the event, and whether its output was asked for
   */
  openReference(reference: EvidenceReference): void {
    const attemptId = this.intentoId();
    if (!attemptId || !EVIDENCE_UUID.test(reference.eventId)) return;
    // error-toast-exempt: a failed read falls back to finding the event in the process (onTelemetryReference).
    this.service
      .readEvent(attemptId, reference.eventId)
      .pipe(
        switchMap(event =>
          event && reference.output && event.type === 'PTY_COMMAND'
            ? // error-toast-exempt: a failed read opens the command itself, which shows what ran.
              this.service.readCommandOutput(attemptId, event).pipe(
                map(chunk => chunk ?? event),
                // Without its output the command still opens: it shows what ran and the inspector keeps Volver.
                catchError(() => of(event)),
              )
            : of(event),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: event =>
          event ? this.onDetailRequested(event) : this.onTelemetryReference(reference.eventId),
        error: () => this.onTelemetryReference(reference.eventId),
      });
  }

  onTelemetryReference(eventId: string): void {
    if (!EVIDENCE_UUID.test(eventId)) return;
    // The explorer lists every moment of the attempt, so an exact reference is always reachable there.
    this.revealInExplorer(eventId);
  }

  /** A selection replaces the query before paging: never filter only the currently loaded rows. */
  onChartSelection(selection: EvidenceDrilldown): void {
    this.activeTab.set('summary');
    this.service.clearTimelineQuery();
    this.resetDetail();
    this.resetTimeline();
    this.clearFlagHighlight();
    this.chartSelection.set(selection);
    this.typeFilter.set(selection.type);
    this.typeSelections.set(selection.type ? [selection.type] : []);
    this.groupSelections.set(selection.type ? [evidenceEventGroup(selection.type)] : []);
    this.confidenceFilter.set(null);
    this.timeline()?.showExternalSelection();
    this.highlightEventId.set(selection.eventId ?? null);
    this.loadFirstPage();
    this.pendingRecordsFocus.set(true);
  }

  clearChartSelection(): void {
    this.chartSelection.set(null);
    this.service.clearTimelineQuery();
    this.typeFilter.set(null);
    this.typeSelections.set([]);
    this.groupSelections.set([]);
    this.confidenceFilter.set(null);
    this.resetDetail();
    this.resetTimeline();
    this.clearFlagHighlight();
    this.timeline()?.showExternalSelection();
    this.loadFirstPage();
    this.recordsTitle()?.nativeElement.focus();
  }

  /**
   * Handles the professor picking a row in the list: the signal highlight is a
   * transient mark, so navigating on their own clears it.
   */
  onRowSelected(): void {
    this.clearFlagHighlight();
  }

  /**
   * Drops the signal highlight. It is a transient "look here" mark, not a state:
   * it goes away as soon as the professor navigates on their own, so the last
   * flag clicked never stays marked on the chart forever.
   */
  private clearFlagHighlight(): void {
    this.highlightEventId.set(null);
    this.searchTargetEventId = null;
  }
}
