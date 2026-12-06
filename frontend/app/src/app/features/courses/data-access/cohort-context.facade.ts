import { computed, inject, Injectable, Injector, signal } from '@angular/core';
import { Subscription, catchError, finalize, of, tap } from 'rxjs';

import { AuthService } from '../../../core/auth/auth.service';
import { I18nPort } from '../../../core/i18n';
import { Capability, PermissionsService } from '../../../core/services/permissions.service';

import { canViewCohortDashboard } from './cohort-dashboard-access';
import { CohortMembershipResponse, CourseCohortDetail } from './cohort-detail.models';
import {
  CohortRole,
  CourseCohortResponse,
  isCohortAuthoringAvailable,
  MembershipRole,
} from './course-cohort.models';
import { CohortFacade } from './cohort.facade';
import { CoursesService } from './courses.service';
import { courseCodeMessage, errorStatus, userErrorMessage } from './http-error.utils';

/**
 * Facade managing the active cohort context for the professor layout.
 * Caches cohort data and permissions to avoid repeated HTTP calls when navigating submodules.
 */
@Injectable({ providedIn: 'root' })
export class CohortContextFacade {
  private readonly coursesService = inject(CoursesService);
  private readonly authService = inject(AuthService);
  private readonly permissions = inject(PermissionsService);
  private readonly injector = inject(Injector);
  private readonly i18n = inject(I18nPort);

  /** Currently active cohort details. */
  readonly cohort = signal<CourseCohortDetail | null>(null);

  /** Last requested cohort, retained after failures so retry targets the current route. */
  private requestedCohortId: string | null = null;

  /** Tracks in-flight load requests to avoid duplicate concurrent HTTP calls. */
  private inFlightCohortId: string | null = null;

  /** The cohort load in flight; a newer load cancels it so a stale response never wins. */
  private loadSubscription: Subscription | null = null;

  /** Resolved membership permissions for the authenticated professor. */
  readonly membership = signal<CohortMembershipResponse | null>(null);

  /** Cohort the current membership error belongs to, so it cannot leak across navigation. */
  private readonly membershipErrorCohortId = signal<string | null>(null);

  /** Recoverable membership error, translated with the currently active language. */
  readonly membershipError = computed(() => {
    if (!this.membershipErrorCohortId()) {
      return null;
    }
    this.i18n.lang();
    return this.i18n.t('courses.layout.membershipError');
  });

  /** Whether a user-requested membership retry is in flight. */
  readonly isRetryingMembership = signal(false);

  /** Loading indicator for cohort data retrieval. */
  readonly isLoading = signal<boolean>(false);

  /** Error message if cohort retrieval fails. */
  readonly error = signal<string | null>(null);

  /** Whether a code regeneration request is in flight. */
  readonly isRegeneratingCode = signal<boolean>(false);

  /** Whether a custom invitation code is being saved. */
  readonly isSavingCode = signal<boolean>(false);

  /** Error message if the last custom invitation code request failed. */
  readonly saveCodeError = signal<string>('');

  /** Reactive counter incremented when participants/professors are mutated to notify views. */
  readonly participantsRefreshTrigger = signal<number>(0);

  /** Notifies all views (such as participants tab) to reload their participants list. */
  notifyParticipantsChanged(): void {
    this.participantsRefreshTrigger.update(count => count + 1);
  }

  /** Whether a cohort is currently loaded in context. */
  readonly isLoaded = computed<boolean>(() => this.cohort() !== null);

  /** Whether the cohort is archived, which leaves it read-only for everyone (US-06, CA6). */
  readonly isArchived = computed<boolean>(() => this.cohort()?.status === 'ARCHIVED');

  /** Persisted authoring preference; an omitted or unknown value means disabled. */
  readonly authoringEnabled = computed<boolean>(() => this.cohort()?.authoringEnabled === true);

  /**
   * Whether the cohort can actually use practical authoring. The backend authorizes it only
   * when AI and the authoring preference are both explicitly true. The gate also fails closed
   * while the context is loading, after a load error, or before the cohort is loaded, so a
   * previous cohort's flags never authorize the next one.
   */
  readonly authoringAvailable = computed<boolean>(
    () =>
      !this.isLoading() &&
      !this.error() &&
      this.cohort() !== null &&
      isCohortAuthoringAvailable(this.cohort()),
  );

  /**
   * Whether the authenticated user is an enrolled student in this cohort.
   */
  readonly isStudent = computed<boolean>(() =>
    isCohortStudent(this.membership(), this.cohort(), this.authService.currentUser()?.role),
  );

  /**
   * Whether the role of the authenticated professor allows changes.
   * True for GESTOR or PROFESSOR with write rights; false for PROFESSOR_READ_ONLY and STUDENT.
   */
  readonly hasWriteRole = computed<boolean>(() =>
    hasCohortWriteRole(
      this.membership(),
      this.cohort(),
      this.authService.currentUser()?.role,
      this.permissions.can('writeAnyCohortContent'),
    ),
  );

  /** Whether the user can change the cohort: a write role on a cohort that is not archived. */
  readonly canWrite = computed<boolean>(
    () =>
      this.cohort() !== null &&
      !this.isLoading() &&
      !this.error() &&
      this.hasWriteRole() &&
      !this.isArchived(),
  );

  /** Whether this person has the separate global roster and group management scope. */
  readonly canManageAnyCohort = computed<boolean>(() => this.permissions.can('manageAnyCohort'));

  /**
   * An operation code only opens an unassigned cohort to an ADMIN, whose capability also demands
   * the cohort scope. PROFESSOR and STUDENT packs carry these codes too, so for them the cohort
   * assignment decides: Courses rejects a read-only professor or a student with a 403.
   *
   * @param capability the operation capability the ADMIN must hold
   * @returns whether the signed-in ADMIN holds the capability
   */
  private canAsAdmin(capability: Capability): boolean {
    return (
      this.authService.currentUser()?.role?.toUpperCase() === 'ADMIN' &&
      this.permissions.can(capability)
    );
  }

  /** Whether the current course can be edited using its content-specific scope. */
  readonly canWriteCourseContent = computed<boolean>(
    () =>
      this.cohort() !== null &&
      !this.isLoading() &&
      !this.error() &&
      !this.isArchived() &&
      (hasCohortWriteRole(this.membership(), this.cohort(), this.authService.currentUser()?.role) ||
        this.permissions.can('writeAnyCohortContent')),
  );

  /** Whether cohort-level configuration is allowed by assignment or its operation permission. */
  readonly canConfigureCohort = computed<boolean>(
    () =>
      this.cohort() !== null &&
      !this.isLoading() &&
      !this.error() &&
      !this.isArchived() &&
      (hasCohortWriteRole(this.membership(), this.cohort(), this.authService.currentUser()?.role) ||
        this.canAsAdmin('configureCohortParameters')),
  );

  /** Whether the current course can be managed in attendance using its own operation permission. */
  readonly canWriteAttendance = computed<boolean>(
    () =>
      this.cohort() !== null &&
      !this.isLoading() &&
      !this.error() &&
      !this.isArchived() &&
      (hasCohortWriteRole(this.membership(), this.cohort(), this.authService.currentUser()?.role) ||
        this.canAsAdmin('writeCourseAttendance')),
  );

  /** Whether section settings can be changed by assignment or the operation-specific grant. */
  readonly canWriteSectionSettings = computed<boolean>(
    () =>
      this.cohort() !== null &&
      !this.isLoading() &&
      !this.error() &&
      !this.isArchived() &&
      (hasCohortWriteRole(this.membership(), this.cohort(), this.authService.currentUser()?.role) ||
        this.canAsAdmin('writeSectionSettings')),
  );

  /** Whether repository selection and refresh are allowed by assignment or their grant. */
  readonly canWriteContentRepository = computed<boolean>(
    () =>
      this.cohort() !== null &&
      !this.isLoading() &&
      !this.error() &&
      !this.isArchived() &&
      (hasCohortWriteRole(this.membership(), this.cohort(), this.authService.currentUser()?.role) ||
        this.canAsAdmin('writeContentRepository')),
  );

  /** Whether the current course can be activated or deactivated. */
  readonly canChangeCohortLifecycle = computed<boolean>(
    () =>
      this.cohort() !== null &&
      !this.isLoading() &&
      !this.error() &&
      !this.isArchived() &&
      (hasCohortWriteRole(this.membership(), this.cohort(), this.authService.currentUser()?.role) ||
        this.permissions.can('changeAnyCohortLifecycle')),
  );

  /** Whether the current course can be archived by this user. */
  readonly canArchiveCohort = computed<boolean>(
    () =>
      this.cohort() !== null &&
      !this.isLoading() &&
      !this.error() &&
      !this.isArchived() &&
      (hasCohortWriteRole(this.membership(), this.cohort(), this.authService.currentUser()?.role) ||
        this.permissions.can('archiveAnyCohort')),
  );

  /** Whether the current course roster is manageable by its assignment or the global scope. */
  readonly canManageParticipants = computed<boolean>(
    () =>
      this.cohort() !== null &&
      !this.isLoading() &&
      !this.error() &&
      !this.isArchived() &&
      (hasCohortWriteRole(this.membership(), this.cohort(), this.authService.currentUser()?.role) ||
        this.permissions.can('manageAnyCohortParticipants')),
  );

  /** Whether the current course groups are manageable by assignment or global scope. */
  readonly canManageGroups = computed<boolean>(
    () =>
      this.cohort() !== null &&
      !this.isLoading() &&
      !this.error() &&
      !this.isArchived() &&
      (hasCohortWriteRole(this.membership(), this.cohort(), this.authService.currentUser()?.role) ||
        this.permissions.can('manageAnyCohortGroups')),
  );

  /** Whether professor invitations are allowed for this course. */
  readonly canInviteProfessors = computed<boolean>(
    () =>
      this.cohort() !== null &&
      !this.isLoading() &&
      !this.error() &&
      !this.isArchived() &&
      (hasCohortWriteRole(this.membership(), this.cohort(), this.authService.currentUser()?.role) ||
        this.permissions.can('inviteProfessorsToAnyCohort')),
  );

  /** Whether the authenticated professor is restricted to read-only mode. */
  readonly isReadOnly = computed<boolean>(() => !this.canWrite());

  /**
   * Whether the user can read the summary tab of the loaded cohort. The membership only counts
   * when it is the one of that cohort, so the one of the cohort left behind never opens the tab.
   */
  readonly canViewDashboard = computed<boolean>(() => {
    const membership = this.membership();
    const current = membership?.courseCohortId === this.cohort()?.id ? membership : null;
    return canViewCohortDashboard(current, this.authService.currentUser()?.role);
  });

  /** i18n key of the descriptive role label for UI badges and screen readers. */
  readonly roleLabel = computed<string>(() => {
    const memRole = this.membership()?.role;
    if (memRole === MembershipRole.Manager) {
      return 'courses.roles.manager';
    }
    if (memRole === MembershipRole.Student) {
      return 'courses.roles.student';
    }
    if (memRole === MembershipRole.ReadOnlyProfessor || (!this.hasWriteRole() && memRole)) {
      return 'courses.roles.readOnlyProfessor';
    }
    if (memRole === MembershipRole.Professor) {
      return 'courses.roles.professor';
    }

    const legacyRole = this.cohort()?.professorRole;
    if (legacyRole === CohortRole.Manager) return 'courses.roles.manager';
    if (legacyRole === CohortRole.ReadOnlyProfessor) return 'courses.roles.readOnlyProfessor';
    if (legacyRole === CohortRole.Professor) return 'courses.roles.professor';

    if (this.isStudent()) {
      return 'courses.roles.student';
    }
    return 'courses.roles.professor';
  });

  /**
   * Loads the cohort details if not already loaded or if the ID changed.
   * Avoids redundant roundtrips when navigating between cohort child routes.
   */
  loadCohort(cohortId: string, force = false): void {
    if (
      !force &&
      (this.cohort()?.id === cohortId || this.inFlightCohortId === cohortId) &&
      !this.error()
    ) {
      return;
    }

    // Newer wins: cancel the previous load before starting this one, so a slower
    // response for another cohort cannot overwrite the active context. Its
    // finalize runs now, before the new request state is set.
    this.cancelLoad();
    this.requestedCohortId = cohortId;
    if (this.membershipErrorCohortId() !== null && this.membershipErrorCohortId() !== cohortId) {
      this.clearMembershipError();
    }
    if (this.cohort()?.id !== cohortId) {
      this.cohort.set(null);
      this.saveCodeError.set('');
    }
    // The membership guard may already have resolved the destination membership.
    if (this.membership()?.courseCohortId !== cohortId) {
      this.membership.set(null);
    }
    this.inFlightCohortId = cohortId;
    this.isLoading.set(true);
    this.error.set(null);

    this.loadSubscription = this.coursesService
      .getCohortByIdProgressively(cohortId, { quiet: true })
      .pipe(
        tap(detail => {
          this.cohort.set(detail);
          this.isLoading.set(false);
        }),
        catchError((err: unknown) => {
          this.error.set(this.loadErrorMessage(err));
          return of(null);
        }),
        finalize(() => {
          this.inFlightCohortId = null;
          this.isLoading.set(false);
        }),
      )
      .subscribe();
  }

  /** Sets the resolved membership response in the context. */
  setMembership(membership: CohortMembershipResponse): void {
    this.membership.set(membership);
    this.clearMembershipError();
  }

  /** Records a membership read failure without treating it as a permission refusal. */
  setMembershipFailure(cohortId: string): void {
    this.requestedCohortId = cohortId;
    this.membership.set(null);
    this.membershipErrorCohortId.set(cohortId);
    this.isRetryingMembership.set(false);
  }

  /** Whether a transient membership failure is already visible for this route. */
  hasMembershipErrorFor(cohortId: string): boolean {
    return this.membershipErrorCohortId() === cohortId;
  }

  /** Starts a manual retry only for the cohort whose failure is currently shown. */
  beginMembershipRetry(cohortId: string): boolean {
    if (!this.hasMembershipErrorFor(cohortId) || this.isRetryingMembership()) {
      return false;
    }
    this.isRetryingMembership.set(true);
    return true;
  }

  /** Clears the in-flight state when a retry completes or its view is destroyed. */
  finishMembershipRetry(): void {
    this.isRetryingMembership.set(false);
  }

  /** Clears the transient membership failure after recovery or a confirmed refusal. */
  clearMembershipError(): void {
    this.membershipErrorCohortId.set(null);
    this.isRetryingMembership.set(false);
  }

  /** Sets the cohort directly (e.g. from tests or preloaded state). */
  setCohort(cohort: CourseCohortDetail | null): void {
    this.cohort.set(cohort);
    this.requestedCohortId = cohort?.id ?? null;
    this.error.set(null);
    if (cohort?.id !== this.membershipErrorCohortId()) {
      this.clearMembershipError();
    }
  }

  /**
   * Applies a saved configuration to the active cohort so the layout reflects it
   * right away. Keeps the professor role, which the update response does not carry.
   * Turning AI on can record a request and move the calibration back to PENDING, so
   * both travel with the AI flag. A response without subject keeps the current one.
   * Moving to another subject takes its descriptions too and reads the course again, so
   * nothing inherited from the previous subject stays behind.
   */
  applyConfiguration(updated: CourseCohortDetail): void {
    if (this.inFlightCohortId === updated.id) {
      this.cancelLoad();
      this.inFlightCohortId = null;
      this.isLoading.set(false);
    }
    const active = this.cohort();
    const subjectMoved =
      active?.id === updated.id &&
      !!updated.courseBaseId &&
      updated.courseBaseId !== active.courseBaseId;
    this.cohort.update(current =>
      current?.id === updated.id
        ? {
            ...current,
            courseBaseId: updated.courseBaseId || current.courseBaseId,
            courseBaseName: updated.courseBaseName || current.courseBaseName,
            ...(subjectMoved
              ? {
                  courseBaseShortDescription: updated.courseBaseShortDescription,
                  courseBaseLongDescription: updated.courseBaseLongDescription,
                }
              : {}),
            startDate: updated.startDate,
            endDate: updated.endDate,
            settings: updated.settings,
            aiEnabled: updated.aiEnabled,
            calibrationStatus: updated.calibrationStatus,
            aiRequestedAt: updated.aiRequestedAt,
            ...(updated.authoringEnabled !== undefined
              ? { authoringEnabled: updated.authoringEnabled }
              : {}),
          }
        : current,
    );
    if (subjectMoved) {
      this.refresh();
    }
  }

  /** Reloads the current cohort. */
  reload(): void {
    const currentId = this.requestedCohortId ?? this.cohort()?.id;
    if (currentId) {
      this.loadCohort(currentId, true);
    }
  }

  /**
   * Silently refreshes the currently active cohort without side effects on error or isLoading.
   * If retrieval fails, the existing cohort is preserved and error/isLoading are untouched.
   */
  refresh(): void {
    const currentId = this.cohort()?.id;
    if (!currentId) {
      return;
    }

    this.cancelLoad();
    this.inFlightCohortId = currentId;

    this.loadSubscription = this.coursesService
      .getCohortById(currentId, { quiet: true })
      .pipe(
        tap(detail => {
          this.cohort.set(detail);
        }),
        catchError(() => of(null)),
        finalize(() => {
          if (this.inFlightCohortId === currentId) {
            this.inFlightCohortId = null;
          }
          this.loadSubscription = null;
        }),
      )
      .subscribe();
  }

  /** Clears the active cohort context. */
  clear(): void {
    this.cancelLoad();
    this.requestedCohortId = null;
    this.cohort.set(null);
    this.membership.set(null);
    this.clearMembershipError();
    this.error.set(null);
    this.isLoading.set(false);
    this.isSavingCode.set(false);
    this.saveCodeError.set('');
  }

  /**
   * Replaces the invitation code of the active cohort. The previous code
   * stops working immediately; students already enrolled are unaffected.
   * A one-off action: its failure is the interceptor's toast, nothing else.
   */
  regenerateInvitationCode(): void {
    const cohortId = this.cohort()?.id;
    if (!cohortId || !this.canWrite() || this.isRegeneratingCode() || this.isSavingCode()) {
      return;
    }

    this.isRegeneratingCode.set(true);

    // error-toast-exempt: the facade only frees the button; the global toast is the one notice.
    this.coursesService
      .regenerateInvitationCode(cohortId)
      .pipe(
        tap(updated => this.applyInvitationCode(cohortId, updated)),
        catchError(() => of(null)),
        finalize(() => {
          this.isRegeneratingCode.set(false);
        }),
      )
      .subscribe();
  }

  /**
   * Replaces the invitation code of the active cohort with one typed by the
   * professor or manager. The backend trims and upper-cases it; the previous
   * code stops working. `onSaved` runs only when the backend accepts it.
   */
  setInvitationCode(code: string, onSaved?: () => void): void {
    const cohortId = this.cohort()?.id;
    if (!cohortId || !this.canWrite() || this.isSavingCode() || this.isRegeneratingCode()) {
      return;
    }

    this.isSavingCode.set(true);
    this.saveCodeError.set('');

    this.coursesService
      .setInvitationCode(cohortId, code)
      .pipe(
        tap(updated => {
          this.applyInvitationCode(cohortId, updated);
          // The callback belongs to the cohort the request was sent for.
          if (this.cohort()?.id === cohortId) {
            onSaved?.();
          }
        }),
        catchError((err: unknown) => {
          if (this.cohort()?.id === cohortId) {
            this.saveCodeError.set(this.errorMessage(err, 'courses.layout.setCodeError'));
          }
          return of(null);
        }),
        finalize(() => {
          this.isSavingCode.set(false);
        }),
      )
      .subscribe();
  }

  /** Clears the error left by a previous custom code attempt. */
  clearSaveCodeError(): void {
    this.saveCodeError.set('');
  }

  private cancelLoad(): void {
    this.loadSubscription?.unsubscribe();
    this.loadSubscription = null;
  }

  private applyInvitationCode(cohortId: string, updated: CourseCohortResponse): void {
    // CourseCohortResponse carries no professorRole/courseBaseName: merge the
    // new fields over the already loaded detail instead of replacing it
    // outright, so the header does not lose those fields. Skip it if the user
    // moved to another cohort while the request was in flight.
    this.cohort.update(current =>
      current?.id === cohortId ? { ...current, ...updated } : current,
    );
    if (updated.invitationCode) {
      try {
        const facade = this.injector.get(CohortFacade, null, { optional: true });
        facade?.updateInvitationCode(cohortId, updated.invitationCode);
      } catch {
        // Ignore in isolated test environments where CohortFacade is not provided
      }
    }
  }

  /** Why the cohort could not be loaded, in words the user can act on; never the backend text. */
  private loadErrorMessage(err: unknown): string {
    const specific = courseCodeMessage(err, this.i18n);
    if (specific) return specific;
    switch (errorStatus(err)) {
      case 403:
        return this.i18n.t('courses.layout.loadForbidden');
      case 404:
        return this.i18n.t('courses.layout.loadNotFound');
      default:
        return userErrorMessage(err, this.i18n, this.i18n.t('courses.layout.loadError'));
    }
  }

  private errorMessage(err: unknown, fallbackKey: string): string {
    return userErrorMessage(err, this.i18n, this.i18n.t(fallbackKey));
  }
}

/** What the write rule reads from a cohort. */
type CohortForAccess = Pick<CourseCohortDetail, 'status' | 'professorRole'>;

/**
 * @param membership the user's membership in the cohort, when known
 * @param cohort the cohort, when known
 * @param authRole the role of the signed-in user
 * @returns whether the user takes part in the cohort as a student
 */
export function isCohortStudent(
  membership: CohortMembershipResponse | null | undefined,
  cohort: CohortForAccess | null | undefined,
  authRole: string | null | undefined,
): boolean {
  const memRole = membership?.role;
  if (memRole === MembershipRole.Student) {
    return true;
  }
  if (
    memRole === MembershipRole.Manager ||
    memRole === MembershipRole.Professor ||
    memRole === MembershipRole.ReadOnlyProfessor
  ) {
    return false;
  }
  // `professorRole` is the caller's own teaching assignment, never the cohort's: a student account
  // that also teaches the course (an assistant) keeps the staff view while the membership loads.
  if (cohort?.professorRole) {
    return false;
  }
  return authRole?.toUpperCase() === 'STUDENT';
}

/**
 * The write rule of a cohort, shared by every screen that edits it.
 * True for a write assignment, or for an ADMIN whose content scope is supplied explicitly.
 *
 * @param adminContentScope whether the ADMIN holds the effective global content permission
 * @returns whether the person may write course content, archived or not
 */
export function hasCohortWriteRole(
  membership: CohortMembershipResponse | null | undefined,
  cohort: CohortForAccess | null | undefined,
  authRole: string | null | undefined,
  adminContentScope = false,
): boolean {
  if (authRole?.toUpperCase() === 'ADMIN') {
    return adminContentScope;
  }
  if (isCohortStudent(membership, cohort, authRole)) {
    return false;
  }
  if (membership) {
    return membership.canWrite;
  }
  if (cohort?.professorRole) {
    const role = cohort.professorRole;
    return role === CohortRole.Manager || role === CohortRole.Professor;
  }
  return true;
}

/** @returns whether the user can change the cohort: a write role on a cohort that is not archived */
export function canWriteCohort(
  membership: CohortMembershipResponse | null | undefined,
  cohort: CohortForAccess | null | undefined,
  authRole: string | null | undefined,
): boolean {
  return hasCohortWriteRole(membership, cohort, authRole) && cohort?.status !== 'ARCHIVED';
}
