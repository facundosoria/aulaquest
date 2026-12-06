import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  inject,
  Injector,
  input,
  output,
  linkedSignal,
  signal,
  untracked,
  viewChild,
  type WritableSignal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import type { Subscription } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericDisclosure,
  GenericDateField,
  GenericFilterChipOption,
  GenericFilterChips,
  GenericIcon,
  GenericInput,
  GenericDrawer,
  GenericPagination,
  GenericProgress,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSelect,
  GenericSelectOption,
  GenericSearchField,
  GenericStep,
  GenericStepper,
  GenericSwitch,
  GenericTextarea,
  GenericTimeField,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { errorStatus } from '../../../../core/http';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { errorCodeMessageKey } from '../../../../core/models/problem-details.model';
import {
  theoryItemTypeLabel,
  type TheoryItemSummary,
} from '../../../challenges/theoretical-challenges/data-access/theory-bank.models';
import { CourseBaseResponse } from '../../data-access/course-base.models';
import type { CourseContent } from '../../data-access/course-content.models';
import {
  addDaysIso,
  addMonthsIso,
  DEFAULT_CLASS_END_TIME,
  DEFAULT_CLASS_START_TIME,
  DEFAULT_COHORT_LENGTH_MONTHS,
  formatDisplayDate,
  parseDisplayDate,
} from '../../data-access/cohort-dates';
import {
  CLASS_DAYS,
  CLASSROOM_MAX_LENGTH,
  COHORT_COLOR_OPTIONS,
  COHORT_TAGS_MAX_LENGTH,
  cohortDisplayName,
  DISPLAY_NAME_MAX_LENGTH,
  LONG_DESCRIPTION_MAX_LENGTH,
  MAX_STUDENTS_LIMIT,
  readCohortSettings,
  SHORT_DESCRIPTION_MAX_LENGTH,
  validateCohortTags,
} from '../../data-access/cohort-settings.models';
import {
  CohortRole,
  CloneCourseCohortRequest,
  CohortModality,
  CourseCohortItem,
  CreateCourseCohortRequest,
  type CohortProfessorRole,
} from '../../data-access/course-cohort.models';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { generateUuidV4 } from '../../../../core/utils/secure-random-uuid';
import { CourseImportApi } from '../../data-access/course-import/course-import.api';
import type {
  CourseImportSubjectRef,
  CourseImportViolation,
} from '../../data-access/course-import/course-import.api.models';
import { COURSE_JSON_IMPORT_ENABLED } from '../../data-access/course-import/course-import.flag';
import {
  buildCourseImportRequest,
  mapDocumentToForm,
  type CourseImportFormMapping,
} from '../../data-access/course-import/course-import.mapper';
import type { CourseImportSubmission } from '../../data-access/course-import/course-import-submission';
import {
  courseImportIssueKey,
  type CourseImportDocument,
  type ImportUnit,
} from '../../data-access/course-import/course-import.schema';
import {
  courseImportServerPath,
  type CourseImportKeyLanguage,
} from '../../data-access/course-import/course-import.aliases';
import { CourseImportDrawerComponent } from '../course-import-drawer/course-import-drawer.component';
import {
  SearchableSelectComponent,
  SearchableSelectOption,
} from '../../../../shared/ui/searchable-select/searchable-select.component';
import {
  isEditableActivity,
  withSubsections,
  type EditableActivity,
  type Roadmap,
  type Section,
} from '../../../roadmap/data-access/roadmap/roadmap.models';
import { foldText } from '../../../../core/utils/fold-text';

export interface CloneCourseContentSelection {
  readonly sectionIds: readonly string[];
  readonly materialIds: readonly string[];
  readonly activityIds: readonly string[];
  readonly questionIds: readonly number[];
}

export interface ProfessorOption {
  id: string;
  name: string;
  email?: string;
  role?: string;
}

/** Settings of the origin course that a clone can inherit one by one. */
const INHERITABLE_SETTINGS = [
  'modality',
  'schedule',
  'capacity',
  'description',
  'color',
  'tags',
  'visibility',
] as const;
type InheritableSetting = (typeof INHERITABLE_SETTINGS)[number];

const MODALITIES: readonly CohortModality[] = ['PRESENTIAL', 'VIRTUAL', 'HYBRID'];

/** Id of the read-only step that shows an imported document's content. */
const CONTENT_STEP_ID = 'content';

/** There are no classes on Sundays: the form never offers, loads or sends that day. */
const OFFERED_CLASS_DAYS = CLASS_DAYS.filter(day => day !== 'SUNDAY');

/**
 * Why the server's dry run did not answer: the endpoint is not there (404, 501), the teacher may not
 * use it (403), the server failed (5xx), the network is down (status 0), or any other failure.
 */
type ImportUnavailableReason = 'notFound' | 'forbidden' | 'server' | 'network' | 'other';

/**
 * The server's dry run of an imported document. `unavailable` when the endpoint did not answer
 * (it may not exist yet): the teacher can still create the course.
 */
type ImportCheck =
  | { readonly status: 'idle' }
  | { readonly status: 'checking' }
  | { readonly status: 'valid' }
  | { readonly status: 'invalid'; readonly violations: readonly CourseImportViolation[] }
  | { readonly status: 'unavailable'; readonly reason: ImportUnavailableReason };

/** Maps the HTTP status of a failed dry run to the reason the teacher is shown. */
function importUnavailableReason(status: number): ImportUnavailableReason {
  if (status === 404 || status === 501) return 'notFound';
  if (status === 403) return 'forbidden';
  if (status === 0) return 'network';
  if (status >= 500) return 'server';
  return 'other';
}

/** The scalar values of a violation's params, the only ones a translated text can show. */
function scalarParams(params: CourseImportViolation['params']): Record<string, string | number> {
  return Object.fromEntries(
    Object.entries(params ?? {}).filter(
      ([, value]) => typeof value === 'string' || typeof value === 'number',
    ),
  );
}

/**
 * The params a violation's text shows. A related field (the `field` of DATE_ORDER) is a snake_case
 * key of the same object as the violation path: it goes through the same path mapping as the path,
 * so the text names the field in the teacher's keys.
 */
function violationParams(
  violation: CourseImportViolation,
  languages: Readonly<Record<string, CourseImportKeyLanguage>>,
): Record<string, string | number> {
  const params = scalarParams(violation.params);
  // The backend numbers the duplicate option from 0 (`duplicate_of`); the text numbers it from 1.
  const duplicateOf = params['duplicate_of'];
  if (violation.code === 'COURSE_IMPORT_DUPLICATE_OPTION' && typeof duplicateOf === 'number') {
    return { ...params, duplicateOf: duplicateOf + 1 };
  }
  const field = params['field'];
  if (typeof field !== 'string') return params;
  const cut = violation.path.lastIndexOf('.');
  const related = cut === -1 ? field : `${violation.path.slice(0, cut)}.${field}`;
  return { ...params, field: courseImportServerPath(related, languages) };
}

/** Year of an ISO start date (YYYY-MM-DD), or the current year when there is none yet. */
function cohortYear(startDate: string): number {
  const year = Number(startDate.slice(0, 4));
  return Number.isInteger(year) && year > 0 ? year : new Date().getFullYear();
}

@Component({
  selector: 'app-course-cohort-form-modal',
  standalone: true,
  imports: [
    OverlayFocusDirective,
    CourseImportDrawerComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericDisclosure,
    GenericDateField,
    GenericFilterChips,
    GenericIcon,
    GenericInput,
    GenericDrawer,
    GenericPagination,
    GenericProgress,
    GenericSegmented,
    GenericSelect,
    GenericSearchField,
    GenericStepper,
    GenericSwitch,
    GenericTextarea,
    GenericTimeField,
    SearchableSelectComponent,
    TPipe,
  ],
  template: `
    <!-- The form wraps the drawer: the buttons live in the drawer's fixed footer, outside its
         scrolling body, and still submit this form. -->
    <form class="cohort-form" (submit)="submit($event)" novalidate>
      <generic-drawer
        [closeLabel]="'common.actions.close' | t"
        [open]="true"
        [title]="modalTitle()"
        [subtitle]="'courses.cohortForm.subtitle' | t"
        size="lg"
        [dismissable]="!submitting()"
        (closed)="cancelled.emit()"
      >
        <div class="stepper-header">
          <generic-stepper
            [steps]="steps()"
            [currentIndex]="currentStep()"
            (stepClick)="onStepClick($event.index)"
          />
        </div>

        @if (importEnabled && !initialCohort() && importOpen()) {
          <app-course-import-drawer
            [open]="true"
            (openChange)="importOpen.set($event)"
            (applyLanguages)="importKeyLanguages.set($event)"
            (applyFiles)="importFiles.set($event)"
            (apply)="onImportApply($event)"
          />
        }

        <div class="modal-form">
          <p class="visually-hidden" role="status">{{ errorSummary() }}</p>
          @if (requestError()) {
            <generic-callout
              #requestErrorCallout
              tone="danger"
              [title]="'courses.cohortForm.errorTitle' | t"
            >
              <p>{{ requestError() }}</p>
            </generic-callout>
          }
          @if (loadError()) {
            <generic-callout tone="danger" [title]="'courses.cohortForm.loadErrorTitle' | t">
              <p>{{ loadError() }}</p>
              <generic-button action variant="ghost" size="sm" (click)="loadRetried.emit()">
                {{ 'common.actions.retry' | t }}
              </generic-button>
            </generic-callout>
          }

          <!-- STEP 0: base course and assigned professors (or clone-origin course selection) -->
          @if (currentStep() === 0) {
            <div class="step-content">
              @if (!initialCohort() && creationModeOptions().length > 1) {
                <generic-segmented
                  fullWidth
                  [label]="'courses.cohortForm.modeLabel' | t"
                  [options]="creationModeOptions()"
                  [value]="creationMode()"
                  (valueChange)="onCreationModeChange($event)"
                />
              }
              @if (creationMode() === 'CLONE') {
                <!-- The origin is searched by its name or its subject: the picker leaves the
                   filtering to the form. -->
                <app-searchable-select
                  [label]="'courses.cohortForm.originLabel' | t"
                  [placeholder]="'courses.cohortForm.originPlaceholder' | t"
                  [noResultsLabel]="'courses.cohortForm.originEmpty' | t"
                  [filterLocally]="false"
                  [disabled]="submitting() || !!cloneOriginCohort()"
                  [options]="originCohortOptions()"
                  [error]="originCohortIdError()"
                  [value]="selectedOriginCohortId()"
                  (queryChange)="onOriginCohortSearchChange($event)"
                  (valueChange)="onOriginCohortPicked($event)"
                />

                <div class="required-field">
                  <generic-input
                    [label]="'courses.cohortForm.newName' | t"
                    [placeholder]="
                      'courses.cohortForm.newNamePlaceholder' | t: { year: exampleYear() }
                    "
                    [maxlength]="displayNameMaxLength"
                    [error]="nameConflictError() || cohortNameError()"
                    [disabled]="submitting()"
                    [(value)]="cohortName"
                  />
                  <div class="tpi-field name-foot">
                    <span class="foot">
                      <span class="tpi-messages"></span>
                      <span class="tpi-hint tpi-num count">
                        <span aria-hidden="true">
                          {{ cohortName().length }}/{{ displayNameMaxLength }}
                        </span>
                        <span class="tpi-sr-only">
                          {{
                            'courses.settingsForm.displayNameCount'
                              | t: { used: cohortName().length, max: displayNameMaxLength }
                          }}
                        </span>
                      </span>
                    </span>
                  </div>
                </div>

                <generic-input
                  [label]="'courses.cohortForm.gitOrg' | t"
                  [placeholder]="
                    'courses.cohortForm.gitOrgPlaceholder' | t: { year: exampleYear() }
                  "
                  [maxlength]="gitOrganizationMaxLength"
                  [hint]="gitOrgHint()"
                  [error]="gitOrgError()"
                  [disabled]="submitting()"
                  [(value)]="gitOrganization"
                />

                <!-- Opciones de Herencia / Clonación -->
                <div class="card-box clone">
                  <h4 class="clone-options-title">{{ 'courses.cohortForm.cloneQuestion' | t }}</h4>

                  <div class="card-box inheritance-panel settings-panel">
                    <div class="inheritance-panel-heading">
                      <span class="field-label">
                        {{ 'courses.cohortForm.settingsHeading' | t }}
                      </span>
                      <span class="inheritance-help">
                        {{ 'courses.cohortForm.settingsHelp' | t }}
                      </span>
                    </div>
                    <generic-segmented
                      fullWidth
                      [label]="'courses.cohortForm.settingsAria' | t"
                      [options]="settingsInheritanceOptions()"
                      [value]="settingsInheritanceMode()"
                      (valueChange)="onSettingsInheritanceChange($event)"
                    />

                    @if (settingsInheritanceMode() === 'CUSTOM') {
                      <fieldset class="inheritance-options">
                        <legend class="inheritance-subtitle">
                          {{ 'courses.cohortForm.settingsAvailable' | t }}
                        </legend>
                        @for (setting of inheritableSettings; track setting) {
                          <generic-checkbox
                            [label]="'courses.cohortForm.inherit.' + setting | t"
                            [disabled]="submitting()"
                            [checked]="isSettingInherited(setting)"
                            (checkedChange)="setSettingInheritance(setting, $event)"
                          />
                        }
                      </fieldset>
                    }
                  </div>

                  <div class="card-box inheritance-panel content-panel">
                    <div class="inheritance-panel-heading">
                      <span class="field-label">{{ 'courses.cohortForm.otherHeading' | t }}</span>
                      <span class="inheritance-help">{{ 'courses.cohortForm.otherHelp' | t }}</span>
                    </div>
                    <div class="inheritance-options content-inheritance-options">
                      <generic-checkbox
                        [label]="'courses.cohortForm.inherit.professors' | t"
                        [checked]="inheritProfessors()"
                        [disabled]="submitting()"
                        (checkedChange)="inheritProfessors.set($event)"
                      />
                      <generic-checkbox
                        [label]="'courses.cohortForm.inherit.sections' | t"
                        [checked]="inheritSections()"
                        [disabled]="submitting()"
                        (checkedChange)="setInheritSections($event)"
                      />
                      <generic-checkbox
                        [label]="'courses.cohortForm.inherit.materials' | t"
                        [description]="
                          !inheritSections()
                            ? ('courses.cohortForm.inherit.materialsUnavailable' | t)
                            : ''
                        "
                        [checked]="inheritMaterials()"
                        [disabled]="submitting() || !inheritSections()"
                        (checkedChange)="setInheritMaterials($event)"
                      />
                      <generic-checkbox
                        [label]="'courses.cohortForm.inherit.restrictions' | t"
                        [checked]="inheritRestrictions()"
                        [disabled]="submitting()"
                        (checkedChange)="inheritRestrictions.set($event)"
                      />
                    </div>
                    @if (originRoadmapLoading()) {
                      <p role="status">{{ 'courses.cohortForm.cloneContentLoading' | t }}</p>
                    } @else if (originRoadmapError()) {
                      <generic-callout
                        tone="danger"
                        [title]="'courses.cohortForm.cloneContentError' | t"
                      >
                        <p>{{ originRoadmapError() }}</p>
                        <generic-button
                          action
                          variant="ghost"
                          size="sm"
                          (click)="loadRetried.emit()"
                        >
                          {{ 'common.actions.retry' | t }}
                        </generic-button>
                      </generic-callout>
                    }
                    @if (originRoadmap()) {
                      <generic-disclosure
                        [title]="'courses.cohortForm.cloneContentTitle' | t"
                        [summary]="'courses.cohortForm.cloneContentHelp' | t"
                        [(open)]="isCloneContentDisclosureOpen"
                      >
                        <generic-button
                          disclosureActions
                          variant="link"
                          size="sm"
                          [disabled]="submitting()"
                          (click)="selectAllCloneContent()"
                        >
                          {{ 'courses.cohortForm.cloneContentAll' | t }}
                        </generic-button>
                        <generic-button
                          disclosureActions
                          variant="link"
                          size="sm"
                          [disabled]="submitting()"
                          (click)="clearCloneContentSelection()"
                        >
                          {{ 'courses.cohortForm.cloneContentNone' | t }}
                        </generic-button>
                        <div class="clone-content-picker">
                          @for (material of generalCloneMaterials(); track material.id) {
                            <div class="clone-content-item">
                              <generic-checkbox
                                [label]="material.title"
                                [checked]="isCloneMaterialSelected(material.id)"
                                [disabled]="submitting()"
                                (checkedChange)="
                                  setCloneMaterialSelected(null, material.id, $event)
                                "
                              />
                              <generic-badge tone="primary">
                                {{ 'courses.cohortForm.cloneMaterialKind' | t }}
                              </generic-badge>
                            </div>
                          }
                          @for (section of cloneSections(); track section.id; let index = $index) {
                            <generic-disclosure
                              class="clone-section-choice"
                              [title]="section.name"
                              [count]="cloneSectionItemCount(section)"
                              [open]="isCloneSectionOpen(section.id, index)"
                              (openChange)="setCloneSectionOpen(section.id, $event)"
                            >
                              <generic-checkbox
                                disclosureLead
                                class="clone-section-toggle"
                                [label]="
                                  'courses.cohortForm.cloneSectionSelectLabel'
                                    | t: { name: section.name }
                                "
                                [checked]="isCloneSectionSelected(section.id)"
                                [disabled]="submitting()"
                                (checkedChange)="setCloneSectionSelected(section, $event)"
                              />
                              <div class="clone-section-content-grid">
                                @for (
                                  material of unlinkedMaterialsForSection(section);
                                  track material.id
                                ) {
                                  <div class="clone-content-item">
                                    <generic-checkbox
                                      [label]="material.title"
                                      [checked]="isCloneMaterialSelected(material.id)"
                                      [disabled]="
                                        submitting() || !isCloneSectionSelected(section.id)
                                      "
                                      (checkedChange)="
                                        setCloneMaterialSelected(section, material.id, $event)
                                      "
                                    />
                                    <generic-badge tone="primary">
                                      {{ 'courses.cohortForm.cloneMaterialKind' | t }}
                                    </generic-badge>
                                  </div>
                                }
                                @for (activity of editableActivities(section); track activity.id) {
                                  @if (isCloneChallenge(activity)) {
                                    <div class="clone-content-item">
                                      <generic-checkbox
                                        [label]="activity.name"
                                        [checked]="isCloneActivitySelected(activity.id)"
                                        [disabled]="
                                          submitting() || !isCloneSectionSelected(section.id)
                                        "
                                        (checkedChange)="
                                          setCloneActivitySelected(section, activity.id, $event)
                                        "
                                      />
                                      <generic-badge tone="secondary">
                                        {{ 'courses.cohortForm.cloneChallengeKind' | t }}
                                      </generic-badge>
                                    </div>
                                  } @else if (activity.contentId) {
                                    <div class="clone-content-item">
                                      <generic-checkbox
                                        [label]="activity.name"
                                        [checked]="isCloneMaterialSelected(activity.contentId)"
                                        [disabled]="
                                          submitting() || !isCloneSectionSelected(section.id)
                                        "
                                        (checkedChange)="
                                          setCloneMaterialSelected(
                                            section,
                                            activity.contentId,
                                            $event
                                          )
                                        "
                                      />
                                      <generic-badge tone="primary">
                                        {{ 'courses.cohortForm.cloneMaterialKind' | t }}
                                      </generic-badge>
                                    </div>
                                  }
                                }
                              </div>
                            </generic-disclosure>
                          }
                        </div>
                      </generic-disclosure>
                    }
                    @if (selectedOriginCohortId()) {
                      @if (originQuestionsLoading()) {
                        <p role="status">{{ 'courses.cohortForm.cloneQuestionsLoading' | t }}</p>
                      } @else if (originQuestionsError()) {
                        <generic-callout
                          tone="danger"
                          [title]="'courses.cohortForm.cloneQuestionsTitle' | t"
                        >
                          <p>{{ originQuestionsError() }}</p>
                          <p>{{ 'courses.cohortForm.cloneQuestionsUnavailable' | t }}</p>
                          <generic-button
                            action
                            variant="ghost"
                            size="sm"
                            (click)="loadRetried.emit()"
                          >
                            {{ 'common.actions.retry' | t }}
                          </generic-button>
                        </generic-callout>
                      } @else {
                        <generic-disclosure
                          [title]="'courses.cohortForm.cloneQuestionsTitle' | t"
                          [summary]="'courses.cohortForm.cloneQuestionsHelp' | t"
                          [(open)]="isCloneQuestionsDisclosureOpen"
                        >
                          <generic-badge disclosureActions tone="secondary">
                            {{ cloneQuestionsSelectionSummary() }}
                          </generic-badge>
                          @if (selectedCloneQuestionIds().size < originQuestions().length) {
                            <generic-button
                              disclosureActions
                              variant="link"
                              size="sm"
                              [disabled]="submitting()"
                              (click)="selectAllCloneQuestions()"
                            >
                              {{ 'courses.cohortForm.cloneContentAll' | t }}
                            </generic-button>
                          }
                          <generic-button
                            disclosureActions
                            variant="link"
                            size="sm"
                            [disabled]="submitting() || originQuestions().length === 0"
                            (click)="clearCloneQuestionsSelection()"
                          >
                            {{ 'courses.cohortForm.cloneContentNone' | t }}
                          </generic-button>
                          @if (originQuestions().length === 0) {
                            <p>{{ 'courses.cohortForm.cloneQuestionsEmpty' | t }}</p>
                          } @else {
                            <div class="clone-question-toolbar">
                              <generic-search-field
                                [label]="'courses.cohortForm.cloneQuestionsSearch' | t"
                                [placeholder]="'courses.cohortForm.cloneQuestionsSearch' | t"
                                [clearLabel]="'courses.cohortForm.cloneQuestionsClearSearch' | t"
                                [disabled]="submitting()"
                                [value]="cloneQuestionSearch()"
                                (valueChange)="setCloneQuestionSearch($event)"
                              />
                              <generic-select
                                [label]="'courses.cohortForm.cloneQuestionsType' | t"
                                [labelHidden]="true"
                                [options]="cloneQuestionTypeOptions()"
                                [disabled]="submitting()"
                                [value]="cloneQuestionType()"
                                (valueChange)="setCloneQuestionType($event)"
                              />
                              <p class="clone-question-filter-hint">
                                {{ 'courses.cohortForm.cloneQuestionsFilterHint' | t }}
                              </p>
                            </div>
                            @if (filteredCloneQuestions().length === 0) {
                              <p class="clone-question-no-results">
                                {{ 'courses.cohortForm.cloneQuestionsNoResults' | t }}
                              </p>
                            } @else {
                              <div class="clone-question-picker">
                                @for (question of pagedCloneQuestions(); track question.itemId) {
                                  <div class="clone-question-row">
                                    <generic-checkbox
                                      [label]="question.statement"
                                      [checked]="isCloneQuestionSelected(question.itemId)"
                                      [disabled]="submitting()"
                                      (checkedChange)="
                                        setCloneQuestionSelected(question.itemId, $event)
                                      "
                                    />
                                    <generic-badge tone="secondary">
                                      {{ questionTypeLabel(question.type) }}
                                    </generic-badge>
                                  </div>
                                }
                              </div>
                              @if (filteredCloneQuestions().length > cloneQuestionPageSize()) {
                                <generic-pagination
                                  class="clone-question-pagination"
                                  [(page)]="cloneQuestionPage"
                                  [total]="filteredCloneQuestions().length"
                                  [pageSize]="cloneQuestionPageSize()"
                                  [pageSizeOptions]="cloneQuestionPageSizeOptions"
                                  (pageSizeChange)="onCloneQuestionPageSizeChange($event)"
                                  [noun]="'courses.cohortForm.cloneQuestionsNoun' | t"
                                  [showingLabel]="'common.pagination.showing' | t"
                                  [ofLabel]="'common.pagination.of' | t"
                                  [pageSizeLabel]="'common.pagination.pageSize' | t"
                                  [navLabel]="'common.pagination.nav' | t"
                                  [previousLabel]="'common.pagination.previous' | t"
                                  [nextLabel]="'common.pagination.next' | t"
                                  [pageLabel]="'common.pagination.page' | t"
                                />
                              }
                            }
                          }
                        </generic-disclosure>
                      }
                    }
                  </div>
                </div>
              } @else {
                @if (creationMode() === 'IMPORT') {
                  <div class="import-entry">
                    @if (importedDocument(); as doc) {
                      <generic-callout
                        tone="success"
                        [title]="
                          'courses.import.ui.modal.filled' | t: { count: importFilledCount() }
                        "
                      >
                        <p>
                          {{
                            'courses.import.ui.modal.importedFrom'
                              | t: { name: doc.cohort.displayName }
                          }}
                        </p>
                        @if (importReviewText()) {
                          <p>{{ importReviewText() }}</p>
                        }
                      </generic-callout>
                      <div class="import-actions">
                        <generic-button
                          type="button"
                          variant="secondary"
                          size="sm"
                          id="openCourseImport"
                          [disabled]="submitting()"
                          (click)="importOpen.set(true)"
                        >
                          {{ 'courses.import.ui.modal.reimportButton' | t }}
                        </generic-button>
                        <generic-button
                          type="button"
                          variant="ghost"
                          destructive
                          size="sm"
                          [disabled]="submitting()"
                          (click)="clearImport()"
                        >
                          {{ 'courses.import.ui.modal.removeImport' | t }}
                        </generic-button>
                      </div>
                    } @else {
                      <div class="card-box import-prompt">
                        <div class="import-prompt-text">
                          <span class="field-label">
                            {{ 'courses.import.ui.modal.promptTitle' | t }}
                          </span>
                          <p class="inheritance-help">
                            {{ 'courses.import.ui.modal.promptDescription' | t }}
                          </p>
                        </div>
                        <generic-button
                          type="button"
                          variant="primary"
                          size="sm"
                          id="openCourseImport"
                          [disabled]="submitting()"
                          (click)="importOpen.set(true)"
                        >
                          {{ 'courses.import.ui.modal.importButton' | t }}
                        </generic-button>
                      </div>
                    }
                  </div>
                }

                @if (creationMode() === 'NEW' || importedDocument()) {
                  <!-- Subject and name side by side: the two things every course needs. -->
                  <div class="grid-2 course-identity">
                    <div class="subject-input-row">
                      <app-searchable-select
                        class="subject-picker"
                        [label]="'courses.cohortForm.subjectLabel' | t"
                        [placeholder]="'courses.cohortForm.subjectPlaceholder' | t"
                        [noResultsLabel]="'courses.cohortForm.subjectEmpty' | t"
                        [disabled]="submitting()"
                        [options]="courseBaseOptions()"
                        [error]="courseBaseIdError()"
                        [value]="courseBaseId()"
                        [clearable]="true"
                        (valueChange)="courseBaseId.set($event)"
                      />
                      @if (canCreateCourseBase()) {
                        <generic-button
                          type="button"
                          variant="secondary"
                          [disabled]="submitting()"
                          (click)="requestCreateCourseBase()"
                        >
                          {{ 'courses.cohortForm.createSubject' | t }}
                        </generic-button>
                      }
                    </div>

                    <!-- Nombre del curso -->
                    <div>
                      <generic-input
                        [label]="'courses.cohortForm.courseName' | t"
                        [placeholder]="
                          'courses.cohortForm.courseNamePlaceholder' | t: { year: exampleYear() }
                        "
                        [maxlength]="displayNameMaxLength"
                        [error]="nameConflictError()"
                        [disabled]="submitting()"
                        [(value)]="displayName"
                      />
                      <div class="tpi-field name-foot">
                        <span class="foot">
                          <span class="tpi-messages">
                            @if (suggestedDisplayName()) {
                              <span class="tpi-hint">
                                {{
                                  'courses.cohortForm.courseNameHint'
                                    | t: { name: suggestedDisplayName() }
                                }}
                              </span>
                            }
                          </span>
                          <span class="tpi-hint tpi-num count">
                            <span aria-hidden="true">
                              {{ displayName().length }}/{{ displayNameMaxLength }}
                            </span>
                            <span class="tpi-sr-only">
                              {{
                                'courses.settingsForm.displayNameCount'
                                  | t: { used: displayName().length, max: displayNameMaxLength }
                              }}
                            </span>
                          </span>
                        </span>
                      </div>
                    </div>
                  </div>

                  @switch (importSubjectNotice()) {
                    @case ('multiple') {
                      <generic-callout
                        tone="warning"
                        [title]="
                          'courses.import.ui.modal.subjectAmbiguousTitle'
                            | t: { name: importedSubjectName() }
                        "
                      >
                        <p>
                          {{
                            'courses.import.ui.modal.subjectAmbiguous'
                              | t: { candidates: importSubjectCandidates() }
                          }}
                        </p>
                      </generic-callout>
                    }
                    @case ('create') {
                      <generic-callout
                        tone="info"
                        [title]="
                          'courses.import.ui.modal.subjectMissingTitle'
                            | t: { name: importedSubjectName() }
                        "
                      >
                        <p>
                          {{
                            'courses.import.ui.modal.subjectWillCreate'
                              | t: { name: importedSubjectName() }
                          }}
                        </p>
                      </generic-callout>
                    }
                    @case ('missing') {
                      <generic-callout
                        tone="warning"
                        [title]="
                          'courses.import.ui.modal.subjectMissingTitle'
                            | t: { name: importedSubjectName() }
                        "
                      >
                        <p>{{ 'courses.import.ui.modal.subjectMissingNoPermission' | t }}</p>
                      </generic-callout>
                    }
                  }

                  <!-- Searchable Dropdown de Profesores (Multi-Docente) -->
                  <div class="grid-gap">
                    <!-- Picking a professor adds it to the list below and leaves the picker empty for
                     the next one. They are searched by name or email. -->
                    <app-searchable-select
                      [label]="'courses.cohortForm.staffLabel' | t"
                      [placeholder]="'courses.cohortForm.profPlaceholder' | t"
                      [noResultsLabel]="'courses.cohortForm.profEmpty' | t"
                      [filterLocally]="false"
                      [disabled]="submitting()"
                      [options]="professorOptions()"
                      value=""
                      (queryChange)="professorSearch.set($event)"
                      (valueChange)="onProfessorPicked($event)"
                    />

                    <!-- Badges de profesores asignados -->
                    <div
                      class="assigned-chips-container"
                      [attr.aria-label]="'courses.cohortForm.assignedAria' | t"
                    >
                      @if (assignedProfessors().length === 0) {
                        <span class="no-prof-hint">
                          {{ 'courses.cohortForm.autoAssignHint' | t }}
                        </span>
                      } @else {
                        @for (prof of assignedProfessors(); track prof.id) {
                          <generic-badge
                            interactive
                            tone="primary"
                            appearance="soft"
                            [ariaLabel]="
                              'courses.cohortForm.removeProfessor' | t: { name: prof.name }
                            "
                            (click)="removeProfessor(prof.id)"
                          >
                            {{ prof.name }}
                            <generic-icon name="close" [size]="12" />
                          </generic-badge>
                        }
                      }
                    </div>
                    <!-- An action, not one of the assigned professors: it goes under their list. -->
                    @if (canAddSelf()) {
                      <generic-button
                        class="add-self"
                        variant="ghost"
                        size="sm"
                        [disabled]="submitting()"
                        (click)="addSelfAsProfessor()"
                      >
                        {{ 'courses.cohortForm.addSelf' | t }}
                      </generic-button>
                    }
                  </div>

                  <!-- Everything optional waits under one closed section; its line says what is on. -->
                  <generic-disclosure
                    density="compact"
                    [title]="'courses.cohortForm.advanced.title' | t"
                    [summary]="'courses.cohortForm.advanced.summary' | t"
                    [(open)]="advancedOpen"
                  >
                    <div class="grid-gap advanced-fields">
                      <!-- Descripciones -->
                      <div class="descriptions">
                        <generic-textarea
                          [label]="'courses.cohortForm.description' | t"
                          [placeholder]="'courses.cohortForm.descriptionPlaceholder' | t"
                          [maxLength]="shortDescriptionMaxLength"
                          [showCount]="true"
                          [rows]="3"
                          [disabled]="submitting()"
                          [(value)]="description"
                        />

                        <generic-textarea
                          [label]="'courses.cohortForm.longDescription' | t"
                          [placeholder]="'courses.cohortForm.longDescriptionPlaceholder' | t"
                          [maxLength]="longDescriptionMaxLength"
                          [showCount]="true"
                          [rows]="4"
                          [disabled]="submitting()"
                          [(value)]="longDescription"
                        />
                      </div>

                      <!-- Uso de IA y Visibilidad -->
                      <div class="grid-2">
                        <div class="field-box">
                          <span class="field-label" id="ai-enabled-label">
                            {{ 'courses.cohortForm.aiLabel' | t }}
                          </span>
                          <generic-switch
                            [label]="'courses.cohortForm.aiSwitch' | t"
                            aria-labelledby="ai-enabled-label"
                            [disabled]="submitting() || !canEnableAi()"
                            [(checked)]="aiEnabled"
                          />
                          @if (!canEnableAi()) {
                            <span class="error-msg">
                              {{ 'courses.cohortForm.aiBlocked' | t }}
                            </span>
                          }
                        </div>

                        <div
                          class="field-box"
                          role="group"
                          aria-labelledby="visible-to-students-label"
                        >
                          <span class="field-label" id="visible-to-students-label">
                            {{ 'courses.cohortForm.visibility' | t }}
                          </span>
                          <generic-switch
                            [label]="'courses.cohortForm.visibilityStudents' | t"
                            [disabled]="submitting()"
                            [checked]="visibility() === 'PUBLIC'"
                            (checkedChange)="onVisibleToStudentsChange($event)"
                          />
                        </div>
                      </div>

                      <!-- Tags / Etiquetas -->
                      <generic-input
                        [label]="'courses.cohortForm.tags' | t"
                        [placeholder]="'courses.cohortForm.tagsPlaceholder' | t"
                        [maxlength]="tagsMaxLength"
                        [hint]="tagsHint()"
                        [error]="tagsError()"
                        [disabled]="submitting()"
                        [(value)]="tags"
                      />

                      <!-- Integración GitHub -->
                      <generic-input
                        [label]="'courses.cohortForm.gitOrg' | t"
                        [placeholder]="
                          'courses.cohortForm.gitOrgPlaceholder' | t: { year: exampleYear() }
                        "
                        [maxlength]="gitOrganizationMaxLength"
                        [hint]="gitOrgHint()"
                        [error]="gitOrgError()"
                        [disabled]="submitting()"
                        [(value)]="gitOrganization"
                      />
                    </div>
                  </generic-disclosure>
                }
              }
            </div>
          }

          <!-- PASO 1: Período, Modalidad y Horarios -->
          @if (currentStep() === 1) {
            <div class="step-content">
              @if (creationMode() !== 'CLONE') {
                <div class="grid-2">
                  <generic-date-field
                    [label]="'courses.cohortForm.startDate' | t"
                    [placeholder]="'common.dateField.placeholder' | t"
                    [pickerLabel]="'common.dateField.picker' | t"
                    [previousMonthLabel]="'common.dateField.previousMonth' | t"
                    [nextMonthLabel]="'common.dateField.nextMonth' | t"
                    [invalidLabel]="'common.dateField.invalid' | t"
                    [error]="startDateError()"
                    [min]="todayIso"
                    [disabled]="submitting()"
                    [value]="startDate()"
                    (valueChange)="onStartDate($event)"
                  />

                  <generic-date-field
                    [label]="'courses.cohortForm.endDate' | t"
                    [placeholder]="'common.dateField.placeholder' | t"
                    [pickerLabel]="'common.dateField.picker' | t"
                    [previousMonthLabel]="'common.dateField.previousMonth' | t"
                    [nextMonthLabel]="'common.dateField.nextMonth' | t"
                    [invalidLabel]="'common.dateField.invalid' | t"
                    [error]="endDateError()"
                    [min]="startDate() || todayIso"
                    [disabled]="submitting()"
                    [value]="endDate()"
                    (valueChange)="onEndDate($event)"
                  />
                </div>

                <div class="field-box">
                  <span class="field-label" aria-hidden="true">
                    {{ 'courses.cohortForm.modalityLabel' | t }}
                  </span>
                  <generic-segmented
                    fullWidth
                    [label]="'courses.cohortForm.modalityLabel' | t"
                    [options]="modalityOptions()"
                    [value]="modality()"
                    (valueChange)="onModalityChange($event)"
                  />
                </div>

                <div class="field-box">
                  <span class="field-label" aria-hidden="true">
                    {{ 'courses.cohortForm.classDays' | t }}
                  </span>
                  <generic-filter-chips
                    [multiple]="true"
                    appearance="pill"
                    [label]="'courses.cohortForm.classDays' | t"
                    [options]="classDayOptions()"
                    [disabled]="submitting()"
                    [(value)]="classDays"
                  />
                </div>

                <div class="grid-3">
                  <generic-time-field
                    [label]="'courses.cohortForm.startTime' | t"
                    [disabled]="submitting()"
                    [(value)]="startTime"
                  />

                  <generic-time-field
                    [label]="'courses.cohortForm.endTime' | t"
                    [disabled]="submitting()"
                    [(value)]="endTime"
                  />

                  <generic-input
                    [label]="'courses.cohortForm.maxStudentsCompact' | t"
                    type="number"
                    inputmode="numeric"
                    [min]="1"
                    [max]="maxStudentsLimit"
                    [step]="1"
                    [placeholder]="'courses.cohortForm.maxStudentsCompactPlaceholder' | t"
                    [error]="maxStudentsError()"
                    [disabled]="submitting()"
                    [(value)]="maxStudents"
                  />
                </div>

                <generic-input
                  [label]="'courses.cohortForm.classroom' | t"
                  [placeholder]="'courses.cohortForm.classroomPlaceholder' | t"
                  [maxlength]="classroomMaxLength"
                  [hint]="classroom().length > 0 ? classroomHint() : ''"
                  [error]="classroomError()"
                  [disabled]="submitting()"
                  [(value)]="classroom"
                />

                <!-- The enrollment window is optional: closed, its line says what is set. -->
                <generic-disclosure
                  density="compact"
                  [title]="'courses.cohortForm.enrollmentTitle' | t"
                  [summary]="enrollmentSummary()"
                  [(open)]="enrollmentOpen"
                >
                  <div class="grid-2">
                    <generic-input
                      [label]="'courses.cohortForm.enrollmentStart' | t"
                      type="date"
                      [disabled]="submitting()"
                      [(value)]="enrollmentStartDate"
                    />

                    <generic-input
                      [label]="'courses.cohortForm.enrollmentDeadline' | t"
                      type="date"
                      [min]="enrollmentStartDate() || todayIso"
                      [error]="enrollmentDeadlineError()"
                      [disabled]="submitting()"
                      [(value)]="enrollmentDeadline"
                    />
                  </div>
                </generic-disclosure>

                <!-- Summary of the course to create: what it is, when it is held, who teaches it. -->
                <div class="card-box summary-card">
                  <h3 class="summary-title">{{ 'courses.cohortForm.summaryTitle' | t }}</h3>
                  @for (line of summaryLines(); track $index) {
                    <p class="summary-line">{{ line }}</p>
                  }
                </div>
              } @else {
                <div class="clone-date-fields">
                  <div class="grid-2">
                    <generic-date-field
                      [label]="'courses.cohortForm.startDate' | t"
                      [placeholder]="'common.dateField.placeholder' | t"
                      [pickerLabel]="'common.dateField.picker' | t"
                      [previousMonthLabel]="'common.dateField.previousMonth' | t"
                      [nextMonthLabel]="'common.dateField.nextMonth' | t"
                      [invalidLabel]="'common.dateField.invalid' | t"
                      [hint]="'courses.cohortForm.startDateHint' | t"
                      [error]="startDateError()"
                      [min]="todayIso"
                      [disabled]="submitting()"
                      [value]="startDate()"
                      (valueChange)="onStartDate($event)"
                    />
                    <generic-date-field
                      [label]="'courses.cohortForm.endDate' | t"
                      [placeholder]="'common.dateField.placeholder' | t"
                      [pickerLabel]="'common.dateField.picker' | t"
                      [previousMonthLabel]="'common.dateField.previousMonth' | t"
                      [nextMonthLabel]="'common.dateField.nextMonth' | t"
                      [invalidLabel]="'common.dateField.invalid' | t"
                      [hint]="'courses.cohortForm.endDateHint' | t"
                      [error]="endDateError()"
                      [min]="startDate() || todayIso"
                      [disabled]="submitting()"
                      [value]="endDate()"
                      (valueChange)="onEndDate($event)"
                    />
                  </div>
                  <div class="card-box">
                    <h3 class="summary-title">{{ 'courses.cohortForm.cloneSummaryTitle' | t }}</h3>
                    <div class="grid-gap">
                      <div class="flex-between summary-row">
                        <span class="summary-key">{{ 'courses.cohortForm.summary.name' | t }}</span>
                        <span class="summary-val">{{ cohortName() }}</span>
                      </div>
                      <div class="flex-between summary-row">
                        <span class="summary-key">
                          {{ 'courses.cohortForm.summary.inheritsFrom' | t }}
                        </span>
                        <span class="summary-val">{{ selectedOriginCohortName() }}</span>
                      </div>
                      <div class="flex-between summary-row">
                        <span class="summary-key">
                          {{ 'courses.cohortForm.summary.courseBase' | t }}
                        </span>
                        <span class="summary-val">{{ inheritedCourseBaseName() }}</span>
                      </div>
                      <div class="flex-between summary-row">
                        <span class="summary-key">
                          {{ 'courses.cohortForm.summary.inherits' | t }}
                        </span>
                        <span class="summary-val">{{ inheritedItemsSummary() }}</span>
                      </div>
                      @if (gitOrganization().trim()) {
                        <div class="flex-between summary-row">
                          <span class="summary-key">
                            {{ 'courses.cohortForm.summary.github' | t }}
                          </span>
                          <span class="summary-val">{{ gitOrganization() }}</span>
                        </div>
                      }
                    </div>
                  </div>
                </div>
              }
            </div>
          }

          <!-- PASO 2: Matrícula y Resumen -->
          <!-- STEP 3 (imports only): read-only content of the document, checked by the server -->
          @if (currentStep() === 2 && importedDocument(); as doc) {
            <div class="step-content import-content">
              <p class="import-lead">{{ 'courses.import.ui.content.description' | t }}</p>

              @switch (importCheck().status) {
                @case ('checking') {
                  <p class="import-check" role="status">
                    {{ 'courses.import.ui.content.validating' | t }}
                  </p>
                }
                @case ('valid') {
                  <generic-callout
                    tone="success"
                    [title]="'courses.import.ui.content.validTitle' | t"
                  >
                    <p>{{ 'courses.import.ui.content.validOk' | t }}</p>
                  </generic-callout>
                }
                @case ('invalid') {
                  <generic-callout
                    tone="danger"
                    [title]="'courses.import.ui.content.issuesTitle' | t"
                  >
                    <ul
                      class="import-issues"
                      [attr.aria-label]="'courses.import.ui.content.issuesTitle' | t"
                    >
                      @for (issue of serverIssueRows(); track $index) {
                        <li class="import-issue">
                          <code class="import-issue-path">{{ issue.path }}</code>
                          <span class="import-issue-message">{{ issue.message }}</span>
                          @if (issue.detail) {
                            <span class="import-issue-detail">
                              {{
                                'courses.import.ui.content.serverDetail'
                                  | t: { message: issue.detail }
                              }}
                            </span>
                          }
                        </li>
                      }
                    </ul>
                    <p>{{ 'courses.import.ui.content.blocked' | t }}</p>
                  </generic-callout>
                }
                @case ('unavailable') {
                  <generic-callout
                    tone="warning"
                    [title]="'courses.import.ui.content.unavailableTitle' | t"
                  >
                    <p>{{ unavailableMessageKey() | t }}</p>
                    <generic-button
                      action
                      type="button"
                      variant="ghost"
                      size="sm"
                      (click)="checkImport()"
                    >
                      {{ 'common.actions.retry' | t }}
                    </generic-button>
                  </generic-callout>
                }
              }

              <h4 class="import-title">
                {{ 'courses.import.ui.content.unitsTitle' | t: { count: doc.units.length } }}
              </h4>
              @if (doc.units.length === 0) {
                <p class="import-text">{{ 'courses.import.ui.content.noUnits' | t }}</p>
              }
              @for (unit of doc.units; track unit.ref; let first = $first) {
                <generic-disclosure
                  [title]="unit.name"
                  [summary]="unitSummary(unit)"
                  [open]="first"
                >
                  @if (unit.description) {
                    <p class="import-text">{{ unit.description }}</p>
                  }
                  @if (!unit.isVisible) {
                    <p class="import-text">{{ 'courses.import.ui.content.hiddenUnit' | t }}</p>
                  }

                  @if (unit.materials.length + unit.pendingFiles.length > 0) {
                    <h5 class="import-subtitle">
                      {{ 'courses.import.ui.content.unitContent' | t }}
                    </h5>
                    <ul class="import-tree import-nested">
                      @for (material of unit.materials; track material.ref) {
                        <li class="import-item">
                          <span class="import-line">
                            {{ 'courses.import.ui.content.materialType.' + material.type | t }}:
                            <span class="import-item-title">{{ material.title }}</span>
                          </span>
                          <span class="import-sub" [title]="material.url">
                            {{ material.url }}
                          </span>
                        </li>
                      }
                      @for (file of unit.pendingFiles; track file.name) {
                        <li class="import-item">
                          <span class="import-line">
                            {{ 'courses.import.ui.content.pendingFile' | t }}:
                            <span class="import-item-title">{{ file.name }}</span>
                          </span>
                        </li>
                      }
                    </ul>
                  }

                  @if (unit.sections.length > 0) {
                    <h5 class="import-subtitle">{{ 'courses.import.ui.content.sections' | t }}</h5>
                    <ul class="import-tree">
                      @for (section of unit.sections; track section.ref) {
                        <li>
                          <div class="import-section-head">
                            <span class="import-name">{{ section.name }}</span>
                            <generic-badge tone="neutral" size="sm">
                              {{
                                (section.isVisible
                                  ? 'courses.import.ui.content.visible'
                                  : 'courses.import.ui.content.hidden'
                                ) | t
                              }}
                            </generic-badge>
                          </div>
                          @if (
                            section.materials.length +
                              section.quizzes.length +
                              section.pendingFiles.length >
                            0
                          ) {
                            <ul class="import-tree import-nested">
                              @for (material of section.materials; track material.ref) {
                                <li class="import-item">
                                  <span class="import-line">
                                    {{
                                      'courses.import.ui.content.materialType.' + material.type | t
                                    }}:
                                    <span class="import-item-title">{{ material.title }}</span>
                                  </span>
                                  <span class="import-sub" [title]="material.url">
                                    {{ material.url }}
                                  </span>
                                </li>
                              }
                              @for (quiz of section.quizzes; track quiz.ref) {
                                <li class="import-item">
                                  <span class="import-line">
                                    {{ 'courses.import.ui.content.quiz' | t }}:
                                    <span class="import-item-title">{{ quiz.title }}</span>
                                  </span>
                                  <span class="import-sub">
                                    {{
                                      'courses.import.ui.content.questionCount'
                                        | t: { count: quiz.questions.length }
                                    }}
                                  </span>
                                </li>
                              }
                              @for (file of section.pendingFiles; track file.name) {
                                <li class="import-item">
                                  <span class="import-line">
                                    {{ 'courses.import.ui.content.pendingFile' | t }}:
                                    <span class="import-item-title">{{ file.name }}</span>
                                  </span>
                                </li>
                              }
                            </ul>
                          }
                        </li>
                      }
                    </ul>
                  }

                  @if (unit.challenges.length > 0) {
                    <h5 class="import-subtitle">
                      {{ 'courses.import.ui.content.challenges' | t }}
                    </h5>
                    <ul class="import-tree">
                      @for (challenge of unit.challenges; track challenge.ref) {
                        <li>
                          <span class="import-kind">
                            {{
                              (challenge.type === 'PRACTICAL'
                                ? 'courses.import.ui.content.challengeKind.PRACTICAL'
                                : 'courses.import.ui.content.challengeKind.THEORETICAL'
                              ) | t
                            }}
                          </span>
                          {{ challenge.title }}
                          ·
                          {{ 'courses.import.ui.content.difficulty.' + challenge.difficulty | t }}
                          ·
                          @if (challenge.type === 'THEORETICAL') {
                            {{
                              'courses.import.ui.content.questionCount'
                                | t: { count: challenge.questions.length }
                            }}
                          } @else {
                            {{ challenge.language }}
                          }
                        </li>
                      }
                    </ul>
                  }
                </generic-disclosure>
              }

              <h4 class="import-title">{{ 'courses.import.ui.content.aiTitle' | t }}</h4>
              <ul class="import-tree">
                <li>
                  {{
                    (doc.cohort.aiEnabled
                      ? 'courses.import.ui.content.aiOn'
                      : 'courses.import.ui.content.aiOff'
                    ) | t
                  }}
                </li>
              </ul>

              @if (importHasChallenges()) {
                <h4 class="import-title" id="import-publish-label">
                  {{ 'courses.import.ui.content.publishTitle' | t }}
                </h4>
                <generic-switch
                  [label]="'courses.import.ui.content.publishSwitch' | t"
                  aria-labelledby="import-publish-label"
                  [disabled]="submitting()"
                  [(checked)]="publishImportedChallenges"
                />
                <p class="import-sub">{{ 'courses.import.ui.content.publishHint' | t }}</p>
              }
            </div>
          }

          <!-- Botones de Acción -->
          @if (
            creationMode() === 'CLONE' && submitting() && cloneQuestionsProgress();
            as progress
          ) {
            <div class="clone-progress" role="status" aria-live="polite">
              <p>
                {{
                  'courses.cohortForm.cloneQuestionsProgress'
                    | t: { completed: progress.completed, total: progress.total }
                }}
              </p>
              <generic-progress
                [value]="progress.completed"
                [max]="progress.total"
                [label]="'courses.cohortForm.cloneQuestionsProgressLabel' | t"
                [showValue]="true"
                size="sm"
              />
            </div>
          }
        </div>

        <div footer class="modal-actions">
          <!-- Standard footer: Cancel (red) on the left; Back then Next/Confirm on the right. -->
          <generic-button
            class="cancel-action"
            type="button"
            variant="ghost"
            [destructive]="true"
            [disabled]="submitting()"
            (click)="cancelled.emit()"
          >
            {{ 'courses.common.cancel' | t }}
          </generic-button>

          @if (currentStep() > 0) {
            <generic-button
              type="button"
              variant="secondary"
              [disabled]="submitting()"
              (click)="onCancelOrBack()"
            >
              {{ 'courses.cohortForm.previous' | t }}
            </generic-button>
          }

          @if (currentStep() < steps().length - 1) {
            <generic-button
              type="button"
              variant="primary"
              [disabled]="
                submitting() ||
                (currentStep() === 0 && creationMode() === 'IMPORT' && !importedDocument())
              "
              (click)="nextStep()"
            >
              {{ 'courses.cohortForm.next' | t }}
            </generic-button>
          } @else {
            <generic-button
              type="submit"
              variant="primary"
              [disabled]="
                submitting() ||
                importCheck().status === 'checking' ||
                importCheck().status === 'invalid' ||
                importBlocked() ||
                (creationMode() === 'IMPORT' && !importedDocument()) ||
                (creationMode() !== 'CLONE' &&
                  courseBases().length === 0 &&
                  !importCreatesSubject()) ||
                (creationMode() === 'CLONE' &&
                  (originRoadmapLoading() || !!originRoadmapError() || !originRoadmap())) ||
                (creationMode() === 'CLONE' && originQuestionsLoading())
              "
            >
              {{
                (submitting()
                  ? 'courses.cohortForm.processing'
                  : creationMode() === 'CLONE'
                    ? 'courses.cohortForm.confirmClone'
                    : 'courses.cohortForm.confirmCreate'
                ) | t
              }}
            </generic-button>
          }
        </div>
      </generic-drawer>
    </form>
  `,
  styles: `
    :host {
      display: block;
      --line: 1px solid var(--border-subtle);
    }
    .stepper-header {
      margin-bottom: 0.75rem;
      padding-bottom: 0.75rem;
      border-bottom: var(--line);
    }
    .modal-form,
    .step-content,
    .grid-gap {
      display: grid;
      gap: 0.75rem;
    }
    .step-content {
      min-height: 17rem;
      /* Without this the grid rows stretch to fill min-height: the segmented control and the
         import card balloon whenever a step has little content. */
      align-content: start;
    }
    /* TODO(ui-kit#429): drop this ::ng-deep once GenericSegmented centers the label of its
       fullWidth options and separates them (the kit buttons are inline-flex without
       justify-content and the group has no dividers). */
    generic-segmented ::ng-deep .tpi-seg button {
      justify-content: center;
    }
    generic-segmented ::ng-deep .tpi-seg button + button {
      border-inline-start: 1px solid var(--border-subtle);
    }
    .descriptions {
      display: grid;
      gap: 0.4rem;
    }
    .grid-2,
    .grid-3 {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 0.5rem;
    }
    .grid-3 {
      grid-template-columns: repeat(3, 1fr);
    }
    .card-box {
      min-width: 0;
      margin: 0;
      padding: 0.75rem;
      border: var(--line);
      border-radius: 4px;
      background: var(--bg-surface);
    }
    fieldset.inheritance-options {
      min-width: 0;
      margin: 0;
      padding: 0.5rem 0 0;
      border: 0;
    }
    legend {
      padding: 0;
    }
    .card-box,
    .inheritance-options {
      display: grid;
      gap: 0.35rem;
    }
    .card-box.clone {
      background: color-mix(in srgb, var(--tpi-primary) 5%, transparent);
      border-radius: 6px;
      gap: 0.5rem;
    }
    .card-box.import-prompt {
      display: grid;
      place-items: center;
      padding: var(--space-4);
      border: 1px dashed var(--tpi-border);
      border-radius: 6px;
      background: color-mix(in srgb, var(--tpi-primary) 3%, var(--bg-surface));
      text-align: center;
      gap: var(--space-2);
    }
    .import-prompt-text {
      display: grid;
      gap: var(--space-1);
    }
    .inheritance-panel {
      gap: 0.65rem;
      border-color: color-mix(in srgb, var(--tpi-primary) 24%, var(--tpi-border));
    }
    .settings-panel {
      background: color-mix(in srgb, var(--tpi-primary) 4%, var(--bg-surface));
    }
    .content-panel {
      background: color-mix(in srgb, var(--tpi-text-secondary) 5%, var(--bg-surface));
    }
    .content-inheritance-options {
      padding-top: 0;
    }
    .clone-content-picker {
      display: grid;
      gap: var(--space-2);
    }
    .clone-content-picker {
      padding-top: var(--space-2);
      /* Section and material names can be one long word: break it instead of overflowing the
         drawer. The rule is inherited, so it also reaches the section titles of the kit. */
      overflow-wrap: anywhere;
    }
    .clone-section-choice {
      display: block;
    }
    .clone-section-toggle {
      display: block;
      width: 2rem;
      overflow: hidden;
      white-space: nowrap;
    }
    .clone-section-content-grid {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: var(--space-2) var(--space-4);
    }
    .clone-content-item {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      min-width: 0;
    }
    .clone-content-item generic-checkbox {
      min-width: 0;
    }
    .clone-content-item generic-badge {
      flex: none;
    }
    .clone-question-toolbar {
      display: grid;
      grid-template-columns: minmax(0, 1.5fr) minmax(0, 1fr);
      align-items: center;
      gap: var(--space-3);
      padding-block: var(--space-3);
      border-bottom: 1px solid var(--tpi-border);
    }
    .clone-question-toolbar generic-search-field,
    .clone-question-toolbar generic-select {
      min-width: 0;
    }
    .clone-question-filter-hint {
      grid-column: 1 / -1;
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }
    .clone-question-no-results {
      margin: 0;
      padding-block: var(--space-4);
      color: var(--tpi-text-secondary);
    }
    .clone-question-picker {
      display: grid;
    }
    .clone-question-row {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-3);
      min-width: 0;
      padding-block: var(--space-2);
      border-bottom: 1px solid var(--tpi-border);
    }
    .clone-question-row generic-checkbox {
      min-width: 0;
    }
    .clone-question-row generic-badge {
      flex: none;
    }
    .clone-question-pagination {
      display: block;
      padding-top: var(--space-4);
    }
    @media (max-width: 38rem) {
      .clone-question-toolbar {
        grid-template-columns: minmax(0, 1fr);
      }
      .clone-question-filter-hint {
        grid-column: 1;
      }
      .clone-question-row {
        flex-wrap: wrap;
      }
    }
    .inheritance-panel-heading {
      display: grid;
      gap: 0.2rem;
      margin-bottom: 0.25rem;
    }
    /* The new subject action sits beside the picker's control, under its label. */
    .subject-input-row {
      display: flex;
      align-items: flex-start;
      gap: var(--space-2);
    }
    .subject-input-row generic-button {
      margin-top: 1.5rem;
      white-space: nowrap;
      flex-shrink: 0;
    }
    .subject-picker {
      flex: 1;
      min-width: 0;
    }
    /* A field never widens the step past the drawer. */
    .step-content > * {
      min-width: 0;
    }
    .flex-between {
      display: flex;
      align-items: center;
      justify-content: space-between;
    }
    /* The footer slot of the drawer stays below its scrolling body: the buttons are always in view.
       The kit's footer already brings the divider, the padding and the right alignment. */
    .modal-actions {
      display: flex;
      align-items: center;
      gap: 0.75rem;
      width: 100%;
    }
    .modal-actions .cancel-action {
      margin-inline-end: auto;
    }
    /* The form only groups the drawer for submitting; it must not draw a box of its own. */
    .cohort-form {
      display: contents;
    }
    .clone-progress {
      margin-block: 0.75rem;
    }
    .clone-progress p {
      margin: 0 0 0.5rem;
    }
    .assigned-chips-container {
      flex-wrap: wrap;
    }
    .assigned-chips-container,
    .color-select-row {
      display: flex;
      gap: 0.5rem;
    }
    .assigned-chips-container {
      align-items: center;
    }
    .add-self {
      justify-self: start;
    }
    /* Subject and name share a row; the subject's "new subject" action hangs under its picker, so
       the columns align at the top instead of stretching. */
    .course-identity {
      align-items: start;
    }
    .advanced-fields {
      padding-block: 0.25rem;
    }
    /* The summary of a new course is three lines, not a table: it must not push the buttons off
       the screen. */
    .summary-card {
      gap: 0.25rem;
      padding-block: 0.5rem;
    }
    .summary-line {
      margin: 0;
      font-size: 0.85rem;
      color: var(--text-primary);
      overflow-wrap: anywhere;
    }
    .color-select-row {
      align-items: flex-end;
    }
    .swatch {
      width: 2rem;
      height: 2rem;
      flex-shrink: 0;
      border-radius: 50%;
      border: var(--line);
      margin-bottom: 0.25rem;
    }
    .summary-title {
      margin: 0;
      font:
        0.95rem var(--font-arcade),
        sans-serif;
      color: var(--accent-gold);
    }
    .summary-row {
      font-size: 0.85rem;
      min-width: 0;
      align-items: flex-start;
      gap: 0.75rem;
    }
    .summary-key {
      flex-shrink: 0;
    }
    .summary-key,
    .inheritance-help,
    .no-prof-hint {
      color: var(--tpi-text-secondary);
      font-size: 0.75rem;
    }
    .summary-val {
      color: var(--text-primary);
      font-weight: 600;
      text-align: right;
      min-width: 0;
      overflow-wrap: anywhere;
    }
    .field-label {
      display: block;
      font:
        600 0.85rem var(--font-arcade),
        sans-serif;
      margin-bottom: 0.25rem;
    }
    .clone-options-title {
      margin: 0;
      font-size: 0.85rem;
      min-width: 0;
      align-items: flex-start;
      gap: 0.75rem;
      font-weight: 600;
    }
    .inheritance-subtitle {
      color: var(--text-primary);
      font-size: 0.75rem;
      font-weight: 600;
    }
    .clone-options-title,
    .summary-val-cloned {
      color: var(--tpi-primary);
    }
    .no-prof-hint {
      font-size: 0.8rem;
      font-style: italic;
    }
    .error-msg {
      font-size: 0.75rem;
      color: var(--tpi-danger);
    }
    .visually-hidden {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }
    /* Same foot as GenericTextarea (hint on the left, count on the right); the kit styles
       .tpi-hint only inside a .tpi-field, hence the wrapper. */
    .name-foot {
      margin-top: var(--space-1);
    }
    .name-foot .foot {
      display: flex;
      justify-content: space-between;
      gap: var(--space-3);
    }
    .name-foot .tpi-messages {
      flex: 1;
      min-width: 0;
      overflow-wrap: anywhere;
    }
    .name-foot .count {
      flex-shrink: 0;
      margin-left: auto;
    }
    @media (max-width: 36rem) {
      .grid-2,
      .grid-3,
      .modality-pills,
      .clone-section-content-grid {
        grid-template-columns: 1fr;
      }
      .subject-input-row {
        flex-direction: column;
        align-items: stretch;
      }
      .subject-input-row generic-button {
        margin-top: 0;
      }
    }

    /* Course import, content step: server issues, path above its message. */
    .import-issue {
      display: flex;
      flex-direction: column;
      align-items: flex-start;
      gap: var(--space-1);
    }
    .import-issue + .import-issue {
      margin-top: var(--space-2);
    }
    .import-issue-path {
      max-width: 100%;
      overflow-wrap: anywhere;
      padding: 0.1em 0.4em;
      border-radius: var(--radius-card);
      background: var(--bg-surface-alt, var(--tpi-surface));
      font-family: inherit;
    }
    .import-issue-message {
      overflow-wrap: anywhere;
    }
    .import-issue-detail {
      overflow-wrap: anywhere;
      font-size: var(--fs-small);
      color: var(--tpi-text-secondary);
    }

    /* Course import, content step: the document read as a tree (unit, section, items). */
    .import-lead,
    .import-text {
      margin: 0;
      font-size: var(--fs-small);
      color: var(--tpi-text-secondary);
    }
    .import-title,
    .import-subtitle {
      margin: 0;
      font-weight: 600;
      color: var(--tpi-text);
    }
    .import-subtitle {
      font-size: var(--fs-small);
    }
    .import-tree {
      margin: 0;
      padding: 0;
      list-style: none;
      display: flex;
      flex-direction: column;
      gap: var(--space-2);
      font-size: var(--fs-small);
      color: var(--tpi-text);
    }
    .import-section-head {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2);
    }
    .import-name,
    .import-kind,
    .import-item-title {
      font-weight: 600;
    }
    .import-nested {
      margin-block-start: var(--space-1);
      padding-inline-start: var(--space-3);
      border-inline-start: 2px solid var(--tpi-border);
    }
    .import-item {
      display: flex;
      flex-direction: column;
      min-width: 0;
    }
    .import-line {
      overflow-wrap: anywhere;
    }
    .import-sub {
      min-width: 0;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      font-size: var(--fs-micro, var(--fs-small));
      color: var(--tpi-text-secondary);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseCohortFormModalComponent {
  private readonly authService = inject(AuthService, { optional: true });
  private readonly i18n = inject(I18nPort);

  readonly title = input<string>('');
  readonly initialCohort = input<CourseCohortItem | null>(null);
  readonly cloneOriginCohort = input<CourseCohortItem | null>(null);
  readonly existingCohorts = input<CourseCohortItem[]>([]);
  readonly originRoadmap = input<Roadmap | null>(null);
  readonly originMaterials = input<CourseContent[]>([]);
  readonly originRoadmapLoading = input(false);
  readonly originRoadmapError = input('');
  readonly originQuestions = input<TheoryItemSummary[]>([]);
  readonly originQuestionsLoading = input(false);
  readonly originQuestionsError = input('');
  readonly cloneQuestionsProgress = input<{
    readonly completed: number;
    readonly total: number;
  } | null>(null);
  readonly courseBases = input<CourseBaseResponse[]>([]);
  readonly professors = input<ProfessorOption[]>([]);
  readonly initialCourseBaseId = input<string>('');
  readonly submitting = input(false);
  readonly requestError = input('');
  private readonly requestErrorCallout = viewChild('requestErrorCallout', { read: ElementRef });
  /** Why part of the form's options could not be loaded; the form stays usable without them. */
  readonly loadError = input('');
  /** True when the backend rejected the last submit because the course name is taken. */
  readonly nameConflict = input(false);
  /** Shows the "new subject" action next to the subject picker; the parent opens the subject form. */
  readonly canCreateCourseBase = input(false);
  readonly createCourseBaseRequested = output<void>();
  /** The user asked to load the options of `loadError` again. */
  readonly loadRetried = output<void>();
  readonly submitted = output<CreateCourseCohortRequest>();
  /** A new course created from an imported document: the host runs the whole import. */
  readonly importSubmitted = output<CourseImportSubmission>();
  readonly cloneSubmitted = output<{
    originCohortId: string;
    payload: CloneCourseCohortRequest;
    selection?: CloneCourseContentSelection;
  }>();
  readonly originCohortSelected = output<string>();
  readonly cancelled = output<void>();

  readonly creationMode = signal<'NEW' | 'CLONE' | 'IMPORT'>('NEW');

  // Clonación
  readonly selectedOriginCohortId = signal('');
  /** What the user types in the origin picker; it searches the name and the subject. */
  readonly originCohortSearch = signal('');
  readonly cohortName = signal('');
  /** Course base picked in "new" mode, kept aside while the clone mode shows the origin's one. */
  private newModeCourseBaseId = '';
  /** Last automatic clone name, to tell it apart from a name the user typed. */
  private lastSuggestedCloneName = '';
  private autoAssignedProfessor = false;
  /** The only subject there is was already picked for the user. */
  private soleSubjectPicked = false;
  private scheduleDefaultsApplied = false;
  readonly inheritSettings = signal(true);
  readonly settingsInheritanceMode = signal<'ALL' | 'CUSTOM'>('ALL');
  readonly inheritModality = signal(true);
  readonly inheritSchedule = signal(true);
  readonly inheritCapacity = signal(true);
  readonly inheritDescription = signal(true);
  readonly inheritColor = signal(true);
  readonly inheritTags = signal(true);
  readonly inheritVisibility = signal(true);
  readonly inheritProfessors = signal(true);
  readonly inheritSections = signal(true);
  readonly inheritMaterials = signal(true);
  readonly inheritRestrictions = signal(true);
  readonly selectedCloneSectionIds = signal<ReadonlySet<string>>(new Set());
  readonly selectedCloneMaterialIds = signal<ReadonlySet<string>>(new Set());
  readonly selectedCloneActivityIds = signal<ReadonlySet<string>>(new Set());
  readonly selectedCloneQuestionIds = signal<ReadonlySet<number>>(new Set());
  readonly cloneQuestionSearch = signal('');
  readonly cloneQuestionType = signal('');
  readonly cloneQuestionPage = signal(0);
  readonly cloneQuestionPageSize = signal(6);
  readonly cloneQuestionPageSizeOptions = [6, 12, 24];
  readonly cloneQuestionTypeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const types = [...new Set(this.originQuestions().map(question => question.type))];
    return [
      { value: '', label: this.i18n.t('courses.cohortForm.cloneQuestionsAllTypes') },
      ...types.map(type => ({ value: type, label: this.questionTypeLabel(type) })),
    ];
  });
  readonly filteredCloneQuestions = computed(() => {
    const search = foldText(this.cloneQuestionSearch());
    const type = this.cloneQuestionType();
    return this.originQuestions().filter(
      question =>
        (!type || question.type === type) &&
        (!search || foldText(question.statement).includes(search)),
    );
  });
  readonly pagedCloneQuestions = computed(() => {
    const first = this.cloneQuestionPage() * this.cloneQuestionPageSize();
    return this.filteredCloneQuestions().slice(first, first + this.cloneQuestionPageSize());
  });

  onCloneQuestionPageSizeChange(newSize: number): void {
    this.cloneQuestionPageSize.set(newSize);
    this.cloneQuestionPage.set(0);
  }
  readonly isCloneContentDisclosureOpen = signal(true);
  readonly isCloneQuestionsDisclosureOpen = signal(false);
  readonly openCloneSections = signal<Readonly<Record<string, boolean>>>({});
  readonly cloneSections = computed(() => {
    const roadmap = this.originRoadmap();
    return roadmap ? withSubsections(roadmap.sections) : [];
  });

  /** The signal of each setting the user can inherit one by one. */
  private readonly inheritedSetting: Readonly<Record<InheritableSetting, WritableSignal<boolean>>> =
    {
      modality: this.inheritModality,
      schedule: this.inheritSchedule,
      capacity: this.inheritCapacity,
      description: this.inheritDescription,
      color: this.inheritColor,
      tags: this.inheritTags,
      visibility: this.inheritVisibility,
    };
  readonly inheritableSettings = INHERITABLE_SETTINGS;

  readonly modalTitle = computed(() => {
    if (this.title()) return this.title();
    this.i18n.lang();
    if (this.creationMode() === 'CLONE') return this.i18n.t('courses.cohortForm.titles.clone');
    return this.i18n.t(
      this.initialCohort() ? 'courses.cohortForm.titles.edit' : 'courses.cohortForm.titles.create',
    );
  });

  /**
   * One polite region for the date errors, said together when they change: an alert per field
   * would interrupt on every date the person picks. The pickers and the enrollment fields
   * announce their own errors.
   */
  readonly errorSummary = computed(() =>
    [
      this.startDateError(),
      this.endDateError(),
      this.canEnableAi() ? '' : this.i18n.t('courses.cohortForm.aiBlocked'),
    ]
      .filter(message => message !== '')
      .join(' '),
  );

  readonly cohortNameError = computed(() => {
    if (this.creationMode() !== 'CLONE') return '';
    if (!this.hasSubmitted() && this.currentStep() === 0) return '';
    this.i18n.lang();
    return this.cohortName().trim() ? '' : this.i18n.t('courses.cohortForm.errors.cloneName');
  });

  readonly steps = computed<GenericStep[]>(() => {
    this.i18n.lang();
    return this.creationMode() === 'CLONE'
      ? [
          { id: 'basics', label: this.i18n.t('courses.cohortForm.steps.cloneBasics') },
          { id: 'schedule', label: this.i18n.t('courses.cohortForm.steps.cloneSchedule') },
        ]
      : [
          { id: 'basics', label: this.i18n.t('courses.cohortForm.steps.basics') },
          { id: 'schedule', label: this.i18n.t('courses.cohortForm.steps.scheduleCapacity') },
          // Only a course created from an imported document shows what it will contain.
          ...(this.importedDocument()
            ? [{ id: CONTENT_STEP_ID, label: this.i18n.t('courses.cohortForm.steps.content') }]
            : []),
        ];
  });

  readonly currentStep = signal(0);

  // Paso 0: Curso y Docentes
  readonly courseBaseId = signal('');
  readonly assignedProfessors = signal<ProfessorOption[]>([]);
  /** What the user types in the professor picker; it searches the name and the email. */
  readonly professorSearch = signal('');
  readonly displayName = signal('');
  /** Short description of the course, also kept in the legacy `description` key. */
  readonly description = signal('');
  readonly longDescription = signal('');
  readonly displayNameMaxLength = DISPLAY_NAME_MAX_LENGTH;
  readonly shortDescriptionMaxLength = SHORT_DESCRIPTION_MAX_LENGTH;
  readonly longDescriptionMaxLength = LONG_DESCRIPTION_MAX_LENGTH;
  readonly classroomMaxLength = CLASSROOM_MAX_LENGTH;
  readonly maxStudentsLimit = MAX_STUDENTS_LIMIT;
  readonly gitOrganizationMaxLength = 39;
  readonly tagsMaxLength = COHORT_TAGS_MAX_LENGTH;
  /** Last descriptions copied from the selected course base, to tell them apart from user edits. */
  private lastBaseDescriptions = { short: '', long: '' };
  readonly color = signal('');
  readonly tags = signal('');
  readonly visibility = signal<'PUBLIC' | 'PRIVATE'>('PRIVATE');
  readonly gitOrganization = signal('');

  readonly todayIso = ((): string => {
    const now = new Date();
    const y = now.getFullYear();
    const m = String(now.getMonth() + 1).padStart(2, '0');
    const d = String(now.getDate()).padStart(2, '0');
    return `${y}-${m}-${d}`;
  })();

  // Paso 1: Período y Modalidad
  readonly startDate = signal('');
  readonly endDate = signal('');
  /** What the date fields show (dd/mm/yyyy); follows the ISO dates and keeps partial typing. */
  readonly startDateText = linkedSignal(() => formatDisplayDate(this.startDate()));
  readonly endDateText = linkedSignal(() => formatDisplayDate(this.endDate()));
  /** True while the end date is the start + 4 months suggestion, so a new start moves it too. */
  private endDateSuggested = false;
  readonly modality = signal<CohortModality>('VIRTUAL');
  /** Days of the week with class, as the chips emit them (ISO names in any order). */
  readonly classDays = signal<string[]>([]);
  readonly startTime = signal('');
  readonly endTime = signal('');
  readonly classroom = signal('');

  // Same step as the period: capacity and enrollment window
  readonly enrollmentStartDate = signal('');
  readonly maxStudents = signal('');
  readonly enrollmentDeadline = signal('');
  readonly aiEnabled = signal(true);

  // Course import (new courses only, behind COURSE_JSON_IMPORT_ENABLED). A document fills the
  // fields above; nothing is created until the submit, which emits `importSubmitted`.
  readonly importEnabled = inject(COURSE_JSON_IMPORT_ENABLED);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);
  private importCheckSubscription: Subscription | null = null;
  /** Whether the import drawer is open. The drawer is mounted only while it is open. */
  readonly importOpen = signal(false);
  /** The document the form was filled from; null when the course is typed by hand. */
  readonly importedDocument = signal<CourseImportDocument | null>(null);
  /** Review switch of an import: publish the challenges and enable their nodes. On by default. */
  readonly publishImportedChallenges = signal(true);
  readonly importHasChallenges = computed(
    () => this.importedDocument()?.units.some(unit => unit.challenges.length > 0) ?? false,
  );
  /** Language the teacher wrote each object's keys in, to name the server's paths in their keys. */
  readonly importKeyLanguages = signal<Readonly<Record<string, CourseImportKeyLanguage>>>({});
  /** Files the teacher delivered with the imported document, uploaded once the import stops. */
  readonly importFiles = signal<readonly File[]>([]);
  /** How the document matched the subjects and professors the form offers. */
  readonly importMapping = signal<CourseImportFormMapping | null>(null);
  readonly importCheck = signal<ImportCheck>({ status: 'idle' });
  readonly importEnabledForForm = computed(
    () => this.importEnabled && this.creationMode() === 'IMPORT' && !this.initialCohort(),
  );
  readonly importedSubjectName = computed(() => this.importedDocument()?.subject.name ?? '');
  readonly importFilledCount = computed(() => this.importMapping()?.filledFieldCount ?? 0);

  /** What the teacher still has to review after an import, or '' when nothing does. */
  readonly importReviewText = computed(() => {
    this.i18n.lang();
    const emails = this.importMapping()?.unresolvedProfessorEmails ?? [];
    if (emails.length === 0) return '';
    const items = this.i18n.t('courses.import.ui.modal.unresolvedProfessors', {
      emails: emails.join(', '),
    });
    return this.i18n.t('courses.import.ui.modal.review', { items });
  });

  /** Names of the subjects an ambiguous import could mean, to choose from. */
  readonly importSubjectCandidates = computed(() => {
    const mapping = this.importMapping();
    if (mapping?.subject.kind !== 'multiple') return '';
    const ids = mapping.subject.candidateIds;
    return this.courseBases()
      .filter(base => ids.includes(base.id))
      .map(base => base.name)
      .join(', ');
  });

  /**
   * What the subject step says about the imported subject, null when there is nothing to say:
   * several subjects match (pick one), none matches (created with the course when the user may
   * create it, otherwise pick one). A pick of the user always wins.
   */
  readonly importSubjectNotice = computed<'multiple' | 'create' | 'missing' | null>(() => {
    const mapping = this.importMapping();
    if (!this.importedDocument() || !mapping || this.courseBaseId()) return null;
    if (mapping.subject.kind === 'multiple') return 'multiple';
    if (mapping.subject.kind === 'none') return this.canCreateCourseBase() ? 'create' : 'missing';
    return null;
  });

  /**
   * The subject the course is created with: the course base the user picked (or the import
   * matched), else the document's subject when the import creates it. Null when none is set.
   */
  readonly courseImportSubject = computed<CourseImportSubjectRef | null>(() => {
    const picked = this.courseBaseId();
    if (picked) return { id: picked };
    const doc = this.importedDocument();
    if (doc && this.importMapping()?.subject.kind === 'none' && this.canCreateCourseBase()) {
      return { create: { ...doc.subject } };
    }
    return null;
  });

  readonly importCreatesSubject = computed(() => {
    const subject = this.courseImportSubject();
    return subject !== null && 'create' in subject;
  });

  /** Problems the server found in the imported document, as rows for the content step. */
  readonly serverIssueRows = computed(() => {
    const check = this.importCheck();
    if (check.status !== 'invalid') return [];
    this.i18n.lang();
    const languages = this.importKeyLanguages();
    return check.violations.map(violation => {
      // Import texts are keyed by the code without its COURSE_IMPORT_ prefix; a code without one
      // falls back to the central dictionary of backend codes (errors.byCode). OUT_OF_RANGE picks
      // its text by the bounds the violation carries.
      const code = violation.code.replace(/^COURSE_IMPORT_/, '');
      const importKey = courseImportIssueKey(code, violation.params);
      const key = this.i18n.has(importKey) ? importKey : `errors.byCode.${violation.code}`;
      // The server's own text is never shown as the message, only the agreed text of its code,
      // filled with the params the violation carries. A text still holding a placeholder gets the
      // generic text.
      const agreed = this.i18n.has(key)
        ? this.i18n.t(key, violationParams(violation, languages))
        : '';
      const translated = agreed !== '' && !agreed.includes('{{');
      // The generic code says nothing about the problem: its text is shown with the server's
      // message as a secondary detail (plain text, untranslated).
      const serverMessage = violation.message?.trim() ?? '';
      return {
        path:
          violation.path === ''
            ? this.i18n.t('courses.import.ui.content.rootPath')
            : courseImportServerPath(violation.path, languages),
        message: translated ? agreed : this.i18n.t('courses.import.ui.content.issueUnknown'),
        detail: code === 'INVALID' && serverMessage !== '' ? serverMessage : null,
      };
    });
  });

  readonly selectsReady = signal(false);

  readonly colorOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const current = this.color();
    const options = COHORT_COLOR_OPTIONS.map(option => ({
      ...option,
      label: this.i18n.t(option.label),
    }));
    const known = COHORT_COLOR_OPTIONS.some(option => option.value === current);
    return known || !current
      ? options
      : [
          ...options,
          {
            value: current,
            label: this.i18n.t('courses.options.color.custom', { value: current }),
          },
        ];
  });

  readonly canAddSelf = computed(() => {
    const currentUser = this.authService?.currentUser();
    if (!currentUser) return false;
    const currentId = currentUser.id;
    return !this.assignedProfessors().some(
      p => p.id === currentId || (Boolean(currentUser.email) && p.email === currentUser.email),
    );
  });

  readonly hasSubmitted = signal(false);

  /**
   * Open state of the optional sections. Two-way on purpose: they open when one of their fields
   * has an error, but the person can fold them again, so a failed attempt re-opens them.
   */
  readonly enrollmentOpen = signal(false);
  readonly advancedOpen = signal(false);

  /** Opens the optional sections that hide a field with an error, so a blocked step is explained. */
  private openSectionsWithErrors(): void {
    if (this.enrollmentDeadlineError()) this.enrollmentOpen.set(true);
    if (this.tagsError() || this.gitOrgError()) this.advancedOpen.set(true);
  }

  /** The subjects in alphabetical order; the picker filters them by what the user types. */
  readonly courseBaseOptions = computed<SearchableSelectOption[]>(() =>
    [...this.courseBases()]
      .sort((a, b) => a.name.localeCompare(b.name, 'es', { sensitivity: 'base' }))
      // Searched by its short name and its id too, as the subject search did before the kit picker.
      .map(course => ({
        value: course.id,
        label: course.name,
        keywords: [course.shortName, course.id].filter(Boolean).join(' '),
      })),
  );

  readonly creationModeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    const disabled = this.submitting();
    const options: GenericSegmentedOption[] = [
      { value: 'NEW', label: this.i18n.t('courses.cohortForm.modeNew'), disabled },
    ];
    if (this.existingCohorts().length > 0) {
      options.push({
        value: 'CLONE',
        label: this.i18n.t('courses.cohortForm.modeClone'),
        disabled,
      });
    }
    if (this.importEnabled && !this.initialCohort()) {
      options.push({
        value: 'IMPORT',
        label: this.i18n.t('courses.cohortForm.modeImport'),
        disabled,
      });
    }
    return options;
  });

  readonly settingsInheritanceOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    const disabled = this.submitting();
    return [
      { value: 'ALL', label: this.i18n.t('courses.cohortForm.settingsAll'), disabled },
      { value: 'CUSTOM', label: this.i18n.t('courses.cohortForm.settingsCustom'), disabled },
    ];
  });

  readonly modalityOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    const disabled = this.submitting();
    return MODALITIES.map(value => ({
      value,
      label: this.i18n.t(`courses.modality.${value}`),
      disabled,
    }));
  });

  /** The days of the week a class can be held on, as chips: Monday to Saturday, like the design. */
  readonly classDayOptions = computed<GenericFilterChipOption[]>(() => {
    this.i18n.lang();
    return OFFERED_CLASS_DAYS.map(day => ({
      value: day,
      label: this.i18n.t(`courses.cohortForm.days.${day}`),
    }));
  });

  /** Text of the closed "enrollment" section: the window dates, or that there are none. */
  readonly enrollmentSummary = computed(() => {
    this.i18n.lang();
    const start = this.enrollmentStartDate().trim();
    const end = this.enrollmentDeadline().trim();
    // Opening today (the default) with no deadline restricts nothing: it reads as "no limits".
    if (!end && (!start || start <= this.todayIso)) {
      return this.i18n.t('courses.cohortForm.enrollmentNone');
    }
    return this.i18n.t('courses.cohortForm.summary.enrollmentValue', {
      start: start
        ? formatDisplayDate(start)
        : this.i18n.t('courses.cohortForm.summary.enrollmentStart'),
      end: end
        ? formatDisplayDate(end)
        : this.i18n.t('courses.cohortForm.summary.enrollmentNoLimit'),
    });
  });

  /** The days of class as short names in week order ("Ma, Ju"), or an empty text. */
  readonly classDaysText = computed(() => {
    this.i18n.lang();
    const chosen = this.classDays();
    return OFFERED_CLASS_DAYS.filter(day => chosen.includes(day))
      .map(day => this.i18n.t(`courses.cohortForm.days.${day}`))
      .join(', ');
  });

  /**
   * The lines of the summary of a new course, three at most: what it is, when it is held and who
   * teaches it. A line that has nothing to say is left out.
   */
  readonly summaryLines = computed(() => {
    this.i18n.lang();
    const t = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(`courses.cohortForm.summary.${key}`, params);
    const course = this.displayName().trim() || this.selectedCourseName() || t('notSelected');
    const what = [course, this.modalityLabel()];
    if (this.maxStudents().trim()) what.push(t('capacityValue', { count: this.maxStudents() }));
    const when = [t('periodValue', { start: this.startDateText(), end: this.endDateText() })];
    if (this.classDaysText()) when.push(this.classDaysText());
    if (this.startTime() && this.endTime()) {
      when.push(t('timeRange', { start: this.startTime(), end: this.endTime() }));
    }
    if (this.classroom().trim()) when.push(this.classroom().trim());
    const who =
      this.assignedProfessors().length === 0
        ? t('autoAssign')
        : `${t('professors')} ${this.assignedProfessorsNames()}`;
    return [what.join(' · '), when.join(' · '), who];
  });

  /** Year shown in the name placeholder example: the start date's, or the current one. */
  readonly exampleYear = computed(() => cohortYear(this.startDate()));

  readonly selectedCourseName = computed(() => {
    const id = this.courseBaseId();
    if (!id) return '';
    const match = this.courseBases().find(c => c.id === id);
    return match ? match.name : id;
  });

  readonly selectedCourseBase = computed(() => {
    const id = this.courseBaseId();
    if (!id) return null;
    return this.courseBases().find(c => c.id === id) ?? null;
  });

  /** Default course name, MATERIA-AÑO (e.g. INGLES-2024), used when the name is left empty. */
  readonly suggestedDisplayName = computed(() => {
    const baseName = this.selectedCourseBase()?.name.trim();
    if (!baseName) return '';
    return `${baseName}-${cohortYear(this.startDate())}`;
  });

  readonly canEnableAi = computed(() => {
    if (this.creationMode() === 'CLONE') {
      const origin = this.selectedOriginCohort();
      if (origin?.calibrationStatus && origin.calibrationStatus !== 'APPROVED') {
        return false;
      }
    }
    const courseBase = this.selectedCourseBase();
    if (courseBase?.calibrationStatus && courseBase.calibrationStatus !== 'APPROVED') {
      return false;
    }
    return true;
  });

  readonly selectedOriginCohort = computed(() => {
    const id = this.selectedOriginCohortId();
    if (!id) return null;
    return this.existingCohorts().find(c => c.id === id) ?? null;
  });

  /** Default clone name, MATERIA-AÑO with the year of the clone's start date. */
  readonly suggestedCloneName = computed(() => {
    const baseName = (
      this.cloneOriginCohort()?.courseBaseName ??
      this.selectedOriginCohort()?.courseBaseName ??
      ''
    ).trim();
    return baseName ? `${baseName}-${cohortYear(this.startDate())}` : '';
  });

  /** Name the user had when the backend reported the conflict; null when there is none. */
  private readonly conflictingName = linkedSignal<boolean, string | null>({
    source: this.nameConflict,
    computation: conflict => (conflict ? untracked(() => this.submittedName()) : null),
  });

  /** Duplicate-name error shown on the name field until the user changes the name. */
  readonly nameConflictError = computed(() => {
    const conflicting = this.conflictingName();
    if (conflicting === null || conflicting !== this.submittedName()) return '';
    this.i18n.lang();
    return this.i18n.t(errorCodeMessageKey('COURSE_COHORT_NAME_TAKEN'));
  });

  private submittedName(): string {
    return this.creationMode() === 'CLONE'
      ? this.cohortName().trim()
      : this.displayName().trim() || this.suggestedDisplayName();
  }

  readonly selectedOriginCohortName = computed(() => {
    const orig = this.selectedOriginCohort();
    if (!orig) return '';
    return this.getCohortDisplayName(orig);
  });

  readonly inheritedCourseBaseName = computed(() => {
    this.i18n.lang();
    return (
      this.selectedOriginCohort()?.courseBaseName ??
      this.selectedCourseName() ??
      this.i18n.t('courses.cohortForm.summary.notAvailable')
    );
  });

  readonly filteredOriginCohorts = computed(() => {
    const selected = this.selectedOriginCohort();
    const enteredText = this.originCohortSearch().trim();
    const normalizedEnteredText = foldText(enteredText);
    const normalizedSelectedName = selected ? foldText(this.getCohortDisplayName(selected)) : '';
    const query =
      selected && normalizedEnteredText === normalizedSelectedName ? '' : normalizedEnteredText;
    return this.existingCohorts().filter(cohort => {
      const dispName = foldText(this.getCohortDisplayName(cohort));
      const baseName = foldText(cohort.courseBaseName || '');
      return !query || dispName.includes(query) || baseName.includes(query);
    });
  });

  readonly originCohortOptions = computed<SearchableSelectOption[]>(() => {
    this.i18n.lang();
    return this.filteredOriginCohorts().map(cohort => ({
      value: cohort.id,
      label: this.getCohortDisplayName(cohort),
      description: this.i18n.t('courses.cohortForm.originItemPeriod', {
        name: cohort.courseBaseName,
        start: cohort.startDate,
        end: cohort.endDate,
      }),
    }));
  });

  readonly inheritedItemsSummary = computed(() => {
    this.i18n.lang();
    const keys: string[] = [];
    if (this.inheritSettings()) {
      keys.push('allSettings');
    } else {
      keys.push(...INHERITABLE_SETTINGS.filter(setting => this.inheritedSetting[setting]()));
    }
    if (this.inheritProfessors()) keys.push('professors');
    if (this.inheritSections()) keys.push('sections');
    if (this.inheritMaterials()) keys.push('materials');
    if (this.inheritRestrictions()) keys.push('restrictions');
    const items = keys.map(key => this.i18n.t(`courses.cohortForm.inheritedItems.${key}`));
    return items.length > 0
      ? items.join(', ')
      : this.i18n.t('courses.cohortForm.inheritedItems.none');
  });

  readonly filteredProfessors = computed(() => {
    const query = foldText(this.professorSearch().trim());
    const assignedIds = new Set(this.assignedProfessors().map(p => p.id));
    const currentUser = this.authService?.currentUser();
    const currentUserId = currentUser?.id;
    const currentUserEmail = currentUser?.email?.toLowerCase();
    return this.professors().filter(
      prof =>
        !assignedIds.has(prof.id) &&
        (!currentUserId || prof.id !== currentUserId) &&
        (!currentUserEmail || prof.email?.toLowerCase() !== currentUserEmail) &&
        (!query ||
          foldText(prof.name).includes(query) ||
          Boolean(prof.email && foldText(prof.email).includes(query))),
    );
  });

  readonly professorOptions = computed<SearchableSelectOption[]>(() =>
    this.filteredProfessors().map(prof => ({
      value: prof.id,
      label: prof.name,
      ...(prof.email ? { description: prof.email } : {}),
    })),
  );

  readonly assignedProfessorsNames = computed(() =>
    this.assignedProfessors()
      .map(p => p.name)
      .join(', '),
  );

  readonly modalityLabel = computed(() => {
    this.i18n.lang();
    switch (this.modality()) {
      case 'PRESENTIAL':
        return this.i18n.t('courses.modality.PRESENTIAL');
      case 'HYBRID':
        return this.i18n.t('courses.modality.HYBRID');
      default:
        return this.i18n.t('courses.modality.VIRTUAL');
    }
  });

  // Validaciones
  readonly originCohortIdError = computed(() => {
    if (!this.hasSubmitted() && this.currentStep() === 0) return '';
    if (this.creationMode() === 'CLONE' && !this.selectedOriginCohortId()) {
      return this.i18n.t('courses.cohortForm.errors.originRequired');
    }
    return '';
  });

  /**
   * A subject was given (by the page that opened the form) but is not among the ones that can be
   * picked, inactive say: the picker cannot show it, so it is not sent unseen.
   */
  readonly courseBaseUnavailable = computed(
    () =>
      this.creationMode() !== 'CLONE' &&
      Boolean(this.courseBaseId()) &&
      this.courseBases().length > 0 &&
      this.selectedCourseBase() === null,
  );

  readonly courseBaseIdError = computed(() => {
    // Not the user's mistake: said right away, so the empty field is not a mystery.
    if (this.courseBaseUnavailable()) {
      return this.i18n.t('courses.cohortForm.errors.subjectUnavailable');
    }
    if (!this.hasSubmitted() && this.currentStep() === 0) return '';
    if (this.creationMode() !== 'CLONE' && !this.courseImportSubject()) {
      return this.i18n.t('courses.cohortForm.errors.subjectRequired');
    }
    return '';
  });

  readonly startDateError = computed(() => {
    this.i18n.lang();
    if (this.isDateTextInvalid(this.startDateText())) {
      return this.i18n.t('courses.cohortForm.errors.dateFormat');
    }
    const start = this.startDate().trim();
    if (start && start < this.todayIso) {
      return this.i18n.t('courses.cohortForm.errors.startBeforeToday');
    }
    if (!this.hasSubmitted() && this.currentStep() <= 1) return '';
    if (!start) return this.i18n.t('courses.cohortForm.errors.startRequired');
    return '';
  });

  readonly endDateError = computed(() => {
    const start = this.startDate().trim();
    const end = this.endDate().trim();
    this.i18n.lang();
    if (this.isDateTextInvalid(this.endDateText())) {
      return this.i18n.t('courses.cohortForm.errors.dateFormat');
    }
    if (start && end && start >= end) {
      return this.i18n.t('courses.cohortForm.errors.endBeforeStart');
    }
    if (!this.hasSubmitted() && this.currentStep() <= 1) return '';
    if (!end) return this.i18n.t('courses.cohortForm.errors.endRequired');
    return '';
  });

  readonly gitOrgHint = computed(
    () => `${this.gitOrganization().length} / ${this.gitOrganizationMaxLength}`,
  );
  readonly gitOrgError = computed(() => {
    this.i18n.lang();
    const organization = this.gitOrganization().trim();
    if (!organization) return '';
    if (organization.length > this.gitOrganizationMaxLength) {
      return this.i18n.t('courses.settingsForm.errors.maxLength', {
        max: this.gitOrganizationMaxLength,
      });
    }
    return /^[a-z\d]+(?:-[a-z\d]+)*$/i.test(organization)
      ? ''
      : this.i18n.t('courses.cohortForm.errors.invalidGitHubOrganization');
  });

  readonly tagsHint = computed(() => `${this.tags().length} / ${this.tagsMaxLength}`);
  readonly tagsError = computed(() => {
    this.i18n.lang();
    return validateCohortTags(this.tags(), (k, p) => this.i18n.t(k, p));
  });

  readonly classroomHint = computed(
    () => `${this.classroom().length} / ${this.classroomMaxLength}`,
  );
  readonly classroomError = computed(() => {
    this.i18n.lang();
    return this.classroom().trim().length > this.classroomMaxLength
      ? this.i18n.t('courses.settingsForm.errors.maxLength', { max: this.classroomMaxLength })
      : '';
  });

  readonly maxStudentsError = computed(() => {
    this.i18n.lang();
    const raw = this.maxStudents().trim();
    if (!raw) return '';
    const num = Number(raw);
    if (!Number.isInteger(num) || num <= 0) {
      return this.i18n.t('courses.cohortForm.errors.maxStudents');
    }
    if (num > MAX_STUDENTS_LIMIT) {
      return this.i18n.t('courses.settingsForm.errors.maxStudentsRange', {
        max: MAX_STUDENTS_LIMIT,
      });
    }
    return '';
  });

  readonly enrollmentDeadlineError = computed(() => {
    const deadline = this.enrollmentDeadline().trim();
    if (!deadline) return '';
    const enrollStart = this.enrollmentStartDate().trim();
    if (enrollStart && deadline < enrollStart) {
      return this.i18n.t('courses.cohortForm.errors.deadlineBeforeOpen');
    }
    const end = this.endDate().trim();
    if (end && deadline > end) {
      return this.i18n.t('courses.cohortForm.errors.deadlineAfterEnd');
    }
    return '';
  });

  constructor() {
    afterNextRender(() => this.selectsReady.set(true));

    // The submit button is at the bottom of a scrolled drawer: bring a failed save into view.
    effect(() => {
      const callout = this.requestErrorCallout()?.nativeElement as HTMLElement | undefined;
      callout?.scrollIntoView?.({ block: 'nearest' });
    });

    // An error appearing in an optional section opens it (a failed attempt re-opens it).
    effect(() => {
      const hasEnrollmentError = !!this.enrollmentDeadlineError();
      const hasAdvancedError = !!this.tagsError() || !!this.gitOrgError();
      untracked(() => {
        if (hasEnrollmentError) this.enrollmentOpen.set(true);
        if (hasAdvancedError) this.advancedOpen.set(true);
      });
    });

    // Keep the clone name on MATERIA-AÑO (following the start date) until the user types another one.
    effect(() => {
      const suggested = this.suggestedCloneName();
      untracked(() => {
        const current = this.cohortName();
        if (suggested && (!current || current === this.lastSuggestedCloneName)) {
          this.cohortName.set(suggested);
        }
        this.lastSuggestedCloneName = suggested;
      });
    });

    // A new course inherits the descriptions of its course base; a field the user edited is kept.
    effect(() => {
      const base = this.selectedCourseBase();
      untracked(() => {
        if (this.creationMode() !== 'NEW' || this.initialCohort()) return;
        // Older course bases allowed longer texts; cut them to the cohort limits so none is rejected.
        const next = {
          short: (base?.shortDescription ?? '').slice(0, SHORT_DESCRIPTION_MAX_LENGTH),
          long: (base?.longDescription ?? '').slice(0, LONG_DESCRIPTION_MAX_LENGTH),
        };
        if (this.description() === this.lastBaseDescriptions.short)
          this.description.set(next.short);
        if (this.longDescription() === this.lastBaseDescriptions.long) {
          this.longDescription.set(next.long);
        }
        this.lastBaseDescriptions = next;
      });
    });

    // A taken name is fixed on the first step, so go back there to show the field error.
    effect(() => {
      if (this.nameConflict()) {
        untracked(() => this.currentStep.set(0));
      }
    });

    effect(() => {
      const cloneOrigin = this.cloneOriginCohort();
      if (cloneOrigin) {
        this.creationMode.set('CLONE');
        // Opened to clone a given cohort: the new one still starts on the usual dates.
        this.applyScheduleDefaultsOnce();
        this.selectOriginCohort(cloneOrigin);
        return;
      }

      const cohort = this.initialCohort();
      if (cohort) {
        this.startDate.set(cohort.startDate || '');
        this.endDate.set(cohort.endDate || '');
        const match = this.courseBases().find(c => c.name === cohort.courseBaseName);
        if (match) {
          this.courseBaseId.set(match.id);
        }
        const s = readCohortSettings(cohort.settings);
        this.displayName.set(s.displayName);
        this.description.set(s.shortDescription);
        this.longDescription.set(s.longDescription);
        this.color.set(s.color);
        if (s.modality) this.modality.set(s.modality);
        this.startTime.set(s.startTime);
        this.endTime.set(s.endTime);
        this.classDays.set(s.classDays.filter(day => day !== 'SUNDAY'));
        this.classroom.set(s.classroom);
        this.enrollmentStartDate.set(s.enrollmentStartDate);
        this.enrollmentDeadline.set(s.enrollmentDeadline);
        this.maxStudents.set(s.maxStudents?.toString() ?? '');
        this.tags.set(s.tags.join(', '));
        this.visibility.set(s.visibility);
        this.gitOrganization.set(s.gitOrganization);
      } else {
        const initialId = this.initialCourseBaseId();
        if (initialId) {
          this.courseBaseId.set(initialId);
        } else if (
          !this.soleSubjectPicked &&
          this.courseBases().length === 1 &&
          !untracked(this.courseBaseId)
        ) {
          // Picked for the user once: a subject they cleared afterwards stays cleared.
          this.soleSubjectPicked = true;
          this.courseBaseId.set(this.courseBases()[0].id);
        }

        this.applyScheduleDefaultsOnce();

        if (!this.autoAssignedProfessor) {
          const user = this.authService?.currentUser();
          if (user) {
            // The creator stays in charge of the course: a professor, or the Gestor who creates it.
            const isProfessor =
              user.role === 'teacher' || user.role?.toUpperCase().includes('PROFESSOR');
            if ((isProfessor || this.isGestor()) && this.assignedProfessors().length === 0) {
              this.addSelfAsProfessor();
            }
            this.autoAssignedProfessor = true;
          }
        }
      }
    });

    effect(() => {
      const roadmap = this.originRoadmap();
      const sections = roadmap ? withSubsections(roadmap.sections) : [];
      untracked(() => {
        this.openCloneSections.set({});
        this.selectedCloneSectionIds.set(new Set(sections.map(section => section.id)));
        this.selectedCloneMaterialIds.set(
          new Set(
            this.originMaterials()
              .map(material => material.id)
              .concat(
                sections.flatMap(section =>
                  section.activities.flatMap(activity =>
                    isEditableActivity(activity) && activity.contentId ? [activity.contentId] : [],
                  ),
                ),
              ),
          ),
        );
        this.selectedCloneActivityIds.set(
          new Set(
            sections.flatMap(section =>
              section.activities.flatMap(activity =>
                isEditableActivity(activity) && this.isCloneChallenge(activity)
                  ? [activity.id]
                  : [],
              ),
            ),
          ),
        );
      });
    });

    effect(() => {
      const questions = this.originQuestions();
      untracked(() => {
        this.selectedCloneQuestionIds.set(new Set(questions.map(q => q.itemId)));
        this.cloneQuestionSearch.set('');
        this.cloneQuestionType.set('');
        this.cloneQuestionPage.set(0);
      });
    });

    effect(() => {
      if (!this.canEnableAi()) {
        this.aiEnabled.set(false);
      }
    });
  }

  getCohortDisplayName(cohort: CourseCohortItem): string {
    return cohortDisplayName(cohort);
  }

  setCreationMode(mode: 'NEW' | 'CLONE' | 'IMPORT'): void {
    const previous = this.creationMode();
    if (mode === previous) return;
    this.creationMode.set(mode);

    if (mode === 'IMPORT') {
      if (!this.importedDocument()) {
        this.importOpen.set(true);
      }
      return;
    }

    if (mode === 'NEW') {
      this.clearImport();
      // Cloning writes the origin's course base into the shared fields; give back the one chosen here.
      this.courseBaseId.set(this.newModeCourseBaseId);
      return;
    }

    this.clearImport();
    this.newModeCourseBaseId = this.courseBaseId();
    const origin = this.selectedOriginCohort() ?? this.cloneOriginCohort();
    if (origin) {
      this.selectOriginCohort(origin);
    } else {
      this.selectedOriginCohortId.set('');
      this.originCohortSearch.set('');
      this.courseBaseId.set('');
    }
  }

  toggleAllSettings(checked: boolean): void {
    this.settingsInheritanceMode.set(checked ? 'ALL' : 'CUSTOM');
    this.inheritSettings.set(checked);
    this.inheritModality.set(checked);
    this.inheritSchedule.set(checked);
    this.inheritCapacity.set(checked);
    this.inheritDescription.set(checked);
    this.inheritColor.set(checked);
    this.inheritTags.set(checked);
    this.inheritVisibility.set(checked);
  }

  isSettingInherited(setting: InheritableSetting): boolean {
    return this.inheritedSetting[setting]();
  }

  setSettingInheritance(setting: InheritableSetting, checked: boolean): void {
    this.settingsInheritanceMode.set('CUSTOM');
    this.inheritSettings.set(false);
    this.inheritedSetting[setting].set(checked);
  }

  setSettingsInheritanceMode(mode: 'ALL' | 'CUSTOM'): void {
    this.settingsInheritanceMode.set(mode);
    this.toggleAllSettings(mode === 'ALL');
  }

  /** Materials only exist within cloned sections, so a cleared parent also clears this choice. */
  setInheritSections(checked: boolean): void {
    this.inheritSections.set(checked);
    if (!checked) {
      this.inheritMaterials.set(false);
      this.clearCloneContentSelection();
    } else if (this.selectedCloneSectionIds().size === 0) {
      this.selectAllCloneContent();
    }
  }

  setInheritMaterials(checked: boolean): void {
    if (!this.inheritSections()) return;
    this.inheritMaterials.set(checked);
    if (!checked) this.selectedCloneMaterialIds.set(new Set());
    else {
      this.selectedCloneMaterialIds.set(
        new Set(
          this.originMaterials()
            .map(material => material.id)
            .concat(
              this.cloneSections().flatMap(section =>
                section.activities.flatMap(activity =>
                  isEditableActivity(activity) && activity.contentId ? [activity.contentId] : [],
                ),
              ),
            ),
        ),
      );
    }
  }

  editableActivities(section: Section): EditableActivity[] {
    return section.activities.filter(isEditableActivity);
  }

  cloneSectionItemCount(section: Section): number {
    return (
      this.unlinkedMaterialsForSection(section).length +
      this.editableActivities(section).filter(
        activity => this.isCloneChallenge(activity) || Boolean(activity.contentId),
      ).length
    );
  }

  isCloneSectionOpen(sectionId: string, position: number): boolean {
    return this.openCloneSections()[sectionId] ?? position === 0;
  }

  setCloneSectionOpen(sectionId: string, open: boolean): void {
    this.openCloneSections.update(current => ({ ...current, [sectionId]: open }));
  }

  isCloneChallenge(activity: EditableActivity): boolean {
    return (
      activity.type === 'theoretical-challenge' ||
      activity.type === 'practical-challenge' ||
      activity.type === 'boss'
    );
  }

  materialsForSection(section: Section): CourseContent[] {
    const sectionId = section.courseSectionId ?? section.id;
    return this.originMaterials().filter(material => material.courseSectionId === sectionId);
  }

  /** Materials already represented by a reading node have their own node checkbox. */
  unlinkedMaterialsForSection(section: Section): CourseContent[] {
    const linkedIds = new Set(
      section.activities.filter(isEditableActivity).map(activity => activity.contentId),
    );
    return this.materialsForSection(section).filter(material => !linkedIds.has(material.id));
  }

  generalCloneMaterials(): CourseContent[] {
    return this.originMaterials().filter(material => material.courseSectionId === null);
  }

  isCloneSectionSelected(sectionId: string): boolean {
    return this.selectedCloneSectionIds().has(sectionId);
  }

  isCloneMaterialSelected(materialId: string): boolean {
    return this.selectedCloneMaterialIds().has(materialId);
  }

  isCloneActivitySelected(activityId: string): boolean {
    return this.selectedCloneActivityIds().has(activityId);
  }

  questionTypeLabel(type: string): string {
    this.i18n.lang();
    return theoryItemTypeLabel(this.i18n, type);
  }

  cloneQuestionsSelectionSummary(): string {
    this.i18n.lang();
    return this.i18n.t('courses.cohortForm.cloneQuestionsSelected', {
      selected: this.selectedCloneQuestionIds().size,
      total: this.originQuestions().length,
    });
  }

  setCloneQuestionSearch(value: string): void {
    this.cloneQuestionSearch.set(value);
    this.cloneQuestionPage.set(0);
  }

  setCloneQuestionType(value: string): void {
    this.cloneQuestionType.set(value);
    this.cloneQuestionPage.set(0);
  }

  isCloneQuestionSelected(questionId: number): boolean {
    return this.selectedCloneQuestionIds().has(questionId);
  }

  setCloneQuestionSelected(questionId: number, checked: boolean): void {
    const selected = new Set(this.selectedCloneQuestionIds());
    if (checked) selected.add(questionId);
    else selected.delete(questionId);
    this.selectedCloneQuestionIds.set(selected);
  }

  selectAllCloneQuestions(): void {
    this.selectedCloneQuestionIds.set(
      new Set(this.originQuestions().map(question => question.itemId)),
    );
  }

  clearCloneQuestionsSelection(): void {
    this.selectedCloneQuestionIds.set(new Set());
  }

  selectAllCloneContent(): void {
    const sections = this.cloneSections();
    this.selectedCloneSectionIds.set(new Set(sections.map(section => section.id)));
    this.selectedCloneMaterialIds.set(
      new Set(
        this.originMaterials()
          .map(material => material.id)
          .concat(
            sections.flatMap(section =>
              section.activities.flatMap(activity =>
                isEditableActivity(activity) && activity.contentId ? [activity.contentId] : [],
              ),
            ),
          ),
      ),
    );
    this.selectedCloneActivityIds.set(
      new Set(
        sections.flatMap(section =>
          section.activities.flatMap(activity =>
            isEditableActivity(activity) && this.isCloneChallenge(activity) ? [activity.id] : [],
          ),
        ),
      ),
    );
    this.inheritSections.set(sections.length > 0);
    this.inheritMaterials.set(this.selectedCloneMaterialIds().size > 0);
  }

  clearCloneContentSelection(): void {
    this.selectedCloneSectionIds.set(new Set());
    this.selectedCloneMaterialIds.set(new Set());
    this.selectedCloneActivityIds.set(new Set());
    this.inheritSections.set(false);
    this.inheritMaterials.set(false);
  }

  setCloneSectionSelected(section: Section, checked: boolean): void {
    const sections = new Set(this.selectedCloneSectionIds());
    const materials = new Set(this.selectedCloneMaterialIds());
    const activities = new Set(this.selectedCloneActivityIds());
    const sectionTree = withSubsections([section]);
    for (const child of sectionTree) {
      if (checked) sections.add(child.id);
      else sections.delete(child.id);
      for (const activity of child.activities.filter(isEditableActivity)) {
        if (activity.contentId) {
          if (checked && this.inheritMaterials()) materials.add(activity.contentId);
          else materials.delete(activity.contentId);
        } else if (this.isCloneChallenge(activity)) {
          if (checked) activities.add(activity.id);
          else activities.delete(activity.id);
        }
      }
      if (this.inheritMaterials()) {
        for (const material of this.materialsForSection(child)) {
          if (checked) materials.add(material.id);
          else materials.delete(material.id);
        }
      }
    }
    this.selectedCloneSectionIds.set(sections);
    this.selectedCloneMaterialIds.set(materials);
    this.selectedCloneActivityIds.set(activities);
    this.inheritSections.set(sections.size > 0);
    this.inheritMaterials.set(materials.size > 0);
  }

  setCloneMaterialSelected(section: Section | null, materialId: string, checked: boolean): void {
    const materials = new Set(this.selectedCloneMaterialIds());
    const sections = new Set(this.selectedCloneSectionIds());
    if (checked) {
      materials.add(materialId);
      if (section) sections.add(section.id);
    } else materials.delete(materialId);
    this.selectedCloneMaterialIds.set(materials);
    this.selectedCloneSectionIds.set(sections);
    this.inheritSections.set(sections.size > 0);
    this.inheritMaterials.set(materials.size > 0);
  }

  setCloneActivitySelected(section: Section, activityId: string, checked: boolean): void {
    const activities = new Set(this.selectedCloneActivityIds());
    const sections = new Set(this.selectedCloneSectionIds());
    if (checked) {
      activities.add(activityId);
      sections.add(section.id);
    } else activities.delete(activityId);
    this.selectedCloneActivityIds.set(activities);
    this.selectedCloneSectionIds.set(sections);
    this.inheritSections.set(sections.size > 0);
  }

  /**
   * Keeps the typed dd/mm/yyyy text and, once it is a full valid date, the ISO start date. The end
   * date follows at start + DEFAULT_COHORT_LENGTH_MONTHS while it is empty or still holds that
   * suggestion.
   */
  /**
   * A new cohort starts tomorrow (one day after today), lasts the usual length, has the usual class
   * hours and opens its enrollment today. The enrollment deadline stays empty: empty means no limit.
   */
  private applyScheduleDefaults(): void {
    if (!this.startDate()) {
      const tomorrowIso = addDaysIso(this.todayIso, 1);
      this.onStartDate(tomorrowIso);
    }
    if (!this.startTime()) this.startTime.set(DEFAULT_CLASS_START_TIME);
    if (!this.endTime()) this.endTime.set(DEFAULT_CLASS_END_TIME);
    if (!this.enrollmentStartDate()) this.enrollmentStartDate.set(this.todayIso);
  }

  /** Applies the new-cohort defaults the first time the form opens to create one, never again. */
  private applyScheduleDefaultsOnce(): void {
    if (this.scheduleDefaultsApplied) return;
    untracked(() => this.applyScheduleDefaults());
    this.scheduleDefaultsApplied = true;
  }

  /** Tomorrow in the user's local calendar, represented as an ISO date without UTC conversion. */
  private tomorrowIso(): string {
    const [year, month, day] = this.todayIso.split('-').map(Number);
    const tomorrow = new Date(year, month - 1, day + 1);
    return `${tomorrow.getFullYear()}-${String(tomorrow.getMonth() + 1).padStart(2, '0')}-${String(
      tomorrow.getDate(),
    ).padStart(2, '0')}`;
  }

  onStartDate(iso: string): void {
    this.startDate.set(iso);
    this.startDateText.set(formatDisplayDate(iso));
    if (iso && (!this.endDate().trim() || this.endDateSuggested)) {
      this.endDate.set(addMonthsIso(iso, DEFAULT_COHORT_LENGTH_MONTHS));
      this.endDateSuggested = true;
    }
  }

  onEndDate(iso: string): void {
    this.endDate.set(iso);
    this.endDateText.set(formatDisplayDate(iso));
    this.endDateSuggested = false;
  }

  onStartDateText(text: string): void {
    this.startDateText.set(text);
    const iso = parseDisplayDate(text);
    if (iso === null) return;
    this.startDate.set(iso);
    if (iso && (!this.endDate().trim() || this.endDateSuggested)) {
      this.endDate.set(addMonthsIso(iso, DEFAULT_COHORT_LENGTH_MONTHS));
      this.endDateSuggested = true;
    }
  }

  onEndDateText(text: string): void {
    this.endDateText.set(text);
    this.endDateSuggested = false;
    const iso = parseDisplayDate(text);
    if (iso !== null) this.endDate.set(iso);
  }

  onCreationModeChange(value: string): void {
    if (value === 'NEW' || value === 'CLONE' || value === 'IMPORT') this.setCreationMode(value);
  }

  onSettingsInheritanceChange(value: string): void {
    if (value === 'ALL' || value === 'CUSTOM') this.setSettingsInheritanceMode(value);
  }

  onModalityChange(value: string | undefined): void {
    const modality = MODALITIES.find(option => option === value);
    if (modality) this.modality.set(modality);
  }

  onOriginCohortPicked(id: string): void {
    if (!id) {
      this.selectedOriginCohortId.set('');
      this.originCohortSelected.emit('');
      return;
    }
    const cohort = this.existingCohorts().find(c => c.id === id);
    if (cohort) this.selectOriginCohort(cohort);
  }

  onOriginCohortSearchChange(query: string): void {
    this.originCohortSearch.set(query);
    if (query && this.selectedOriginCohortId()) {
      this.selectedOriginCohortId.set('');
      this.originCohortSelected.emit('');
    }
  }

  selectOriginCohort(cohort: CourseCohortItem): void {
    this.selectedOriginCohortId.set(cohort.id);
    this.originCohortSelected.emit(cohort.id);
    this.originCohortSearch.set('');

    // The modal may initialize the new-course date before clone mode is selected.
    // Move that untouched default to tomorrow so the clone is ready for the next course day.
    if (this.startDate() === this.todayIso && this.endDateSuggested) {
      this.onStartDateText(formatDisplayDate(this.tomorrowIso()));
    }

    const match = this.courseBases().find(c => c.name === cohort.courseBaseName);
    if (match) {
      this.courseBaseId.set(match.id);
    }
  }

  requestCreateCourseBase(): void {
    this.createCourseBaseRequested.emit();
  }

  onProfessorPicked(id: string): void {
    const prof = this.professors().find(p => p.id === id);
    if (prof) this.addProfessor(prof);
  }

  addProfessor(prof: ProfessorOption): void {
    if (!this.assignedProfessors().some(p => p.id === prof.id)) {
      const isGestorRole = (prof.role ?? '').toLowerCase() === 'gestor';
      const normalizedProf: ProfessorOption = isGestorRole ? { ...prof, role: 'Gestor' } : prof;
      this.assignedProfessors.update(list => [...list, normalizedProf]);
    }
    this.professorSearch.set('');
  }

  addSelfAsProfessor(): void {
    const user = this.authService?.currentUser();
    if (!user) return;
    this.addProfessor({
      id: user.id,
      name:
        `${user.firstName || ''} ${user.lastName || ''}`.trim() ||
        user.email ||
        this.i18n.t('courses.cohortForm.myUser'),
      email: user.email,
      ...(this.isGestor() ? { role: 'Gestor' } : {}),
    });
  }

  private toCohortProfessorRole(role?: string): CohortProfessorRole {
    const normalizedRole = role?.trim().toUpperCase();
    if (normalizedRole === CohortRole.Manager) return CohortRole.Manager;
    if (normalizedRole === CohortRole.ReadOnlyProfessor || normalizedRole === 'READ_ONLY') {
      return CohortRole.ReadOnlyProfessor;
    }
    return CohortRole.Professor;
  }

  /** The logged-in user is the platform Gestor, who joins the courses it creates as GESTOR. */
  private isGestor(): boolean {
    return this.authService?.currentUser()?.role?.toUpperCase() === 'GESTOR';
  }
  removeProfessor(profId: string): void {
    this.assignedProfessors.update(list => list.filter(p => p.id !== profId));
  }

  onVisibleToStudentsChange(visible: boolean): void {
    this.visibility.set(visible ? 'PUBLIC' : 'PRIVATE');
  }

  isStep0Valid(): boolean {
    if (this.gitOrgError()) return false;
    if (this.creationMode() === 'CLONE') {
      return Boolean(this.selectedOriginCohortId() && this.cohortName().trim());
    }
    if (this.creationMode() === 'IMPORT' && !this.importedDocument()) {
      return false;
    }
    return (
      Boolean(this.courseImportSubject()) && !this.courseBaseUnavailable() && !this.tagsError()
    );
  }

  /** A dd/mm/yyyy text that is not a date: flagged once complete or after a submit attempt. */
  private isDateTextInvalid(text: string): boolean {
    if (parseDisplayDate(text) !== null) return false;
    return this.hasSubmitted() || text.trim().length >= 10;
  }

  /**
   * The period and the capacity of a new course share the second step. A clone has no capacity
   * or enrollment fields: it takes them from the origin.
   */
  isStep1Valid(): boolean {
    if (this.classroomError()) return false;
    if (
      this.creationMode() !== 'CLONE' &&
      (this.maxStudentsError() || this.enrollmentDeadlineError())
    ) {
      return false;
    }
    if (parseDisplayDate(this.startDateText()) === null) return false;
    if (parseDisplayDate(this.endDateText()) === null) return false;
    const start = this.startDate().trim();
    const end = this.endDate().trim();
    return Boolean(start && start >= this.todayIso && end && start < end);
  }

  onStepClick(index: number): void {
    if (index === this.currentStep()) return;
    if (this.creationMode() === 'CLONE' && index > 1) return;
    if (index > this.currentStep()) {
      if (!this.isStep0Valid()) {
        this.hasSubmitted.set(true);
        this.openSectionsWithErrors();
        this.currentStep.set(0);
        return;
      }
      if (index >= 2 && !this.isStep1Valid()) {
        this.hasSubmitted.set(true);
        this.openSectionsWithErrors();
        this.currentStep.set(1);
        return;
      }
    }
    this.currentStep.set(index);
    this.onStepEntered();
  }

  onCancelOrBack(): void {
    if (this.currentStep() === 0) {
      this.cancelled.emit();
    } else {
      this.currentStep.update(s => s - 1);
    }
  }

  nextStep(): void {
    if (!this.validateCurrentStep()) {
      return;
    }
    this.currentStep.update(s => Math.min(s + 1, this.steps().length - 1));
    this.onStepEntered();
  }

  private validateCurrentStep(): boolean {
    if (this.currentStep() === 0) {
      if (!this.isStep0Valid()) {
        this.hasSubmitted.set(true);
        this.openSectionsWithErrors();
        return false;
      }
    } else if (this.currentStep() === 1) {
      if (!this.isStep1Valid()) {
        this.hasSubmitted.set(true);
        this.openSectionsWithErrors();
        return false;
      }
    }
    return true;
  }

  /** Imported course: the content step asks the server to check the document. */
  private onStepEntered(): void {
    if (this.steps()[this.currentStep()]?.id === CONTENT_STEP_ID) this.checkImport();
  }

  /**
   * Fills the form from an imported document. Nothing is created: the teacher reviews the fields
   * (the matches and the missing data are listed on step 0) and then creates the course.
   */
  onImportApply(doc: CourseImportDocument): void {
    const mapping = mapDocumentToForm(doc, {
      courseBases: this.courseBases(),
      professors: this.professors(),
    });
    const patch = mapping.patch;
    this.courseBaseId.set(patch.courseBaseId);
    this.assignedProfessors.set([...mapping.professors]);
    this.displayName.set(patch.displayName);
    this.description.set(patch.description);
    this.longDescription.set(patch.longDescription);
    this.color.set(patch.color);
    this.tags.set(patch.tags);
    this.visibility.set(patch.visibility);
    this.gitOrganization.set(patch.gitOrganization);
    this.startDate.set(patch.startDate);
    this.endDate.set(patch.endDate);
    this.endDateSuggested = false;
    this.modality.set(patch.modality);
    this.startTime.set(patch.startTime);
    this.endTime.set(patch.endTime);
    // An imported document carries no class days: drop any picked before the import.
    this.classDays.set([]);
    this.classroom.set(patch.classroom);
    this.enrollmentStartDate.set(patch.enrollmentStartDate);
    this.maxStudents.set(patch.maxStudents);
    this.enrollmentDeadline.set(patch.enrollmentDeadline);
    this.aiEnabled.set(patch.aiEnabled);
    this.importedDocument.set(doc);
    this.creationMode.set('IMPORT');
    this.importMapping.set(mapping);
    this.importCheck.set({ status: 'idle' });
  }

  /** Forgets the imported document: the content step goes away, the fields keep what the teacher reviewed. */
  clearImport(): void {
    this.importCheckSubscription?.unsubscribe();
    this.importedDocument.set(null);
    this.importKeyLanguages.set({});
    this.importFiles.set([]);
    this.importMapping.set(null);
    this.importCheck.set({ status: 'idle' });
    if (this.currentStep() > 1) this.currentStep.set(1);
  }

  /** Asks the server to validate the imported document without creating anything (a dry run). */
  checkImport(): void {
    const doc = this.importedDocument();
    const subject = this.courseImportSubject();
    if (!doc || !subject) return;
    this.importCheckSubscription?.unsubscribe();
    this.importCheck.set({ status: 'checking' });
    const request = buildCourseImportRequest(doc, {
      importId: generateUuidV4(),
      subject,
      cohort: this.buildCohortRequest(),
    });
    this.importCheckSubscription = this.injector
      .get(CourseImportApi)
      .create(request, { dryRun: true })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: result =>
          this.importCheck.set(
            result.valid
              ? { status: 'valid' }
              : { status: 'invalid', violations: result.violations },
          ),
        // The endpoint may not exist yet (404) or be unreachable (0): the import can still go on.
        error: (error: unknown) =>
          this.importCheck.set({
            status: 'unavailable',
            reason: importUnavailableReason(errorStatus(error)),
          }),
      });
  }

  /**
   * Whether the dry run could not run for a reason the create would hit too (the import endpoint is
   * not on this server, or the user may not import here): the course cannot be created from this
   * import. Transient reasons (5xx, network, other) keep submit enabled: the create validates again,
   * atomically and idempotently.
   */
  readonly importBlocked = computed(() => {
    const check = this.importCheck();
    return (
      check.status === 'unavailable' &&
      (check.reason === 'notFound' || check.reason === 'forbidden')
    );
  });

  /** Text of the unavailable dry run, by its reason. Submit stays enabled whatever the reason. */
  unavailableMessageKey(): string {
    this.i18n.lang();
    const check = this.importCheck();
    const reason = check.status === 'unavailable' ? check.reason : 'other';
    return `courses.import.ui.content.unavailable.${reason}`;
  }

  /** Length of a unit in the content step: sections, materials (its own too) and challenges. */
  unitSummary(unit: ImportUnit): string {
    this.i18n.lang();
    return this.i18n.t('courses.import.ui.content.unitSummary', {
      sections: unit.sections.length,
      materials: unit.sections.reduce(
        (total, section) => total + section.materials.length,
        unit.materials.length,
      ),
      challenges: unit.challenges.length,
    });
  }

  submit(event: SubmitEvent): void {
    event.preventDefault();
    this.hasSubmitted.set(true);

    if (this.creationMode() === 'CLONE') {
      if (!this.selectedOriginCohortId()) {
        this.currentStep.set(0);
        return;
      }
      if (!this.cohortName().trim() || this.gitOrgError()) {
        this.currentStep.set(0);
        return;
      }

      if (this.startDateError() || this.endDateError() || this.classroomError()) {
        this.currentStep.set(1);
        return;
      }

      const assigned = this.assignedProfessors();
      const selfId = this.authService?.currentUser()?.id;
      const profsList =
        assigned.length > 0
          ? assigned.map(p => ({
              professorId: p.id,
              role:
                p.id === selfId && this.isGestor() ? ('GESTOR' as const) : ('PROFESSOR' as const),
            }))
          : undefined;
      const gitOrg = this.gitOrganization().trim() || undefined;

      this.cloneSubmitted.emit({
        originCohortId: this.selectedOriginCohortId(),
        selection: {
          sectionIds: [...this.selectedCloneSectionIds()],
          materialIds: [...this.selectedCloneMaterialIds()],
          activityIds: [...this.selectedCloneActivityIds()],
          questionIds: this.originQuestionsError() ? [] : [...this.selectedCloneQuestionIds()],
        },
        payload: {
          startDate: this.startDate().trim(),
          endDate: this.endDate().trim(),
          name: this.cohortName().trim(),
          ...(gitOrg ? { organization: gitOrg, gitOrganization: gitOrg } : {}),
          inheritSettings: this.inheritSettings(),
          inheritModality: this.inheritModality(),
          inheritSchedule: this.inheritSchedule(),
          inheritCapacity: this.inheritCapacity(),
          inheritDescription: this.inheritDescription(),
          inheritColor: this.inheritColor(),
          inheritTags: this.inheritTags(),
          inheritVisibility: this.inheritVisibility(),
          inheritProfessors: this.inheritProfessors(),
          inheritSections: this.inheritSections(),
          inheritMaterials: this.inheritSections() && this.inheritMaterials(),
          inheritRestrictions: this.inheritRestrictions(),
          ...(profsList ? { professors: profsList } : {}),
        },
      });
      return;
    }

    const importDocument = this.importedDocument();
    const importSubject = importDocument ? this.courseImportSubject() : null;
    if (importDocument ? !importSubject : !this.courseBaseId()) {
      this.currentStep.set(0);
      return;
    }

    if (this.gitOrgError() || this.tagsError()) {
      this.openSectionsWithErrors();
      this.currentStep.set(0);
      return;
    }

    if (
      this.startDateError() ||
      this.endDateError() ||
      this.classroomError() ||
      this.maxStudentsError() ||
      this.enrollmentDeadlineError()
    ) {
      this.openSectionsWithErrors();
      this.currentStep.set(1);
      return;
    }

    if (importDocument && importSubject) {
      // The creation waits for the server's dry run and is blocked when it found problems.
      const status = this.importCheck().status;
      if (status === 'checking' || status === 'invalid' || this.importBlocked()) return;
      this.importSubmitted.emit({
        document: importDocument,
        subject: importSubject,
        cohort: this.buildCohortRequest(),
        publishChallenges: this.publishImportedChallenges(),
        files: this.importFiles(),
      } satisfies CourseImportSubmission);
      return;
    }

    this.submitted.emit(this.buildCohortRequest());
  }

  /** The cohort payload of the form, as a new course sends it. Shared by the submit and the import check. */
  private buildCohortRequest(): CreateCourseCohortRequest {
    const assigned = this.assignedProfessors();
    const primaryProfId = assigned.length > 0 ? assigned[0].id : undefined;
    const allProfIds = assigned.length > 0 ? assigned.map(p => p.id) : undefined;
    const deadline = this.enrollmentDeadline().trim() || undefined;
    const enrollStart = this.enrollmentStartDate().trim() || undefined;
    const classroomVal = this.classroom().trim() || undefined;
    const startT = this.startTime().trim() || undefined;
    const endT = this.endTime().trim() || undefined;
    const descVal = this.description().trim() || undefined;
    const longDescVal = this.longDescription().trim() || undefined;
    const colorVal = this.color() || undefined;
    const visVal = this.visibility() || undefined;
    const enteredDisplayName = this.displayName().trim();
    const dispNameVal = enteredDisplayName || this.suggestedDisplayName() || undefined;
    const gitOrg = this.gitOrganization().trim() || undefined;
    const tagsList = this.tags()
      .split(',')
      .map(t => t.trim())
      .filter(Boolean);
    const maxStudentsNum = this.maxStudents().trim()
      ? Number(this.maxStudents().trim())
      : undefined;
    const profsList = assigned.map(p => ({
      id: p.id,
      name: p.name,
      email: p.email,
      role: this.toCohortProfessorRole(p.role),
    }));
    const chosenDays = this.classDays();
    const classDaysList = OFFERED_CLASS_DAYS.filter(day => chosenDays.includes(day));
    // An edit that clears every day has to say so: an omitted key keeps the days already stored.
    const clearsClassDays =
      classDaysList.length === 0 &&
      readCohortSettings(this.initialCohort()?.settings).classDays.length > 0;
    const classDaysPayload: { classDays?: string[] } =
      classDaysList.length > 0 || clearsClassDays ? { classDays: classDaysList } : {};
    const settingsPayload: Record<string, unknown> = {
      modality: this.modality(),
      ...(dispNameVal ? { displayName: dispNameVal } : {}),
      ...(descVal ? { description: descVal, shortDescription: descVal } : {}),
      ...(longDescVal ? { longDescription: longDescVal } : {}),
      ...(colorVal ? { color: colorVal } : {}),
      ...(visVal ? { visibility: visVal } : {}),
      ...(tagsList.length > 0 ? { tags: tagsList } : {}),
      ...(gitOrg ? { gitOrganization: gitOrg } : {}),
      ...(startT ? { startTime: startT } : {}),
      ...(endT ? { endTime: endT } : {}),
      ...classDaysPayload,
      ...(classroomVal ? { classroom: classroomVal } : {}),
      ...(maxStudentsNum ? { maxStudents: maxStudentsNum } : {}),
      ...(enrollStart ? { enrollmentStartDate: enrollStart } : {}),
      ...(deadline ? { enrollmentDeadline: deadline } : {}),
      ...(profsList.length > 0 ? { professors: profsList } : {}),
    };

    const explicitProfessorsPayload: { professorId: string; role: CohortProfessorRole }[] =
      profsList.map(p => ({
        professorId: p.id,
        role: p.role === 'GESTOR' ? 'GESTOR' : 'PROFESSOR',
      }));

    return {
      courseBaseId: this.courseBaseId(),
      startDate: this.startDate().trim(),
      endDate: this.endDate().trim(),
      ...(gitOrg ? { organization: gitOrg } : {}),
      ...(primaryProfId ? { professorId: primaryProfId } : {}),
      ...(allProfIds ? { professorIds: allProfIds } : {}),
      ...(explicitProfessorsPayload.length > 0 ? { professors: explicitProfessorsPayload } : {}),
      settings: settingsPayload,
      aiEnabled: this.aiEnabled(),
    };
  }
}
