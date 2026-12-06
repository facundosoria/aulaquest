import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { Observable, catchError, finalize, forkJoin, map, of, switchMap, tap } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericCourseCard,
  GenericEmptyState,
  GenericPagination,
  GenericSearchField,
  GenericSelect,
  type GenericSelectOption,
  GenericSpinner,
  GenericTabItem,
  GenericTabs,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';
import { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { RegionalFormatService } from '../../../../core/format';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../core/utils/persisted-view-mode.util';

const VIEW_KEY = 'tpi.view.courses.list';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS } from '../../../../core/pagination';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { pollEvery } from '../../../../core/utils/poll-every';
import { COURSES_POLL_SLOW_MS } from '../../data-access/courses-poll';
import { CourseStudentStatsService } from '../../data-access/course-student-stats.service';
import {
  getCourseAccessTimestamps,
  recordCourseAccess,
} from '../../data-access/course-access.util';
import { VisionColorPipe } from '../../../../core/a11y/vision-color.pipe';
import { cohortDisplayName, readCohortSettings } from '../../data-access/cohort-settings.models';
import { courseTermLabel } from '../../data-access/course-term';
import { cohortTeachingTeam, isTutorCurrentUser } from '../../data-access/cohort-tutors.util';
import { CourseBaseResponse, CreateCourseBaseRequest } from '../../data-access/course-base.models';
import {
  CloneCourseCohortRequest,
  CohortStatus,
  CourseCohortItem,
  CourseCohortResponse,
  CreateCourseCohortRequest,
} from '../../data-access/course-cohort.models';
import { CoursesService } from '../../data-access/courses.service';
import { CourseContentService } from '../../data-access/course-content.service';
import {
  cloneSelectedCourseQuestions,
  type CourseQuestionCloneProgress,
} from '../../data-access/course-question-clone.orchestrator';
import { SectionsService } from '../../data-access/sections.service';
import {
  cloneCourseRoadmap,
  clonedRoadmapSectionIds,
  prepareClonedRoadmap,
  selectedCourseSectionIds,
  type CourseRoadmapClonePort,
} from '../../data-access/course-roadmap-clone.orchestrator';
import {
  courseCodeMessage,
  errorStatus,
  nameConflictOf,
  userErrorMessage,
} from '../../data-access/http-error.utils';
import { errorCodeMessageKey } from '../../../../core/models/problem-details.model';
import { CohortFacade } from '../../data-access/cohort.facade';
import { StudentCourseTab, toStudentCourse } from '../../data-access/student-courses.models';
import type { CourseImportSubmission } from '../../data-access/course-import/course-import-submission';
import type { CourseImportRunState } from '../../data-access/course-import/course-import.orchestrator';
import { CourseImportRunComponent } from '../../ui/course-import-run/course-import-run.component';
import { CohortCardComponent } from '../../ui/cohort-card/cohort-card.component';
import { CourseBaseFormModalComponent } from '../../ui/course-base-form-modal/course-base-form-modal.component';
import {
  CourseCohortFormModalComponent,
  ProfessorOption,
} from '../../ui/course-cohort-form-modal/course-cohort-form-modal.component';
import { StudentCoursesComponent } from '../../ui/student-courses/student-courses.component';
import { AnswerSubmission, PendingSurvey } from '../../data-access/survey.models';
import {
  isSurveyOverdue,
  pickPendingSurvey,
  surveyDaysLeft,
  surveyReminderKey,
} from '../../data-access/survey-deadline';
import { surveyErrorMessage } from '../../data-access/survey-error-message';
import { SurveysService } from '../../data-access/surveys.service';
import { SurveyModalComponent } from '../../ui/survey-modal/survey-modal.component';
import { compareText } from '../../../../core/format';
import { RoadmapDataPort } from '../../../roadmap/data-access/roadmap/roadmap-data.port';
import { CourseRoadmapsService } from '../../../roadmap/data-access/course-roadmaps/course-roadmaps.service';
import type { Roadmap } from '../../../roadmap/data-access/roadmap/roadmap.models';
import type { CloneCourseContentSelection } from '../../ui/course-cohort-form-modal/course-cohort-form-modal.component';
import { TheoryBankService } from '../../../challenges/theoretical-challenges/data-access/theory-bank.service';
import { ItemCategoryService } from '../../../challenges/theoretical-challenges/data-access/item-category.service';

const DEFAULT_INSTITUTION_NAME = 'Universidad Tecnológica Nacional';

/**
 * Home page "Mis Cursos".
 *
 * Role-aware: students see the redesigned list (`screen-cursos-alumno`
 * mock) built from their own cohorts, while professors and managers keep the
 * cohort lifecycle board with its creation flows.
 */
@Component({
  selector: 'app-course-list-page',
  standalone: true,
  imports: [
    VisionColorPipe,
    CohortCardComponent,
    GenericCourseCard,
    CourseBaseFormModalComponent,
    CourseCohortFormModalComponent,
    CourseImportRunComponent,
    StudentCoursesComponent,
    SurveyModalComponent,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericConfirmModal,
    GenericEmptyState,
    GenericPagination,
    GenericSearchField,
    GenericSelect,
    GenericSpinner,
    GenericTabs,
    GenericViewToggle,
    RouterLink,
    TPipe,
  ],
  template: `
    @if (isStudentView()) {
      <section #studentList class="course-page" tabindex="-1">
        @if (surveyLoadError()) {
          <div class="pending-survey-banner">
            <generic-callout tone="danger" [title]="'surveys.error.loadTitle' | t">
              <div class="survey-banner-content">
                <p>{{ 'surveys.error.loadDescription' | t }}</p>
                <generic-button variant="primary" size="sm" (click)="checkPendingSurveys()">
                  {{ 'surveys.error.retry' | t }}
                </generic-button>
              </div>
            </generic-callout>
          </div>
        } @else if (pendingSurvey(); as survey) {
          <div class="pending-survey-banner">
            <generic-callout tone="warning" [title]="'surveys.banner.title' | t">
              <div class="survey-banner-content">
                <p>{{ surveyBannerText() }}</p>
                <generic-button variant="primary" size="sm" (click)="isSurveyModalOpen.set(true)">
                  {{ 'surveys.banner.action' | t }}
                </generic-button>
              </div>
            </generic-callout>
          </div>
        }

        @if (isFirstLoad()) {
          <div
            class="state-container"
            [attr.aria-label]="'courses.list.loadingAria' | t"
            aria-busy="true"
          >
            <generic-spinner [label]="'courses.list.student.loading' | t" />
          </div>
        } @else if (error()) {
          <generic-callout tone="danger" [title]="'courses.list.student.errorTitle' | t">
            <p>{{ 'courses.list.student.errorBody' | t }}</p>
            <div class="retry-action">
              <generic-button variant="ghost" size="sm" (click)="reloadCohorts()">
                {{ 'common.actions.retry' | t }}
              </generic-button>
            </div>
          </generic-callout>
        } @else {
          <app-student-courses
            [courses]="studentCourses()"
            [enterLabel]="enterLabel()"
            [(tab)]="studentTab"
            (tabChange)="onStudentTabChange($event)"
            [(search)]="search"
            [(sort)]="sort"
            [(view)]="view"
            (opened)="openStudentCourse($event)"
          />
          @if (totalElements() > pageSizeOptions[0]) {
            <div class="student-pagination" aria-live="polite">
              <generic-pagination
                [page]="page()"
                (pageChange)="goToStudentPage($event)"
                (pageSizeChange)="onStudentPageSizeChange($event)"
                [(pageSize)]="pageSize"
                [pageSizeOptions]="pageSizeOptions"
                allowCustomPageSize
                [total]="totalElements()"
                [noun]="'courses.list.paginationNoun' | t"
                [showingLabel]="'common.pagination.showing' | t"
                [ofLabel]="'common.pagination.of' | t"
                [pageSizeLabel]="'common.pagination.pageSize' | t"
                [navLabel]="'common.pagination.nav' | t"
                [previousLabel]="'common.pagination.previous' | t"
                [nextLabel]="'common.pagination.next' | t"
                [pageLabel]="'common.pagination.page' | t"
              />
            </div>
          }
        }
      </section>

      <app-survey-modal
        [(open)]="isSurveyModalOpen"
        [survey]="pendingSurvey()"
        [mandatory]="surveyOverdue()"
        [form]="surveyForm.hasValue() ? surveyForm.value() : null"
        [loading]="surveyForm.isLoading()"
        [loadError]="surveyFormError()"
        [submitting]="surveySubmitting()"
        (retry)="surveyForm.reload()"
        (submitAnswers)="submitSurvey($event)"
      />
    } @else {
      <section class="course-page">
        <header class="page-header" [class.page-header-admin]="showBackToHome()">
          <div class="page-titles">
            <h1>
              {{ (showBackToHome() ? 'admin.backoffice.nav.courses' : 'courses.list.title') | t }}
            </h1>
            @if (!showBackToHome()) {
              <p class="page-subtitle">{{ 'courses.list.subtitle' | t }}</p>
            }
          </div>
          <div class="header-actions">
            @if (canManageSubjects()) {
              <a genericButton variant="secondary" routerLink="subjects">
                {{ 'courses.list.manageSubjects' | t }}
              </a>
            }
            @if (canCreateCohort()) {
              <generic-button
                variant="primary"
                [disabled]="isLoadingCohortData()"
                (click)="openCreateCohortModal()"
              >
                {{
                  (isLoadingCohortData() ? 'courses.common.loading' : 'courses.list.createCourse')
                    | t
                }}
              </generic-button>
            }
          </div>
        </header>

        <!-- Status Filter Tabs (WAI-ARIA accessible via Tab and Arrow keys) -->
        <nav class="filter-tabs-nav" [attr.aria-label]="'courses.list.filterAria' | t">
          <generic-tabs
            [tabs]="tabs()"
            [activeId]="selectedTab()"
            (activeIdChange)="onTabChange($event)"
          />
        </nav>

        <div class="toolbar">
          <div class="toolbar-left">
            <generic-search-field
              class="toolbar-search"
              [label]="'courses.list.searchLabel' | t"
              [placeholder]="'courses.list.searchPlaceholder' | t"
              [clearLabel]="'courses.list.searchClear' | t"
              [(value)]="search"
            />
            <div class="toolbar-sort">
              <generic-select
                [label]="'courses.list.sortAria' | t"
                [options]="sortOptions()"
                [value]="sort()"
                (valueChange)="onSortChange($event)"
              />
            </div>
          </div>
          <generic-view-toggle
            [groupLabel]="'courses.list.view.group' | t"
            [cardsLabel]="'courses.list.view.cards' | t"
            [cardsTitle]="'courses.list.view.cardsTitle' | t"
            [listLabel]="'courses.list.view.list' | t"
            [listTitle]="'courses.list.view.listTitle' | t"
            [(mode)]="view"
          />
        </div>

        <!-- Cohorts Grid & UI States -->
        <main class="cohorts-section" aria-live="polite">
          @if (isFirstLoad()) {
            <div
              class="state-container"
              [attr.aria-label]="'courses.list.loadingAria' | t"
              aria-busy="true"
            >
              <generic-spinner [label]="'courses.list.loadingBoard' | t" />
            </div>
          } @else if (error()) {
            <generic-callout tone="danger" [title]="'courses.list.boardErrorTitle' | t">
              <p>{{ 'courses.list.boardErrorBody' | t }}</p>
              <div class="retry-action">
                <generic-button variant="ghost" size="sm" (click)="reloadCohorts()">
                  {{ 'common.actions.retry' | t }}
                </generic-button>
              </div>
            </generic-callout>
          } @else if (visibleCohorts().length === 0) {
            <generic-empty-state
              [title]="'courses.list.emptyTitle' | t"
              [description]="
                (search().trim().length > 0 ? 'courses.list.emptySearch' : emptyStateDescription())
                  | t
              "
            />
          } @else if (view() === 'list') {
            <div class="cohorts-rows" role="region" [attr.aria-label]="'courses.list.gridAria' | t">
              @for (cohort of visibleCohorts(); track cohort.id) {
                <app-cohort-card
                  [cohort]="cohort"
                  [currentUser]="currentUser()"
                  [view]="view()"
                  [canClone]="canCreateCohort()"
                  [canCloneAnyCohort]="canCloneAnyCohort()"
                  (viewCohort)="onViewCohort($event)"
                  (cloneCohort)="openCreateCohortModal($event)"
                  (openRoadmap)="onOpenRoadmap($event)"
                />
              }
            </div>
          } @else {
            <div class="cohorts-grid" role="region" [attr.aria-label]="'courses.list.gridAria' | t">
              @for (cohort of visibleCohorts(); track cohort.id) {
                <!-- The student's course card, without the level, progress and lives a staff member
                     does not have: title, dates, course colour and link.
                     TODO(ui-kit#497): status badge and dates anchored to the bottom of the card. -->
                <generic-course-card
                  [style.--accent-primary-fill]="
                    (cohortColor(cohort) | visionColor) ?? 'var(--tpi-primary)'
                  "
                  [headingLevel]="2"
                  [title]="nameOf(cohort)"
                  [dates]="periodOf(cohort)"
                  [level]="null"
                  [progress]="null"
                  [lives]="null"
                  [href]="'/courses/' + cohort.id"
                  (opened)="openCohortCard($event, cohort)"
                />
              }
            </div>
          }

          @if (!isLoading() && !error() && totalElements() > pageSizeOptions[0]) {
            <generic-pagination
              class="pagination"
              [page]="page()"
              (pageChange)="goToPage($event)"
              (pageSizeChange)="goToPage(0)"
              [(pageSize)]="pageSize"
              [pageSizeOptions]="pageSizeOptions"
              allowCustomPageSize
              [total]="totalElements()"
              [noun]="'courses.list.paginationNoun' | t"
              [showingLabel]="'common.pagination.showing' | t"
              [ofLabel]="'common.pagination.of' | t"
              [pageSizeLabel]="'common.pagination.pageSize' | t"
              [navLabel]="'common.pagination.nav' | t"
              [previousLabel]="'common.pagination.previous' | t"
              [nextLabel]="'common.pagination.next' | t"
              [pageLabel]="'common.pagination.page' | t"
            />
          }
        </main>
      </section>

      @if (isCreateCohortModalOpen()) {
        <app-course-cohort-form-modal
          [courseBases]="availableCourseBases()"
          [initialCourseBaseId]="newCourseBaseId()"
          [canCreateCourseBase]="canCreateSubjectFromCohortForm()"
          [professors]="availableProfessors()"
          [existingCohorts]="cloneableCohorts()"
          [cloneOriginCohort]="selectedCohortToClone()"
          [originRoadmap]="cloneOriginRoadmap()"
          [originMaterials]="cloneOriginContents.value() ?? []"
          [originQuestions]="cloneOriginQuestions.value() ?? []"
          [originQuestionsLoading]="cloneOriginQuestions.isLoading()"
          [originQuestionsError]="cloneOriginQuestionError()"
          [cloneQuestionsProgress]="cloneQuestionsProgress()"
          [originRoadmapLoading]="cloneOriginRoadmapLoading() || cloneOriginContents.isLoading()"
          [originRoadmapError]="cloneOriginRoadmapError() || cloneOriginContentError()"
          [submitting]="isSubmittingCohort()"
          [requestError]="cohortRequestError()"
          [loadError]="cohortFormOptionsLoadError()"
          [nameConflict]="cohortNameConflict()"
          (createCourseBaseRequested)="openCreateModal()"
          (loadRetried)="retryCloneOriginLoad()"
          (submitted)="createCourseCohort($event)"
          (importSubmitted)="startImport($event)"
          (cloneSubmitted)="cloneCourseCohort($event)"
          (originCohortSelected)="loadCloneOriginRoadmap($event)"
          (cancelled)="closeCreateCohortModal()"
        />
      }

      @if (importSubmission(); as submission) {
        <app-course-import-run
          [submission]="submission"
          (finished)="onImportFinished($event)"
          (closed)="onImportClosed()"
        />
      }

      <generic-confirm-modal
        [(open)]="leaveImportConfirmOpen"
        [title]="'courses.import.run.leaveTitle' | t"
        [message]="'courses.import.run.routeLeaveMessage' | t"
        [confirmLabel]="'courses.import.run.routeLeaveConfirm' | t"
        [cancelLabel]="'courses.import.run.leaveCancel' | t"
        (confirmed)="confirmLeaveImport()"
        (cancelled)="cancelLeaveImport()"
      />

      <!-- After the cohort form so it stacks on top when opened from its subject picker. -->
      @if (isCreateModalOpen()) {
        <app-course-base-form-modal
          [institutionId]="institutionId()!"
          [submitting]="isSubmitting()"
          [requestError]="requestError()"
          [nameTakenError]="baseNameTakenError()"
          [shortNameTakenError]="baseShortNameTakenError()"
          (submitted)="createCourseBase($event)"
          (cancelled)="closeCreateModal()"
        />
      }
    }
  `,
  styles: `
    :host {
      display: block;
      color: var(--tpi-text);
    }

    .course-page {
      display: grid;
      gap: var(--page-gap);
    }

    .page-header-admin {
      align-items: flex-start;
    }

    .pending-survey-banner {
      margin-bottom: 0.5rem;
    }

    .survey-banner-content {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 1rem;
      flex-wrap: wrap;
    }

    .survey-banner-content p {
      margin: 0;
    }

    .page-header {
      display: flex;
      align-items: flex-end;
      justify-content: space-between;
      gap: 1.5rem;
      padding-bottom: 1.25rem;
      border-bottom: 1px solid var(--tpi-border);
    }

    .header-actions {
      display: flex;
      align-items: center;
      gap: 0.75rem;
      flex-wrap: wrap;
    }

    .page-titles {
      display: flex;
      flex-direction: column;
      gap: 0.35rem;
    }

    h1,
    .page-subtitle,
    generic-callout p {
      margin: 0;
    }

    /* Same heading scale as the market pages: the kit's h1 tokens. */
    h1 {
      color: var(--tpi-text);
      font-family: var(--font-retro);
      font-size: var(--fs-h1-px);
      line-height: 1.55;
      letter-spacing: 0.02em;
    }

    :host-context([data-appearance='sober']) h1 {
      font-size: var(--fs-h1);
      line-height: 1.15;
    }

    .page-subtitle {
      color: var(--tpi-text-secondary);
      font-family: var(--font-arcade), sans-serif;
      font-size: 0.95rem;
    }

    .filter-tabs-nav {
      margin-bottom: 0.5rem;
    }

    .toolbar {
      display: flex;
      flex-wrap: wrap;
      align-items: flex-end;
      justify-content: space-between;
      gap: 0.75rem;
      padding: 0.75rem 1rem;
      margin-bottom: 1.5rem;
      background: var(--tpi-surface);
      border: 1px solid var(--tpi-border);
      border-radius: var(--radius-card, 12px);
    }

    .toolbar-left {
      display: flex;
      flex: 1 1 auto;
      flex-wrap: wrap;
      align-items: flex-end;
      gap: 0.75rem;
      min-width: 0;
    }

    .toolbar-search {
      flex: 1 1 15rem;
      max-width: 20rem;
    }

    .toolbar-sort {
      flex: 0 1 14rem;
    }

    .cohorts-rows {
      display: grid;
      gap: 0.75rem;
    }

    /* The kit styles its own tabs since 0.5.0 (.tpi-tabs/.tpi-tab);
       the old ::ng-deep overrides targeting .tablist/.tab are removed. */

    .cohorts-section {
      min-height: 16rem;
    }

    .state-container {
      display: flex;
      justify-content: center;
      align-items: center;
      padding: 4rem 1rem;
    }

    .retry-action {
      margin-top: 0.75rem;
    }

    .cohorts-grid {
      display: grid;
      /* The cards are square: narrower columns keep them from turning into tall blocks. */
      grid-template-columns: repeat(auto-fill, minmax(min(100%, 20rem), 1fr));
      grid-auto-rows: 1fr;
      gap: 1.5rem;
      align-items: stretch;
    }

    /* TODO(ui-kit#425): the grid host stretches the kit's inner card to the row height until the
       card fills its container itself (same as the student's "Mis cursos"). */
    .cohorts-grid generic-course-card {
      display: grid;
      min-width: 0;
      overflow-wrap: anywhere;
    }

    .student-pagination {
      display: flex;
      justify-content: center;
      padding-block: var(--space-4);
    }

    .pagination {
      display: block;
      margin-top: 1.5rem;
    }

    @media (max-width: 40rem) {
      .page-header {
        align-items: stretch;
        flex-direction: column;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseListPageComponent implements LeaveConfirmable {
  readonly facade = inject(CohortFacade);
  private readonly permissions = inject(PermissionsService);
  private readonly service = inject(CoursesService);
  private readonly roadmap = inject(RoadmapDataPort) as CourseRoadmapClonePort &
    Pick<RoadmapDataPort, 'syncSections'>;
  private readonly courseRoadmaps = inject(CourseRoadmapsService);
  private readonly sectionsService = inject(SectionsService);
  private readonly courseContentService = inject(CourseContentService);
  private readonly questionBank = inject(TheoryBankService);
  private readonly questionCategories = inject(ItemCategoryService);
  private readonly router = inject(Router);
  private readonly auth = inject(AuthService);
  readonly currentUser = this.auth.currentUser;
  private readonly studentStatsService = inject(CourseStudentStatsService);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly surveysService = inject(SurveysService);

  readonly pendingSurvey = signal<PendingSurvey | null>(null);
  /** Days left to answer the pending survey; 0 once the grace period is over. */
  readonly surveyDaysRemaining = computed(() =>
    surveyDaysLeft(this.pendingSurvey()?.archivedAt, new Date()),
  );
  /** Past its grace period the survey is mandatory again: the modal opens by itself. */
  readonly surveyOverdue = computed(() => this.surveyDaysRemaining() === 0);
  readonly surveyBannerText = computed(() => {
    this.i18n.lang();
    const survey = this.pendingSurvey();
    if (!survey) return '';
    const course = survey.subjectName || survey.title;
    const days = this.surveyDaysRemaining();
    return this.i18n.t(surveyReminderKey(days), { course, days: days ?? 0 });
  });
  readonly cloneOriginRoadmap = signal<Roadmap | null>(null);
  readonly cloneOriginRoadmapLoading = signal(false);
  readonly cloneOriginRoadmapError = signal('');
  readonly cloneOriginCohortId = signal('');
  readonly isCreateCohortModalOpen = signal(false);
  /** Document handed over by the cohort form; set while its import run drawer is mounted. */
  readonly importSubmission = signal<CourseImportSubmission | null>(null);
  /** True from the start of an import until its run stops, so leaving the page asks first. */
  readonly importRunning = signal(false);
  readonly leaveImportConfirmOpen = signal(false);
  private leaveImportDecision: ((leave: boolean) => void) | null = null;
  readonly cloneOriginContents = this.courseContentService?.listContents(
    () => this.cloneOriginCohortId() || undefined,
    () => undefined,
    () => true,
    { quiet: true },
  );
  readonly cloneOriginContentError = computed(() =>
    this.cloneOriginContents.error() ? this.i18n.t('courses.cohortForm.cloneContentError') : '',
  );
  readonly cloneOriginQuestions = rxResource({
    params: () =>
      this.isCreateCohortModalOpen() ? this.cloneOriginCohortId() || undefined : undefined,
    stream: ({ params: cohortId }) => this.questionBank.fetchAll({ cohortId }),
  });
  readonly cloneOriginQuestionError = computed(() =>
    this.cloneOriginQuestions.error() ? this.i18n.t('courses.cohortForm.cloneQuestionsError') : '',
  );
  readonly isSurveyModalOpen = signal(false);
  readonly surveyLoadError = signal(false);
  readonly surveySubmitting = signal(false);

  /** Form of the pending survey, loaded only while its modal is open. */
  readonly surveyForm = this.surveysService.surveyForm(() =>
    this.isSurveyModalOpen() ? this.pendingSurvey()?.cohortId : undefined,
  );

  readonly surveyFormError = computed<string | null>(() => {
    this.i18n.lang();
    const error = this.surveyForm.error();
    return error ? surveyErrorMessage(error, this.i18n, 'surveys.respond.loadError') : null;
  });

  /**
   * Students see the redesigned variant; every other role keeps the
   * professor lifecycle board below.
   */
  readonly isStudentView = computed(
    () => (this.auth.currentUser()?.role ?? '').toUpperCase() === 'STUDENT',
  );
  readonly showBackToHome = computed(() => {
    const role = (this.auth.currentUser()?.role ?? '').toUpperCase();
    return (role === 'ADMIN' || role === 'GESTOR') && this.permissions.can('openBackoffice');
  });
  backofficeHomeLink(): string {
    return scopeOrganizationPath(organizationPathPrefix(this.router.url), '/admin');
  }

  /** Cohorts shown on the student cards: active and archived ones. */
  private readonly studentCohorts = computed(() =>
    this.isStudentView()
      ? this.facade
          .cohorts()
          .filter(cohort => cohort.status === 'ACTIVE' || cohort.status === 'ARCHIVED')
      : [],
  );

  /** Teaching staff of the student cohorts, so professors assigned later show up too. */
  private readonly teachingStaff = this.service.getCohortsTeachingStaffResource(
    computed(() => this.studentCohorts().map(cohort => cohort.id), {
      equal: (left, right) =>
        left.length === right.length && left.every((id, index) => id === right[index]),
    }),
  );

  /**
   * Courses of the student variant: active and archived cohorts of the authenticated user,
   * enriched with accounting / gamification stats and the current teaching team.
   */
  readonly studentCourses = computed(() => {
    const statsMap = this.studentStatsService.statsByCourse();
    const currentUser = this.auth.currentUser();
    const staffByCohort = this.teachingStaff.value();

    return this.studentCohorts().map(cohort => {
      const combinedStats = statsMap.get(cohort.id);
      const staff = staffByCohort?.get(cohort.id);
      const professors = staff
        ? cohortTeachingTeam(cohort.settings, staff).map(tutor =>
            isTutorCurrentUser(tutor, currentUser) ? { ...tutor, isCurrentUser: true } : tutor,
          )
        : undefined;
      return toStudentCourse(
        cohort,
        combinedStats,
        professors,
        undefined,
        currentUser,
        this.i18n.locale(),
        this.regionalFormat,
      );
    });
  });

  /** Appearance wording of the card action (mock formal/gamer labels). */
  readonly enterLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t('courses.list.student.enterFormal');
  });

  statusLabel(status: string): string {
    const key = `courses.status.${status}`;
    return this.i18n.has(key) ? this.i18n.t(key) : status;
  }

  readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return (['ACTIVE', 'DRAFT', 'ARCHIVED', 'ALL'] as const).map(id => ({
      id,
      label: this.i18n.t(`courses.list.tabs.${id}`),
    }));
  });

  constructor() {
    // Coming back from a course or from the world, this screen is mounted again but the shared
    // balances are not: without this, the lives it shows are the ones read before playing.
    afterNextRender(() => this.studentStatsService.refresh());
    effect(() => {
      this.search();
      this.sort();
      this.facade.selectedTab();
      untracked(() => this.facade.page.set(0));
    });
    effect(() => {
      persistViewMode(VIEW_KEY, this.view());
    });
    effect(() => {
      const isStudent = this.isStudentView();
      untracked(() => {
        if (isStudent) {
          this.studentTab.set('active');
          this.facade.reset('ACTIVE', PAGE_SIZE.cards);
          this.checkPendingSurveys();
        } else {
          this.facade.reset('ACTIVE', PAGE_SIZE.cards);
        }
      });
    });
  }

  readonly studentTab = signal<StudentCourseTab>('active');
  private readonly studentList = viewChild<ElementRef<HTMLElement>>('studentList');

  onStudentTabChange(tab: StudentCourseTab): void {
    this.studentTab.set(tab);
    this.facade.setTab(tab === 'active' ? 'ACTIVE' : tab === 'history' ? 'ARCHIVED' : 'ALL');
  }

  goToStudentPage(page: number): void {
    this.facade.goToPage(page);
    this.studentList()?.nativeElement.focus();
  }

  onStudentPageSizeChange(newSize: number): void {
    this.facade.pageSize.set(newSize);
    this.facade.page.set(0);
    this.studentList()?.nativeElement.focus();
  }

  checkPendingSurveys(): void {
    this.surveyLoadError.set(false);
    this.surveysService.refreshPendingSurveys().subscribe({
      next: surveys => {
        this.surveyLoadError.set(false);
        if (surveys && surveys.length > 0) {
          // The same survey the student home names. An overdue one opens by itself; within the
          // grace period the student is only reminded, and opens it from the banner when ready.
          const now = new Date();
          const picked = pickPendingSurvey(surveys, now) ?? null;
          this.pendingSurvey.set(picked);
          if (picked && isSurveyOverdue(picked, now)) this.isSurveyModalOpen.set(true);
        } else {
          this.pendingSurvey.set(null);
        }
      },
      error: () => {
        this.surveyLoadError.set(true);
      },
    });
  }

  submitSurvey(answers: AnswerSubmission[]): void {
    const cohortId = this.pendingSurvey()?.cohortId;
    if (!cohortId || this.surveySubmitting()) return;

    this.surveySubmitting.set(true);
    this.surveysService
      .submitResponses(cohortId, { answers })
      .pipe(finalize(() => this.surveySubmitting.set(false)))
      .subscribe({
        next: () => {
          this.toast.success(
            this.i18n.t('surveys.respond.successToastTitle'),
            this.i18n.t('surveys.respond.successToastBody'),
          );
          this.isSurveyModalOpen.set(false);
          this.checkPendingSurveys();
        },
        error: (err: unknown) => {
          this.toast.error(
            this.i18n.t('surveys.respond.errorToastTitle'),
            surveyErrorMessage(err, this.i18n, 'surveys.respond.errorToastBody'),
          );
        },
      });
  }

  readonly selectedTab = this.facade.selectedTab;
  readonly page = this.facade.page;
  readonly pageSize = this.facade.pageSize;
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.cards;
  readonly cohorts = this.facade.cohorts;
  readonly totalElements = this.facade.totalElements;
  readonly totalPages = this.facade.totalPages;
  readonly isLoading = this.facade.isLoading;
  readonly isFirstLoad = this.facade.isFirstLoad;
  readonly error = this.facade.error;
  readonly emptyStateDescription = this.facade.emptyStateDescription;

  /**
   * Cohorts created, archived or assigned by other people show up without F5: the list is read
   * again in the background, keeping the cards on screen, except while a form or an import is open.
   */
  private readonly keepFresh = pollEvery(() => this.facade.reload(), {
    intervalMs: COURSES_POLL_SLOW_MS,
    isBusy: () =>
      this.isLoading() ||
      this.isCreateModalOpen() ||
      this.isCreateCohortModalOpen() ||
      this.isSurveyModalOpen() ||
      this.importSubmission() !== null ||
      this.leaveImportConfirmOpen(),
  });
  readonly isGestor = this.facade.isGestor;
  readonly isAdmin = this.facade.isAdmin;
  /**
   * Creating, editing and deactivating subjects need the same permission the backend asks for. The
   * header only links to "Materias", where subjects are created; the cohort form can still open the
   * subject form.
   */
  readonly canCreateSubject = computed(() => this.permissions.can('createSubject'));
  readonly canManageSubjects = this.canCreateSubject;
  readonly canCreateCohort = computed(() => this.permissions.can('createCourseCohort'));
  /**
   * Courses lets an unassigned ADMIN write, and so clone, a course when it holds one of the
   * cohort scopes. Everyone else clones only the courses their assignment lets them write.
   */
  readonly canCloneAnyCohort = computed(
    () =>
      this.isAdmin() &&
      (this.permissions.can('manageAnyCohort') ||
        this.permissions.can('writeAnyCohortContent') ||
        this.permissions.can('changeAnyCohortLifecycle')),
  );
  /**
   * Professors may also create a subject, but only from inside the cohort form; the page header
   * action stays for managers. The backend has the last word on the permission.
   */
  readonly canCreateSubjectFromCohortForm = this.canCreateCohort;

  /** Whether the subject form may open or submit right now. */
  private mayCreateSubject(): boolean {
    return (
      this.canCreateSubject() ||
      (this.isCreateCohortModalOpen() && this.canCreateSubjectFromCohortForm())
    );
  }

  // Toolbar state
  readonly search = this.facade.search;
  readonly sort = signal<'recent' | 'name'>('recent');
  readonly view = signal<ViewMode>(readPersistedViewMode(VIEW_KEY));

  readonly sortOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'recent', label: this.i18n.t('courses.list.sortRecent') },
      { value: 'name', label: this.i18n.t('courses.list.sortName') },
    ];
  });

  onSortChange(value: string): void {
    if (value === 'recent' || value === 'name') {
      this.sort.set(value);
    }
  }

  private readonly filteredCohorts = computed(() => {
    const list = this.facade.cohorts();
    if (this.sort() === 'name') {
      return [...list].sort((a, b) => {
        const nameA = cohortDisplayName(a);
        const nameB = cohortDisplayName(b);
        return compareText(nameA, nameB, this.i18n.locale());
      });
    }
    if (this.sort() === 'recent') {
      const timestamps = getCourseAccessTimestamps();
      const hasAnyTimestamp = list.some(c => (timestamps[c.id] ?? 0) > 0);
      if (hasAnyTimestamp) {
        return [...list].sort((a, b) => {
          const timeA = timestamps[a.id] ?? 0;
          const timeB = timestamps[b.id] ?? 0;
          return timeB - timeA;
        });
      }
    }
    return list;
  });

  readonly visibleCohorts = this.filteredCohorts;

  protected cohortColor(cohort: CourseCohortItem): string {
    return readCohortSettings(cohort.settings).color;
  }

  protected nameOf(cohort: CourseCohortItem): string {
    return cohortDisplayName(cohort);
  }

  protected periodOf(cohort: CourseCohortItem): string {
    return courseTermLabel(cohort.startDate, cohort.endDate, this.i18n);
  }

  /** A plain click opens the course in the app; a click with a modifier key opens a new tab. */
  protected openCohortCard(event: MouseEvent, cohort: CourseCohortItem): void {
    if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) {
      // A new tab still counts as a visit, so the "recent" order sees it.
      recordCourseAccess(cohort.id);
      return;
    }
    event.preventDefault();
    this.onViewCohort(cohort);
  }

  // Modal & Course Base state
  readonly isCreateModalOpen = signal(false);
  readonly isLoadingInstitution = signal(false);
  readonly isSubmitting = signal(false);
  readonly institutionId = signal<string | null>(null);
  readonly requestError = signal('');
  /** A taken name or short name of the subject, shown under its field of the form. */
  readonly baseNameTakenError = signal('');
  readonly baseShortNameTakenError = signal('');

  // Course Cohort modal state
  readonly isLoadingCohortData = signal(false);
  readonly isSubmittingCohort = signal(false);
  readonly selectedCohortToClone = signal<CourseCohortItem | null>(null);
  readonly cloneableCohorts = signal<CourseCohortItem[]>([]);
  readonly availableCourseBases = signal<CourseBaseResponse[]>([]);
  /** Subject created from inside the cohort form, preselected there once it exists. */
  readonly newCourseBaseId = signal('');
  readonly availableProfessors = signal<ProfessorOption[]>([]);
  /** Shown in the cohort form when the professor list failed; the form still opens without it. */
  readonly professorsLoadError = signal('');
  readonly cloneOriginsLoadError = signal('');
  readonly cohortFormOptionsLoadError = computed(() =>
    [this.professorsLoadError(), this.cloneOriginsLoadError()].filter(Boolean).join(' '),
  );
  readonly cohortRequestError = signal('');
  readonly cohortNameConflict = signal(false);
  /** Progress of the selected question copies, null until their source bank is being read. */
  readonly cloneQuestionsProgress = signal<CourseQuestionCloneProgress | null>(null);

  /**
   * Toasts a failed lookup: the specific reason of the backend code first, then a 403 explains the
   * role limit, anything else a translated message.
   */
  private notifyError(error: unknown, fallbackKey: string, forbiddenKey?: string): void {
    this.toast.error(
      courseCodeMessage(error, this.i18n) ??
        (errorStatus(error) === 403
          ? forbiddenKey
            ? this.i18n.t(forbiddenKey)
            : userErrorMessage(error, this.i18n, this.i18n.t(fallbackKey))
          : userErrorMessage(error, this.i18n, this.i18n.t(fallbackKey))),
    );
  }

  onTabChange(tabId: string): void {
    this.facade.setTab(tabId as CohortStatus | 'ALL');
  }

  goToPage(page: number): void {
    this.facade.goToPage(page);
  }

  reloadCohorts(): void {
    this.facade.reload();
  }

  /** Student card action: opens the course overview page for the cohort. */
  openStudentCourse(cohortId: string): void {
    recordCourseAccess(cohortId);
    void this.router.navigate(['/courses', cohortId]);
  }

  /** Opens the course in Adventure Mode (the 3D roadmap) straight from its card. */
  onOpenRoadmap(cohort: CourseCohortItem): void {
    this.onOpenRoadmapId(cohort.id);
  }

  /** Same, for the student card, which already emits the cohort id. */
  onOpenRoadmapId(cohortId: string): void {
    recordCourseAccess(cohortId);
    void this.router.navigate(['/roadmap/play', cohortId]);
  }

  /** Navigates to the cohort detail overview page. */
  onViewCohort(cohort: CourseCohortItem): void {
    recordCourseAccess(cohort.id);
    void this.router.navigate(['/courses', cohort.id]);
  }

  openCreateModal(): void {
    if (!this.mayCreateSubject()) {
      return;
    }
    this.requestError.set('');
    this.baseNameTakenError.set('');
    this.baseShortNameTakenError.set('');
    if (this.institutionId()) {
      this.isCreateModalOpen.set(true);
      return;
    }

    this.isLoadingInstitution.set(true);
    this.service
      .getInstitutionByName(DEFAULT_INSTITUTION_NAME, { quiet: true })
      .pipe(finalize(() => this.isLoadingInstitution.set(false)))
      .subscribe({
        next: institution => {
          this.institutionId.set(institution.id);
          this.isCreateModalOpen.set(true);
        },
        error: (error: unknown) => {
          this.notifyError(
            error,
            'courses.common.backendDown',
            'courses.list.errors.createSubjectForbidden',
          );
        },
      });
  }

  closeCreateModal(): void {
    if (!this.isSubmitting()) this.isCreateModalOpen.set(false);
  }

  createCourseBase(payload: CreateCourseBaseRequest): void {
    if (!this.mayCreateSubject()) {
      return;
    }
    this.isSubmitting.set(true);
    this.requestError.set('');
    this.baseNameTakenError.set('');
    this.baseShortNameTakenError.set('');
    this.service
      .createCourseBase(payload)
      .pipe(finalize(() => this.isSubmitting.set(false)))
      .subscribe({
        next: courseBase => {
          this.toast.success(
            this.i18n.t('courses.list.subjectCreatedTitle'),
            this.i18n.t('courses.list.subjectCreatedBody', { name: courseBase.name }),
          );
          this.isCreateModalOpen.set(false);
          // Opened from the cohort form: offer the new subject there, already picked.
          if (this.isCreateCohortModalOpen()) {
            this.availableCourseBases.update(bases => [...bases, courseBase]);
            this.newCourseBaseId.set(courseBase.id);
          }
        },
        error: (error: unknown) => {
          // The taken name is also told by the `type` slug of services that send no code yet.
          // A taken name belongs to its field, like in the cohort form; the rest above the form.
          const conflict = nameConflictOf(error);
          if (conflict === 'COURSE_BASE_NAME_TAKEN') {
            this.baseNameTakenError.set(this.i18n.t(errorCodeMessageKey(conflict)));
          } else if (conflict === 'COURSE_BASE_SHORT_NAME_TAKEN') {
            this.baseShortNameTakenError.set(this.i18n.t(errorCodeMessageKey(conflict)));
          } else {
            this.requestError.set(
              userErrorMessage(error, this.i18n, this.i18n.t('courses.list.errors.createSubject')),
            );
          }
        },
      });
  }

  /**
   * Opens the creation modal. With a course it opens ready to clone that one.
   * @param originCohort course to clone, when the person asked from its card
   */
  openCreateCohortModal(originCohort?: CourseCohortItem): void {
    if (!this.canCreateCohort()) {
      return;
    }
    this.selectedCohortToClone.set(originCohort ?? null);
    this.newCourseBaseId.set('');
    this.cohortRequestError.set('');
    this.cohortNameConflict.set(false);

    this.isLoadingCohortData.set(true);

    const institution$ = this.institutionId()
      ? of({ id: this.institutionId()!, name: DEFAULT_INSTITUTION_NAME })
      : this.service
          .getInstitutionByName(DEFAULT_INSTITUTION_NAME, { quiet: true })
          .pipe(tap(institution => this.institutionId.set(institution.id)));

    const bases$ = institution$.pipe(
      switchMap(institution =>
        this.service.getCourseBasesByInstitution(institution.id, { quiet: true }),
      ),
    );

    forkJoin({
      bases: bases$,
      professors: this.assignableProfessors(),
      cloneableCohorts: this.loadCloneableCohorts(),
    })
      .pipe(finalize(() => this.isLoadingCohortData.set(false)))
      .subscribe({
        next: ({ bases, professors, cloneableCohorts }) => {
          this.availableCourseBases.set(bases);
          this.availableProfessors.set(professors);
          this.cloneableCohorts.set(cloneableCohorts);
          this.isCreateCohortModalOpen.set(true);
        },
        error: (error: unknown) => {
          this.notifyError(error, 'courses.list.errors.loadCohortOptions');
        },
      });
  }

  /** Asks for the professor list again from the cohort form, which stays open. */
  reloadProfessors(): void {
    forkJoin({
      professors: this.assignableProfessors(),
      cloneableCohorts: this.loadCloneableCohorts(),
    }).subscribe(({ professors, cloneableCohorts }) => {
      this.availableProfessors.set(professors);
      this.cloneableCohorts.set(cloneableCohorts);
    });
  }

  private loadCloneableCohorts(): Observable<CourseCohortItem[]> {
    this.cloneOriginsLoadError.set('');
    return this.service.getAllMyCohorts({ quiet: true }).pipe(
      catchError(() => {
        this.cloneOriginsLoadError.set(this.i18n.t('courses.cohortForm.cloneOriginsLoadError'));
        return of<CourseCohortItem[]>([]);
      }),
    );
  }

  /**
   * Professors for the cohort form. A failure does not block the form: the list stays empty
   * and `professorsLoadError` says why, so it is not mistaken for "no professors".
   */
  private assignableProfessors(): Observable<ProfessorOption[]> {
    this.professorsLoadError.set('');
    return this.service.getAssignableProfessors().pipe(
      catchError(() => {
        this.professorsLoadError.set(this.i18n.t('courses.cohortForm.professorsLoadError'));
        return of<ProfessorOption[]>([]);
      }),
    );
  }

  closeCreateCohortModal(): void {
    if (!this.isSubmittingCohort()) {
      this.isCreateCohortModalOpen.set(false);
      this.selectedCohortToClone.set(null);
    }
  }

  /** The cohort form handed over a document to import: the form closes and the run takes over. */
  startImport(submission: CourseImportSubmission): void {
    this.isCreateCohortModalOpen.set(false);
    this.selectedCohortToClone.set(null);
    this.importSubmission.set(submission);
    this.importRunning.set(true);
  }

  /** The run stopped (completed, incomplete or interrupted): its cohort is listed from now on. */
  onImportFinished(_state: CourseImportRunState): void {
    this.importRunning.set(false);
    this.reloadCohorts();
  }

  /** The report was closed; a run closed early leaves its cohort listed and its import open. */
  onImportClosed(): void {
    this.importRunning.set(false);
    this.importSubmission.set(null);
    this.reloadCohorts();
  }

  /**
   * Leaving the list while an import runs asks first. The import stays incomplete and can be
   * resumed from its cohort, so the answer is the user's choice in the confirmation.
   */
  canLeave(): boolean | Promise<boolean> {
    if (!this.importRunning()) {
      return true;
    }
    this.resolveLeaveImport(false);
    return new Promise<boolean>(resolve => {
      this.leaveImportDecision = resolve;
      this.leaveImportConfirmOpen.set(true);
    });
  }

  confirmLeaveImport(): void {
    this.resolveLeaveImport(true);
  }

  cancelLeaveImport(): void {
    this.resolveLeaveImport(false);
  }

  private resolveLeaveImport(leave: boolean): void {
    const decide = this.leaveImportDecision;
    this.leaveImportDecision = null;
    decide?.(leave);
  }

  createCourseCohort(payload: CreateCourseCohortRequest): void {
    if (!this.canCreateCohort()) {
      return;
    }
    this.isSubmittingCohort.set(true);
    this.cohortRequestError.set('');
    this.cohortNameConflict.set(false);
    this.service
      .createCourseCohort(payload)
      .pipe(finalize(() => this.isSubmittingCohort.set(false)))
      .subscribe({
        next: cohort => this.openCreatedCohort(cohort),
        error: (error: unknown) => this.showCohortError(error, 'courses.list.errors.createCourse'),
      });
  }

  loadCloneOriginRoadmap(originCohortId: string): void {
    this.cloneOriginCohortId.set(originCohortId);
    this.cloneOriginRoadmap.set(null);
    this.cloneOriginRoadmapError.set('');
    if (!originCohortId) {
      this.cloneOriginRoadmapLoading.set(false);
      return;
    }
    this.cloneOriginRoadmapLoading.set(true);
    this.roadmap
      .getRoadmap(originCohortId)
      .pipe(finalize(() => this.cloneOriginRoadmapLoading.set(false)))
      .subscribe({
        next: roadmap => this.cloneOriginRoadmap.set(roadmap),
        error: () =>
          this.cloneOriginRoadmapError.set(this.i18n.t('courses.cohortForm.cloneContentError')),
      });
  }

  retryCloneOriginLoad(): void {
    this.reloadProfessors();
    this.cloneOriginContents.reload();
    this.cloneOriginQuestions.reload();
    const originId = this.cloneOriginCohortId();
    if (originId) this.loadCloneOriginRoadmap(originId);
  }

  cloneCourseCohort(event: {
    originCohortId: string;
    payload: CloneCourseCohortRequest;
    selection?: CloneCourseContentSelection;
  }): void {
    if (!this.canCreateCohort()) {
      return;
    }
    let questionCloneFailed = false;
    this.cloneQuestionsProgress.set(null);
    this.isSubmittingCohort.set(true);
    this.cohortRequestError.set('');
    this.cohortNameConflict.set(false);
    const payload = event.selection
      ? {
          ...event.payload,
          inheritSections: event.selection.sectionIds.length > 0,
          inheritMaterials: event.selection.materialIds.length > 0,
        }
      : event.payload;
    const originRoadmap$: Observable<Roadmap | null> = payload.inheritSections
      ? this.roadmap.getRoadmap(event.originCohortId)
      : of(null);
    originRoadmap$
      .pipe(
        switchMap(originRoadmap =>
          this.service.cloneCourseCohort(event.originCohortId, payload).pipe(
            switchMap(cloned => {
              const selection =
                event.selection && originRoadmap
                  ? {
                      ...event.selection,
                      sectionIds: [
                        ...selectedCourseSectionIds(
                          originRoadmap,
                          new Set(event.selection.sectionIds),
                        ),
                      ],
                    }
                  : event.selection;
              return this.removeUnselectedCloneElements(cloned, selection)
                .pipe(
                  switchMap(() => {
                    if (!originRoadmap || !payload.inheritSections) return of(cloned);
                    return prepareClonedRoadmap(
                      this.roadmap,
                      this.courseRoadmaps,
                      cloned.id,
                      originRoadmap.name,
                    ).pipe(
                      switchMap(destinationRoadmap =>
                        cloneCourseRoadmap(
                          this.roadmap,
                          {
                            originCohortId: event.originCohortId,
                            destinationCohortId: cloned.id,
                            sectionIds: clonedRoadmapSectionIds(
                              cloned.sectionIdMap,
                              destinationRoadmap,
                            ),
                            materialIds: new Map(Object.entries(cloned.materialIdMap)),
                            ...(selection
                              ? {
                                  selectedSectionIds: new Set(selection.sectionIds),
                                  selectedMaterialIds: new Set(selection.materialIds),
                                  selectedActivityIds: new Set(selection.activityIds),
                                }
                              : {}),
                          },
                          originRoadmap,
                        ).pipe(map(() => cloned)),
                      ),
                    );
                  }),
                )
                .pipe(
                  catchError((error: unknown) => {
                    this.toast.error(
                      userErrorMessage(
                        error,
                        this.i18n,
                        this.i18n.t('courses.list.errors.cloneCourse'),
                      ),
                    );
                    return of(cloned);
                  }),
                  switchMap(cloned => {
                    const questionIds = event.selection?.questionIds ?? [];
                    if (questionIds.length === 0) return of(cloned);
                    this.cloneQuestionsProgress.set({ completed: 0, total: questionIds.length });
                    return this.questionBank.fetchAll({ cohortId: event.originCohortId }).pipe(
                      switchMap(questions =>
                        cloneSelectedCourseQuestions(
                          this.questionBank,
                          this.questionCategories,
                          event.originCohortId,
                          questions,
                          new Set(questionIds),
                          cloned.id,
                          progress => this.cloneQuestionsProgress.set(progress),
                        ),
                      ),
                      map(copied => {
                        if (copied !== new Set(questionIds).size) {
                          questionCloneFailed = true;
                        }
                        return cloned;
                      }),
                      catchError(() => {
                        questionCloneFailed = true;
                        return of(cloned);
                      }),
                    );
                  }),
                );
            }),
          ),
        ),
      )
      .pipe(finalize(() => this.isSubmittingCohort.set(false)))
      .subscribe({
        // Open the course after its roadmap nodes are ready for the initial page load.
        next: cohort => this.openCreatedCohort(cohort, questionCloneFailed),
        error: (error: unknown) => this.showCohortError(error, 'courses.list.errors.cloneCourse'),
      });
  }

  private removeUnselectedCloneElements(
    cloned: {
      id: string;
      sectionIdMap: Readonly<Record<string, string>>;
      materialIdMap: Readonly<Record<string, string>>;
    },
    selection: CloneCourseContentSelection | undefined,
  ): Observable<void> {
    if (!selection) return of(undefined);
    const selectedSections = new Set(selection.sectionIds);
    const selectedMaterials = new Set(selection.materialIds);
    const removals: Observable<void>[] = [
      ...Object.entries(cloned.materialIdMap)
        .filter(([sourceId]) => !selectedMaterials.has(sourceId))
        .map(([, destinationId]) =>
          this.courseContentService.deleteContent(destinationId, { quiet: true }),
        ),
      ...Object.entries(cloned.sectionIdMap)
        .filter(([sourceId]) => !selectedSections.has(sourceId))
        .map(([, destinationId]) => this.sectionsService.deleteSection(destinationId)),
    ];
    return removals.length > 0 ? forkJoin(removals).pipe(map(() => undefined)) : of(undefined);
  }

  /**
   * A new course is a draft, so the "Active" list would not show it: the toast confirms it and the
   * course opens right away, where the teacher goes next anyway.
   */
  private openCreatedCohort(cohort: CourseCohortResponse, questionCloneFailed = false): void {
    this.isCreateCohortModalOpen.set(false);
    this.selectedCohortToClone.set(null);
    this.reloadCohorts();
    if (questionCloneFailed) {
      this.toast.warning(this.i18n.t('courses.cohortForm.cloneQuestionsFailed'));
    } else {
      this.toast.success(
        this.i18n.t('courses.list.courseCreatedTitle'),
        this.i18n.t('courses.list.courseCreatedBody', { status: this.statusLabel(cohort.status) }),
      );
    }
    void this.router.navigate(['/courses', cohort.id]);
  }

  /** A taken name is shown on the modal's name field; any other failure in its callout. */
  private showCohortError(error: unknown, fallbackKey: string): void {
    if (nameConflictOf(error) === 'COURSE_COHORT_NAME_TAKEN') {
      this.cohortNameConflict.set(true);
      return;
    }
    this.cohortRequestError.set(userErrorMessage(error, this.i18n, this.i18n.t(fallbackKey)));
  }
}
