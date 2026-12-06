import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ResourceRef,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { switchMap, timer } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericCombobox,
  GenericConfirmModal,
  GenericDrawer,
  GenericIcon,
  GenericInput,
  GenericPagination,
  GenericSkeleton,
  GenericViewToggle,
  type GenericComboboxOption,
  type GenericSelectOption,
  type ViewMode,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { AnnouncePaginationDirective } from '../../../../../../core/a11y/pagination-announcer.directive';
import {
  DEFAULT_SYSTEM_SETTINGS,
  SystemSettingsService,
} from '../../../../../../core/config/system-settings';
import { RegionalFormatService } from '../../../../../../core/format';
import { persistedPageSize } from '../../../../../../core/pagination';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../../../core/utils/persisted-view-mode.util';
import { valueOr } from '../../../../../../core/http';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { httpStatusOf } from '../../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';
import { ErrorStateComponent } from '../../../../../../core/ui/error-state/error-state.component';
import { MultiSelectDropdownComponent } from '../../../../../../shared/ui/multi-select-dropdown/multi-select-dropdown.component';
import { CoinGrantFlow } from '../../../../../accounting/data-access/coin-grant-flow';
import type { CoinAdjustmentMode } from '../../../../../accounting/data-access/coin-adjustment';
import { StaffEconomyService } from '../../../../../accounting/data-access/staff-economy.service';
import { CoinAdjustmentPanelComponent } from '../../../../../accounting/ui/coin-adjustment-panel/coin-adjustment-panel.component';
import { CoinGrantConfirmComponent } from '../../../../../accounting/ui/coin-grant-confirm/coin-grant-confirm.component';
import {
  AdminCourseCatalogService,
  type CourseCatalogEntry,
} from '../../../../data-access/admin-course-catalog.service';
import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import { UserLookupService } from '../../../../data-access/user-lookup.service';
import { CoursePickerComponent } from '../../../../ui/course-picker/course-picker.component';
import { createLinkedDateRange, todayIsoDate } from '../../../../utils/date-range.util';
import { AUDIT_PAGE_SIZE_OPTIONS } from '../../data-access/admin-audit.models';
import {
  COIN_GRANTS_AUDIT_PAGE_SIZE,
  toCoinGrantVoidFailure,
  toZonedInstant,
  voidFailureNeedsReload,
  type CoinGrantEntriesPage,
  type CoinGrantEntryDto,
  type CoinGrantVoidFailure,
  type CoinGrantsAuditQuery,
} from '../../data-access/coin-grants-audit.models';
import { CoinGrantsAuditService } from '../../data-access/coin-grants-audit.service';
import type { AuditPerson } from '../../data-access/users-audit.models';
import { UsersAuditService } from '../../data-access/users-audit.service';
import {
  DEFAULT_PERIOD,
  PERIOD_OPTIONS,
  calculatePeriodBounds,
  customRangeError,
  customRangeErrorParams,
  defaultCustomRange,
} from '../../ui/admin-audit-filters/admin-audit-filters.component';
import { CoinGrantsAuditDrawerComponent } from '../../ui/coin-grants-audit-drawer/coin-grants-audit-drawer.component';
import { CoinGrantsAuditTableComponent } from '../../ui/coin-grants-audit-table/coin-grants-audit-table.component';

/** i18n prefix of the texts of the tab. */
const KEYS = 'admin.backoffice.audit.coinGrants';

/** How long the people search waits after the last key before it asks. */
const PEOPLE_SEARCH_DEBOUNCE_MS = 300;

/** Fewest characters the people search asks for: one letter matches half the directory. */
const PEOPLE_SEARCH_MIN_CHARS = 2;

export const COIN_GRANTS_AUDIT_VIEW_KEY = 'tpi.adminAudit.coinGrants.viewMode';

/**
 * A course that takes an adjustment: active in Cursos and running today. One not started yet, or
 * already over, has no movements to correct. Days are compared as `yyyy-MM-dd`.
 */
export function isAdjustableCourse(course: CourseCatalogEntry, today: string): boolean {
  if (course.status !== 'ACTIVE') return false;
  const start = course.startDate.slice(0, 10);
  const end = course.endDate.slice(0, 10);
  return start !== '' && start <= today && (end === '' || end >= today);
}

/** A failed void, with the entry it belongs to. */
interface VoidFailureOf {
  entryId: string;
  kind: CoinGrantVoidFailure;
}

/**
 * "Ajustes de monedas" tab of the audit screen: every manual coin adjustment a professor or an
 * admin made in the organization, one row per student, filtered by course, responsible, student and
 * period on the server. Each row opens its detail, where the ADMIN can void it; the ADMIN can also
 * adjust coins like a professor, picking the course first (an adjustment belongs to one course).
 * Both actions show only when the policy of the organization allows them.
 */
@Component({
  selector: 'app-coin-grants-audit-panel',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    CoinAdjustmentPanelComponent,
    CoinGrantConfirmComponent,
    CoinGrantsAuditDrawerComponent,
    CoinGrantsAuditTableComponent,
    CoursePickerComponent,
    ErrorStateComponent,
    GenericButton,
    GenericCallout,
    GenericCombobox,
    GenericConfirmModal,
    GenericDrawer,
    GenericIcon,
    GenericInput,
    GenericPagination,
    GenericSkeleton,
    GenericViewToggle,
    MultiSelectDropdownComponent,
    OverlayFocusDirective,
    TPipe,
  ],
  providers: [CourseLookupService, CoinGrantFlow],
  templateUrl: './coin-grants-audit-panel.component.html',
  styleUrl: './coin-grants-audit-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CoinGrantsAuditPanelComponent {
  private readonly service = inject(CoinGrantsAuditService);
  private readonly people = inject(UsersAuditService);
  private readonly economy = inject(StaffEconomyService);
  private readonly i18n = inject(I18nPort);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly toast = inject(ToastService);
  private readonly format = inject(RegionalFormatService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly systemSettings = inject(SystemSettingsService, { optional: true });
  protected readonly userLookup = inject(UserLookupService);
  protected readonly courseLookup = inject(CourseLookupService);
  private readonly catalog = inject(AdminCourseCatalogService);
  protected readonly flow = inject(CoinGrantFlow);

  /** Whether the tab is the one on screen; the page keeps it mounted while another one shows. */
  readonly active = input(true);

  /** Another account or organization: rows, page and filters of the previous one start over. */
  private readonly scope = computed(() => this.tokenStore.scopeRevision());

  readonly reportLimits = computed(
    () => this.systemSettings?.settings().reportLimits ?? DEFAULT_SYSTEM_SETTINGS.reportLimits,
  );
  private readonly customRange = createLinkedDateRange(
    computed(() => defaultCustomRange(new Date(), this.reportLimits().defaultDays)),
    { from: '', to: '' },
  );

  // --- Filters ---

  readonly view = signal<ViewMode>(readPersistedViewMode(COIN_GRANTS_AUDIT_VIEW_KEY, 'list'));

  protected setView(mode: ViewMode): void {
    this.view.set(mode);
    persistViewMode(COIN_GRANTS_AUDIT_VIEW_KEY, mode);
  }
  /** Rows per page the ADMIN picked, remembered across reloads. */
  readonly pageSize = persistedPageSize(COIN_GRANTS_AUDIT_PAGE_SIZE, 'admin.audit.coinGrants');
  readonly pageSizeOptions = AUDIT_PAGE_SIZE_OPTIONS;
  readonly courseId = linkedSignal({ source: this.scope, computation: () => '' });
  readonly responsibleId = linkedSignal({ source: this.scope, computation: () => '' });
  readonly studentId = linkedSignal({ source: this.scope, computation: () => '' });
  readonly period = signal(DEFAULT_PERIOD);
  protected readonly defaultPeriod = DEFAULT_PERIOD;
  readonly customFrom = this.customRange.from;
  readonly customTo = this.customRange.to;
  readonly page = linkedSignal({ source: this.scope, computation: () => 0 });

  readonly periodOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return PERIOD_OPTIONS.map(option => ({
      value: option.value,
      label: this.i18n.t(option.labelKey),
    }));
  });

  readonly rangeError = computed(() =>
    this.period() === 'custom'
      ? customRangeError(this.customFrom(), this.customTo(), todayIsoDate(), this.reportLimits())
      : '',
  );
  readonly rangeErrorParams = computed(() =>
    customRangeErrorParams(this.rangeError(), this.reportLimits()),
  );

  // The people are found by name, email or file number in the directory, and filtered by id.
  private readonly responsiblePicker = viewChild('responsiblePicker', { read: GenericCombobox });
  private readonly studentPicker = viewChild('studentPicker', { read: GenericCombobox });
  private readonly responsibleSearch = this.peopleSearch(() => this.responsiblePicker());
  private readonly studentSearch = this.peopleSearch(() => this.studentPicker());
  private readonly directory = rxResource({ stream: () => this.people.searchPeople('') });
  private readonly responsiblePerson = linkedSignal<number, AuditPerson | null>({
    source: this.scope,
    computation: () => null,
  });
  private readonly studentPerson = linkedSignal<number, AuditPerson | null>({
    source: this.scope,
    computation: () => null,
  });

  readonly responsibleOptions = computed(() =>
    this.personOptions(
      this.responsibleSearch.value() ?? this.directory.value() ?? [],
      this.responsiblePerson(),
    ),
  );
  readonly studentOptions = computed(() =>
    this.personOptions(
      this.studentSearch.value() ?? this.directory.value() ?? [],
      this.studentPerson(),
    ),
  );

  // --- Entries ---

  /** None while the custom range is invalid, so nothing wrong is asked. */
  readonly query = computed<CoinGrantsAuditQuery | undefined>(() => {
    if (this.rangeError() !== '') return undefined;
    this.scope();
    const { from, to } = calculatePeriodBounds(this.period(), this.customFrom(), this.customTo());
    return {
      courseId: this.courseId(),
      requestedBy: this.responsibleId(),
      studentId: this.studentId(),
      // Accounting takes instants with their zone; the filter gives local days and times.
      from: toZonedInstant(from),
      to: toZonedInstant(to),
      page: this.page(),
      pageSize: this.pageSize(),
    };
  });

  readonly entriesResource = this.service.entriesResource(() => this.query());

  /** The last page read for this query: a failed refresh keeps its rows under the notice. */
  private readonly lastPage = linkedSignal<
    CoinGrantsAuditQuery | undefined,
    CoinGrantEntriesPage | undefined
  >({
    source: () => this.query(),
    computation: () => undefined,
  });

  private readonly loadedPage = computed(() =>
    this.entriesResource.hasValue() ? this.entriesResource.value() : this.lastPage(),
  );

  readonly loading = computed(
    () => this.entriesResource.isLoading() && this.loadedPage() === undefined,
  );
  readonly entries = computed(() => this.loadedPage()?.content ?? []);
  readonly total = computed(() => this.loadedPage()?.totalElements ?? 0);

  /** What went wrong, read by status: a 404 is Accounting with manual grants turned off. */
  readonly failure = computed<{ messageKey: string; retryable: boolean } | null>(() => {
    const error: unknown = this.entriesResource.error();
    if (!error) return null;
    const status = httpStatusOf(error);
    if (status === 404) return { messageKey: `${KEYS}.table.unavailable`, retryable: false };
    if (status === 403) return { messageKey: `${KEYS}.table.forbidden`, retryable: false };
    return { messageKey: `${KEYS}.table.loadError`, retryable: true };
  });

  /** Full name of each account read so far, by account id. */
  readonly names = computed<ReadonlyMap<string, string>>(
    () =>
      new Map(
        [...this.userLookup.users()].map(([id, user]) => [
          id,
          `${user.firstNames} ${user.lastNames}`.trim(),
        ]),
      ),
  );

  readonly rangeLabel = computed(() => {
    const count = this.entries().length;
    if (count === 0) return '';
    const first = this.page() * this.pageSize() + 1;
    this.i18n.lang();
    return this.i18n.t(`${KEYS}.table.range`, {
      from: first,
      to: first + count - 1,
      total: this.total(),
    });
  });

  // --- Detail ---

  readonly openRowId = signal<string | null>(null);
  /** Entries voided here, as Accounting answered them, until the list read again shows them. */
  private readonly voidedHere = linkedSignal<number, ReadonlyMap<string, CoinGrantEntryDto>>({
    source: this.scope,
    computation: () => new Map(),
  });
  readonly openEntry = computed(() => {
    const id = this.openRowId();
    if (id === null) return null;
    return (
      this.voidedHere().get(id) ?? this.entries().find(entry => entry.ledgerEntryId === id) ?? null
    );
  });
  /** What was written when the entry open was voided, read from the history of the student. */
  readonly openVoidReason = this.service.voidReasonResource(() => this.openEntry());
  readonly openCourseName = computed(() => {
    const entry = this.openEntry();
    return entry ? (this.courseLookup.names().get(entry.courseId) ?? null) : null;
  });

  // --- Policy of the organization ---

  /**
   * What the ADMIN may do by hand, read before any course is picked. A 403 (not allowed) or a 404
   * (manual grants turned off) hides "Ajuste de crédito" and "Anular".
   */
  readonly organizationPolicy = this.service.organizationPolicyResource();
  readonly canAdjust = computed(() => this.organizationPolicy.hasValue());
  readonly canVoid = computed(() => valueOr(this.organizationPolicy, undefined)?.canVoid === true);

  // --- Void ---

  /** The entry waiting for the confirmation of its void, with the reason written. */
  readonly pendingVoid = signal<{ entry: CoinGrantEntryDto; reason: string } | null>(null);
  readonly voidingId = signal<string | null>(null);
  readonly voidFailure = linkedSignal<string | null, VoidFailureOf | null>({
    source: this.openRowId,
    computation: () => null,
  });
  /** Failure of the entry open, if the last void of that one failed. */
  readonly openVoidFailure = computed(() => {
    const failure = this.voidFailure();
    if (!failure) return null;
    return failure.entryId === this.openRowId() ? failure.kind : null;
  });
  /** The void id of the last attempt: a retry of the same void sends it again. */
  private voidAttempt: { id: string; fingerprint: string } | null = null;

  readonly voidConfirmMessage = computed(() => {
    const pending = this.pendingVoid();
    if (!pending) return '';
    this.i18n.lang();
    const { entry } = pending;
    const amount = this.format.number(Math.abs(entry.amount), '1.0-2');
    return this.i18n.t(
      `${KEYS}.void.confirm.message.${entry.operation === 'DEBIT' ? 'debit' : 'credit'}`,
      {
        amount,
        student: this.names().get(entry.studentId) ?? this.i18n.t(`${KEYS}.people.unnamed`),
      },
    );
  });

  // --- Adjustment ---

  readonly adjustOpen = signal(false);
  /** Courses the adjustment may pick: active and running today, never a draft or an archived one. */
  readonly adjustableCourseIds = computed(() => {
    const today = todayIsoDate();
    return this.catalog
      .entries()
      .filter(course => isAdjustableCourse(course, today))
      .map(course => course.id);
  });
  readonly adjustMode = signal<CoinAdjustmentMode>('credit');
  /** Course of the adjustment: required, an adjustment belongs to one course. */
  readonly adjustCourseId = signal('');
  private readonly adjustCourse = computed(() =>
    this.adjustOpen() && this.adjustCourseId() ? this.adjustCourseId() : undefined,
  );

  readonly adjustPolicy = this.economy.coinGrantPolicyResource(this.adjustCourse);
  readonly adjustPolicyValue = computed(() => valueOr(this.adjustPolicy, undefined));
  readonly adjustRoster = this.economy.rosterResource(this.adjustCourse);
  readonly adjustAccounts = this.economy.activeAccountsResource(this.adjustCourse);
  /** The students the panel offers: participants of the course with an active account in it. */
  readonly adjustStudents = computed(() => {
    const active = valueOr(this.adjustAccounts, undefined);
    const roster = valueOr(this.adjustRoster, undefined) ?? [];
    return active ? roster.filter(student => active.has(student.userId)) : [];
  });
  readonly adjustListLoading = computed(
    () => this.adjustRoster.isLoading() || this.adjustAccounts.isLoading(),
  );
  readonly adjustListFailed = computed(
    () => !!this.adjustRoster.error() || !!this.adjustAccounts.error(),
  );

  /** Why the course picked cannot be adjusted: Accounting said no (403) or is off (404). */
  readonly adjustPolicyProblemKey = computed(() => {
    const error: unknown = this.adjustPolicy.error();
    if (!error) return '';
    const status = httpStatusOf(error);
    if (status === 404) return 'accounting.coinAdjustment.errors.disabled';
    if (status === 403) return 'accounting.coinAdjustment.errors.forbidden';
    return 'accounting.coinAdjustment.errors.retry';
  });

  /** The panel stays while an adjustment is in flight. */
  protected readonly canCloseAdjust = (): boolean => !this.flow.busy();

  constructor() {
    // The people the rows name are read by id; the courses too, for the detail.
    effect(() => {
      const entries = this.entries();
      this.userLookup.request(
        entries.flatMap(entry => [
          entry.studentId,
          entry.requestedBy,
          ...(entry.voidedBy ? [entry.voidedBy] : []),
        ]),
      );
      this.courseLookup.request(entries.map(entry => entry.courseId));
    });
    effect(() => {
      if (this.entriesResource.hasValue()) this.lastPage.set(this.entriesResource.value());
    });
  }

  // --- Filter actions ---

  setCourse(id: string): void {
    this.courseId.set(id);
    this.page.set(0);
  }

  setResponsible(id: string): void {
    this.responsiblePerson.set(this.findPerson(this.responsibleOptionsSource(), id));
    this.responsibleId.set(id);
    this.page.set(0);
  }

  setStudent(id: string): void {
    this.studentPerson.set(this.findPerson(this.studentOptionsSource(), id));
    this.studentId.set(id);
    this.page.set(0);
  }

  setPeriod(value: string): void {
    this.period.set(value);
    this.page.set(0);
  }

  goToPage(page: number): void {
    this.page.set(page);
  }

  setPageSize(size: number): void {
    this.pageSize.set(size);
    this.page.set(0);
  }

  retry(): void {
    this.entriesResource.reload();
  }

  showDetail(rowId: string): void {
    this.openRowId.set(rowId);
  }

  closeDetail(): void {
    this.openRowId.set(null);
  }

  // --- Void actions ---

  askVoid(reason: string): void {
    const entry = this.openEntry();
    if (!entry || entry.voided || this.voidingId() !== null) return;
    this.pendingVoid.set({ entry, reason });
  }

  cancelVoid(): void {
    this.pendingVoid.set(null);
  }

  /** Sends the void confirmed. The same entry and reason, retried, keep their void id. */
  confirmVoid(): void {
    const pending = this.pendingVoid();
    this.pendingVoid.set(null);
    if (!pending || this.voidingId() !== null) return;
    const { entry, reason } = pending;
    const fingerprint = `${entry.ledgerEntryId}\n${reason}`;
    if (this.voidAttempt?.fingerprint !== fingerprint) {
      this.voidAttempt = { id: crypto.randomUUID(), fingerprint };
    }
    this.voidingId.set(entry.ledgerEntryId);
    this.voidFailure.set(null);
    this.service
      .voidEntry(entry, { voidId: this.voidAttempt.id, ...(reason ? { reason } : {}) })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: voided => {
          this.voidingId.set(null);
          this.voidAttempt = null;
          this.voidedHere.update(map => new Map(map).set(voided.ledgerEntryId, voided));
          this.toast.success(
            this.i18n.t(`${KEYS}.void.success`, {
              student: this.names().get(voided.studentId) ?? this.i18n.t(`${KEYS}.people.unnamed`),
            }),
          );
          this.entriesResource.reload();
        },
        error: (error: unknown) => {
          this.voidingId.set(null);
          const kind = toCoinGrantVoidFailure(error);
          // A reused id with other data is a bug of ours: the next attempt gets a new one.
          if (kind === 'idConflict') this.voidAttempt = null;
          this.voidFailure.set({ entryId: entry.ledgerEntryId, kind });
          if (voidFailureNeedsReload(kind)) this.entriesResource.reload();
        },
      });
  }

  // --- Adjustment actions ---

  openAdjust(): void {
    this.flow.reset();
    this.adjustMode.set('credit');
    // The course of the filter, when there is one and takes adjustments, is the likely one.
    const filtered = this.courseId();
    this.adjustCourseId.set(this.adjustableCourseIds().includes(filtered) ? filtered : '');
    this.adjustOpen.set(true);
  }

  closeAdjust(): void {
    if (this.flow.busy()) return;
    this.adjustOpen.set(false);
    this.flow.cancel();
  }

  /** Another course is another adjustment: the panel starts over with its students. */
  pickAdjustCourse(id: string): void {
    if (this.flow.busy()) return;
    this.flow.reset();
    this.adjustCourseId.set(id);
  }

  /** Reads again whatever half of the list failed. */
  reloadAdjustList(): void {
    if (this.adjustRoster.error()) this.adjustRoster.reload();
    if (this.adjustAccounts.error()) this.adjustAccounts.reload();
  }

  confirmAdjust(): void {
    const students = new Map(this.adjustStudents().map(student => [student.userId, student]));
    this.flow.confirm(this.adjustCourseId(), {
      studentName: id => students.get(id)?.name ?? null,
      refreshPolicy: () => this.adjustPolicy.reload(),
      done: () => this.adjustOpen.set(false),
      applied: () => this.entriesResource.reload(),
    });
  }

  // --- People ---

  private responsibleOptionsSource(): AuditPerson[] {
    return this.responsibleSearch.value() ?? this.directory.value() ?? [];
  }

  private studentOptionsSource(): AuditPerson[] {
    return this.studentSearch.value() ?? this.directory.value() ?? [];
  }

  private peopleSearch(
    picker: () => GenericCombobox | undefined,
  ): ResourceRef<AuditPerson[] | undefined> {
    return rxResource({
      params: () => {
        const text = picker()?.query().trim() ?? '';
        return text.length >= PEOPLE_SEARCH_MIN_CHARS ? text : undefined;
      },
      stream: ({ params }) =>
        timer(PEOPLE_SEARCH_DEBOUNCE_MS).pipe(switchMap(() => this.people.searchPeople(params))),
    });
  }

  /** "Anyone" first, then the person already chosen, then the matches of the last search. */
  private personOptions(found: AuditPerson[], chosen: AuditPerson | null): GenericComboboxOption[] {
    this.i18n.lang();
    const list =
      chosen && !found.some(person => person.id === chosen.id) ? [chosen, ...found] : found;
    return [
      { value: '', label: this.i18n.t(`${KEYS}.filters.anyone`) },
      ...list.map(person => ({
        value: person.id,
        label: person.name || (person.email ?? person.id),
        description: [person.email, person.legajo].filter(Boolean).join(' · '),
      })),
    ];
  }

  private findPerson(found: AuditPerson[], id: string): AuditPerson | null {
    return id === '' ? null : (found.find(person => person.id === id) ?? null);
  }
}
