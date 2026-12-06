import { HttpContext } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { EMPTY, Observable, expand, reduce } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericSkeleton,
  GenericTable,
  GenericTimeChart,
  type GenericTableColumn,
  type GenericTableRow,
  type GenericTimeChartSelection,
} from '@2026-p4-fe/ui';

import { HttpGenericService } from '../../../../../../core/http';
import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { SKIP_ERROR_TOAST } from '../../../../../../core/interceptors/auth.interceptor';
import { EvidenceInfoHintComponent } from '../evidence-info-hint/evidence-info-hint.component';
// Registers the ECharts pieces the kit's time chart loses when bundled (see the file).
import './evidence-chart-engine';
import { workProfileOptions } from '../../data-access/evidence-work-profile-options';
import {
  WORK_PROFILE_TYPES,
  cumulativeCode,
  externalInsertions,
  focusAbsences,
  formatDuration,
  totalAbsenceMs,
  type ExternalInsertion,
  type FocusAbsence,
} from '../../data-access/evidence-work-profile';
import { EVIDENCE_MAX_LIMIT, evidenceTimelineEndpoint } from '../../evidence-panel.service';
import { TimelineItem, TimelinePage } from '../../evidence-panel.models';
import { formatEvidenceTick, formatEvidenceTimestamp } from '../../evidence-timestamps';

/** Pages read at most: a guard against a cursor that never ends, far above a real session. */
const MAX_PAGES = 40;

/**
 * How the code of the attempt grew and when the student was away: a running line count with the pastes and
 * the blocks inserted at once marked on it, the total time away from the app in one line
 * and the pastes listed below. The absences one by one are already in the process, so they are not listed
 * here. It reads only the five event types it needs. It describes the timing; it never says that being away
 * or pasting was wrong.
 */
@Component({
  selector: 'app-evidence-work-profile',
  imports: [
    EvidenceInfoHintComponent,
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericSkeleton,
    GenericTable,
    GenericTimeChart,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <header class="work__head">
      <h3>{{ 'evidencePanel.integrity.work.title' | t }}</h3>
      <app-evidence-info-hint [text]="hint()" />
    </header>
    @if (failed()) {
      <generic-empty-state
        [title]="'evidencePanel.integrity.loadError.title' | t"
        [description]="'evidencePanel.integrity.loadError.description' | t"
      >
        <generic-button action variant="secondary" (click)="load()">
          {{ 'evidencePanel.retry' | t }}
        </generic-button>
      </generic-empty-state>
    } @else if (loading()) {
      <generic-skeleton variant="text" [lines]="4" />
    } @else if (points().length === 0 && absences().length === 0) {
      <generic-empty-state
        [title]="'evidencePanel.integrity.work.empty.title' | t"
        [description]="'evidencePanel.integrity.work.empty.description' | t"
      />
    } @else {
      @if (hasSummary()) {
        <p class="work__summary" role="status">
          {{ 'evidencePanel.integrity.work.summary' | t: summaryParams() }}
        </p>
      } @else if (!hasChart()) {
        <p class="work__summary" role="status">
          {{ 'evidencePanel.integrity.work.noActivity' | t }}
        </p>
      }
      @if (hasChart()) {
        <generic-time-chart
          caption=""
          [description]="'evidencePanel.integrity.work.chartDescription' | t"
          [options]="options()"
          (pointSelected)="onPoint($event)"
        />
      }
      @if (insertions().length > 0) {
        <section class="work__insertions">
          <h4>{{ 'evidencePanel.integrity.work.insertionsTitle' | t }}</h4>
          <generic-table
            [caption]="'evidencePanel.integrity.work.insertionsTitle' | t"
            [columns]="insertionColumns()"
            [rows]="insertionRows()"
            rowKey="id"
            [compact]="true"
            [searchable]="false"
            [pageSize]="6"
            (rowClick)="onInsertionRow($event)"
          />
        </section>
      }
      @if (truncated()) {
        <generic-callout tone="warning">
          {{ 'evidencePanel.integrity.work.truncated' | t }}
        </generic-callout>
      }
    }
  `,
  styles: `
    :host {
      display: grid;
      gap: var(--space-3);
      min-width: 0;
    }
    .work__head {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2);
      align-items: center;
    }
    .work__head h3,
    h4 {
      margin: 0;
    }
    .work__summary {
      margin: 0;
      font-weight: 600;
    }
    .work__insertions {
      display: grid;
      gap: var(--space-1);
      min-width: 0;
    }
  `,
})
export class EvidenceWorkProfileComponent {
  private readonly http = inject(HttpGenericService);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly destroyRef = inject(DestroyRef);

  /** The attempt whose work is profiled. */
  readonly attemptId = input.required<string>();

  /** The event the professor chose on the chart or in a list, to go to it in the process. */
  readonly eventSelected = output<string>();

  private readonly items = signal<readonly TimelineItem[]>([]);
  readonly loading = signal(false);
  readonly failed = signal(false);
  readonly truncated = signal(false);

  readonly points = computed(() => cumulativeCode(this.items()));
  readonly insertions = computed(() => externalInsertions(this.items()));
  readonly absences = computed(() => focusAbsences(this.items()));
  readonly options = computed(() => {
    this.i18n.lang();
    return workProfileOptions(this.points(), this.insertions(), {
      lines: this.i18n.t('evidencePanel.integrity.work.lines'),
      paste: this.i18n.t('evidencePanel.integrity.work.paste'),
      insertion: this.i18n.t('evidencePanel.integrity.work.insertion'),
      time: atMs => formatEvidenceTick(new Date(atMs).toISOString(), this.regionalFormat),
    });
  });
  /** What the chart shows and how to read it, for the "i" next to the title. */
  readonly hint = computed(() => {
    this.i18n.lang();
    return `${this.i18n.t('evidencePanel.integrity.work.note')} ${this.i18n.t('evidencePanel.integrity.work.legend')}`;
  });
  /** The chart only draws when some line was added; all-zero points would only show empty axes. */
  readonly hasChart = computed(() => this.points().some(point => point.lines > 0));
  readonly hasSummary = computed(() => this.absences().length > 0 || this.insertions().length > 0);
  readonly summaryParams = computed(() => ({
    away: this.durationText(totalAbsenceMs(this.absences())),
    absences: this.absences().length,
    insertions: this.insertions().length,
  }));

  constructor() {
    effect(() => {
      this.attemptId();
      untracked(() => this.load());
    });
  }

  /** Reads every page of the five event types, following the cursor up to the guard. */
  load(): void {
    const attemptId = this.attemptId();
    let pages = 0;
    this.loading.set(true);
    this.failed.set(false);
    this.truncated.set(false);
    const read = (cursor?: string): Observable<TimelinePage> =>
      this.http.get<TimelinePage>(evidenceTimelineEndpoint(attemptId), {
        params: {
          type: [...WORK_PROFILE_TYPES].sort().join(','),
          limit: EVIDENCE_MAX_LIMIT,
          ...(cursor ? { cursor } : {}),
        },
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      });
    read()
      .pipe(
        expand(page => {
          pages += 1;
          if (!page.nextCursor) return EMPTY;
          if (pages >= MAX_PAGES) {
            this.truncated.set(true);
            return EMPTY;
          }
          return read(page.nextCursor);
        }),
        reduce((all: TimelineItem[], page) => all.concat(page.items), []),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: all => {
          this.items.set(all);
          this.loading.set(false);
        },
        error: () => {
          this.failed.set(true);
          this.loading.set(false);
        },
      });
  }

  /** A click on a point of the line goes to the change that moved it. */
  onPoint(selection: GenericTimeChartSelection): void {
    const data = selection.data as { eventId?: string | null } | null;
    if (data?.eventId) this.eventSelected.emit(data.eventId);
  }

  durationText(durationMs: number): string {
    const { minutes, seconds } = formatDuration(durationMs);
    return this.i18n.t('evidencePanel.integrity.work.duration', { minutes, seconds });
  }

  /** The columns of the pastes table, with their translated headers. */
  readonly insertionColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (key: string): string =>
      this.i18n.t(`evidencePanel.integrity.work.columns.${key}`);
    return [
      { key: 'when', header: header('when') },
      { key: 'kind', header: header('kind') },
      { key: 'file', header: header('file') },
      { key: 'lines', header: header('lines'), align: 'right' },
    ];
  });

  readonly insertionRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return this.insertions().map(mark => ({
      id: `${mark.atMs}-${mark.type}`,
      when: this.timeText(mark.atMs),
      kind: this.i18n.t(
        mark.type === 'EDITOR_PASTE'
          ? 'evidencePanel.integrity.work.kindPaste'
          : 'evidencePanel.integrity.work.kindInsertion',
      ),
      file: mark.file ?? this.i18n.t('evidencePanel.integrity.work.unknownFile'),
      lines: mark.lines ?? '—',
    }));
  });

  /** A click on a paste of the table goes to its event. */
  onInsertionRow(row: GenericTableRow): void {
    const mark = this.insertions().find(entry => `${entry.atMs}-${entry.type}` === row['id']);
    if (mark?.eventId) this.eventSelected.emit(mark.eventId);
  }

  private timeText(atMs: number): string {
    return formatEvidenceTimestamp(new Date(atMs).toISOString(), this.regionalFormat);
  }

  absenceText(absence: FocusAbsence): string {
    return this.i18n.t(
      absence.toMs === null
        ? 'evidencePanel.integrity.work.absenceOpen'
        : 'evidencePanel.integrity.work.absenceLine',
      {
        time: formatEvidenceTimestamp(new Date(absence.fromMs).toISOString(), this.regionalFormat),
        duration: this.durationText(absence.durationMs),
      },
    );
  }

  insertionText(mark: ExternalInsertion): string {
    return this.i18n.t(
      mark.type === 'EDITOR_PASTE'
        ? 'evidencePanel.integrity.work.pasteLine'
        : 'evidencePanel.integrity.work.insertionLine',
      {
        time: formatEvidenceTimestamp(new Date(mark.atMs).toISOString(), this.regionalFormat),
        file: mark.file ?? this.i18n.t('evidencePanel.integrity.work.unknownFile'),
      },
    );
  }
}
