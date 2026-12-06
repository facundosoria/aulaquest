import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { ChallengeCopyService } from './challenge-copy.service';
import type { ChallengeCopyOperation } from './challenge-copy.models';

const SOURCE_ID = '11111111-1111-4111-8111-111111111111';
const COHORT_ID = '22222222-2222-4222-8222-222222222222';
const OPERATION_ID = '33333333-3333-4333-8333-333333333333';
const BASE = '/engine-challenge/challenges';

const COMPLETED: ChallengeCopyOperation = {
  operationId: OPERATION_ID,
  status: 'COMPLETED',
  destinationId: '44444444-4444-4444-8444-444444444444',
  sourceChallengeId: SOURCE_ID,
  sourceVersion: 3,
  error: null,
  destinationCourseCohortId: COHORT_ID,
};

describe('ChallengeCopyService', () => {
  let http: HttpTestingController;
  let service: ChallengeCopyService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(ChallengeCopyService);
  });
  afterEach(() => http.verify());

  it('asks for the copy with the cohort in wire keys, its Idempotency-Key and no toast', () => {
    let result: ChallengeCopyOperation | undefined;
    service.copyToCohort(SOURCE_ID, COHORT_ID, 'copy-key').subscribe(op => (result = op));

    const request = http.expectOne(`/api${BASE}/${SOURCE_ID}/copy-to-cohort`);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ destination_course_cohort_id: COHORT_ID });
    expect(request.request.headers.get('Idempotency-Key')).toBe('copy-key');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(COMPLETED);

    expect(result).toEqual(COMPLETED);
  });

  it('reads the operation of a pending copy', () => {
    let result: ChallengeCopyOperation | undefined;
    service.copyOperation(OPERATION_ID).subscribe(op => (result = op));

    const request = http.expectOne(`/api${BASE}/copy-operations/${OPERATION_ID}`);
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ ...COMPLETED, status: 'PENDING', destination_id: null });

    expect(result?.status).toBe('PENDING');
    expect(result?.operationId).toBe(OPERATION_ID);
  });
});
