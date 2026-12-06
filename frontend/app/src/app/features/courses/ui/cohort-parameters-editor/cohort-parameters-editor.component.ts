import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  Injector,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericButton,
  GenericBadge,
  GenericCallout,
  GenericConfirmModal,
  GenericDrawer,
  GenericSpinner,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  GenericLabelInfo,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import {
  isDynamicParameterKey,
  parameterCode,
  parameterDisplayName,
} from '../../../admin/slices/01-parameters-catalog/data-access/global-parameter.model';
import { ParameterValueComponent } from '../../../admin/slices/01-parameters-catalog/ui/parameter-value/parameter-value.component';
import {
  ParameterValueDraft,
  ParameterValueSource,
  createParameterValueDraft,
} from '../../../admin/slices/02-parameter-mutation/data-access/parameter-value-draft';
import { ParameterValueEditorComponent } from '../../../admin/slices/02-parameter-mutation/ui/parameter-value-editor/parameter-value-editor.component';
import {
  CohortParameterState,
  CohortParametersConfiguration,
  CohortParametersPatchRequest,
  COURSE_PARAMETER_KEYS,
  COURSE_PARAMETER_METADATA,
  isCourseParameterKey,
} from '../../data-access/cohort-parameters.models';
import { CourseTabHeaderComponent } from '../../../../shared/ui/course-tab-header/course-tab-header.component';

/** Backoffice-like table and drawer editor for a cohort's effective parameters. */
@Component({
  selector: 'app-cohort-parameters-editor',
  standalone: true,
  imports: [
    CourseTabHeaderComponent,
    GenericButton,
    GenericBadge,
    GenericCallout,
    GenericConfirmModal,
    GenericDrawer,
    ErrorStateComponent,
    GenericSpinner,
    GenericTable,
    GenericTableCell,
    GenericLabelInfo,
    OverlayFocusDirective,
    ParameterValueComponent,
    ParameterValueEditorComponent,
    TPipe,
  ],
  template: `
    <section class="parameters" aria-labelledby="cohort-parameters-title">
      <app-course-tab-header
        headingId="cohort-parameters-title"
        [heading]="'courses.parameters.title' | t"
        [description]="'courses.parameters.subtitle' | t"
      >
        <!-- The revision is metadata, not an action: a quiet badge next to the title. -->
        @if (configuration(); as current) {
          <generic-badge titleExtra tone="neutral" appearance="outline" size="sm">
            {{ 'courses.parameters.revision' | t: { revision: current.revision } }}
          </generic-badge>
        }
      </app-course-tab-header>

      @if (loading()) {
        <div class="loading" aria-live="polite">
          <generic-spinner size="sm" [label]="'courses.parameters.loading' | t" />
          <span>{{ 'courses.parameters.loading' | t }}</span>
        </div>
      } @else if (error()) {
        <app-error-state
          [title]="'courses.parameters.errorTitle' | t"
          [description]="error()!"
          [retryLabel]="'courses.parameters.retry' | t"
          (retry)="retryRequested.emit()"
        />
      } @else if (configuration(); as current) {
        <generic-table
          [columns]="columns()"
          [rows]="rows(current)"
          [searchable]="true"
          [searchPlaceholder]="'courses.parameters.searchPlaceholder' | t"
          [emptyMessage]="'courses.parameters.empty' | t"
          [pageSize]="10"
          [caption]="'courses.parameters.tableLabel' | t"
        >
          <!-- A dynamic key is the technical id of its micro: the cell stays empty and the key
               is shown under the name. -->
          <ng-template genericTableCell="key" let-row>
            <span class="parameter-key">{{ row['code'] || missingValue }}</span>
          </ng-template>

          <ng-template genericTableCell="name" let-row>
            <div class="parameter-title">
              <span class="parameter-name">
                <strong>{{ row.name }}</strong>
                @if (!row['code']) {
                  <generic-label-info
                    [label]="row.name"
                    [text]="row.key"
                    [buttonLabel]="'courses.parameters.technicalKey' | t"
                  />
                }
              </span>
              <span class="parameter-description">{{ row.description }}</span>
            </div>
          </ng-template>

          <ng-template genericTableCell="value" let-row>
            <div class="value-cell">
              <generic-badge
                [tone]="row.overridden ? 'gold' : 'neutral'"
                appearance="soft"
                size="sm"
              >
                {{
                  (row.overridden ? 'courses.parameters.overridden' : 'courses.parameters.default')
                    | t
                }}
              </generic-badge>
              <app-parameter-value [value]="valueOf(current, row.key)" [parameterKey]="row.key" />
            </div>
          </ng-template>

          <ng-template genericTableCell="actions" let-row>
            <generic-button
              variant="ghost"
              size="sm"
              [ariaLabel]="'courses.parameters.editAria' | t: { name: row.name }"
              [disabled]="saving() || readOnly()"
              (click)="runRowAction(row.key, 'edit', $event.target)"
            >
              {{ 'courses.parameters.edit' | t }}
            </generic-button>
          </ng-template>
        </generic-table>
      }
    </section>

    @if (selectedKey(); as key) {
      @if (selectedParameter(); as parameter) {
        <generic-drawer
          [open]="true"
          side="right"
          size="lg"
          [title]="'courses.parameters.editTitle' | t"
          [subtitle]="parameterDisplayName({ key, name: parameter.name })"
          [closeLabel]="'courses.common.close' | t"
          [dismissable]="!saving()"
          (closed)="closeEditor()"
        >
          <div class="drawer-content">
            @if (saveError()) {
              <generic-callout tone="danger" [title]="'courses.parameters.saveErrorTitle' | t">
                <p>{{ saveError() }}</p>
              </generic-callout>
            }

            <generic-callout tone="warning" [title]="'courses.parameters.nonRetroactiveTitle' | t">
              <p>{{ 'courses.parameters.nonRetroactiveDescription' | t }}</p>
            </generic-callout>

            <section class="value-section" aria-labelledby="current-value-title">
              <div class="value-section-heading">
                <h3 id="current-value-title">
                  {{
                    'courses.parameters.currentValueVersion'
                      | t: { version: parameter.globalVersion }
                  }}
                </h3>
                <generic-badge
                  [tone]="parameter.overridden ? 'gold' : 'neutral'"
                  appearance="soft"
                  size="sm"
                >
                  {{
                    (parameter.overridden
                      ? 'courses.parameters.overridden'
                      : 'courses.parameters.default'
                    ) | t
                  }}
                </generic-badge>
              </div>
              <div class="current-value-card">
                <app-parameter-value [value]="parameter.value" [parameterKey]="key" />
              </div>
            </section>

            <section class="value-section" aria-labelledby="new-value-title">
              <h3 id="new-value-title">{{ 'courses.parameters.newValue' | t }}</h3>
              <app-parameter-value-editor [draft]="valueDraft" [locked]="saving() || readOnly()" />
            </section>
          </div>

          <div footer class="drawer-actions">
            <generic-button variant="ghost" [disabled]="saving()" (click)="closeEditor()">
              {{ 'courses.common.cancel' | t }}
            </generic-button>
            @if (parameter.overridden) {
              <generic-button
                variant="secondary"
                [disabled]="saving() || readOnly()"
                (click)="restoreConfirmOpen.set(true)"
              >
                {{ 'courses.parameters.restore' | t }}
              </generic-button>
            }
            <generic-button
              variant="primary"
              [disabled]="saving() || readOnly()"
              (click)="saveCurrent()"
            >
              {{ saving() ? ('courses.parameters.saving' | t) : ('courses.parameters.save' | t) }}
            </generic-button>
          </div>
        </generic-drawer>
      }
    }

    <generic-confirm-modal
      [(open)]="restoreConfirmOpen"
      [title]="'courses.parameters.restoreConfirmTitle' | t"
      [message]="'courses.parameters.restoreConfirmBody' | t"
      [confirmLabel]="'courses.parameters.restoreConfirmAction' | t"
      [cancelLabel]="'common.actions.cancel' | t"
      [destructive]="true"
      (confirmed)="confirmRestore()"
    />
  `,
  styleUrl: './cohort-parameters-editor.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortParametersEditorComponent {
  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);

  readonly configuration = input<CohortParametersConfiguration>();
  readonly loading = input(false);
  /** Why the parameters could not be loaded: replaces the table. */
  readonly error = input<string | null>(null);
  /** Why the last save or restore failed: shown in the drawer, the table and draft stay. */
  readonly mutationError = input<string | null>(null);
  readonly readOnly = input(false);
  readonly saving = input(false);
  /** Incremented by the page after a successful save or restore so this drawer can close. */
  readonly mutationSuccessVersion = input(0);
  readonly saveRequested = output<CohortParametersPatchRequest>();
  readonly restoreRequested = output<string>();
  readonly retryRequested = output<void>();

  readonly keys = COURSE_PARAMETER_KEYS;
  /** Name of a parameter for the drawer subtitle: its catalog name, never its technical key. */
  protected readonly parameterDisplayName = parameterDisplayName;
  /** "Clave" of a dynamic parameter, whose key is a technical id and not a code to show. */
  protected readonly missingValue = '—';
  readonly metadata = COURSE_PARAMETER_METADATA;
  readonly selectedKey = signal<string | null>(null);
  /** The restore deletes the course's own value, so it waits for a confirmation. */
  readonly restoreConfirmOpen = signal(false);
  readonly saveError = linkedSignal(() => this.mutationError() ?? '');
  private readonly showDraftErrors = signal(false);
  private readonly editSource = computed<ParameterValueSource>(() => {
    const key = this.selectedKey();
    const parameter = key ? this.configuration()?.parameters[key] : undefined;
    return {
      key: key ?? '',
      value: parameter?.value,
      name: parameterDisplayName({ key: key ?? '', name: parameter?.name }),
      isDynamic: isDynamicParameterKey(key),
      valueType: parameter?.valueType,
      constraints: parameter?.constraints,
    };
  });
  readonly valueDraft: ParameterValueDraft = createParameterValueDraft(
    this.editSource,
    this.showDraftErrors,
    this.i18n,
  );
  private rowActionOpener: HTMLElement | null = null;
  private readonly restoreFocusWhenDrawerCloses = effect(() => {
    if (this.selectedKey() === null) {
      untracked(() => this.restoreRowActionFocus());
    }
  });

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'key', header: this.i18n.t('courses.parameters.tableKey'), width: '6rem' },
      { key: 'name', header: this.i18n.t('courses.parameters.tableParameter'), width: '42%' },
      { key: 'value', header: this.i18n.t('courses.parameters.tableValue'), width: '46%' },
      { key: 'actions', header: this.i18n.t('courses.parameters.tableActions'), align: 'right' },
    ];
  });

  readonly selectedParameter = computed<CohortParameterState | undefined>(() => {
    const key = this.selectedKey();
    return key ? this.configuration()?.parameters[key] : undefined;
  });

  constructor() {
    effect(() => {
      this.configuration();
      this.selectedKey();
      this.showDraftErrors.set(false);
    });
    // Another parameter starts clean; a reload after a stale revision keeps its explanation.
    effect(() => {
      this.selectedKey();
      untracked(() => this.saveError.set(''));
    });
    effect(() => {
      if (this.mutationSuccessVersion() > 0) this.selectedKey.set(null);
    });
  }

  rows(configuration: CohortParametersConfiguration): GenericTableRow[] {
    const entries = Object.entries(configuration.parameters);
    return entries
      .sort(([a], [b]) => {
        const aIsPar = isCourseParameterKey(a);
        const bIsPar = isCourseParameterKey(b);
        if (aIsPar && bIsPar) {
          return COURSE_PARAMETER_KEYS.indexOf(a) - COURSE_PARAMETER_KEYS.indexOf(b);
        }
        if (aIsPar) return -1;
        if (bIsPar) return 1;
        return a.localeCompare(b);
      })
      .map(([key, parameter]) => {
        const isKnown = isCourseParameterKey(key);
        const metadata = isKnown ? this.metadata[key] : undefined;
        const name = metadata
          ? this.i18n.t(metadata.name)
          : parameterDisplayName({ key, name: parameter.name });
        const description = metadata
          ? this.i18n.t(metadata.description)
          : (parameter.description ?? '');
        return {
          key,
          code: parameterCode(key),
          name,
          description,
          overridden: parameter.overridden,
        };
      });
  }

  valueOf(
    configuration: CohortParametersConfiguration,
    key: string | number | boolean | null,
  ): unknown {
    return typeof key === 'string' ? configuration.parameters[key]?.value : undefined;
  }

  select(key: string | number | boolean | null): void {
    const parameterKey = String(key);
    if (!parameterKey || this.readOnly()) return;
    this.selectedKey.set(parameterKey);
    this.showDraftErrors.set(false);
    this.saveError.set('');
  }

  /**
   * Runs a row action. `trigger` is the clicked element, so the focus can go back to the row
   * button once the drawer closes.
   */
  runRowAction(
    key: string | number | boolean | null,
    action: string,
    trigger: EventTarget | null = null,
  ): void {
    if (action === 'edit') {
      const parameterKey = String(key);
      if (!parameterKey || this.readOnly()) return;
      this.rowActionOpener =
        trigger instanceof HTMLElement ? trigger.closest<HTMLElement>('button') : null;
      this.select(key);
    }
  }

  private restoreRowActionFocus(): void {
    const opener = this.rowActionOpener;
    this.rowActionOpener = null;
    if (!opener) return;
    afterNextRender(
      () => {
        if (this.selectedKey() === null && opener.isConnected) {
          opener.focus();
        }
      },
      { injector: this.injector },
    );
  }

  confirmRestore(): void {
    const key = this.selectedKey();
    if (key && !this.saving() && !this.readOnly()) this.restoreRequested.emit(key);
  }

  closeEditor(): void {
    if (!this.saving()) this.selectedKey.set(null);
  }

  saveCurrent(): void {
    const key = this.selectedKey();
    const parameter = this.selectedParameter();
    if (!key || !parameter || this.readOnly()) return;
    this.showDraftErrors.set(true);
    if (this.valueDraft.hasValueError() || this.valueDraft.extrasError()) return;
    this.saveError.set('');
    this.saveRequested.emit({ parameters: { [key]: this.valueDraft.finalValue() } });
  }
}
