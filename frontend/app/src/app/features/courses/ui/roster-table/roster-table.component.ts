import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import {
  GenericBadge,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  Tone,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RosterStudent } from '../../data-access/roster.models';

/** Columns of the official padron: email, legajo, channel and status. */
const ROSTER_COLUMN_KEYS = ['institutionalEmail', 'studentNumber', 'originChannel', 'status'];

const STATUS_TONES: Record<string, Tone> = {
  REQUESTED: 'gold',
  APPROVED: 'primary',
  ENROLLED: 'success',
  EXPIRED: 'neutral',
};

const CHANNEL_TONES: Record<string, Tone> = {
  MANUAL_PROFESOR: 'secondary',
  CSV_PROFESOR: 'primary',
  AUTO_ENROLLMENT_STUDENT: 'success',
};

/**
 * Presentational table for the official cohort roster following the unified
 * padron structure: institutional email as the primary identifier, with badges
 * for the entry channel and the lifecycle status.
 *
 * Built on the institutional `GenericTable`, using its projected cell templates
 * for the badge cells, so accessibility (keyboard, semantics) and styling stay
 * owned by the library instead of being reimplemented per feature.
 */
@Component({
  selector: 'app-roster-table',
  standalone: true,
  imports: [GenericBadge, GenericTable, GenericTableCell, TPipe],
  template: `
    <div class="roster-table" role="region" [attr.aria-label]="'courses.rosterTable.aria' | t">
      <generic-table
        [caption]="'courses.rosterTable.aria' | t"
        [columns]="columns()"
        [rows]="rows()"
        [searchable]="false"
        [pageSize]="rows().length"
        [emptyMessage]="'courses.rosterTable.empty' | t"
      >
        <ng-template genericTableCell="institutionalEmail" let-row>
          <span class="email-cell">{{ row.institutionalEmail }}</span>
        </ng-template>
        <ng-template genericTableCell="studentNumber" let-row>
          <span [class.pending-value]="!row.studentNumber">
            {{ row.studentNumber || ('courses.rosterTable.noStudentNumber' | t) }}
          </span>
        </ng-template>
        <ng-template genericTableCell="originChannel" let-row>
          <generic-badge [tone]="channelTone(row.originChannel)" appearance="outline" size="sm">
            {{ channelLabel(row.originChannel) }}
          </generic-badge>
        </ng-template>
        <ng-template genericTableCell="status" let-row>
          <generic-badge [tone]="statusTone(row.status)" appearance="outline" size="sm">
            {{ statusLabel(row.status) }}
          </generic-badge>
        </ng-template>
      </generic-table>
    </div>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }

    .email-cell {
      font-weight: 700;
    }

    .pending-value {
      color: var(--tpi-text-secondary);
      font-style: italic;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RosterTableComponent {
  /** Students of the current roster page. */
  readonly students = input.required<RosterStudent[]>();

  private readonly i18n = inject(I18nPort);

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return ROSTER_COLUMN_KEYS.map(key => ({
      key,
      header: this.i18n.t(`courses.rosterTable.columns.${key}`),
    }));
  });

  /** Rows mapped to the value-only contract expected by the GenericTable. */
  readonly rows = computed<GenericTableRow[]>(() =>
    this.students().map(student => ({
      institutionalEmail: student.institutionalEmail,
      studentNumber: student.studentNumber ?? null,
      originChannel: student.originChannel ?? null,
      status: student.status,
    })),
  );

  readonly statusLabel = (status: unknown): string => {
    if (typeof status !== 'string') return '';
    const key = `courses.rosterTable.statuses.${status}`;
    return this.i18n.has(key) ? this.i18n.t(key) : status;
  };
  readonly statusTone = (status: unknown): Tone =>
    typeof status === 'string' ? (STATUS_TONES[status] ?? 'neutral') : 'neutral';
  readonly channelLabel = (channel: unknown): string => {
    const key = `courses.rosterTable.channels.${String(channel)}`;
    return this.i18n.t(
      typeof channel === 'string' && this.i18n.has(key) ? key : 'courses.rosterTable.unknown',
    );
  };
  readonly channelTone = (channel: unknown): Tone =>
    typeof channel === 'string' ? (CHANNEL_TONES[channel] ?? 'neutral') : 'neutral';
}
