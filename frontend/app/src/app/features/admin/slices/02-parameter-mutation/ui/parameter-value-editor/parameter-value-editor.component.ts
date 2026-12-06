import {
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  input,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericCheckbox,
  GenericIcon,
  GenericSelect,
  GenericSelectOption,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n';
import { DeleteBlockReason, ParameterValueDraft } from '../../data-access/parameter-value-draft';
import {
  MAX_LEVEL_CURVE_COUNT,
  MIN_LEVEL_CURVE_COUNT,
} from '../../data-access/parameter-value.validator';

const PAR_15_OPTIONS: GenericSelectOption[] = [
  { value: 'mensual', label: 'Mensual' },
  { value: 'trimestral', label: 'Trimestral' },
  { value: 'semestral', label: 'Semestral' },
  { value: 'anual', label: 'Anual' },
  { value: 'ante_cambio_modelo', label: 'Ante cambio de modelo' },
];

const DELETE_REASON_KEYS: Readonly<Record<DeleteBlockReason, string>> = {
  'base-difficulty': 'admin.parameterEditor.deleteBlocked.baseDifficulty',
  'first-level': 'admin.parameterEditor.deleteBlocked.firstLevel',
};

/**
 * Friendly controls for a new parameter value (select, number and grid inputs), with Spanish
 * labels and units. It only draws: the state and its rules live in the `ParameterValueDraft`
 * its container creates, so the admin edit form and the course parameters editor share them.
 *
 * It is not a pure presentational component: the `draft` it receives is mutated through its
 * signals as the user types, and that is how the container reads the result.
 */
@Component({
  selector: 'app-parameter-value-editor',
  standalone: true,
  imports: [
    GenericButtonStyle,
    GenericCheckbox,
    GenericIcon,
    GenericSelect,
    GenericTextarea,
    TPipe,
  ],
  template: `
    @if (draft().isBooleanScalar()) {
      <generic-checkbox
        [label]="draft().parameterName()"
        [checked]="draft().booleanScalarValue()"
        [error]="draft().valueErrorKey() ? (draft().valueErrorKey() | t) : ''"
        [disabled]="locked()"
        (checkedChange)="draft().setBooleanValue($event)"
      />
    } @else if (draft().isJsonStructure()) {
      <generic-textarea
        [label]="draft().parameterName()"
        [hint]="'courses.parameters.jsonHint' | t"
        [rows]="8"
        [value]="draft().jsonValueText()"
        [error]="draft().valueErrorKey() ? (draft().valueErrorKey() | t) : ''"
        [disabled]="locked()"
        (valueChange)="draft().setJsonValueText($event)"
      />
    } @else if (draft().isPar15()) {
      <generic-select
        [label]="'admin.parameterEditor.frequencyLabel' | t"
        [options]="par15Options"
        [disabled]="locked()"
        [value]="draft().stringScalarValue()"
        (valueChange)="draft().setValue($event)"
      />
    } @else if (draft().isObjectRecord()) {
      <div class="object-fields-grid">
        @for (field of draft().objectFields(); track field.key) {
          <div class="field-group">
            <div class="field-label-row">
              <label class="field-label" [htmlFor]="idPrefix() + 'field-' + field.key">
                {{ field.label }}
              </label>
              @if (draft().canAddOptions()) {
                <button
                  genericButton
                  variant="ghost"
                  size="sm"
                  destructive
                  type="button"
                  [attr.aria-label]="'admin.parameterEditor.removeAria' | t: { name: field.label }"
                  [attr.aria-describedby]="
                    draft().deleteBlockReason(field.key) ? idPrefix() + 'delete-reason' : null
                  "
                  [disabled]="locked() || draft().deleteBlockReason(field.key) !== null"
                  (click)="draft().removeExistingField(field.key)"
                >
                  {{ 'common.actions.delete' | t }}
                </button>
              }
            </div>

            <div class="input-with-unit">
              @if (draft().prefixLabel()) {
                <span class="prefix-badge">{{ draft().prefixLabel() }}</span>
              }
              <!-- ui-kit#147: GenericInput lacks unit/prefix, ariaLabel and focus() -->
              <input
                [id]="idPrefix() + 'field-' + field.key"
                type="number"
                class="field-input"
                [value]="field.value ?? ''"
                [disabled]="locked() || draft().isFixedField(field.key)"
                [attr.aria-invalid]="draft().hasValueError() ? true : null"
                [attr.aria-describedby]="fieldDescribedBy(field.key)"
                (input)="onObjectPropertyChange(field.key, $event)"
              />
              @if (draft().unitLabel()) {
                <span class="unit-badge">{{ draft().unitLabel() }}</span>
              }
            </div>
          </div>
        }
      </div>

      <!-- One note for the whole grid, not one per row, so every row keeps the same height. -->
      @if (deleteReason(); as reason) {
        <div class="delete-reason" [id]="idPrefix() + 'delete-reason'">
          {{ deleteReasonKey(reason) | t }}
        </div>
      }

      @if (draft().isLevelCurve()) {
        <div class="field-hint level-curve-hint">
          {{
            'admin.parameterEditor.levelCurveHint' | t: { min: minLevelCount, max: maxLevelCount }
          }}
        </div>
      }

      @if (draft().sortsByValue()) {
        <div class="field-hint level-curve-hint">
          {{ 'admin.parameterEditor.sortedByValueHint' | t }}
        </div>
      }

      @if (draft().canAddOptions()) {
        @for (row of draft().extraRows(); track row.id) {
          <div class="extra-row">
            @if (draft().hasFixedNames()) {
              <span class="extra-name-fixed">{{ row.label }}</span>
            } @else {
              <div class="input-with-unit">
                <!-- ui-kit#147: GenericInput lacks unit/prefix, ariaLabel and focus() -->
                <input
                  type="text"
                  class="field-input"
                  [attr.aria-label]="'admin.parameterEditor.newOptionNameLabel' | t"
                  [placeholder]="'admin.parameterEditor.newOptionNamePlaceholder' | t"
                  maxlength="40"
                  [value]="row.name"
                  [disabled]="locked()"
                  (input)="onExtraName(row.id, $event)"
                />
              </div>
            }
            <div class="input-with-unit">
              @if (draft().prefixLabel()) {
                <span class="prefix-badge">{{ draft().prefixLabel() }}</span>
              }
              <!-- ui-kit#147: GenericInput lacks unit/prefix, ariaLabel and focus() -->
              <input
                type="number"
                class="field-input"
                [attr.aria-label]="
                  'admin.parameterEditor.optionValue'
                    | t: { name: row.label || ('admin.parameterEditor.newOption' | t) }
                "
                [value]="row.value ?? ''"
                [disabled]="locked()"
                (input)="onExtraValue(row.id, $event)"
              />
              @if (draft().unitLabel()) {
                <span class="unit-badge">{{ draft().unitLabel() }}</span>
              }
            </div>
            <button
              genericButton
              variant="ghost"
              size="sm"
              destructive
              type="button"
              [attr.aria-label]="
                'admin.parameterEditor.removeAria'
                  | t: { name: row.label || ('admin.parameterEditor.newOption' | t) }
              "
              [disabled]="locked()"
              (click)="draft().removeOption(row.id)"
            >
              {{ 'common.actions.delete' | t }}
            </button>
          </div>
        }
        <button
          genericButton
          variant="ghost"
          size="sm"
          type="button"
          class="add-option"
          [disabled]="locked() || draft().isAddLevelsDisabled()"
          (click)="draft().addOption()"
        >
          <generic-icon name="plus" [size]="14" />
          {{ 'admin.parameterEditor.addOption' | t }}
        </button>
      }
    } @else if (draft().isNumericScalar()) {
      <div class="field-group">
        <div class="input-with-unit">
          @if (draft().prefixLabel()) {
            <span class="prefix-badge">{{ draft().prefixLabel() }}</span>
          }
          <!-- ui-kit#147: GenericInput lacks unit/prefix, ariaLabel and focus() -->
          <input
            type="number"
            class="field-input"
            [attr.aria-label]="
              draft().isDynamic()
                ? draft().parameterName()
                : ('admin.parameterEditor.newNumericValueLabel' | t)
            "
            [value]="draft().numericScalarValue()"
            [disabled]="locked()"
            [attr.aria-invalid]="draft().hasValueError() ? true : null"
            [attr.aria-describedby]="draft().hasValueError() ? idPrefix() + 'value-error' : null"
            (input)="onNumericChange($event)"
            [placeholder]="'admin.parameterEditor.newNumericValuePlaceholder' | t"
          />
          @if (draft().unitLabel()) {
            <span class="unit-badge">{{ draft().unitLabel() }}</span>
          }
        </div>
      </div>
    } @else if (draft().isStringScalar()) {
      <div class="field-group">
        <!-- ui-kit#147: GenericInput lacks unit/prefix, ariaLabel and focus() -->
        <input
          type="text"
          class="field-input text-field"
          [attr.aria-label]="
            draft().isDynamic()
              ? draft().parameterName()
              : ('admin.parameterEditor.newTextValueLabel' | t)
          "
          [value]="draft().stringScalarValue()"
          [disabled]="locked()"
          [attr.aria-invalid]="draft().hasValueError() ? true : null"
          [attr.aria-describedby]="draft().hasValueError() ? idPrefix() + 'value-error' : null"
          (input)="onStringChange($event)"
        />
      </div>
    }

    @if (draft().hasValueError() && !draft().isBooleanScalar() && !draft().isJsonStructure()) {
      <div class="field-error-msg" [id]="idPrefix() + 'value-error'" role="alert">
        {{ draft().valueErrorKey() ? (draft().valueErrorKey() | t) : draft().valueError() }}
      </div>
    }
    @if (draft().extrasError()) {
      <div class="field-error-msg" [id]="idPrefix() + 'extras-error'">
        {{ draft().extrasError() }}
      </div>
    }
  `,
  styleUrl: './parameter-value-editor.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ParameterValueEditorComponent {
  /** Editing state to draw; the container owns it and reads the value from it. */
  readonly draft = input.required<ParameterValueDraft>();
  /** True while saving or while the container asks a question: the controls are disabled. */
  readonly locked = input(false);
  /**
   * Prefix of the `id`s of the controls and messages. Empty by default; set it when two editors
   * can be on screen at once so their ids do not collide.
   */
  readonly idPrefix = input('');

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly par15Options = PAR_15_OPTIONS;
  readonly minLevelCount = MIN_LEVEL_CURVE_COUNT;
  readonly maxLevelCount = MAX_LEVEL_CURVE_COUNT;

  /** Why some entry of the grid cannot be deleted, or null when every one can. */
  readonly deleteReason = computed<DeleteBlockReason | null>(() => {
    const draft = this.draft();
    for (const field of draft.objectFields()) {
      const reason = draft.deleteBlockReason(field.key);
      if (reason) {
        return reason;
      }
    }
    return null;
  });

  /**
   * Ids of the messages that describe the number field of an entry: the note that tells why it is
   * locked and the problem of the value, so a screen reader announces both when it reaches it.
   */
  fieldDescribedBy(key: string): string | null {
    const ids: string[] = [];
    if (this.draft().isFixedField(key)) {
      ids.push(`${this.idPrefix()}delete-reason`);
    }
    if (this.draft().valueError()) {
      ids.push(`${this.idPrefix()}value-error`);
    }
    return ids.length > 0 ? ids.join(' ') : null;
  }

  /** Translation key of the sentence for a reason. */
  deleteReasonKey(reason: DeleteBlockReason): string {
    return DELETE_REASON_KEYS[reason];
  }

  /**
   * The number field of an option, whether it was just added or was already saved, so a container
   * can give it the focus without knowing this component's markup. Returns whether it found one.
   */
  focusField(key: string | undefined): boolean {
    if (!key) return false;
    const root = this.host.nativeElement;
    const added = this.draft()
      .extraRows()
      .findIndex(row => row.key === key);
    const field =
      added >= 0
        ? root.querySelectorAll<HTMLInputElement>('.extra-row input[type="number"]')[added]
        : Array.from(root.querySelectorAll<HTMLInputElement>('.object-fields-grid input')).find(
            input => input.id === `${this.idPrefix()}field-${key}`,
          );
    field?.focus();
    return field !== undefined;
  }

  onExtraName(id: number, event: Event): void {
    this.draft().setExtraName(id, (event.target as HTMLInputElement).value);
  }

  onExtraValue(id: number, event: Event): void {
    this.draft().setExtraValue(id, readNumber(event));
  }

  onNumericChange(event: Event): void {
    this.draft().setValue(readNumber(event));
  }

  onStringChange(event: Event): void {
    this.draft().setValue((event.target as HTMLInputElement).value);
  }

  onObjectPropertyChange(key: string, event: Event): void {
    this.draft().setObjectField(key, readNumber(event));
  }
}

/** Reads a number input: a blank or unreadable field is `undefined`, never `""`. */
function readNumber(event: Event): number | undefined {
  const text = (event.target as HTMLInputElement).value.trim();
  if (text === '') {
    return undefined;
  }
  const parsed = Number(text);
  return Number.isNaN(parsed) ? undefined : parsed;
}
