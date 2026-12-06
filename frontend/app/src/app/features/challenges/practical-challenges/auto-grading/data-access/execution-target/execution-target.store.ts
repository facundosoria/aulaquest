import { HttpErrorResponse } from '@angular/common/http';
import { computed, inject } from '@angular/core';

import { ApiError } from '../../../../../../core/models/problem-details.model';

import { patchState, signalStore, withComputed, withMethods, withState } from '@ngrx/signals';

import {
  ExecutionTargetAssignment,
  ExecutionTargetKind,
  ExecutionTargetOption,
  TestsScope,
} from './execution-target.models';
import { ExecutionTargetService } from './execution-target.service';

/**
 * Where the assignment is: nothing asked yet, loading, loaded or failed to load.
 */
export type ExecutionTargetStatus = 'idle' | 'loading' | 'loaded' | 'failed';

/**
 * How the last assignment went: nothing sent, in flight, done, refused because real submissions
 * exist (`409`), refused because the target is no longer assignable (`422`), or failed.
 */
export type ExecutionTargetSaveStatus =
  'idle' | 'saving' | 'saved' | 'locked' | 'unavailable' | 'failed';

interface ExecutionTargetState {
  readonly status: ExecutionTargetStatus;
  readonly assignment: ExecutionTargetAssignment | null;
  readonly saveStatus: ExecutionTargetSaveStatus;
}

const initialState: ExecutionTargetState = {
  status: 'idle',
  assignment: null,
  saveStatus: 'idle',
};

const HTTP_CONFLICT = 409;
const HTTP_UNPROCESSABLE = 422;

/**
 * HTTP status of a failed request. The HTTP stack throws either the raw `HttpErrorResponse` or the
 * `ApiError` the auth interceptor builds from the problem body.
 * @param failure thrown value
 * @returns the status, or undefined when the failure has none (e.g. no network)
 */
function statusOf(failure: unknown): number | undefined {
  if (failure instanceof HttpErrorResponse) {
    return failure.status;
  }
  return failure instanceof ApiError ? failure.problem.status : undefined;
}

/**
 * How a failed assignment is told to the teacher: a `409` means real submissions exist, a `422`
 * that the chosen target is no longer assignable, anything else is a generic failure.
 * @param failure thrown value
 * @returns the save status to keep
 */
function failureStatus(failure: unknown): ExecutionTargetSaveStatus {
  switch (statusOf(failure)) {
    case HTTP_CONFLICT:
      return 'locked';
    case HTTP_UNPROCESSABLE:
      return 'unavailable';
    default:
      return 'failed';
  }
}

/**
 * Value of the select that stands for "no assignment: use the default target".
 */
export const DEFAULT_TARGET_VALUE = '';

/**
 * Execution target of a challenge (HU-10.3-T5): the targets the teacher can pick and the one in
 * use. Provided by the screen that shows it, so every challenge starts from a clean state.
 */
export const ExecutionTargetStore = signalStore(
  withState(initialState),
  withComputed(store => {
    const availableTargets = computed<readonly ExecutionTargetOption[]>(
      () => store.assignment()?.availableTargets.filter(target => target.active) ?? [],
    );
    return {
      availableTargets,
      /** The target jobs go to right now: the assigned one or, without assignment, the default. */
      effectiveTarget: computed(() => {
        const assignment = store.assignment();
        return (
          assignment?.availableTargets.find(t => t.id === assignment.effectiveTargetId) ?? null
        );
      }),
      /** CI of the target in use, which the segmented control shows as chosen. */
      effectiveKind: computed(() => {
        const assignment = store.assignment();
        return (
          assignment?.availableTargets.find(t => t.id === assignment.effectiveTargetId)?.kind ??
          null
        );
      }),
      defaultTarget: computed(() => availableTargets().find(target => target.isDefault) ?? null),
      /** Select value of the assignment: the id of the assigned target, or the default value. */
      assignedValue: computed(() =>
        String(store.assignment()?.assignedTargetId ?? DEFAULT_TARGET_VALUE),
      ),
      locked: computed(() => store.assignment()?.locked ?? false),
    };
  }),
  withMethods((store, service = inject(ExecutionTargetService)) => {
    const load = (scope: TestsScope): void => {
      patchState(store, { status: 'loading' });
      service.get(scope).subscribe({
        next: assignment => patchState(store, { status: 'loaded', assignment }),
        error: () => patchState(store, { status: 'failed', assignment: null }),
      });
    };

    /**
     * Target a CI is reached through: the default one when it runs on that CI, else the first active
     * one.
     * @param kind CI the teacher chose
     * @returns the target, or null when no active target runs on that CI
     */
    const targetOfKind = (kind: ExecutionTargetKind): ExecutionTargetOption | null => {
      const ofKind = store.availableTargets().filter(target => target.kind === kind);
      return ofKind.find(target => target.isDefault) ?? ofKind[0] ?? null;
    };

    return {
      load,
      targetOfKind,
      /** Forgets the loaded challenge, e.g. when the screen has none. */
      reset(): void {
        patchState(store, initialState);
      },
      /**
       * Assigns a target, or clears the assignment with a `null` target.
       * @param scope repository and path of the tests of the challenge
       * @param targetId target to assign, or null for the default one
       * @param onSettled called once with whether the assignment was saved
       */
      assign(
        scope: TestsScope,
        targetId: number | null,
        onSettled?: (saved: boolean) => void,
      ): void {
        patchState(store, { saveStatus: 'saving' });
        service.assign(scope, targetId).subscribe({
          next: assignment => {
            patchState(store, { assignment, saveStatus: 'saved' });
            onSettled?.(true);
          },
          error: (failure: unknown) => {
            const status = failureStatus(failure);
            patchState(store, { saveStatus: status });
            if (status !== 'failed') {
              // The refusal changes what can be picked, so the list is read again.
              load(scope);
            }
            onSettled?.(false);
          },
        });
      },
    };
  }),
);
