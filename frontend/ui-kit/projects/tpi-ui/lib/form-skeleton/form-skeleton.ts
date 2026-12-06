import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  input,
  numberAttribute,
} from '@angular/core';
import { GenericStepsSkeleton } from './steps-skeleton';

/** Structural layout of a form-level loading skeleton. */
export type GenericFormSkeletonLayout = 'split' | 'form' | 'editor' | 'source';

/**
 * Form-level loading placeholder matching creation screens (`split`, `form`, `editor`, and
 * `source`). Announces `label` once inside a single `role="status"` + `aria-busy="true"` region
 * while keeping all decorative blocks hidden from assistive technology.
 */
@Component({
  selector: 'generic-form-skeleton',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericStepsSkeleton],
  templateUrl: './form-skeleton.html',
  styleUrl: './form-skeleton.css',
})
export class GenericFormSkeleton {
  /** Translated loading announcement read once by assistive technology. */
  readonly label = input.required<string>();
  /** Visual page skeleton shape matching the target creation screen. */
  readonly layout = input<GenericFormSkeletonLayout>('form');
  /** Renders an inline step strip placeholder above the form skeleton. */
  readonly showSteps = input(false, { transform: booleanAttribute });
  /** Renders a bottom action bar placeholder for sticky Save/Cancel controls. */
  readonly showActions = input(false, { transform: booleanAttribute });
  /** Number of steps shown when `showSteps` is enabled (defaults to 3, clamped >= 1). */
  readonly steps = input(3, { transform: numberAttribute });
}
