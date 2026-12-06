import { provideHttpClient, withInterceptors, HttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import {
  mandatoryConditionKind,
  ReferenceRunFacts,
  referenceRunState,
} from './mandatory-conditions';
import { AttemptDetail } from './practical-challenges.models';

const quiet: ReferenceRunFacts = {
  status: null,
  loading: false,
  notRun: false,
  loadFailed: false,
  stale: false,
};

describe('mandatoryConditionKind', () => {
  it('recognizes exactly the two catalog types that have a mandatory condition', () => {
    expect(mandatoryConditionKind('BUG_FIXING')).toBe('BUG_FIXING');
    expect(mandatoryConditionKind('REFACTORING')).toBe('REFACTORING');
  });

  for (const type of [
    'ALGORITHMS_WITH_AUTOMATIC_TESTS',
    'SQL',
    'FULLSTACK',
    'bug_fixing',
    'Refactoring',
    'BUG_FIXING_V2',
    '',
  ]) {
    it('gives "' + type + '" no mandatory condition, so nothing on the screen changes', () => {
      expect(mandatoryConditionKind(type)).toBeNull();
    });
  }

  it('gives a missing type no mandatory condition', () => {
    expect(mandatoryConditionKind(undefined)).toBeNull();
    expect(mandatoryConditionKind(null)).toBeNull();
  });
});

describe('referenceRunState', () => {
  it('says nothing while nothing is known', () => {
    expect(referenceRunState(quiet)).toBe('unknown');
  });

  it('reports a ready, pending, invalid and stale run', () => {
    expect(referenceRunState({ ...quiet, status: 'READY' })).toBe('ready');
    expect(referenceRunState({ ...quiet, status: 'PENDING' })).toBe('pending');
    expect(referenceRunState({ ...quiet, status: 'INVALID' })).toBe('invalid');
    expect(referenceRunState({ ...quiet, status: 'READY', stale: true })).toBe('stale');
  });

  it('reports a template that was never saved as not run', () => {
    expect(referenceRunState({ ...quiet, notRun: true })).toBe('notRun');
  });

  it('keeps a technical failure apart from a code problem', () => {
    expect(referenceRunState({ ...quiet, status: 'FAILED' })).toBe('failed');
    expect(referenceRunState({ ...quiet, loadFailed: true })).toBe('failed');
    expect(referenceRunState({ ...quiet, status: 'READY', loadFailed: true })).toBe('failed');
  });

  it('is pending while the run is being requested or read', () => {
    expect(referenceRunState({ ...quiet, loading: true })).toBe('pending');
    expect(referenceRunState({ ...quiet, status: 'READY', loading: true })).toBe('pending');
  });

  it('does not call a pending run stale', () => {
    expect(referenceRunState({ ...quiet, status: 'PENDING', stale: true })).toBe('pending');
  });
});

describe('the mandatory condition on the wire', () => {
  it('reads the attempt detail of the backend with the names of the model', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    const http = TestBed.inject(HttpClient);
    const controller = TestBed.inject(HttpTestingController);

    const promise = firstValueFrom(http.get<AttemptDetail>('/api/attempts/attempt-1'));
    controller.expectOne('/api/attempts/attempt-1').flush({
      id: 'attempt-1',
      mandatory_condition: { kind: 'BUG_FIXING', rule_version: 1 },
    });

    expect((await promise).mandatoryCondition).toEqual({ kind: 'BUG_FIXING', ruleVersion: 1 });
    controller.verify();
  });
});
