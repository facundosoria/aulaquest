import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericTable,
  GenericTableAction,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { formatCount, formatNps, formatPercent } from '../../../../utils/kpi-format.util';
import {
  REPORT_EXPORT_FORMATS,
  ReportExportFormat,
} from '../../../07-admin-dashboard-shell/services/report-export.models';
import { CsatKpi, CsatKpiStatus, csatKpiStatus } from '../../data-access/csat-kpi.models';
import { KpiExportRequest } from '../../data-access/kpi-dashboard.service';

/** Sorting requested by a table header; the container orders all courses before paging. */
export interface CourseKpiSort {
  key: string;
  direction: 'asc' | 'desc';
}

interface CourseKpiTableRow extends GenericTableRow {
  courseId: string;
  courseName: string;
  satisfiedPct: number | null;
  satisfiedText: string;
  detractorPct: number | null;
  detractorsText: string;
  responses: number;
  responsesText: string;
  abstentions: number | null;
  abstentionsText: string;
  npsScore: number | null;
  npsText: string;
  participationPct: number | null;
  participationText: string;
  statusCode: CsatKpiStatus;
  status: string;
}

/**
 * Tabular list view of per-course CSAT KPIs in the "Cursos" tab (HU22 / S3-25), paired with
 * {@link CourseKpiCardComponent} so both cards and list layouts expose identical metrics,
 * privacy/sample notices and per-course download formats via `GenericTable`.
 */
@Component({
  selector: 'app-course-kpi-table',
  imports: [GenericBadge, GenericTable, GenericTableCell, TPipe],
  templateUrl: './course-kpi-table.component.html',
  styleUrl: './course-kpi-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseKpiTableComponent {
  private readonly i18n = inject(I18nPort);

  /** Course KPI entries currently on the page. */
  readonly courses = input.required<CsatKpi[]>();

  /** Resolved course names keyed by cohort id; missing entries fall back to unnamed text. */
  readonly courseNames = input<ReadonlyMap<string, string>>(new Map());

  /** Whether another download blocks triggering a new export. */
  readonly disabled = input(false);

  /** Cohort id whose export file is currently downloading, or null when idle. */
  readonly downloadingCourseId = input<string | null>(null);

  /** Controlled sort retained across pages and layout changes. */
  readonly sort = input<CourseKpiSort>({ key: '', direction: 'asc' });

  /** Header requests delegated to the container instead of sorting the current page locally. */
  readonly sortChange = output<CourseKpiSort>();

  /** Emitted when the administrator picks an export format from a row menu. */
  readonly download = output<KpiExportRequest>();

  protected readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      {
        key: 'courseName',
        header: this.i18n.t('admin.kpiDashboard.courses.table.course'),
        sortable: true,
        align: 'left',
      },
      {
        key: 'satisfiedPct',
        header: this.i18n.t('admin.kpiDashboard.courses.table.satisfaction'),
        sortable: true,
        align: 'right',
      },
      {
        key: 'detractorPct',
        header: this.i18n.t('admin.kpiDashboard.courses.table.detractors'),
        sortable: true,
        align: 'right',
      },
      {
        key: 'responses',
        header: this.i18n.t('admin.kpiDashboard.courses.table.responses'),
        sortable: true,
        align: 'right',
      },
      {
        key: 'abstentions',
        header: this.i18n.t('admin.kpiDashboard.courses.table.abstentions'),
        sortable: true,
        align: 'right',
      },
      {
        key: 'npsScore',
        header: this.i18n.t('admin.kpiDashboard.courses.table.nps'),
        sortable: true,
        align: 'right',
      },
      {
        key: 'participationPct',
        header: this.i18n.t('admin.kpiDashboard.courses.table.participation'),
        sortable: true,
        align: 'right',
      },
      {
        key: 'status',
        header: this.i18n.t('admin.kpiDashboard.courses.table.status'),
        sortable: true,
        align: 'left',
      },
    ];
  });

  protected readonly downloadActions = computed<GenericTableAction[]>(() => {
    this.i18n.lang();
    return REPORT_EXPORT_FORMATS.filter(option => option.available).map(option => ({
      id: option.format,
      label: option.label,
    }));
  });

  protected readonly rows = computed<CourseKpiTableRow[]>(() => {
    this.i18n.lang();
    const names = this.courseNames();
    return this.courses().map(entry => {
      const courseId = (entry.courseId ?? '').trim();
      const resolvedName = names.get(courseId)?.trim() ?? '';
      const statusCode = csatKpiStatus(entry);
      return {
        courseId,
        courseName: resolvedName || this.i18n.t('admin.courseCatalog.unnamed'),
        satisfiedPct: entry.satisfiedPct,
        satisfiedText: formatPercent(entry.satisfiedPct),
        detractorPct: entry.detractorPct,
        detractorsText: formatPercent(entry.detractorPct),
        responses: entry.responses,
        responsesText: formatCount(entry.responses),
        abstentions: entry.abstentions,
        abstentionsText: formatCount(entry.abstentions),
        npsScore: entry.nps?.score ?? null,
        npsText: entry.nps ? formatNps(entry.nps.score) : '—',
        participationPct: entry.participation?.ratePct ?? null,
        participationText: entry.participation ? formatPercent(entry.participation.ratePct) : '—',
        statusCode,
        status: this.statusLabel(statusCode),
      };
    });
  });

  protected onActionClick(event: { row: GenericTableRow; action: GenericTableAction }): void {
    if (this.disabled()) {
      return;
    }
    const courseId = String(event.row['courseId'] ?? '').trim();
    this.download.emit({
      courseId: courseId === '' ? null : courseId,
      format: event.action.id as ReportExportFormat,
    });
  }

  private statusLabel(status: CsatKpiStatus): string {
    if (status === 'INSUFFICIENT_SAMPLE') {
      return this.i18n.t('admin.kpiDashboard.insufficientSample.title');
    }
    if (status === 'AVAILABLE_AFTER_COURSE_CLOSE') {
      return this.i18n.t('admin.kpiDashboard.availableAfterClose.title');
    }
    return '—';
  }
}
