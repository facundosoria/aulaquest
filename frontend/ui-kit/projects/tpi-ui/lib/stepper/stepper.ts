import { NgTemplateOutlet } from '@angular/common';
import { booleanAttribute, ChangeDetectionStrategy, Component, input, output } from '@angular/core';

let nextId = 0;

/** Density of the stepper layout. */
export type GenericStepperDensity = 'default' | 'compact';

/** Label visibility policy in narrow containers. */
export type GenericStepperLabels = 'auto' | 'always';

/** One step of a stepper. */
export interface GenericStep {
  id: string;
  label: string;
  /** Optional secondary line rendered under the label in vertical orientation. */
  description?: string;
  locked?: boolean;
}

/** Ordered steps of a flow, marking each one done, active or pending. */
@Component({
  selector: 'generic-stepper',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgTemplateOutlet],
  templateUrl: './stepper.html',
  styleUrl: './stepper.css',
  host: {
    '[class.density-compact]': "density() === 'compact'",
    '[class.labels-always]': "labels() === 'always'",
  },
})
export class GenericStepper {
  /** Steps in order. */
  readonly steps = input<GenericStep[]>([]);
  /** Index of the active step. */
  readonly currentIndex = input(0);
  /** Layout direction. */
  readonly orientation = input<'horizontal' | 'vertical'>('horizontal');
  /** Density of the stepper layout (smaller padding and circles when compact). */
  readonly density = input<GenericStepperDensity>('default');
  /** Label visibility in narrow containers: 'auto' collapses under 600px, 'always' keeps labels. */
  readonly labels = input<GenericStepperLabels>('auto');
  /**
   * Renders each step as plain text instead of a button: no focus stop, no click, no `locked`
   * semantics. `aria-current` stays on the active step. For flows that only show where the user is.
   */
  readonly readonly = input(false, { transform: booleanAttribute });
  /** Emits the clicked step and its index. Locked steps never emit. */
  readonly stepClick = output<{ step: GenericStep; index: number }>();

  private readonly uid = `tpi-stepper-${nextId++}`;

  protected descriptionId(stepId: string): string {
    return `${this.uid}-${stepId}-desc`;
  }

  /** State of the step at `index`, relative to `currentIndex`. */
  stateOf(index: number): 'done' | 'active' | 'todo' {
    if (index < this.currentIndex()) return 'done';
    if (index === this.currentIndex()) return 'active';
    return 'todo';
  }

  /** Emits `stepClick` unless the step is locked. */
  onClick(step: GenericStep, index: number): void {
    if (step.locked) return;
    this.stepClick.emit({ step, index });
  }
}
