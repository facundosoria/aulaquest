import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
  viewChild,
  WritableSignal,
} from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericInput,
  GenericSegmented,
  GenericSegmentedOption,
  GenericPageLoading,
  GenericTextarea,
  GenericLabelInfo,
} from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import {
  backofficeErrorStatus,
  backofficeErrorText,
  backofficeFieldErrorText,
} from '../../../08-resilience-error-api';
import { parameterCode } from '../../../01-parameters-catalog/data-access/global-parameter.model';
import { ParameterValueComponent } from '../../../01-parameters-catalog/ui/parameter-value/parameter-value.component';
import { createParameterValueDraft } from '../../../02-parameter-mutation/data-access/parameter-value-draft';
import { ParameterValueEditorComponent } from '../../../02-parameter-mutation/ui/parameter-value-editor/parameter-value-editor.component';
import {
  JsonValueResult,
  parseJsonValue,
  stringifyValue,
} from '../../data-access/course-parameter-json';
import { COURSE_PARAMETERS_API } from '../../data-access/course-parameters.api';
import {
  CourseParameterView,
  ParameterValidationError,
} from '../../data-access/course-parameters.models';
import { CourseParametersService } from '../../data-access/course-parameters.service';

/**
 * The visual controls draw numbers, texts and flat objects of numbers (the shared draft only
 * edits numeric fields); any other value is edited as JSON.
 */
function supportsVisualEditor(value: unknown): boolean {
  if (typeof value === 'number' || typeof value === 'string') return true;
  return (
    typeof value === 'object' &&
    value !== null &&
    !Array.isArray(value) &&
    Object.values(value).every(entry => typeof entry === 'number' && Number.isFinite(entry))
  );
}

/** Whether a visual value still has a blank field, which the JSON text would silently drop. */
function hasBlankField(value: unknown): boolean {
  if (value === undefined) return true;
  return (
    typeof value === 'object' &&
    value !== null &&
    Object.values(value).some(entry => entry === undefined)
  );
}

/**
 * Editor of the parameters one course can override. It shows each parameter with the value the
 * course applies (the system default or its own override) and lets the user change it with the
 * visual controls of the global form or as JSON.
 *
 * It is not tied to a backend: the data of the course comes from the `COURSE_PARAMETERS_API` port
 * the embedding module provides. Backoffice only validates the value before it is saved. Without
 * a writable implementation it shows the inherited values read-only.
 *
 * ```html
 * <app-course-parameters-editor [courseId]="activeCohortId()" />
 * ```
 */
@Component({
  selector: 'app-course-parameters-editor',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericInput,
    GenericSegmented,
    GenericPageLoading,
    GenericTextarea,
    GenericLabelInfo,
    ParameterValueComponent,
    ParameterValueEditorComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="editor" aria-labelledby="course-parameters-title">
      <header class="header">
        <h2 id="course-parameters-title" class="title">
          {{ 'admin.courseParameters.title' | t }}
        </h2>
        <p class="lead">{{ 'admin.courseParameters.lead' | t }}</p>
      </header>

      <!-- Announces the result of a save or a restore to screen readers. -->
      <p class="tpi-sr-only" role="status" aria-live="polite">{{ status() }}</p>

      @if (!canEdit()) {
        <generic-callout tone="info" [title]="'admin.courseParameters.readOnlyTitle' | t">
          <p>{{ 'admin.courseParameters.readOnlyBody' | t }}</p>
        </generic-callout>
      }

      @if (requestError(); as message) {
        <generic-callout tone="danger" [title]="requestErrorTitle() | t">
          <p>{{ message }}</p>
        </generic-callout>
      }

      <generic-page-loading
        [level]="3"
        [title]="'admin.courseParameters.loading' | t"
        [loading]="loading()"
      />

      @if (loading()) {
        <!-- GenericPageLoading above says it; nothing else to show yet. -->
      } @else if (loadFailed()) {
        <generic-callout tone="danger" [title]="'admin.courseParameters.errorTitle' | t">
          <generic-button variant="ghost" size="sm" (click)="reload()">
            {{ 'admin.courseParameters.retry' | t }}
          </generic-button>
        </generic-callout>
      } @else if (parameters().length === 0) {
        <generic-callout tone="info" [title]="'admin.courseParameters.emptyTitle' | t">
          <p>{{ 'admin.courseParameters.emptyBody' | t }}</p>
        </generic-callout>
      } @else {
        <div class="toolbar">
          <div class="search-box">
            <generic-input
              [label]="'admin.courseParameters.searchLabel' | t"
              [placeholder]="'admin.courseParameters.searchPlaceholder' | t"
              [(value)]="searchTerm"
            />
          </div>
          <div class="filter-box">
            <generic-segmented
              [label]="'admin.courseParameters.statusFilterLabel' | t"
              size="sm"
              [options]="statusFilterOptions()"
              [value]="statusFilter()"
              (valueChange)="onStatusFilterChange($event)"
            />
          </div>
        </div>

        <ul class="list" [attr.aria-label]="'admin.courseParameters.listLabel' | t">
          @for (parameter of filteredParameters(); track parameter.key) {
            <li class="item">
              <div class="item-head">
                <div class="item-name">
                  <!-- A dynamic key is its micro's technical id: shown apart, not as a code. -->
                  <h3 class="item-title">{{ parameter.name }}</h3>
                  @if (codeOf(parameter.key); as code) {
                    <span class="item-key">{{ code }}</span>
                  } @else {
                    <generic-label-info
                      [label]="parameter.name"
                      [text]="parameter.key"
                      [buttonLabel]="'admin.courseParameters.technicalKey' | t"
                    />
                  }
                </div>
                <div class="item-badges">
                  @if (isInactive(parameter)) {
                    <generic-badge size="sm" tone="danger">
                      {{ 'admin.courseParameters.statusBadge.inactive' | t }}
                    </generic-badge>
                  }
                  <generic-badge size="sm" [tone]="badgeTone(parameter)">
                    {{ modeLabel(parameter) }}
                  </generic-badge>
                </div>
              </div>
              @if (parameter.description) {
                <p class="item-description">{{ parameter.description }}</p>
              }

              <div class="value-block">
                <span class="section-label">{{ 'admin.courseParameters.currentValue' | t }}</span>
                <div class="value-card">
                  <app-parameter-value [value]="parameter.value" [parameterKey]="parameter.key" />
                </div>
              </div>

              @if (parameter.mode === 'OVERRIDDEN') {
                <div class="value-block">
                  <span class="section-label">
                    {{
                      'admin.courseParameters.systemValue' | t: { version: parameter.globalVersion }
                    }}
                  </span>
                  <div class="value-card">
                    <app-parameter-value
                      [value]="parameter.globalValue"
                      [parameterKey]="parameter.key"
                    />
                  </div>
                </div>
              }

              @if (editingKey() === parameter.key) {
                <form class="form" (submit)="save($event)" novalidate>
                  <generic-segmented
                    #modeSwitch
                    [label]="'admin.courseParameters.editorMode.label' | t"
                    size="sm"
                    [options]="modeOptions()"
                    [value]="editorMode()"
                    (valueChange)="changeMode($event)"
                  />

                  @if (editorMode() === 'json') {
                    <generic-textarea
                      [label]="'admin.courseParameters.json.label' | t"
                      [hint]="'admin.courseParameters.json.hint' | t"
                      [error]="jsonError()"
                      [rows]="8"
                      [disabled]="busy()"
                      [(value)]="jsonText"
                    />
                  } @else {
                    <app-parameter-value-editor [draft]="draft" [locked]="busy()" />
                  }

                  @if (validationErrors().length > 0) {
                    <generic-callout
                      tone="danger"
                      [title]="'admin.courseParameters.validation.title' | t"
                    >
                      <ul class="errors">
                        @for (error of validationErrors(); track $index) {
                          <li>{{ error.message }}</li>
                        }
                      </ul>
                    </generic-callout>
                  }

                  <div class="actions">
                    <generic-button
                      type="button"
                      variant="ghost"
                      [disabled]="busy()"
                      (click)="cancel()"
                    >
                      {{ 'admin.courseParameters.cancel' | t }}
                    </generic-button>
                    <generic-button type="submit" variant="primary" [disabled]="busy()">
                      {{
                        (busy() ? 'admin.courseParameters.saving' : 'admin.courseParameters.save')
                          | t
                      }}
                    </generic-button>
                  </div>
                </form>
              } @else if (canEdit()) {
                <div class="actions">
                  @if (parameter.mode === 'OVERRIDDEN') {
                    <generic-button
                      type="button"
                      variant="ghost"
                      size="sm"
                      [disabled]="busy()"
                      [ariaLabel]="
                        'admin.courseParameters.restoreLabel' | t: { name: parameter.name }
                      "
                      (click)="restore(parameter)"
                    >
                      {{ 'admin.courseParameters.restore' | t }}
                    </generic-button>
                  }
                  <generic-button
                    type="button"
                    variant="secondary"
                    size="sm"
                    [disabled]="busy() || isInactive(parameter)"
                    [ariaLabel]="'admin.courseParameters.editLabel' | t: { name: parameter.name }"
                    (click)="startEdit(parameter)"
                  >
                    {{ 'admin.courseParameters.edit' | t }}
                  </generic-button>
                </div>
              }
            </li>
          }
        </ul>
      }
    </section>
  `,
  styleUrl: './course-parameters-editor.component.css',
})
export class CourseParametersEditorComponent {
  /** Course (cohort) whose parameters are shown; the port gets it as is. */
  readonly courseId = input.required<string>();
  /** Shows the values without edit controls, whatever the port can do. */
  readonly readOnly = input(false);

  private readonly api = inject(COURSE_PARAMETERS_API);
  private readonly backoffice = inject(CourseParametersService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  /** The visual/JSON switch, to put it back when a change of mode is refused. */
  private readonly modeSwitch = viewChild<GenericSegmented>('modeSwitch');

  private readonly loaded = rxResource({
    params: () => ({ courseId: this.courseId() }),
    stream: ({ params }) => this.api.getCourseParameters(params.courseId),
  });

  /** Parameters of the course; a save or a restore replaces the one that changed. */
  protected readonly parameters = linkedSignal<CourseParameterView[]>(() =>
    this.loaded.hasValue() ? this.loaded.value() : [],
  );
  protected readonly loading = computed(() => this.loaded.isLoading() && !this.loaded.hasValue());
  /** `PAR-`/`SYS-` code shown under a name; empty for a dynamic key. */
  protected readonly codeOf = parameterCode;
  protected readonly loadFailed = computed(() => this.loaded.error() !== undefined);
  protected readonly canEdit = computed(() => !this.readOnly() && this.api.writable !== false);

  /** Key of the parameter being edited; only one at a time. Another course closes the form. */
  protected readonly editingKey = linkedSignal<string, string | null>({
    source: this.courseId,
    computation: () => null,
  });

  /** Search text filter. */
  protected readonly searchTerm = signal('');
  /** Status filter: 'ACTIVE' (default), 'INACTIVE' (or DEPRECATED), 'ALL'. */
  protected readonly statusFilter = signal<'ACTIVE' | 'INACTIVE' | 'ALL'>('ACTIVE');

  protected readonly statusFilterOptions = computed<GenericSegmentedOption[]>(() => [
    {
      value: 'ACTIVE',
      label: this.i18n.t('admin.courseParameters.filter.active'),
    },
    {
      value: 'INACTIVE',
      label: this.i18n.t('admin.courseParameters.filter.inactive'),
    },
    {
      value: 'ALL',
      label: this.i18n.t('admin.courseParameters.filter.all'),
    },
  ]);

  protected readonly filteredParameters = computed(() => {
    const term = this.searchTerm().trim().toLowerCase();
    const filter = this.statusFilter();

    return this.parameters().filter(parameter => {
      // 1. Filter by status
      const paramStatus = (parameter.lifecycleStatus ?? 'ACTIVE').toUpperCase();
      const matchesStatus =
        filter === 'ALL' ||
        (filter === 'ACTIVE' && paramStatus === 'ACTIVE') ||
        (filter === 'INACTIVE' && (paramStatus === 'INACTIVE' || paramStatus === 'DEPRECATED'));

      if (!matchesStatus) {
        return false;
      }

      // 2. Filter by search term
      if (!term) {
        return true;
      }
      const name = (parameter.name ?? '').toLowerCase();
      const key = (parameter.key ?? '').toLowerCase();
      const desc = (parameter.description ?? '').toLowerCase();
      return name.includes(term) || key.includes(term) || desc.includes(term);
    });
  });

  /** `visual` or `json`. */
  protected readonly editorMode = signal('visual');
  protected readonly jsonText = signal('');
  // The feedback and the busy flag belong to the course on screen: another course starts clean,
  // and the answer of a request made for the previous one is ignored.
  /** True after the first save attempt, so problems only show then. */
  protected readonly showErrors = this.perCourse(false);
  /** True while the value is being validated or saved. */
  protected readonly busy = this.perCourse(false);
  protected readonly validationErrors = this.perCourse<readonly ParameterValidationError[]>([]);
  protected readonly requestError = this.perCourse('');
  /** Title of the callout that shows `requestError`: a save and a restore fail differently. */
  protected readonly requestErrorTitle = this.perCourse('admin.courseParameters.saveErrorTitle');
  protected readonly status = this.perCourse('');
  /** True when the JSON cannot be drawn with the visual controls, so the switch was refused. */
  private readonly notVisual = this.perCourse(false);

  private readonly editing = computed(
    () => this.parameters().find(parameter => parameter.key === this.editingKey()) ?? null,
  );

  /** Editing state of the value, shared with the form of the global parameters. */
  protected readonly draft = createParameterValueDraft(
    computed(() => ({ key: this.editing()?.key ?? '', value: this.editing()?.value })),
    this.showErrors,
    this.i18n,
  );

  protected readonly modeOptions = computed<GenericSegmentedOption[]>(() => [
    {
      value: 'visual',
      label: this.i18n.t('admin.courseParameters.editorMode.visual'),
      disabled: this.busy() || !supportsVisualEditor(this.editing()?.value),
    },
    {
      value: 'json',
      label: this.i18n.t('admin.courseParameters.editorMode.json'),
      disabled: this.busy(),
    },
  ]);

  protected readonly jsonError = computed(() => {
    const current = this.editing();
    if (!this.showErrors() || this.editorMode() !== 'json' || !current) return '';
    if (this.notVisual()) return this.i18n.t('admin.courseParameters.json.notVisual');
    return this.jsonProblem(parseJsonValue(this.jsonText(), current.value, current.key));
  });

  protected badgeTone(parameter: CourseParameterView): 'neutral' | 'primary' | 'gold' {
    if (parameter.mode === 'DEFAULT') return 'neutral';
    return this.isOutdated(parameter) ? 'gold' : 'primary';
  }

  protected modeLabel(parameter: CourseParameterView): string {
    if (parameter.mode === 'DEFAULT') return this.i18n.t('admin.courseParameters.mode.default');
    return this.isOutdated(parameter)
      ? this.i18n.t('admin.courseParameters.mode.outdated', {
          version: parameter.basedOnGlobalVersion ?? 0,
        })
      : this.i18n.t('admin.courseParameters.mode.overridden');
  }

  protected isInactive(parameter: CourseParameterView): boolean {
    const status = (parameter.lifecycleStatus ?? 'ACTIVE').toUpperCase();
    return status === 'INACTIVE' || status === 'DEPRECATED';
  }

  protected onStatusFilterChange(value: string): void {
    if (value === 'ACTIVE' || value === 'INACTIVE' || value === 'ALL') {
      this.statusFilter.set(value);
    }
  }

  protected reload(): void {
    this.loaded.reload();
  }

  protected startEdit(parameter: CourseParameterView): void {
    if (this.busy()) return;
    this.editingKey.set(parameter.key);
    // Reopening the same parameter keeps the same source, so the draft would keep what was
    // cancelled: it starts over from the value in force.
    this.draft.extras.set([]);
    this.draft.setValue(parameter.value);
    this.editorMode.set(supportsVisualEditor(parameter.value) ? 'visual' : 'json');
    this.jsonText.set(stringifyValue(parameter.value));
    this.resetFeedback();
  }

  protected cancel(): void {
    if (this.busy()) return;
    this.editingKey.set(null);
    this.resetFeedback();
  }

  /**
   * Carries the value from one mode to the other. A JSON that cannot be read stays in JSON, and a
   * visual value with blank fields stays visual, so nothing typed is lost on the way.
   */
  protected changeMode(mode: string): void {
    const current = this.editing();
    if (!current || this.busy() || mode === this.editorMode()) {
      this.keepMode();
      return;
    }
    if (mode === 'json') {
      const value = this.draft.finalValue();
      if (hasBlankField(value)) {
        this.showErrors.set(true);
        this.keepMode();
        return;
      }
      this.jsonText.set(stringifyValue(value));
      this.editorMode.set('json');
      return;
    }
    const parsed = parseJsonValue(this.jsonText(), current.value, current.key);
    if (!parsed.ok) {
      this.showErrors.set(true);
      this.keepMode();
      return;
    }
    if (!supportsVisualEditor(parsed.value)) {
      this.notVisual.set(true);
      this.showErrors.set(true);
      this.keepMode();
      return;
    }
    this.notVisual.set(false);
    this.draft.extras.set([]);
    this.draft.setValue(parsed.value);
    this.editorMode.set('visual');
  }

  protected save(event: Event): void {
    event.preventDefault();
    const parameter = this.editing();
    if (!parameter || this.busy()) return;
    this.showErrors.set(true);
    this.validationErrors.set([]);
    this.requestError.set('');
    this.notVisual.set(false);

    const value = this.valueToSave(parameter);
    if (value === undefined) return;

    // The course of the click: the input may change while Backoffice validates.
    const courseId = this.courseId();
    this.busy.set(true);
    this.backoffice
      .validate(parameter.key, value)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: result => {
          // A valid value is still saved in the course of the click; only the screen is left alone.
          if (result.valid) {
            this.persist(courseId, parameter, value);
            return;
          }
          if (this.courseId() !== courseId) return;
          // Each reason is read from its code: the message of the backend is English and may name ids.
          this.validationErrors.set(
            result.errors.length > 0
              ? result.errors.map(error => ({
                  field: error.field,
                  message: backofficeFieldErrorText(error, this.i18n),
                }))
              : [
                  {
                    field: 'value',
                    message: this.i18n.t('admin.courseParameters.validation.unknown'),
                  },
                ],
          );
          this.busy.set(false);
        },
        error: (error: unknown) => {
          if (this.courseId() !== courseId) return;
          this.fail(
            'admin.courseParameters.saveErrorTitle',
            'admin.courseParameters.validation.unavailable',
            error,
          );
        },
      });
  }

  protected restore(parameter: CourseParameterView): void {
    if (this.busy()) return;
    // Only the feedback of a previous save or restore: the open form keeps its own problems.
    this.requestError.set('');
    this.status.set('');
    // The course of the click: the input may change while the port answers.
    const courseId = this.courseId();
    this.busy.set(true);
    this.api
      .restoreDefault(courseId, parameter.key)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: view => {
          if (this.courseId() !== courseId) return;
          this.replace(view);
          this.status.set(this.i18n.t('admin.courseParameters.restored', { name: view.name }));
          this.busy.set(false);
        },
        error: (error: unknown) => {
          if (this.courseId() !== courseId) return;
          this.fail(
            'admin.courseParameters.restoreErrorTitle',
            'admin.courseParameters.restoreError',
            error,
          );
        },
      });
  }

  private persist(courseId: string, parameter: CourseParameterView, value: unknown): void {
    this.api
      .updateCourseParameter(courseId, parameter.key, value)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: view => {
          // Another course on screen keeps its own list, form and feedback.
          if (this.courseId() !== courseId) return;
          this.replace(view);
          this.editingKey.set(null);
          this.status.set(this.i18n.t('admin.courseParameters.saved', { name: view.name }));
          this.busy.set(false);
        },
        error: (error: unknown) => {
          if (this.courseId() !== courseId) return;
          this.fail(
            'admin.courseParameters.saveErrorTitle',
            'admin.courseParameters.saveError',
            error,
          );
        },
      });
  }

  /** The value to validate, or `undefined` when the form still has problems to fix first. */
  private valueToSave(parameter: CourseParameterView): unknown {
    if (this.editorMode() === 'json') {
      const parsed = parseJsonValue(this.jsonText(), parameter.value, parameter.key);
      return parsed.ok ? parsed.value : undefined;
    }
    const hasProblems =
      this.draft.valueError() !== '' ||
      this.draft.extrasError() !== '' ||
      !this.draft.hasValidLevelCount();
    return hasProblems ? undefined : this.draft.finalValue();
  }

  private replace(view: CourseParameterView): void {
    this.parameters.update(list =>
      list.map(parameter => (parameter.key === view.key ? view : parameter)),
    );
  }

  /** Shows the mode in force again on the switch, which already selected the refused one. */
  private keepMode(): void {
    this.modeSwitch()?.value.set(this.editorMode());
  }

  /** A state value that starts over with each course. */
  private perCourse<T>(initial: T): WritableSignal<T> {
    return linkedSignal<string, T>({ source: this.courseId, computation: () => initial });
  }

  /**
   * Shows a failed request: its title, and why it failed with what to do (no permission, no
   * connection, a value the Backoffice refused...). A failure with no answer from a server keeps
   * the message of the operation. The server's own text is never shown.
   */
  private fail(titleKey: string, messageKey: string, error: unknown): void {
    this.requestErrorTitle.set(titleKey);
    this.requestError.set(
      backofficeErrorStatus(error) === null
        ? this.i18n.t(messageKey)
        : backofficeErrorText(error, this.i18n).message,
    );
    this.busy.set(false);
  }

  private resetFeedback(): void {
    this.showErrors.set(false);
    this.validationErrors.set([]);
    this.requestError.set('');
    this.status.set('');
    this.notVisual.set(false);
  }

  private isOutdated(parameter: CourseParameterView): boolean {
    return (
      parameter.mode === 'OVERRIDDEN' &&
      parameter.basedOnGlobalVersion !== undefined &&
      parameter.basedOnGlobalVersion < parameter.globalVersion
    );
  }

  private jsonProblem(result: JsonValueResult): string {
    if (result.ok) return '';
    switch (result.reason) {
      case 'syntax':
        return this.i18n.t('admin.courseParameters.json.syntax', { detail: result.detail });
      case 'blank':
        return this.i18n.t('admin.courseParameters.json.blank', {
          fields: result.fields.join(', '),
        });
      case 'fields':
        return this.i18n.t('admin.courseParameters.json.fields', {
          fields: result.fields.join(', '),
        });
      default:
        return this.i18n.t('admin.courseParameters.json.type');
    }
  }
}
