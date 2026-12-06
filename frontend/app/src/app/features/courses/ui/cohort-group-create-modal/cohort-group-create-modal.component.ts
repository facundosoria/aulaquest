import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericButton, GenericCallout, GenericInput, GenericDrawer } from '@2026-p4-fe/ui';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { CohortGroup } from '../../data-access/cohort-groups.models';

/**
 * Presentational modal that validates and emits a new cohort group name. A name the server
 * refuses (`nameError`) goes under the field; any other failure (`requestError`) above the form.
 */
@Component({
  selector: 'app-cohort-group-create-modal',
  standalone: true,
  imports: [
    OverlayFocusDirective,
    GenericButton,
    GenericCallout,
    GenericInput,
    GenericDrawer,
    TPipe,
  ],
  template: `
    <form (submit)="onSubmit($event)">
      <generic-drawer
        [closeLabel]="'common.actions.close' | t"
        [open]="true"
        [title]="(group() ? 'courses.groupEdit.title' : 'courses.groups.create') | t"
        [subtitle]="(group() ? 'courses.groupEdit.subtitle' : 'courses.groupCreate.subtitle') | t"
        size="sm"
        [dismissable]="!submitting()"
        (closed)="cancelled.emit()"
      >
        <div class="form-content">
          @if (requestError()) {
            <generic-callout tone="danger" [live]="false">
              <p>{{ requestError() }}</p>
            </generic-callout>
          }
          <generic-input
            [label]="'courses.groupCreate.name' | t"
            [placeholder]="'courses.groupCreate.namePlaceholder' | t"
            [value]="name()"
            [error]="validationError() || nameError()"
            [disabled]="submitting()"
            (valueChange)="name.set($event)"
          />
          <p class="field-hint">{{ 'courses.groupCreate.hint' | t }}</p>
        </div>

        <div footer class="modal-actions">
          <generic-button
            type="button"
            variant="ghost"
            size="sm"
            [disabled]="submitting()"
            (click)="cancelled.emit()"
          >
            {{ 'courses.common.cancel' | t }}
          </generic-button>
          <generic-button type="submit" variant="primary" size="sm" [disabled]="isCreateDisabled()">
            @if (submitting()) {
              {{ (group() ? 'courses.groupEdit.saving' : 'courses.groupCreate.creating') | t }}
            } @else {
              {{ (group() ? 'courses.groupEdit.save' : 'courses.groups.create') | t }}
            }
          </generic-button>
        </div>
      </generic-drawer>
    </form>
  `,
  styles: `
    .form-content {
      display: grid;
      gap: 0.5rem;
      min-width: 0;
    }

    .field-hint {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: 0.8rem;
    }

    .modal-actions {
      display: flex;
      justify-content: flex-end;
      gap: 0.75rem;
      width: 100%;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortGroupCreateModalComponent {
  readonly group = input<CohortGroup | null>(null);
  readonly submitting = input(false);
  readonly requestError = input('');
  readonly nameError = input('');
  readonly saved = output<string>();
  readonly created = output<string>();
  readonly cancelled = output<void>();

  private readonly i18n = inject(I18nPort);

  readonly name = signal('');

  constructor() {
    effect(() => {
      const g = this.group();
      if (g) {
        this.name.set(g.name);
      } else {
        this.name.set('');
      }
    });
  }

  readonly validationError = computed(() => {
    this.i18n.lang();
    const value = this.name().trim();
    if (!value && this.name().length > 0) return this.i18n.t('courses.groupCreate.nameRequired');
    if (value.length > 100) return this.i18n.t('courses.groupCreate.nameLength');
    return '';
  });
  readonly isCreateDisabled = computed(
    () => this.submitting() || !this.name().trim() || Boolean(this.validationError()),
  );

  onSubmit(event: SubmitEvent): void {
    event.preventDefault();
    this.submit();
  }

  submit(): void {
    const name = this.name().trim();
    if (!name || this.isCreateDisabled()) return;
    this.created.emit(name);
    this.saved.emit(name);
  }
}
