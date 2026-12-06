import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericDropdown, GenericMenuItem } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n';
import {
  REPORT_EXPORT_FORMATS,
  ReportExportFormat,
} from '../../../07-admin-dashboard-shell/services/report-export.models';
import { KpiExportRequest } from '../../data-access/kpi-dashboard.service';

/**
 * "Descargar" menu of the KPI dashboard (HU22): one entry per format the backend generates, taken
 * from the same list as the report export panel, so a new format shows up in both at once. It
 * runs no download: it emits {@link exportRequested} for its course, or for the platform when the
 * course is null.
 */
@Component({
  selector: 'app-kpi-export-menu',
  imports: [GenericDropdown],
  template: `
    <generic-dropdown
      align="right"
      [label]="triggerLabel()"
      [items]="items()"
      (itemSelect)="pick($event)"
    />
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class KpiExportMenuComponent {
  private readonly i18n = inject(I18nPort);

  /** Course the menu downloads; null downloads the platform. */
  readonly courseId = input<string | null>(null);

  /** Whether something else blocks the download, e.g. another file is being downloaded. */
  readonly disabled = input(false);

  /** Whether this menu's file is being downloaded. */
  readonly downloading = input(false);

  /** Emitted with the course and the format picked. */
  readonly exportRequested = output<KpiExportRequest>();

  /** "Descargar", or "Descargando…" while the file is on its way. */
  readonly triggerLabel = computed(() =>
    this.i18n.t(
      this.downloading()
        ? 'admin.kpiDashboard.export.buttonDownloading'
        : 'admin.kpiDashboard.export.button',
    ),
  );

  /**
   * The available formats. The kit dropdown has no disabled trigger, so while a download runs
   * every entry is disabled instead: picking one does nothing.
   */
  readonly items = computed<GenericMenuItem[]>(() => {
    const blocked = this.disabled() || this.downloading();
    return REPORT_EXPORT_FORMATS.filter(option => option.available).map(option => ({
      id: option.format,
      label: option.label,
      disabled: blocked,
    }));
  });

  /** @param item the picked format entry */
  pick(item: GenericMenuItem): void {
    if (item.disabled || this.disabled() || this.downloading()) {
      return;
    }
    this.exportRequested.emit({
      courseId: this.courseId(),
      format: item.id as ReportExportFormat,
    });
  }
}
