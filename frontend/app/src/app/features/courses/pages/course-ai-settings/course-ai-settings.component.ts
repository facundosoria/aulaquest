import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { finalize } from 'rxjs';

import { GenericConfirmModal } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { CourseAiUnsavedChangesRegistry } from '../../data-access/course-ai-unsaved-changes.guard';
import { cohortReadOnlyReasonKey } from '../../data-access/cohort-read-only';
import { cohortIdFromRoute } from '../../data-access/cohort-route';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortFacade } from '../../data-access/cohort.facade';
import { UpdateCohortConfigurationRequest } from '../../data-access/cohort-settings.models';
import { CoursesService } from '../../data-access/courses.service';
import { configurationErrorMessage } from '../../data-access/cohort-configuration-error';
import { CourseAiSettingsBarComponent } from '../../ui/course-ai-settings-bar/course-ai-settings-bar.component';
import { CourseAiSettingsFormComponent } from '../../ui/course-ai-settings-form/course-ai-settings-form.component';

/** How long "Cambios guardados" stays; the form's fade animation lasts exactly this long. */
const SAVED_MESSAGE_MS = 2500;

function preferenceSwitch(cohortId: () => string | undefined, saved: () => boolean) {
  return linkedSignal<{ id: string | undefined; saved: boolean }, boolean>({
    source: () => ({ id: cohortId(), saved: saved() }),
    computation: (source, previous) =>
      previous && previous.source.id === source.id && previous.value !== previous.source.saved
        ? previous.value
        : source.saved,
  });
}

/** Edits the saved course AI preferences and keeps the shared cohort context in sync. */
@Component({
  selector: 'app-course-ai-settings',
  imports: [
    CourseAiSettingsBarComponent,
    CourseAiSettingsFormComponent,
    GenericConfirmModal,
    TPipe,
  ],
  templateUrl: './course-ai-settings.component.html',
  styles: ':host { display: block; }',
  host: { '(window:beforeunload)': 'onBeforeUnload($event)' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseAiSettingsComponent {
  protected readonly facade = inject(CohortContextFacade);
  private readonly service = inject(CoursesService);
  private readonly list = inject(CohortFacade);
  private readonly i18n = inject(I18nPort);
  private readonly route = inject(ActivatedRoute);
  private readonly registry = inject(CourseAiUnsavedChangesRegistry);
  /** `form` in the AI sections; `bar` is the one-line version of the calibration hub. */
  readonly layout = input<'form' | 'bar'>('form');
  readonly isLeaveConfirmationOpen = signal(false);
  private pendingLeave: Promise<boolean> | null = null;
  private resolveLeave: ((allow: boolean) => void) | null = null;

  constructor() {
    this.registry.register(this);
    // The cached calibration status may have changed while the teacher was away.
    const cohortId = cohortIdFromRoute(this.route);
    if (cohortId && this.facade.cohort()?.id === cohortId) this.facade.refresh();
    inject(DestroyRef).onDestroy(() => {
      clearTimeout(this.hideSaved);
      this.registry.unregister(this);
      this.finishLeave(false);
    });
  }

  /** The router holds navigation while the person decides whether to discard. */
  canLeave(): boolean | Promise<boolean> {
    if (!this.dirty() || this.readOnly()) return true;
    if (this.pendingLeave) return this.pendingLeave;
    this.isLeaveConfirmationOpen.set(true);
    this.pendingLeave = new Promise<boolean>(resolve => {
      this.resolveLeave = resolve;
    });
    return this.pendingLeave;
  }

  confirmLeave(): void {
    if (!this.resolveLeave) return;
    this.finishLeave(true);
  }

  cancelLeave(): void {
    this.finishLeave(false);
  }

  /** Ask the browser before a tab closes or reloads with unsaved editable settings. */
  onBeforeUnload(event: BeforeUnloadEvent): void {
    if (this.dirty() && !this.readOnly()) event.preventDefault();
  }

  private finishLeave(allow: boolean): void {
    const resolve = this.resolveLeave;
    this.resolveLeave = null;
    this.pendingLeave = null;
    this.isLeaveConfirmationOpen.set(false);
    resolve?.(allow);
  }

  private hideSaved: ReturnType<typeof setTimeout> | undefined;
  readonly saving = signal(false);
  readonly success = signal(false);
  readonly error = signal('');
  readonly requested = computed(
    () => this.facade.cohort()?.aiEnabled !== true && !!this.facade.cohort()?.aiRequestedAt,
  );
  readonly savedAi = computed(() => (this.facade.cohort()?.aiEnabled ?? true) || this.requested());
  readonly savedAuthoring = computed(() => this.facade.cohort()?.authoringEnabled === true);
  readonly aiSwitch = preferenceSwitch(() => this.facade.cohort()?.id, this.savedAi);
  readonly authoringSwitch = preferenceSwitch(() => this.facade.cohort()?.id, this.savedAuthoring);
  readonly aiChanged = computed(() => this.aiSwitch() !== this.savedAi());
  readonly authoringChanged = computed(() => this.authoringSwitch() !== this.savedAuthoring());
  readonly dirty = computed(() => this.aiChanged() || this.authoringChanged());
  /** AI is asked for but there is no approved calibration yet: it turns on by itself later. */
  readonly pendingCalibration = computed(
    () => this.requested() || this.facade.cohort()?.calibrationStatus !== 'APPROVED',
  );
  readonly readOnlyReason = computed(() => {
    this.i18n.lang();
    const key = cohortReadOnlyReasonKey(this.facade.cohort()?.status, this.facade.hasWriteRole());
    return key ? this.i18n.t(key) : '';
  });
  /** Whether the form is locked: for a reason it shows, and also while the cohort reloads. */
  readonly readOnly = computed(() => this.readOnlyReason() !== '' || !this.facade.canWrite());
  readonly locked = computed(() => this.readOnly() || this.saving());
  readonly calibrationHint = computed(() => {
    this.i18n.lang();
    if (this.requested()) return this.i18n.t('courses.settings.aiRequested');
    const status = this.facade.cohort()?.calibrationStatus;
    return status && status !== 'APPROVED' ? this.i18n.t('courses.settings.aiRequestOnSave') : '';
  });
  readonly authoringHint = computed(() =>
    this.i18n.t(
      this.authoringSwitch() && !this.aiSwitch()
        ? 'courses.settings.authoringNeedsAiHint'
        : 'courses.settings.authoringHint',
    ),
  );
  discard(): void {
    this.aiSwitch.set(this.savedAi());
    this.authoringSwitch.set(this.savedAuthoring());
    this.error.set('');
    this.success.set(false);
  }
  save(): void {
    const cohort = this.facade.cohort();
    if (!cohort || this.locked() || !this.dirty()) return;
    const changes: UpdateCohortConfigurationRequest = {};
    if (this.aiSwitch() !== this.savedAi()) changes.aiEnabled = this.aiSwitch();
    if (this.authoringSwitch() !== this.savedAuthoring())
      changes.authoringEnabled = this.authoringSwitch();
    this.saving.set(true);
    clearTimeout(this.hideSaved);
    this.success.set(false);
    this.error.set('');
    this.service
      .updateCohortConfiguration(cohort.id, changes)
      .pipe(finalize(() => this.saving.set(false)))
      .subscribe({
        next: updated => {
          this.facade.applyConfiguration(updated);
          this.list.reload();
          this.success.set(true);
          // The confirmation is momentary: it goes away, so the next change can announce itself.
          this.hideSaved = setTimeout(() => this.success.set(false), SAVED_MESSAGE_MS);
        },
        error: (error: unknown) => this.error.set(configurationErrorMessage(error, this.i18n)),
      });
  }
}
