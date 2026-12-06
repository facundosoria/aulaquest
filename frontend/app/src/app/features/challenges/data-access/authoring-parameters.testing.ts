import { Provider, computed, signal } from '@angular/core';

import { AuthoringParameters } from '../types/challenge-response';
import { AuthoringParametersService } from './authoring-parameters.service';

/** Backoffice values a spec can rely on: easy to tell apart, none of them a default. */
export const FAKE_AUTHORING_PARAMETERS: AuthoringParameters = {
  maxRetries: 4,
  xpByDifficulty: { easy: 100, medium: 250, hard: 500 },
  xpByComplexity: { low: 10, medium: 20, high: 30 },
  qualityVariationPercent: 15,
  aiAdjustmentPercent: 20,
  versions: { 'PAR-13': 3 },
};

/** Stand-in of the parameters service whose value a spec can change. */
export class FakeAuthoringParametersService {
  readonly value = signal<AuthoringParameters | null>(null);
  readonly parameters = this.value.asReadonly();
  readonly maxRetries = computed(() => this.value()?.maxRetries ?? null);
  readonly failed = signal(false);
  /** How many times a form asked to read the parameters again. */
  reloads = 0;

  reload(): void {
    this.reloads++;
  }
}

/**
 * Provides the parameters service without an HTTP client, so a spec that renders a form with
 * field help does not need one. Pass null to simulate an engine that does not expose them.
 */
export function provideFakeAuthoringParameters(
  initial: AuthoringParameters | null = FAKE_AUTHORING_PARAMETERS,
): Provider {
  return {
    provide: AuthoringParametersService,
    useFactory: (): FakeAuthoringParametersService => {
      const fake = new FakeAuthoringParametersService();
      fake.value.set(initial);
      return fake;
    },
  };
}
