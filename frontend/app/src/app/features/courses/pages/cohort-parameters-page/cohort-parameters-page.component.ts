import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  linkedSignal,
  signal,
} from '@angular/core';

import { finalize } from 'rxjs';

import { GenericCallout } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortParametersPatchRequest } from '../../data-access/cohort-parameters.models';
import { cohortReadOnlyReasonKey } from '../../data-access/cohort-read-only';
import { CoursesService } from '../../data-access/courses.service';
import { courseCodeMessage, errorStatus } from '../../data-access/http-error.utils';
import { CohortParametersEditorComponent } from '../../ui/cohort-parameters-editor/cohort-parameters-editor.component';

/** Status codes after which the revision is stale, so the configuration is read again. */
const STALE_REVISION_STATUSES = new Set([409, 428]);

/**
 * Course parameters of the current cohort, a tab of its own in the course navigation.
 * Parameters save individually. The goals and streaks live among the course settings.
 */
@Component({
  selector: 'app-cohort-parameters-page',
  standalone: true,
  imports: [CohortParametersEditorComponent, GenericCallout, TPipe],
  template: `
    <section class="parameters-page">
      @if (readOnlyReason()) {
        <generic-callout tone="info" [title]="'courses.settings.readOnlyTitle' | t">
          <p>{{ readOnlyReason() }}</p>
        </generic-callout>
      }

      @if (cohort()) {
        <app-cohort-parameters-editor
          [configuration]="parametersConfiguration()"
          [loading]="parametersResource.isLoading()"
          [error]="parametersError()"
          [mutationError]="parametersMutationError()"
          [readOnly]="readOnly()"
          [saving]="isSavingParameters()"
          [mutationSuccessVersion]="mutationSuccessVersion()"
          (saveRequested)="saveParameters($event)"
          (restoreRequested)="restoreParameter($event)"
          (retryRequested)="parametersResource.reload()"
        />
      }
    </section>
  `,
  styleUrl: './cohort-parameters-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortParametersPageComponent {
  private readonly facade = inject(CohortContextFacade);
  private readonly service = inject(CoursesService);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);

  readonly cohort = this.facade.cohort;
  readonly parametersResource = this.service.getCohortParametersResource(() => this.cohort()?.id);
  /** A failed load throws on value(), which would break the page instead of showing the error. */
  readonly parametersConfiguration = linkedSignal(() =>
    this.parametersResource.hasValue() ? this.parametersResource.value() : undefined,
  );
  readonly isSavingParameters = signal(false);
  /** Closes the child editor after a successful save or restore without remounting its table. */
  readonly mutationSuccessVersion = signal(0);
  /** A failed save or restore: shown in the editor's drawer, never in place of the table. */
  readonly parametersMutationError = signal<string | null>(null);
  /** A failed load: replaces the table. */
  readonly parametersError = computed(() =>
    this.parameterErrorMessage(this.parametersResource.error()),
  );

  /** Why the parameters cannot be edited, or an empty string when they can. */
  readonly readOnlyReason = computed(() => {
    this.i18n.lang();
    const key = cohortReadOnlyReasonKey(this.cohort()?.status, this.facade.hasWriteRole());
    return key ? this.i18n.t(key) : '';
  });
  /** Whether the parameters are locked, also while the cohort reloads (which shows no reason). */
  readonly readOnly = computed(() => !this.facade.canConfigureCohort());

  saveParameters(payload: CohortParametersPatchRequest): void {
    const cohortId = this.cohort()?.id;
    const revision = this.parametersConfiguration()?.revision;
    if (!cohortId || revision === undefined || this.readOnly() || this.isSavingParameters()) return;

    this.isSavingParameters.set(true);
    this.parametersMutationError.set(null);
    this.service
      .patchCohortParameters(cohortId, revision, payload)
      .pipe(finalize(() => this.isSavingParameters.set(false)))
      .subscribe({
        next: configuration => {
          this.parametersConfiguration.set(configuration);
          this.mutationSuccessVersion.update(version => version + 1);
          this.toast.success(this.i18n.t('courses.parameters.saveSuccessToast'));
        },
        error: (error: unknown) => this.onMutationError(error),
      });
  }

  restoreParameter(key: string): void {
    const cohortId = this.cohort()?.id;
    const revision = this.parametersConfiguration()?.revision;
    if (!cohortId || revision === undefined || this.readOnly() || this.isSavingParameters()) return;

    this.isSavingParameters.set(true);
    this.parametersMutationError.set(null);
    this.service
      .restoreCohortParameter(cohortId, key, revision)
      .pipe(finalize(() => this.isSavingParameters.set(false)))
      .subscribe({
        next: configuration => {
          this.parametersConfiguration.set(configuration);
          this.mutationSuccessVersion.update(version => version + 1);
          this.toast.success(this.i18n.t('courses.parameters.restoreSuccessToast'));
        },
        error: (error: unknown) => this.onMutationError(error),
      });
  }

  // The interceptor rethrows the answer as an `ApiError`: the status is read with `errorStatus`,
  // which also covers a raw `HttpErrorResponse`.
  private onMutationError(error: unknown): void {
    this.parametersMutationError.set(this.parameterMutationErrorMessage(error));
    if (STALE_REVISION_STATUSES.has(errorStatus(error))) this.parametersResource.reload();
  }

  private parameterErrorMessage(error: unknown): string | null {
    if (!error) return null;
    const status = errorStatus(error);
    if (status === 503) return this.i18n.t('courses.parameters.errors.unavailable');
    if (status === 403) return this.i18n.t('courses.parameters.errors.forbidden');
    return this.i18n.t('courses.parameters.errors.loadGeneric');
  }

  private parameterMutationErrorMessage(error: unknown): string {
    const specific = courseCodeMessage(error, this.i18n);
    if (specific) return specific;
    const status = errorStatus(error);
    if (status === 400) return this.i18n.t('courses.parameters.errors.invalid');
    if (status === 403) return this.i18n.t('courses.parameters.errors.forbidden');
    if (status === 409) return this.i18n.t('courses.parameters.errors.conflict');
    if (status === 428) return this.i18n.t('courses.parameters.errors.revisionRequired');
    if (status === 503) return this.i18n.t('courses.parameters.errors.unavailable');
    return this.i18n.t('courses.parameters.errors.generic');
  }
}
