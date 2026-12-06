import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericCard, GenericTitle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n';
import { formatCount, formatNps, formatPercent } from '../../../../utils/kpi-format.util';
import { CsatKpi, csatKpiStatus } from '../../data-access/csat-kpi.models';
import { KpiExportRequest } from '../../data-access/kpi-dashboard.service';
import { KpiExportMenuComponent } from '../kpi-export-menu/kpi-export-menu.component';

/** One KPI row of the card: every course shows the same four. */
interface KpiItem {
  /** Translation key of the name of the KPI. */
  labelKey: string;
  value: string;
  /** Translation key of the clarification under the value. */
  hintKey: string;
}

/**
 * Presentational card of one course in the "Cursos" tab of the KPI dashboard (HU22 / S3-25),
 * built on the institutional `GenericCard`. Every course gets the same structure: its name,
 * the four CSAT KPIs as text and, when the values are hidden, the reason as text too, plus the
 * menu that downloads the KPIs of the course in each format. It runs no download: it emits
 * {@link download}.
 */
@Component({
  selector: 'app-course-kpi-card',
  imports: [GenericCard, GenericTitle, KpiExportMenuComponent, TPipe],
  templateUrl: './course-kpi-card.component.html',
  styleUrl: './course-kpi-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseKpiCardComponent {
  /** CSAT KPIs of the course. */
  readonly kpi = input.required<CsatKpi>();

  /** Readable name of the course; empty while the lookup has not answered. The id is never shown. */
  readonly courseName = input('');

  /** Whether something else blocks the download, e.g. another course is being downloaded. */
  readonly disabled = input(false);

  /** Whether the file of this course is being downloaded. */
  readonly downloading = input(false);

  /** Emitted when the user asks for the KPIs of this course in a format. */
  readonly download = output<KpiExportRequest>();

  /** The course name without blanks; empty while it is unknown, and then the card says so. */
  readonly name = computed(() => this.courseName().trim());

  /** Why the values are shown or hidden, read the same way as in the "General" tab. */
  private readonly status = computed(() => csatKpiStatus(this.kpi()));

  /** Whether the answers are below the PAR-18 threshold. */
  readonly insufficientSample = computed(() => this.status() === 'INSUFFICIENT_SAMPLE');

  /** Whether the scores are only visible after the course closes. */
  readonly availableAfterCourseClose = computed(
    () => this.status() === 'AVAILABLE_AFTER_COURSE_CLOSE',
  );

  /** The four KPIs, in the order of the "General" tab. */
  readonly items = computed<KpiItem[]>(() => {
    const kpi = this.kpi();
    const result: KpiItem[] = [
      {
        labelKey: 'admin.kpiDashboard.kpi.satisfaction.label',
        value: formatPercent(kpi.satisfiedPct),
        hintKey: 'admin.kpiDashboard.kpi.satisfaction.hint',
      },
      {
        labelKey: 'admin.kpiDashboard.kpi.detractors.label',
        value: formatPercent(kpi.detractorPct),
        hintKey: 'admin.kpiDashboard.kpi.detractors.hint',
      },
      {
        labelKey: 'admin.kpiDashboard.kpi.responses.label',
        value: kpi.responses.toString(),
        hintKey: 'admin.kpiDashboard.kpi.responses.hint',
      },
      {
        labelKey: 'admin.kpiDashboard.kpi.abstentions.label',
        value: formatCount(kpi.abstentions),
        hintKey: 'admin.kpiDashboard.kpi.abstentions.hint',
      },
    ];

    if (kpi.nps) {
      result.push({
        labelKey: 'admin.kpiDashboard.kpi.nps.label',
        value: formatNps(kpi.nps.score),
        hintKey: 'admin.kpiDashboard.kpi.nps.hint',
      });
    }

    if (kpi.participation) {
      result.push({
        labelKey: 'admin.kpiDashboard.kpi.participation.label',
        value: formatPercent(kpi.participation.ratePct),
        hintKey: 'admin.kpiDashboard.kpi.participation.hint',
      });
    }

    return result;
  });
}
