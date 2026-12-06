import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericDropdown,
  GenericEmptyState,
  GenericMenuItem,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { MISSING_VALUE } from '../../data-access/audit-entry.view';
import {
  USERS_AUDIT_SORT_FIELDS,
  UserAuditAction,
  UserAuditEntry,
} from '../../data-access/users-audit.models';
import {
  userAuditActionLabel,
  userAuditActorLabel,
  userAuditKindLabel,
  userAuditSubjectLabel,
} from '../../data-access/users-audit.labels';
import { userAuditAction } from '../../data-access/users-audit.view';

type BadgeTone = 'primary' | 'secondary' | 'gold' | 'success' | 'danger' | 'neutral';

/** Badge tone of each action; the label says the action too, so the color is never the only cue. */
const ACTION_TONES: Readonly<Record<UserAuditAction, BadgeTone>> = {
  created: 'success',
  removed: 'danger',
  restored: 'success',
  roleChanged: 'gold',
  statusChanged: 'secondary',
  updated: 'neutral',
  unchanged: 'neutral',
};

/** The texts of one entry, as the table row and the card show them. */
interface UserAuditRowView {
  rowId: string;
  changedAtLabel: string;
  actor: string;
  action: string;
  tone: BadgeTone;
  kind: string;
  subject: string;
}

/** i18n prefix of the users and access texts. */
const USERS_KEYS = 'admin.backoffice.audit.users';

/**
 * Presentational table of one page of the users and access history: when, who, what happened,
 * which kind of record and which record. Every row opens its detail. People are named, never shown
 * by their account id; the record is named by its own data as it was in that state.
 */
@Component({
  selector: 'app-users-audit-table',
  standalone: true,
  imports: [
    GenericBadge,
    GenericDropdown,
    GenericButtonStyle,
    GenericEmptyState,
    GenericTable,
    GenericTableCell,
    TPipe,
  ],
  template: `
    @if (entries().length === 0) {
      <generic-empty-state
        [title]="'admin.backoffice.audit.users.table.emptyTitle' | t"
        [description]="'admin.backoffice.audit.users.table.emptyDescription' | t"
      />
    } @else if (view() === 'cards') {
      <ul class="audit-grid" role="list">
        @for (row of views(); track row.rowId) {
          <li class="audit-card">
            <div class="card-top">
              <generic-badge [tone]="row.tone" size="sm">{{ row.action }}</generic-badge>
              <span class="card-date">{{ row.changedAtLabel }}</span>
            </div>
            <h3 class="card-subject">{{ row.subject }}</h3>
            <span class="card-line">{{ row.kind }}</span>
            <span class="card-line">{{ row.actor }}</span>
            <div class="table-actions">
              <button
                genericButton
                type="button"
                variant="link"
                size="sm"
                [attr.aria-label]="
                  'admin.backoffice.audit.users.table.viewDetailOf' | t: { name: row.subject }
                "
                (click)="openDetail(row.rowId, $event)"
              >
                {{ 'admin.backoffice.audit.users.table.viewDetail' | t }}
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
        [caption]="'admin.backoffice.audit.users.table.caption' | t"
        (sortChange)="onSortChange($event.key, $event.direction)"
      >
        <ng-template genericTableCell="changedAt" let-row>
          {{ row.changedAtLabel }}
        </ng-template>
        <ng-template genericTableCell="actor" let-row>{{ row.actorLabel }}</ng-template>
        <ng-template genericTableCell="kind" let-row>{{ row.kindLabel }}</ng-template>
        <ng-template genericTableCell="subject" let-row>{{ row.subjectLabel }}</ng-template>
        <ng-template genericTableCell="action" let-row>
          <generic-badge [tone]="row.tone" size="sm">{{ row.actionLabel }}</generic-badge>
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
                ('admin.backoffice.audit.users.table.columns.actions' | t) + ': ' + row.subjectLabel
              "
              [items]="actions()"
              (itemSelect)="onTableAction(row.rowId, $event)"
            />
          </div>
        </ng-template>
      </generic-table>
    }
  `,
  styleUrl: './users-audit-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class UsersAuditTableComponent {
  private readonly format = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);

  readonly entries = input.required<UserAuditEntry[]>();
  /** Names of the accounts the entries mention, by account id. */
  readonly names = input<ReadonlyMap<string, string>>(new Map());
  /** True while those names are still being read, so a cell waits instead of saying "unnamed". */
  readonly resolving = input(false);
  /** How the page is laid out: a table, or one card per entry. */
  readonly view = input<'list' | 'cards'>('list');

  /** Emitted with the `rowId` of the entry whose detail the ADMIN opens. */
  readonly detailRequested = output<string>();

  /** Requests one server order rather than sorting a page by its translated labels. */
  readonly sortRequested = output<string>();

  protected onSortChange(key: string, direction: 'asc' | 'desc'): void {
    if (Object.hasOwn(USERS_AUDIT_SORT_FIELDS, key)) {
      this.sortRequested.emit(USERS_AUDIT_SORT_FIELDS[key] + ',' + direction);
    }
  }

  // The administrator explicitly requested the menu even for this single action.
  readonly actions = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    return [
      {
        id: 'view-detail',
        label: this.i18n.t('admin.backoffice.audit.users.table.viewDetail'),
      },
    ];
  });

  protected onTableAction(id: string, action: GenericMenuItem): void {
    if (action.id === 'view-detail') {
      this.openDetail(id);
    }
  }

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (column: string): string => this.i18n.t(`${USERS_KEYS}.table.columns.${column}`);
    return [
      { key: 'changedAt', header: header('changedAt'), sortable: true },
      { key: 'actor', header: header('actor'), sortable: true },
      { key: 'action', header: header('action'), sortable: true },
      { key: 'kind', header: header('kind'), sortable: true },
      { key: 'subject', header: header('subject'), sortable: true },
      // The detail menu remains reachable while the table scrolls horizontally.
      { key: 'actions', header: header('actions'), align: 'right', sticky: 'end', width: '5rem' },
    ];
  });

  /** What the table row and the card of one entry show. */
  readonly views = computed<UserAuditRowView[]>(() => {
    this.i18n.lang();
    const naming = { names: this.names(), resolving: this.resolving() };
    return this.entries().map(entry => {
      const action = userAuditAction(entry);
      return {
        rowId: entry.rowId,
        changedAtLabel: this.format.dateTime(entry.changedAt) || MISSING_VALUE,
        actor: userAuditActorLabel(this.i18n, entry, naming),
        action: userAuditActionLabel(this.i18n, entry),
        tone: ACTION_TONES[action],
        kind: userAuditKindLabel(this.i18n, entry.entityType),
        subject: userAuditSubjectLabel(this.i18n, entry),
      };
    });
  });

  // Keep sort keys off the row: the kit comparator sees equal values and preserves server order.
  // Templates read separate display fields, so translated labels never reorder the server page.
  readonly rows = computed<GenericTableRow[]>(() =>
    this.views().map(view => ({
      rowId: view.rowId,
      changedAtLabel: view.changedAtLabel,
      actorLabel: view.actor,
      actionLabel: view.action,
      tone: view.tone,
      kindLabel: view.kind,
      subjectLabel: view.subject,
    })),
  );

  /** Opens the detail of an entry; the click must not also select the row. */
  openDetail(rowId: string, event?: Event): void {
    event?.stopPropagation();
    this.detailRequested.emit(rowId);
  }
}
