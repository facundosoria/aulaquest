import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  Injector,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterOutlet } from '@angular/router';
import { catchError, filter, finalize, forkJoin, map, of, throwError } from 'rxjs';

import {
  AccentService,
  GenericButton,
  GenericCallout,
  GenericCourseHeader,
  GenericNavTabItem,
  GenericPageLoading,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { valueOr } from '../../../../core/http';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
  withoutOrganizationPrefix,
} from '../../../../core/organization/organization-route.util';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { navigationForRole, primaryRole } from '../../../../core/layout/navigation/navigation';
import { UserCapabilitiesService } from '../../../../core/services/user-capabilities.service';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { AccountingService } from '../../../accounting/data-access/accounting.service';
import { agentChatVisibleAt } from '../../data-access/agent-chat.models';
import { StudentTourState } from '../../../student-tour/student-tour.state';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import {
  ACCESS_DENIED_PATH,
  isMembershipAccessDenied,
} from '../../data-access/cohort-membership.guard';
import { CohortMembershipService } from '../../data-access/cohort-membership.service';
import { recordCourseAccess } from '../../data-access/course-access.util';
import { isCohortGitConfigured } from '../../data-access/cohort-git.models';
import { CohortParticipantsService } from '../../data-access/cohort-participants.service';
import { cohortDisplayName, readCohortSettings } from '../../data-access/cohort-settings.models';
import { CoursesService } from '../../data-access/courses.service';
import { courseCodeMessage, errorCode, errorStatus } from '../../data-access/http-error.utils';
import {
  MultiInviteProfessorRequest,
  ProfessorCandidate,
  toCourseCohortProfessorsPaginatedResponse,
} from '../../data-access/professor-assignment.models';
import { CourseAgentChatComponent } from '../../ui/course-agent-chat/course-agent-chat.component';
import { CohortProfessorHeaderComponent } from '../../ui/cohort-professor-header/cohort-professor-header.component';
import {
  CohortProfessorNavComponent,
  studentCourseTabs,
} from '../../ui/cohort-professor-nav/cohort-professor-nav.component';
import { EditedChallengeNoticeComponent } from '../../ui/edited-challenge-notice/edited-challenge-notice.component';
import { ProfessorAssignmentModalComponent } from '../../ui/professor-assignment-modal/professor-assignment-modal.component';

/** Candidate role of a directory user; the backend sends it in upper case (`GESTOR`). */
function candidateRole(role: string | undefined): ProfessorCandidate['role'] {
  const normalized = role?.toLowerCase();
  if (normalized === 'student') return 'student';
  if (normalized === 'gestor' || normalized === 'manager') return 'manager';
  return 'teacher';
}

/**
 * Message for a failed professor assignment: the text of the backend `code` when it has one,
 * else a text per status. The interceptor rethrows the answer as an `ApiError`, so the code and
 * status are read with the shared helpers, never from `error.error`.
 */
function professorAssignmentErrorMessage(error: unknown, i18n: I18nPort): string {
  const specific = courseCodeMessage(error, i18n);
  if (specific) return specific;
  const code = errorCode(error);
  const status = errorStatus(error);
  if (code === 'CONFLICT' || status === 409) return i18n.t('courses.layout.assignErrors.conflict');
  if (code === 'NOT_FOUND' || status === 404) return i18n.t('courses.layout.assignErrors.notFound');
  if (code === 'FORBIDDEN' || code === 'ACCESS_DENIED' || status === 403)
    return i18n.t('courses.layout.assignErrors.forbidden');
  return i18n.t('courses.layout.assignErrors.generic');
}

/**
 * Container layout page acting as the shell wrapper for a course cohort (professor view).
 * Integrates persistent header metadata, internal navigation, and the router outlet.
 */

@Component({
  selector: 'app-cohort-layout-page',
  standalone: true,
  imports: [
    RouterOutlet,
    CohortProfessorHeaderComponent,
    CohortProfessorNavComponent,
    EditedChallengeNoticeComponent,
    ProfessorAssignmentModalComponent,
    GenericButton,
    GenericCallout,
    GenericCourseHeader,
    GenericPageLoading,
    ErrorStateComponent,
    CourseAgentChatComponent,
    TPipe,
  ],
  template: `
    <section class="cohort-layout-wrapper">
      @let membershipLoadError = membershipError();
      @let initialLoading = isLoading() && !cohort() && !membershipLoadError;
      <generic-page-loading [title]="'courses.layout.loading' | t" [loading]="initialLoading" />
      @if (membershipLoadError) {
        <div class="state-container">
          <app-error-state
            [title]="'courses.layout.membershipErrorTitle' | t"
            [description]="membershipLoadError"
            [retryLabel]="
              (isRetryingMembership()
                ? 'courses.layout.retryingMembership'
                : 'courses.layout.retryMembership'
              ) | t
            "
            [retryDisabled]="isRetryingMembership()"
            (retry)="retryMembership()"
          >
            <generic-button stateAction variant="ghost" size="sm" (click)="goBack()">
              {{ 'courses.layout.backToCourses' | t }}
            </generic-button>
          </app-error-state>
        </div>
      } @else if (initialLoading) {
        <!-- The page loading above keeps its live region mounted and shows the state. -->
      } @else if (error()) {
        <div class="state-container">
          <app-error-state
            [title]="'courses.layout.errorTitle' | t"
            [description]="error() ?? ''"
            [retryLabel]="'common.actions.retry' | t"
            (retry)="reload()"
          >
            <generic-button stateAction variant="ghost" size="sm" (click)="goBack()">
              {{ 'courses.layout.backToCourses' | t }}
            </generic-button>
          </app-error-state>
        </div>
      } @else if (cohort(); as currentCohort) {
        <!-- A global section shown for one course (Tienda) brings its own course switcher. -->
        @if (!outsideCourse()) {
          @if (isStudent()) {
            <generic-course-header
              variant="student"
              [title]="courseDisplayName()"
              [accentColor]="studentCourseColor()"
              [tabs]="studentNavTabs()"
            />
          } @else {
            <app-cohort-professor-header
              [cohort]="currentCohort"
              [currentUser]="currentUser()"
              [studentStats]="studentStats()"
              [canWrite]="canWrite()"
              [isStudent]="isStudent()"
              [isGestor]="canAssignProfessors()"
              [isArchived]="isArchived()"
              [hasGitOrganization]="hasGitOrganization()"
              [questionBankOpen]="questionBankOpen()"
              [canOpenQuestionBank]="canOpenQuestionBank()"
              [compact]="compactHeader()"
              (assignProfessors)="openAssignModal()"
              (openSettings)="goToCourseSection(currentCohort.id, 'settings')"
              (openGroups)="goToCourseSection(currentCohort.id, 'groups')"
              (openParameters)="goToCourseSection(currentCohort.id, 'parameters')"
              (openQuestionBank)="goToCourseSection(currentCohort.id, 'question-bank')"
              (openRoadmap)="openRoadmap(currentCohort.id)"
            />

            <app-cohort-professor-nav
              [cohortId]="currentCohort.id"
              [canWrite]="canWrite()"
              [isStudent]="isStudent()"
              [aiEnabled]="currentCohort.aiEnabled === true"
              [hiddenTabs]="hiddenTabs()"
              [isArchived]="isArchived()"
              [canViewDashboard]="canViewDashboard()"
              [canViewTeacherPanel]="canViewTeacherPanel()"
              [canAuthorChallenges]="canAuthorChallenges()"
            />
          }
        }

        <!-- Not a <main>: MainLayoutComponent already supplies the single page <main> landmark. -->
        <div
          class="cohort-main-body"
          id="cohort-main-content"
          tabindex="-1"
          [class.has-agent-chat]="showAgentChat()"
        >
          <div class="cohort-inner-content">
            @if (isArchived()) {
              <generic-callout
                class="cohort-banner"
                tone="info"
                [title]="'courses.layout.archivedTitle' | t"
              >
                <p>{{ 'courses.layout.archivedBody' | t }}</p>
              </generic-callout>
            } @else if (lacksWriteRole() && !isStudent()) {
              <generic-callout
                class="cohort-banner"
                tone="info"
                [title]="'courses.layout.readOnlyTitle' | t"
              >
                <p>{{ 'courses.layout.readOnlyBody' | t }}</p>
              </generic-callout>
            }
            <app-edited-challenge-notice [canWrite]="canWrite()" />
            <router-outlet />
          </div>
        </div>

        @if (showAgentChat()) {
          <app-course-agent-chat [cohortId]="currentCohort.id" />
        }

        @if (isAssignModalOpen()) {
          <app-professor-assignment-modal
            [candidates]="candidates()"
            [canGrantManager]="canAssignProfessors()"
            [assignedIds]="assignedIds()"
            [selectedIds]="selectedCandidateIds()"
            [submitting]="isSubmittingAssignment()"
            [requestError]="assignmentError()"
            [loadError]="professorsLoadError()"
            (cancelled)="closeAssignModal()"
            (submitted)="assignProfessor($event)"
          />
        }
      }
    </section>
  `,
  styles: `
    :host {
      /* Inside a course only the shell header stays in view: read by the page header. */
      --page-head-position: static;

      display: block;
      min-height: 100vh;
      color: var(--tpi-text);
    }

    .cohort-layout-wrapper {
      display: flex;
      flex-direction: column;
      min-height: 100vh;
    }

    /* A tab that fits itself to the window (the question editor) needs no extra height below. */
    :host:has([data-fit-viewport]),
    :host:has([data-fit-viewport]) .cohort-layout-wrapper {
      min-height: 0;
    }

    /* A tab can ask for the whole window to work on one task (grading one challenge, HU123):
       the course header steps aside and only the tabs stay. */
    :host:has([data-hide-course-header]) app-cohort-professor-header {
      display: none;
    }

    /* Creating a rubric takes the whole window (focused mode): the course header and its tabs
       step aside, and the page keeps its own way back. */
    :host:has([data-focus-task]) app-cohort-professor-header,
    :host:has([data-focus-task]) app-cohort-professor-nav,
    :host:has([data-focus-task]) .sticky-nav-sentinel {
      display: none;
    }

    /* A task page that leaves the course (adding a challenge to a section) hides the tabs too: the
       breadcrumb and its back link already say where it belongs and how to go back. */
    :host:has([data-hide-course-nav]) app-cohort-professor-nav {
      display: none;
    }

    .state-container {
      display: flex;
      justify-content: center;
      align-items: center;
      padding: 5rem 1.5rem;
      max-width: 40rem;
      margin: 0 auto;
      width: 100%;
    }

    /* The app shell already pads the page, as on the ranking: only the gap under the cohort nav. */
    .cohort-main-body {
      flex-grow: 1;
      padding-block-start: 1.25rem;
    }

    /* Room for the floating agent chat launcher, so it never covers the end of the material. */
    .cohort-main-body.has-agent-chat {
      padding-block-end: 4.5rem;
    }

    /* Room between the notice and the title/controls of the tab below it. */
    .cohort-banner {
      display: block;
      margin-bottom: 1.5rem;
    }

    /* Focused mode, or a task page that hides the header and the tabs (a new node), has no tabs
       above the content, so the gap that separates the content from them goes too. */
    :host:has([data-focus-task]) .cohort-main-body,
    :host:has([data-hide-course-header][data-hide-course-nav]) .cohort-main-body {
      padding-block-start: 0;
    }

    /* A page that hides the tabs and asks for it (the challenge introduction) sits right below the
       breadcrumb, with only the padding of the shell. Other focused pages keep their gap. */
    :host:has([data-flush-top]) .cohort-main-body {
      padding-block-start: 0;
    }

    .cohort-inner-content {
      width: 100%;
      max-width: 100%;
      margin: 0;
    }

    /* A tab that is a full-window scene (the ranking's 3D podium) takes all the height under the
       course tabs: the shell is fullbleed, so each level passes its height down. */
    :host:has([data-shell-fullbleed]) {
      display: flex;
      flex-direction: column;
      flex: 1;
      min-height: 0;
    }
    :host:has([data-shell-fullbleed]) .cohort-layout-wrapper,
    :host:has([data-shell-fullbleed]) .cohort-main-body,
    :host:has([data-shell-fullbleed]) .cohort-inner-content {
      display: flex;
      flex-direction: column;
      flex: 1;
      min-height: 0;
    }
    :host:has([data-shell-fullbleed]) .cohort-main-body {
      padding-block-start: 0;
    }
    /* The shell drops its padding for the scene; the course header and tabs keep theirs, so the
       course looks the same on every tab and only the scene goes edge to edge. */
    :host:has([data-shell-fullbleed]) app-cohort-professor-header,
    :host:has([data-shell-fullbleed]) app-cohort-professor-nav {
      box-sizing: border-box;
      width: min(100% - 2 * var(--shell-pad-inline), 1600px - 2 * var(--shell-pad-inline));
      margin-inline: auto;
    }
    :host:has([data-shell-fullbleed]) app-cohort-professor-header {
      margin-block-start: var(--shell-pad-top);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortLayoutPageComponent {
  private readonly router = inject(Router);
  private readonly accentService = inject(AccentService);
  private readonly tourState = inject(StudentTourState);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);
  private readonly auth = inject(AuthService);
  private readonly accounting = inject(AccountingService);
  private readonly coursesService = inject(CoursesService);
  private readonly participantsService = inject(CohortParticipantsService);
  readonly facade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly permissions = inject(PermissionsService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly capabilities = inject(UserCapabilitiesService);

  /** Cohort ID input bound from route parameter `:cohortId` or `:courseId`. */
  readonly cohortId = input<string>();
  readonly courseId = input<string>();

  readonly cohort = this.facade.cohort;
  readonly isLoading = this.facade.isLoading;
  readonly error = this.facade.error;
  readonly membershipError = this.facade.membershipError;
  readonly isRetryingMembership = this.facade.isRetryingMembership;
  readonly canWrite = this.facade.canWrite;
  readonly canViewDashboard = this.facade.canViewDashboard;
  /** The teacher panel tab: course staff holding the panel code; the route asks the membership. */
  readonly canViewTeacherPanel = computed(() => this.permissions.can('viewCourseTeacherPanel'));
  /** The submissions tab: the same capability the route asks for. */
  readonly canAuthorChallenges = computed(() => this.permissions.can('authorChallenges'));
  /** #204: the bank entry uses the same capability as its route. */
  readonly canOpenQuestionBank = computed(() => this.permissions.can('readTheoreticalBank'));
  readonly isStudent = this.facade.isStudent;
  /**
   * The read-only notice follows the role, not `canWrite()`: that one is also false while the
   * cohort reloads, and a reload is not a lack of access (same rule as `cohortReadOnlyReasonKey`).
   */
  readonly lacksWriteRole = computed(() => !this.facade.hasWriteRole());
  readonly isArchived = this.facade.isArchived;

  /** Current router URL, kept in step with every finished navigation. */
  private readonly url = toSignal(
    this.router.events.pipe(
      filter((event): event is NavigationEnd => event instanceof NavigationEnd),
      map(event => event.urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );
  /** The deepest route on screen, read again on every navigation. */
  private readonly leaf = computed(() => {
    this.url();
    let route = this.router.routerState.snapshot.root;
    while (route.firstChild) route = route.firstChild;
    return route;
  });
  /** The tab on screen asked for the small course header (route data `compactCourseHeader`). */
  readonly compactHeader = computed(() => this.leaf().data['compactCourseHeader'] === true);
  /**
   * A flag of any route on screen: a route under a page with a component (Mi progreso's tabs)
   * does not inherit the data of the section it belongs to.
   */
  private sectionData(key: string): unknown {
    return this.leaf()
      .pathFromRoot.map(route => route.data[key] as unknown)
      .reverse()
      .find(value => value !== undefined);
  }
  /**
   * A global section on screen (route data `outsideCourse`, the student's Tienda): no course
   * header and no tabs, and the market draws its own course switcher. Only for the student: the
   * professor reaches the same route as a tab of the course. It reads the role of the session, as
   * the shell rail does: known from the start, so the course header never shows for a moment while
   * the membership loads.
   */
  readonly outsideCourse = computed(
    () =>
      primaryRole(this.tokenStore.roles()) === 'STUDENT' &&
      this.sectionData('outsideCourse') === true,
  );
  /** Whether the course's question bank list is on screen (not the editor of one of its questions). */
  readonly questionBankOpen = computed(() =>
    /^\/courses\/[^/]+\/question-bank\/?$/.test(
      withoutOrganizationPrefix(this.url().split(/[?#]/, 1)[0]),
    ),
  );
  /** The student's agent chat, only on the course material pages. */
  readonly showAgentChat = computed(() => this.isStudent() && agentChatVisibleAt(this.url()));

  /**
   * Whether the course works with GitHub. Without an organization no practical challenge can
   * create its repository, so only these courses offer the download of the practical environment.
   * The call stays quiet and a response that is not available falls back to the settings key.
   *
   * A course with practical authoring enabled also counts: students cannot read the Git
   * configuration yet (that endpoint answers 403 to them), so without this a student of a course
   * with practical work would never see the download. Drop it once that read is open to members.
   */
  private readonly gitConfig = this.coursesService.getCohortGitConfigResource(() =>
    // A student's session is answered 403 by that endpoint: their visibility comes from the
    // settings and the authoring flags, so there is no point in a request that always fails.
    this.isStudent() ? undefined : this.cohort()?.id,
  );
  readonly hasGitOrganization = computed(
    () =>
      isCohortGitConfigured(this.gitConfig.hasValue() ? this.gitConfig.value() : undefined) ||
      readCohortSettings(this.cohort()?.settings).gitOrganization !== '' ||
      this.facade.authoringAvailable(),
  );

  /** The same permissions the tab routes check (cohortCapabilityGuard), so no tab opens on a 403. */
  readonly hiddenTabs = computed(() => {
    const hidden: string[] = [];
    if (!this.permissions.can('readCourseContent')) hidden.push('general');
    if (!this.permissions.can('readCourseAttendance')) hidden.push('attendance');
    // A read-only professor also sees the parameters: the page shows them without editing.
    if (!this.permissions.can('configureCohortParameters') || this.isStudent()) {
      hidden.push('parameters');
    }
    // The sections the shell sidebar already offers for the role (it links straight to this
    // course): the nav keeps only the tabs the sidebar has not.
    const can = (capability: Parameters<PermissionsService['can']>[0]): boolean =>
      this.permissions.can(capability);
    const sidebar = navigationForRole(primaryRole(this.tokenStore.roles()), can);
    for (const item of [...sidebar.primary, ...sidebar.secondary]) {
      // A section inside a tab (the market's movements) names no tab of its own.
      if (item.courseSection && !item.courseSection.includes('/')) hidden.push(item.courseSection);
    }
    return hidden;
  });

  readonly courseDisplayName = computed(() => {
    const current = this.cohort();
    return current ? cohortDisplayName(current) : '';
  });

  readonly studentCourseColor = computed(() => {
    const courseColor = readCohortSettings(this.cohort()?.settings).color;
    return courseColor || (this.accentService.active() ?? '');
  });

  readonly studentNavTabs = computed<GenericNavTabItem[]>(() => {
    const cohort = this.cohort();
    if (!cohort || !this.isStudent()) return [];
    const prefix = organizationPathPrefix(this.url());
    const root = scopeOrganizationPath(prefix, '/courses');
    return studentCourseTabs(cohort.aiEnabled === true, this.hiddenTabs()).map(tab => {
      const link = `${root}/${cohort.id}/${tab.path}`;
      return {
        id: tab.id,
        label: this.i18n.t(tab.label),
        href: link,
        link,
      };
    });
  });

  readonly isGestor = computed(() => {
    const membershipRole = this.facade.membership()?.role;
    if (membershipRole === 'GESTOR') {
      return true;
    }
    return this.cohort()?.professorRole === 'GESTOR';
  });

  /**
   * Assigning staff and listing who is assigned are decided by the permission the backend asks for
   * (`course.professor-invitation.write`, `course.cohort-professors.read`), not by the role. Until
   * the snapshot arrives the manager of the course keeps both, as before.
   */
  readonly canAssignProfessors = computed(() =>
    this.capabilities.state() === 'ready'
      ? this.capabilities.has('course.professor-invitation.write')
      : this.isGestor(),
  );
  readonly canReadProfessors = computed(() =>
    this.capabilities.state() === 'ready'
      ? this.capabilities.has('course.cohort-professors.read')
      : this.isGestor(),
  );

  readonly rosterResource = this.coursesService.listCourseCohortProfessors(() => {
    this.facade.participantsRefreshTrigger();
    return this.canReadProfessors() ? this.cohort()?.id : undefined;
  });

  // `value()` throws while the resource is in error: no assigned ids are known then.
  readonly assignedIds = computed(() =>
    toCourseCohortProfessorsPaginatedResponse(
      this.rosterResource.hasValue() ? this.rosterResource.value() : undefined,
    )
      .data.filter(professor => professor.activo !== false)
      .map(professor => professor.professorId),
  );

  /** The staff directory is only read while the assignment modal is open; each opening re-reads it. */
  private readonly professorsResource = rxResource({
    params: () => (this.isAssignModalOpen() ? true : undefined),
    stream: () => this.coursesService.getProfessors(),
  });

  readonly candidates = linkedSignal<ProfessorCandidate[]>(() => {
    const directory =
      this.professorsResource.status() === 'resolved' ? this.professorsResource.value() : [];
    return (directory ?? []).map(p => ({
      id: p.id,
      fullName: p.name,
      role: candidateRole(p.role),
    }));
  });
  readonly selectedCandidateIds = signal<string[]>([]);
  readonly isAssignModalOpen = signal(false);
  readonly isSubmittingAssignment = signal(false);
  readonly assignmentError = signal('');
  readonly professorsLoadError = computed(() =>
    this.professorsResource.error() ? this.i18n.t('courses.layout.professorsLoadError') : '',
  );

  readonly currentUser = computed(() => this.auth.currentUser());

  readonly studentStats = computed(() => {
    if (!this.isStudent()) return null;
    const id = this.cohort()?.id;
    if (!id) return null;
    const balance = valueOr(this.accounting.userAccounting, undefined)?.courses.find(
      c => c.courseId === id,
    );
    if (!balance) {
      return null;
    }
    return {
      lives: balance.lives,
      maxLives: balance.maxLives,
      ...(balance.reservedLives === undefined ? {} : { reservedLives: balance.reservedLives }),
      coins: balance.coins,
      xp: null,
    };
  });

  constructor() {
    // The panel of this page shows the lives: returning from the world must not show the old ones.
    afterNextRender(() => {
      this.accounting.refresh();
      // Back from a challenge of the student tour: it goes on from here.
      this.tourState.resumeIn(this.cohortId() ?? this.courseId());
    });
    // A global section shown for one course leaves the course out of the trail: it starts at the
    // section (the routes, or the market header, name it), in place of Mis cursos.
    inject(BreadcrumbService).bindPageCrumbs(
      () => {
        const cohort = this.cohort();
        return cohort && !this.outsideCourse()
          ? [{ label: cohortDisplayName(cohort), path: `/courses/${cohort.id}/general` }]
          : [];
      },
      () => (this.outsideCourse() ? 'section' : 'before'),
    );
    effect(() => {
      const id = this.cohortId() ?? this.courseId();
      if (id && !this.facade.hasMembershipErrorFor(id)) {
        this.facade.loadCohort(id);
      }
    });
    // Whatever way the person came in (a switcher, the sidebar, a link), this is now the course
    // opened last: the global sections (Billetera, the sidebar shortcuts) open it next time.
    effect(() => {
      const id = this.cohort()?.id;
      if (id) recordCourseAccess(id);
    });
  }

  reload(): void {
    this.facade.reload();
  }

  /** Retries the failed membership check without restarting the session or auto-retrying. */
  retryMembership(): void {
    const cohortId = this.cohort()?.id ?? this.cohortId() ?? this.courseId();
    if (!cohortId || !this.facade.beginMembershipRetry(cohortId)) {
      return;
    }

    this.injector
      .get(CohortMembershipService)
      .getMembership(cohortId)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.facade.finishMembershipRetry()),
      )
      .subscribe({
        next: membership => {
          this.facade.setMembership(membership);
          this.facade.loadCohort(cohortId);
        },
        error: (error: unknown) => {
          if (isMembershipAccessDenied(error)) {
            this.facade.clearMembershipError();
            void this.router.navigateByUrl(ACCESS_DENIED_PATH);
            return;
          }
          this.facade.setMembershipFailure(cohortId);
        },
      });
  }

  goBack(): void {
    void this.router.navigate(['/courses']);
  }

  goToCourseSection(
    cohortId: string,
    section: 'settings' | 'groups' | 'parameters' | 'question-bank',
  ): void {
    if (!cohortId) return;
    void this.router.navigate(['/courses', cohortId, section]);
  }

  /** Opens the course in Adventure Mode (the 3D roadmap) without going back to the list. */
  openRoadmap(cohortId: string): void {
    if (!cohortId) return;
    const rawRoadmap: unknown = this.router.parseUrl(this.router.url).queryParams['roadmap'];
    const roadmapId = typeof rawRoadmap === 'string' && rawRoadmap ? rawRoadmap : undefined;
    const rawGroup: unknown = this.router.parseUrl(this.router.url).queryParams['group'];
    const groupId = typeof rawGroup === 'string' && rawGroup ? rawGroup : undefined;
    const queryParams = {
      ...(roadmapId ? { roadmap: roadmapId } : {}),
      ...(groupId ? { group: groupId } : {}),
    };
    void this.router.navigate(['/roadmap/play', cohortId], { queryParams });
  }

  openAssignModal(): void {
    if (!this.canAssignProfessors() || this.isArchived() || !this.cohort()?.id) return;
    this.assignmentError.set('');
    this.selectedCandidateIds.set([]);
    this.isAssignModalOpen.set(true);
  }

  closeAssignModal(): void {
    if (!this.isSubmittingAssignment()) {
      this.isAssignModalOpen.set(false);
      this.selectedCandidateIds.set([]);
    }
  }

  assignProfessor(payload: MultiInviteProfessorRequest): void {
    const cohortId = this.cohort()?.id;
    if (
      !this.canAssignProfessors() ||
      this.isArchived() ||
      !cohortId ||
      payload.professorIds.length === 0
    )
      return;
    this.isSubmittingAssignment.set(true);
    this.assignmentError.set('');

    const existingProfessors = toCourseCohortProfessorsPaginatedResponse(
      this.rosterResource.hasValue() ? this.rosterResource.value() : undefined,
    ).data;

    const requests = payload.professorIds.map(id => {
      const existing = existingProfessors.find(p => p.professorId === id || p.id === id);
      if (existing?.activo === false) {
        const targetId = existing.id;
        return this.participantsService
          .updateProfessorStatus(cohortId, targetId, { active: true })
          .pipe(
            map((): { id: string; success: boolean; error: unknown } => ({
              id,
              success: true,
              error: null,
            })),
            catchError((error: unknown) => of({ id, success: false, error })),
          );
      }
      return this.coursesService
        .inviteProfessor(cohortId, {
          professorId: id,
          rol: payload.rol,
        })
        .pipe(
          catchError((error: unknown) => {
            if (errorStatus(error) === 409) {
              const targetId = existing?.id ?? id;
              return this.participantsService.updateProfessorStatus(cohortId, targetId, {
                active: true,
              });
            }
            return throwError(() => error);
          }),
          map((): { id: string; success: boolean; error: unknown } => ({
            id,
            success: true,
            error: null,
          })),
          catchError((error: unknown) => of({ id, success: false, error })),
        );
    });

    forkJoin(requests)
      .pipe(finalize(() => this.isSubmittingAssignment.set(false)))
      .subscribe({
        next: results => {
          const successful = results.filter(r => r.success);
          const failed = results.filter(r => !r.success);

          // If at least one assignment succeeded, reload the roster so assignedIds updates immediately,
          // and the participants table of the child route, which loads its own list.
          if (successful.length > 0) {
            this.rosterResource.reload();
            this.facade.loadCohort(cohortId);
            this.facade.notifyParticipantsChanged();
          }

          if (failed.length === 0) {
            this.selectedCandidateIds.set([]);
            this.isAssignModalOpen.set(false);
            this.toast.success(this.i18n.t('courses.professorAssignment.successMultiple'));
          } else {
            // Retain only the failed IDs in the selection so the user can easily retry
            const failedIds = failed.map(f => f.id);
            this.selectedCandidateIds.set(failedIds);

            const failedNames = failed
              .map(f => this.candidates().find(c => c.id === f.id)?.fullName ?? f.id)
              .join(', ');

            if (successful.length > 0) {
              this.assignmentError.set(
                this.i18n.t('courses.layout.assignErrors.partialFailure', {
                  successCount: successful.length,
                  failedCount: failed.length,
                  names: failedNames,
                }),
              );
            } else {
              const firstError = failed[0]?.error;
              this.assignmentError.set(
                firstError
                  ? professorAssignmentErrorMessage(firstError, this.i18n)
                  : this.i18n.t('courses.layout.assignErrors.generic'),
              );
            }
          }
        },
      });
  }
}
