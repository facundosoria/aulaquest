import {
  afterEveryRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericInput,
  GenericRadioGroup,
  GenericRadioOption,
  GenericSelect,
  GenericSelectOption,
} from '@2026-p4-fe/ui';

import { nowDateTimeValue } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import {
  CourseSectionItem,
  MAX_RESTRICTION_CONDITIONS,
  RestrictionCondition,
  RestrictionConditionType,
  RestrictionOnUnmet,
  RestrictionOperator,
  SectionRestrictionConfiguration,
} from '../../data-access/course-section.models';
import { CohortGroup } from '../../data-access/cohort-groups.models';
import { COURSES_HELP_TOPICS } from '../../help-topics';

interface EditableRestrictionCondition extends RestrictionCondition {
  clientId: number;
  /** Group id originally loaded from persistence; it remains valid if later deactivated. */
  persistedGroupId?: string;
}

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

/** Reusable, presentational editor for a section restriction set. */
@Component({
  selector: 'app-section-restriction-editor',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericInput,
    GenericRadioGroup,
    GenericSelect,
    HelpHintComponent,
    TPipe,
  ],
  template: `
    <section class="restriction-editor" aria-labelledby="restriction-editor-title">
      <p class="visually-hidden" role="status">{{ errorSummary() }}</p>
      <header class="restriction-head">
        <div class="title-row">
          <h2 id="restriction-editor-title">
            {{ 'courses.sectionSettings.restrictionsTitle' | t }}
          </h2>
          <app-help-hint [topic]="help.restrictions" />
        </div>
        <p>{{ sectionTitle() }}</p>
      </header>
      <div class="restriction-body">
        @if (requestError()) {
          <generic-callout tone="danger" [title]="'courses.restrictionEditor.saveErrorTitle' | t">
            <p>{{ requestError() }}</p>
          </generic-callout>
        }

        <div class="configuration-grid">
          <generic-radio-group
            name="restriction-operator"
            [label]="'courses.restrictionEditor.operator' | t"
            [options]="operatorOptions()"
            [value]="operator()"
            (valueChange)="setOperator($event)"
          />
          <generic-radio-group
            name="restriction-on-unmet"
            [label]="'courses.restrictionEditor.onUnmet' | t"
            [options]="onUnmetOptions()"
            [value]="onUnmet()"
            (valueChange)="setOnUnmet($event)"
          />
        </div>

        <section class="conditions" aria-labelledby="conditions-title">
          <div class="conditions-header">
            <div>
              <div class="title-row">
                <h3 id="conditions-title">{{ 'courses.restrictionEditor.conditions' | t }}</h3>
                <app-help-hint [topic]="help.conditions" [params]="{ max: maxConditions }" />
              </div>
              <p>
                {{
                  'courses.restrictionEditor.configuredCount' | t: { count: conditions().length }
                }}
              </p>
            </div>
            @if (!readOnly()) {
              <div class="add-actions">
                <generic-button
                  variant="ghost"
                  size="sm"
                  [disabled]="conditions().length >= maxConditions || saving()"
                  (click)="addCondition('DATE')"
                >
                  {{ 'courses.restrictionEditor.addDate' | t }}
                </generic-button>
                <generic-button
                  variant="ghost"
                  size="sm"
                  [disabled]="conditions().length >= maxConditions || saving()"
                  (click)="addCondition('GROUP')"
                >
                  {{ 'courses.restrictionEditor.addGroup' | t }}
                </generic-button>
                <generic-button
                  variant="ghost"
                  size="sm"
                  [disabled]="conditions().length >= maxConditions || saving() || sectionsLoading()"
                  (click)="addCondition('SECTION_COMPLETED')"
                >
                  {{ 'courses.restrictionEditor.addSection' | t }}
                </generic-button>
              </div>
            }
          </div>

          @if (conditions().length === 0) {
            <div class="empty-conditions">
              <strong>{{ 'courses.restrictionEditor.emptyTitle' | t }}</strong>
              <span>{{ 'courses.restrictionEditor.emptyBody' | t }}</span>
            </div>
          }

          @for (condition of conditions(); track condition.clientId; let index = $index) {
            <article class="condition-card">
              <div class="condition-title">
                <generic-badge [tone]="conditionTone(condition.type)" size="sm">
                  {{ conditionLabel(condition.type) | t }}
                </generic-badge>
                <span>{{ 'courses.restrictionEditor.condition' | t: { index: index + 1 } }}</span>
                @if (!readOnly()) {
                  <generic-button
                    variant="ghost"
                    destructive
                    size="sm"
                    [disabled]="saving()"
                    (click)="removeCondition(condition.clientId)"
                  >
                    {{ 'courses.restrictionEditor.remove' | t }}
                  </generic-button>
                }
              </div>

              @if (condition.type === 'DATE') {
                <div class="date-grid">
                  <generic-input
                    [label]="'courses.restrictionEditor.from' | t"
                    type="datetime-local"
                    [value]="toLocalValue(condition.from)"
                    [disabled]="readOnly() || saving()"
                    (valueChange)="updateDate(condition.clientId, 'from', $event)"
                  />
                  <generic-input
                    [label]="'courses.restrictionEditor.until' | t"
                    type="datetime-local"
                    [value]="toLocalValue(condition.until)"
                    [disabled]="readOnly() || saving()"
                    (valueChange)="updateDate(condition.clientId, 'until', $event)"
                  />
                </div>
              } @else if (condition.type === 'GROUP') {
                <generic-select
                  [label]="'courses.restrictionEditor.group' | t"
                  [placeholder]="'courses.restrictionEditor.groupPlaceholder' | t"
                  [options]="groupOptions(condition.cohortGroupId)"
                  [value]="selectsReady() ? (condition.cohortGroupId ?? '') : ''"
                  [disabled]="readOnly() || saving() || groupsLoading() || !!groupsError()"
                  [error]="groupsError()"
                  (valueChange)="updateGroup(condition.clientId, $event)"
                />
                @if (groupsLoading()) {
                  <p class="field-help">{{ 'courses.restrictionEditor.loadingGroups' | t }}</p>
                } @else if (groupsError()) {
                  <!-- The select shows the failure as its own error. -->
                } @else if (availableGroups().length === 0) {
                  <p class="field-help">{{ 'courses.restrictionEditor.noGroups' | t }}</p>
                } @else {
                  <p class="field-help">{{ 'courses.restrictionEditor.groupsHint' | t }}</p>
                }
              } @else {
                <generic-select
                  [label]="'courses.restrictionEditor.section' | t"
                  [placeholder]="'courses.restrictionEditor.sectionPlaceholder' | t"
                  [options]="sectionOptions(condition.requiredSectionId)"
                  [value]="selectsReady() ? (condition.requiredSectionId ?? '') : ''"
                  [disabled]="readOnly() || saving() || sectionsLoading() || !!sectionsError()"
                  [error]="sectionsError()"
                  (valueChange)="updateRequiredSection(condition.clientId, $event)"
                />
                @if (sectionsLoading()) {
                  <p class="field-help">{{ 'courses.restrictionEditor.loadingSections' | t }}</p>
                } @else if (sectionsError()) {
                  <!-- The select shows the failure as its own error. -->
                } @else if (availableSections().length === 0) {
                  <p class="field-help">{{ 'courses.restrictionEditor.noSections' | t }}</p>
                } @else {
                  <p class="field-help">{{ 'courses.restrictionEditor.sectionsHint' | t }}</p>
                }
              }
            </article>
          }
        </section>

        <section class="summary" aria-live="polite">
          <h3>{{ 'courses.restrictionEditor.summary' | t }}</h3>
          <p>{{ summary() }}</p>
        </section>

        @if (validationError()) {
          <generic-callout tone="danger" [title]="'courses.restrictionEditor.validationTitle' | t">
            <p>{{ validationError() }}</p>
          </generic-callout>
        }
      </div>

      <div class="restriction-actions">
        <generic-button variant="ghost" [disabled]="saving()" (click)="cancelled.emit()">
          {{ 'courses.common.cancel' | t }}
        </generic-button>
        @if (!readOnly()) {
          <generic-button variant="primary" [disabled]="saving()" (click)="submit()">
            {{
              (saving() ? 'courses.restrictionEditor.saving' : 'courses.restrictionEditor.save') | t
            }}
          </generic-button>
        }
      </div>
    </section>
  `,
  styles: `
    .title-row {
      display: flex;
      flex-shrink: 0;
      align-items: center;
      gap: var(--space-1);
      min-width: 0;
    }

    .restriction-editor {
      display: grid;
      gap: 1.25rem;
    }
    .restriction-head h2,
    .restriction-head p {
      margin: 0;
    }
    .restriction-body {
      display: flex;
      flex-direction: column;
      gap: 1.25rem;
    }
    .configuration-grid,
    .date-grid {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: 1rem;
    }
    .conditions {
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
    }
    .conditions-header,
    .condition-title,
    .restriction-actions {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 0.75rem;
    }
    .conditions-header h3,
    .summary h3 {
      margin: 0;
      color: var(--text-primary);
      font-size: 1rem;
    }
    .conditions-header p,
    .field-help {
      margin: 0.25rem 0 0;
      color: var(--text-muted);
      font-size: 0.78rem;
    }
    .visually-hidden {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }
    .add-actions {
      display: flex;
      flex-wrap: wrap;
      gap: 0.5rem;
    }
    .condition-card,
    .empty-conditions,
    .summary {
      padding: 1rem;
      border: 1px solid var(--border-subtle);
      border-radius: 8px;
      background: var(--bg-surface-alt);
    }
    .condition-title {
      justify-content: flex-start;
      margin-bottom: 1rem;
    }
    .condition-title generic-button {
      margin-left: auto;
    }
    .empty-conditions {
      display: flex;
      flex-direction: column;
      gap: 0.25rem;
      text-align: center;
      color: var(--text-muted);
    }
    .summary p {
      margin: 0.5rem 0 0;
      color: var(--text-muted);
      line-height: 1.5;
    }
    .restriction-actions {
      justify-content: flex-end;
    }
    @media (max-width: 680px) {
      .configuration-grid,
      .date-grid {
        grid-template-columns: 1fr;
      }
      .conditions-header {
        align-items: flex-start;
        flex-direction: column;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SectionRestrictionEditorComponent {
  protected readonly help = COURSES_HELP_TOPICS;
  /** Most conditions the service accepts in one set. */
  protected readonly maxConditions = MAX_RESTRICTION_CONDITIONS;
  readonly sectionTitle = input.required<string>();
  readonly configuration = input.required<SectionRestrictionConfiguration>();
  readonly availableGroups = input<readonly CohortGroup[]>([]);
  readonly groupsLoading = input(false);
  readonly groupsError = input('');
  readonly availableSections = input<readonly CourseSectionItem[]>([]);
  readonly sectionsLoading = input(false);
  readonly sectionsError = input('');
  /** One polite region for both fields instead of an alert per field. */
  protected readonly errorSummary = computed(() =>
    [this.groupsError(), this.sectionsError()].filter(message => message !== '').join(' '),
  );
  readonly readOnly = input(false);
  readonly saving = input(false);
  readonly requestError = input('');
  readonly saved = output<SectionRestrictionConfiguration>();
  readonly cancelled = output<void>();

  private readonly i18n = inject(I18nPort);

  readonly operator = signal<RestrictionOperator>('ALL');
  readonly onUnmet = signal<RestrictionOnUnmet>('LOCKED');
  readonly conditions = signal<EditableRestrictionCondition[]>([]);
  readonly validationError = signal('');
  /**
   * Gates every GenericSelect `[value]` binding. GenericSelect writes its native
   * `<select>` value before its `@for` options reach the DOM, so a value that is
   * already bound when the select mounts is never displayed and a persisted
   * configuration looks empty on reopen. The editor therefore mounts the selects
   * with their first option (placeholder) and only exposes the persisted values
   * after the next render, when the options already exist in the DOM.
   */
  readonly selectsReady = signal(false);
  private nextClientId = 0;
  private syncedConfiguration: SectionRestrictionConfiguration | null = null;

  constructor() {
    afterEveryRender(() => this.syncWithConfiguration());
  }

  private syncWithConfiguration(): void {
    const configuration = this.configuration();
    if (this.syncedConfiguration !== configuration) {
      this.syncedConfiguration = configuration;
      this.selectsReady.set(false);
      this.validationError.set('');
      this.operator.set(configuration.operator);
      this.onUnmet.set(configuration.onUnmet);
      this.conditions.set(
        configuration.conditions.map(condition => ({
          ...condition,
          clientId: this.nextClientId++,
          ...(condition.type === 'GROUP' && condition.cohortGroupId
            ? { persistedGroupId: condition.cohortGroupId }
            : {}),
        })),
      );
      return;
    }
    if (!this.selectsReady()) this.selectsReady.set(true);
  }

  readonly operatorOptions = computed<GenericRadioOption[]>(() => {
    this.i18n.lang();
    return (['ALL', 'ANY'] as const).map(value => ({
      value,
      label: this.i18n.t(`courses.restrictionEditor.operators.${value}`),
      disabled: this.readOnly() || this.saving(),
    }));
  });
  readonly onUnmetOptions = computed<GenericRadioOption[]>(() => {
    this.i18n.lang();
    return (['LOCKED', 'HIDDEN'] as const).map(value => ({
      value,
      label: this.i18n.t(`courses.restrictionEditor.onUnmetOptions.${value}`),
      disabled: this.readOnly() || this.saving(),
    }));
  });

  readonly summary = computed(() => {
    this.i18n.lang();
    const count = this.conditions().length;
    if (count === 0) return this.i18n.t('courses.restrictionEditor.summaryEmpty');
    const combination = this.i18n.t(
      this.operator() === 'ALL'
        ? 'courses.restrictionEditor.summaryAll'
        : 'courses.restrictionEditor.summaryAny',
    );
    const result = this.i18n.t(
      this.onUnmet() === 'LOCKED'
        ? 'courses.restrictionEditor.summaryLocked'
        : 'courses.restrictionEditor.summaryHidden',
    );
    return this.i18n.t('courses.restrictionEditor.summaryText', { combination, count, result });
  });

  setOperator(value: string | undefined): void {
    if (value === 'ALL' || value === 'ANY') this.operator.set(value);
  }

  setOnUnmet(value: string | undefined): void {
    if (value === 'LOCKED' || value === 'HIDDEN') this.onUnmet.set(value);
  }

  /**
   * Adds an empty condition of that type. A new date condition opens now and has no end ("until"
   * empty means it never closes); conditions that were already there keep their own dates.
   */
  addCondition(type: RestrictionConditionType): void {
    if (this.conditions().length >= this.maxConditions) return;
    const from = type === 'DATE' ? this.toOffsetDateTime(nowDateTimeValue()) : undefined;
    this.conditions.update(items => [
      ...items,
      { type, clientId: this.nextClientId++, ...(from ? { from } : {}) },
    ]);
  }

  removeCondition(clientId: number): void {
    this.conditions.update(items => items.filter(item => item.clientId !== clientId));
  }

  updateDate(clientId: number, field: 'from' | 'until', value: string): void {
    this.conditions.update(items =>
      items.map(item =>
        item.clientId === clientId
          ? { ...item, [field]: value ? this.toOffsetDateTime(value) : undefined }
          : item,
      ),
    );
  }

  updateGroup(clientId: number, cohortGroupId: string): void {
    this.conditions.update(items =>
      items.map(item => (item.clientId === clientId ? { ...item, cohortGroupId } : item)),
    );
  }

  groupOptions(selectedGroupId?: string): GenericSelectOption[] {
    const options = this.availableGroups().map(group => ({
      value: group.id,
      label: group.name,
    }));
    if (selectedGroupId && !options.some(option => option.value === selectedGroupId)) {
      options.push({
        value: selectedGroupId,
        label: this.i18n.t('courses.restrictionEditor.configuredGroup'),
      });
    }
    return options;
  }

  updateRequiredSection(clientId: number, requiredSectionId: string): void {
    this.conditions.update(items =>
      items.map(item => (item.clientId === clientId ? { ...item, requiredSectionId } : item)),
    );
  }

  sectionOptions(selectedSectionId?: string): GenericSelectOption[] {
    const options = this.availableSections().map(section => ({
      value: section.id,
      label: section.title,
    }));
    if (selectedSectionId && !options.some(option => option.value === selectedSectionId)) {
      options.push({
        value: selectedSectionId,
        label: this.i18n.t('courses.restrictionEditor.configuredSection'),
      });
    }
    return options;
  }

  /** i18n key of the badge label of a condition type. */
  conditionLabel(type: RestrictionConditionType): string {
    return `courses.restrictionEditor.labels.${type}`;
  }

  conditionTone(type: RestrictionConditionType): 'primary' | 'gold' {
    if (type === 'DATE' || type === 'GROUP') return 'primary';
    return 'gold';
  }

  toLocalValue(value?: string): string {
    return value ? value.slice(0, 16) : '';
  }

  submit(): void {
    const error = this.validate();
    this.validationError.set(error ? this.i18n.t(error) : '');
    if (error) return;
    this.saved.emit({
      operator: this.operator(),
      onUnmet: this.onUnmet(),
      conditions: this.conditions().map(condition => this.toPayloadCondition(condition)),
    });
  }

  private toPayloadCondition(condition: EditableRestrictionCondition): RestrictionCondition {
    if (condition.type === 'DATE') {
      return { type: condition.type, from: condition.from, until: condition.until };
    }
    if (condition.type === 'GROUP') {
      return { type: condition.type, cohortGroupId: condition.cohortGroupId };
    }
    return { type: condition.type, requiredSectionId: condition.requiredSectionId };
  }

  /** i18n key of the first validation error, or an empty string when valid. */
  private validate(): string {
    for (const condition of this.conditions()) {
      if (condition.type === 'DATE') {
        if (!condition.from && !condition.until)
          return 'courses.restrictionEditor.errors.dateRequired';
        if (
          condition.from &&
          condition.until &&
          Date.parse(condition.from) >= Date.parse(condition.until)
        ) {
          return 'courses.restrictionEditor.errors.dateOrder';
        }
      } else if (condition.type === 'GROUP') {
        if (!condition.cohortGroupId || !UUID_PATTERN.test(condition.cohortGroupId)) {
          return 'courses.restrictionEditor.errors.groupUuid';
        }
        const isPersistedGroup = condition.cohortGroupId === condition.persistedGroupId;
        if (
          !isPersistedGroup &&
          !this.availableGroups().some(group => group.id === condition.cohortGroupId)
        ) {
          return 'courses.restrictionEditor.errors.groupInactive';
        }
      } else if (!condition.requiredSectionId) {
        return 'courses.restrictionEditor.errors.sectionRequired';
      } else if (!UUID_PATTERN.test(condition.requiredSectionId)) {
        return 'courses.restrictionEditor.errors.sectionUuid';
      } else if (
        !this.availableSections().some(section => section.id === condition.requiredSectionId)
      ) {
        return 'courses.restrictionEditor.errors.sectionInactive';
      }
    }
    return '';
  }

  private toOffsetDateTime(localValue: string): string {
    const localDate = new Date(localValue);
    const offsetMinutes = -localDate.getTimezoneOffset();
    const sign = offsetMinutes >= 0 ? '+' : '-';
    const absoluteMinutes = Math.abs(offsetMinutes);
    const hours = Math.floor(absoluteMinutes / 60)
      .toString()
      .padStart(2, '0');
    const minutes = (absoluteMinutes % 60).toString().padStart(2, '0');
    return `${localValue}:00${sign}${hours}:${minutes}`;
  }
}
