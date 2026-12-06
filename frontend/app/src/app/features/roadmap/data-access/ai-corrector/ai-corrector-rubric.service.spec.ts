import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import {
  AiCorrectorRubricService,
  type CorrectorRubricStatus,
} from './ai-corrector-rubric.service';

const CHALLENGE_ID = '11111111-1111-1111-1111-111111111111';
const RUBRIC_URL = `/api/practical-challenge/challenges/${CHALLENGE_ID}/llm-grading-rubric`;
const PLAN_URL = `/api/practical-challenge/challenges/${CHALLENGE_ID}/grading-plan`;

interface Answer {
  status: number;
  body: object | null;
}

const planWith = (...sources: string[]): Answer => ({
  status: 200,
  body: {
    candidate: null,
    active: { document: { items: sources.map((source, index) => ({ id: `i${index}`, source })) } },
    pendingPromptItemIds: [],
  },
});

describe('AiCorrectorRubricService', () => {
  let service: AiCorrectorRubricService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(AiCorrectorRubricService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  /** Resolves the status the service reports once both reads are answered. */
  function read(legacy: Answer, plan: Answer): Promise<CorrectorRubricStatus | undefined> {
    const result = new Promise<CorrectorRubricStatus>((resolve, reject) =>
      service.hasRubric(CHALLENGE_ID).subscribe({ next: resolve, error: reject }),
    );
    http
      .expectOne(RUBRIC_URL)
      .flush(legacy.body, { status: legacy.status, statusText: String(legacy.status) });
    http
      .expectOne(PLAN_URL)
      .flush(plan.body, { status: plan.status, statusText: String(plan.status) });
    return result;
  }

  const legacyReady: Answer = {
    status: 200,
    body: { criteria: [{ criterionId: 'a', weight: 100 }] },
  };
  const legacyEmpty: Answer = { status: 204, body: null };
  const noPlan: Answer = {
    status: 200,
    body: { candidate: null, active: null, pendingPromptItemIds: [] },
  };

  it('is ready when the legacy rubric already has criteria', async () => {
    await expect(read(legacyReady, noPlan)).resolves.toBe('ready');
  });

  it('is ready when the legacy rubric answers 204 but the active plan has an AI item', async () => {
    await expect(read(legacyEmpty, planWith('DETERMINISTIC', 'NON_DETERMINISTIC'))).resolves.toBe(
      'ready',
    );
  });

  it('is missing when the plan has only deterministic items or no active version', async () => {
    await expect(read(legacyEmpty, planWith('DETERMINISTIC'))).resolves.toBe('missing');
    await expect(read(legacyEmpty, noPlan)).resolves.toBe('missing');
    await expect(read(legacyEmpty, planWith())).resolves.toBe('missing');
  });

  it('is missing when the legacy rubric is empty and the plan or the rubric are not found', async () => {
    await expect(read({ status: 200, body: { criteria: [] } }, noPlan)).resolves.toBe('missing');
    await expect(
      read({ status: 404, body: { code: 'PRACTICAL_RUBRIC_NOT_FOUND' } }, noPlan),
    ).resolves.toBe('missing');
    await expect(read(legacyEmpty, { status: 404, body: { detail: 'nope' } })).resolves.toBe(
      'missing',
    );
  });

  it('is still ready when one read fails but the other proves a rubric', async () => {
    await expect(
      read({ status: 500, body: { detail: 'boom' } }, planWith('NON_DETERMINISTIC')),
    ).resolves.toBe('ready');
    await expect(read(legacyReady, { status: 403, body: { detail: 'forbidden' } })).resolves.toBe(
      'ready',
    );
  });

  it('reports failed when no read proves a rubric and one could not answer, so the editor can retry', async () => {
    await expect(
      read({ status: 500, body: { detail: 'boom' } }, { status: 403, body: { detail: 'no' } }),
    ).resolves.toBe('failed');
    await expect(read(legacyEmpty, { status: 500, body: { detail: 'boom' } })).resolves.toBe(
      'failed',
    );
  });
});
