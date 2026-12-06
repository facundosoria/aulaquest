import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericConfirmModal,
  GenericCallout,
  GenericDateField,
  GenericIconName,
  GenericInput,
  GenericTimeField,
  GenericRadioGroup,
  GenericRadioOption,
  GenericSelect,
  GenericSelectOption,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { ACCENT_PRESETS } from '../../../../core/accent/accent-color';
import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';

import {
  CLASSROOM_MAX_LENGTH,
  COHORT_MODALITY_OPTIONS,
  COHORT_TAGS_MAX_LENGTH,
  COHORT_VISIBILITY_OPTIONS,
  CohortSettings,
  CourseGeneralLink,
  DEFAULT_INVITATION_LINK_TTL_HOURS,
  DEFAULT_REGISTRATION_ALERT_DAYS,
  DISPLAY_NAME_MAX_LENGTH,
  LONG_DESCRIPTION_MAX_LENGTH,
  MAX_INVITATION_LINK_TTL_HOURS,
  MAX_REGISTRATION_ALERT_DAYS,
  MAX_STUDENTS_LIMIT,
  MIN_INVITATION_LINK_TTL_HOURS,
  MIN_REGISTRATION_ALERT_DAYS,
  SHORT_DESCRIPTION_MAX_LENGTH,
  validateCohortTags,
  UpdateCohortConfigurationRequest,
} from '../../data-access/cohort-settings.models';
import { toLocalIsoDate } from '../../data-access/cohort-archive.models';
import { CourseBaseResponse } from '../../data-access/course-base.models';
import { CohortModality } from '../../data-access/course-cohort.models';
import { CohortColorPickerComponent } from '../cohort-color-picker/cohort-color-picker.component';
import { COURSES_HELP_TOPICS } from '../../help-topics';
import { CohortGeneralLinksComponent } from '../cohort-general-links/cohort-general-links.component';
import {
  CohortSettingsSectionComponent,
  CohortSettingsSectionState,
} from '../cohort-settings-section/cohort-settings-section.component';

/** Collapsible sections of the settings screen, in display order. */
export type CohortSettingsSection =
  | 'general'
  | 'appearance'
  | 'schedule'
  | 'enrollment'
  | 'links'
  | 'streaks'
  | 'integrations'
  | 'danger';

/** Icon shown next to the title of each section. */
const SECTION_ICONS: Readonly<Record<CohortSettingsSection, GenericIconName>> = {
  general: 'book',
  appearance: 'palette',
  schedule: 'calendar',
  enrollment: 'users',
  links: 'chat',
  streaks: 'trending-up',
  integrations: 'link',
  danger: 'alert',
};

/** Sections in display order. */
const SECTION_ORDER = Object.keys(SECTION_ICONS) as CohortSettingsSection[];

/** Section that holds each field the form can send, so a pending change marks it. */
const FIELD_SECTIONS: Readonly<Record<string, CohortSettingsSection>> = {
  courseBaseId: 'general',
  displayName: 'general',
  visibility: 'general',
  description: 'general',
  shortDescription: 'general',
  longDescription: 'general',
  tags: 'general',
  generalLinks: 'links',
  color: 'appearance',
  modality: 'schedule',
  classroom: 'schedule',
  startDate: 'schedule',
  endDate: 'schedule',
  startTime: 'schedule',
  endTime: 'schedule',
  enrollmentStartDate: 'enrollment',
  enrollmentDeadline: 'enrollment',
  maxStudents: 'enrollment',
  invitationLinkTtlHours: 'enrollment',
  registrationAlertDays: 'enrollment',
};

/**
 * Presentational form to edit the configurable data of a Course Cohort, split in
 * collapsible sections of which only one stays open. It only emits the fields
 * that changed, so untouched settings are never overwritten. The page projects
 * the goals and streaks panel (`[settingsStreaks]`), the integrations
 * panel (`[settingsIntegrations]`) and destructive actions (`[settingsDanger]`). The save
 * bar also covers the streaks panel, which reports its state through the `streaks*` inputs.
 *
 * The container is not a `<form>`: the projected integrations panel has its own
 * form, and nesting them would submit this one too.
 */
@Component({
  selector: 'app-cohort-settings-form',
  standalone: true,
  imports: [
    GenericButton,
    GenericConfirmModal,
    GenericCallout,
    GenericDateField,
    GenericInput,
    GenericTimeField,
    GenericRadioGroup,
    GenericSelect,
    GenericTextarea,
    CohortColorPickerComponent,
    CohortGeneralLinksComponent,
    CohortSettingsSectionComponent,
    HelpHintComponent,
    TPipe,
  ],
  template: `
    <div class="settings-form">
      <div class="sections">
        <app-cohort-settings-section
          data-section="general"
          [state]="sectionState('general')"
          [icon]="icons.general"
          [title]="'courses.settings.sections.general.title' | t"
          [summary]="summaries().general"
          [open]="openSection() === 'general'"
          (openChange)="toggleSection('general', $event)"
        >
          <div class="group">
            <!-- Subject, name and audience side by side: the three things that identify the course. -->
            <div class="three-columns">
              <div>
                <generic-select
                  class="subject-select"
                  [label]="'courses.settingsForm.subject' | t"
                  [hint]="subjectHint()"
                  [options]="subjectOptions()"
                  [disabled]="locked() || courseBasesLoading() || subjectOptions().length < 2"
                  [value]="selectsReady() ? courseBaseId() : ''"
                  (valueChange)="courseBaseId.set($event)"
                />
                @if (courseBasesUnavailable() && !locked()) {
                  <generic-button variant="link" size="sm" (click)="subjectsRetry.emit()">
                    {{ 'courses.settingsForm.subjectRetry' | t }}
                  </generic-button>
                }
              </div>

              <div>
                <generic-input
                  [label]="'courses.settingsForm.displayName' | t"
                  [placeholder]="'courses.settingsForm.displayNamePlaceholder' | t"
                  [maxlength]="displayNameMaxLength"
                  [error]="displayNameError()"
                  [disabled]="locked()"
                  [(value)]="displayName"
                />
                <div class="tpi-field name-foot">
                  <span class="foot">
                    <span class="tpi-messages">
                      <span class="tpi-hint">
                        {{
                          'courses.settingsForm.displayNameHint'
                            | t
                              : {
                                  suffix: subjectName() ? ' (' + subjectName() + ')' : '',
                                }
                        }}
                      </span>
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

              <generic-radio-group
                name="cohort-visibility"
                [label]="'courses.settingsForm.visibility' | t"
                [options]="visibilityOptions()"
                [value]="visibility()"
                (valueChange)="onVisibilityChange($event)"
              />
            </div>

            <div class="two-columns">
              <generic-textarea
                [label]="'courses.settingsForm.shortDescription' | t"
                [placeholder]="'courses.settingsForm.shortDescriptionPlaceholder' | t"
                [maxLength]="shortDescriptionMaxLength"
                [error]="shortDescriptionError()"
                [showCount]="true"
                [rows]="2"
                [disabled]="locked()"
                [(value)]="shortDescription"
              />

              <generic-textarea
                [label]="'courses.settingsForm.longDescription' | t"
                [placeholder]="'courses.settingsForm.longDescriptionPlaceholder' | t"
                [maxLength]="longDescriptionMaxLength"
                [error]="longDescriptionError()"
                [showCount]="true"
                [rows]="3"
                [disabled]="locked()"
                [(value)]="longDescription"
              />
            </div>

            <div>
              <generic-input
                [label]="'courses.settingsForm.tags' | t"
                [placeholder]="'courses.settingsForm.tagsPlaceholder' | t"
                [maxlength]="tagsMaxLength"
                [hint]="tagsHint()"
                [error]="tagsError()"
                [disabled]="locked()"
                [(value)]="tags"
              />
              <p class="hint">{{ 'courses.settingsForm.tagsHint' | t }}</p>
            </div>
          </div>
        </app-cohort-settings-section>

        <app-cohort-settings-section
          data-section="appearance"
          [state]="sectionState('appearance')"
          [icon]="icons.appearance"
          [title]="'courses.settings.sections.appearance.title' | t"
          [summary]="summaries().appearance"
          [open]="openSection() === 'appearance'"
          (openChange)="toggleSection('appearance', $event)"
        >
          <app-cohort-color-picker
            [disabled]="locked()"
            [courseName]="displayName() || subjectName()"
            [(color)]="color"
          />
        </app-cohort-settings-section>

        <app-cohort-settings-section
          data-section="schedule"
          [state]="sectionState('schedule')"
          [icon]="icons.schedule"
          [title]="'courses.settings.sections.schedule.title' | t"
          [summary]="summaries().schedule"
          [open]="openSection() === 'schedule'"
          (openChange)="toggleSection('schedule', $event)"
        >
          <div class="group">
            <div class="two-columns">
              <generic-select
                [label]="'courses.settingsForm.modality' | t"
                [options]="modalityOptions()"
                [disabled]="locked()"
                [value]="selectsReady() ? modality() : ''"
                (valueChange)="modality.set($event)"
              />
              <generic-input
                [label]="'courses.settingsForm.classroom' | t"
                [placeholder]="'courses.settingsForm.classroomPlaceholder' | t"
                [maxlength]="classroomMaxLength"
                [hint]="classroomHint()"
                [error]="classroomError()"
                [disabled]="locked()"
                [(value)]="classroom"
              />
            </div>

            <div class="four-columns">
              <generic-date-field
                [label]="'courses.settingsForm.startDate' | t"
                [disabled]="locked()"
                [(value)]="startDate"
              />
              <generic-date-field
                [label]="'courses.settingsForm.endDate' | t"
                [error]="datesError()"
                [min]="startDate()"
                [disabled]="locked()"
                [(value)]="endDate"
              />
              <generic-time-field
                [label]="'courses.settingsForm.startTime' | t"
                [disabled]="locked()"
                [(value)]="startTime"
              />
              <generic-time-field
                [label]="'courses.settingsForm.endTime' | t"
                [error]="timesError()"
                [disabled]="locked()"
                [(value)]="endTime"
              />
            </div>
          </div>
        </app-cohort-settings-section>

        <app-cohort-settings-section
          data-section="enrollment"
          [state]="sectionState('enrollment')"
          [icon]="icons.enrollment"
          [title]="'courses.settings.sections.enrollment.title' | t"
          [summary]="summaries().enrollment"
          [open]="openSection() === 'enrollment'"
          (openChange)="toggleSection('enrollment', $event)"
        >
          <div class="group">
            <!-- The section title is plain text, so the help sits here. -->
            <div class="help-row">
              <span class="legend-row">
                {{ 'courses.settingsForm.enrollment' | t }}
                <app-help-hint [topic]="help.enrollment" />
              </span>
              <span class="legend-row">
                {{ 'cohort.settings.invitations.legend' | t }}
                <app-help-hint [topic]="help.invitations" />
              </span>
            </div>

            <div class="two-columns">
              <generic-date-field
                [label]="'courses.settingsForm.enrollmentStart' | t"
                [disabled]="locked()"
                [(value)]="enrollmentStartDate"
              />
              <generic-date-field
                [label]="'courses.settingsForm.enrollmentDeadline' | t"
                [error]="enrollmentDatesError()"
                [min]="enrollmentDeadlineMin()"
                [disabled]="locked()"
                [(value)]="enrollmentDeadline"
              />
            </div>
            <p class="hint">
              {{ 'courses.settingsForm.enrollmentHint' | t }}
            </p>

            <div class="two-columns">
              <generic-input
                [label]="'courses.settingsForm.maxStudents' | t"
                type="number"
                [stepper]="false"
                [placeholder]="'courses.settingsForm.maxStudentsPlaceholder' | t"
                [hint]="'courses.settingsForm.maxStudentsHint' | t: { max: maxStudentsLimit }"
                [error]="maxStudentsError()"
                [disabled]="locked()"
                [(value)]="maxStudents"
              />
              <generic-input
                [label]="'cohort.settings.invitations.linkTtl' | t"
                type="number"
                [hint]="
                  'courses.settings.sections.enrollment.linkTtlHint'
                    | t
                      : {
                          min: minInvitationLinkTtlHours,
                          max: maxInvitationLinkTtlHours,
                          default: defaultInvitationLinkTtlHours,
                        }
                "
                [error]="invitationLinkTtlError()"
                [disabled]="locked()"
                [(value)]="invitationLinkTtlHours"
              />
            </div>

            <div class="two-columns">
              <generic-input
                [label]="'cohort.settings.invitations.alertDays' | t"
                type="number"
                [stepper]="false"
                [hint]="
                  'courses.settings.sections.advanced.alertDaysHint'
                    | t
                      : {
                          min: minRegistrationAlertDays,
                          max: maxRegistrationAlertDays,
                          default: defaultRegistrationAlertDays,
                        }
                "
                [error]="registrationAlertDaysError()"
                [disabled]="locked()"
                [(value)]="registrationAlertDays"
              />
            </div>
          </div>
        </app-cohort-settings-section>

        <!-- Links and channels the course uses (Discord, Meet, Drive...): administered here and
             only consumed on the General tab. Integrations keeps the technical connections. -->
        <app-cohort-settings-section
          data-section="links"
          [redStateDot]="true"
          [state]="sectionState('links')"
          [icon]="icons.links"
          [title]="'courses.settings.sections.links.title' | t"
          [summary]="summaries().links"
          [open]="openSection() === 'links'"
          (openChange)="toggleSection('links', $event)"
        >
          <div class="group">
            <p class="hint">{{ 'courses.settings.sections.links.hint' | t }}</p>
            <app-cohort-general-links [disabled]="locked()" [(links)]="generalLinks" />
          </div>
        </app-cohort-settings-section>

        <app-cohort-settings-section
          data-section="streaks"
          [icon]="icons.streaks"
          [title]="'courses.streaks.settings.title' | t"
          [summary]="'courses.streaks.settings.disclosureSummary' | t"
          [open]="openSection() === 'streaks'"
          (openChange)="toggleSection('streaks', $event)"
        >
          <div class="group">
            <ng-content select="[settingsStreaks]" />
          </div>
        </app-cohort-settings-section>

        <app-cohort-settings-section
          data-section="integrations"
          [redStateDot]="true"
          [state]="sectionState('integrations')"
          [icon]="icons.integrations"
          [title]="'courses.settings.sections.integrations.title' | t"
          [summary]="summaries().integrations"
          [open]="openSection() === 'integrations'"
          (openChange)="toggleSection('integrations', $event)"
        >
          <div class="group">
            <ng-content select="[settingsIntegrations]" />
          </div>
        </app-cohort-settings-section>

        <app-cohort-settings-section
          data-section="danger"
          tone="danger"
          [icon]="icons.danger"
          [title]="'courses.settings.sections.danger.title' | t"
          [summary]="'courses.settings.sections.danger.summary' | t"
          [open]="openSection() === 'danger'"
          (openChange)="toggleSection('danger', $event)"
        >
          <ng-content select="[settingsDanger]" />
        </app-cohort-settings-section>
      </div>

      @if (!readOnly()) {
        <!-- The callout sticks with the bar: a failed save stays in view next to the buttons. -->
        <div class="save-dock">
          @if (saveError()) {
            <generic-callout tone="danger" [title]="'courses.settings.saveBar.errorTitle' | t">
              <p>{{ saveError() }}</p>
            </generic-callout>
          }
          <div
            class="save-bar"
            role="region"
            [attr.aria-label]="'courses.settings.saveBar.aria' | t"
          >
            <p class="save-status" aria-live="polite">
              @if (submitHint()) {
                {{ submitHint() }}
              } @else if (hasChanges()) {
                <span class="dot" aria-hidden="true"></span>
                {{ changeCountLabel() }}
              } @else if (saveSuccess()) {
                {{ 'courses.settings.saveBar.saved' | t }}
              } @else {
                {{ 'courses.settings.saveBar.none' | t }}
              }
            </p>
            <div class="actions">
              <generic-button
                variant="ghost"
                destructive
                [disabled]="locked() || !hasChanges()"
                (click)="confirmingDiscard.set(true)"
              >
                {{ 'courses.settingsForm.discard' | t }}
              </generic-button>
              <generic-button
                variant="primary"
                [disabled]="locked() || !hasChanges()"
                (click)="submit()"
              >
                {{
                  (submitting() ? 'courses.common.saving' : 'courses.settingsForm.saveChanges') | t
                }}
              </generic-button>
            </div>
          </div>
        </div>
      }
    </div>

    <!-- Discarding drops every change of the form at once and cannot be undone. -->
    <generic-confirm-modal
      destructive
      [(open)]="confirmingDiscard"
      [title]="'courses.settingsForm.discardConfirm.title' | t"
      [message]="'courses.settingsForm.discardConfirm.message' | t"
      [confirmLabel]="'courses.settingsForm.discardConfirm.confirm' | t"
      [cancelLabel]="'courses.settingsForm.discardConfirm.cancel' | t"
      (confirmed)="discard()"
    />
  `,
  styleUrl: './cohort-settings-form.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortSettingsFormComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly settings = input.required<CohortSettings>();
  readonly initialStartDate = input.required<string>();
  readonly initialEndDate = input.required<string>();
  readonly courseBaseName = input('');
  /** Subject the cohort belongs to, as saved. */
  readonly initialCourseBaseId = input('');
  /** Active subjects the cohort can move to. */
  readonly courseBases = input<CourseBaseResponse[]>([]);
  /** The subjects could not be read: only the current one is offered. */
  readonly courseBasesUnavailable = input(false);
  /** The subjects are still being read: the select waits for them. */
  readonly courseBasesLoading = input(false);
  readonly readOnly = input(false);
  readonly submitting = input(false);
  /** External groups (Telegram, Discord) that are already linked. */
  readonly connectedGroups = input(0);
  /** Whether the cohort has a GitHub organization linked (canonical GET state). */
  readonly gitConnected = input(false);
  /** Message of the last failed save, shown in the save bar. */
  readonly saveError = input('');
  /** Whether the last save succeeded, shown in the save bar until something changes. */
  readonly saveSuccess = input(false);
  /** Whether the streaks panel holds unsaved changes, which this save bar also saves. */
  readonly streaksDirty = input(false);
  /** Whether those streak changes cannot be saved as they are typed. */
  readonly streaksInvalid = input(false);
  /** Section the screen opens and brings into view on its first render, when a link asks for one. */
  readonly initialSection = input<CohortSettingsSection | null>(null);

  readonly saved = output<UpdateCohortConfigurationRequest>();
  /** The save bar discarded its changes, so the streaks panel has to discard its own. */
  readonly discarded = output<void>();
  /** The save bar stopped at the streaks section, which has to show what to fix. */
  readonly streaksInvalidSubmitted = output<void>();
  /** Asks to read the subjects again after they failed. */
  readonly subjectsRetry = output<void>();
  /**
   * Whether the form holds unsaved changes. Emitted from an effect, which runs once the
   * inputs are bound: a parent reading `hasChanges()` through a query could run first.
   */
  readonly dirtyChange = output<boolean>();

  readonly icons = SECTION_ICONS;
  readonly displayNameMaxLength = DISPLAY_NAME_MAX_LENGTH;
  readonly shortDescriptionMaxLength = SHORT_DESCRIPTION_MAX_LENGTH;
  readonly longDescriptionMaxLength = LONG_DESCRIPTION_MAX_LENGTH;
  readonly maxStudentsLimit = MAX_STUDENTS_LIMIT;
  readonly classroomMaxLength = CLASSROOM_MAX_LENGTH;
  readonly tagsMaxLength = COHORT_TAGS_MAX_LENGTH;
  readonly defaultInvitationLinkTtlHours = DEFAULT_INVITATION_LINK_TTL_HOURS;

  /** Help of the enrollment and invitation fields, beside their legends. */
  protected readonly help = COURSES_HELP_TOPICS;
  readonly minInvitationLinkTtlHours = MIN_INVITATION_LINK_TTL_HOURS;
  readonly maxInvitationLinkTtlHours = MAX_INVITATION_LINK_TTL_HOURS;
  readonly defaultRegistrationAlertDays = DEFAULT_REGISTRATION_ALERT_DAYS;
  readonly minRegistrationAlertDays = MIN_REGISTRATION_ALERT_DAYS;
  readonly maxRegistrationAlertDays = MAX_REGISTRATION_ALERT_DAYS;
  readonly modalityOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return COHORT_MODALITY_OPTIONS.map(option => ({ ...option, label: this.i18n.t(option.label) }));
  });
  readonly visibilityOptions = computed<GenericRadioOption[]>(() => {
    this.i18n.lang();
    return COHORT_VISIBILITY_OPTIONS.map(option => ({
      ...option,
      label: this.i18n.t(option.label),
      disabled: this.locked(),
    }));
  });

  /**
   * Subjects offered, sorted by name. The current subject is always one of them, even when it
   * was deactivated or the list could not be read, so the select never shows an empty value.
   */
  readonly subjectOptions = computed<GenericSelectOption[]>(() => {
    const options = this.courseBases()
      .map(base => ({ value: base.id, label: base.name }))
      .sort((a, b) => a.label.localeCompare(b.label, 'es', { sensitivity: 'base' }));
    const currentId = this.initialCourseBaseId();
    if (currentId && !options.some(option => option.value === currentId)) {
      options.unshift({ value: currentId, label: this.courseBaseName() });
    }
    return options;
  });

  /** The only open section; all of them start closed so the screen opens on the summaries. */
  readonly openSection = signal<CohortSettingsSection | null>(null);

  readonly courseBaseId = linkedSignal(() => this.initialCourseBaseId());
  /** Name of the subject picked in the form, which the name hint and the summary show. */
  readonly subjectName = computed(
    () =>
      this.subjectOptions().find(option => option.value === this.courseBaseId())?.label ??
      this.courseBaseName(),
  );
  /** Tells what moving the course keeps, or why there is nothing else to pick. */
  readonly subjectHint = computed(() => {
    this.i18n.lang();
    if (this.courseBasesLoading()) return this.i18n.t('courses.settingsForm.subjectLoading');
    if (this.courseBasesUnavailable())
      return this.i18n.t('courses.settingsForm.subjectUnavailable');
    return this.courseBaseId() !== this.initialCourseBaseId()
      ? this.i18n.t('courses.settingsForm.subjectChangeHint', { name: this.subjectName() })
      : this.i18n.t('courses.settingsForm.subjectHint');
  });
  readonly displayName = linkedSignal(() => this.settings().displayName);
  readonly shortDescription = linkedSignal(() => this.settings().shortDescription);
  readonly longDescription = linkedSignal(() => this.settings().longDescription);
  readonly generalLinks = linkedSignal<CourseGeneralLink[]>(
    () => this.settings().generalLinks ?? [],
  );
  readonly color = linkedSignal(() => this.settings().color);
  readonly visibility = linkedSignal<'PUBLIC' | 'PRIVATE'>(
    () => this.settings().visibility || 'PRIVATE',
  );
  readonly tags = linkedSignal(() => this.settings().tags.join(', '));
  readonly modality = linkedSignal<string>(() => this.settings().modality);
  readonly startDate = linkedSignal(() => this.initialStartDate());
  readonly endDate = linkedSignal(() => this.initialEndDate());
  readonly startTime = linkedSignal(() => this.settings().startTime);
  readonly endTime = linkedSignal(() => this.settings().endTime);
  readonly classroom = linkedSignal(() => this.settings().classroom);
  readonly enrollmentStartDate = linkedSignal(() => this.settings().enrollmentStartDate);
  readonly enrollmentDeadline = linkedSignal(() => this.settings().enrollmentDeadline);
  readonly maxStudents = linkedSignal(() => this.settings().maxStudents?.toString() ?? '');
  readonly invitationLinkTtlHours = linkedSignal(() =>
    String(this.settings().invitationLinkTtlHours ?? DEFAULT_INVITATION_LINK_TTL_HOURS),
  );
  readonly registrationAlertDays = linkedSignal(() =>
    String(this.settings().registrationAlertDays ?? DEFAULT_REGISTRATION_ALERT_DAYS),
  );

  readonly submitHint = signal('');
  /** Whether «Descartar cambios» is asking before it drops every change of the form. */
  readonly confirmingDiscard = signal(false);

  /**
   * GenericSelect binds the native value before rendering its options, so the
   * first value would not be selected. The selects receive their value once
   * the options exist.
   */
  readonly selectsReady = signal(false);

  constructor() {
    afterNextRender(() => this.selectsReady.set(true));
    afterNextRender(
      () => {
        const section = this.initialSection();
        if (!section) return;
        this.openSection.set(section);
        this.host.nativeElement
          .querySelector<HTMLElement>(`[data-section="${section}"]`)
          ?.scrollIntoView({ block: 'start' });
      },
      { injector: this.injector },
    );
    effect(() => this.dirtyChange.emit(this.hasChanges()));
  }

  readonly locked = computed(() => this.readOnly() || this.submitting());

  /** Opens `section` and closes the rest, or closes it when the user collapses it. */
  toggleSection(section: CohortSettingsSection, open: boolean): void {
    if (open) {
      this.openSection.set(section);
    } else if (this.openSection() === section) {
      this.openSection.set(null);
    }
  }

  onVisibilityChange(value: string | undefined): void {
    if (value === 'PUBLIC' || value === 'PRIVATE') {
      this.visibility.set(value);
    }
  }

  readonly displayNameError = computed(() => {
    this.i18n.lang();
    return this.displayName().trim().length > DISPLAY_NAME_MAX_LENGTH
      ? this.i18n.t('courses.settingsForm.errors.maxLength', { max: DISPLAY_NAME_MAX_LENGTH })
      : '';
  });

  readonly shortDescriptionError = computed(() => {
    this.i18n.lang();
    return this.shortDescription().length > SHORT_DESCRIPTION_MAX_LENGTH
      ? this.i18n.t('courses.settingsForm.errors.maxLength', {
          max: SHORT_DESCRIPTION_MAX_LENGTH,
        })
      : '';
  });

  readonly longDescriptionError = computed(() => {
    this.i18n.lang();
    return this.longDescription().length > LONG_DESCRIPTION_MAX_LENGTH
      ? this.i18n.t('courses.settingsForm.errors.maxLength', {
          max: LONG_DESCRIPTION_MAX_LENGTH,
        })
      : '';
  });

  readonly datesError = computed(() => {
    this.i18n.lang();
    const start = this.startDate();
    const end = this.endDate();
    if (!start || !end) return this.i18n.t('courses.settingsForm.errors.datesRequired');
    return end < start ? this.i18n.t('courses.settingsForm.errors.endBeforeStart') : '';
  });

  readonly timesError = computed(() => {
    this.i18n.lang();
    const start = this.startTime();
    const end = this.endTime();
    return start && end && end <= start
      ? this.i18n.t('courses.settingsForm.errors.timesOrder')
      : '';
  });

  readonly classroomError = computed(() => {
    this.i18n.lang();
    return this.classroom().trim().length > CLASSROOM_MAX_LENGTH
      ? this.i18n.t('courses.settingsForm.errors.maxLength', { max: CLASSROOM_MAX_LENGTH })
      : '';
  });

  readonly classroomHint = computed(
    () => `${this.classroom().length} / ${this.classroomMaxLength}`,
  );
  readonly tagsHint = computed(() => `${this.tags().length} / ${this.tagsMaxLength}`);
  readonly tagsError = computed(() => {
    this.i18n.lang();
    return validateCohortTags(this.tags(), (k, p) => this.i18n.t(k, p));
  });

  readonly enrollmentDatesError = computed(() => {
    this.i18n.lang();
    const start = this.enrollmentStartDate();
    const end = this.enrollmentDeadline();
    if (start && end && end < start) {
      return this.i18n.t('courses.cohortForm.errors.deadlineBeforeOpen');
    }
    if (end && this.endDate() && end > this.endDate()) {
      return this.i18n.t('courses.cohortForm.errors.deadlineAfterEnd');
    }
    if (this.deadlineMovedToPast()) {
      return this.i18n.t('courses.cohortForm.errors.deadlineInPast');
    }
    return '';
  });

  /**
   * A new enrollment deadline can't be a day that already passed. A saved deadline that has
   * already passed stays valid untouched, so the rest of the settings of a course whose
   * enrollment closed can still be saved.
   */
  private readonly deadlineMovedToPast = computed(() => {
    const end = this.enrollmentDeadline();
    return (
      Boolean(end) && end !== this.settings().enrollmentDeadline && end < toLocalIsoDate(new Date())
    );
  });

  /**
   * Earliest day the deadline picker offers: today or the enrollment opening, whichever is later.
   * While the deadline is still the saved one and it already passed, the floor goes down to it:
   * the date field marks any value under its minimum as out of range, and an untouched saved
   * deadline is valid ({@link deadlineMovedToPast} keeps refusing any other past day).
   */
  readonly enrollmentDeadlineMin = computed(() => {
    const today = toLocalIsoDate(new Date());
    const start = this.enrollmentStartDate();
    const floor = start && start > today ? start : today;
    const saved = this.settings().enrollmentDeadline;
    const untouched = Boolean(saved) && this.enrollmentDeadline() === saved;
    return untouched && saved < floor ? saved : floor;
  });

  /** Student limit typed by the user: null when empty, NaN when it is not a valid number. */
  private readonly parsedMaxStudents = computed<number | null>(() => {
    const value = this.maxStudents().trim();
    if (!value) return null;
    return /^\d+$/.test(value) ? Number(value) : Number.NaN;
  });

  readonly maxStudentsError = computed(() => {
    this.i18n.lang();
    const value = this.parsedMaxStudents();
    if (value === null) return '';
    return Number.isNaN(value) || value < 1 || value > MAX_STUDENTS_LIMIT
      ? this.i18n.t('courses.settingsForm.errors.maxStudentsRange', { max: MAX_STUDENTS_LIMIT })
      : '';
  });

  /** Typed TTL: null when empty, NaN when it is not a valid number. */
  private readonly parsedInvitationLinkTtl = computed<number | null>(() =>
    parseOptionalInteger(this.invitationLinkTtlHours()),
  );

  /** Typed alert delay: null when empty, NaN when it is not a valid number. */
  private readonly parsedRegistrationAlertDays = computed<number | null>(() =>
    parseOptionalInteger(this.registrationAlertDays()),
  );

  readonly invitationLinkTtlError = computed(() => {
    this.i18n.lang();
    const value = this.parsedInvitationLinkTtl();
    if (value === null) return '';
    return Number.isNaN(value) ||
      value < MIN_INVITATION_LINK_TTL_HOURS ||
      value > MAX_INVITATION_LINK_TTL_HOURS
      ? this.i18n.t('cohort.settings.invitations.linkTtlError', {
          min: MIN_INVITATION_LINK_TTL_HOURS,
          max: MAX_INVITATION_LINK_TTL_HOURS,
        })
      : '';
  });

  readonly registrationAlertDaysError = computed(() => {
    this.i18n.lang();
    const value = this.parsedRegistrationAlertDays();
    if (value === null) return '';
    return Number.isNaN(value) ||
      value < MIN_REGISTRATION_ALERT_DAYS ||
      value > MAX_REGISTRATION_ALERT_DAYS
      ? this.i18n.t('cohort.settings.invitations.alertDaysError', {
          min: MIN_REGISTRATION_ALERT_DAYS,
          max: MAX_REGISTRATION_ALERT_DAYS,
        })
      : '';
  });

  /** Sections that hold at least one field with an error. */
  readonly invalidSections = computed<ReadonlySet<CohortSettingsSection>>(() => {
    const invalid = new Set<CohortSettingsSection>();
    if (
      this.displayNameError() ||
      this.shortDescriptionError() ||
      this.longDescriptionError() ||
      this.tagsError()
    ) {
      invalid.add('general');
    }
    if (this.classroomError() || this.datesError() || this.timesError()) invalid.add('schedule');
    if (
      this.enrollmentDatesError() ||
      this.maxStudentsError() ||
      this.invitationLinkTtlError() ||
      this.registrationAlertDaysError()
    ) {
      invalid.add('enrollment');
    }
    if (this.streaksInvalid()) invalid.add('streaks');
    return invalid;
  });

  /** First section, in display order, that holds a field with an error. */
  private readonly firstInvalidSection = computed<CohortSettingsSection | null>(
    () => SECTION_ORDER.find(section => this.invalidSections().has(section)) ?? null,
  );

  private readonly parsedTags = computed<string[]>(() =>
    this.tags()
      .split(',')
      .map(t => t.trim())
      .filter(Boolean),
  );

  /**
   * Settings as currently typed in the form. The legacy Git organization is left out: it is
   * read-only and managed by the GitHub App flow, so an unrelated edit must never send it.
   */
  private readonly currentSettings = computed<Omit<CohortSettings, 'gitOrganization'>>(() => {
    const saved = this.settings();
    const shortDesc = this.shortDescription().trim();
    const longDesc = this.longDescription().trim();

    return {
      displayName: this.displayName().trim(),
      // Legacy key kept as a copy of the short description for older readers.
      description: shortDesc !== saved.shortDescription ? shortDesc : saved.description,
      shortDescription: shortDesc,
      longDescription: longDesc,
      generalLinks: this.generalLinks(),
      color: this.color(),
      modality: this.modality() as CohortModality | '',
      startTime: this.startTime(),
      endTime: this.endTime(),
      // This form does not edit the class days yet: the saved ones go through as they are, so the
      // same reference is never reported as a change.
      classDays: saved.classDays,
      classroom: this.classroom().trim(),
      enrollmentStartDate: this.enrollmentStartDate(),
      enrollmentDeadline: this.enrollmentDeadline(),
      maxStudents: this.parsedMaxStudents(),
      tags: this.parsedTags(),
      visibility: this.visibility(),
      invitationLinkTtlHours: this.parsedInvitationLinkTtl(),
      registrationAlertDays: this.parsedRegistrationAlertDays(),
    };
  });

  /** Fields that differ from the saved configuration, ready to send to the backend. */
  readonly changes = computed<UpdateCohortConfigurationRequest>(() => {
    const saved = this.settings();
    const current = this.currentSettings();
    const settings: Record<string, unknown> = {};
    for (const key of Object.keys(current) as (keyof Omit<CohortSettings, 'gitOrganization'>)[]) {
      const value = current[key];
      if (key === 'tags') {
        const currentTags = current.tags;
        const savedTags = saved.tags || [];
        if (JSON.stringify(currentTags) !== JSON.stringify(savedTags)) {
          settings['tags'] = currentTags.length === 0 ? null : currentTags;
        }
      } else if (key === 'generalLinks') {
        const currentLinks = current.generalLinks || [];
        const savedLinks = saved.generalLinks || [];
        if (JSON.stringify(currentLinks) !== JSON.stringify(savedLinks)) {
          settings['generalLinks'] = currentLinks;
        }
      } else if (key === 'invitationLinkTtlHours' || key === 'registrationAlertDays') {
        // The form shows the product default when the cohort stores none, so
        // an untouched field is compared against that default: saving other
        // settings must not pin a value the professor never chose.
        const fallback =
          key === 'invitationLinkTtlHours'
            ? DEFAULT_INVITATION_LINK_TTL_HOURS
            : DEFAULT_REGISTRATION_ALERT_DAYS;
        if (value !== (saved[key] ?? fallback)) {
          settings[key] = value;
        }
      } else {
        // An emptied value is sent as null so the backend removes the key.
        if (value !== saved[key]) settings[key] = value === '' ? null : value;
      }
    }
    const changes: UpdateCohortConfigurationRequest = {};
    if (this.courseBaseId() && this.courseBaseId() !== this.initialCourseBaseId()) {
      changes.courseBaseId = this.courseBaseId();
    }
    if (this.startDate() !== this.initialStartDate()) changes.startDate = this.startDate();
    if (this.endDate() !== this.initialEndDate()) changes.endDate = this.endDate();
    if (Object.keys(settings).length > 0) changes.settings = settings;
    return changes;
  });

  readonly hasChanges = computed(
    () => Object.keys(this.changes()).length > 0 || this.streaksDirty(),
  );

  /** Sections holding at least one unsaved change. */
  readonly changedSections = computed<ReadonlySet<CohortSettingsSection>>(() => {
    const { settings, ...topLevel } = this.changes();
    const keys = [...Object.keys(topLevel), ...Object.keys(settings ?? {})];
    return new Set(keys.map(key => FIELD_SECTIONS[key]).filter(Boolean));
  });

  /**
   * Number of fields with unsaved changes, counting the streaks as one. The legacy
   * `description` copy travels with the short description, so each field counts once.
   */
  readonly changeCount = computed(() => {
    const { settings, ...topLevel } = this.changes();
    const fields = new Set([...Object.keys(topLevel), ...Object.keys(settings ?? {})]);
    fields.delete('description');
    return fields.size + (this.streaksDirty() ? 1 : 0);
  });

  /** Save bar text for the pending changes, in singular or plural. */
  readonly changeCountLabel = computed(() => {
    this.i18n.lang();
    const count = this.changeCount();
    return count === 1
      ? this.i18n.t('courses.settings.saveBar.countOne')
      : this.i18n.t('courses.settings.saveBar.countMany', { count });
  });

  /** An invalid field outweighs a pending change; the danger zone holds no fields. */
  sectionState(section: CohortSettingsSection): CohortSettingsSectionState {
    if (this.invalidSections().has(section)) return 'invalid';
    return this.changedSections().has(section) ? 'modified' : 'idle';
  }

  /** One-line description of each section, shown while it is closed. */
  readonly summaries = computed<
    Record<Exclude<CohortSettingsSection, 'danger' | 'streaks'>, string>
  >(() => {
    this.i18n.lang();
    const withPending = (section: CohortSettingsSection, parts: string[]): string => {
      const state = this.sectionState(section);
      return joinParts(
        state === 'idle'
          ? parts
          : [this.i18n.t(`courses.settings.sections.state.${state}`), ...parts],
      );
    };

    return {
      general: withPending('general', this.generalSummary()),
      appearance: withPending('appearance', this.appearanceSummary()),
      schedule: withPending('schedule', this.scheduleSummary()),
      enrollment: withPending('enrollment', this.enrollmentSummary()),
      links: withPending('links', this.linksSummary()),
      integrations: withPending('integrations', this.integrationsSummary()),
    };
  });

  private generalSummary(): string[] {
    const tags = this.parsedTags().length;
    return [
      // With a name of its own the subject goes beside it, so a pending move shows here too.
      this.displayName().trim(),
      this.subjectName(),
      this.i18n.t('courses.settings.sections.general.visibleFor', {
        audience: this.i18n.t(`courses.settings.sections.general.audience.${this.visibility()}`),
      }),
      tags > 0 ? this.i18n.t('courses.settings.sections.general.tags', { count: tags }) : '',
    ];
  }

  private appearanceSummary(): string[] {
    const color = this.color().trim();
    if (!color) return [this.i18n.t('courses.settings.sections.appearance.colorNone')];
    const preset = ACCENT_PRESETS.find(item => item.hex.toLowerCase() === color.toLowerCase());
    const name = preset
      ? this.i18n.t(preset.labelKey)
      : this.i18n.t('courses.settings.sections.appearance.custom');
    return [
      this.i18n.t('courses.settings.sections.appearance.color', {
        value: `${name} (${color.toUpperCase()})`,
      }),
    ];
  }

  private scheduleSummary(): string[] {
    const modality = this.modality();
    const start = this.startTime();
    const end = this.endTime();
    const label = (key: string, value: string): string =>
      value ? this.i18n.t(`courses.settings.sections.schedule.${key}`, { value }) : '';
    return [
      label('modality', modality ? this.i18n.t(`courses.modality.${modality}`) : ''),
      label(
        'dates',
        this.startDate() && this.endDate()
          ? `${this.formatDate(this.startDate())}–${this.formatDate(this.endDate())}`
          : '',
      ),
      label('time', start && end ? `${start}–${end}` : ''),
    ];
  }

  private enrollmentSummary(): string[] {
    const today = toLocalIsoDate(new Date());
    const opens = this.enrollmentStartDate();
    const closes = this.enrollmentDeadline();
    let status: string;
    if (opens && opens > today) {
      status = this.i18n.t('courses.settings.sections.enrollment.opensOn', {
        date: this.formatDate(opens),
      });
    } else if (closes && closes < today) {
      status = this.i18n.t('courses.settings.sections.enrollment.closed');
    } else {
      status = this.i18n.t('courses.settings.sections.enrollment.open');
    }
    const max = this.parsedMaxStudents();
    return [
      status,
      max !== null && !Number.isNaN(max)
        ? this.i18n.t('courses.settings.sections.enrollment.maxSummary', { max })
        : '',
    ];
  }

  private linksSummary(): string[] {
    const count = this.generalLinks().filter(link => link.url.trim()).length;
    if (count === 0) return [this.i18n.t('courses.settings.sections.links.none')];
    return [
      this.i18n.t(
        count === 1
          ? 'courses.settings.sections.links.one'
          : 'courses.settings.sections.links.many',
        { count },
      ),
    ];
  }

  private integrationsSummary(): string[] {
    const count = this.connectedGroups() + (this.gitConnected() ? 1 : 0);
    if (count === 0) return [this.i18n.t('courses.settings.sections.integrations.none')];
    return [
      this.i18n.t(
        count === 1
          ? 'courses.settings.sections.integrations.one'
          : 'courses.settings.sections.integrations.many',
        { count },
      ),
    ];
  }

  /** Formats an ISO date (`yyyy-MM-dd`) with the platform date format (SYS-03/SYS-04). */
  private formatDate(isoDate: string): string {
    return this.regionalFormat.date(isoDate, 'UTC');
  }

  submit(): void {
    if (this.locked()) return;
    const invalidSection = this.firstInvalidSection();
    if (invalidSection) {
      if (invalidSection === 'streaks') this.streaksInvalidSubmitted.emit();
      this.submitHint.set(this.i18n.t('courses.settingsForm.reviewFields'));
      this.revealSection(invalidSection);
      return;
    }
    if (!this.hasChanges()) {
      this.submitHint.set(this.i18n.t('courses.settingsForm.noChanges'));
      return;
    }
    this.submitHint.set('');
    this.saved.emit(this.changes());
  }

  discard(): void {
    const saved = this.settings();
    this.courseBaseId.set(this.initialCourseBaseId());
    this.displayName.set(saved.displayName);
    this.shortDescription.set(saved.shortDescription);
    this.longDescription.set(saved.longDescription);
    this.generalLinks.set(saved.generalLinks ?? []);
    this.color.set(saved.color);
    this.visibility.set(saved.visibility);
    this.tags.set((saved.tags || []).join(', '));
    this.modality.set(saved.modality);
    this.startDate.set(this.initialStartDate());
    this.endDate.set(this.initialEndDate());
    this.startTime.set(saved.startTime);
    this.endTime.set(saved.endTime);
    this.classroom.set(saved.classroom);
    this.enrollmentStartDate.set(saved.enrollmentStartDate);
    this.enrollmentDeadline.set(saved.enrollmentDeadline);
    this.maxStudents.set(saved.maxStudents?.toString() ?? '');
    this.invitationLinkTtlHours.set(
      String(saved.invitationLinkTtlHours ?? DEFAULT_INVITATION_LINK_TTL_HOURS),
    );
    this.registrationAlertDays.set(
      String(saved.registrationAlertDays ?? DEFAULT_REGISTRATION_ALERT_DAYS),
    );
    this.submitHint.set('');
    this.discarded.emit();
  }

  /** Opens the section with an invalid field and moves the focus to that field. */
  private revealSection(section: CohortSettingsSection): void {
    this.openSection.set(section);
    afterNextRender(
      () => {
        const body = this.host.nativeElement.querySelector(`[data-section="${section}"]`);
        const field =
          body?.querySelector<HTMLElement>('[aria-invalid="true"]') ??
          body?.querySelector<HTMLElement>('input, textarea, select');
        field?.focus();
      },
      { injector: this.injector },
    );
  }
}

/** Joins the non-empty parts of a summary with a middle dot. */
function joinParts(parts: string[]): string {
  return parts.filter(Boolean).join(' · ');
}

/** Parses an optional integer typed in a text field: null when blank, NaN when malformed. */
function parseOptionalInteger(value: string): number | null {
  const trimmed = value.trim();
  if (!trimmed) return null;
  return /^\d+$/.test(trimmed) ? Number(trimmed) : Number.NaN;
}
