import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericDisclosure,
  GenericEmptyState,
  GenericInput,
  GenericPagination,
  GenericSelect,
  GenericSelectOption,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../../../core/a11y/pagination-announcer.directive';
import { AppDateTimePipe, todayDateValue } from '../../../../../../core/format';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../../core/pagination';
import { pollEvery } from '../../../../../../core/utils/poll-every';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { Role } from '../../../../../../core/models/auth.model';
import { HelpHintBesideTitleDirective } from '../../../../../../core/ui/help-hint/help-hint-beside-title.directive';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import {
  NO_AUDIT_FILTERS,
  TERMS_AUDIT_ACTIONS,
  TermsAuditAction,
  TermsAuditEntry,
  TermsAuditFilters,
  TermsAuditPerson,
} from '../../data-access/admin-terms.model';
import { AdminTermsService } from '../../data-access/admin-terms.service';

/** Rows per page, the same as the rest of the backoffice lists. */

/** How long the typing has to rest before the text filters ask again. */
const TYPING_PAUSE_MS = 350;

/** How often the open log is read again: the same pace as the other audit screens. */
const AUDIT_POLL_MS = 10_000;

/** The roles the list can be narrowed to, in the order the rest of the terms screens show them. */
const ROLES: readonly Role[] = ['STUDENT', 'PROFESSOR', 'GESTOR', 'ADMIN'];

type BadgeTone = 'primary' | 'secondary' | 'gold' | 'success' | 'danger' | 'neutral';

/** The badge colour of each action: what went out or was accepted is good, what was undone is not. */
const TONES: Record<TermsAuditAction, BadgeTone> = {
  VERSION_DRAFT_CREATED: 'neutral',
  VERSION_DRAFT_EDITED: 'neutral',
  VERSION_DRAFT_DELETED: 'danger',
  VERSION_SCHEDULED: 'primary',
  VERSION_SCHEDULE_CANCELLED: 'danger',
  VERSION_ACTIVATED: 'success',
  VERSION_RETIRED: 'neutral',
  ACCEPTED: 'success',
  ACCEPTED_EARLY: 'success',
  REVOKED: 'danger',
  EARLY_ACCEPTANCE_WITHDRAWN: 'danger',
  EARLY_ACCEPTANCE_VOIDED: 'gold',
  REJECTED: 'danger',
};

/**
 * Audit of the terms of service: what admins did with versions (draft, edit, schedule, cancel,
 * activation) and what people did with their acceptance (accept, withdraw, decline). Read-only on
 * purpose - there is nothing here to edit or delete - and filterable by action, role, version,
 * person and date. Closed until opened: nothing is asked of the backend before that.
 */
@Component({
  selector: 'app-terms-audit',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    AppDateTimePipe,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericDisclosure,
    GenericEmptyState,
    GenericInput,
    GenericPagination,
    GenericSelect,
    GenericSpinner,
    HelpHintBesideTitleDirective,
    HelpHintComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './terms-audit.component.html',
  styleUrl: './terms-audit.component.css',
})
export class TermsAuditComponent {
  private readonly adminTerms = inject(AdminTermsService);
  private readonly i18n = inject(I18nPort);

  protected readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;
  protected readonly open = signal(false);
  protected readonly page = signal(0);

  /** The day "Hasta" opens on, fixed for the life of the panel. */
  private readonly today = todayDateValue();
  /** The filters the panel opens with: no filter, with "Hasta" showing today. */
  private readonly defaults: TermsAuditFilters = { ...NO_AUDIT_FILTERS, to: this.today };
  /** What is typed in the text boxes, right now. */
  protected readonly typed = signal<TermsAuditFilters>(this.defaults);
  /** What the list is asking for: the typed filters, once the typing rested. */
  private readonly applied = signal<TermsAuditFilters>(NO_AUDIT_FILTERS);
  private pause: ReturnType<typeof setTimeout> | null = null;

  protected readonly auditResource = this.adminTerms.auditResource(() =>
    this.open() ? { filters: this.applied(), page: this.page(), size: this.pageSize() } : undefined,
  );

  protected readonly total = computed(() => this.auditResource.value()?.totalElements);
  protected readonly hasFilters = computed(() => {
    const t = this.typed();
    // "Hasta" on today, as the panel opens, is the whole log up to now: not a filter.
    return !!(t.action || t.role || t.version || t.user || t.from || (t.to && t.to !== this.today));
  });

  constructor() {
    inject(DestroyRef).onDestroy(() => this.clearPause());
    // No service pushes audit events, and people accept or withdraw from their own sessions (often
    // another tab): while the log is open, read it again so new entries show without a reload.
    // Newest first, so new entries only land on the first page: a later page is left alone, its
    // rows never shift under the reader, and neither is a filter still being typed.
    pollEvery(
      () => {
        if (this.open() && this.page() === 0 && this.pause === null) this.auditResource.reload();
      },
      { intervalMs: AUDIT_POLL_MS, isBusy: () => this.auditResource.isLoading() },
    );
  }

  protected actionOptions(): GenericSelectOption[] {
    this.i18n.lang();
    return [
      { value: '', label: this.i18n.t('admin.legalTerms.audit.allActions') },
      ...TERMS_AUDIT_ACTIONS.map(action => ({
        value: action,
        label: this.i18n.t(`admin.legalTerms.audit.actions.${action}`),
      })),
    ];
  }

  protected setAction(value: string): void {
    this.change({ action: value as TermsAuditAction | '' });
  }

  protected roleOptions(): GenericSelectOption[] {
    this.i18n.lang();
    return [
      { value: '', label: this.i18n.t('admin.legalTerms.audit.allRoles') },
      ...ROLES.map(role => ({ value: role, label: this.i18n.t(`navbar.roles.${role}`) })),
    ];
  }

  protected setRole(value: string): void {
    this.change({ role: value as Role | '' });
  }

  protected setDate(key: 'from' | 'to', value: string): void {
    this.change({ [key]: value });
  }

  /** Text filters wait for the typing to rest, so each keystroke is not a request. */
  protected setText(key: 'version' | 'user', value: string): void {
    this.typed.update(filters => ({ ...filters, [key]: value }));
    this.clearPause();
    this.pause = setTimeout(() => this.apply(), TYPING_PAUSE_MS);
  }

  protected clearFilters(): void {
    this.clearPause();
    this.typed.set(this.defaults);
    this.apply();
  }

  private change(patch: Partial<TermsAuditFilters>): void {
    this.typed.update(filters => ({ ...filters, ...patch }));
    this.clearPause();
    this.apply();
  }

  /** Applies what is typed and goes back to the first page: another filter is another list. */
  private apply(): void {
    this.clearPause();
    // Left on today, "Hasta" asks for no end, so a panel open past midnight still sees new entries.
    const typed = this.typed();
    this.applied.set(typed.to === this.today ? { ...typed, to: '' } : typed);
    this.page.set(0);
  }

  private clearPause(): void {
    if (this.pause !== null) clearTimeout(this.pause);
    this.pause = null;
  }

  protected setPageSize(size: number): void {
    this.pageSize.set(size);
    this.page.set(0);
  }

  protected tone(action: TermsAuditAction): BadgeTone {
    return TONES[action];
  }

  protected rangeFrom(): number {
    return this.page() * this.pageSize() + 1;
  }

  protected rangeTo(total: number): number {
    return Math.min((this.page() + 1) * this.pageSize(), total);
  }

  /** The version a row is about: its code, or "draft" while it has none (the row shows its date). */
  protected versionLabel(entry: TermsAuditEntry): string {
    if (entry.versionCode) return entry.versionCode;
    this.i18n.lang();
    return entry.versionId ? this.i18n.t('admin.legalTerms.audit.draftOf') : '';
  }

  /** Who did it: the person, or the platform when nobody asked. */
  protected whoLabel(entry: TermsAuditEntry): string {
    this.i18n.lang();
    return entry.actorType === 'SYSTEM'
      ? this.i18n.t('admin.legalTerms.audit.system')
      : this.personLabel(entry.actor);
  }

  /** The account an acceptance event is about, when it is not the one that did it. */
  protected aboutLabel(entry: TermsAuditEntry): string {
    if (!entry.user || entry.user.id === entry.actor?.id) return '';
    return this.personLabel(entry.user);
  }

  protected personLabel(person: TermsAuditPerson | null): string {
    if (!person) return '';
    const name = person.name?.trim();
    if (name && person.email) return `${name} (${person.email})`;
    if (name) return name;
    this.i18n.lang();
    return person.email ?? this.i18n.t('admin.legalTerms.audit.unknownUser');
  }

  /** What the row carried, in words: the dates of a launch, the way an account was created. */
  protected detailsLabel(entry: TermsAuditEntry): string {
    this.i18n.lang();
    const details = entry.details;
    if (!details) return '';
    if (details === 'sign-up') return this.i18n.t('admin.legalTerms.audit.details.signUp');
    if (details === 'backfill') return this.i18n.t('admin.legalTerms.audit.details.backfill');
    if (details.startsWith('replaced by ')) {
      return this.i18n.t('admin.legalTerms.audit.details.replaced', {
        version: details.slice('replaced by '.length),
      });
    }
    const launch = /^effective_from=(\S+); enforcement_date=(\S+)$/.exec(details);
    if (launch) {
      const start = this.day(launch[1]);
      return launch[2] === 'none'
        ? this.i18n.t('admin.legalTerms.audit.details.launchNoDeadline', { start })
        : this.i18n.t('admin.legalTerms.audit.details.launch', {
            start,
            deadline: this.day(launch[2]),
          });
    }
    return details;
  }

  private day(instant: string): string {
    const at = new Date(instant);
    if (Number.isNaN(at.getTime())) return instant;
    const pad = (n: number): string => String(n).padStart(2, '0');
    return `${pad(at.getUTCDate())}/${pad(at.getUTCMonth() + 1)}/${at.getUTCFullYear()}`;
  }
}
