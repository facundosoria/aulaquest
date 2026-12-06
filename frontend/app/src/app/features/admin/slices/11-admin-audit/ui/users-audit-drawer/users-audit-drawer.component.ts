import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericCallout,
  GenericCard,
  GenericDataItem,
  GenericDataList,
  GenericDrawer,
  GenericIcon,
  GenericIconName,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { RoleLabelPipe } from '../../../../../../core/utils/role-label.pipe';
import { MISSING_VALUE, isUuid } from '../../data-access/audit-entry.view';
import { UserAuditEntry } from '../../data-access/users-audit.models';
import {
  userAuditActionLabel,
  userAuditCodeLabel,
  userAuditKindLabel,
  userAuditSubjectLabel,
} from '../../data-access/users-audit.labels';
import { userAuditAction, userAuditChange } from '../../data-access/users-audit.view';
import { AuditDiffComponent } from '../audit-diff/audit-diff.component';

/** Where the record's previous state is: not asked, on its way, read, or unreadable. */
export type PreviousStateStatus = 'idle' | 'loading' | 'loaded' | 'failed';

/** i18n prefix of the users and access texts. */
const USERS_KEYS = 'admin.backoffice.audit.users';

/**
 * Side drawer with the detail of one users and access entry: one sentence with who did what, who,
 * what and when, and the comparison of what changed against the record's previous state (or the
 * data a new record started with). Values read as the ADMIN reads them: roles and states by their
 * names, yes/no, local dates, and people by name, never by their account id.
 */
@Component({
  selector: 'app-users-audit-drawer',
  standalone: true,
  imports: [
    GenericBadge,
    GenericCallout,
    GenericCard,
    GenericDataList,
    GenericDrawer,
    GenericIcon,
    GenericTitle,
    OverlayFocusDirective,
    TPipe,
    AuditDiffComponent,
  ],
  providers: [RoleLabelPipe],
  template: `
    <generic-drawer
      [open]="entry() !== null"
      side="right"
      [size]="drawerSize()"
      [title]="title()"
      [subtitle]="kind()"
      [closeLabel]="'admin.backoffice.audit.users.detail.close' | t"
      (closed)="closed.emit()"
    >
      @if (entry()) {
        <div class="event-summary">
          <generic-card padding="sm" outlineColor="primary">
            <div class="summary-layout">
              <span class="summary-icon" aria-hidden="true">
                <generic-icon [name]="eventIcon()" [size]="28" />
              </span>
              <div class="summary-content">
                <p class="summary">{{ summary() }}</p>
                <generic-badge tone="primary" size="sm">{{ event() }}</generic-badge>
              </div>
            </div>
          </generic-card>
        </div>
        <section class="event-context" aria-labelledby="users-audit-event-heading">
          <div class="section-heading">
            <generic-title id="users-audit-event-heading" [level]="3">
              {{ 'admin.backoffice.audit.detail.eventInformation' | t }}
            </generic-title>
          </div>
          <generic-card padding="sm">
            <generic-data-list class="context" [items]="context()" [columns]="3" />
          </generic-card>
        </section>
        @switch (comparison().state) {
          @case ('loading') {
            <p class="note" role="status">
              {{ 'admin.backoffice.audit.users.detail.loadingPrevious' | t }}
            </p>
          }
          @case ('failed') {
            <generic-callout tone="warning">
              <p>{{ 'admin.backoffice.audit.users.detail.previousFailed' | t }}</p>
            </generic-callout>
          }
          @case ('unchanged') {
            <p class="note">{{ 'admin.backoffice.audit.users.detail.unchanged' | t }}</p>
          }
          @case ('ready') {
            <section class="comparison" aria-labelledby="users-audit-change-heading">
              <div class="section-heading">
                <generic-title id="users-audit-change-heading" [level]="3">
                  {{ comparison().heading }}
                </generic-title>
              </div>
              <app-audit-diff
                [oldValue]="comparison().oldValue"
                [newValue]="comparison().newValue"
                [subject]="title()"
              />
            </section>
          }
        }
      }
    </generic-drawer>
  `,
  styleUrl: '../audit-detail.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class UsersAuditDrawerComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly roleLabel = inject(RoleLabelPipe);

  /** Entry whose detail is shown; null keeps the drawer closed. */
  readonly entry = input<UserAuditEntry | null>(null);
  /** Who wrote the state, already named; empty when no author was recorded. */
  readonly actor = input('');
  /** The record's state right before the entry, once read. */
  readonly previous = input<UserAuditEntry | null>(null);
  /** Where that previous state is. */
  readonly previousStatus = input<PreviousStateStatus>('idle');
  /** Names of the accounts the entry mentions, by account id. */
  readonly names = input<ReadonlyMap<string, string>>(new Map());

  /** Emitted when the ADMIN closes the drawer (button, `Esc` or backdrop). */
  readonly closed = output<void>();

  /**
   * Same criterion as the parameter drawer, the shape of the data: a user entry always compares
   * an object, so it is wide whenever it changes fields (never for a creation, whose
   * changedFields is null). It is read from the entry because the previous state is not here yet,
   * and deciding on it later would make the drawer jump in width.
   */
  readonly drawerSize = computed<'md' | 'lg'>(() =>
    (this.entry()?.changedFields?.length ?? 0) > 0 ? 'lg' : 'md',
  );

  readonly event = computed(() => {
    this.i18n.lang();
    const entry = this.entry();
    return entry ? userAuditActionLabel(this.i18n, entry) : '';
  });

  readonly eventIcon = computed<GenericIconName>(() => {
    const entry = this.entry();
    switch (entry ? userAuditAction(entry) : '') {
      case 'created':
        return 'plus';
      case 'removed':
        return 'trash';
      case 'restored':
        return 'undo';
      case 'roleChanged':
        return 'users';
      case 'statusChanged':
        return 'sliders';
      default:
        return 'edit';
    }
  });

  /** The record, by its own data; a settings row by its kind. */
  readonly title = computed(() => {
    this.i18n.lang();
    const entry = this.entry();
    return entry ? userAuditSubjectLabel(this.i18n, entry) : '';
  });

  readonly kind = computed(() => {
    this.i18n.lang();
    const entry = this.entry();
    return entry ? userAuditKindLabel(this.i18n, entry.entityType) : '';
  });

  /** "Ana Pérez cambió el rol de «Beto Gómez»."; worded without an actor when none was recorded. */
  readonly summary = computed(() => {
    this.i18n.lang();
    const entry = this.entry();
    if (!entry) {
      return '';
    }
    const actor = this.actor().trim();
    const key = `${USERS_KEYS}.summary.${userAuditAction(entry)}${actor === '' ? 'NoActor' : ''}`;
    return this.i18n.t(key, { actor, subject: this.title() });
  });

  /** Who, what happened and when, saying so when no author was recorded. */
  readonly context = computed<GenericDataItem[]>(() => {
    this.i18n.lang();
    const entry = this.entry();
    if (!entry) {
      return [];
    }
    const label = (name: string): string => this.i18n.t(`${USERS_KEYS}.detail.${name}`);
    return [
      {
        label: label('who'),
        value: this.actor().trim() || this.i18n.t(`${USERS_KEYS}.actor.noActor`),
      },
      {
        label: label('what'),
        value: userAuditActionLabel(this.i18n, entry),
      },
      { label: label('when'), value: this.format.dateTime(entry.changedAt) || MISSING_VALUE },
    ];
  });

  /**
   * What the comparison shows: the data a new record started with, the changed columns against
   * the previous state, or why there is no comparison (on its way, unreadable, nothing changed).
   */
  readonly comparison = computed(() => {
    this.i18n.lang();
    const entry = this.entry();
    const none = { heading: '', oldValue: null, newValue: null };
    if (!entry) {
      return { state: 'unchanged' as const, ...none };
    }
    const creation = entry.changedFields === null;
    if (!creation && entry.changedFields?.length === 0) {
      return { state: 'unchanged' as const, ...none };
    }
    const status = this.previousStatus();
    if (!creation && (status === 'idle' || status === 'loading')) {
      return { state: 'loading' as const, ...none };
    }
    const change = userAuditChange(entry, creation ? null : this.previous());
    if (change === null) {
      return { state: creation ? ('unchanged' as const) : ('failed' as const), ...none };
    }
    return {
      state: 'ready' as const,
      heading: this.i18n.t(`${USERS_KEYS}.detail.${creation ? 'initialValues' : 'changes'}`),
      oldValue: change.oldValue === null ? null : this.readable(entry, change.oldValue),
      newValue: this.readable(entry, change.newValue),
    };
  });

  /** The same columns, each value as the ADMIN reads it. */
  private readable(entry: UserAuditEntry, values: Record<string, unknown>): Record<string, string> {
    return Object.fromEntries(
      Object.entries(values).map(([field, value]) => [field, this.valueText(entry, field, value)]),
    );
  }

  private valueText(entry: UserAuditEntry, field: string, value: unknown): string {
    if (value === null || value === undefined || value === '') {
      return MISSING_VALUE;
    }
    if (typeof value === 'boolean') {
      return this.i18n.t(`${USERS_KEYS}.values.${value ? 'yes' : 'no'}`);
    }
    const text = typeof value === 'string' ? value : JSON.stringify(value);
    if (field === 'role') {
      return this.roleLabel.transform(text);
    }
    const code = userAuditCodeLabel(this.i18n, entry.entityType, field, text);
    if (code !== null) {
      return code;
    }
    if (isUuid(text)) {
      // A person is named, never shown by the account id.
      const name = this.names().get(text.trim())?.trim() ?? '';
      return name === '' ? this.i18n.t('admin.backoffice.audit.table.unnamedPerson') : name;
    }
    if (field.endsWith('_at')) {
      // An instant the format cannot read is shown as it came, never as an empty cell.
      const moment = this.format.dateTime(text);
      return moment === '' ? text : moment;
    }
    return text;
  }
}
