import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericDropdown,
  GenericEmptyState,
  GenericTable,
  GenericTableCell,
  type GenericMenuItem,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import type { CoinGrantEntryDto } from '../../data-access/coin-grants-audit.models';

/** i18n prefix of the texts of the tab. */
const KEYS = 'admin.backoffice.audit.coinGrants';

type BadgeTone = 'success' | 'danger' | 'neutral';

/** The texts of one entry, as the row and the card show them. */
interface CoinGrantRowView {
  rowId: string;
  when: string;
  responsible: string;
  type: string;
  tone: BadgeTone;
  voided: boolean;
  student: string;
  amount: string;
}

/**
 * Presentational table of one page of manual coin adjustments: when, who made it, credit or debit,
 * which student and how much. Every row opens its detail from its menu. People are named, never
 * shown by their id; a voided entry stays, marked as such.
 */
@Component({
  selector: 'app-coin-grants-audit-table',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButtonStyle,
    GenericDropdown,
    GenericEmptyState,
    GenericTable,
    GenericTableCell,
    TPipe,
  ],
  template: `
    @if (entries().length === 0) {
      <generic-empty-state
        [title]="'admin.backoffice.audit.coinGrants.table.emptyTitle' | t"
        [description]="'admin.backoffice.audit.coinGrants.table.emptyDescription' | t"
      />
    } @else if (view() === 'cards') {
      <ul class="audit-grid" role="list">
        @for (row of views(); track row.rowId) {
          <li class="audit-card">
            <div class="card-top">
              <span class="badges">
                <generic-badge [tone]="row.tone" size="sm">{{ row.type }}</generic-badge>
                @if (row.voided) {
                  <generic-badge tone="neutral" appearance="outline" size="sm">
                    {{ 'admin.backoffice.audit.coinGrants.status.voided' | t }}
                  </generic-badge>
                }
              </span>
              <span class="card-date">{{ row.when }}</span>
            </div>
            <h3 class="card-subject">{{ row.student }}</h3>
            <span class="card-amount" [class.voided]="row.voided">{{ row.amount }}</span>
            <span class="card-line">{{ row.responsible }}</span>
            <div class="table-actions">
              <button
                genericButton
                type="button"
                variant="link"
                size="sm"
                [attr.aria-label]="
                  'admin.backoffice.audit.coinGrants.table.viewDetailOf' | t: { name: row.student }
                "
                (click)="openDetail(row.rowId, $event)"
              >
                {{ 'admin.backoffice.audit.coinGrants.table.viewDetail' | t }}
              </button>
            </div>
          </li>
        }
      </ul>
    } @else {
      <generic-table
        [columns]="columns()"
        [rows]="rows()"
        [searchable]="false"
        [pageSize]="entries().length"
        [caption]="'admin.backoffice.audit.coinGrants.table.caption' | t"
      >
        <ng-template genericTableCell="type" let-row>
          <span class="badges">
            <generic-badge [tone]="row.tone" size="sm">{{ row.type }}</generic-badge>
            @if (row.voided) {
              <generic-badge tone="neutral" appearance="outline" size="sm">
                {{ 'admin.backoffice.audit.coinGrants.status.voided' | t }}
              </generic-badge>
            }
          </span>
        </ng-template>
        <ng-template genericTableCell="amount" let-row>
          <span class="amount" [class.voided]="row.voided">{{ row.amount }}</span>
        </ng-template>
        <!-- TODO(ui-kit#K3): GenericDropdown keeps the independent end pin; the built-in row menu cannot. -->
        <ng-template genericTableCell="actions" let-row>
          <div class="table-actions">
            <generic-dropdown
              iconOnly
              iconOnlyTouchTarget
              variant="ghost"
              size="sm"
              align="right"
              [label]="
                ('admin.backoffice.audit.coinGrants.table.columns.actions' | t) + ': ' + row.student
              "
              [items]="actions()"
              (itemSelect)="onTableAction(row.rowId, $event)"
            />
          </div>
        </ng-template>
      </generic-table>
    }
  `,
  styleUrl: './coin-grants-audit-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CoinGrantsAuditTableComponent {
  private readonly format = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);

  readonly entries = input.required<readonly CoinGrantEntryDto[]>();
  /** Names of the people the entries mention (students and responsibles), by account id. */
  readonly names = input<ReadonlyMap<string, string>>(new Map());
  /** True while those names are still being read, so a cell waits instead of saying "unnamed". */
  readonly resolving = input(false);
  /** How the page is laid out: a table, or one card per entry. */
  readonly view = input<'list' | 'cards'>('list');

  /** Emitted with the ledger entry id whose detail the ADMIN opens. */
  readonly detailRequested = output<string>();

  readonly actions = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    return [{ id: 'view-detail', label: this.i18n.t(`${KEYS}.table.viewDetail`) }];
  });

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (column: string): string => this.i18n.t(`${KEYS}.table.columns.${column}`);
    // No column sorts: the table holds one server page, newest first.
    return [
      { key: 'when', header: header('when') },
      { key: 'responsible', header: header('responsible') },
      { key: 'type', header: header('type') },
      { key: 'student', header: header('student') },
      { key: 'amount', header: header('amount'), align: 'right' },
      { key: 'actions', header: header('actions'), align: 'right' },
    ];
  });

  readonly views = computed<CoinGrantRowView[]>(() => {
    this.i18n.lang();
    return this.entries().map(entry => ({
      rowId: entry.ledgerEntryId,
      when: this.format.dateTime(entry.createdDatetime),
      responsible: this.personName(entry.requestedBy),
      type: this.i18n.t(`${KEYS}.operation.${entry.operation === 'DEBIT' ? 'debit' : 'credit'}`),
      tone: entry.operation === 'DEBIT' ? 'danger' : 'success',
      voided: entry.voided,
      student: this.personName(entry.studentId),
      amount: this.signedAmount(entry.amount),
    }));
  });

  readonly rows = computed<GenericTableRow[]>(() => this.views().map(view => ({ ...view })));

  protected onTableAction(id: string, action: GenericMenuItem): void {
    if (action.id === 'view-detail') this.openDetail(id);
  }

  /** Opens the detail of an entry; the click must not also select the row. */
  openDetail(rowId: string, event?: Event): void {
    event?.stopPropagation();
    this.detailRequested.emit(rowId);
  }

  private personName(id: string): string {
    const name = this.names().get(id);
    if (name) return name;
    return this.i18n.t(this.resolving() ? `${KEYS}.people.loading` : `${KEYS}.people.unnamed`);
  }

  /** The sign is written: a debit never reads as a credit, color or not. */
  private signedAmount(amount: number): string {
    const value = this.format.number(Math.abs(amount), '1.0-2');
    return amount < 0 ? `−${value}` : `+${value}`;
  }
}
