import { NgTemplateOutlet } from '@angular/common';
import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  contentChildren,
  ElementRef,
  inject,
  input,
  model,
  output,
  viewChild,
} from '@angular/core';
import { GenericLiveAnnouncer } from '../a11y/live-announcer';
import { GenericStep, GenericStepper } from '../stepper/stepper';
import { GenericWizardStep } from './wizard-step';

/** Payload of the `next`, `back` and `finish` outputs of `generic-wizard`. */
export interface GenericWizardEvent {
  /** Id of the step the user was on when the action fired. */
  stepId: string;
  /** Index of that step. */
  index: number;
}

/**
 * Multi-step flow built on `generic-stepper`. Project `generic-wizard-step` children; only the
 * active step's content is rendered. Per-step validity gates forward navigation in linear mode,
 * and `next`, `back` and `finish` outputs let the host persist or submit; the wizard never
 * submits anything itself.
 */
@Component({
  selector: 'generic-wizard',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericStepper, NgTemplateOutlet],
  templateUrl: './wizard.html',
  styleUrl: './wizard.css',
})
export class GenericWizard {
  /** Index of the active step. Two-way bindable. */
  readonly currentIndex = model(0);
  /**
   * Linear mode: the user cannot reach a step beyond the first incomplete one, neither with the
   * stepper nor with Next. Turn it off to allow free navigation.
   */
  readonly linear = input(true, { transform: booleanAttribute });
  /** Stepper layout direction. */
  readonly orientation = input<'horizontal' | 'vertical'>('horizontal');
  /** Accessible name of the wizard region. */
  readonly ariaLabel = input('Asistente');
  /** Label of the Back button. */
  readonly backLabel = input('Atrás');
  /** Label of the Next button. */
  readonly nextLabel = input('Siguiente');
  /** Label of the Finish button, shown on the last step. */
  readonly finishLabel = input('Finalizar');
  /** Builds the live announcement made when the active step changes. */
  readonly announce = input<(position: number, total: number, label: string) => string>(
    (position, total, label) => `Paso ${position} de ${total}: ${label}`,
  );

  /** Emits when Next moves forward from a step. */
  readonly next = output<GenericWizardEvent>();
  /** Emits when Back moves back from a step. */
  readonly back = output<GenericWizardEvent>();
  /** Emits when Finish is pressed on the last, valid step. */
  readonly finish = output<GenericWizardEvent>();

  protected readonly stepItems = contentChildren(GenericWizardStep);
  private readonly panel = viewChild<ElementRef<HTMLElement>>('panel');
  private readonly announcer = inject(GenericLiveAnnouncer);

  /** Last index the user may reach: the first incomplete step in linear mode, else the last. */
  protected readonly reachableIndex = computed(() => {
    const items = this.stepItems();
    if (!this.linear()) return items.length - 1;
    const firstInvalid = items.findIndex(step => !step.valid());
    return firstInvalid === -1 ? items.length - 1 : firstInvalid;
  });
  /** Active index clamped to the existing steps and, in linear mode, to the reachable one. */
  readonly activeIndex = computed(() =>
    Math.max(0, Math.min(this.currentIndex(), this.stepItems().length - 1, this.reachableIndex())),
  );
  /** The active step, or `undefined` when there are none. */
  protected readonly active = computed<GenericWizardStep | undefined>(
    () => this.stepItems()[this.activeIndex()],
  );
  protected readonly stepperSteps = computed<GenericStep[]>(() =>
    this.stepItems().map((step, index) => ({
      id: step.id(),
      label: step.label(),
      description: step.description() || undefined,
      locked: index > this.reachableIndex(),
    })),
  );
  protected readonly isFirst = computed(() => this.activeIndex() === 0);
  protected readonly isLast = computed(() => this.activeIndex() >= this.stepItems().length - 1);
  protected readonly canAdvance = computed(() => {
    const step = this.active();
    return !!step && (!this.linear() || step.valid());
  });
  protected readonly canFinish = computed(() => !!this.active()?.valid());

  /** Moves to `index` when that step is reachable. Returns whether it moved. */
  goTo(index: number): boolean {
    if (index < 0 || index >= this.stepItems().length || index > this.reachableIndex()) {
      return false;
    }
    if (index === this.activeIndex()) return false;
    this.currentIndex.set(index);
    this.afterMove(index);
    return true;
  }

  /** Advances one step when allowed; emits `next`. */
  goNext(): void {
    const step = this.active();
    if (!step || this.isLast() || !this.canAdvance()) return;
    const index = this.activeIndex();
    this.next.emit({ stepId: step.id(), index });
    this.currentIndex.set(index + 1);
    this.afterMove(index + 1);
  }

  /** Goes back one step; emits `back`. */
  goBack(): void {
    const step = this.active();
    if (!step || this.isFirst()) return;
    const index = this.activeIndex();
    this.back.emit({ stepId: step.id(), index });
    this.currentIndex.set(index - 1);
    this.afterMove(index - 1);
  }

  /** Emits `finish` when on the last step and it is valid. */
  goFinish(): void {
    const step = this.active();
    if (!step || !this.isLast() || !this.canFinish()) return;
    this.finish.emit({ stepId: step.id(), index: this.activeIndex() });
  }

  protected onStepClick(event: { index: number }): void {
    this.goTo(event.index);
  }

  private afterMove(index: number): void {
    const items = this.stepItems();
    const step = items[index];
    if (step) {
      this.announcer.announce(this.announce()(index + 1, items.length, step.label()));
    }
    this.panel()?.nativeElement.focus();
  }
}
