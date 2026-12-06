import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericButton, GenericDropdown, GenericMenuItem } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n';

import { AuditExportFormat, MAX_EXPORT_ROWS } from '../../data-access/admin-audit.models';

/** Formats the history can be downloaded in: JSON and CSV as the parameter catalog, and PDF. */
const EXPORT_FORMATS: GenericMenuItem[] = [
  { id: 'json', label: 'JSON' },
  { id: 'csv', label: 'CSV' },
  { id: 'pdf', label: 'PDF' },
];

/**
 * Export menu of the audit screen (FX-02, #11866): one "Exportar" dropdown with JSON, CSV and PDF,
 * the same control the parameter catalog uses. Presentational: it only emits the format the ADMIN picked;
 * the page reads the filtered history and saves the file. The dropdown has no disabled state, so
 * a disabled button takes its place while there is nothing to export or an export is running.
 */
@Component({
  selector: 'app-admin-audit-export',
  imports: [GenericButton, GenericDropdown, TPipe],
  template: `
    <div
      class="audit-export"
      role="group"
      [attr.aria-label]="'admin.backoffice.audit.export.groupLabel' | t: { max: maxRows }"
    >
      @if (disabled() || exporting()) {
        <generic-button variant="ghost" size="sm" [disabled]="true">
          {{
            (exporting()
              ? 'admin.backoffice.audit.export.exporting'
              : 'admin.backoffice.audit.export.label'
            ) | t
          }}
        </generic-button>
      } @else {
        <generic-dropdown
          align="right"
          [label]="'admin.backoffice.audit.export.label' | t"
          [items]="menuItems()"
          (itemSelect)="onSelect($event)"
        />
      }
    </div>
  `,
  styleUrl: './admin-audit-export.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminAuditExportComponent {
  /** True when there is nothing to export: loading, failed or empty history. */
  readonly disabled = input(false);

  /** True while the page reads the history for an export. */
  readonly exporting = input(false);

  /** Emits the format the ADMIN wants to download. */
  readonly exportRequested = output<AuditExportFormat>();

  /** Formats this source offers; the Backoffice prints the PDF of both tabs. */
  readonly formats = input<AuditExportFormat[]>(['json', 'csv', 'pdf']);
  readonly maxRows = MAX_EXPORT_ROWS;
  readonly menuItems = computed(() =>
    EXPORT_FORMATS.filter(item => this.formats().includes(item.id as AuditExportFormat)),
  );

  onSelect(item: GenericMenuItem): void {
    this.request(item.id as AuditExportFormat);
  }

  request(format: AuditExportFormat): void {
    if (!this.disabled() && !this.exporting()) {
      this.exportRequested.emit(format);
    }
  }
}
