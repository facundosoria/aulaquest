import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { Observable, catchError, finalize, map, of } from 'rxjs';

import { GenericPageLoading } from '@2026-p4-fe/ui';

import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseStreaksService } from '../../data-access/course-streaks.service';
import {
  courseErrorMessage,
  errorStatus,
  invalidFieldsOf,
} from '../../data-access/http-error.utils';
import { CohortStreakSettingsEditorComponent } from '../../ui/cohort-streak-settings-editor/cohort-streak-settings-editor.component';

/**
 * Goals and streaks of the current cohort, a section of the settings screen. It loads them and
 * sends them to their own endpoint as one complete configuration, when the settings save bar asks.
 */
@Component({
  selector: 'app-cohort-streak-settings-panel',
  standalone: true,
  imports: [CohortStreakSettingsEditorComponent, ErrorStateComponent, GenericPageLoading, TPipe],
  template: `
    <div class="streak-settings">
      @if (resource.isLoading()) {
        <generic-page-loading [title]="'courses.streaks.settings.loading' | t" [level]="3" />
      } @else if (resource.error()) {
        <app-error-state
          [title]="'courses.streaks.settings.errorTitle' | t"
          [description]="loadError()"
          [retryLabel]="retryAllowed() ? ('common.actions.retry' | t) : null"
          (retry)="resource.reload()"
        />
      } @else if (settings(); as current) {
        <app-cohort-streak-settings-editor
          [settings]="current"
          [readOnly]="readOnly()"
          [saving]="saving()"
          [serverFields]="serverFields()"
          (changed)="clearFeedback()"
        />
      }
    </div>
  `,
  styleUrl: './cohort-streak-settings-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortStreakSettingsPanelComponent {
  private readonly facade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);
  private readonly service = inject(CourseStreaksService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly editor = viewChild(CohortStreakSettingsEditorComponent);

  private readonly cohort = this.facade.cohort;

  /** Whether the streaks are locked; the cohort layout already explains why to the person. */
  readonly readOnly = computed(() => !this.facade.canWrite());
  readonly resource = this.service.settingsResource(() => this.cohort()?.id);
  readonly settings = linkedSignal(() =>
    this.resource.hasValue() ? this.resource.value() : undefined,
  );
  readonly saving = signal(false);
  readonly serverFields = signal<ReadonlySet<string>>(new Set());
  readonly loadError = computed(() => this.errorMessage(this.resource.error()));
  readonly retryAllowed = computed(() => ![403, 404].includes(errorStatus(this.resource.error())));

  /** Unsaved streak changes that leaving the page would lose. */
  readonly dirty = computed(
    () => (this.editor()?.dirty() ?? false) && !this.readOnly() && !this.saving(),
  );
  /** Unsaved streak changes that cannot be saved as they are typed. */
  readonly invalid = computed(() => this.dirty() && (this.editor()?.invalid() ?? false));

  /** Marks the fields to fix, after the save bar was used with an invalid draft. */
  showErrors(): void {
    this.editor()?.showErrors();
  }

  discard(): void {
    this.editor()?.discard();
    this.clearFeedback();
  }

  /**
   * Saves the draft for the settings save bar. It emits an empty string once saved or when there
   * is nothing to save, or the message to show in the bar on a failure, which keeps the draft.
   */
  saveDraft(): Observable<string> {
    const id = this.cohort()?.id;
    const payload = this.editor()?.payload();
    if (!id || !payload || !this.dirty()) return of('');
    this.saving.set(true);
    this.clearFeedback();
    return this.service.saveSettings(id, payload).pipe(
      takeUntilDestroyed(this.destroyRef),
      map(settings => {
        if (this.cohort()?.id === id) this.settings.set(settings);
        return '';
      }),
      catchError((error: unknown) => {
        if (this.cohort()?.id !== id) return of('');
        this.serverFields.set(invalidFieldsOf(error));
        return of(this.errorMessage(error));
      }),
      finalize(() => this.saving.set(false)),
    );
  }

  clearFeedback(): void {
    this.serverFields.set(new Set());
  }

  private errorMessage(error: unknown): string {
    if (!error) return '';
    this.i18n.lang();
    return courseErrorMessage(error, this.i18n, {
      fallbackKey: 'courses.streaks.errors.generic',
      byStatus: {
        400: 'courses.streaks.errors.invalid',
        403: 'courses.streaks.errors.forbidden',
        404: 'courses.streaks.errors.notFound',
      },
    });
  }
}
