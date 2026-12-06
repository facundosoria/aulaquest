import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  Injector,
  input,
  linkedSignal,
  output,
  viewChild,
} from '@angular/core';
import { disabled, form, FormField, maxLength } from '@angular/forms/signals';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericDrawer,
  GenericInput,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { I18nPort } from '../../../../../../core/i18n';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';

import { ParameterValueComponent } from '../../../01-parameters-catalog/ui/parameter-value/parameter-value.component';
import { formatMicroserviceList } from '../../../01-parameters-catalog/data-access/format-microservice';
import { parameterDisplayName } from '../../../01-parameters-catalog/data-access/global-parameter.model';
import {
  findDifficultiesBelowBase,
  hasUnsavedChanges,
  LowXpDifficulty,
} from '../../data-access/parameter-change-review';
import {
  ParameterToEdit,
  UpdateParameterPayload,
} from '../../data-access/parameter-mutation.models';
import { createParameterValueDraft } from '../../data-access/parameter-value-draft';
import { ParameterConfirmDialogComponent } from '../parameter-confirm-dialog/parameter-confirm-dialog.component';
import { ParameterValueEditorComponent } from '../parameter-value-editor/parameter-value-editor.component';
import { PARAMETER_MUTATION_HELP_TOPICS } from '../../help-topics';

/**
 * Longest reason the panel accepts.
 */
const REASON_MAX_LENGTH = 500;
const NAME_MAX_LENGTH = 100;

/** Values of the form: name, description and reason. */
interface ParameterEditFormModel {
  name: string;
  description: string;
  reason: string;
}

/** The question the panel is asking the admin; `null` when it is not asking anything. */
type PendingDialog =
  | { readonly kind: 'low-xp'; readonly items: readonly LowXpDifficulty[] }
  | { readonly kind: 'discard' };

/**
 * Edit form for a single global parameter (HU01 CA1/CA2/CA4, Slice 2).
 *
 * Shows the parameter key (read-only), affected consumer microservices,
 * name, description, visual editor for value and reason textarea.
 */
@Component({
  selector: 'app-parameter-edit-modal',
  standalone: true,
  imports: [
    FormField,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericDrawer,
    GenericInput,
    GenericTextarea,
    HelpHintComponent,
    OverlayFocusDirective,
    ParameterConfirmDialogComponent,
    ParameterValueComponent,
    ParameterValueEditorComponent,
    TPipe,
  ],
  template: `
    <!-- The page renders this component only while a parameter is open, so the drawer stays open. -->
    <generic-drawer
      [open]="true"
      side="right"
      size="lg"
      [title]="'admin.backoffice.parameters.edit.title' | t"
      [subtitle]="displayName()"
      [closeLabel]="'admin.backoffice.parameters.edit.close' | t"
      [dismissable]="!submitting()"
      (closed)="onDismiss()"
    >
      <form class="form" (submit)="submit($event)" novalidate>
        <!-- While a question is open, the fields are inert: the admin answers it first. -->
        <div class="form-body" [attr.inert]="dialog() ? '' : null">
          @if (requestError()) {
            <generic-callout
              tone="danger"
              [title]="'admin.backoffice.parameters.edit.requestErrorTitle' | t"
            >
              <p>{{ requestError() }}</p>
            </generic-callout>
          }

          <generic-callout
            tone="warning"
            [title]="'admin.backoffice.parameters.edit.notRetroactiveTitle' | t"
          >
            <p>{{ 'admin.backoffice.parameters.edit.notRetroactiveBody' | t }}</p>
          </generic-callout>

          <!-- Read-only Key and Affected Services Info -->
          <div class="param-header-card">
            <div class="key-field">
              <span class="section-label">
                {{ 'admin.backoffice.parameters.edit.keyLabel' | t }}
              </span>
              <span class="param-key-badge">{{ parameter().key }}</span>
            </div>

            <div class="affected-services-section">
              <span class="section-label">
                {{ 'admin.backoffice.parameters.edit.affectedServices' | t }}
              </span>
              @if (formattedAffectedServices().length > 0) {
                <div class="affected-chips">
                  @for (service of formattedAffectedServices(); track service) {
                    <generic-badge tone="secondary" size="sm">{{ service }}</generic-badge>
                  }
                </div>
              } @else {
                <span class="no-affected-notice">
                  {{ 'admin.backoffice.parameters.edit.noAffected' | t }}
                </span>
              }
            </div>
          </div>

          <!-- Parameter Name and Description fields -->
          <div class="metadata-fields">
            <generic-input
              [label]="'admin.backoffice.parameters.edit.nameLabel' | t"
              [placeholder]="'admin.backoffice.parameters.edit.namePlaceholder' | t"
              [maxlength]="100"
              [error]="nameError()"
              [formField]="editForm.name"
            />

            <generic-textarea
              [label]="'admin.backoffice.parameters.edit.descriptionLabel' | t"
              [placeholder]="'admin.backoffice.parameters.edit.descriptionPlaceholder' | t"
              [rows]="2"
              [formField]="editForm.description"
            />
          </div>

          <!-- Current parameter value presentation -->
          <div class="current-value-section">
            <span class="section-label">
              {{
                'admin.backoffice.parameters.edit.currentValue'
                  | t: { version: parameter().version }
              }}
            </span>
            <div class="current-value-card">
              <app-parameter-value [value]="parameter().value" [parameterKey]="parameter().key" />
            </div>
          </div>

          <!-- Visual editor for new value -->
          <div class="visual-editor-section">
            <!-- Only the parameters whose options grow (PAR-01, PAR-02, PAR-09) need this help. -->
            <div class="title-row">
              <span class="section-label">
                {{ 'admin.backoffice.parameters.edit.newValue' | t }}
              </span>
              @if (valueDraft.canAddOptions()) {
                <app-help-hint [topic]="help.difficultiesAndLevels" />
              }
            </div>
            <app-parameter-value-editor [draft]="valueDraft" [locked]="isLocked()" />
          </div>

          <!-- Reason of the change -->
          <generic-textarea
            [label]="'admin.backoffice.parameters.edit.reasonLabel' | t"
            [hint]="reasonHint"
            [placeholder]="'admin.backoffice.parameters.edit.reasonPlaceholder' | t"
            [rows]="2"
            [error]="reasonError()"
            [formField]="editForm.reason"
          />
        </div>

        @if (dialog(); as pending) {
          @if (pending.kind === 'low-xp') {
            <app-parameter-confirm-dialog
              [title]="'admin.backoffice.parameters.edit.lowXp.title' | t"
              [confirmLabel]="'admin.backoffice.parameters.edit.lowXp.confirm' | t"
              [cancelLabel]="'admin.backoffice.parameters.edit.lowXp.cancel' | t"
              (confirmed)="acceptLowXp()"
              (cancelled)="dismissDialog()"
            >
              @for (line of lowXpLines(); track line) {
                <p>{{ line }}</p>
              }
              <p>{{ 'admin.backoffice.parameters.edit.lowXp.question' | t }}</p>
            </app-parameter-confirm-dialog>
          } @else {
            <app-parameter-confirm-dialog
              [title]="'admin.backoffice.parameters.edit.discard.title' | t"
              [confirmLabel]="'admin.backoffice.parameters.edit.discard.confirm' | t"
              [cancelLabel]="'admin.backoffice.parameters.edit.discard.cancel' | t"
              confirmVariant="danger"
              (confirmed)="discardChanges()"
              (cancelled)="dismissDialog()"
            >
              <p>{{ discardMessage() }}</p>
            </app-parameter-confirm-dialog>
          }
        }

        <div class="actions">
          <generic-button
            type="button"
            variant="ghost"
            [disabled]="isLocked()"
            (click)="requestClose()"
          >
            {{ 'common.actions.cancel' | t }}
          </generic-button>
          <generic-button type="submit" variant="primary" [disabled]="!canSubmit()">
            {{
              (submitting() ? 'common.actions.saving' : 'admin.backoffice.parameters.edit.submit')
                | t
            }}
          </generic-button>
        </div>
      </form>
    </generic-drawer>
  `,
  styleUrl: './parameter-edit-modal.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ParameterEditModalComponent {
  /** Parameter currently shown for editing. */
  readonly parameter = input.required<ParameterToEdit>();
  /** True while the (future) PUT request is in flight. */
  readonly submitting = input(false);
  /** Error message from the last failed submit attempt, if any. */
  readonly requestError = input('');

  /** Emits the new value, reason, and updated metadata once validated. */
  readonly confirmed = output<UpdateParameterPayload>();
  /** Emits when the admin cancels or dismisses the modal. */
  readonly cancelled = output<void>();

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly drawer = viewChild.required(GenericDrawer);
  private readonly valueEditor = viewChild(ParameterValueEditorComponent);
  private readonly injector = inject(Injector);
  private readonly i18n = inject(I18nPort);

  /** Form model linked to the current parameter. */
  private readonly formModel = linkedSignal<ParameterToEdit, ParameterEditFormModel>({
    source: this.parameter,
    computation: param => ({
      name: param.name ?? '',
      description: param.description ?? '',
      reason: '',
    }),
  });

  /** Signal form for name, description and reason. */
  readonly editForm = form(this.formModel, path => {
    disabled(path.name, () => this.isLocked());
    maxLength(path.name, NAME_MAX_LENGTH);

    disabled(path.description, () => this.isLocked());

    disabled(path.reason, () => this.isLocked());
    maxLength(path.reason, REASON_MAX_LENGTH);
  });

  /** Field accessors. */
  /** Subtitle of the drawer: the name its catalog declares; the key stays in the read-only card. */
  readonly displayName = computed(() => parameterDisplayName(this.parameter()));
  readonly nameValue = computed(() => this.formModel().name);
  readonly descriptionValue = computed(() => this.formModel().description);
  readonly reason = computed(() => this.formModel().reason);

  /** Formatted affected consumer microservices list. */
  readonly formattedAffectedServices = computed<string[]>(() => {
    const param = this.parameter();
    const rawServices: string[] = [];
    if (param.ownerMicroservice) {
      rawServices.push(param.ownerMicroservice);
    }
    if (param.consumers && param.consumers.length > 0) {
      rawServices.push(...param.consumers);
    }
    return formatMicroserviceList(rawServices, key => this.i18n.t(key));
  });

  /** Becomes true after the first submit attempt, so errors only show then. */
  readonly hasSubmitted = linkedSignal({ source: this.parameter, computation: () => false });
  /** Question the panel is asking the admin; it starts over with each parameter. */
  readonly dialog = linkedSignal<ParameterToEdit, PendingDialog | null>({
    source: this.parameter,
    computation: () => null,
  });

  /** Editing state of the new value (`ParameterValueDraft`); it starts over with each parameter. */
  readonly valueDraft = createParameterValueDraft(this.parameter, this.hasSubmitted, this.i18n);
  /** Help beside the new value, for the parameters whose options grow (HC-05). */
  protected readonly help = PARAMETER_MUTATION_HELP_TOPICS;
  /**
   * New value being edited, preloaded with the current one.
   */
  readonly draftValue = this.valueDraft.draftValue;

  /** Shown under the reason field explaining it is optional. */
  readonly reasonHint = 'Opcional.';

  /** Fields and buttons are locked while saving or while a question is open in the panel. */
  readonly isLocked = computed(() => this.submitting() || this.dialog() !== null);

  readonly nameError = computed(() => {
    this.i18n.lang();
    if (!this.hasSubmitted()) return '';
    // Name is required only if user explicitly cleared an existing name
    if (this.parameter().name && !this.nameValue().trim()) {
      return this.i18n.t('admin.backoffice.parameters.edit.nameRequired');
    }
    const kinds = this.editForm
      .name()
      .errors()
      .map(err => err.kind);
    if (kinds.includes('maxLength')) {
      return this.i18n.t('admin.backoffice.parameters.edit.nameTooLong');
    }
    return '';
  });

  readonly reasonError = computed(() => {
    this.i18n.lang();
    const kinds = this.editForm
      .reason()
      .errors()
      .map(error => error.kind);
    if (kinds.includes('maxLength')) {
      return this.i18n.t('admin.parameterEditor.reasonTooLong', { max: REASON_MAX_LENGTH });
    }
    return '';
  });

  /** Whether the reason is within allowed limits (optional, max length). */
  private readonly isReasonValid = computed(() => this.reason().length <= REASON_MAX_LENGTH);

  /** Whether the name is valid. If parameter originally had a name, it cannot be cleared to empty. */
  private readonly isNameValid = computed(() => {
    const val = this.nameValue().trim();
    if (this.parameter().name && !val) return false;
    return val.length <= NAME_MAX_LENGTH;
  });

  /** Closing the panel now would lose a changed value, metadata or a reason already typed. */
  private readonly hasUnsavedWork = computed(() => {
    const baseChanged = hasUnsavedChanges(
      this.parameter().value,
      this.valueDraft.finalValue(),
      this.reason(),
    );
    const nameChanged = (this.parameter().name ?? '') !== this.nameValue();
    const descChanged = (this.parameter().description ?? '') !== this.descriptionValue();
    return baseChanged || nameChanged || descChanged;
  });

  readonly canSubmit = computed(() => {
    if (this.isLocked()) return false;
    if (!this.hasUnsavedWork()) return false;
    if (!this.isReasonValid()) return false;
    if (!this.isNameValid()) return false;
    return this.valueDraft.hasValidLevelCount();
  });

  /** One sentence per added difficulty, naming every base difficulty that grants more XP. */
  readonly lowXpLines = computed(() => {
    const pending = this.dialog();
    this.i18n.lang();
    if (pending?.kind !== 'low-xp') return [];
    const draft = this.valueDraft;
    const name = (key: string): string => draft.labelOf(key);
    const amount = (xp: number): string =>
      `${draft.prefixLabel()}${xp} ${draft.unitLabel()}`.trim();
    return pending.items.map(item => {
      const bases = item.lowerThan.map(base => `“${name(base.key)}” (${amount(base.xp)})`);
      return this.i18n.t('admin.parameterEditor.lowXpLine', {
        name: name(item.key),
        xp: amount(item.xp),
        bases: joinNames(bases, this.i18n.locale()),
      });
    });
  });

  /** What closing the panel would lose, and what the admin still has to do to keep it. */
  readonly discardMessage = computed(() => {
    this.i18n.lang();
    return this.i18n.t('admin.parameterEditor.discardMessage');
  });

  submit(event: SubmitEvent): void {
    event.preventDefault();
    if (this.isLocked()) return;
    this.hasSubmitted.set(true);
    if (
      this.nameError() ||
      this.valueDraft.valueError() ||
      this.valueDraft.extrasError() ||
      this.reasonError()
    ) {
      return;
    }

    const belowBase = findDifficultiesBelowBase(
      this.parameter().key,
      this.parameter().value,
      this.valueDraft.finalValue(),
    );
    if (belowBase.length > 0) {
      this.dialog.set({ kind: 'low-xp', items: belowBase });
      return;
    }
    this.emitConfirmed();
  }

  requestClose(): void {
    if (this.isLocked()) return;
    if (this.hasUnsavedWork()) {
      this.dialog.set({ kind: 'discard' });
      return;
    }
    this.cancelled.emit();
  }

  acceptLowXp(): void {
    this.dialog.set(null);
    this.emitConfirmed();
  }

  discardChanges(): void {
    this.dialog.set(null);
    this.cancelled.emit();
  }

  dismissDialog(): void {
    const pending = this.dialog();
    this.dialog.set(null);
    const flaggedKey = pending?.kind === 'low-xp' ? pending.items[0]?.key : undefined;
    afterNextRender(
      () => {
        if (!this.valueEditor()?.focusField(flaggedKey)) {
          const textareas =
            this.host.nativeElement.querySelectorAll<HTMLTextAreaElement>('textarea');
          textareas[textareas.length - 1]?.focus();
        }
      },
      { injector: this.injector },
    );
  }

  protected onDismiss(): void {
    this.drawer().open.set(true);
    if (this.dialog()) {
      this.dismissDialog();
      return;
    }
    this.requestClose();
  }

  private emitConfirmed(): void {
    const payload: UpdateParameterPayload = {
      value: this.valueDraft.finalValue(),
      reason: this.reason().trim(),
    };
    const nameTrimmed = this.nameValue().trim();
    if (nameTrimmed) {
      payload.name = nameTrimmed;
    }
    const descTrimmed = this.descriptionValue().trim();
    if (descTrimmed) {
      payload.description = descTrimmed;
    } else if (this.parameter().description) {
      payload.description = '';
    }
    this.confirmed.emit(payload);
  }
}

/** Joins names the way the language does: "A", "A y B", "A, B y C" / "A, B, and C". */
function joinNames(names: readonly string[], locale: string): string {
  return new Intl.ListFormat(locale, { style: 'long', type: 'conjunction' }).format(names);
}
