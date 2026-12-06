import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  model,
  output,
} from '@angular/core';

import {
  GenericButton,
  GenericModal,
  GenericRadioGroup,
  GenericRadioOption,
  GenericSelect,
  GenericSelectOption,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { AuthoringMode } from '../../data-access/authoring-flow.store';
import { CALIBRATION_HELP } from '../../help-topics';

/** A published rubric of the course the teacher can change. */
export interface ExistingRubricOption {
  id: string;
  name: string;
  version: number;
  active: boolean;
}

export type StartSource = 'blank' | 'existing';

/**
 * "¿Desde dónde empezás?": a new rubric (from scratch or a template, chosen on the next screen) or
 * the next version of a rubric of the course. The next version needs the server to accept a base
 * version (pending P2): until then that choice says so and cannot be picked.
 */
@Component({
  selector: 'app-authoring-start-modal',
  imports: [
    GenericButton,
    GenericModal,
    GenericRadioGroup,
    GenericSelect,
    HelpHintComponent,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './authoring-start-modal.component.html',
  styleUrl: './authoring-start-modal.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuthoringStartModalComponent {
  private readonly i18n = inject(I18nPort);

  readonly open = model(false);
  readonly mode = input.required<AuthoringMode>();
  readonly rubrics = input<readonly ExistingRubricOption[]>([]);
  /** Whether the server can save the next version of a rubric (P2). */
  readonly nextVersionAvailable = input(false);
  readonly started = output<{ source: StartSource; baseId: string | null }>();

  protected readonly help = CALIBRATION_HELP;
  protected readonly source = linkedSignal<boolean, StartSource>({
    source: () => this.open(),
    computation: () => 'blank',
  });
  protected readonly baseId = linkedSignal(() => this.rubrics()[0]?.id ?? '');

  protected readonly base = computed(
    () => this.rubrics().find(item => item.id === this.baseId()) ?? null,
  );

  protected readonly sourceOptions = computed<GenericRadioOption[]>(() => {
    this.i18n.lang();
    const unavailable = !this.nextVersionAvailable() || this.rubrics().length === 0;
    return [
      {
        value: 'blank',
        label: this.i18n.t('calibrationFlow.start.blank'),
        description: this.i18n.t('calibrationFlow.start.blankHint'),
      },
      {
        value: 'existing',
        label: this.i18n.t('calibrationFlow.start.existing'),
        description: this.i18n.t(
          !this.nextVersionAvailable()
            ? 'calibrationFlow.start.existingUnavailable'
            : this.rubrics().length === 0
              ? 'calibrationFlow.start.existingNone'
              : 'calibrationFlow.start.existingHint',
        ),
        disabled: unavailable,
      },
    ];
  });

  protected readonly rubricOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return this.rubrics().map(item => ({
      value: item.id,
      label: this.i18n.t('calibrationFlow.start.rubricOption', {
        name: item.name,
        version: item.version,
        state: this.i18n.t(
          item.active ? 'calibrationFlow.state.active' : 'calibrationFlow.state.inactive',
        ),
      }),
    }));
  });

  protected pickSource(value: string | undefined): void {
    this.source.set(value === 'existing' ? 'existing' : 'blank');
  }

  protected confirm(): void {
    const existing = this.source() === 'existing' && this.nextVersionAvailable();
    this.started.emit({
      source: existing ? 'existing' : 'blank',
      baseId: existing ? this.baseId() || null : null,
    });
    this.open.set(false);
  }
}
