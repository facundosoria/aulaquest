import {
  CdkDrag,
  CdkDragDrop,
  CdkDragPlaceholder,
  CdkDropList,
  moveItemInArray,
} from '@angular/cdk/drag-drop';
import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  Injector,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';

import { Observable, catchError, finalize, forkJoin, map, of } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericEmptyState,
  GenericIcon,
  GenericMenuItem,
  GenericSelect,
  GenericSwitch,
  type GenericSelectOption,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { LoggerService } from '../../../../core/logger/logger.service';
import { ToastService } from '../../../../core/services/toast.service';
import { pollEvery } from '../../../../core/utils/poll-every';
import { withFragment } from '../../../../core/utils/with-fragment';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortGroupsService } from '../../data-access/cohort-groups.service';
import { CourseContentService } from '../../data-access/course-content.service';
import type { CourseContent } from '../../data-access/course-content.models';
import { countReadyResourcesBySection } from '../../data-access/section-resource-counts';
import {
  actionErrorMessage,
  courseCodeMessage,
  errorStatus,
  userErrorMessage,
} from '../../data-access/http-error.utils';
import {
  RestrictionCondition,
  SectionRestrictionConfiguration,
} from '../../data-access/course-section.models';
import {
  DEFAULT_SECTION_SETTINGS_RESPONSE,
  SECTIONS_PAGE_SIZE,
  SectionBlockedBy,
  SectionPageResponse,
  SectionResponse,
  UpdateSectionRequest,
} from '../../data-access/section.models';
import { SectionRestrictionsService } from '../../data-access/section-restrictions.service';
import { SectionsService } from '../../data-access/sections.service';
import { COURSES_POLL_SLOW_MS } from '../../data-access/courses-poll';
import { SectionDeleteConfirmModalComponent } from '../../ui/section-delete-confirm-modal/section-delete-confirm-modal.component';
import {
  SectionFormModalComponent,
  SectionFormValue,
} from '../../ui/section-form-modal/section-form-modal.component';
import {
  roadmapsVisibleToGroup,
  type CourseRoadmap,
} from '../../../roadmap/data-access/course-roadmaps/course-roadmaps.models';
import { CourseRoadmapsService } from '../../../roadmap/data-access/course-roadmaps/course-roadmaps.service';
import { rankingRoadmapSelection } from '../../../roadmap/data-access/course-roadmaps/roadmap-selection';
import { RoadmapCourseStatusComponent } from '../../../roadmap/embeds';
import { StudentTourState } from '../../../student-tour/student-tour.state';
import { TourPracticeUnitComponent } from '../../../student-tour/ui/tour-practice-unit/tour-practice-unit.component';
import { ChallengePoolStore } from '../../../roadmap/data-access/challenge-pool/challenge-pool.store';
import { RoadmapStore } from '../../../roadmap/data-access/roadmap/roadmap.store';
import { SectionLoadTracker } from './section-load-tracker';
import {
  isEditableActivity,
  withSubsections,
  type MaterialChoices,
  type Section as RoadmapSection,
} from '../../../roadmap/data-access/roadmap/roadmap.models';
import { RecoveryStore } from '../../../roadmap/data-access/recovery/recovery.store';
import {
  CreateTypeChooserComponent,
  type CreateChoice,
} from '../../../roadmap/ui/create-type-chooser/create-type-chooser.component';
import {
  ResourceWizardHandoffService,
  type ResourceWizardHandoff,
} from '../../../roadmap/ui/resource-wizard/resource-wizard-handoff.service';
import {
  wizardContentDescriptorOf,
  wizardNodeIconOf,
  wizardPanelRowOf,
} from '../../../roadmap/ui/resource-wizard/resource-wizard.edit';
import type { WizardPanelRow } from '../../../roadmap/ui/resource-wizard/resource-wizard.state';
import { RegionalFormatService } from '../../../../core/format';
import { COURSES_HELP_TOPICS } from '../../help-topics';
import { CourseTabHeaderComponent } from '../../../../shared/ui/course-tab-header/course-tab-header.component';
import { prerequisitesOf, sectionLockState } from '../../../roadmap/domain/unlock-rules';
import { GeneralSectionCardComponent } from './general-section-card.component';
import { CourseImportApi } from '../../data-access/course-import/course-import.api';
import type { CourseImportResponse } from '../../data-access/course-import/course-import.api.models';
import { COURSE_JSON_IMPORT_ENABLED } from '../../data-access/course-import/course-import.flag';
import {
  buildExpectedSteps,
  documentCounts,
  documentOfPayload,
} from '../../data-access/course-import/course-import.mapper';
import {
  COURSE_IMPORT_RECOVERY_REVIEW_PARAM,
  CourseImportRunComponent,
} from '../../ui/course-import-run/course-import-run.component';

/** Translated message per status; the backend text is never shown, it can carry technical ids. */
function requestErrorMessage(error: unknown, fallback: string, i18n: I18nPort): string {
  const specific = courseCodeMessage(error, i18n);
  if (specific) return specific;
  const status = errorStatus(error);
  if (status === 403) return i18n.t('courses.sectionErrors.forbidden');
  if (status === 404) return i18n.t('courses.sectionErrors.notFound');
  if (status === 409) return i18n.t('courses.sectionErrors.conflict');
  if (status === 428) return i18n.t('courses.sectionErrors.missingVersion');
  return userErrorMessage(error, i18n, i18n.t(fallback));
}

function errorCode(error: unknown): string | undefined {
  return typeof error === 'object' &&
    error !== null &&
    'code' in error &&
    typeof error.code === 'string'
    ? error.code
    : undefined;
}

/**
 * How long the student view keeps its progress before re-reading it when the tab comes back.
 * Long enough to skip a burst of visibility changes, short enough that a professor's edit lands
 * without the student reloading the page.
 */
const STUDENT_REVALIDATION_MS = 45_000;

/** Professor & Student overview with rich course details, gamification HUD, tutors, and section contents. */
@Component({
  selector: 'app-cohort-general-page',
  standalone: true,
  imports: [
    TourPracticeUnitComponent,
    CdkDropList,
    CdkDrag,
    CdkDragPlaceholder,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericEmptyState,
    GenericIcon,
    GenericSelect,
    GenericSpinner,
    GenericSwitch,
    CourseImportRunComponent,
    CourseTabHeaderComponent,
    SectionDeleteConfirmModalComponent,
    SectionFormModalComponent,
    GeneralSectionCardComponent,
    RoadmapCourseStatusComponent,
    CreateTypeChooserComponent,
    HelpHintComponent,
    TPipe,
  ],
  providers: [SectionLoadTracker],
  host: { '(keydown)': 'onSectionKeydown($event)' },
  template: `
    <div class="course-columns" [class.student-view]="isStudent()">
      <!-- The roadmap selector lives in this header: a roadmap with no units yet must not hide it,
           or the student has no way back to the other roadmaps. -->
      @if (cardSections().length > 0 || canWrite() || hasMultipleRoadmaps()) {
        @if (isStudent()) {
          <div class="student-content-toolbar">
            @if (hasMultipleRoadmaps()) {
              <generic-select
                class="roadmap-select"
                [label]="'courseEditor.roadmapSelect.label' | t"
                [ariaLabel]="'courseEditor.roadmapSelect.label' | t"
                [options]="roadmapOptions()"
                [value]="selectedRoadmapId()"
                (valueChange)="onRoadmapChange($event)"
              />
            }
            <div class="content-toolbar-actions">
              <generic-button
                variant="quiet"
                size="sm"
                [disabled]="sections().length === 0"
                (click)="toggleAllSectionsExpanded()"
              >
                {{
                  (allExpanded() ? 'courses.general.collapseAll' : 'courses.general.expandAll') | t
                }}
              </generic-button>
            </div>
          </div>
        } @else {
          <app-course-tab-header
            [heading]="'courses.general.contentTitle' | t"
            [description]="contentSummary()"
          >
            <span titleExtra class="title-extra">
              @if (hasMultipleRoadmaps()) {
                <generic-select
                  class="roadmap-select"
                  [ariaLabel]="'courseEditor.roadmapSelect.label' | t"
                  [options]="roadmapOptions()"
                  [value]="selectedRoadmapId()"
                  (valueChange)="onRoadmapChange($event)"
                />
              }
              <app-help-hint [topic]="help.sectionVisibility" />
            </span>
            <div actions class="content-toolbar-actions">
              @if (canWrite()) {
                <generic-button variant="primary" size="sm" (click)="openCreateSection()">
                  {{ 'courses.general.newSection' | t }}
                </generic-button>
                <generic-button variant="gold" size="sm" (click)="openRoadmapEditor()">
                  {{ 'courses.general.roadmap' | t }}
                </generic-button>
              }
              <generic-button
                variant="ghost"
                size="sm"
                [disabled]="sections().length === 0"
                (click)="toggleAllSectionsExpanded()"
              >
                <generic-icon [name]="allExpanded() ? 'arrow-up' : 'arrow-down'" [size]="14" />
                {{
                  (allExpanded() ? 'courses.general.collapseAll' : 'courses.general.expandAll') | t
                }}
              </generic-button>
            </div>
            @if (canWrite() && commissionOptions().length > 1) {
              <div class="content-toolbar-filters">
                <generic-select
                  class="commission-select"
                  [ariaLabel]="'courseEditor.commissionSelect.label' | t"
                  [options]="commissionOptions()"
                  [value]="selectedGroupId() ?? ''"
                  (valueChange)="onGroupChange($event)"
                />
              </div>
            }
          </app-course-tab-header>
        }
      }
      <section class="general-page-container" [attr.aria-label]="'courses.general.aria' | t">
        <!-- An import of this course that stopped halfway: any teacher who can edit it may resume it. -->
        @if (incompleteImport(); as openImport) {
          @if (openImport.createdByAgent) {
            <!-- An import the teacher's AI assistant prepared: the teacher reviews it and publishes its challenges. -->
            <generic-callout
              class="course-import-banner course-import-agent"
              tone="warning"
              [title]="'courses.import.agent.title' | t"
            >
              <p>{{ 'courses.import.agent.body' | t }}</p>
              <p class="course-import-agent-summary">{{ agentSummary() }}</p>
              <generic-switch
                [label]="'courses.import.ui.content.publishSwitch' | t"
                [(checked)]="agentPublish"
              />
              <p class="import-sub">{{ 'courses.import.ui.content.publishHint' | t }}</p>
              <generic-button
                action
                variant="primary"
                size="sm"
                (click)="resumeAgentImport(openImport.importId)"
              >
                {{
                  (agentPublish()
                    ? 'courses.import.agent.complete'
                    : 'courses.import.agent.completeNoPublish'
                  ) | t
                }}
              </generic-button>
            </generic-callout>
          } @else {
            <generic-callout
              class="course-import-banner"
              tone="warning"
              [title]="importBannerTitle()"
            >
              <p>{{ 'courses.import.banner.body' | t }}</p>
              <generic-button
                action
                variant="primary"
                size="sm"
                (click)="resumeImport(openImport.importId)"
              >
                {{ 'courses.import.banner.retry' | t }}
              </generic-button>
            </generic-callout>
          }
        }
        @if (resumeImportId(); as importId) {
          <app-course-import-run
            [resumeImportId]="importId"
            [resumePublish]="resumePublish()"
            (finished)="onResumedImportFinished()"
            (closed)="closeResumedImport()"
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

        <!-- Roadmap of the cohort: each section edits its nodes; this syncs the units once.
             Quiet: this page renders the missing roadmap and the failure itself (sheet row 42). -->
        @if (canWrite() && cohortId(); as id) {
          <app-roadmap-course-status [courseCohortId]="id" [roadmapId]="roadmapId()" />
        }

        <p class="sr-only" role="status" aria-live="polite">{{ sectionStatus() }}</p>

        @if (firstLoadWaiting() || (isStudent() && isContentLoading())) {
          <!-- One loader for the whole wait: the cards load hidden below, so they show complete. -->
          <div class="loading-state">
            <generic-spinner [label]="'courses.general.loading' | t" />
          </div>
        }
        <!-- The practice unit of the student tour: drawn only while it runs, saved nowhere. -->
        @if (isStudent() && tourState.practiceUnit() && cohortId(); as courseId) {
          <app-tour-practice-unit [courseId]="courseId" />
        }
        @if (hasNoVisibleRoadmaps()) {
          <generic-empty-state
            [title]="'courseEditor.noRoadmapTitle' | t"
            [description]="'courseEditor.noRoadmapDescription' | t"
          />
        } @else if (isContentLoading()) {
          @if (!isStudent()) {
            <div class="loading-state">
              <generic-spinner [label]="'courses.general.loading' | t" />
            </div>
          }
        } @else if (contentError()) {
          <div class="workspace-message">
            <generic-callout tone="danger" [title]="'courses.general.loadErrorTitle' | t">
              <p>{{ 'courses.general.loadErrorBody' | t }}</p>
              <generic-button variant="ghost" size="sm" (click)="reloadContent()">
                {{ 'courses.common.retry' | t }}
              </generic-button>
            </generic-callout>
          </div>
        } @else if (cardSections().length === 0) {
          <generic-empty-state
            [title]="'courses.general.emptyTitle' | t"
            [description]="'courses.general.emptyDescription' | t"
          >
            @if (canWrite()) {
              <generic-button action variant="primary" size="sm" (click)="openCreateSection()">
                {{ 'courses.general.newSection' | t }}
              </generic-button>
            }
          </generic-empty-state>
        } @else {
          <div
            class="section-list"
            [class.waiting]="firstLoadWaiting()"
            cdkDropList
            [cdkDropListDisabled]="!canWrite() || isReordering()"
            (cdkDropListDropped)="onSectionDrop($event)"
          >
            @for (section of cardSections(); track section.id; let position = $index) {
              <div
                class="section-item"
                [attr.data-section-id]="section.id"
                cdkDrag
                cdkDragLockAxis="y"
                [cdkDragDisabled]="!canWrite() || isReordering()"
                (cdkDragStarted)="onSectionDragStarted()"
                (cdkDragEnded)="onSectionDragEnded()"
              >
                <div *cdkDragPlaceholder class="section-drag-placeholder"></div>
                <app-general-section-card
                  [attr.id]="'section-' + section.id"
                  [section]="section"
                  [position]="position"
                  [roadmapOnly]="isNonPrimaryRoadmap()"
                  [subsections]="subsectionsFor(section.id)"
                  [subsectionsByParent]="subsectionsFor"
                  [canWrite]="canWrite()"
                  [studentView]="isStudent()"
                  [completingSectionId]="completingSectionId()"
                  [blockedBy]="blockedByById()"
                  [completionEligibleSectionIds]="completionEligibleSectionIds()"
                  [restrictions]="restrictionSummariesById()"
                  [mutatingId]="mutatingSectionId()"
                  [isDragging]="isDraggingSection()"
                  [resourceCounts]="resourceCounts()"
                  [contentsBySection]="contentsBySection()"
                  [bulkExpanded]="bulkExpanded()"
                  [notCurrentForStudent]="isStudent() && section.id !== currentSectionId()"
                  (action)="handleSectionAction($event.section, $event.item)"
                  (completionRequested)="toggleSectionCompletion($event)"
                  (contentsChanged)="reloadSectionContents()"
                />
              </div>
            }
          </div>
        }
      </section>
    </div>

    @if (editingSection(); as section) {
      <app-section-form-modal
        mode="edit"
        [section]="section"
        [submitting]="isEditingSection()"
        [requestError]="sectionEditError()"
        (submitted)="updateSection($event)"
        (cancelled)="closeEditSection()"
      />
    }
    @if (deleteSectionTarget(); as section) {
      <app-section-delete-confirm-modal
        [section]="section"
        [submitting]="isDeletingSection()"
        [error]="sectionDeleteError()"
        (confirmed)="confirmSectionDelete()"
        (cancelled)="cancelSectionDelete()"
      />
    }
    @if (assistantOpen()) {
      <app-create-type-chooser
        [sections]="roadmapStore.sections()"
        (cancelled)="closeAssistant()"
        (chosen)="onAssistantChosen($event)"
      />
    }
  `,
  styles: `
    .course-columns {
      display: flex;
      flex-direction: column;
      gap: var(--page-gap);
    }

    .student-view {
      gap: var(--space-3);
    }

    .student-view .section-list {
      gap: var(--space-3);
    }

    .student-content-toolbar {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-3);
    }

    .general-page-container {
      display: flex;
      flex-direction: column;
      gap: var(--page-gap);
      width: 100%;
    }
    .roadmap-select {
      min-width: 14rem;
    }
    .title-extra {
      display: inline-flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2);
      min-width: 0;
    }
    .content-toolbar-filters {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2);
    }
    .content-toolbar-actions {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: flex-end;
      gap: var(--space-2);
      margin-inline-start: auto;
    }
    .workspace-message {
      padding: 0.5rem 0;
    }
    .workspace-message p {
      margin: 0;
    }
    app-general-section-card {
      scroll-margin-top: var(--shell-header-height);
      display: block;
      min-width: 0;
      max-width: 100%;
    }

    /* One flat sheet, as in Moodle: each section brings its divider instead of a card. */
    .section-list {
      display: flex;
      flex-direction: column;
      min-width: 0;
      max-width: 100%;
    }
    /* The cards load out of sight while the first loading screen is up. */
    .section-list.waiting {
      display: none;
    }
    .section-item {
      border-radius: 9px;
      width: 100%;
      min-width: 0;
      max-width: 100%;
    }
    .section-drag-placeholder {
      opacity: 0.25;
      border: 2px dashed var(--tpi-primary);
      border-radius: 9px;
      background: color-mix(in srgb, var(--tpi-primary) 5%, transparent);
      box-shadow: none;
      transition: transform 250ms cubic-bezier(0.2, 0, 0, 1);
    }
    .cdk-drag-preview {
      box-sizing: border-box;
      border-radius: 9px;
      box-shadow:
        0 16px 32px -4px rgba(0, 0, 0, 0.45),
        0 6px 16px -2px rgba(0, 0, 0, 0.3) !important;
      border: 1px solid var(--tpi-primary);
      background: var(--tpi-surface);
      opacity: 0.98;
      cursor: grabbing !important;
    }
    .cdk-drag-placeholder {
      box-shadow: none;
    }
    .cdk-drag-animating {
      transition: transform 250ms cubic-bezier(0.2, 0, 0, 1);
    }
    .section-list.cdk-drop-list-dragging .section-item:not(.cdk-drag-placeholder) {
      transition: transform 250ms cubic-bezier(0.2, 0, 0, 1);
    }
    .loading-state {
      display: grid;
      place-items: center;
      padding: 3rem;
    }
    .assistant-fab-container {
      position: fixed;
      bottom: 2rem;
      right: 2rem;
      z-index: 100;
    }
    .assistant-fab {
      box-shadow: 0 4px 16px color-mix(in srgb, var(--tpi-text) 25%, transparent);
      border-radius: 9999px;
    }
    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      padding: 0;
      margin: -1px;
      overflow: hidden;
      clip: rect(0, 0, 0, 0);
      white-space: nowrap;
      border: 0;
    }
    @media (max-width: 640px) {
      .assistant-fab-container {
        bottom: 1rem;
        right: 1rem;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortGeneralPageComponent implements LeaveConfirmable {
  private readonly injector = inject(Injector);
  protected readonly tourState = inject(StudentTourState);
  private readonly destroyRef = inject(DestroyRef);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly logger = inject(LoggerService);
  private readonly facade = inject(CohortContextFacade);
  private readonly cohortGroupsService = inject(CohortGroupsService);
  private readonly restrictionsService = inject(SectionRestrictionsService);
  private readonly sectionsService = inject(SectionsService);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly toast = inject(ToastService);
  private readonly permissions = inject(PermissionsService);
  private readonly courseRoadmaps = inject(CourseRoadmapsService);
  protected readonly roadmapStore = inject(RoadmapStore);
  private readonly recoveryStore = inject(RecoveryStore);
  private readonly sectionLoads = inject(SectionLoadTracker);
  private readonly wizardHandoff = inject(ResourceWizardHandoffService);
  /** Una importación terminó: se ofrece la revisión secuencial de las recuperaciones pendientes. */
  private readonly recoveryQueuePending = signal(false);

  /** Last time the student view revalidated its copy; throttles the visibility handler. */
  private lastRevalidationAt = 0;

  /** Non-primary roadmap opened in the cohort (`?roadmap=<id>`); `null` is the primary one. */
  readonly roadmapId = toSignal(
    this.route.queryParamMap.pipe(map(params => params.get('roadmap'))),
    { initialValue: this.route.snapshot.queryParamMap.get('roadmap') },
  );
  private readonly routeGroupId = toSignal(
    this.route.queryParamMap.pipe(map(params => params.get('group'))),
    { initialValue: this.route.snapshot.queryParamMap.get('group') },
  );
  /** With a single group there is no "all groups" choice: that group is the selection. */
  readonly selectedGroupId = computed(() => this.routeGroupId() ?? this.onlyGroupId());
  private readonly onlyGroupId = computed(() => {
    const groups = this.groupsResource.error() ? [] : (this.groupsResource.value() ?? []);
    return groups.length === 1 ? groups[0].id : null;
  });

  private readonly roadmapCourseIdSignal = computed(() =>
    this.facade.canWrite() || this.isStudent() ? (this.cohortId() ?? '') : '',
  );
  readonly roadmapsResource = this.courseRoadmaps.listResource(this.roadmapCourseIdSignal, {
    quiet: true,
  });

  readonly roadmaps = computed<CourseRoadmap[]>(() => {
    if ((!this.facade.canWrite() && !this.isStudent()) || this.roadmapsResource.error()) return [];
    return this.roadmapsResource.value() ?? [];
  });

  readonly visibleRoadmaps = computed(() =>
    this.isStudent()
      ? this.roadmaps()
      : roadmapsVisibleToGroup(this.roadmaps(), this.selectedGroupId()),
  );

  /** Only viewers who request the list can derive an empty state from its response. */
  private readonly dependsOnRoadmapList = computed(
    () => !!this.roadmapCourseIdSignal() && (this.isStudent() || !!this.selectedGroupId()),
  );

  /** Only the list can say there is no roadmap: its empty answer, or a404 that says so by
   * definition ("this course has no roadmap"); any other failure stays an error. */
  private readonly roadmapListMissing = computed(() => {
    const error = this.roadmapsResource.error();
    return error != null && errorStatus(error) === 404;
  });

  readonly hasNoVisibleRoadmaps = computed(
    () =>
      this.dependsOnRoadmapList() &&
      !this.roadmapsResource.isLoading() &&
      (!this.roadmapsResource.error() || this.roadmapListMissing()) &&
      this.visibleRoadmaps().length === 0,
  );

  readonly hasMultipleRoadmaps = computed(
    () => (this.facade.canWrite() || this.isStudent()) && this.visibleRoadmaps().length > 1,
  );

  readonly primaryRoadmap = computed(() => this.roadmaps().find(r => r.isPrimary));

  readonly selectedRoadmapId = computed(() => {
    const visible = this.visibleRoadmaps();
    if (this.isStudent()) return rankingRoadmapSelection(visible, true, this.roadmapId() ?? '');
    return (
      visible.find(r => r.roadmapId === this.roadmapId())?.roadmapId ??
      visible.find(r => r.isPrimary)?.roadmapId ??
      visible[0]?.roadmapId ??
      ''
    );
  });

  readonly roadmapOptions = computed<GenericSelectOption[]>(() => {
    const primaryLabel = this.i18n.t('courseEditor.roadmapSelect.primary');
    return this.visibleRoadmaps().map(r => ({
      value: r.roadmapId,
      label: r.isPrimary ? `${r.name} (${primaryLabel})` : r.name,
    }));
  });

  readonly commissionOptions = computed<GenericSelectOption[]>(() => {
    const groups = (this.groupsResource.error() ? [] : (this.groupsResource.value() ?? [])).map(
      group => ({ value: group.id, label: group.name }),
    );
    return groups.length === 1
      ? groups
      : [{ value: '', label: this.i18n.t('courseEditor.commissionSelect.all') }, ...groups];
  });

  readonly isNonPrimaryRoadmap = computed(() => {
    if (!this.facade.canWrite() && !this.isStudent()) return false;
    const rid = this.selectedRoadmapId();
    if (!rid) return false;
    const primary = this.primaryRoadmap();
    if (primary?.roadmapId === rid) return false;
    return true;
  });

  onRoadmapChange(roadmapId: string): void {
    const isPrimary =
      this.visibleRoadmaps().find(r => r.roadmapId === roadmapId)?.isPrimary ?? false;
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { roadmap: isPrimary ? null : roadmapId },
      queryParamsHandling: 'merge',
    });
  }

  onGroupChange(groupId: string): void {
    const visible = roadmapsVisibleToGroup(this.roadmaps(), groupId || null);
    const selected = visible.find(roadmap => roadmap.roadmapId === this.roadmapId());
    const fallback = selected ?? visible.find(roadmap => roadmap.isPrimary) ?? visible[0];
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: {
        group: groupId || null,
        roadmap: fallback?.isPrimary ? null : (fallback?.roadmapId ?? null),
      },
      queryParamsHandling: 'merge',
    });
  }

  /** Files and links of a unit, read from Courses: a reading node links to one of them. */
  readonly materialsOf = (sectionId: string): MaterialChoices =>
    this.roadmapStore.materialChoicesOf(sectionId);
  protected readonly challengePoolStore = inject(ChallengePoolStore);
  /** Effective PAR-01/PAR-13/PAR-20 of the cohort, for the node editor. */
  /**
   * The pool is only read when the assistant that offers challenges opens. Mounting the page (or
   * landing here as an admin without a course) must not ask the Motor for its catalogues.
   */
  private readonly enableChallengePool = effect(() => {
    if (this.assistantOpen()) untracked(() => this.challengePoolStore.enable());
  });
  /** Node assistant, opened from the sections workspace (outside the units). */
  readonly assistantOpen = signal(false);
  /** Whether this user may author challenges on the Motor. */
  readonly canAuthorChallenges = computed(() => this.permissions.can('authorChallenges'));
  /** A node is being created from the assistant: a second click must not create it again. */
  readonly cohort = this.facade.cohort;
  /** Whether the session may edit this course; never a student (see `hasCohortWriteRole`). */
  readonly canWrite = this.facade.canWrite;
  readonly isStudent = this.facade.isStudent;
  /** The first section a student can open and has not finished. */
  protected readonly currentSectionId = computed(
    () =>
      this.cardSections().find(section => !section.isCompleted && section.accessState !== 'LOCKED')
        ?.id,
  );
  /** A student lands on their current section once per visit, as in a long course page. */
  private landedOnCurrentSection = false;
  /** Help of the course content: the teaching staff sees visibility, a student sees locks. */
  protected readonly help = COURSES_HELP_TOPICS;
  readonly isArchived = this.facade.isArchived;

  /** Identifier of the active cohort, derived from the shared cohort context. */
  readonly cohortId = computed(() => this.cohort()?.id);

  /** Restriction summaries are visible only to the teaching staff. */
  readonly canViewRestrictions = computed(
    () => !this.isNonPrimaryRoadmap() && this.canListGroups(),
  );

  /** Group choices are needed to navigate commissions, even on a non-primary roadmap. */
  readonly canListGroups = computed(() => {
    const role = this.facade.membership()?.role ?? this.cohort()?.professorRole;
    return role === 'GESTOR' || role === 'PROFESSOR' || role === 'PROFESSOR_READ_ONLY';
  });

  private readonly sectionPageSize = SECTIONS_PAGE_SIZE;
  readonly sectionsResource = this.sectionsService.listCohortSections(
    () => this.cohortId(),
    () => 0,
    () => this.sectionPageSize,
  );
  /** Keeps the visible tree mounted while a silent list refresh is in flight. */
  private readonly lastLoadedSections = signal<SectionResponse[]>([]);
  /** Optimistic root order while a section move is being persisted. */
  private readonly optimisticSectionIds = signal<readonly string[] | null>(null);
  /**
   * Equal when the sections did not change: a background read that answers the same list must not
   * read the restrictions and contents of every section again.
   */
  readonly allSections = computed<SectionResponse[]>(
    () => {
      if (this.sectionsResource.error()) return [];
      return this.sectionsResource.value()?.content ?? this.lastLoadedSections();
    },
    { equal: (left, right) => JSON.stringify(left) === JSON.stringify(right) },
  );
  readonly blockedByById = computed<Record<string, readonly SectionBlockedBy[]>>(() =>
    Object.fromEntries(this.allSections().map(section => [section.id, section.blockedBy ?? []])),
  );
  readonly completionEligibleSectionIds = computed<ReadonlySet<string>>(
    () =>
      new Set(
        this.allSections()
          .filter(section => section.isCompletionPrerequisite === true)
          .map(section => section.id),
      ),
  );
  readonly sections = computed<SectionResponse[]>(() => {
    const roots = this.allSections().filter(section => !section.parentSectionId);
    const optimisticIds = this.optimisticSectionIds();
    if (!optimisticIds) return roots.sort((left, right) => left.orderIndex - right.orderIndex);

    const byId = new Map(roots.map(section => [section.id, section]));
    const optimisticRoots = optimisticIds
      .map(id => byId.get(id))
      .filter((section): section is SectionResponse => section !== undefined);
    const includedIds = new Set(optimisticRoots.map(section => section.id));
    return [...optimisticRoots, ...roots.filter(section => !includedIds.has(section.id))];
  });

  /** OWN roadmap units and subsections in the same card shape used for Courses sections. */
  readonly roadmapSectionResponses = computed<SectionResponse[]>(() => {
    const cohortId = this.cohortId() ?? '';
    const responses: SectionResponse[] = [];
    const visit = (section: RoadmapSection, orderIndex: number): void => {
      const roadmap = this.roadmapStore.roadmap();
      const progress = this.roadmapStore.progress();
      responses.push({
        id: section.id,
        courseCohortId: cohortId,
        title: section.name,
        description: '',
        orderIndex,
        ...(section.parentSectionId ? { parentSectionId: section.parentSectionId } : {}),
        ...(section.courseSectionId ? { linkedCourseSectionId: section.courseSectionId } : {}),
        isVisible: section.visible !== false,
        isActive: true,
        activeActivityCount: section.activities.length,
        accessState:
          roadmap && progress
            ? sectionLockState(section, roadmap, progress).locked
              ? 'LOCKED'
              : 'AVAILABLE'
            : 'LOCKED',
        settings: DEFAULT_SECTION_SETTINGS_RESPONSE,
        createdAt: '',
        updatedAt: '',
      });
      for (const [index, subsection] of (section.subsections ?? []).entries()) {
        visit(subsection, index);
      }
    };
    this.roadmapStore.sections().forEach(visit);
    return responses;
  });

  /**
   * Root sections rendered on the card list: when a non-primary roadmap is open, its units are
   * mapped to the SectionResponse shape so the cards, statistics and node editor render identically.
   */
  readonly cardSections = computed<SectionResponse[]>(() => {
    if (this.isNonPrimaryRoadmap()) {
      return this.roadmapSectionResponses().filter(section => !section.parentSectionId);
    }
    return this.sections();
  });

  readonly isContentLoading = computed(() => {
    if (this.isNonPrimaryRoadmap()) {
      return (
        this.roadmapStore.roadmapStatus() === 'loading' && this.roadmapStore.sections().length === 0
      );
    }
    return this.sectionsResource.isLoading() && this.allSections().length === 0;
  });

  /**
   * Everyone waits for the roadmap and the files of the cards (the student, for the progress too)
   * before seeing them: drawn as each one arrived, the units showed the bare files first and only
   * then the nodes, and every arrival pushed the page down (the layout shift Lighthouse reported).
   */
  readonly firstLoadWaiting = computed(() => {
    // The cards open the roadmap store: with none, nothing would ever end the wait.
    if (!this.cardSections().length) return false;
    // Only the first opening: a unit expanded later loads inside its own card, so hiding the
    // whole list again would shrink the page and send the user back to the top.
    if (this.sectionLoads.settled()) return false;
    const store = this.roadmapStore;
    const status = store.roadmapStatus();
    if ((status === 'idle' || status === 'loading') && !store.sections().length) return true;
    if (this.isStudent() && !store.progress() && store.progressLoading()) return true;
    return this.sectionLoads.busy();
  });

  readonly contentError = computed(() => {
    if (
      this.dependsOnRoadmapList() &&
      this.roadmapsResource.error() &&
      !this.roadmapListMissing()
    ) {
      return true;
    }
    if (this.isNonPrimaryRoadmap()) {
      return this.roadmapStore.roadmapStatus() === 'error';
    }
    return !!this.sectionsResource.error();
  });
  private readonly contentService = inject(CourseContentService);

  /**
   * Whether the contents of every section can be read in one request: Courses answers that to the
   * teaching staff only. Undefined until the role of the user in the cohort is known, so a
   * teacher does not start one request per section before the single one.
   */
  private readonly readsAllSectionContentsAtOnce = computed<boolean | undefined>(() => {
    if (this.canListGroups()) return true;
    if (this.isStudent()) return false;
    return this.facade.membership() || this.cohort() ? false : undefined;
  });

  /** Contents of every section, read once: the cards and the summary count its resources. */
  private readonly sectionContents = this.contentService.listContentsBySection(
    () => this.cohortId(),
    () => this.allSections().map(section => section.id),
    { allSections: () => this.readsAllSectionContentsAtOnce() },
  );

  /**
   * Shares the overview's section reads with the expanded resource cards, so they do not repeat
   * them: `null` while loading. After a failure it is `undefined` and each card reads its own
   * files, with its own retry.
   */
  readonly contentsBySection = computed<
    ReadonlyMap<string, readonly CourseContent[]> | null | undefined
  >(() => {
    if (this.sectionContents.error()) return undefined;
    const contents = this.sectionContents.value();
    return contents ? new Map(Object.entries(contents)) : null;
  });

  /** A card deleted or published a material: read the shared contents (and counts) again. */
  reloadSectionContents(): void {
    this.sectionContents.reload();
  }

  /** Published resources per section id; null while they load or after a failure. */
  readonly resourceCounts = computed<ReadonlyMap<string, number> | null>(() => {
    if (this.sectionContents.error()) {
      return null;
    }
    const contents = this.sectionContents.value();
    return contents ? countReadyResourcesBySection(contents) : null;
  });

  /**
   * Compact "N units · M activities" summary shown under the content heading. The activities are
   * the published resources of the sections plus the other roadmap nodes of the units (challenges
   * and the like). A reading node points to one of those resources, so it is not counted twice;
   * while the resources load, the reading nodes stand in for them.
   */
  readonly contentSummary = computed<string>(() => {
    this.i18n.lang();
    const units = this.cardSections().length;
    // Only real activities: the start/end boundaries («Bienvenidos», «Felicitaciones») of each
    // section are not something the teacher added.
    const nodes = this.roadmapStore
      .sections()
      .flatMap(section => section.activities)
      .filter(isEditableActivity);
    const readings = this.isNonPrimaryRoadmap()
      ? 0
      : nodes.filter(node => node.type === 'theory').length;
    const counts = this.resourceCounts();
    const resources = counts
      ? [...counts.values()].reduce((total, count) => total + count, 0)
      : readings;
    const activities = resources + nodes.length - readings;
    if (units === 0 && activities === 0) return '';
    return this.i18n.t('courses.general.contentSummary', { units, activities });
  });

  private readonly subsectionsByParent = computed(() => {
    const grouped = new Map<string, SectionResponse[]>();
    const sections = this.isNonPrimaryRoadmap()
      ? this.roadmapSectionResponses()
      : this.allSections();
    for (const section of sections) {
      if (!section.parentSectionId) continue;
      const siblings = grouped.get(section.parentSectionId) ?? [];
      siblings.push(section);
      grouped.set(section.parentSectionId, siblings);
    }
    for (const siblings of grouped.values()) {
      siblings.sort((left, right) => left.orderIndex - right.orderIndex);
    }
    return grouped;
  });
  readonly hasSubsections = computed(() => this.subsectionsByParent().size > 0);

  readonly groupsResource = this.cohortGroupsService.listGroups(
    () => (this.canListGroups() ? this.cohortId() : undefined),
    { quiet: true },
  );
  private readonly selectedGroupFallback = effect(() => {
    const groups = this.groupsResource.error() ? undefined : this.groupsResource.value();
    this.roadmaps();
    if (!groups || this.roadmapsResource.isLoading()) return;
    const selected = this.roadmapId();
    if (!selected || this.visibleRoadmaps().some(roadmap => roadmap.roadmapId === selected)) return;
    const visible = this.visibleRoadmaps();
    const fallback = visible.find(roadmap => roadmap.isPrimary) ?? visible[0];
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { roadmap: fallback?.isPrimary ? null : (fallback?.roadmapId ?? null) },
      queryParamsHandling: 'merge',
    });
  });
  readonly restrictionConfigurations = signal<Record<string, SectionRestrictionConfiguration>>({});
  private readonly groupNames = computed(
    () =>
      new Map(
        (this.groupsResource.hasValue() ? (this.groupsResource.value() ?? []) : []).map(group => [
          group.id,
          group.name,
        ]),
      ),
  );
  readonly sectionStatus = signal('');
  readonly editingSection = signal<SectionResponse | null>(null);
  readonly isEditingSection = signal(false);
  readonly sectionEditError = signal('');
  readonly mutatingSectionId = signal<string | null>(null);
  /** A student completion mutation currently in flight. */
  readonly completingSectionId = signal<string | null>(null);
  readonly deleteSectionTarget = signal<SectionResponse | null>(null);
  readonly isDeletingSection = signal(false);
  readonly sectionDeleteError = signal('');

  /** State for reordering units. */
  readonly isReordering = signal(false);
  readonly isDraggingSection = signal(false);
  /** Expand or collapse every section card at once; null leaves each card as it is. */
  readonly bulkExpanded = signal<boolean | null>(null);
  private pendingSectionOrder: {
    cohortId: string;
    rootIds: readonly string[];
    orderedIds: string[];
  } | null = null;
  private confirmedSectionIds: readonly string[] | null = null;

  /**
   * Units created, edited or published by other professors show up without F5: the list of
   * sections (only that, not the roadmap) is read again in the background, keeping the tree on
   * screen. Skipped while a unit is being edited, deleted, completed or moved.
   */
  private readonly keepSectionsFresh = pollEvery(() => this.sectionsResource.reload(), {
    intervalMs: COURSES_POLL_SLOW_MS,
    isBusy: () =>
      this.sectionsResource.isLoading() ||
      this.editingSection() !== null ||
      this.isEditingSection() ||
      this.mutatingSectionId() !== null ||
      this.completingSectionId() !== null ||
      this.deleteSectionTarget() !== null ||
      this.isDeletingSection() ||
      this.isReordering() ||
      this.isDraggingSection() ||
      this.optimisticSectionIds() !== null,
  });
  private sectionOrderSnapshot: readonly SectionResponse[] | null = null;
  private sectionReorderEpoch = 0;

  /** The element the address points at (`#section-…`), once the page has been scrolled to it. */
  private landedOnFragment = false;

  /**
   * Re-reads the student's progress and roadmap when the tab becomes visible again. A professor can
   * change a node's lives policy or its retries while the student keeps the page open; without
   * this, the list and the world would keep the old rules and let the student into a node the
   * Motor now refuses. Throttled: `visibilitychange` fires in bursts and two reads are enough.
   */
  private bindStudentRevalidation(): void {
    if (typeof document === 'undefined') return;
    const onVisibilityChange = (): void => {
      if (document.visibilityState !== 'visible') return;
      if (!this.isStudent() || !this.cohortId()) return;
      const now = Date.now();
      if (now - this.lastRevalidationAt < STUDENT_REVALIDATION_MS) return;
      this.lastRevalidationAt = now;
      this.roadmapStore.refreshProgress();
      this.roadmapStore.reload();
    };
    document.addEventListener('visibilitychange', onVisibilityChange);
    this.destroyRef.onDestroy(() =>
      document.removeEventListener('visibilitychange', onVisibilityChange),
    );
  }

  constructor() {
    this.bindStudentRevalidation();
    // Después de importar, las recuperaciones pendientes se revisan una detrás de otra.
    effect(() => {
      if (!this.recoveryQueuePending() || !this.canWrite()) return;
      // Wait for the first read of the cohort's jobs: before it the list is empty or another
      // cohort's, and the one-shot review would be dropped or open the wrong jobs.
      if (this.recoveryStore.loading() || !this.recoveryStore.jobsSettled()) return;
      const pending = this.recoveryStore
        .jobs()
        .filter(job => job.status === 'READY_FOR_REVIEW' || job.status === 'QUEUED');
      if (pending.length === 0) {
        this.recoveryQueuePending.set(false);
        return;
      }
      untracked(() => {
        this.recoveryQueuePending.set(false);
        this.openRecoveryQueue(pending);
      });
    });
    // Coming back from a creation page the address names the section the teacher was working in:
    // the page scrolls to it once its card is there (the sections arrive after the page).
    effect(() => {
      this.cardSections();
      this.allSections();
      const fragment = this.route.snapshot.fragment;
      if (!fragment || this.landedOnFragment) return;
      afterNextRender(
        () => {
          const target = document.getElementById(fragment);
          if (!target) return;
          this.landedOnFragment = true;
          target.scrollIntoView?.({ block: 'start' });
        },
        { injector: this.injector },
      );
    });

    effect(() => {
      if (
        (this.sectionsResource.hasValue() || this.sectionsResource.error()) &&
        !this.roadmapsResource.isLoading() &&
        !this.isContentLoading() &&
        !this.firstLoadWaiting()
      ) {
        this.sectionLoads.markSettled();
      }
    });
    effect(() => {
      const id = this.currentSectionId();
      if (!id || !this.isStudent() || this.landedOnCurrentSection) return;
      this.landedOnCurrentSection = true;
      if (id === this.cardSections()[0]?.id) return;
      afterNextRender(
        () => {
          const section = document.getElementById(`section-${id}`);
          if (typeof section?.scrollIntoView === 'function') section.scrollIntoView();
        },
        { injector: this.injector },
      );
    });

    const qp = this.route.snapshot.queryParamMap;
    const targetSection = qp.get('sectionId');
    const targetAction = qp.get('action');
    if (targetSection) {
      this.bulkExpanded.set(true);
    }
    if (targetAction === 'add-resource' || targetAction === 'add-challenge') {
      this.assistantOpen.set(true);
      // The action is a one-shot intent. Left in the URL, it reopens the assistant on the next
      // visit to the same address: a reload, the history, or the redirect back from sign-in.
      this.clearIntentParams();
    }
    // Coming from an import report (started here or from the course list): the recovery jobs the
    // roadmap queued for the course are reviewed one after another. One-shot too.
    if (qp.get(COURSE_IMPORT_RECOVERY_REVIEW_PARAM) === '1') {
      this.recoveryQueuePending.set(true);
      this.clearIntentParams();
    }

    // The primary roadmap of whoever does not edit (the student, a read-only professor, any viewer
    // of an archived cohort) is read as soon as the course is known, in parallel with the
    // sections. An editor's is opened by <app-roadmap-course-status>; with nobody opening it, the
    // store would stay idle and the first loader (firstLoadWaiting) would never end.
    effect(() => {
      const cohortId = this.cohortId();
      if (this.canWrite() || !cohortId || this.roadmapId()) return;
      untracked(() => {
        this.roadmapStore.ensureOpen(cohortId);
        // The store is shared with the world and the attempt, and `ensureOpen` keeps the progress
        // it read earlier. A life spent or recovered elsewhere would otherwise still read as the
        // old one here, and the list would offer a recovery the student no longer needs.
        this.roadmapStore.refreshProgress();
      });
    });
    effect(() => {
      const cohortId = this.cohortId();
      const roadmapId = this.selectedRoadmapId();
      if (!this.isStudent() || !cohortId || !roadmapId || !this.isNonPrimaryRoadmap()) return;
      this.roadmapStore.open(cohortId, roadmapId);
    });
    effect(() => {
      this.cohortId();
      this.sectionReorderEpoch++;
      this.pendingSectionOrder = null;
      this.confirmedSectionIds = null;
      this.sectionOrderSnapshot = null;
      this.isReordering.set(false);
      this.lastLoadedSections.set([]);
      this.optimisticSectionIds.set(null);
    });

    effect(() => {
      // `value()` throws while the resource is in error.
      const page = this.sectionsResource.hasValue() ? this.sectionsResource.value() : undefined;
      if (page) this.lastLoadedSections.set(page.content);
      if (
        page &&
        this.sectionOrderSnapshot &&
        page.content !== this.sectionOrderSnapshot &&
        !this.isReordering() &&
        !this.pendingSectionOrder
      ) {
        this.optimisticSectionIds.set(null);
        this.confirmedSectionIds = null;
        this.sectionOrderSnapshot = null;
      }
    });

    effect(() => {
      const allSections = this.allSections();
      const allSectionIds = new Set(allSections.map(section => section.id));
      const orphanIds = allSections
        .filter(section => section.parentSectionId && !allSectionIds.has(section.parentSectionId))
        .map(section => section.id);
      if (orphanIds.length > 0) {
        this.logger.warn('Course subsections were omitted because their parent was not loaded', {
          orphanSectionIds: orphanIds,
          cohortId: this.cohortId(),
        });
      }
    });

    effect(onCleanup => {
      // Restrictions can belong to root sections or to their subsections.
      // The API returns both levels in the flat section collection, so load
      // the configuration for every loaded section instead of roots only.
      const sections = this.allSections();
      const canViewRestrictions = this.canViewRestrictions();
      this.restrictionConfigurations.set({});

      if (!canViewRestrictions || sections.length === 0) return;

      const subscription = forkJoin(
        sections.map(section =>
          this.restrictionsService.getRestrictions(section.id).pipe(
            map(configuration => ({ sectionId: section.id, configuration })),
            // A missing configuration for one section must not hide the course content.
            catchError(() => of({ sectionId: section.id, configuration: null })),
          ),
        ),
      ).subscribe(results => {
        this.restrictionConfigurations.set(
          Object.fromEntries(
            results.flatMap(result =>
              result.configuration ? [[result.sectionId, result.configuration] as const] : [],
            ),
          ),
        );
      });

      onCleanup(() => subscription.unsubscribe());
    });
  }

  /** Restriction summaries of every loaded section, keyed by id; empty for roles that cannot see them. */
  readonly restrictionSummariesById = computed<Record<string, readonly string[]>>(() => {
    this.i18n.lang();
    return this.canViewRestrictions()
      ? Object.fromEntries(
          this.allSections().map(section => [section.id, this.restrictionSummaries(section)]),
        )
      : {};
  });

  /** Human-readable summaries shown in the section card without entering configuration. */
  restrictionSummaries(section: SectionResponse): string[] {
    const configuration = this.restrictionConfigurations()[section.id];
    if (!configuration) return [];

    return configuration.conditions.flatMap(condition => this.restrictionSummary(condition));
  }

  private restrictionSummary(condition: RestrictionCondition): string[] {
    if (condition.type === 'GROUP' && condition.cohortGroupId) {
      const groupName =
        this.groupNames().get(condition.cohortGroupId) ??
        this.i18n.t('courses.general.restrictions.deletedGroup');
      return [this.i18n.t('courses.general.restrictions.group', { name: groupName })];
    }

    if (condition.type === 'SECTION_COMPLETED' && condition.requiredSectionId) {
      const sectionName =
        this.allSections().find(section => section.id === condition.requiredSectionId)?.title ??
        this.i18n.t('courses.general.restrictions.fallbackSection');
      return [this.i18n.t('courses.general.restrictions.section', { name: sectionName })];
    }

    if (condition.type === 'DATE') {
      const from = condition.from ? this.formatRestrictionDate(condition.from) : '';
      const until = condition.until ? this.formatRestrictionDate(condition.until) : '';
      if (from && until)
        return [this.i18n.t('courses.general.restrictions.dateRange', { from, until })];
      if (from) return [this.i18n.t('courses.general.restrictions.dateFrom', { from })];
      if (until) return [this.i18n.t('courses.general.restrictions.dateUntil', { until })];
    }

    return [];
  }

  private formatRestrictionDate(value: string): string {
    return this.regionalFormat.date(value, 'UTC') || value;
  }

  /** Returns the direct children of one section in sibling order. */
  readonly subsectionsFor = (sectionId: string): readonly SectionResponse[] =>
    this.subsectionsByParent().get(sectionId) ?? [];

  reloadContent(): void {
    if (this.isStudent()) {
      this.sectionsResource.reload();
      if (this.roadmapsResource.error()) {
        this.roadmapsResource.reload();
      }
      return;
    }
    if (this.roadmapsResource.error()) {
      this.roadmapsResource.reload();
    } else if (this.isNonPrimaryRoadmap()) {
      this.roadmapStore.reload();
    } else {
      this.sectionsResource.reload();
    }
  }

  openEditSection(section: SectionResponse): void {
    if (!this.canWrite()) return;
    this.sectionEditError.set('');
    this.editingSection.set(section);
  }

  closeEditSection(): void {
    if (!this.isEditingSection()) {
      this.editingSection.set(null);
    }
  }

  handleSectionAction(section: SectionResponse, item: GenericMenuItem): void {
    if (item.id === 'edit') {
      this.openEditSection(section);
      return;
    }
    if (item.id === 'view') {
      this.openSectionView(section);
      return;
    }
    if (item.id === 'add-resource') {
      this.openSectionResources(section);
      return;
    }
    if (item.id === 'add-repository') {
      this.openRepositoryBoard(section);
      return;
    }
    if (item.id === 'add-subsection') {
      this.openSubsectionPage(section);
      return;
    }
    if (item.id === 'settings') {
      this.openSectionSettings(section);
      return;
    }
    if (item.id === 'visibility') {
      this.toggleSectionVisibility(section);
      return;
    }
    if (item.id === 'delete') {
      this.requestSectionDelete(section);
    }
  }

  /** Persists a student completion toggle, then reloads the entire access tree from the backend. */
  toggleSectionCompletion(section: SectionResponse): void {
    if (
      !this.isStudent() ||
      section.accessState === 'LOCKED' ||
      section.isCompletionPrerequisite !== true ||
      this.completingSectionId() !== null
    ) {
      return;
    }

    this.completingSectionId.set(section.id);
    const request: Observable<unknown> = section.isCompleted
      ? this.sectionsService.uncompleteSection(section.id)
      : this.sectionsService.completeSection(section.id);

    request.pipe(finalize(() => this.completingSectionId.set(null))).subscribe({
      next: () => {
        this.sectionStatus.set(
          this.i18n.t(
            section.isCompleted
              ? 'courses.general.completionStatusPending'
              : 'courses.general.completionStatusCompleted',
            { title: section.title },
          ),
        );
        this.refreshSectionsAfterCompletion();
      },
      error: (error: unknown) => {
        // A one-off action: the global toast already told why. A section that was locked or
        // removed meanwhile means the list on screen is stale, so it is read again.
        const status = errorStatus(error);
        if (status === 403 || status === 404) {
          this.refreshSectionsAfterCompletion();
        }
      },
    });
  }

  private refreshSectionsAfterCompletion(): void {
    this.sectionsService.invalidateListingCache();
    this.sectionsResource.reload();
  }

  /** Computes the nesting depth of a section (1 for root, 2 for direct child, etc.). */
  getSectionDepth(section: SectionResponse): number {
    let depth = 1;
    let current = section;
    const sections = this.isNonPrimaryRoadmap()
      ? this.roadmapSectionResponses()
      : this.allSections();
    const byId = new Map(sections.map(s => [s.id, s]));
    while (current.parentSectionId) {
      depth++;
      const parent = byId.get(current.parentSectionId);
      if (!parent || depth > 10) break;
      current = parent;
    }
    return depth;
  }

  openCreateSection(): void {
    const cohortId = this.cohortId();
    if (!this.canWrite() || !cohortId) return;
    void this.router.navigate(['/courses', cohortId, 'general', 'section', 'new'], {
      queryParams: {
        returnUrl: this.router.url,
        ...(this.isNonPrimaryRoadmap() ? { roadmapId: this.selectedRoadmapId() } : {}),
      },
    });
  }

  /** Opens the roadmap editor for this course, keeping the selected group and roadmap. */
  openRoadmapEditor(): void {
    const cohortId = this.cohortId();
    if (!cohortId) return;
    const groupId = this.selectedGroupId();
    const roadmapId = this.selectedRoadmapId();
    void this.router.navigate(['/roadmap/teacher/course', cohortId], {
      queryParams: {
        ...(groupId ? { group: groupId } : {}),
        ...(roadmapId && this.isNonPrimaryRoadmap() ? { roadmap: roadmapId } : {}),
      },
    });
  }

  /**
   * «Subsección»: the page where the teacher sets it up, like the challenge, content and repository
   * pages; it creates it and comes back here. Only up to the fifth level.
   */
  openSubsectionPage(parent: SectionResponse): void {
    const cohortId = this.cohortId();
    if (!this.canWrite() || !cohortId || this.getSectionDepth(parent) >= 5) return;
    void this.router.navigate(
      ['/courses', cohortId, 'general', 'sections', parent.id, 'subsection', 'new'],
      {
        queryParams: {
          returnUrl: withFragment(this.router.url, `section-${parent.id}`),
          ...(this.isNonPrimaryRoadmap() ? { roadmapId: this.selectedRoadmapId() } : {}),
        },
      },
    );
  }

  /** Opens the node assistant from the sections workspace; the unit is chosen in its stepper. */
  openAssistant(): void {
    if (!this.canWrite()) return;
    this.assistantOpen.set(true);
  }

  /**
   * Imports of this course that stopped halfway. Read only when the JSON import is on and the
   * session may edit the course; a failed read shows no banner (the API answers an empty list).
   */
  private readonly courseImports = inject(CourseImportApi);
  private readonly courseJsonImportEnabled = inject(COURSE_JSON_IMPORT_ENABLED);
  private readonly openImports = rxResource({
    params: () => (this.courseJsonImportEnabled && this.canWrite() ? this.cohortId() : undefined),
    stream: ({ params: cohortId }) => this.courseImports.findOpenByCohort(cohortId),
  });
  /** The first open import, offered to resume. */
  readonly incompleteImport = computed<CourseImportResponse | null>(
    () => this.openImports.value()?.[0] ?? null,
  );
  /** Import the teacher chose to resume; its run drawer is mounted while this is set. */
  readonly resumeImportId = signal<string | null>(null);
  /** Publication switch the resume carries: set by the agent banner's button, null otherwise. */
  readonly resumePublish = signal<boolean | null>(null);
  /** The switch of the agent banner: publish the challenges when the teacher completes the import. */
  readonly agentPublish = signal(false);
  /** What an import an agent prepared holds, as the banner reads it: counts from its payload. */
  readonly agentSummary = computed(() => {
    this.i18n.lang();
    const payload = this.incompleteImport()?.payload;
    if (!payload) return '';
    const counts = documentCounts(documentOfPayload(payload));
    return this.i18n.t('courses.import.agent.summary', {
      units: counts.units,
      sections: counts.sections,
      theoretical: counts.theoreticalChallenges,
      practical: counts.practicalChallenges,
    });
  });
  readonly importBannerTitle = computed(() => {
    this.i18n.lang();
    const item = this.incompleteImport();
    const count = item ? this.pendingStepsOf(item) : 0;
    return count > 0
      ? this.i18n.t('courses.import.banner.titleWithCount', { count })
      : this.i18n.t('courses.import.banner.title');
  });

  /** The mounted run of a resumed import, which knows whether it is running (also on its retry). */
  private readonly importRun = viewChild(CourseImportRunComponent);
  readonly leaveImportConfirmOpen = signal(false);
  private leaveImportDecision: ((leave: boolean) => void) | null = null;

  resumeImport(importId: string): void {
    this.resumePublish.set(null);
    this.resumeImportId.set(importId);
  }

  /**
   * Completes an import an agent prepared, with the publication switch of its banner: the run starts
   * from this click, never when the page loads.
   */
  resumeAgentImport(importId: string): void {
    this.resumePublish.set(this.agentPublish());
    this.resumeImportId.set(importId);
  }

  /**
   * Leaving the page while a resumed import runs asks first. The import stays incomplete and can
   * be resumed again, so the answer is the user's choice in the confirmation.
   */
  canLeave(): boolean | Promise<boolean> {
    if (!this.importRun()?.running()) {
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

  /** The resumed run finished: the banner is read again, so a completed import leaves it. */
  onResumedImportFinished(): void {
    this.openImports.reload();
    this.recoveryQueuePending.set(true);
    this.recoveryStore.reload();
  }

  /** Abre la primera recuperación pendiente y deja el resto en la cola de la revisión. */
  private openRecoveryQueue(
    jobs: readonly { id: string; sectionId: string; modality: string }[],
  ): void {
    const [first, ...remaining] = jobs;
    const cohortId = this.cohortId();
    if (!first || !cohortId) return;
    void this.router.navigate(['/courses', cohortId, 'general', 'challenge', 'new'], {
      queryParams: {
        nodeUnitId: first.sectionId,
        roadmapId: this.roadmapStore.roadmapId(),
        group: this.roadmapStore.selectedGroupId(),
        recoveryOnly: '1',
        recoveryGenerate: '1',
        recoveryJobId: first.id,
        recoveryType: first.modality,
        recoveryQueue: remaining.map(job => `${job.id}:${job.sectionId}:${job.modality}`).join(','),
        returnUrl: this.router.url,
      },
    });
  }

  closeResumedImport(): void {
    this.resumeImportId.set(null);
    this.resumePublish.set(null);
    this.openImports.reload();
  }

  /** Steps the open import still needs: the keys Courses expects, or what Courses registered. */
  private pendingStepsOf(item: CourseImportResponse): number {
    const done = new Set(
      item.steps.filter(step => step.status === 'COMPLETED').map(step => step.stepKey),
    );
    const expected =
      item.expectedSteps ??
      (item.payload
        ? buildExpectedSteps(documentOfPayload(item.payload))
        : item.steps.map(step => step.stepKey));
    return expected.filter(key => !done.has(key)).length;
  }

  /** Closes the node assistant without saving. */
  closeAssistant(): void {
    this.assistantOpen.set(false);
  }

  /**
   * Consumes the one-shot intent of the address (`?sectionId=…&action=…`) once it was applied, so
   * the assistant and the expanded units do not come back on the next visit to the same URL.
   */
  private clearIntentParams(): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { action: null, sectionId: null, [COURSE_IMPORT_RECOVERY_REVIEW_PARAM]: null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  onAssistantChosen(choice: CreateChoice): void {
    if (choice.kind === 'section') {
      this.closeAssistant();
      this.openCreateSection();
      return;
    }
    const cohortId = this.cohortId();
    const unit = this.roadmapStore.sectionById(choice.sectionId);
    if (!cohortId || !unit) return;
    this.closeAssistant();
    if (choice.kind === 'resource') {
      this.goToResourceWizard(cohortId, unit);
      return;
    }
    if (choice.kind === 'repository') {
      if (unit.courseSectionId) {
        void this.router.navigate(
          ['/courses', cohortId, 'general', 'sections', unit.courseSectionId, 'repository'],
          {
            queryParams: {
              returnUrl: this.router.url,
              ...(this.isNonPrimaryRoadmap()
                ? { roadmapId: this.roadmapStore.roadmapId(), nodeUnitId: unit.id }
                : {}),
            },
          },
        );
        return;
      }
      void this.router.navigate(['/courses', cohortId, 'general', 'repository'], {
        queryParams: {
          returnUrl: this.router.url,
          roadmapId: this.roadmapStore.roadmapId(),
          nodeUnitId: unit.id,
        },
      });
      return;
    }
    const kind = choice.kind === 'subsection' ? 'subsection' : 'challenge';
    void this.router.navigate(
      [
        '/courses',
        cohortId,
        'general',
        ...(unit.courseSectionId && !(choice.kind === 'subsection' && this.isNonPrimaryRoadmap())
          ? ['sections', unit.courseSectionId]
          : []),
        kind,
        'new',
      ],
      {
        queryParams: {
          nodeUnitId: unit.id,
          roadmapId: this.roadmapStore.roadmapId(),
          group: this.roadmapStore.selectedGroupId(),
          returnUrl: this.router.url,
        },
      },
    );
  }

  /** Current rows of `unit`, for the resource wizard's «Así queda» preview panel. */
  private wizardPanelRowsFor(unit: RoadmapSection): WizardPanelRow[] {
    const sectionContents = unit.courseSectionId
      ? (this.contentsBySection()?.get(unit.courseSectionId) ?? [])
      : [];
    const contentsById = new Map(sectionContents.map(content => [content.id, content]));
    const namesById = new Map<string, string>();
    for (const section of withSubsections(this.roadmapStore.sections())) {
      namesById.set(section.id, section.name);
      for (const activity of section.activities) namesById.set(activity.id, activity.name);
    }
    return unit.activities.filter(isEditableActivity).map(node => {
      const content = node.contentId ? contentsById.get(node.contentId) : undefined;
      const resourceIcon = content ? wizardContentDescriptorOf(content).icon : undefined;
      const prerequisiteNames = node.rule
        ? null
        : prerequisitesOf(this.roadmapStore.connections(), node.id).map(
            id => namesById.get(id) ?? id,
          );
      return wizardPanelRowOf({
        id: node.id,
        title: node.name,
        icon: wizardNodeIconOf(node, resourceIcon),
        availableFrom: node.availableFrom,
        availableUntil: node.availableUntil,
        prerequisiteNames,
        i18n: this.i18n,
      });
    });
  }

  /**
   * Navigates to the shared resource wizard page for `unit`, matching `RoadmapSectionNodesComponent`:
   * carries the unit's preview rows in `ResourceWizardHandoffService` and router state, includes
   * `sections/:sectionId` only when the unit has a Courses section, and returns to the unit anchor.
   */
  private goToResourceWizard(cohortId: string, unit: RoadmapSection): void {
    const courseSectionId = unit.courseSectionId ?? '';
    const handoff: ResourceWizardHandoff = {
      unitRows: this.wizardPanelRowsFor(unit),
      edit: null,
    };
    this.wizardHandoff.put(handoff);
    void this.router.navigate(
      [
        '/courses',
        cohortId,
        'general',
        ...(courseSectionId ? ['sections', courseSectionId] : []),
        'resource-wizard',
      ],
      {
        queryParams: {
          nodeUnitId: unit.id,
          roadmapId: this.roadmapStore.roadmapId(),
          group: this.roadmapStore.selectedGroupId(),
          returnUrl: withFragment(this.router.url, `section-${courseSectionId || unit.id}`),
        },
        state: handoff,
      },
    );
  }

  updateSection(value: SectionFormValue): void {
    const section = this.editingSection();
    if (!this.canWrite() || !section || this.isEditingSection()) return;

    if (this.isNonPrimaryRoadmap()) {
      this.isEditingSection.set(true);
      this.sectionEditError.set('');
      const unit = this.roadmapStore.sectionById(section.id);
      this.roadmapStore.editSection(
        section.id,
        {
          name: value.title,
          description: value.description,
          xpThreshold: unit?.xpThreshold ?? 0,
          biome: unit?.biome,
        },
        () => {
          this.isEditingSection.set(false);
          this.editingSection.set(null);
          // The roadmap store already shows the success and the failure in a toast.
          this.sectionStatus.set(this.i18n.t('courses.general.saved', { title: value.title }));
        },
        () => this.isEditingSection.set(false),
      );
    }
  }

  openSectionSettings(section: SectionResponse): void {
    const cohortId = this.cohortId();
    if (!this.canWrite() || !cohortId) return;
    void this.router.navigate(['/courses', cohortId, 'general', 'sections', section.id, 'edit'], {
      queryParams: { returnUrl: withFragment(this.router.url, `section-${section.id}`) },
    });
  }

  openSectionDetail(section: SectionResponse): void {
    this.openSectionView(section);
  }

  openSectionView(section: SectionResponse): void {
    const cohortId = this.cohortId();
    if (!cohortId) return;
    void this.router.navigate(['/courses', cohortId, 'sections', section.id]);
  }

  openSectionInRoadmap(section: SectionResponse): void {
    const cohortId = this.cohortId();
    if (!cohortId) return;
    const roadmapId = this.selectedRoadmapId();
    const groupId = this.selectedGroupId();
    const queryParams = {
      ...(groupId ? { group: groupId } : {}),
      ...(roadmapId && (this.isNonPrimaryRoadmap() || this.isStudent())
        ? { roadmap: roadmapId }
        : {}),
    };
    void this.router.navigate(['/roadmap/play', cohortId, section.id], {
      queryParams: Object.keys(queryParams).length ? queryParams : undefined,
    });
  }

  openSectionResources(section: SectionResponse): void {
    // OWN-roadmap sections are not Courses sections; their add-resource action is handled by the
    // roadmap node editor in the card and must never fall through to the Courses section's resource page.
    if (this.isNonPrimaryRoadmap()) return;
    const cohortId = this.cohortId();
    if (!cohortId) return;
    void this.router.navigate(['/courses', cohortId, 'general', 'resources', 'new'], {
      queryParams: { sectionId: section.id, returnUrl: this.router.url },
    });
  }

  /**
   * «Repositorio de GitHub»: the page where the professor chooses what students see of a
   * repository, like the challenge and the content pages. It publishes the repository together
   * with its node and comes back here.
   */
  openRepositoryBoard(section: SectionResponse): void {
    const cohortId = this.cohortId();
    if (!cohortId) return;
    void this.router.navigate(
      [
        '/courses',
        cohortId,
        'general',
        'sections',
        section.linkedCourseSectionId ?? section.id,
        'repository',
      ],
      { queryParams: { returnUrl: withFragment(this.router.url, `section-${section.id}`) } },
    );
  }

  toggleSectionVisibility(section: SectionResponse): void {
    if (!this.canWrite() || this.mutatingSectionId()) return;
    const isVisible = !section.isVisible;
    if (this.isNonPrimaryRoadmap()) {
      this.mutatingSectionId.set(section.id);
      this.roadmapStore.updateSectionVisibility(
        section.id,
        isVisible,
        () => {
          this.mutatingSectionId.set(null);
          this.sectionStatus.set(
            this.i18n.t(
              isVisible ? 'courses.general.visibleStatus' : 'courses.general.hiddenStatus',
              { title: section.title },
            ),
          );
        },
        error => {
          this.mutatingSectionId.set(null);
          // The store already toasts the failure; only this case has a more useful text.
          if (errorCode(error) === 'section.visibility-from-courses') {
            this.toast.error(this.i18n.t('courses.general.visibilityFromCoursesError'));
          }
        },
      );
      return;
    }
    const payload: UpdateSectionRequest = {
      title: section.title,
      description: section.description,
      isVisible,
    };
    this.mutatingSectionId.set(section.id);
    this.sectionsService
      .updateSection(section.id, payload)
      .pipe(finalize(() => this.mutatingSectionId.set(null)))
      .subscribe({
        next: () => {
          this.sectionStatus.set(
            this.i18n.t(
              isVisible ? 'courses.general.visibleStatus' : 'courses.general.hiddenStatus',
              { title: section.title },
            ),
          );
          this.reloadSections();
        },
        // A one-off action: one toast of the page.
        error: (error: unknown) => this.toast.error(actionErrorMessage(error, this.i18n)),
      });
  }

  requestSectionDelete(section: SectionResponse): void {
    if (!this.canWrite()) return;
    this.sectionDeleteError.set('');
    this.deleteSectionTarget.set(section);
  }

  cancelSectionDelete(): void {
    if (!this.isDeletingSection()) this.deleteSectionTarget.set(null);
  }

  confirmSectionDelete(): void {
    const section = this.deleteSectionTarget();
    if (!this.canWrite() || !section || this.isDeletingSection()) return;

    this.isDeletingSection.set(true);
    this.sectionDeleteError.set('');

    if (this.isNonPrimaryRoadmap()) {
      this.roadmapStore.removeSection(
        section.id,
        () => {
          this.isDeletingSection.set(false);
          this.deleteSectionTarget.set(null);
          // The roadmap store already shows the success and the failure in a toast.
          this.sectionStatus.set(
            this.i18n.t('courses.general.deletedStatus', { title: section.title }),
          );
        },
        () => this.isDeletingSection.set(false),
      );
      return;
    }

    this.sectionsService
      .deleteSection(section.id)
      .pipe(finalize(() => this.isDeletingSection.set(false)))
      .subscribe({
        next: () => {
          this.deleteSectionTarget.set(null);
          this.toast.success(this.i18n.t('courses.general.deleted', { title: section.title }));
          this.sectionStatus.set(
            this.i18n.t('courses.general.deletedStatus', { title: section.title }),
          );
          this.reloadSections();
        },
        error: (error: unknown) =>
          this.sectionDeleteError.set(
            requestErrorMessage(error, 'courses.general.deleteError', this.i18n),
          ),
      });
  }

  onSectionDragStarted(): void {
    this.isDraggingSection.set(true);
  }

  onSectionDragEnded(): void {
    this.isDraggingSection.set(false);
  }

  readonly allExpanded = computed(() => this.bulkExpanded() === true);

  toggleAllSectionsExpanded(): void {
    const next = !this.allExpanded();
    this.setAllSectionsExpanded(next);
  }

  setAllSectionsExpanded(expanded: boolean): void {
    this.bulkExpanded.set(expanded);
  }

  onSectionDrop(event: CdkDragDrop<SectionResponse[]>): void {
    this.isDraggingSection.set(false);
    if (this.isReordering()) return;
    this.moveSection(event.previousIndex, event.currentIndex);
  }

  onSectionKeydown(event: KeyboardEvent): void {
    if (event.defaultPrevented || !event.altKey || !this.canWrite()) return;
    if (event.key !== 'ArrowUp' && event.key !== 'ArrowDown') return;
    const target = event.target instanceof HTMLElement ? event.target : null;
    const item = target?.closest<HTMLElement>('.section-item');
    const disclosureToggle = item?.querySelector<HTMLElement>(
      'app-general-section-card .section-disclosure .toggle',
    );
    // The node shortcuts and other controls inside an expanded section belong to that control.
    if (!target || target !== disclosureToggle) return;
    event.preventDefault();
    const from = this.sections().findIndex(section => section.id === item?.dataset['sectionId']);
    const to = from + (event.key === 'ArrowUp' ? -1 : 1);
    if (from < 0 || to < 0 || to >= this.sections().length) return;
    this.moveSection(from, to);
    afterNextRender(() => disclosureToggle.focus({ preventScroll: true }), {
      injector: this.injector,
    });
  }

  private moveSection(from: number, to: number): void {
    const cohortId = this.cohortId();
    if (!cohortId || !this.canWrite()) return;
    const orderedSections = this.isNonPrimaryRoadmap() ? this.cardSections() : this.sections();
    if (from === to || from < 0 || to < 0 || to >= orderedSections.length) return;

    if (this.isNonPrimaryRoadmap()) {
      const currentSections = [...this.cardSections()];
      moveItemInArray(currentSections, from, to);
      const orderedIds = currentSections.map(s => s.id);

      this.isReordering.set(true);

      // The roadmap store already toasts the failure.
      this.roadmapStore.reorderSections(
        orderedIds,
        () => {
          this.isReordering.set(false);
          this.sectionStatus.set(this.i18n.t('courses.general.saveOrderSuccess'));
        },
        () => this.isReordering.set(false),
      );
      return;
    }

    const currentSections = [...this.sections()];
    moveItemInArray(currentSections, from, to);
    const orderedIds = this.orderedSectionIds(currentSections);
    if (!this.isReordering()) {
      this.confirmedSectionIds = this.sections().map(section => section.id);
    }

    this.optimisticSectionIds.set(currentSections.map(section => section.id));
    // Full-order requests can coalesce rapid keyboard moves while one write is in flight.
    this.pendingSectionOrder = {
      cohortId,
      rootIds: currentSections.map(section => section.id),
      orderedIds,
    };
    this.savePendingSectionOrder();
  }

  private savePendingSectionOrder(): void {
    if (this.isReordering() || !this.pendingSectionOrder) return;
    const order = this.pendingSectionOrder;
    this.pendingSectionOrder = null;
    const epoch = this.sectionReorderEpoch;
    this.isReordering.set(true);
    this.sectionsService.reorderSections(order.cohortId, order.orderedIds).subscribe({
      next: () => {
        if (epoch !== this.sectionReorderEpoch) return;
        this.confirmedSectionIds = order.rootIds;
        this.isReordering.set(false);
        if (this.pendingSectionOrder) {
          this.savePendingSectionOrder();
          return;
        }
        this.sectionStatus.set(this.i18n.t('courses.general.saveOrderSuccess'));
        // Release the overlay only when the read after the final write supplies fresh data.
        this.sectionOrderSnapshot = this.loadedSectionsPage()?.content ?? [];
        this.reloadSections();
      },
      error: (error: unknown) => {
        if (epoch !== this.sectionReorderEpoch) return;
        this.pendingSectionOrder = null;
        this.isReordering.set(false);
        this.optimisticSectionIds.set(this.confirmedSectionIds);
        // A one-off action: one toast of the page.
        this.toast.error(actionErrorMessage(error, this.i18n));
        this.sectionOrderSnapshot = this.loadedSectionsPage()?.content ?? [];
        this.sectionsResource.reload();
      },
    });
  }

  /** The loaded page of sections; `value()` throws while the resource is in error. */
  private loadedSectionsPage(): SectionPageResponse | undefined {
    return this.sectionsResource.hasValue() ? this.sectionsResource.value() : undefined;
  }

  /**
   * Reads the sections again and mirrors them into the roadmap. `onSynced` runs after the sync
   * answered, which is the only moment a section created in Courses has a roadmap counterpart.
   */
  private reloadSections(onSynced?: () => void): void {
    this.sectionsResource.reload();
    this.roadmapStore.syncSections({ quiet: true, onOk: onSynced });
  }

  /** The order endpoint replaces the complete cohort order, including nested sections. */
  private orderedSectionIds(roots: readonly SectionResponse[]): string[] {
    const orderedIds: string[] = [];
    const included = new Set<string>();
    const collect = (section: SectionResponse): void => {
      if (included.has(section.id)) return;
      included.add(section.id);
      orderedIds.push(section.id);
      this.subsectionsFor(section.id).forEach(collect);
    };
    roots.forEach(collect);
    // Preserve loaded sections whose parent is absent from the visible tree as well.
    this.allSections().forEach(collect);
    return orderedIds;
  }
}
