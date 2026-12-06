import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { BackendRoadmapResponse } from '../roadmap-http/backend-roadmap.dto';

import { StudentException, StudentExceptionRequest } from './student-exception.models';
import { StudentExceptionsService } from './student-exceptions.service';

const NODE = 'node-1';
const STUDENT = 'student-1';
const EXCEPTIONS_PATH = `/api/roadmap/nodes/${NODE}/student-exceptions`;

const EXCEPTION: StudentException = {
  studentId: STUDENT,
  availableUntil: '2026-11-20T23:59:00Z',
  allowedRetries: 2,
  note: 'Enfermedad',
  createdBy: 'prof-1',
  createdAt: '2026-11-13T10:00:00Z',
  updatedBy: 'prof-1',
  updatedAt: '2026-11-13T10:00:00Z',
};

describe('StudentExceptionsService', () => {
  let service: StudentExceptionsService;
  let httpTesting: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(StudentExceptionsService);
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpTesting.verify();
  });

  it('lists the exceptions of one node through the gateway', async () => {
    const listed = firstValueFrom(service.listStudentExceptions(NODE));
    const request = httpTesting.expectOne(EXCEPTIONS_PATH);
    expect(request.request.method).toBe('GET');
    request.flush({ data: [EXCEPTION] });
    expect(await listed).toEqual([EXCEPTION]);
  });

  it('upserts the exception of one student with the three values of the contract', async () => {
    const body: StudentExceptionRequest = {
      availableUntil: '2026-11-20T23:59:00Z',
      allowedRetries: null,
      note: null,
    };
    const saved = firstValueFrom(service.putStudentException(NODE, STUDENT, body));
    const request = httpTesting.expectOne(`${EXCEPTIONS_PATH}/${STUDENT}`);
    expect(request.request.method).toBe('PUT');
    // The case converter turns these keys into available_until, allowed_retries and note on the wire.
    expect(request.request.body).toEqual({
      availableUntil: '2026-11-20T23:59:00Z',
      allowedRetries: null,
      note: null,
    });
    request.flush({ data: EXCEPTION });
    expect(await saved).toEqual(EXCEPTION);
  });

  it('removes the exception of one student', () => {
    service.deleteStudentException(NODE, STUDENT).subscribe();
    const request = httpTesting.expectOne(`${EXCEPTIONS_PATH}/${STUDENT}`);
    expect(request.request.method).toBe('DELETE');
    request.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('finds the node of a challenge in the course map', async () => {
    const roadmap = {
      id: 'roadmap-1',
      courseId: 'cohort-1',
      archived: false,
      sections: [
        {
          id: 'section-1',
          name: 'Unidad 1',
          sortOrder: 1,
          nodes: [
            {
              id: NODE,
              type: 'CHALLENGE',
              name: 'Parcial',
              sortOrder: 1,
              mandatory: true,
              challengeId: 'challenge-1',
            },
            {
              id: 'node-2',
              type: 'CHALLENGE',
              name: 'Otro',
              sortOrder: 2,
              mandatory: false,
              challengeId: 'challenge-2',
            },
          ],
        },
      ],
    } as unknown as BackendRoadmapResponse;
    const found = firstValueFrom(service.nodesOfChallenge('cohort-1', 'challenge-1'));
    httpTesting
      .expectOne('/api/roadmap/courses/cohort-1/roadmaps')
      .flush({ data: [{ roadmapId: 'roadmap-1' }] });
    httpTesting.expectOne('/api/roadmap/roadmaps/roadmap-1').flush({ data: roadmap });
    expect(await found).toEqual([NODE]);
  });

  it('answers no node when the challenge is not on the course map', async () => {
    const found = firstValueFrom(service.nodesOfChallenge('cohort-1', 'challenge-9'));
    httpTesting.expectOne('/api/roadmap/courses/cohort-1/roadmaps').flush({ data: [] });
    httpTesting.expectOne('/api/roadmap/courses/cohort-1').flush({
      data: { id: 'roadmap-1', courseId: 'cohort-1', archived: false, sections: [] },
    });
    expect(await found).toEqual([]);
  });
});
