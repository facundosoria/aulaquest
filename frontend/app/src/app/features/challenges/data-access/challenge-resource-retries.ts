import { effect, signal, type WritableSignal } from '@angular/core';

import { ApiError } from '../../../core/models/problem-details.model';
import { challengeErrorStatus } from './challenge-error-message';

const RETRY_DELAYS_MS = [700, 1600] as const;

interface RetryableChallengeResource {
  error(): unknown;
  isLoading(): boolean;
  hasValue?(): boolean;
  reload(): boolean;
}

export interface ChallengeResourceRetryController<TKey extends string> {
  retryAll(): void;
  retry(key: TKey): void;
}

/** Retries transient failures on challenge GET resources, keeping retries bounded and cancellable. */
export function watchChallengeResourceRetries<TKey extends string>(
  resources: Record<TKey, RetryableChallengeResource>,
): ChallengeResourceRetryController<TKey> {
  const keys = Object.keys(resources) as TKey[];
  const attempts = new Map<TKey, WritableSignal<number>>();

  for (const key of keys) {
    const attempt = signal(0);
    attempts.set(key, attempt);
    effect(onCleanup => {
      const currentAttempt = attempt();
      const resource = resources[key];
      const failure = resource.error();
      if (resource.isLoading()) return;
      if (!failure) {
        if (resource.hasValue?.() && currentAttempt > 0) attempt.set(0);
        return;
      }

      if (!isTransientLoadFailure(failure)) return;
      const delay = RETRY_DELAYS_MS[currentAttempt];
      if (delay === undefined) return;

      const timer = setTimeout(() => {
        attempt.set(currentAttempt + 1);
        resource.reload();
      }, delay);

      onCleanup(() => clearTimeout(timer));
    });
  }

  return {
    retryAll: (): void => {
      for (const key of keys) {
        attempts.get(key)?.set(0);
        resources[key].reload();
      }
    },
    retry: (key: TKey): void => {
      attempts.get(key)?.set(0);
      resources[key].reload();
    },
  };
}

function isTransientLoadFailure(failure: unknown): boolean {
  if (failure instanceof ApiError && failure.slug === 'service-unavailable') return false;
  const status = challengeErrorStatus(failure);
  return status === 0 || status === 408 || (status >= 500 && status < 600);
}
