import { CdkVirtualScrollViewport, ScrollingModule } from '@angular/cdk/scrolling';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  afterRenderEffect,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericEmptyState,
  GenericFilterChips,
  GenericIcon,
  GenericSearchField,
  GenericSpinner,
  GenericSwitch,
  GenericText,
  type GenericFilterChipOption,
  type GenericIconName,
} from '@2026-p4-fe/ui';

import { SystemSettingsService } from '../../../../../../core/config/system-settings';
import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { EvidenceDetailState, commandOutputCandidates } from '../../evidence-event-detail.state';
import {
  EVIDENCE_EVENT_CATALOG,
  EVIDENCE_TRAIL_CATEGORIES,
  EvidenceGroup,
  EvidenceTrailCategory,
  evidenceEventGroup,
  evidenceEventText,
  evidenceClassifierStatusText,
  evidenceCredentialScopeText,
  evidenceSkippedKeyText,
  evidenceTokenCapText,
  evidencePreviewDetailText,
  evidenceTrailCategory,
  evidenceValueText,
} from '../../evidence-catalog';
import { SessionStarts, isTechnicalEvent } from '../../evidence-technical-events';
import { EvidenceTelemetryRange } from '../../data-access/evidence-telemetry.models';
import {
  ConfidenceLabel,
  ErasureAuditPayload,
  EvidenceFlag,
  EvidenceGap,
  EvidenceSession,
  TimelineItem,
  TimelinePreview,
} from '../../evidence-panel.models';
import {
  formatEvidenceTick,
  formatEvidenceTime,
  formatEvidenceTimestamp,
} from '../../evidence-timestamps';
import { ConfidenceLabelComponent } from '../confidence-label/confidence-label.component';
import { EvidenceEventDetailComponent } from '../evidence-event-detail/evidence-event-detail.component';
import { EvidenceDetailActionState } from '../evidence-entry-detail-action/evidence-entry-detail-action.component';
import { EvidenceGapBlockComponent } from '../evidence-gap-block/evidence-gap-block.component';
import { EvidenceEventHelpComponent } from '../evidence-event-help/evidence-event-help.component';
import { EvidenceLinkedEventsComponent } from '../evidence-linked-events/evidence-linked-events.component';
import {
  TimelineEntry,
  TurnSummary,
  entryEvents,
  groupTimeline,
} from './evidence-timeline-grouping';
import { subfilterTypes, timelineSubfilters } from './evidence-timeline-subfilters';

/** One rendered row of the timeline: an event, or an explicit gap block (DSH-003). */
type TimelineRow =
  | { readonly kind: 'item'; readonly item: TimelineItem; readonly entry?: TimelineEntry }
  | { readonly kind: 'gap'; readonly gap: EvidenceGap };
type ItemRow = Extract<TimelineRow, { kind: 'item' }>;

/** Paths a row of agent reads names before it counts the rest. */
const READS_SHOWN = 3;

/** Number of time ticks painted across the chart, from its start to its end. */
const MAX_CHART_TICKS = 6;

/**
 * Resolves the temporal anchor of a gap, if the wire reports one. A
 * HEARTBEAT_GAP carries it in `fromAt`/`toAt`; a SEQ_GAP reports both as null,
 * so it has no anchor to interleave and is rendered after the events.
 * @param gap the gap
 * @returns the epoch millis of the anchor, or null when the gap has none
 */
const gapTimeAnchor = (gap: EvidenceGap): number | null => {
  const at = gap.toAt ?? gap.fromAt;
  if (at === null) {
    return null;
  }
  const parsed = Date.parse(at);
  return Number.isNaN(parsed) ? null : parsed;
};

/**
 * The event types of the assessment catalog, offered as filters.
 *
 * Mirrors the backend catalog: the client types of `AssessmentClientEventCatalog`
 * (CON-100 to CON-110), the server session types of `SessionEventTypes` and the
 * server types the timeline summary derivation handles. A type outside the
 * catalog is accepted by the read (the filter is an exact match), but offering
 * one that no producer writes would only return an empty page.
 */
export const TIMELINE_TYPE_FILTERS: readonly string[] = Object.keys(EVIDENCE_EVENT_CATALOG);

/** The legend and event markers share the same group-to-icon mapping. */
const TIMELINE_GROUP_ICONS = {
  connection: 'link',
  workspace: 'folder',
  execution: 'swords',
  ai: 'bot',
  quality: 'alert',
} as const;

/**
 * The tile of a trail row names its filter; clipboard events keep their own pen. The terminal is
 * the `>` of a command prompt: `scroll` is a decorative glyph the kit does not draw in the sober
 * look, which left the tile empty, and the kit has no terminal icon of its own.
 */
const TRAIL_ICONS: Readonly<Record<EvidenceTrailCategory, GenericIconName>> = {
  files: 'folder',
  ai: 'bot',
  terminal: 'chevron',
  other: 'link',
};

/** Translation key suffixes for confidence labels. */
const CONFIDENCE_TRANSLATION_KEYS: Readonly<Record<ConfidenceLabel, string>> = {
  ATTESTED: 'attested',
  CORROBORATED: 'corroborated',
  CLIENT_REPORTED: 'clientReported',
};

/** Row height at the regular layout: the subject and a qualifier line that carries the signal. */
const ROW_HEIGHT_PX = 76;

/** Taller rows on very narrow lists, where the time and the tile leave less room. */
const NARROW_ROW_HEIGHT_PX = 88;

/**
 * List-column width, in px, at or below which the rows switch to the tall
 * layout. It is measured on the list column, not the viewport.
 */
const NARROW_CONTAINER_PX = 288;

/**
 * How many rows before the end the next page is requested. It gives the request
 * time to land before the user reaches the last loaded row, so the scroll does
 * not stall, while avoiding a request on every scroll tick.
 */
const PREFETCH_THRESHOLD_ROWS = 10;

/**
 * Virtualised, keyboard-navigable timeline (DSH-003, DSH-009, DSH-010, #6578). It
 * renders only the visible window, so a 20.000-event session stays responsive,
 * loads pages as the user approaches the end without dropping or duplicating
 * items, and keeps the focus and the active filters while it appends. The gaps of
 * the attempt are interleaved as explicit blocks (DSH-003).
 */
/** An event a link of a detail points at; `output` asks for the output of that command. */
export interface EvidenceReference {
  readonly eventId: string;
  readonly output?: boolean;
}

/** A detail left by a link: the fact it showed, and the event the link went to (null: the page picks it). */
interface DetailStep {
  readonly from: TimelineItem;
  readonly to: string | null;
}

@Component({
  selector: 'app-evidence-timeline',
  imports: [
    ScrollingModule,
    ConfidenceLabelComponent,
    EvidenceEventDetailComponent,
    EvidenceGapBlockComponent,
    EvidenceEventHelpComponent,
    EvidenceLinkedEventsComponent,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericEmptyState,
    GenericFilterChips,
    GenericIcon,
    GenericSearchField,
    GenericSpinner,
    GenericSwitch,
    GenericText,
    TPipe,
  ],
  template: `
    <generic-card padding="md" class="timeline__ruler">
      <section
        class="timeline__overview"
        [attr.aria-label]="'evidencePanel.timeline.overviewLabel' | t"
      >
        @if (eventDots().length > 0) {
          <p id="evidence-chart-interaction-help" class="tpi-sr-only">
            {{ 'evidencePanel.timeline.zoom.help' | t }}
          </p>
          <ul
            class="timeline__legend"
            [attr.aria-label]="'evidencePanel.timeline.categories.legend' | t"
          >
            @for (entry of categoryLegend(); track entry.value) {
              <li>
                <i
                  class="timeline__swatch"
                  [attr.data-category]="entry.value"
                  aria-hidden="true"
                ></i>
                {{ entry.label }}
              </li>
            }
          </ul>
          <div
            class="timeline__zoom"
            role="group"
            [attr.aria-label]="'evidencePanel.timeline.zoom.label' | t"
          >
            <generic-button
              variant="ghost"
              size="sm"
              [disabled]="chartZoom() <= minChartZoom"
              (click)="zoomChart(1 / 1.5)"
            >
              <svg
                class="timeline__zoom-icon"
                viewBox="0 0 24 24"
                aria-hidden="true"
                focusable="false"
              >
                <circle cx="10" cy="10" r="6" />
                <path d="m15 15 5 5M7 10h6" />
              </svg>
              {{ 'evidencePanel.timeline.zoom.out' | t }}
            </generic-button>
            <span class="timeline__zoom-value" role="status">{{ chartZoom().toFixed(1) }}×</span>
            <generic-button
              variant="ghost"
              size="sm"
              [disabled]="chartZoom() >= maxChartZoom"
              (click)="zoomChart(1.5)"
            >
              <svg
                class="timeline__zoom-icon"
                viewBox="0 0 24 24"
                aria-hidden="true"
                focusable="false"
              >
                <circle cx="10" cy="10" r="6" />
                <path d="m15 15 5 5M7 10h6M10 7v6" />
              </svg>
              {{ 'evidencePanel.timeline.zoom.in' | t }}
            </generic-button>
            <generic-button
              variant="ghost"
              size="sm"
              [disabled]="chartZoom() === 1"
              (click)="resetChartZoom()"
            >
              <svg
                class="timeline__zoom-icon"
                viewBox="0 0 24 24"
                aria-hidden="true"
                focusable="false"
              >
                <path d="M4 10a8 8 0 1 1 1 7M4 4v6h6" />
              </svg>
              {{ 'evidencePanel.timeline.zoom.reset' | t }}
            </generic-button>
          </div>
          <div
            #chartScroll
            class="timeline__chart-scroll"
            [class.timeline__chart-scroll--dragging]="chartDragging()"
            role="region"
            tabindex="0"
            [attr.aria-label]="'evidencePanel.timeline.overviewLabel' | t"
            aria-describedby="evidence-chart-interaction-help"
            (scroll)="updateChartScroll()"
            (keydown)="onChartKeydown($event)"
            (wheel)="onChartWheel($event)"
            (pointerdown)="startChartDrag($event)"
            (pointermove)="moveChartDrag($event)"
            (pointerup)="stopChartDrag($event)"
            (pointercancel)="stopChartDrag($event)"
            (lostpointercapture)="chartDragging.set(false)"
          >
            <div
              class="timeline__chart"
              [style.width.px]="timelineTrackWidth()"
              [style.min-width.px]="timelineTrackWidth()"
            >
              @for (tick of timelineTicks(); track tick.key) {
                <span
                  class="timeline__tick"
                  [class.timeline__tick--start]="tick.edge === 'start'"
                  [class.timeline__tick--end]="tick.edge === 'end'"
                  [style.left.%]="tick.position"
                  aria-hidden="true"
                >
                  <b>{{ tick.label }}</b>
                </span>
              }
              @for (band of sessionBands(); track band.key) {
                <span
                  class="timeline__band"
                  [style.left.%]="band.position"
                  [style.width.%]="band.width"
                >
                  {{ band.label }}
                </span>
              }
              <div class="timeline__axis" aria-hidden="true"></div>
              @for (band of gapBands(); track band.key) {
                <button
                  type="button"
                  class="timeline__gap-band"
                  [class.timeline__gap-band--unexplained]="band.unexplained"
                  [style.left.%]="band.position"
                  [style.width.%]="band.width"
                  [attr.aria-label]="band.ariaLabel"
                  [attr.aria-current]="selectedTimelineRow() === band.rowIndex ? 'true' : null"
                  (click)="scrollToRow(band.rowIndex)"
                >
                  <span class="timeline__gap-band-label">{{ band.label }}</span>
                  <span class="timeline__gap-band-label timeline__gap-band-label--short">
                    {{ band.shortLabel }}
                  </span>
                </button>
              }
              @for (dot of chartMarkers(); track dot.key) {
                <button
                  type="button"
                  class="timeline__dot"
                  [class.timeline__dot--selected]="dot.selected"
                  [class.timeline__dot--highlighted]="dot.highlighted"
                  [class.timeline__dot--cluster]="dot.count > 1"
                  [attr.data-category]="dot.category || null"
                  [style.left.%]="dot.position"
                  [attr.aria-label]="dot.ariaLabel"
                  [attr.aria-current]="dot.selected ? 'true' : null"
                  (click)="scrollToRow(dot.rowIndex)"
                >
                  <i class="timeline__dot-mark" aria-hidden="true">
                    @if (dot.count > 1) {
                      <generic-icon name="more-vertical" [size]="12" />
                    }
                  </i>
                  @if (dot.count > 1) {
                    <i class="timeline__dot-count" aria-hidden="true">×{{ dot.count }}</i>
                  }
                </button>
              }
            </div>
          </div>
        } @else {
          <p class="timeline__empty">{{ 'evidencePanel.timeline.overviewEmpty' | t }}</p>
        }
      </section>
    </generic-card>

    <div class="timeline__work">
      <generic-card padding="none" class="timeline__events">
        <div class="timeline__list-col" #listCol>
          <div
            class="timeline__filters"
            role="search"
            [attr.aria-label]="'evidencePanel.timeline.search.label' | t"
          >
            <generic-search-field
              [label]="'evidencePanel.timeline.search.label' | t"
              [placeholder]="'evidencePanel.timeline.search.placeholder' | t"
              [clearLabel]="'evidencePanel.timeline.search.clear' | t"
              size="sm"
              [(value)]="query"
            />
            <generic-filter-chips
              [label]="'evidencePanel.timeline.categories.label' | t"
              [options]="categoryOptions()"
              [value]="[category()]"
              (valueChange)="onCategory($event)"
            />
            @if (subfilterOptions().length > 0) {
              <div class="timeline__subfilters" [attr.data-category]="category()">
                <generic-text class="timeline__subfilters-caption" [muted]="false">
                  {{ subfilterCaption() }}
                  @if (subfilterHint(); as hint) {
                    <span class="timeline__subfilters-hint">· {{ hint }}</span>
                  }
                </generic-text>
                <generic-filter-chips
                  [label]="subfilterCaption()"
                  [options]="subfilterOptions()"
                  [multiple]="true"
                  [value]="subfilter()"
                  (valueChange)="onSubfilter($event)"
                />
              </div>
            }
            <generic-switch
              [label]="'evidencePanel.timeline.technical.label' | t"
              [hint]="technicalHint()"
              [(checked)]="showTechnical"
            />
            <generic-switch
              [label]="'evidencePanel.timeline.grouping.label' | t"
              [hint]="'evidencePanel.timeline.grouping.hint' | t"
              [(checked)]="groupActions"
            />
          </div>
          @if (rows().length === 0 && !loading()) {
            <div class="timeline__list-empty">
              @if (query() || category() !== 'all' || subfilter().length > 0) {
                <generic-empty-state
                  [title]="'common.states.filtered.title' | t"
                  [description]="'common.states.filtered.description' | t"
                >
                  <generic-button action variant="ghost" size="sm" (click)="clearFilters()">
                    {{ 'common.actions.clearFilters' | t }}
                  </generic-button>
                </generic-empty-state>
              } @else {
                <generic-empty-state
                  [title]="'evidencePanel.timeline.overviewEmpty' | t"
                  description=""
                />
              }
            </div>
          }
          <cdk-virtual-scroll-viewport
            #viewport
            [itemSize]="rowHeight()"
            [style.--timeline-row-height]="rowHeight() + 'px'"
            [style.--timeline-content-height]="viewportContentHeight() + 'px'"
            class="timeline__viewport"
            [hidden]="rows().length === 0"
            tabindex="0"
            [attr.aria-label]="'evidencePanel.timeline.eventsTitle' | t"
            [attr.aria-busy]="loading()"
            (scrolledIndexChange)="onScrolledIndex($event)"
          >
            <div
              *cdkVirtualFor="let row of rows(); let index = index; trackBy: trackRow"
              class="timeline__row"
              [attr.data-category]="row.kind === 'item' ? trailCategory(row.item.type) : null"
              [class.timeline__row--narrow]="narrow()"
              [class.timeline__row--gap]="row.kind === 'gap'"
              [class.timeline__row--selected]="isRowSelected(index, row)"
              [class.timeline__row--highlighted]="
                row.kind === 'item' && isRowHighlighted(row.item.eventId)
              "
              [class.timeline__row--flagged]="row.kind === 'item' && rowFlags(row) > 0"
              [class.timeline__row--member]="row.kind === 'item' && row.entry?.depth === 1"
              [class.timeline__row--turn]="row.kind === 'item' && !!row.entry?.turn"
            >
              <button
                type="button"
                class="timeline__row-hit"
                [attr.aria-current]="isRowSelected(index, row) ? 'true' : null"
                [attr.aria-label]="rowAccessibleName(row)"
                (click)="selectRow(index, row.kind === 'item' ? row.item : undefined)"
              >
                @if (row.kind === 'gap') {
                  <span class="timeline__symbol timeline__symbol--gap" aria-hidden="true">
                    <generic-icon name="clock" [size]="16" />
                  </span>
                  <span class="timeline__summary">
                    <span class="timeline__subject">{{ gapTitle(row.gap) }}</span>
                    <span class="timeline__qualifier">
                      <span class="timeline__qualifier-text">{{ gapWindow(row.gap) }}</span>
                    </span>
                  </span>
                  @if (row.gap.fromAt) {
                    <time class="timeline__time" [attr.datetime]="row.gap.fromAt">
                      {{ time(row.gap.fromAt) }}
                    </time>
                  }
                } @else {
                  <span
                    class="timeline__symbol"
                    [attr.data-category]="trailCategory(row.item.type)"
                    aria-hidden="true"
                  >
                    <generic-icon [name]="rowIcon(row.item.type)" [size]="16" />
                  </span>
                  <span class="timeline__summary">
                    <span class="timeline__subject">{{ entrySubject(row) }}</span>
                    @if (entryKind(row) || entryQualifier(row) || rowFlags(row) > 0) {
                      <span class="timeline__qualifier">
                        @if (entryKind(row) || entryQualifier(row)) {
                          <span class="timeline__qualifier-text">
                            @if (entryKind(row); as kind) {
                              <span class="timeline__kind">{{ kind }}</span>
                            }
                            @if (entryQualifier(row); as qualifier) {
                              <span>{{ qualifier }}</span>
                            }
                          </span>
                        }
                        @if (rowFlags(row) > 0) {
                          <span class="timeline__flag">
                            {{ flagCountLabel(rowFlags(row)) }}
                          </span>
                        }
                      </span>
                    }
                  </span>
                  <time class="timeline__time" [attr.datetime]="row.item.serverTs">
                    {{ time(row.item.serverTs) }}
                  </time>
                }
              </button>
            </div>
          </cdk-virtual-scroll-viewport>
          <p class="timeline__list-foot">
            <span class="timeline__count" role="status">{{ loadedMessage() }}</span>
            <span>{{ 'evidencePanel.timeline.chronological' | t }}</span>
          </p>
          @if (pageFailed() || loading() || hasMore()) {
            <div class="timeline__pager">
              @if (pageFailed()) {
                <generic-callout
                  tone="danger"
                  density="compact"
                  [title]="'evidencePanel.timeline.paging.failedTitle' | t"
                >
                  <generic-text [muted]="false">
                    {{ 'evidencePanel.timeline.paging.failedDescription' | t }}
                  </generic-text>
                </generic-callout>
                <generic-button variant="ghost" size="sm" (click)="retryPage.emit()">
                  {{ 'evidencePanel.retry' | t }}
                </generic-button>
              } @else if (loading()) {
                <generic-spinner size="sm" [label]="'evidencePanel.timeline.paging.loading' | t" />
              } @else if (hasMore()) {
                <generic-button variant="ghost" size="sm" (click)="loadMore.emit()">
                  {{ 'evidencePanel.timeline.paging.loadMore' | t }}
                </generic-button>
              }
            </div>
          }
        </div>
      </generic-card>

      <div class="timeline__inspector">
        <generic-card
          padding="none"
          class="timeline__inspector-card"
          [attr.data-category]="inspectedCategory()"
        >
          <section
            #detailPane
            class="timeline__detail-pane"
            role="region"
            [attr.aria-label]="'evidencePanel.timeline.inspector.label' | t"
            tabindex="-1"
            (keydown.escape)="closeInspector()"
          >
            @if (inspectedItem(); as item) {
              <header class="timeline__detail-head">
                <div class="timeline__detail-heading">
                  @if (backTarget(); as back) {
                    <div class="timeline__detail-back">
                      <generic-button
                        variant="quiet"
                        size="sm"
                        data-testid="detail-back"
                        [ariaLabel]="
                          'evidencePanel.timeline.inspector.backTo'
                            | t: { subject: rowSubject(back) }
                        "
                        (click)="goBack()"
                      >
                        <generic-icon name="arrow-left" [size]="16" />
                        {{ 'evidencePanel.timeline.inspector.back' | t }}
                      </generic-button>
                    </div>
                  }
                  <p class="timeline__detail-kind">
                    <span
                      class="timeline__symbol timeline__symbol--small"
                      [attr.data-category]="trailCategory(item.type)"
                      aria-hidden="true"
                    >
                      <generic-icon [name]="rowIcon(item.type)" [size]="14" />
                    </span>
                    {{ eventName(item.type) }} ·
                    <time [attr.datetime]="item.serverTs">{{ timestamp(item.serverTs) }}</time>
                  </p>
                  <h4 id="evidence-inline-detail-title">{{ rowSubject(item) }}</h4>
                  <p class="timeline__detail-meta">
                    <app-confidence-label [compact]="true" [label]="item.confidence" />
                    @if (sessionName(item.sessionId); as session) {
                      <span>{{ session }}</span>
                    }
                  </p>
                </div>
                <div class="timeline__detail-actions">
                  <app-evidence-event-help
                    [type]="item.type"
                    [confidence]="item.confidence"
                    [helpId]="'event-help-' + item.eventId"
                  />
                  @if (item.recordKind !== 'TUTOR_INTERACTION') {
                    <generic-button
                      variant="secondary"
                      size="sm"
                      (click)="markRequested.emit(item)"
                    >
                      {{ 'evidencePanel.timeline.inspector.addMark' | t }}
                    </generic-button>
                  }
                  <generic-button
                    variant="ghost"
                    size="sm"
                    [ariaLabel]="'evidencePanel.timeline.inspector.close' | t"
                    (click)="closeInspector()"
                  >
                    {{ 'common.actions.close' | t }}
                  </generic-button>
                </div>
              </header>
              <div class="timeline__detail-body">
                @if (selectedItem()?.eventId === item.eventId) {
                  <app-evidence-event-detail
                    [embedded]="true"
                    [attemptId]="attemptId()"
                    [timelineItems]="items()"
                    (eventSelected)="openDetailById($event)"
                    (outputRequested)="openOutputOf($event)"
                    [item]="item"
                    [state]="detailState()"
                    [payload]="detailPayload()"
                    [showTurn]="grouped()"
                    [audit]="detailAudit()"
                    [flags]="flags()"
                    (closed)="closeDetail()"
                    (retry)="detailRetry.emit()"
                  />
                } @else if (detailActionState(item) !== 'unavailable') {
                  <div class="timeline__detail-open">
                    <p class="timeline__detail-note">
                      {{ 'evidencePanel.timeline.inspector.openHint' | t }}
                    </p>
                    <generic-button variant="secondary" size="sm" (click)="openDetail(item)">
                      {{ 'evidencePanel.detail.titleAvailable' | t }}
                    </generic-button>
                  </div>
                } @else {
                  <p class="timeline__detail-note">
                    {{ 'evidencePanel.timeline.inspector.unavailable' | t }}
                  </p>
                }
                @if (inspectedFolded().length > 0) {
                  <section
                    class="timeline__folded"
                    [attr.aria-label]="'evidencePanel.timeline.grouping.foldedTitle' | t"
                  >
                    <h5 class="timeline__folded-title">
                      {{ 'evidencePanel.timeline.grouping.foldedTitle' | t }}
                    </h5>
                    <app-evidence-linked-events
                      [eventIds]="inspectedFolded()"
                      [metadata]="items()"
                      (eventSelected)="openDetailById($event)"
                    />
                  </section>
                }
              </div>
            } @else if (inspectedGap(); as gap) {
              <header class="timeline__detail-head">
                <div class="timeline__detail-heading">
                  <p class="timeline__detail-kind">
                    {{ 'evidencePanel.timeline.gap.kind' | t }} · {{ gapWindow(gap) }}
                  </p>
                  <h4 id="evidence-inline-detail-title">{{ gapTitle(gap) }}</h4>
                </div>
                <div class="timeline__detail-actions">
                  <generic-button
                    variant="ghost"
                    size="sm"
                    [ariaLabel]="'evidencePanel.timeline.inspector.close' | t"
                    (click)="closeInspector()"
                  >
                    {{ 'common.actions.close' | t }}
                  </generic-button>
                </div>
              </header>
              <div class="timeline__detail-body">
                <app-evidence-gap-block [gap]="gap" />
              </div>
            } @else {
              <div class="timeline__detail-body">
                <generic-empty-state
                  [title]="'evidencePanel.timeline.inspector.emptyTitle' | t"
                  [description]="'evidencePanel.timeline.inspector.emptyDescription' | t"
                />
              </div>
            }
            @if (inspectedIndex() >= 0) {
              <footer class="timeline__detail-foot">
                <span class="timeline__detail-position">
                  {{
                    'evidencePanel.timeline.inspector.position'
                      | t: { position: inspectedIndex() + 1, total: rows().length }
                  }}
                </span>
                <div class="timeline__detail-nav">
                  <generic-button
                    variant="secondary"
                    size="sm"
                    [disabled]="inspectedIndex() <= 0"
                    (click)="step(-1)"
                  >
                    <generic-icon name="arrow-left" [size]="16" aria-hidden="true" />
                    {{ 'evidencePanel.timeline.inspector.previous' | t }}
                  </generic-button>
                  <generic-button
                    variant="primary"
                    size="sm"
                    [disabled]="inspectedIndex() >= rows().length - 1"
                    (click)="step(1)"
                  >
                    {{ 'evidencePanel.timeline.inspector.next' | t }}
                    <generic-icon name="arrow-right" [size]="16" aria-hidden="true" />
                  </generic-button>
                </div>
              </footer>
            }
          </section>
        </generic-card>
        <p class="timeline__note">
          <span>{{ 'evidencePanel.timeline.signalsNote' | t }}</span>
          <span>{{ 'evidencePanel.timeline.timeZone' | t: { zone: timeZone() } }}</span>
        </p>
      </div>
    </div>
  `,
  // Two sheets so each stays under the per-stylesheet budget.
  styles: [
    `
      :host {
        /* The kit's own line color, kept before the inspector card borrows the token. */
        --evidence-line: var(--border-subtle);
        display: grid;
        gap: var(--space-5);
        min-width: 0;
        container-type: inline-size;
      }
      /* The ruler: the whole attempt on one axis, sessions on top, the moments under it. */
      .timeline__overview {
        display: grid;
        gap: var(--space-2);
        min-width: 0;
      }
      /* One identity color per trail filter, from the screen palette; the kit tones stand in
       when the host does not provide it. Text never wears these colors, only marks do. */
      [data-category='files'] {
        --category: var(--evidence-sky, var(--tpi-primary));
      }
      [data-category='ai'] {
        --category: var(--evidence-pink, var(--tpi-secondary));
      }
      [data-category='terminal'] {
        --category: var(--evidence-lime, var(--tpi-success));
      }
      [data-category='other'] {
        --category: var(--evidence-orange, var(--tpi-warning));
      }
      .timeline__legend {
        display: flex;
        flex-wrap: wrap;
        gap: var(--space-1) var(--space-4);
        margin: 0;
        padding: 0;
        list-style: none;
        color: var(--tpi-text-secondary);
        font-size: var(--fs-small);
      }
      .timeline__legend li {
        display: inline-flex;
        align-items: center;
        gap: var(--space-2);
      }
      .timeline__swatch {
        width: 0.625rem;
        height: 0.625rem;
        border-radius: 50%;
        background: var(--category);
        box-shadow: 0 0 0 1px color-mix(in srgb, var(--category) 50%, var(--tpi-text));
      }
      .timeline__zoom {
        display: flex;
        flex-wrap: wrap;
        justify-content: flex-end;
        align-items: center;
        gap: var(--space-1);
      }
      .timeline__zoom-icon {
        width: 1rem;
        height: 1rem;
        fill: none;
        stroke: currentColor;
        stroke-width: 2;
        stroke-linecap: round;
        stroke-linejoin: round;
      }
      .timeline__zoom-value {
        min-width: 2.5rem;
        text-align: center;
        font-variant-numeric: tabular-nums;
        font-size: var(--fs-small);
        color: var(--tpi-text-secondary);
      }
      /* A long history slides side to side; the strip under the chart is kept for
       the scrollbar, so showing it never makes the card taller. */
      .timeline__chart-scroll {
        --timeline-chart-height: 6.5rem;
        height: calc(var(--timeline-chart-height) + 0.75rem);
        overflow-x: auto;
        overflow-y: hidden;
        overscroll-behavior-inline: contain;
        scrollbar-width: thin;
        scrollbar-color: var(--tpi-border) var(--tpi-surface);
        cursor: grab;
      }
      .timeline__chart-scroll--dragging {
        cursor: grabbing;
        user-select: none;
      }
      .timeline__chart-scroll:focus-visible {
        outline: 2px solid var(--tpi-primary);
        outline-offset: 2px;
      }
      .timeline__chart {
        position: relative;
        width: calc(100% - 2rem);
        height: var(--timeline-chart-height);
        margin-inline: var(--space-4);
      }
      .timeline__tick {
        position: absolute;
        top: 2rem;
        bottom: 1.25rem;
        width: 1px;
        background: color-mix(in srgb, var(--tpi-border) 45%, transparent);
      }
      .timeline__tick b {
        position: absolute;
        bottom: -1.25rem;
        left: 0;
        transform: translateX(-50%);
        font-family: var(--font-mono);
        font-size: var(--fs-micro);
        font-weight: 400;
        font-variant-numeric: tabular-nums;
        color: var(--tpi-text-secondary);
        white-space: nowrap;
      }
      .timeline__tick--start b {
        transform: none;
      }
      .timeline__tick--end b {
        transform: translateX(-100%);
      }
      .timeline__band {
        position: absolute;
        top: 0;
        height: 1.5rem;
        padding: 0 var(--space-2);
        overflow: hidden;
        border-radius: var(--radius-control);
        background: color-mix(in srgb, var(--tpi-primary) 10%, var(--tpi-surface));
        color: var(--tpi-text-secondary);
        font-size: var(--fs-micro);
        line-height: 1.5rem;
        text-overflow: ellipsis;
        white-space: nowrap;
      }
      .timeline__axis {
        position: absolute;
        top: 3.375rem;
        right: 0;
        left: 0;
        height: 3px;
        border-radius: var(--radius-pill);
        background: color-mix(in srgb, var(--tpi-primary) 25%, var(--tpi-border));
      }
      /* A break is information: dashed and blue. An unexplained silence is the one
       to look at: solid amber. The label tells them apart too, never colour alone. */
      .timeline__gap-band {
        position: absolute;
        top: 2.625rem;
        height: 1.5rem;
        padding: 0 var(--space-1);
        overflow: hidden;
        border: 1px dashed var(--tpi-primary);
        border-radius: var(--radius-control);
        background: color-mix(in srgb, var(--tpi-primary) 10%, var(--tpi-surface));
        color: var(--accent-primary-text);
        container-type: inline-size;
        font-size: var(--fs-micro);
        font-weight: 600;
        line-height: 1.375rem;
        text-align: center;
        white-space: nowrap;
        cursor: pointer;
      }
      .timeline__gap-band-label {
        display: inline-block;
        max-width: 100%;
        overflow: hidden;
        text-overflow: ellipsis;
      }
      .timeline__gap-band-label--short {
        display: none;
      }
      @container (max-width: 9rem) {
        .timeline__gap-band-label--short {
          display: inline-block;
        }
        .timeline__gap-band-label:not(.timeline__gap-band-label--short) {
          display: none;
        }
      }
      .timeline__gap-band--unexplained {
        border-style: solid;
        border-color: var(--tpi-warning);
        background: color-mix(in srgb, var(--tpi-warning) 16%, var(--tpi-surface));
        color: var(--tpi-text);
      }
      .timeline__gap-band:focus-visible {
        outline: 2px solid var(--tpi-primary);
        outline-offset: 2px;
      }
      .timeline__gap-band[aria-current='true'] {
        box-shadow:
          0 0 0 2px var(--tpi-surface),
          0 0 0 4px var(--tpi-warning);
      }
      /* Each moment is a dot on the axis; the hit target is larger than the mark. */
      .timeline__dot {
        position: absolute;
        top: 2.375rem;
        display: grid;
        place-items: center;
        width: 2rem;
        height: 2.25rem;
        margin-left: -1rem;
        padding: 0;
        border: 0;
        background: transparent;
        cursor: pointer;
      }
      .timeline__dot-mark {
        display: grid;
        place-items: center;
        width: 0.875rem;
        height: 0.875rem;
        border: 2px solid var(--tpi-surface);
        border-radius: 50%;
        background: var(--category, var(--tpi-text-secondary));
        box-shadow: 0 0 0 1px
          color-mix(in srgb, var(--category, var(--tpi-text-secondary)) 50%, var(--tpi-text));
        color: var(--tpi-text);
        transition:
          transform var(--duration-fast) var(--ease-out),
          background-color var(--duration-fast) var(--ease-out);
      }
      .timeline__dot--cluster .timeline__dot-mark {
        width: 1.125rem;
        height: 1.125rem;
        border-radius: var(--radius-control);
      }
      .timeline__dot-count {
        position: absolute;
        top: 2.25rem;
        font-family: var(--font-mono);
        font-size: var(--fs-micro);
        font-style: normal;
        color: var(--tpi-text-secondary);
      }
      .timeline__dot:hover .timeline__dot-mark {
        transform: scale(1.2);
      }
      .timeline__dot--selected .timeline__dot-mark {
        box-shadow:
          0 0 0 2px var(--tpi-surface),
          0 0 0 4px color-mix(in srgb, var(--category, var(--tpi-primary)) 60%, var(--tpi-text));
        transform: scale(1.35);
      }
      .timeline__dot--highlighted .timeline__dot-mark {
        outline: 2px dashed var(--tpi-warning);
        outline-offset: 3px;
      }
      .timeline__dot:focus-visible {
        outline: 2px solid var(--tpi-primary);
        outline-offset: 2px;
      }
      .timeline__empty {
        margin: 0;
        color: var(--tpi-text-secondary);
      }
    `,
    `
      /* Master-detail: the sequence on the left leads to the evidence on the right. */
      .timeline__work {
        display: grid;
        grid-template-columns: minmax(18rem, 22rem) minmax(0, 1fr);
        gap: var(--space-5);
        align-items: start;
      }
      .timeline__list-col {
        display: flex;
        flex-direction: column;
        min-width: 0;
      }
      .timeline__filters {
        display: grid;
        gap: var(--space-3);
        padding: var(--space-4);
        border-bottom: 1px solid var(--tpi-border);
      }
      /* The subfilters hang from their category: its color and its name, so a chip never reads alone. */
      .timeline__subfilters {
        display: grid;
        gap: var(--space-2);
        padding-inline-start: var(--space-3);
        border-inline-start: 3px solid var(--category, var(--tpi-border));
      }
      .timeline__subfilters-caption {
        font-weight: 600;
      }
      .timeline__subfilters-hint {
        font-weight: 400;
        color: var(--tpi-text-secondary);
      }
      .timeline__list-empty {
        padding: var(--space-4);
      }
      .timeline__viewport {
        height: min(60vh, 32rem, var(--timeline-content-height));
        min-height: min(16rem, var(--timeline-content-height));
        /* The list scrolls itself: reaching its end must never drag the page along. */
        overscroll-behavior: contain;
      }
      .timeline__viewport[hidden] {
        display: none;
      }
      .timeline__viewport:focus-visible {
        outline: 2px solid var(--tpi-primary);
        outline-offset: -2px;
      }
      .timeline__row {
        height: var(--timeline-row-height, 68px);
        box-sizing: border-box;
        display: flex;
        border-bottom: 1px solid color-mix(in srgb, var(--tpi-border) 40%, transparent);
        background: var(--tpi-surface);
        /* A guard: miscalculated content clips inside its row, never over the next one. */
        overflow: hidden;
      }
      /* The rows of an open agent turn hang from its request. */
      .timeline__row--member .timeline__row-hit {
        padding-inline-start: calc(var(--space-4) + 1.75rem);
      }
      .timeline__folded {
        margin-top: var(--space-3);
        padding-top: var(--space-3);
        border-top: 1px solid var(--evidence-line, var(--tpi-border));
      }
      .timeline__folded-title {
        margin: 0 0 var(--space-2);
        font-size: var(--fs-small);
        font-weight: 600;
      }
      /* The whole row is the selection control: it opens the evidence beside the list. */
      .timeline__row-hit {
        display: flex;
        flex: 1 1 auto;
        align-items: center;
        gap: var(--space-3);
        min-width: 0;
        padding: var(--space-3) var(--space-4);
        border: 0;
        background: transparent;
        color: inherit;
        font: inherit;
        text-align: start;
        cursor: pointer;
        transition: background-color var(--duration-fast) var(--ease-out);
      }
      .timeline__row-hit:hover {
        background: color-mix(in srgb, var(--tpi-primary) 6%, var(--tpi-surface));
      }
      .timeline__row-hit:focus-visible {
        outline: 2px solid var(--tpi-primary);
        outline-offset: -2px;
      }
      /* The picked row wears its kind's color, the same one that frames the evidence beside it. */
      .timeline__row--selected .timeline__row-hit {
        background: color-mix(in srgb, var(--category, var(--tpi-primary)) 16%, var(--tpi-surface));
        box-shadow: inset 3px 0 0
          color-mix(in srgb, var(--category, var(--tpi-primary)) 70%, var(--tpi-text));
        cursor: default;
      }
      /* The inspector is framed in the color of the fact it shows, through the kit's line token;
       inside, the kit components get their own line color back. */
      .timeline__inspector-card[data-category] {
        --border-subtle: color-mix(in srgb, var(--category) 70%, var(--tpi-text));
      }
      .timeline__inspector-card .timeline__detail-pane {
        --border-subtle: var(--evidence-line);
      }
      .timeline__inspector-card[data-category] .timeline__detail-head {
        background: color-mix(in srgb, var(--category) 10%, var(--tpi-surface));
      }
      /* Dashed frame: the shape, not only the warning colour, tells it apart from the selection. */
      .timeline__row--highlighted,
      .timeline__row--flagged {
        outline: 2px dashed var(--tpi-warning);
        outline-offset: -3px;
      }
      .timeline__symbol {
        display: grid;
        flex: none;
        place-items: center;
        width: 2rem;
        height: 2rem;
        border-radius: var(--radius-control);
        /* A tint of the identity color, with the glyph mixed toward the text so it reads in both themes. */
        background: color-mix(in srgb, var(--category, var(--tpi-border)) 22%, var(--tpi-surface));
        color: color-mix(in srgb, var(--category, var(--tpi-text-secondary)) 50%, var(--tpi-text));
      }
      .timeline__symbol--small {
        display: inline-grid;
        width: 1.5rem;
        height: 1.5rem;
      }
      .timeline__symbol--gap {
        background: color-mix(in srgb, var(--tpi-warning) 16%, var(--tpi-surface));
        color: var(--tpi-text);
      }
      .timeline__summary {
        display: grid;
        flex: 1 1 auto;
        gap: var(--space-1);
        min-width: 0;
      }
      .timeline__subject,
      .timeline__qualifier-text {
        overflow: hidden;
        text-overflow: ellipsis;
        white-space: nowrap;
      }
      .timeline__subject {
        font-family: var(--font-ui);
        font-size: var(--fs-ui);
        font-weight: 600;
        color: var(--tpi-text);
      }
      /* The signal chip shares the qualifier line, so a flagged row needs no third line: the text
       gives way with an ellipsis and the chip keeps its whole label. */
      .timeline__qualifier {
        display: flex;
        align-items: center;
        gap: var(--space-2);
        min-width: 0;
        font-size: var(--fs-small);
        color: var(--tpi-text-secondary);
      }
      .timeline__qualifier-text {
        min-width: 0;
      }
      .timeline__kind::after {
        content: ' · ';
      }
      .timeline__kind:last-child::after {
        content: none;
      }
      .timeline__flag {
        flex: none;
        padding: 0 var(--space-2);
        border: 1px dashed var(--tpi-warning);
        border-radius: var(--radius-pill);
        font-size: var(--fs-micro);
        color: var(--tpi-text);
      }
      .timeline__time {
        flex: none;
        align-self: start;
        padding-top: var(--space-1);
        font-family: var(--font-mono);
        font-size: var(--fs-micro);
        font-variant-numeric: tabular-nums;
        color: var(--tpi-text-secondary);
        white-space: nowrap;
      }
      .timeline__list-foot {
        display: flex;
        flex-wrap: wrap;
        justify-content: space-between;
        gap: var(--space-1) var(--space-3);
        margin: 0;
        padding: var(--space-3) var(--space-4);
        border-top: 1px solid var(--tpi-border);
        background: var(--bg-surface-alt);
        font-size: var(--fs-micro);
        color: var(--tpi-text-secondary);
      }
      .timeline__pager {
        display: flex;
        flex-wrap: wrap;
        gap: var(--space-2);
        align-items: center;
        justify-content: center;
        padding: var(--space-3) var(--space-4);
      }
      /* The evidence stays in view while the reader walks the list. */
      .timeline__inspector {
        position: sticky;
        top: calc(var(--shell-header-height, 0px) + var(--space-4));
        display: grid;
        gap: var(--space-3);
        min-width: 0;
      }
      .timeline__detail-pane {
        display: flex;
        flex-direction: column;
        min-width: 0;
        max-height: calc(100dvh - var(--shell-header-height, 0px) - 6rem);
      }
      .timeline__detail-pane:focus-visible {
        outline: 2px solid var(--tpi-primary);
        outline-offset: -2px;
      }
      .timeline__detail-head {
        display: flex;
        flex-wrap: wrap;
        align-items: flex-start;
        justify-content: space-between;
        gap: var(--space-3) var(--space-4);
        padding: var(--space-5);
        border-bottom: 1px solid var(--tpi-border);
      }
      .timeline__detail-heading {
        display: grid;
        gap: var(--space-2);
        min-width: 0;
      }
      .timeline__detail-back {
        justify-self: start;
      }
      .timeline__detail-kind,
      .timeline__detail-meta {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-1) var(--space-2);
        margin: 0;
        font-size: var(--fs-small);
        color: var(--tpi-text-secondary);
      }
      .timeline__detail-kind time {
        font-family: var(--font-mono);
        font-variant-numeric: tabular-nums;
      }
      .timeline__detail-head h4 {
        margin: 0;
        font-family: var(--font-ui);
        font-size: var(--fs-h2);
        line-height: 1.3;
        overflow-wrap: anywhere;
        text-wrap: balance;
      }
      .timeline__detail-actions {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-2);
      }
      .timeline__detail-body {
        flex: 1;
        min-height: 0;
        overflow: auto;
        overscroll-behavior: contain;
        scrollbar-color: var(--tpi-border) var(--tpi-surface);
        padding: var(--space-5);
      }
      .timeline__detail-open {
        display: grid;
        justify-items: start;
        gap: var(--space-3);
      }
      .timeline__detail-note {
        max-width: 65ch;
        margin: 0;
        color: var(--tpi-text-secondary);
      }
      .timeline__detail-foot {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        justify-content: space-between;
        gap: var(--space-3);
        padding: var(--space-4) var(--space-5);
        border-top: 1px solid var(--tpi-border);
        background: var(--bg-surface-alt);
      }
      .timeline__detail-position {
        font-size: var(--fs-small);
        font-variant-numeric: tabular-nums;
        color: var(--tpi-text-secondary);
      }
      .timeline__detail-nav {
        display: flex;
        flex-wrap: wrap;
        gap: var(--space-2);
      }
      .timeline__note {
        display: flex;
        flex-wrap: wrap;
        justify-content: space-between;
        gap: var(--space-1) var(--space-4);
        margin: 0;
        font-size: var(--fs-micro);
        color: var(--tpi-text-secondary);
      }
      @container (width <= 48rem) {
        .timeline__work {
          grid-template-columns: minmax(0, 1fr);
        }
        .timeline__inspector {
          position: static;
        }
        .timeline__detail-pane {
          max-height: none;
        }
      }
      @media (prefers-reduced-motion: reduce) {
        .timeline__dot-mark,
        .timeline__row-hit {
          transition: none;
        }
        .timeline__dot:hover .timeline__dot-mark {
          transform: none;
        }
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceTimelineComponent {
  private readonly systemSettings = inject(SystemSettingsService);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);

  /** The accumulated items of the timeline. */
  readonly items = input.required<readonly TimelineItem[]>();
  /** The question that opened each AI turn, by turn id, to name the row of the turn. */
  readonly turnQuestions = input<ReadonlyMap<string, string>>(new Map());

  /** The gaps of the attempt, interleaved between the events (DSH-003). */
  readonly gaps = input<readonly EvidenceGap[]>([]);
  /** The sessions of the attempt: their start tells the starter being loaded from the work. */
  readonly sessions = input<readonly EvidenceSession[]>([]);

  /** The active type filter. */
  readonly typeFilter = input<string | null>(null);
  readonly typeSelections = input<readonly string[]>([]);
  readonly groupSelections = input<readonly EvidenceGroup[]>([]);
  readonly timeRange = input<EvidenceTelemetryRange | null>(null);
  /** Positive-count types from the range-wide projection, independent of filtered pages. */
  readonly availableTypes = input<readonly string[] | null>(null);
  readonly recordedTypes = computed(() =>
    [...new Set(this.availableTypes() ?? this.items().map(item => item.type))].filter(
      type => type !== 'TUTOR_INTERACTION',
    ),
  );

  /** Filters the accumulated pages without discarding the server cursor. */
  readonly groupFilter = computed(() => this.groupSelections()[0] ?? '');
  readonly visibleItems = computed(() => {
    const groups = this.groupSelections();
    const types = this.typeSelections();
    const range = this.timeRange();
    const query = this.normalizedQuery();
    const hideTechnical = !this.showTechnical() && !types.length;
    return this.items().filter(
      item =>
        !(hideTechnical && isTechnicalEvent(item, this.sessionStarts())) &&
        (!groups.length || groups.includes(this.eventGroup(item.type))) &&
        (!types.length || types.includes(item.type)) &&
        (!range ||
          (Date.parse(item.serverTs) >= Date.parse(range.fromTs) &&
            Date.parse(item.serverTs) < Date.parse(range.toTs))) &&
        (!query || this.searchText(item).includes(query)),
    );
  });

  /**
   * Capture bookkeeping (heartbeats, snapshots, automatic pushes) is hidden unless the professor asks for
   * it or narrows the list to a type, so an explicit choice is never emptied by this rule.
   */
  readonly showTechnical = signal(false);
  private readonly sessionStarts = computed<SessionStarts>(
    () =>
      new Map(this.sessions().map(session => [session.sessionId, Date.parse(session.startedAt)])),
  );
  private readonly technicalCount = computed(
    () => this.items().filter(item => isTechnicalEvent(item, this.sessionStarts())).length,
  );
  readonly technicalHint = computed(() =>
    this.i18n.t(
      this.showTechnical()
        ? 'evidencePanel.timeline.technical.shown'
        : 'evidencePanel.timeline.technical.hidden',
      { count: this.technicalCount() },
    ),
  );

  /** Free text over the loaded rows; it narrows the view only, the server query stays the same. */
  readonly query = signal('');
  private readonly normalizedQuery = computed(() =>
    this.query().trim().toLocaleLowerCase(this.i18n.locale()),
  );
  private searchText(item: TimelineItem): string {
    return [this.rowSubject(item), this.eventName(item.type), this.rowQualifier(item)]
      .join(' ')
      .toLocaleLowerCase(this.i18n.locale());
  }

  /**
   * The trail filter shown as active. It follows the professor's own choice and falls back to
   * "all" when the selection is cleared, or to none when a chart or signal narrows the list.
   */
  readonly category = linkedSignal<readonly string[], string>({
    source: this.typeSelections,
    computation: (types, previous) =>
      types.length ? (previous && previous.value !== 'all' ? previous.value : '') : 'all',
  });
  readonly categoryOptions = computed<GenericFilterChipOption[]>(() => {
    this.i18n.lang();
    return ['all', ...EVIDENCE_TRAIL_CATEGORIES].map(value => ({
      value,
      label: this.i18n.t(`evidencePanel.timeline.categories.${value}`),
    }));
  });

  /** The color key above the chronology: one swatch per trail filter. */
  readonly categoryLegend = computed(() =>
    this.categoryOptions().filter(option => option.value !== 'all'),
  );

  /** The finer filters of the active category, such as the requests or the answers of the tutor. */
  private readonly subfilters = computed(() => {
    const category = EVIDENCE_TRAIL_CATEGORIES.find(item => item === this.category());
    return category ? timelineSubfilters(category, this.recordedTypes()) : [];
  });
  readonly subfilterOptions = computed<GenericFilterChipOption[]>(() => {
    this.i18n.lang();
    return this.subfilters().map(subfilter => ({
      value: subfilter.key,
      label: subfilter.byType
        ? this.eventName(subfilter.key)
        : this.i18n.t(`evidencePanel.timeline.subfilters.${subfilter.key}`),
    }));
  });
  /** The chosen finer filters; a new category starts with none. */
  readonly subfilter = linkedSignal<string, string[]>({
    source: this.category,
    computation: () => [],
  });

  /**
   * Whether one action of the agent is one row and an AI turn is the single row of its request. A finer
   * filter or a search shows the events one by one, so what the professor asked for is never hidden in a
   * group.
   */
  readonly groupActions = signal(true);
  protected readonly grouped = computed(
    () => this.groupActions() && this.subfilter().length === 0 && !this.normalizedQuery(),
  );

  onSubfilter(values: string[]): void {
    this.subfilter.set(values);
    const category = EVIDENCE_TRAIL_CATEGORIES.find(item => item === this.category());
    if (!category) return;
    const types = subfilterTypes(this.subfilters(), values);
    this.emitFilters([], types.length ? types : this.categoryTypes(category));
  }

  /** The visible name of the subfilters: the category they narrow, so a chip never reads alone. */
  readonly subfilterCaption = computed(() => {
    this.i18n.lang();
    return this.i18n.t('evidencePanel.timeline.subfilters.within', {
      category: this.i18n.t(`evidencePanel.timeline.categories.${this.category()}`),
    });
  });

  /** Under the tutor: whether a turn is one row or the events go one by one. */
  readonly subfilterHint = computed(() => {
    if (this.category() !== 'ai') return '';
    this.i18n.lang();
    return this.i18n.t(
      this.subfilter().length
        ? 'evidencePanel.timeline.subfilters.aiUngrouped'
        : 'evidencePanel.timeline.subfilters.aiGrouped',
    );
  });

  /** Every type a trail filter selects, recorded or not, so an empty filter shows nothing. */
  categoryTypes(category: EvidenceTrailCategory): readonly string[] {
    return [...new Set([...TIMELINE_TYPE_FILTERS, ...this.recordedTypes()])].filter(
      type => evidenceTrailCategory(type) === category,
    );
  }

  onCategory(values: readonly string[]): void {
    this.subfilter.set([]);
    const value = values[0] ?? 'all';
    const category = EVIDENCE_TRAIL_CATEGORIES.find(item => item === value);
    this.category.set(category ?? 'all');
    this.emitFilters([], category ? this.categoryTypes(category) : []);
  }

  /** Drops the search and the trail filter together, from the filtered empty state. */
  clearFilters(): void {
    this.query.set('');
    if (this.category() !== 'all' || this.subfilter().length > 0) this.onCategory(['all']);
  }

  trailCategory(type: string): EvidenceTrailCategory {
    return evidenceTrailCategory(type);
  }

  rowIcon(type: string): GenericIconName {
    return type === 'EDITOR_COPY' || type === 'EDITOR_PASTE'
      ? 'edit'
      : TRAIL_ICONS[evidenceTrailCategory(type)];
  }
  private eventGroup(type: string): EvidenceGroup {
    return evidenceEventGroup(type);
  }
  private emitFilters(groups: readonly EvidenceGroup[], types: readonly string[]): void {
    this.selectedTimelineRow.set(null);
    this.detailClosed.emit();
    this.viewport()?.scrollToIndex(0, 'auto');
    this.filtersChanged.emit({
      type: types.length === 1 ? types[0] : null,
      types,
      groups,
      confidence: this.confidenceFilter(),
    });
  }

  /** Aligns local group/scroll state with a chart query so old local filters cannot hide its rows. */
  showExternalSelection(): void {
    this.selectedTimelineRow.set(null);
    this.query.set('');
    this.category.set(this.typeSelections().length || this.groupSelections().length ? '' : 'all');
    this.viewport()?.scrollToIndex(0, 'auto');
  }

  /** Emitted when the professor asks to cite the inspected fact in a review mark. */
  readonly markRequested = output<TimelineItem>();

  /** The configured time zone, named under the evidence so every hour reads consistently. */
  readonly timeZone = computed(() => this.systemSettings.settings().timeZone);

  /**
   * The fact the inspector shows: the open detail, or else the selected row when it is a fact
   * without readable content. A gap row is shown by {@link inspectedGap} instead.
   */
  readonly inspectedItem = computed<TimelineItem | null>(() => {
    const open = this.selectedItem();
    if (open) return open;
    const row = this.selectedRow();
    return row?.kind === 'item' ? row.item : null;
  });
  /** The kind of the inspected fact, which colors the inspector's frame; none for a gap. */
  readonly inspectedCategory = computed(() => {
    const item = this.inspectedItem();
    return item ? evidenceTrailCategory(item.type) : null;
  });
  readonly inspectedGap = computed<EvidenceGap | null>(() => {
    if (this.selectedItem()) return null;
    const row = this.selectedRow();
    return row?.kind === 'gap' ? row.gap : null;
  });
  /** Position of the inspected row in the sequence, or -1 when nothing in it is inspected. */
  readonly inspectedIndex = computed(() => {
    const open = this.selectedItem();
    if (open) {
      return this.rows().findIndex(row => row.kind === 'item' && row.item.eventId === open.eventId);
    }
    return this.selectedRow() ? (this.selectedTimelineRow() ?? -1) : -1;
  });
  /**
   * The other events of the action the inspected fact belongs to: the proposal, resolution, command or
   * file change gathered in its row, or the row and its siblings when the fact itself was gathered.
   */
  readonly inspectedFolded = computed<readonly string[]>(() => {
    const item = this.inspectedItem();
    if (!item) return [];
    for (const row of this.rows()) {
      if (row.kind !== 'item' || !row.entry?.folded.length) continue;
      const events = entryEvents(row.entry);
      if (events.some(event => event.eventId === item.eventId)) {
        return events.filter(event => event.eventId !== item.eventId).map(event => event.eventId);
      }
    }
    return [];
  });
  private readonly selectedRow = computed<TimelineRow | null>(() => {
    const index = this.selectedTimelineRow();
    return index === null ? null : (this.rows()[index] ?? null);
  });

  isRowSelected(index: number, row: TimelineRow): boolean {
    const open = this.selectedItem();
    return open
      ? row.kind === 'item' && row.item.eventId === open.eventId
      : this.selectedTimelineRow() === index;
  }

  /** Walks the sequence from the inspector, one row at a time, gaps included. */
  step(direction: -1 | 1): void {
    const index = this.inspectedIndex() + direction;
    const row = this.rows()[index];
    if (!row) return;
    this.selectRow(index, row.kind === 'item' ? row.item : undefined);
    this.viewport()?.scrollToIndex(index, this.scrollBehavior());
  }

  /** Session numbers in the order the sessions first appear in the trail. */
  private readonly sessionNumbers = computed(() => {
    const numbers = new Map<string, number>();
    for (const row of this.rows()) {
      if (row.kind === 'item' && row.item.sessionId && !numbers.has(row.item.sessionId)) {
        numbers.set(row.item.sessionId, numbers.size + 1);
      }
    }
    return numbers;
  });

  sessionName(sessionId: string): string {
    const number = this.sessionNumbers().get(sessionId);
    return number ? this.i18n.t('evidencePanel.summary.sessionNumber', { number }) : '';
  }

  gapTitle(gap: EvidenceGap): string {
    return this.i18n.t(
      gap.status === 'RECONCILED'
        ? 'evidencePanel.timeline.gap.reconciledTitle'
        : 'evidencePanel.timeline.gap.unexplainedTitle',
    );
  }

  /** The window of a gap: its hours when the wire reports them, else its sequence numbers. */
  gapWindow(gap: EvidenceGap): string {
    return gap.fromAt && gap.toAt
      ? `${this.time(gap.fromAt)}–${this.time(gap.toAt)}`
      : this.i18n.t('evidencePanel.timeline.gap.sequenceWindow', { from: gap.from, to: gap.to });
  }

  /** The row's name for assistive technology: what it is, how well it is proven and when. */
  rowAccessibleName(row: TimelineRow): string {
    return row.kind === 'gap'
      ? this.rowLabel(row)
      : `${this.rowLabel(row)} · ${this.timestamp(row.item.serverTs)}`;
  }

  time(value: string | null | undefined): string {
    return formatEvidenceTime(value, this.regionalFormat);
  }

  private scrollBehavior(): ScrollBehavior {
    return typeof window !== 'undefined' &&
      typeof window.matchMedia === 'function' &&
      window.matchMedia('(prefers-reduced-motion: reduce)').matches
      ? 'auto'
      : 'smooth';
  }

  /** A gap the container wants shown, kept until its row reaches the list. */
  private readonly gapTarget = signal<string | null>(null);

  /** Selects a gap row and scrolls the list to it, once the row is loaded. */
  revealGap(gap: EvidenceGap): void {
    this.gapTarget.set(this.trackRow(0, { kind: 'gap', gap }));
  }

  /**
   * Puts a row in the inspector for the container (a signal, a gap), without reporting it as
   * the professor's own pick and without reading any content.
   */
  private showRow(index: number): void {
    const row = this.rows()[index];
    const open = this.selectedItem();
    this.selectedTimelineRow.set(index);
    if (open && (row?.kind !== 'item' || row.item.eventId !== open.eventId)) {
      this.detailClosed.emit();
    }
  }

  /** The active confidence filter. */
  readonly confidenceFilter = input<ConfidenceLabel | null>(null);

  /** Whether a page is in flight. */
  readonly loading = input(false);

  /** Whether there are more pages to fetch. */
  readonly hasMore = input(false);

  /** Whether the last page request failed. */
  readonly pageFailed = input(false);

  /**
   * The event id to highlight and scroll to. The container sets it when a flag
   * is clicked (#6443); an effect below applies the highlight and scrolls once
   * the matching item is present in the loaded items.
   */
  readonly highlightEventId = input<string | null>(null);

  /** Emitted when a filter changes; the container resets the cursor. */
  readonly filtersChanged = output<{
    type: string | null;
    confidence: ConfidenceLabel | null;
    types?: readonly string[];
    groups?: readonly EvidenceGroup[];
  }>();

  /** Emitted when the user asks for the next page (scroll or button). */
  readonly loadMore = output<void>();

  /** Emitted when the user retries a failed page. */
  readonly retryPage = output<void>();

  /**
   * Emitted when the professor asks for the detail of a fact (#6437). The
   * container selects the embedded detail and reads the payload on demand; the item
   * carries everything the panel needs to identify the fact.
   */
  readonly detailRequested = output<TimelineItem>();

  /**
   * Emitted when the professor picks a row in the list. The container drops any
   * signal highlight, so the flag mark never outlives the professor's own
   * navigation.
   */
  readonly rowSelected = output<void>();

  /** The fact whose detail is open beside the list, or null while none is open. */
  readonly selectedItem = input<TimelineItem | null>(null);

  /** The attempt of the timeline, so the open event can show the conversation of its turn. */
  readonly attemptId = input<string>();

  /** The detail state resolved by the container from the lazy payload read. */
  readonly detailState = input<EvidenceDetailState>('loading');

  /** The payload read of the open fact, or undefined while loading or failed. */
  readonly detailPayload = input<unknown>(undefined);

  /** The permitted erasure audit of the open fact, or null when absent. */
  readonly detailAudit = input<ErasureAuditPayload | null>(null);

  /** The signals of the attempt, so the open event can say why it was flagged. */
  readonly flags = input<readonly EvidenceFlag[]>([]);

  /** Emitted when the detail beside the list is closed. */
  readonly detailClosed = output<void>();

  /** Emitted when the professor retries a failed detail read. */
  readonly detailRetry = output<void>();

  /**
   * Emitted with an event a link of the open detail points at when it is not among the loaded rows, for the
   * page to read and open beside the list; `output` asks for the output of that command instead.
   */
  readonly referenceRequested = output<EvidenceReference>();

  private readonly detailPane = viewChild<ElementRef<HTMLElement>>('detailPane');
  private detailTrigger: HTMLElement | null = null;

  /**
   * The details opened from a link of another detail, oldest first: each step remembers the fact it left
   * and the event it went to, so the inspector can offer to go back while it still shows that event.
   */
  private readonly detailTrail = signal<readonly DetailStep[]>([]);

  /**
   * The fact to go back to: the one the inspector left by a link, while it shows where the link went (or,
   * when the page picks the target, anything but the fact it left).
   */
  readonly backTarget = computed<TimelineItem | null>(() => {
    const last = this.detailTrail().at(-1);
    const shown = this.inspectedItem()?.eventId;
    if (!last || !shown) return null;
    const there = last.to === null ? shown !== last.from.eventId : shown === last.to;
    return there ? last.from : null;
  });

  /** Opens the detail of a fact the professor picked: a new start, so nothing is left to go back to. */
  openDetail(item: TimelineItem): void {
    this.detailTrail.set([]);
    this.showDetail(item);
  }

  /** Goes back to the fact the open detail was reached from. */
  goBack(): void {
    const last = this.detailTrail().at(-1);
    if (!last) return;
    this.detailTrail.update(trail => trail.slice(0, -1));
    this.showDetail(last.from);
  }

  private showDetail(item: TimelineItem): void {
    this.detailTrigger =
      document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const index = this.rows().findIndex(
      row => row.kind === 'item' && row.item.eventId === item.eventId,
    );
    if (index >= 0) this.selectedTimelineRow.set(index);
    this.detailRequested.emit(item);
  }

  /**
   * Opens the event a link of the open detail points at, remembering the fact it leaves so the inspector
   * offers to go back. An event that is not loaded is asked to the page, which finds it in the process.
   */
  openDetailById(eventId: string): void {
    const from = this.inspectedItem();
    if (from && from.eventId !== eventId) {
      this.detailTrail.update(trail => [...trail, { from, to: eventId }]);
    }
    const target = this.items().find(entry => entry.eventId === eventId);
    if (target) {
      this.showDetail(target);
    } else {
      this.referenceRequested.emit({ eventId });
    }
  }

  /**
   * Opens the output of a command of a turn: its first chunk among the loaded rows, or else the page reads
   * it, so the list and its filters stay as they are and the inspector offers to go back to the turn.
   * @param commandEventId the `PTY_COMMAND` whose output was asked for
   */
  openOutputOf(commandEventId: string): void {
    const chunk = commandOutputCandidates(this.items(), commandEventId)[0];
    if (chunk) {
      this.openDetailById(chunk);
      return;
    }
    const from = this.inspectedItem();
    if (from) this.detailTrail.update(trail => [...trail, { from, to: null }]);
    this.referenceRequested.emit({ eventId: commandEventId, output: true });
  }

  /** Empties the inspector: no row stays picked and any open detail closes. */
  closeInspector(): void {
    this.selectedTimelineRow.set(null);
    this.detailTrail.set([]);
    this.closeDetail();
  }

  closeDetail(): void {
    this.detailClosed.emit();
    requestAnimationFrame(() => {
      const target = this.detailTrigger?.isConnected
        ? this.detailTrigger
        : this.viewport()?.elementRef.nativeElement;
      target?.focus({ preventScroll: true });
      this.detailTrigger = null;
    });
  }

  private readonly destroyRef = inject(DestroyRef);

  /** The list column, measured to decide the row layout (see the constructor). */
  private readonly listCol = viewChild<ElementRef<HTMLElement>>('listCol');

  /** Whether the viewport is narrow enough for the wrapping, taller rows. */
  readonly narrow = signal(false);

  /** The marker row currently selected in the horizontal chronology. */
  readonly selectedTimelineRow = signal<number | null>(null);

  /** Responsive width that gives every event dot room to stay individually operable. */
  readonly minChartZoom = 0.5;
  readonly maxChartZoom = 32;
  readonly chartZoom = signal(1);
  readonly chartDragging = signal(false);
  private readonly chartViewportWidth = signal(0);
  private chartDrag: { pointerId: number; x: number; scrollLeft: number } | null = null;
  private readonly pendingChartScroll = signal<number | null>(null);
  readonly timelineTrackWidth = computed(() =>
    Math.ceil(
      Math.max(672, this.eventDots().length * 48, this.chartViewportWidth() - 40) *
        this.chartZoom(),
    ),
  );

  /** Zoom only the visual history, anchored under the pointer or at the viewport center. */
  zoomChart(factor: number, anchor?: number): void {
    const element = this.chartScroll()?.nativeElement;
    if (!element) return;
    const next = Math.max(
      this.minChartZoom,
      Math.min(this.maxChartZoom, this.chartZoom() * factor),
    );
    if (next === this.chartZoom()) return;
    const x = anchor ?? element.clientWidth / 2;
    const position =
      ((this.pendingChartScroll() ?? element.scrollLeft) + x - 20) / this.timelineTrackWidth();
    this.chartZoom.set(next);
    this.pendingChartScroll.set(
      Math.max(
        0,
        Math.min(
          this.timelineTrackWidth() + 40 - element.clientWidth,
          position * this.timelineTrackWidth() + 20 - x,
        ),
      ),
    );
  }

  resetChartZoom(): void {
    this.chartZoom.set(1);
    this.pendingChartScroll.set(0);
  }

  onChartWheel(event: WheelEvent): void {
    // Ordinary wheel scrolling still belongs to the page; Ctrl+wheel also covers trackpad pinch.
    if (!event.ctrlKey || event.deltaY === 0) return;
    event.preventDefault();
    const element = event.currentTarget as HTMLElement;
    this.zoomChart(
      Math.exp(-Math.max(-100, Math.min(100, event.deltaY)) * 0.005),
      event.clientX - element.getBoundingClientRect().left,
    );
  }

  startChartDrag(event: PointerEvent): void {
    if (
      event.button !== 0 ||
      event.pointerType === 'touch' ||
      (event.target as HTMLElement).closest('button')
    )
      return;
    const element = event.currentTarget as HTMLElement;
    event.preventDefault();
    element.focus({ preventScroll: true });
    this.chartDrag = {
      pointerId: event.pointerId,
      x: event.clientX,
      scrollLeft: element.scrollLeft,
    };
    this.chartDragging.set(true);
    element.setPointerCapture(event.pointerId);
  }

  moveChartDrag(event: PointerEvent): void {
    if (!this.chartDragging() || this.chartDrag?.pointerId !== event.pointerId) return;
    (event.currentTarget as HTMLElement).scrollLeft =
      this.chartDrag.scrollLeft + this.chartDrag.x - event.clientX;
  }

  stopChartDrag(event: PointerEvent): void {
    if (this.chartDrag?.pointerId !== event.pointerId) return;
    this.chartDragging.set(false);
    this.chartDrag = null;
    const element = event.currentTarget as HTMLElement;
    if (element.hasPointerCapture(event.pointerId)) element.releasePointerCapture(event.pointerId);
  }

  private readonly chartScroll = viewChild<ElementRef<HTMLElement>>('chartScroll');

  updateChartScroll(): void {
    const element = this.chartScroll()?.nativeElement;
    if (!element) return;
    this.chartViewportWidth.set(element.clientWidth);
    const left = this.pendingChartScroll();
    const track = element.firstElementChild;
    // Keep the anchor pending until the actual track has reached its requested width.
    // The ResizeObserver retries when style/layout settles after opening or resizing detail.
    if (
      left !== null &&
      track &&
      Math.abs(track.getBoundingClientRect().width - this.timelineTrackWidth()) <= 1
    ) {
      element.scrollLeft = left;
      this.pendingChartScroll.set(null);
    }
  }

  scrollChart(direction: -1 | 1): void {
    const element = this.chartScroll()?.nativeElement;
    if (!element) return;
    element.scrollBy({
      left: direction * element.clientWidth * 0.8,
      behavior: window.matchMedia?.('(prefers-reduced-motion: reduce)')?.matches
        ? 'auto'
        : 'smooth',
    });
  }

  onChartKeydown(event: KeyboardEvent): void {
    if (event.target !== event.currentTarget) return;
    if (event.key === '+' || event.key === '=' || event.key === '-') {
      event.preventDefault();
      this.zoomChart(event.key === '-' ? 1 / 1.5 : 1.5);
    } else if (event.key === '0') {
      event.preventDefault();
      this.resetChartZoom();
    } else if (event.key === 'ArrowLeft' || event.key === 'ArrowRight') {
      event.preventDefault();
      this.scrollChart(event.key === 'ArrowLeft' ? -1 : 1);
    } else if (event.key === 'Home' || event.key === 'End') {
      event.preventDefault();
      const element = this.chartScroll()?.nativeElement;
      element?.scrollTo({
        left: event.key === 'Home' ? 0 : element.scrollWidth,
        behavior: 'instant',
      });
    }
  }

  /** Height of one row; the virtual scroll item size and the CSS share it. */
  readonly rowHeight = computed(() => (this.narrow() ? NARROW_ROW_HEIGHT_PX : ROW_HEIGHT_PX));
  readonly viewportContentHeight = computed(
    () => Math.max(1, this.rows().length) * this.rowHeight() + 2,
  );

  /**
   * The rows to render: one per event, with the time-anchored gaps interleaved
   * where their window falls. A HEARTBEAT_GAP reports `fromAt`/`toAt`, so it is
   * anchored between the events around the silence. A SEQ_GAP reports both as
   * null on the current wire, so no event can anchor it: its block is appended
   * after the events instead (DSH-003 requires the block; the read does not
   * expose the per-item sequence number that would interleave it).
   */
  readonly rows = computed<TimelineRow[]>(() => {
    const items = [...this.visibleItems()].sort(
      (first, second) => Date.parse(first.serverTs) - Date.parse(second.serverTs),
    );
    const gaps =
      !this.groupSelections().length || this.groupSelections().includes('quality')
        ? this.gaps()
        : [];
    const anchored = gaps
      .flatMap(gap => {
        const anchor = gapTimeAnchor(gap);
        return anchor === null ? [] : [{ anchor, row: { kind: 'gap', gap } as const }];
      })
      .sort((a, b) => a.anchor - b.anchor);
    // A row that gathers nothing stays a plain row.
    const itemRows: ItemRow[] = this.grouped()
      ? groupTimeline(items, this.highlightEventId()).map(entry =>
          entry.folded.length || entry.action || entry.turn || entry.depth
            ? { kind: 'item', item: entry.item, entry }
            : { kind: 'item', item: entry.item },
        )
      : items.map(item => ({ kind: 'item', item }));
    const rows: TimelineRow[] = [];
    let cursor = 0;
    for (const row of itemRows) {
      const itemAt = Date.parse(row.item.serverTs);
      while (cursor < anchored.length && anchored[cursor].anchor <= itemAt) {
        rows.push(anchored[cursor].row);
        cursor += 1;
      }
      rows.push(row);
    }
    for (; cursor < anchored.length; cursor += 1) {
      rows.push(anchored[cursor].row);
    }
    for (const gap of gaps) {
      if (gapTimeAnchor(gap) === null) {
        rows.push({ kind: 'gap', gap });
      }
    }
    return rows;
  });

  /**
   * The window of the whole loaded history: the first and last instants that can
   * be placed on the chart, plus their span. Every band, dot and tick is
   * positioned against it, so the chart is a single scale (as in the mock).
   */
  private readonly timelineWindow = computed(() => {
    const times = this.rows()
      .map(row => {
        const raw = this.rowTimestamp(row);
        return raw === null ? Number.NaN : Date.parse(raw);
      })
      .filter(time => Number.isFinite(time));
    if (times.length === 0) {
      return null;
    }
    const start = Math.min(...times);
    const end = Math.max(...times);
    // Pad sparse histories so their markers and labels do not sit on the chart edges.
    const padding = Math.max(30_000, (end - start) * (times.length <= 2 ? 0.3 : 0.12));
    return {
      start: start - padding,
      end: end + padding,
      span: end - start + padding * 2,
      instant: start === end ? start : null,
    };
  });

  /**
   * The offset of one instant on the chart, as a percentage. A history collapsed
   * to a single instant is centred, and an instant outside the loaded window is
   * clamped, so no mark is ever painted off the track.
   * @param time the instant in epoch millis
   * @returns the horizontal position in percent
   */
  private chartPosition(time: number): number {
    const window = this.timelineWindow();
    if (!window) {
      return 0;
    }
    if (window.span === 0) {
      return 50;
    }
    const ratio = ((time - window.start) / window.span) * 100;
    return Math.min(100, Math.max(0, ratio));
  }

  /**
   * The width of a window as a percentage of the chart, with a floor so a very
   * short window stays clickable.
   * @param from start instant in epoch millis
   * @param to end instant in epoch millis
   * @returns the width in percent
   */
  private chartWidth(from: number, to: number): number {
    const window = this.timelineWindow();
    if (!window || window.span === 0) {
      return 1.5;
    }
    return Math.max(1.5, ((to - from) / window.span) * 100);
  }

  /** The time ticks of the chart: at most `MAX_CHART_TICKS` instants across the window. */
  readonly timelineTicks = computed(() => {
    const window = this.timelineWindow();
    if (!window || window.span === 0) {
      return [];
    }
    if (window.instant !== null) {
      return [
        {
          key: 'instant',
          position: 50,
          label: this.timestamp(new Date(window.instant).toISOString()),
          edge: null,
        },
      ];
    }
    const count = Math.max(
      MAX_CHART_TICKS,
      Math.min(256, Math.floor(this.timelineTrackWidth() / 150)),
    );
    const labels = new Set<string>();
    return Array.from({ length: count + 1 }, (_unused, index) => {
      const time = window.start + (window.span * index) / count;
      return {
        key: `tick-${index}`,
        position: this.chartPosition(time),
        label: formatEvidenceTick(new Date(time).toISOString(), this.regionalFormat),
        edge: index === 0 ? 'start' : index === count ? 'end' : null,
      };
    }).filter(tick => {
      if (labels.has(tick.label)) return false;
      labels.add(tick.label);
      return true;
    });
  });

  /**
   * One band per session, spanning its window on the chart. The session is the
   * top lane of the mock: it tells which stretch of the history belongs to which
   * session, before any gap or event is read.
   */
  readonly sessionBands = computed(() => {
    const window = this.timelineWindow();
    if (!window) {
      return [];
    }
    const positions = this.rows()
      .filter((row): row is { kind: 'item'; item: TimelineItem } => row.kind === 'item')
      .filter(row => Boolean(row.item.sessionId))
      .map(row => ({ sessionId: row.item.sessionId, time: Date.parse(row.item.serverTs) }))
      .filter(entry => Number.isFinite(entry.time));
    const bySession = new Map<string, number[]>();
    for (const entry of positions) {
      const times = bySession.get(entry.sessionId) ?? [];
      times.push(entry.time);
      bySession.set(entry.sessionId, times);
    }
    return [...bySession.entries()].map(([sessionId, times], index) => {
      const from = Math.min(...times);
      const to = Math.max(...times);
      const position = this.chartPosition(from);
      const width = Math.max(14, Math.min(100 - position, this.chartWidth(from, to)));
      return {
        key: `session-${sessionId}`,
        label: this.i18n.t('evidencePanel.summary.sessionNumber', { number: index + 1 }),
        position: Math.min(position, 100 - width),
        width,
      };
    });
  });

  /**
   * One band per time-anchored gap: the second lane of the mock. A reconciled
   * gap is a `Corte` (the events arrived later, information, not a problem); an
   * unexplained one is a `Sin explicación`, told apart by text and border style,
   * never by colour alone (DSH-009).
   */
  readonly gapBands = computed(() => {
    const bands = this.rows()
      .map((row, rowIndex) => ({ row, rowIndex }))
      .filter(
        (entry): entry is { row: { kind: 'gap'; gap: EvidenceGap }; rowIndex: number } =>
          entry.row.kind === 'gap' && gapTimeAnchor(entry.row.gap) !== null,
      )
      .map(({ row, rowIndex }) => {
        const from = Date.parse(row.gap.fromAt!);
        const to = Date.parse((row.gap.toAt ?? row.gap.fromAt)!);
        const position = this.chartPosition(from);
        const reconciled = row.gap.status === 'RECONCILED';
        return {
          key: `gap-band-${this.trackRow(rowIndex, row)}`,
          rowIndex,
          label: this.i18n.t(
            reconciled
              ? 'evidencePanel.timeline.gapBreak'
              : 'evidencePanel.timeline.gapUnexplained',
          ),
          shortLabel: this.i18n.t(
            reconciled
              ? 'evidencePanel.timeline.gapBreak'
              : 'evidencePanel.timeline.gapUnexplainedShort',
          ),
          ariaLabel: this.rowLabel(row),
          unexplained: !reconciled,
          position,
          width: Math.min(100 - position, this.chartWidth(from, to)),
        };
      });
    return bands;
  });

  /** Each event uses its catalog group's icon; its accessible name retains the event type. */
  readonly eventDots = computed(() =>
    this.rows()
      .map((row, rowIndex) => ({ row, rowIndex }))
      .filter(
        (entry): entry is { row: { kind: 'item'; item: TimelineItem }; rowIndex: number } =>
          entry.row.kind === 'item',
      )
      .map(({ row, rowIndex }) => {
        const time = Date.parse(row.item.serverTs);
        return {
          key: row.item.eventId,
          serverTs: row.item.serverTs,
          rowIndex,
          position: this.chartPosition(time),
          label: String(rowIndex + 1),
          confidence: row.item.confidence,
          name: this.eventName(row.item.type),
          icon: TIMELINE_GROUP_ICONS[this.eventGroup(row.item.type)],
          category: evidenceTrailCategory(row.item.type),
          selected: this.selectedTimelineRow() === rowIndex,
          highlighted: row.item.flagCodes.length > 0 || this.isRowHighlighted(row.item.eventId),
          ariaLabel: `${this.rowLabel(row)} · ${this.timestamp(row.item.serverTs)}`,
        };
      })
      .filter(dot => Number.isFinite(dot.position)),
  );

  /** Dense instants share one navigable marker; every event remains in the list. */
  readonly chartMarkers = computed(() => {
    const markers: (Omit<ReturnType<typeof this.eventDots>[number], 'category'> & {
      count: number;
      category: EvidenceTrailCategory | '';
    })[] = [];
    const distance = (48 / this.timelineTrackWidth()) * 100;
    for (const dot of this.eventDots()) {
      const previous = markers[markers.length - 1];
      if (previous && dot.position - previous.position < distance) {
        previous.count += 1;
        previous.selected ||= dot.selected;
        previous.highlighted ||= dot.highlighted;
        // A marker of mixed kinds wears no single identity color.
        if (previous.category !== dot.category) previous.category = '';
        previous.ariaLabel = this.i18n.t('evidencePanel.timeline.clusterLabel', {
          count: previous.count,
          timestamp: this.timestamp(previous.serverTs),
        });
      } else {
        markers.push({ ...dot, count: 1 });
      }
    }
    return markers;
  });

  /** The loaded-count message, distinct while a page is loading or when finished. */
  readonly loadedMessage = computed(() => {
    this.i18n.lang();
    const count = this.items().length;
    if (this.groupFilter() || this.normalizedQuery()) {
      return this.i18n.t('evidencePanel.timeline.loaded.filtered', {
        visible: this.visibleItems().length,
        count,
      });
    }
    const quantity = count === 1 ? 'One' : 'Many';
    if (this.loading()) {
      return this.i18n.t(`evidencePanel.timeline.loaded.loading${quantity}`, { count });
    }
    return this.hasMore()
      ? this.i18n.t(`evidencePanel.timeline.loaded.more${quantity}`, { count })
      : this.i18n.t(`evidencePanel.timeline.loaded.complete${quantity}`, { count });
  });

  /**
   * Tracks a row by its own key, never by index: with 20.000 items, index
   * tracking breaks the focus and the virtual scroll (DSH-010). Events are keyed
   * by their event id; a gap is keyed by its kind, range, window and status so
   * two silences of the same session never collide.
   * @param _index the row index, unused
   * @param row the row
   * @returns the track key
   */
  trackRow = (_index: number, row: TimelineRow): string =>
    row.kind === 'item'
      ? row.item.eventId
      : `gap-${row.gap.kind}-${row.gap.from}-${row.gap.to}-${row.gap.fromAt ?? ''}-${row.gap.toAt ?? ''}-${row.gap.status}`;

  /**
   * The accessible label of a row.
   * @param row the row
   * @returns the label
   */
  rowLabel(row: TimelineRow): string {
    if (row.kind === 'gap') {
      const gap = row.gap;
      this.i18n.lang();
      return gap.kind === 'HEARTBEAT_GAP'
        ? this.i18n.t('evidencePanel.gaps.row.silence', {
            from: this.timestamp(gap.fromAt),
            to: this.timestamp(gap.toAt),
            status: evidenceValueText(this.i18n, 'gap', gap.status),
          })
        : this.i18n.t('evidencePanel.gaps.row.sequence', {
            from: gap.from,
            to: gap.to,
            status: evidenceValueText(this.i18n, 'gap', gap.status),
          });
    }
    const kind = this.entryKind(row);
    const qualifier = row.entry?.turn ? this.entryQualifier(row) : '';
    const name = [this.entrySubject(row), kind, qualifier].filter(part => !!part).join(' · ');
    const label = `${name} · ${this.confidenceName(row.item.confidence)}`;
    const flags = this.rowFlags(row);
    return flags > 0 ? `${label} · ${this.flagCountLabel(flags)}` : label;
  }

  /**
   * The flags of a row, its gathered events included, so a group never hides a flagged fact.
   * @param row the row
   * @returns the number of flags
   */
  rowFlags(row: ItemRow): number {
    return row.entry
      ? entryEvents(row.entry).reduce((sum, event) => sum + event.flagCodes.length, 0)
      : row.item.flagCodes.length;
  }

  /**
   * The name of a row: the agent turn, the paths an agent read, or the subject of the fact.
   * @param row the row
   * @returns the name on the summary line
   */
  entrySubject(row: ItemRow): string {
    const entry = row.entry;
    if (entry?.turn) {
      const question = this.turnQuestions().get(entry.turn.turnId)?.trim();
      if (question) return `“${question}”`;
      this.i18n.lang();
      return this.i18n.t('evidencePanel.timeline.turn.subject');
    }
    if (entry?.action === 'agentReads') return this.readsSubject(entryEvents(entry));
    return this.rowSubject(row.item);
  }

  /**
   * What kind of row it is, shown before its qualifier: the request of a turn, an action of the agent, or
   * the event type when the subject is a path or a command.
   * @param row the row
   * @returns the kind, empty when the subject already is the event type
   */
  entryKind(row: ItemRow): string {
    const entry = row.entry;
    if (entry?.turn) return this.eventName(row.item.type);
    if (entry?.action) {
      this.i18n.lang();
      return this.i18n.t(`evidencePanel.timeline.actions.${entry.action}`, {
        count: entryEvents(entry).length,
      });
    }
    return row.item.preview?.subject ? this.eventName(row.item.type) : '';
  }

  /**
   * The qualifier of a row: what an agent turn did, how an agent edit ended, whether an agent command
   * reached the terminal, or the counts of a single fact.
   * @param row the row
   * @returns the qualifier text
   */
  entryQualifier(row: ItemRow): string {
    const entry = row.entry;
    if (entry?.turn) return this.turnQualifier(entry.turn);
    if (entry?.action === 'agentEdit') return this.editQualifier(entry);
    if (entry?.action === 'agentCommand') return this.commandQualifier(entry);
    if (entry?.action === 'agentReads') return '';
    return this.rowQualifier(row.item);
  }

  private countText(key: string, count: number): string {
    return this.i18n.t(`evidencePanel.timeline.turn.${key}${count === 1 ? 'One' : 'Many'}`, {
      count,
    });
  }

  private turnQualifier(turn: TurnSummary): string {
    this.i18n.lang();
    return (
      [
        ['steps', turn.steps],
        ['tools', turn.toolCalls],
        ['edits', turn.edits],
        ['commands', turn.commands],
      ] as const
    )
      .filter(([, count]) => count > 0)
      .map(([key, count]) => this.countText(key, count))
      .join(' · ');
  }

  private editQualifier(entry: TimelineEntry): string {
    this.i18n.lang();
    const events = entryEvents(entry);
    const resolution = events.find(event => event.type === 'AGENT_EDIT_RESOLVED')?.preview?.detail;
    const change =
      events.find(event => event.type === 'FILE_CHANGED')?.preview ?? entry.item.preview;
    const parts = [
      resolution ? evidencePreviewDetailText(this.i18n, resolution) : '',
      this.changedLines(change?.addedLines, change?.removedLines),
      events.some(event => event.type === 'AGENT_EDIT_APPLIED')
        ? this.i18n.t('evidencePanel.timeline.actions.inSubmission')
        : '',
    ];
    return parts.filter(part => !!part).join(' · ');
  }

  private commandQualifier(entry: TimelineEntry): string {
    this.i18n.lang();
    return entry.folded.some(event => event.type === 'PTY_COMMAND')
      ? this.i18n.t('evidencePanel.timeline.actions.reachedTerminal')
      : '';
  }

  private readsSubject(events: readonly TimelineItem[]): string {
    const paths = [
      ...new Set(
        events.map(event => event.preview?.subject).filter((path): path is string => !!path),
      ),
    ];
    const shown = paths.slice(0, READS_SHOWN).join(', ');
    if (paths.length <= READS_SHOWN) return shown;
    this.i18n.lang();
    return `${shown} ${this.i18n.t('evidencePanel.timeline.actions.more', {
      count: paths.length - READS_SHOWN,
    })}`;
  }

  /**
   * The primary name of a row: the subject of the fact when the record carries one
   * (a path, a command, a ref), or the event type when it does not.
   * @param item the timeline item
   * @returns the name to show on the summary line
   */
  rowSubject(item: TimelineItem): string {
    return item.preview?.subject ?? this.eventName(item.type);
  }

  /**
   * The counts that tell two facts of the same subject apart on the summary line,
   * or an empty string when the record carries none.
   * @param item the timeline item
   * @returns the qualifier text
   */
  rowQualifier(item: TimelineItem): string {
    const preview = item.preview;
    if (!preview) {
      return '';
    }
    this.i18n.lang();
    const parts: string[] = [];
    if (preview.detail) {
      parts.push(evidencePreviewDetailText(this.i18n, preview.detail));
    }
    const changed = this.changedLines(preview.addedLines, preview.removedLines);
    if (changed) {
      parts.push(changed);
    }
    if (preview.lines !== null && preview.lines !== undefined) {
      parts.push(
        this.i18n.t(
          preview.lines === 1
            ? 'evidencePanel.timeline.preview.linesOne'
            : 'evidencePanel.timeline.preview.linesMany',
          { count: preview.lines },
        ),
      );
    }
    if (preview.bytes !== null && preview.bytes !== undefined) {
      parts.push(this.i18n.t('evidencePanel.timeline.preview.bytes', { count: preview.bytes }));
    }
    if (preview.applied === true) {
      parts.push(this.i18n.t('evidencePanel.timeline.preview.applied'));
    }
    parts.push(...this.aiOrigin(preview));
    if (preview.launchedBy === 'STUDENT' || preview.launchedBy === 'AGENT') {
      parts.push(
        this.i18n.t(
          `evidencePanel.detail.families.terminalCommand.launchedByBadge.${preview.launchedBy}`,
        ),
      );
    }
    return parts.join(' · ');
  }

  /**
   * Provider, model and credential of an AI answer, the skipped keys, the classifier mark and the token cap block, when the preview carries them.
   * @param preview the bounded identity of the fact
   * @returns the localized parts, none when the fact is not an AI answer
   */
  private aiOrigin(preview: TimelinePreview): string[] {
    const credential = preview.credentialScope
      ? evidenceCredentialScopeText(this.i18n, preview.credentialScope)
      : null;
    const classifier = preview.classifierStatus
      ? evidenceClassifierStatusText(this.i18n, preview.classifierStatus)
      : null;
    const tokenCap = preview.tokenCap ? evidenceTokenCapText(this.i18n, preview.tokenCap) : null;
    const skipped = (preview.skippedKeys ?? []).map(key => evidenceSkippedKeyText(this.i18n, key));
    return [preview.provider, preview.model, credential, classifier, tokenCap, ...skipped].filter(
      (part): part is string => !!part,
    );
  }

  /**
   * The added / removed line counts of a preview, or an empty string when it has none.
   * @param added lines added
   * @param removed lines removed
   * @returns the localized counts
   */
  private changedLines(
    added: number | null | undefined,
    removed: number | null | undefined,
  ): string {
    if (added === null && removed === null) {
      return '';
    }
    if (added === undefined && removed === undefined) {
      return '';
    }
    this.i18n.lang();
    return this.i18n.t('evidencePanel.detail.values.linesChanged', {
      added: added ?? 0,
      removed: removed ?? 0,
    });
  }

  eventName(type: string): string {
    return evidenceEventText(this.i18n, type);
  }

  eventGroupName(type: string): string {
    this.i18n.lang();
    return this.i18n.t(`evidencePanel.catalog.groups.${this.eventGroup(type)}`);
  }

  /**
   * One backend instant, formatted for display with the active language locale.
   * @param value ISO-8601 instant, or null/blank when the wire carried none
   * @returns the formatted instant, or `?`
   */
  timestamp(value: string | null | undefined): string {
    return formatEvidenceTimestamp(value, this.regionalFormat);
  }

  /** Timestamp used to place an event or time-anchored gap on the overview. */
  private rowTimestamp(row: TimelineRow): string | null {
    return row.kind === 'item' ? row.item.serverTs : (row.gap.toAt ?? row.gap.fromAt);
  }

  /**
   * Localized confidence label for each event's accessible description.
   * @param label the confidence label
   * @returns the label text
   */
  confidenceName(label: ConfidenceLabel | null): string {
    if (!label) return this.i18n.t('evidencePanel.dashboard.notSigned');
    return this.i18n.t(`evidencePanel.confidence.labels.${CONFIDENCE_TRANSLATION_KEYS[label]}`);
  }

  /** Localized clock-skew annotation, with the client instant in local time. */
  clockSkewLabel(timestamp: string | null): string {
    return this.i18n.t('evidencePanel.timeline.clockSkew', {
      timestamp: this.timestamp(timestamp),
    });
  }

  /** Localized count of flags attached to an event. */
  flagCountLabel(count: number): string {
    const key = count === 1 ? 'flagCountOne' : 'flagCountMany';
    return this.i18n.t(`evidencePanel.timeline.${key}`, { count });
  }

  /**
   * Whether the item carries a CLOCK_SKEW flag (DSH-008).
   * @param item the item
   * @returns true when the skew must be shown
   */
  hasClockSkew(item: TimelineItem): boolean {
    return item.flagCodes.includes('CLOCK_SKEW');
  }

  /**
   * The detail affordance state of an item. An erased event stays openable so
   * the professor can read its erasure notice; an event without payload data is
   * disabled; everything else is available.
   * @param item the item
   * @returns the state for the detail action
   */
  detailActionState(item: TimelineItem): EvidenceDetailActionState {
    if (item.payloadErased) {
      return 'erased';
    }
    return item.payloadAvailable ? 'available' : 'unavailable';
  }

  /**
   * Whether the given event id is the row selected by a flag (#6443). Backed by
   * the `highlightEventId` signal, so it stays reactive in the template.
   * @param eventId the event id of the row
   * @returns true when the row must be highlighted
   */
  isRowHighlighted(eventId: string): boolean {
    return eventId === this.highlightEventId();
  }

  /** The virtual scroll viewport, used to scroll to a specific event. */
  readonly viewport = viewChild<CdkVirtualScrollViewport>('viewport');

  /**
   * The index to restore after a page append. When a new page is loaded, the
   * visible position is saved here and restored after the items are appended,
   * so the user does not lose their place in the timeline.
   */
  private restoreIndex: number | null = null;

  constructor() {
    afterRenderEffect(() => this.updateChartScroll());
    // A new selection starts its evidence at the top and brings the inspector into view when the
    // layout stacks it under the list. Focus stays where the professor is (the list or the steps).
    effect(onCleanup => {
      const item = this.inspectedItem();
      const gap = this.inspectedGap();
      const pane = this.detailPane()?.nativeElement;
      if ((!item && !gap) || !pane) return;
      const frame = requestAnimationFrame(() => {
        const body = pane.querySelector('.timeline__detail-body');
        if (body) body.scrollTop = 0;
        pane.scrollIntoView?.({ block: 'nearest', behavior: 'instant' });
      });
      onCleanup(() => cancelAnimationFrame(frame));
    });
    effect(() => {
      const target = this.gapTarget();
      if (!target) return;
      const index = this.rows().findIndex(
        (row, rowIndex) => row.kind === 'gap' && this.trackRow(rowIndex, row) === target,
      );
      if (index === -1) return;
      untracked(() => {
        this.gapTarget.set(null);
        this.showRow(index);
        this.viewport()?.scrollToIndex(index, this.scrollBehavior());
      });
    });
    effect(onCleanup => {
      const element = this.chartScroll()?.nativeElement;
      this.timelineTrackWidth();
      if (!element) return;
      const frame = requestAnimationFrame(() => this.updateChartScroll());
      const observer =
        typeof ResizeObserver === 'undefined'
          ? null
          : new ResizeObserver(() => this.updateChartScroll());
      observer?.observe(element);
      if (element.firstElementChild) observer?.observe(element.firstElementChild);
      onCleanup(() => {
        cancelAnimationFrame(frame);
        observer?.disconnect();
      });
    });
    // Local group filters can change the CSS height without resizing the window.
    // Re-measure after layout so CDK does not retain a stale rendered range.
    effect(onCleanup => {
      this.viewportContentHeight();
      const viewport = this.viewport();
      if (!viewport) return;
      const frame = requestAnimationFrame(() => viewport.checkViewportSize());
      onCleanup(() => cancelAnimationFrame(frame));
    });
    // Rows grow on a narrow list (labels wrap to a second line), and the
    // virtual scroll item size must agree with the row's CSS height. It
    // measures the list column, not the viewport: opening the detail narrows
    // the list while the viewport stays wide.
    if (typeof window !== 'undefined' && typeof window.ResizeObserver !== 'undefined') {
      const observer = new ResizeObserver(entries => {
        const entry = entries[0];
        if (entry) {
          this.narrow.set(entry.contentRect.width <= NARROW_CONTAINER_PX);
        }
      });
      effect(onCleanup => {
        const element = this.listCol()?.nativeElement;
        if (!element) {
          return;
        }
        observer.observe(element);
        onCleanup(() => observer.unobserve(element));
      });
      this.destroyRef.onDestroy(() => observer.disconnect());
    }

    // Restore the visible position after a page append. The parent sets items
    // via the input; this effect watches for changes and scrolls back to the
    // saved position so the user does not lose their place.
    effect(() => {
      const items = this.items();
      if (this.restoreIndex !== null && items.length > 0) {
        requestAnimationFrame(() => {
          this.viewport()?.scrollToIndex(this.restoreIndex!, 'auto');
          this.restoreIndex = null;
        });
      }
    });
    // Highlight and scroll to a flag's evidence event (#6443). The items input
    // arrives one change-detection after the container writes its signal, so
    // the index is resolved against the freshly-received items and the scroll
    // is deferred one frame, mirroring the restore effect above.
    effect(() => {
      const target = this.highlightEventId();
      const rows = this.rows();
      if (!target || this.items().length === 0) {
        return;
      }
      const index = rows.findIndex(row => row.kind === 'item' && row.item.eventId === target);
      if (index === -1) {
        return;
      }
      // The signal's fact shows in the inspector without dropping the signal mark. Its content
      // is not read here: that stays an explicit action of the professor.
      untracked(() => this.showRow(index));
      const viewport = this.viewport();
      requestAnimationFrame(() => {
        viewport?.scrollToIndex(index, 'smooth');
      });
    });
  }

  /**
   * Requests the next page when the visible window approaches the end. The
   * container ignores the call while a page is in flight or the timeline is
   * exhausted, so repeated scroll events are harmless.
   * @param index the first visible row index
   */
  onScrolledIndex(index: number): void {
    const remaining = this.rows().length - index;
    if (this.hasMore() && !this.loading() && remaining <= PREFETCH_THRESHOLD_ROWS) {
      this.loadMore.emit();
    }
  }

  /**
   * Saves the current visible position so it can be restored after a page
   * append. Called by the parent before updating items.
   */
  savePosition(): void {
    const viewport = this.viewport();
    if (viewport) {
      const offset = viewport.getOffsetToRenderedContentStart() ?? 0;
      this.restoreIndex = offset > 0 ? viewport.getRenderedRange().start : null;
    }
  }

  /**
   * Selects a marker of the horizontal chronology: its row shows in the inspector, as a row
   * picked in the list does, and the list scrolls to it. Picking a dot is the professor
   * navigating on their own, so the transient signal mark goes away.
   */
  scrollToRow(rowIndex: number): void {
    const row = this.rows()[rowIndex];
    this.selectRow(rowIndex, row?.kind === 'item' ? row.item : undefined);
    this.viewport()?.scrollToIndex(rowIndex, this.scrollBehavior());
  }

  /**
   * Selects a row from the event list: the chart marks that instant and, when the
   * fact can be opened, its detail replaces whatever the panel was showing. So
   * clicking one event after another keeps the detail in sync with the last click,
   * instead of pinning it to the first one opened.
   * @param rowIndex the index of the clicked row
   * @param item the fact of the clicked row; absent for a gap, which has no detail
   */
  selectRow(rowIndex: number, item?: TimelineItem): void {
    this.selectedTimelineRow.set(rowIndex);
    this.rowSelected.emit();
    if (item && this.detailActionState(item) !== 'unavailable') {
      this.openDetail(item);
    } else if (this.selectedItem()) {
      // A gap or a fact without content replaces the open detail in the inspector.
      this.detailClosed.emit();
    }
  }
}
