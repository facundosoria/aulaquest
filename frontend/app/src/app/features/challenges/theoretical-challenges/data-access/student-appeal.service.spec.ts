import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../../core/http';

import {
  StudentAppealService,
  appealEndpoint,
  attemptAppealsEndpoint,
} from './student-appeal.service';

const setup = (): {
  service: StudentAppealService;
  get: ReturnType<typeof vi.fn>;
  post: ReturnType<typeof vi.fn>;
} => {
  const get = vi.fn().mockReturnValue(of([]));
  const post = vi.fn().mockReturnValue(of({}));
  TestBed.configureTestingModule({
    providers: [
      StudentAppealService,
      { provide: HttpGenericService, useValue: { get, post, resource: vi.fn() } },
    ],
  });
  return { service: TestBed.inject(StudentAppealService), get, post };
};

describe('appeal endpoints (HU122)', () => {
  it('builds the student paths from the attempt and the question alone', () => {
    expect(appealEndpoint('att-1', 7)).toBe(
      '/theoretical-challenge/attempts/att-1/questions/7/appeal',
    );
    expect(attemptAppealsEndpoint('att-1')).toBe('/theoretical-challenge/attempts/att-1/appeals');
  });
});

describe('StudentAppealService (HU122)', () => {
  it('lists the appeals of the attempt', () => {
    const { service, get } = setup();

    service.list('att-1').subscribe();

    expect(get).toHaveBeenCalledWith(
      '/theoretical-challenge/attempts/att-1/appeals',
      expect.anything(),
    );
  });

  it('appeals a question with the trimmed reason', () => {
    const { service, post } = setup();

    service.appeal('att-1', 7, '  Mencioné los tres conceptos  ').subscribe();

    expect(post).toHaveBeenCalledWith(
      '/theoretical-challenge/attempts/att-1/questions/7/appeal',
      { reason: 'Mencioné los tres conceptos' },
      expect.anything(),
    );
  });
});
