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

import { SystemSettingsService } from '../../../../../../core/config/system-settings';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { RoleLabelPipe } from '../../../../../../core/utils/role-label.pipe';
import {
  auditFieldLabel,
  auditReasonLabel,
  auditValueLabel,
  rawReasonOf,
} from '../../data-access/audit-diff.labels';
import { AUDIT_SORT_FIELDS, AuditEntry } from '../../data-access/admin-audit.models';
import {
  changeSummary,
  changedFieldCount,
  createdFieldCount,
  hasChange,
  isCreation,
  isPlainObject,
  isRemoval,
  removedFieldCount,
} from '../../data-access/audit-diff.view';
import {
  auditActorDisplay,
  courseCohortDisplayName,
  formatAuditTimestamp,
  isUuid,
  meaningfulSummaryLabel,
  personLabel,
  resourceKeyOf,
  resourceOf,
} from '../../data-access/audit-entry.view';
import {
  eventGroup,
  eventLabelKey,
  entityTypeLabelKey,
  eventTone,
  serviceRoleLabelKey,
} from '../../data-access/audit-event-types';

/** Placeholder for a value T01 did not report. */
export const MISSING_VALUE = '—';

/** The visible text of every cell of one entry, which the table row and the card both show. */
interface AuditRowView {
  eventId: string;
  /** ISO instant, so the table's own sort agrees with the backend's. */
  occurredAt: string;
  occurredAtText: string;
  actor: string;
  role: string;
  action: string;
  /** Raw event code: it keeps the badge tone. */
  actionCode: string;
  resource: string;
  resourceKey: string;
  kind: string;
  reason: string;
  change: string;
  hasChange: boolean;
}

/** i18n prefix of the table texts. */
const TABLE_KEYS = 'admin.backoffice.audit.table';

/**
 * Presentational table of one page of the administrative audit history
 * (S2, HU03): date, user, event, affected record (its name, its key and the change, one column
 * each) and the action. Every row opens its detail, which holds the
 * before/after comparison and the trace: support reads the trace, an ADMIN scanning changes does
 * not need it in the grid.
 *
 * Backend codes are shown by their name in the active language; a code that has no name yet is
 * shown as it came, so two different values never look alike on a screen meant to trace them.
 * The rows hold the visible text of every cell.
 */
@Component({
  selector: 'app-admin-audit-table',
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
  // RoleLabelPipe names the person roles exactly as the rest of the app does.
  providers: [RoleLabelPipe],
  template: `
    @if (entries().length === 0) {
      <generic-empty-state
        [title]="'admin.backoffice.audit.table.emptyTitle' | t"
        [description]="'admin.backoffice.audit.table.emptyDescription' | t"
      />
    } @else if (view() === 'cards') {
      <ul class="audit-grid" role="list">
        @for (row of views(); track row.eventId) {
          <li class="audit-card">
            <div class="card-top">
              <generic-badge [tone]="tone(row.actionCode)" size="sm">
                {{ row.action }}
              </generic-badge>
              <span class="card-date">{{ row.occurredAtText }}</span>
            </div>
            <h3 class="card-subject">{{ row.resource }}</h3>
            <span class="card-line">
              {{ row.actor }}
              @if (row.role) {
                · {{ row.role }}
              }
            </span>
            <span class="card-line">
              {{ 'admin.backoffice.audit.table.columns.kind' | t }}: {{ row.kind }}
            </span>
            @if (row.reason) {
              <span class="card-line reason">
                {{ 'admin.backoffice.audit.table.columns.reason' | t }}: {{ row.reason }}
              </span>
            }
            @if (row.change) {
              <span class="card-line change">{{ row.change }}</span>
            }
            <div class="table-actions">
              <button
                genericButton
                type="button"
                variant="link"
                size="sm"
                [attr.aria-label]="
                  'admin.backoffice.audit.table.viewDetailOf' | t: { name: row.resource }
                "
                (click)="openChange(row.eventId, $event)"
              >
                {{ 'admin.backoffice.audit.table.viewDetail' | t }}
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
        [caption]="'admin.backoffice.audit.table.caption' | t"
        (sortChange)="onSortChange($event.key, $event.direction)"
      >
        <!-- The cell holds the ISO instant, so the table's own sort agrees with the backend's;
             the person reads it in the fixed audit format (24h, as in the exports). -->
        <ng-template genericTableCell="occurredAt" let-row>{{ row.occurredAtText }}</ng-template>
        <ng-template genericTableCell="actor" let-row>
          <div class="cell-line">
            <span class="cell-title">{{ row.actor }}</span>
            <!-- The parameter history records no role: a missing one is left out, not shown as "—". -->
            @if (row.role) {
              <span class="cell-sub">{{ row.role }}</span>
            }
          </div>
        </ng-template>
        <ng-template genericTableCell="action" let-row>
          <generic-badge [tone]="tone(row.actionCode)" size="sm">{{ row.action }}</generic-badge>
        </ng-template>
        <ng-template genericTableCell="resource" let-row>
          <span class="cell-title">{{ row.resource }}</span>
        </ng-template>
        <ng-template genericTableCell="change" let-row>
          <span class="change">{{ row.change }}</span>
        </ng-template>
        <ng-template genericTableCell="reason" let-row>
          <span class="reason">{{ row.reason }}</span>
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
              [label]="('admin.backoffice.audit.table.columns.actions' | t) + ': ' + row.resource"
              [items]="actions()"
              (itemSelect)="onTableAction(row.eventId, $event)"
            />
          </div>
        </ng-template>
      </generic-table>
    }
  `,
  styleUrl: './admin-audit-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminAuditTableComponent {
  private readonly systemSettings = inject(SystemSettingsService);
  private readonly i18n = inject(I18nPort);
  private readonly roleLabel = inject(RoleLabelPipe);

  readonly entries = input.required<AuditEntry[]>();
  /** Names of the accounts the entries mention, by account id; an id is never shown as it is. */
  readonly names = input<ReadonlyMap<string, string>>(new Map());
  /** Course names by cohort id, passed down by the page container to name unlabeled cohort events. */
  readonly courseNames = input<ReadonlyMap<string, string>>(new Map());
  /** True while those names are still being read, so a cell waits instead of saying "unnamed". */
  readonly resolving = input(false);
  /** How the page is laid out: a table, or one card per entry. */
  readonly view = input<'list' | 'cards'>('list');

  /** Emitted with the `eventId` of the entry whose detail the ADMIN opens. */
  readonly changeRequested = output<string>();

  /** Emitted with the order the ADMIN picked on a header, as the backend names it (`entity_name,asc`). */
  readonly sortRequested = output<string>();

  /** Passes the sort of a header on, once it is one the backend can order by. */
  protected onSortChange(key: string, direction: string): void {
    const field = AUDIT_SORT_FIELDS[key];
    if (field !== undefined) {
      this.sortRequested.emit(`${field},${direction === 'desc' ? 'desc' : 'asc'}`);
    }
  }

  // The administrator explicitly requested the menu even for this single action.
  readonly actions = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    return [
      {
        id: 'view-detail',
        label: this.i18n.t('admin.backoffice.audit.table.viewDetail'),
      },
    ];
  });

  protected onTableAction(id: string, action: GenericMenuItem): void {
    if (action.id === 'view-detail') {
      this.openChange(id);
    }
  }

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (column: string): string => this.i18n.t(`${TABLE_KEYS}.columns.${column}`);
    return [
      // These headers request whole-history ordering through AUDIT_SORT_FIELDS.
      // The change is computed on screen and has no backend sort field.
      { key: 'occurredAt', header: header('occurredAt'), sortable: true },
      { key: 'actor', header: header('user'), sortable: true },
      { key: 'action', header: header('event'), sortable: true },
      { key: 'resource', header: header('resource'), sortable: true },
      // The change has its own column, so the name stays readable at a glance.
      { key: 'change', header: header('change'), width: '12rem' },
      { key: 'kind', header: header('kind'), sortable: true },
      { key: 'reason', header: header('reason'), width: '14rem' },
      // The detail menu remains reachable while the table scrolls horizontally.
      { key: 'actions', header: header('actions'), align: 'right', sticky: 'end', width: '5rem' },
    ];
  });

  protected readonly tone = (code: unknown): ReturnType<typeof eventTone> =>
    eventTone(String(code));

  /**
   * One row per entry with the visible text of every cell; `actionCode` keeps the badge tone.
   * The resource is the current name of the entity when the backend sends it (`summaryLabel`),
   * `resourceKey` is its key, and `change` is the short form of its before/after (`3 → 5`); each
   * one is the text of its own column.
   */
  readonly views = computed<AuditRowView[]>(() => {
    this.i18n.lang();
    const naming = {
      unnamed: this.i18n.t(`${TABLE_KEYS}.unnamedPerson`),
      resolving: this.resolving(),
    };
    const names = this.names();
    const courseNames = this.courseNames();
    const { numberLocale, timeZone } = this.systemSettings.settings();
    const translate = (key: string): string => this.i18n.t(key);
    return this.entries().map(entry => {
      const rawReason = rawReasonOf(entry);
      return {
        eventId: entry.eventId,
        occurredAt: entry.occurredAt,
        // The audit trail has one fixed format (24h, same as the exports), not the SYS-03 pattern.
        occurredAtText:
          formatAuditTimestamp(entry.occurredAt, numberLocale, timeZone) || MISSING_VALUE,
        actor: auditActorDisplay(entry, { names, naming, translate }),
        role: this.roleName(entry.role),
        action: this.named(eventLabelKey(entry.eventType), entry.eventType),
        actionCode: entry.eventType,
        resource: this.resourceName(entry, names, naming, courseNames),
        resourceKey: resourceKeyOf(entry),
        kind: this.kindName(entry.entityType),
        reason: rawReason !== null ? auditReasonLabel(this.i18n, rawReason) : '',
        change: this.changeText(entry),
        hasChange: hasChange(entry),
      };
    });
  });

  readonly rows = computed<GenericTableRow[]>(() =>
    this.views().map(view => ({ ...view, reason: view.reason || MISSING_VALUE })),
  );

  /** Known entity kinds are translated; unknown kinds remain distinct for traceability. */
  private kindName(kind: string | null | undefined): string {
    const value = kind?.trim() ?? '';
    const key: string | null = entityTypeLabelKey(value);
    if (value === '') {
      return MISSING_VALUE;
    }
    return key !== null && this.i18n.has(key) ? this.i18n.t(key) : value;
  }

  /** Current name of the entity when recorded, resolving courses via catalog, snapshot, or localized fallback. */
  private resourceName(
    entry: AuditEntry,
    names: ReadonlyMap<string, string>,
    naming: { unnamed: string; resolving: boolean },
    courseNames: ReadonlyMap<string, string>,
  ): string {
    const name = meaningfulSummaryLabel(entry);
    if (name !== '') {
      return name;
    }
    if (entry.entityType === 'COURSE_COHORT') {
      const resolved = courseCohortDisplayName(entry, courseNames);
      return resolved !== ''
        ? resolved
        : this.i18n.t('admin.backoffice.audit.diff.values.unnamedCourse');
    }
    return personLabel(resourceOf(entry), names, naming);
  }

  /** Opens the detail of an entry; the click must not also select the row. */
  openChange(eventId: string, event?: Event): void {
    event?.stopPropagation();
    this.changeRequested.emit(eventId);
  }

  /** The name behind an i18n key; without one, the code as it came, or "—" when it is missing. */
  private named(key: string | null, raw: string | null | undefined): string {
    if (key) {
      return this.i18n.t(key);
    }
    return raw?.trim() ? raw : MISSING_VALUE;
  }

  /**
   * A service call is named here; a person's role (or any other value) by `RoleLabelPipe`. Empty
   * when the entry records no role, so the cell shows nothing instead of a placeholder.
   */
  private roleName(role: string | null | undefined): string {
    if (!role?.trim()) {
      return '';
    }
    const serviceKey = serviceRoleLabelKey(role);
    return serviceKey ? this.i18n.t(serviceKey) : this.roleLabel.transform(role);
  }

  /**
   * `3 → 5`, `Nuevo: 5`, `Quitado: 3`, `Campos del nuevo registro: 9` (a created object),
   * `Campos quitados: 9` (a removed object) or `Campos que cambiaron: 2`; empty for an entry
   * without a comparison. A removal is named in words, as the drawer does, so the row never ends
   * in `3 →`.
   */
  private changeText(entry: AuditEntry): string {
    if (!hasChange(entry)) {
      return '';
    }
    if (
      eventGroup(entry.eventType) === 'courses' &&
      isCreation(entry) &&
      isPlainObject(entry.newValue)
    ) {
      const courseChange = this.courseChangeText(entry.eventType, entry.newValue);
      if (courseChange !== null) {
        return courseChange;
      }
    }
    const summary = changeSummary(entry);
    if (summary === null && isCreation(entry)) {
      // A new object did not change any field: it starts with them.
      return this.i18n.t(`${TABLE_KEYS}.createdFields`, { count: createdFieldCount(entry) });
    }
    if (summary === null && isRemoval(entry)) {
      return this.i18n.t(`${TABLE_KEYS}.removedFields`, { count: removedFieldCount(entry) });
    }
    if (summary === null) {
      return this.i18n.t(`${TABLE_KEYS}.changedFields`, { count: changedFieldCount(entry) });
    }
    if (summary.before === null) {
      return this.i18n.t(`${TABLE_KEYS}.createdValue`, { value: summary.after ?? '' });
    }
    if (summary.after === null) {
      return this.i18n.t(`${TABLE_KEYS}.removedValue`, { value: summary.before });
    }
    return `${summary.before} → ${summary.after}`;
  }

  /** Summarizes single-state course event snapshots cleanly without "new record" wording. */
  private courseChangeText(eventType: string, snapshot: Record<string, unknown>): string | null {
    if (eventType === 'COURSE_COHORT_AI_TOGGLED') {
      const raw = snapshot['ai_enabled'] ?? snapshot['aiEnabled'];
      if (typeof raw === 'boolean') {
        return `${auditFieldLabel(this.i18n, 'ai_enabled')}: ${auditValueLabel(this.i18n, 'ai_enabled', raw, String(raw))}`;
      }
    }
    if (eventType === 'COURSE_COHORT_ACTIVATED' || eventType === 'COURSE_COHORT_ARCHIVED') {
      const status = snapshot['status'];
      if (typeof status === 'string' && status.trim() !== '') {
        return auditValueLabel(this.i18n, 'status', status, status);
      }
    }
    if (eventType === 'PROFESSOR_ASSIGNED' || eventType === 'PROFESSOR_UNASSIGNED') {
      const rawName = snapshot['professor_name'] ?? snapshot['professorName'];
      const rawId = snapshot['professor_id'] ?? snapshot['professorId'];
      const professor =
        typeof rawName === 'string' && rawName.trim() !== '' && !isUuid(rawName)
          ? rawName.trim()
          : typeof rawId === 'string' && rawId.trim() !== ''
            ? auditValueLabel(this.i18n, 'professor_id', rawId, rawId)
            : '';
      const rawRole = snapshot['role'];
      const role =
        typeof rawRole === 'string' && rawRole.trim() !== ''
          ? auditValueLabel(this.i18n, 'role', rawRole, rawRole)
          : '';
      if (professor && role) return `${professor} · ${role}`;
      if (professor) return professor;
      if (role) return role;
    }
    return null;
  }
}
