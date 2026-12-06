import { DestroyRef, Injectable, computed, effect, inject, signal, untracked } from '@angular/core';
import { firstValueFrom, type Observable } from 'rxjs';

import { AuthService } from '../../../core/auth/auth.service';
import { PAGE_SIZE, persistPageSize, readPersistedPageSize } from '../../../core/pagination';
import {
  isParticipantActive,
  type CohortParticipant,
} from '../../courses/data-access/cohort-participant.models';
import { CohortParticipantsService } from '../../courses/data-access/cohort-participants.service';
import { CohortModeratorsService } from './cohort-moderators.service';
import { describeCommunityFailure } from './community.errors';
import {
  AssignModeratorRequest,
  COMMUNITY_MAX_PAGE_SIZE,
  CohortModerator,
  ModeratorQuery,
  ModeratorSortColumn,
  ModeratorStatusCode,
} from './community.models';
import { CommunityStore } from './community.store';

/** Where an assignment stands, for the history table. */
export type ModeratorStatus = 'active' | 'revoked' | 'expired';

/** Assignment enriched for the table. `studentName` is `null` when the student is unknown. */
export interface ModeratorRow extends CohortModerator {
  readonly studentName: string | null;
  readonly status: ModeratorStatus;
}

/** Field of the assign drawer or the revoke confirmation that can carry a backend error. */
export type ModeratorField = 'student' | 'expiresAt' | 'reason' | 'revocationReason';

/** Translation key of the error shown next to each field, when there is one. */
export type ModeratorFieldErrors = Partial<Record<ModeratorField, string>>;

/** Assignments per page of the history, like the reports and the audit. */
export const MODERATORS_PAGE_SIZE: number = PAGE_SIZE.dense;

/** Students per request: only the first page is read, the rest is reached by searching. */
const STUDENTS_PAGE_SIZE = 20;

/** Quiet time after the last keystroke before the students are searched. */
const STUDENT_SEARCH_DEBOUNCE_MS = 300;

const FIELD_KEY_PREFIX = 'community.errors.field.';

/** The text without surrounding spaces, or `null` when nothing is left of it. */
function nonBlank(value: string | undefined): string | null {
  const text = value?.trim();
  return text === undefined || text === '' ? null : text;
}

/**
 * State of the moderators screen: the assignment history, the cohort students and the
 * errors of the assign and revoke calls. The page provides this store, so leaving the
 * screen drops the state. The page owns the form values and the toasts.
 */
@Injectable()
export class CohortModeratorsStore {
  private readonly service = inject(CohortModeratorsService);
  private readonly communityStore = inject(CommunityStore);
  private readonly participants = inject(CohortParticipantsService);
  private readonly auth = inject(AuthService);

  private readonly cohortId = this.communityStore.currentCohortId;
  private readonly assignments = signal<readonly CohortModerator[]>([]);
  private readonly query = signal<ModeratorQuery>({
    page: 0,
    size: ((): number => {
      const stored = readPersistedPageSize(MODERATORS_PAGE_SIZE, 'community.moderators');
      if (stored > COMMUNITY_MAX_PAGE_SIZE) {
        persistPageSize(MODERATORS_PAGE_SIZE, MODERATORS_PAGE_SIZE, 'community.moderators');
        return MODERATORS_PAGE_SIZE;
      }
      return stored;
    })(),
    sort: 'ASSIGNED_AT',
    direction: 'DESC',
  });
  private readonly totalState = signal(0);
  private readonly activeIds = signal<ReadonlySet<string>>(new Set());
  /** Answers of a load that was overtaken by a newer one are dropped. */
  private loadSequence = 0;
  private readonly loadingModerators = signal(false);
  private readonly moderatorsError = signal<string | null>(null);
  private readonly studentSearch = signal('');
  private readonly studentResults = signal<readonly CohortParticipant[]>([]);
  private readonly knownNames = signal<ReadonlyMap<string, string>>(new Map());
  private searchTimer: ReturnType<typeof setTimeout> | undefined;

  /** Whether the caller may assign and revoke moderators of this cohort. */
  readonly canAssign = computed(
    () => this.communityStore.me()?.permissions.canAssignModerators === true,
  );

  // Students only, one page: the backend narrows it by the search term, so a cohort of any
  // size costs a single request per search.
  private readonly studentsQuery = this.participants.getCohortParticipantsResource(
    () => (this.canAssign() ? this.cohortId() : null),
    () => this.studentSearch(),
    () => 'STUDENT',
    () => 0,
    () => STUDENTS_PAGE_SIZE,
  );

  /** Zero-based page on screen. */
  readonly page = computed(() => this.query().page);

  /** Assignments per page. */
  readonly pageSize = computed(() => this.query().size);

  /** Assignments matching the filters across every page. */
  readonly total = this.totalState.asReadonly();

  /** Term the history is searched by; empty while not searching. */
  readonly search = computed(() => this.query().search ?? '');

  /** Status the history is filtered by, or `null` for every status. */
  readonly status = computed(() => this.query().status ?? null);

  /** Students with a valid assignment in the whole cohort, whatever page or filter is shown. */
  readonly activeStudentIds = this.activeIds.asReadonly();

  /** Whether the assignments are being read. */
  readonly loading = this.loadingModerators.asReadonly();

  /** Whether a student search is in flight. */
  readonly searchingStudents = computed(() => this.studentsQuery.isLoading());

  /** Whether an assign or revoke call is in flight. */
  readonly saving = signal(false);

  /** Translation key of the failed assignments load, or `null` while it is fine. */
  readonly loadError = this.moderatorsError.asReadonly();

  /** Translation key of the failed student search, or `null`; the history stays usable. */
  readonly studentsError = computed(() => {
    const failed = this.studentsQuery.error();
    return failed === undefined || failed === null
      ? null
      : describeCommunityFailure(failed, 'load');
  });

  private readonly fieldErrorsState = signal<ModeratorFieldErrors>({});
  private readonly actionErrorState = signal<string | null>(null);

  /** Errors to show next to the form fields. */
  readonly fieldErrors = this.fieldErrorsState.asReadonly();

  /** Translation key of a failure that belongs to no field, or `null`. */
  readonly actionError = this.actionErrorState.asReadonly();

  /** Assignments of the cohort, newest first, with the student name and derived status. */
  readonly rows = computed<readonly ModeratorRow[]>(() => {
    const names = this.knownNames();
    const now = Date.now();
    return (this.assignments() ?? []).map(a => ({
      ...a,
      studentName: a.studentName ?? names.get(a.studentUserId) ?? null,
      status: statusOf(a, now),
    }));
  });

  /**
   * Validated students without an active assignment, ready for the select. An invited student
   * who has not signed up yet arrives pending and without a user id, so it cannot be assigned.
   */
  readonly studentOptions = computed(() => {
    const taken = this.activeIds();
    return this.studentResults()
      .filter(s => isParticipantActive(s.status) && !!s.userId?.trim() && !taken.has(s.userId))
      .map(s => ({
        value: s.userId,
        label: s.fullName ?? '',
        // What tells two students with the same name apart in the picker.
        studentNumber: nonBlank(s.studentNumber),
        email: nonBlank(s.email),
      }));
  });

  constructor() {
    effect(() => {
      if (!this.studentsQuery.hasValue()) return;
      const answered = this.studentsQuery.value();
      if (!answered) return;
      untracked(() => {
        const content = answered.content ?? (Array.isArray(answered) ? answered : []);
        this.studentResults.set(content);
        // Names seen once stay known, so the history keeps them after the search moves on.
        this.knownNames.update(known => {
          const next = new Map(known);
          for (const s of content) if (s.fullName) next.set(s.userId, s.fullName);
          return next;
        });
      });
    });
    inject(DestroyRef).onDestroy(() => clearTimeout(this.searchTimer));
  }

  /** Narrows the students of the select to those matching `term`, once typing pauses. */
  searchStudents(term: string): void {
    clearTimeout(this.searchTimer);
    const next = term.trim();
    if (next === untracked(this.studentSearch)) return;
    this.searchTimer = setTimeout(() => this.studentSearch.set(next), STUDENT_SEARCH_DEBOUNCE_MS);
  }

  /** Reads the assignments (and retries the students if they failed). No-op without permission. */
  load(): void {
    const cohortId = this.cohortId();
    if (!cohortId || !this.canAssign()) return;
    this.loadingModerators.set(true);
    this.moderatorsError.set(null);
    if (this.studentsQuery.error()) this.studentsQuery.reload();
    const sequence = ++this.loadSequence;
    this.service.list(cohortId, untracked(this.query)).subscribe({
      next: page => {
        if (sequence !== this.loadSequence) return;
        const parsed = parseModeratorPage(page);
        this.assignments.set(parsed.items);
        this.totalState.set(parsed.total);
        this.activeIds.set(new Set(parsed.activeStudentIds));
        this.loadingModerators.set(false);
      },
      error: (error: unknown) => {
        if (sequence !== this.loadSequence) return;
        this.moderatorsError.set(describeCommunityFailure(error, 'load'));
        this.loadingModerators.set(false);
      },
    });
  }

  /** Searches the history from its first page; an empty term drops the search. */
  setSearch(term: string): void {
    const search = term.trim() || undefined;
    if (search === untracked(this.query).search) return;
    this.requery({ search, page: 0 });
  }

  /** Keeps one status from the first page, or every status with `null`. */
  setStatus(status: ModeratorStatusCode | null): void {
    const next = status ?? undefined;
    if (next === untracked(this.query).status) return;
    this.requery({ status: next, page: 0 });
  }

  /** Orders the history by a column from its first page. */
  setSort(sort: ModeratorSortColumn, direction: 'ASC' | 'DESC'): void {
    this.requery({ sort, direction, page: 0 });
  }

  /** Moves to another page of the same filters and order. */
  selectPage(page: number): void {
    if (page === untracked(this.query).page) return;
    this.requery({ page });
  }

  /** Changes how many assignments a page holds, from the first page; the active size is a no-op. */
  setPageSize(size: number): void {
    if (!Number.isFinite(size)) return;
    const clamped = Math.min(Math.max(1, Math.trunc(size)), COMMUNITY_MAX_PAGE_SIZE);
    if (clamped === untracked(this.query).size) return;
    persistPageSize(clamped, MODERATORS_PAGE_SIZE, 'community.moderators');
    this.requery({ size: clamped, page: 0 });
  }

  private requery(change: Partial<ModeratorQuery>): void {
    this.query.update(current => ({ ...current, ...change }));
    this.load();
  }

  /**
   * Makes a student a moderator.
   *
   * @returns `true` once the call succeeded and the history accounts for the new assignment;
   *     `false` when it failed, with the error in {@link fieldErrors} or {@link actionError}.
   */
  assign(request: AssignModeratorRequest): Promise<boolean> {
    return this.run(
      cohortId => this.service.assign(cohortId, request),
      (error, key) => {
        const field = fieldOfKey(key);
        // The shared mapper's text says 500 characters; an assign reason allows 1000.
        if (field === 'moderationReason')
          return { reason: 'community.errors.field.moderatorReason' };
        if (field === 'student' || field === 'expiresAt') return { [field]: key };
        return key === 'community.errors.assign.conflict' ? { student: key } : null;
      },
      'assign',
      created => this.addAssignment(created),
    );
  }

  /**
   * Ends the active assignment of a student.
   *
   * @returns `true` once the call succeeded and the history accounts for the revocation;
   *     `false` when it failed.
   */
  revoke(studentUserId: string, revocationReason: string): Promise<boolean> {
    return this.run(
      cohortId => this.service.revoke(cohortId, studentUserId, { revocationReason }),
      // Only a validation error on the reason belongs under the textarea; a 404 or any other
      // failure is not about that field and shows as the action callout.
      (error, key) => (fieldOfKey(key) !== null ? { revocationReason: key } : null),
      'revoke',
      () => this.markRevoked(studentUserId, revocationReason),
    );
  }

  /**
   * Accounts for a new assignment without listing again when the page on screen shows where it
   * lands: the first page, newest first, without a search. The backend matches the search and
   * orders the other columns, so any other view lists that page again.
   */
  private addAssignment(created: CohortModerator): void {
    this.activeIds.update(ids => new Set(ids).add(created.studentUserId));
    const { status, search, sort, direction, page, size } = untracked(this.query);
    // A history of revoked or expired assignments has no place for an active one.
    if (status === 'REVOKED' || status === 'EXPIRED') return;
    if (search || sort !== 'ASSIGNED_AT' || direction !== 'DESC' || page !== 0) {
      this.load();
      return;
    }
    this.totalState.update(total => total + 1);
    this.assignments.update(list =>
      [created, ...list.filter(m => m.id !== created.id)].slice(0, size),
    );
  }

  /**
   * Accounts for a revocation without listing again when the row keeps its place: every status,
   * without a search and not ordered by status. An expired-only history never held the row; any
   * other view lists that page again, because the row leaves it or moves inside it.
   */
  private markRevoked(studentUserId: string, revocationReason: string): void {
    this.activeIds.update(ids => {
      const next = new Set(ids);
      next.delete(studentUserId);
      return next;
    });
    const { status, search, sort } = untracked(this.query);
    if (status === 'EXPIRED') return;
    if (status || search || sort === 'STATUS') {
      this.load();
      return;
    }
    // The response is empty, so the row is patched by hand; the history shows who revoked.
    const patch = {
      active: false,
      revokedAt: new Date().toISOString(),
      revokedByUserId: this.auth.currentUser()?.id ?? null,
      revocationReason,
    };
    this.assignments.update(list =>
      list.map(m => (m.studentUserId === studentUserId && m.active ? { ...m, ...patch } : m)),
    );
  }

  /** Drops the errors of the previous attempt; the page calls it when the form changes. */
  clearFieldErrors(): void {
    this.fieldErrorsState.set({});
    this.actionErrorState.set(null);
  }

  private async run<T>(
    call: (cohortId: string) => Observable<T>,
    toFields: (error: unknown, key: string) => ModeratorFieldErrors | null,
    action: 'assign' | 'revoke',
    onSuccess: (result: T) => void,
  ): Promise<boolean> {
    const cohortId = this.cohortId();
    // A double click lands before the disabled button is rendered: one change, one request.
    if (!cohortId || !this.canAssign() || this.saving()) return false;
    this.clearFieldErrors();
    this.saving.set(true);
    let result: T;
    try {
      result = (await firstValueFrom(call(cohortId), { defaultValue: undefined })) as T;
    } catch (error) {
      const key = describeCommunityFailure(error, action);
      const fields = toFields(error, key);
      if (fields) this.fieldErrorsState.set(fields);
      else this.actionErrorState.set(key);
      return false;
    } finally {
      this.saving.set(false);
    }
    onSuccess(result);
    return true;
  }
}

/** Suffix of a `community.errors.field.*` key, or `null` for any other key. */
function fieldOfKey(key: string): string | null {
  return key.startsWith(FIELD_KEY_PREFIX) ? key.slice(FIELD_KEY_PREFIX.length) : null;
}

/**
 * The backend derives `active` at read time (not revoked and no expiry or expiry after now),
 * so `active === false` already covers expiry. The `expiresAt` comparison stays only so a
 * list kept open past the expiry instant shows as expired without refetching.
 */
function statusOf(a: CohortModerator, now: number): ModeratorStatus {
  const statusStr = (a as { status?: string }).status?.toLowerCase();
  if (a.revokedAt || statusStr === 'revoked') return 'revoked';
  const isActive = a.active === true || statusStr === 'active';
  if (
    (a.active === false && statusStr !== 'active') ||
    (a.expiresAt !== null && Date.parse(a.expiresAt) <= now)
  ) {
    return 'expired';
  }
  if (isActive || a.active !== false) return 'active';
  return 'expired';
}

interface RawModeratorWirePage {
  readonly items?: readonly CohortModerator[];
  readonly content?: readonly CohortModerator[];
  readonly total?: number;
  readonly totalElements?: number;
  readonly total_elements?: number;
  readonly activeStudentIds?: readonly string[];
  readonly active_student_ids?: readonly string[];
}

function parseModeratorPage(raw: unknown): {
  readonly items: readonly CohortModerator[];
  readonly total: number;
  readonly activeStudentIds: readonly string[];
} {
  if (!raw) return { items: [], total: 0, activeStudentIds: [] };
  const wire = raw as RawModeratorWirePage;
  let items: readonly CohortModerator[] = [];
  if (Array.isArray(raw)) {
    items = raw;
  } else if (Array.isArray(wire.items)) {
    items = wire.items;
  } else if (Array.isArray(wire.content)) {
    items = wire.content;
  }

  const rawTotal = !Array.isArray(raw)
    ? (wire.total ?? wire.totalElements ?? wire.total_elements)
    : undefined;
  const total = typeof rawTotal === 'number' ? rawTotal : items.length;

  const now = Date.now();
  const rawActiveIds = !Array.isArray(raw)
    ? (wire.activeStudentIds ?? wire.active_student_ids)
    : undefined;
  const activeStudentIds =
    Array.isArray(rawActiveIds) && rawActiveIds.length > 0
      ? rawActiveIds
      : items.filter(a => statusOf(a, now) === 'active').map(a => a.studentUserId);

  return { items, total, activeStudentIds };
}
