import { Signal, inject, signal } from '@angular/core';

import { patchState, signalStoreFeature, withMethods, withProps, withState } from '@ngrx/signals';
import { Subscription } from 'rxjs';

import { HttpGenericService } from '../../../../../../core/http';

import { TestCard } from '../cards/test-card.model';

import { mapServerErrors, targetKey } from './field-error-map';
import {
  GradingValidationErrorKind,
  GradingValidationResult,
  ServerFieldError,
  ValidationTarget,
} from './grading-validation.models';
import { validateGradingConfig } from './grading-validation.service';

/** Wait after the last change before validating automatically (HU-8.3-T9). */
export const AUTO_VALIDATION_DELAY_MS = 1000;

/** Status of the Sandbox validation of the current `grading.yml`. */
export type GradingValidationStatus = 'idle' | 'validating' | 'valid' | 'invalid' | 'error';

/** State of the Sandbox validation, kept under `validation` in the store. */
export interface GradingValidationState {
  readonly status: GradingValidationStatus;
  /** Last text the Sandbox answered `valid` or `invalid` for; null before any answer. */
  readonly yaml: string | null;
  /** Errors of the last `invalid` answer, each with the control it belongs to. */
  readonly errors: readonly ServerFieldError[];
  /** Why the last call could not validate, when `status` is `error`. */
  readonly errorKind: GradingValidationErrorKind | null;
  /** Total errors of the last `invalid` answer; above `errors.length` when the Sandbox cut them. */
  readonly errorCount: number;
}

/** Nothing validated yet. */
export const initialGradingValidationState: GradingValidationState = {
  status: 'idle',
  yaml: null,
  errors: [],
  errorKind: null,
  errorCount: 0,
};

/** What the validation slice reads from the store it is composed into. */
export interface GradingValidationDeps {
  /** Cards in suite order: `suites[i]` errors go to the i-th card. */
  readonly cards: Signal<readonly TestCard[]>;
  /** True while the form has local errors: automatic validation waits until they are fixed. */
  readonly hasLocalErrors: Signal<boolean>;
}

/**
 * SignalStore feature that validates the current `grading.yml` text against the Sandbox: now (the
 * "Validar" button) or 1000 ms after the last change when there are no local errors. A change
 * discards the call in flight, and an answer for a text that is no longer the current one is
 * ignored. Read-only: it never changes the text. Compose it with
 * `withFeature(store => withGradingValidation({ cards: store.cards, hasLocalErrors }))`.
 * @param deps signals of the host store
 * @returns the store feature
 */
// eslint-disable-next-line @typescript-eslint/explicit-function-return-type -- NgRx infers the feature type
export function withGradingValidation(deps: GradingValidationDeps) {
  return signalStoreFeature(
    withState<{ validation: GradingValidationState }>({
      validation: initialGradingValidationState,
    }),
    withProps(() => ({
      _validationHttp: inject(HttpGenericService),
      /** Current `grading.yml` text, the one a validation sends and an answer must match. */
      _currentGradingYaml: signal<string | null>(null),
    })),
    withMethods(store => {
      let timer: ReturnType<typeof setTimeout> | null = null;
      let inFlight: Subscription | null = null;

      const cancelPending = (): void => {
        if (timer !== null) {
          clearTimeout(timer);
          timer = null;
        }
        inFlight?.unsubscribe();
        inFlight = null;
      };

      const apply = (sent: string, result: GradingValidationResult): void => {
        if (sent !== store._currentGradingYaml()) {
          return;
        }
        const current = store.validation();
        switch (result.kind) {
          case 'valid':
            patchState(store, {
              validation: { ...initialGradingValidationState, status: 'valid', yaml: sent },
            });
            return;
          case 'invalid':
            patchState(store, {
              validation: {
                status: 'invalid',
                yaml: sent,
                errors: mapServerErrors(
                  result.errors,
                  deps.cards().map(card => card.uid),
                ),
                errorKind: null,
                errorCount: result.errorCount,
              },
            });
            return;
          case 'error':
            patchState(store, {
              validation: { ...current, status: 'error', errorKind: result.error },
            });
        }
      };

      const send = (): void => {
        cancelPending();
        const sent = store._currentGradingYaml();
        if (sent === null) {
          return;
        }
        patchState(store, {
          validation: { ...store.validation(), status: 'validating', errorKind: null },
        });
        inFlight = validateGradingConfig(store._validationHttp, sent).subscribe(result => {
          inFlight = null;
          apply(sent, result);
        });
      };

      return {
        /**
         * Validates the current text now, local errors or not (the "Validar" button).
         */
        validateGradingYaml(): void {
          send();
        },

        /**
         * Records a new current text: discards the call in flight and validates 1000 ms after the
         * last change, when there are no local errors then. It also schedules a text that
         * `resetValidation(yaml)` just set, so a file loaded from outside the form is validated.
         * @param yaml the `grading.yml` text the page now holds
         */
        gradingYamlChanged(yaml: string | null): void {
          cancelPending();
          store._currentGradingYaml.set(yaml);
          if (store.validation().status === 'validating') {
            patchState(store, { validation: { ...store.validation(), status: 'idle' } });
          }
          timer = setTimeout(() => {
            timer = null;
            if (!deps.hasLocalErrors()) {
              send();
            }
          }, AUTO_VALIDATION_DELAY_MS);
        },

        /**
         * Drops the server errors shown under one control, when its field is edited. The total
         * drops by the same amount, so the errors the Sandbox did not send keep their count.
         * @param target control whose errors are cleared
         */
        clearServerErrors(target: ValidationTarget): void {
          const key = targetKey(target);
          const validation = store.validation();
          const errors = validation.errors.filter(error => targetKey(error.target) !== key);
          const cleared = validation.errors.length - errors.length;
          if (cleared > 0) {
            const errorCount = validation.errorCount - cleared;
            // With nothing left to fix the text is no longer known to be invalid: do not keep
            // blocking the save until the next answer.
            const status = errorCount <= 0 ? 'idle' : validation.status;
            patchState(store, { validation: { ...validation, status, errors, errorCount } });
          }
        },

        /**
         * Forgets every result and cancels the pending work, without validating.
         * @param currentYaml the text the page holds from now on (null when there is none)
         */
        resetValidation(currentYaml: string | null = null): void {
          cancelPending();
          store._currentGradingYaml.set(currentYaml);
          patchState(store, { validation: initialGradingValidationState });
        },
      };
    }),
  );
}
