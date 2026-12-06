import { HttpErrorResponse } from '@angular/common/http';
import { Injector } from '@angular/core';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { of, throwError } from 'rxjs';

import { ApiError } from '../../../../../../core/models/problem-details.model';

import { ExecutionTargetAssignment, TestsScope } from './execution-target.models';
import { ExecutionTargetService } from './execution-target.service';
import { DEFAULT_TARGET_VALUE, ExecutionTargetStore } from './execution-target.store';

const SCOPE: TestsScope = { testsRepo: 'org/repo', testsPath: 'tests' };

const ASSIGNMENT: ExecutionTargetAssignment = {
  ...SCOPE,
  availableTargets: [
    { id: 1, name: 'Jenkins UTN', kind: 'JENKINS', isDefault: true, active: true },
    { id: 2, name: 'Actions org', kind: 'GITHUB_ACTIONS', isDefault: false, active: true },
    { id: 3, name: 'Old', kind: 'JENKINS', isDefault: false, active: false },
  ],
  assignedTargetId: null,
  effectiveTargetId: 1,
  locked: false,
  lockReason: null,
};

describe('ExecutionTargetStore', () => {
  const service = { get: vi.fn(), assign: vi.fn() };
  let store: InstanceType<typeof ExecutionTargetStore>;

  beforeEach(() => {
    service.get.mockReset().mockReturnValue(of(ASSIGNMENT));
    service.assign.mockReset();
    store = Injector.create({
      providers: [ExecutionTargetStore, { provide: ExecutionTargetService, useValue: service }],
    }).get(ExecutionTargetStore);
  });

  it('startsWithoutAssignment', () => {
    expect(store.status()).toBe('idle');
    expect(store.effectiveTarget()).toBeNull();
    expect(store.assignedValue()).toBe(DEFAULT_TARGET_VALUE);
  });

  it('loadsTheAssignmentAndOffersOnlyActiveTargets', () => {
    store.load(SCOPE);

    expect(store.status()).toBe('loaded');
    expect(store.availableTargets().map(target => target.id)).toEqual([1, 2]);
    expect(store.defaultTarget()?.name).toBe('Jenkins UTN');
    expect(store.effectiveTarget()?.id).toBe(1);
  });

  it('reportsAFailedLoad', () => {
    service.get.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));

    store.load(SCOPE);

    expect(store.status()).toBe('failed');
    expect(store.assignment()).toBeNull();
  });

  it('knowsTheCiOfTheTargetInUse', () => {
    store.load(SCOPE);

    expect(store.effectiveKind()).toBe('JENKINS');
  });

  it('picksTheDefaultTargetOfACiAndOtherwiseTheFirstActiveOne', () => {
    store.load(SCOPE);

    expect(store.targetOfKind('JENKINS')?.id).toBe(1);
    expect(store.targetOfKind('GITHUB_ACTIONS')?.id).toBe(2);
  });

  it('hasNoTargetForACiWithoutActiveTargets', () => {
    service.get.mockReturnValue(
      of({
        ...ASSIGNMENT,
        availableTargets: ASSIGNMENT.availableTargets.filter(t => t.kind === 'JENKINS'),
      }),
    );
    store.load(SCOPE);

    expect(store.targetOfKind('GITHUB_ACTIONS')).toBeNull();
  });

  it('assignKeepsTheAnswerOfTheSandbox', () => {
    store.load(SCOPE);
    const answer = { ...ASSIGNMENT, assignedTargetId: 2, effectiveTargetId: 2 };
    service.assign.mockReturnValue(of(answer));
    const settled = vi.fn();

    store.assign(SCOPE, 2, settled);

    expect(service.assign).toHaveBeenCalledWith(SCOPE, 2);
    expect(store.assignedValue()).toBe('2');
    expect(store.saveStatus()).toBe('saved');
    expect(settled).toHaveBeenCalledWith(true);
  });

  it('assignReloadsAndReportsLockedWhenThereAreRealSubmissions', () => {
    store.load(SCOPE);
    service.assign.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));
    service.get.mockReturnValue(of({ ...ASSIGNMENT, locked: true }));
    const settled = vi.fn();

    store.assign(SCOPE, 2, settled);

    expect(store.saveStatus()).toBe('locked');
    expect(store.locked()).toBe(true);
    expect(settled).toHaveBeenCalledWith(false);
  });

  it('assignAlsoRecognisesTheConflictAsAnApiErrorFromTheProblemBody', () => {
    store.load(SCOPE);
    service.assign.mockReturnValue(
      throwError(
        () =>
          new ApiError(
            {
              type: 'about:blank',
              title: 'Locked',
              status: 409,
              detail: '',
              instance: '',
              requestId: '',
            },
            null,
          ),
      ),
    );

    store.assign(SCOPE, 2);

    expect(store.saveStatus()).toBe('locked');
  });

  it('assignReloadsAndReportsUnavailableWhenTheTargetIsNoLongerAssignable', () => {
    store.load(SCOPE);
    service.get.mockClear();
    service.assign.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 422 })));
    const settled = vi.fn();

    store.assign(SCOPE, 2, settled);

    expect(store.saveStatus()).toBe('unavailable');
    expect(service.get).toHaveBeenCalledTimes(1);
    expect(settled).toHaveBeenCalledWith(false);
  });

  it('assignReportsAnyOtherFailureWithoutReloading', () => {
    store.load(SCOPE);
    service.get.mockClear();
    service.assign.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));

    store.assign(SCOPE, 2);

    expect(store.saveStatus()).toBe('failed');
    expect(service.get).not.toHaveBeenCalled();
  });

  it('resetForgetsTheChallenge', () => {
    store.load(SCOPE);

    store.reset();

    expect(store.status()).toBe('idle');
    expect(store.assignment()).toBeNull();
  });
});
