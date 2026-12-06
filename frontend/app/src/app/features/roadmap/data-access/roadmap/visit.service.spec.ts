import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { VisitService } from './visit.service';

describe('VisitService', () => {
  let visits: VisitService;

  beforeEach(() => {
    localStorage.clear();
    visits = TestBed.inject(VisitService);
  });
  afterEach(() => localStorage.clear());

  it('openChallenge() records and checks opened challenge nodes', () => {
    expect(visits.isChallengeOpened('course-1', 'tower-1')).toBe(false);

    expect(visits.openChallenge('course-1', 'tower-1')).toEqual(['tower-1']);
    expect(visits.isChallengeOpened('course-1', 'tower-1')).toBe(true);
    expect(visits.isChallengeOpened('course-1', 'tower-2')).toBe(false);
  });

  it('drops the chests and towers older versions kept as read or passed on the next write', () => {
    localStorage.setItem(
      'educa.visited.course-1',
      JSON.stringify({ v: ['chest-1'], p: ['tower-1'], o: ['tower-2'] }),
    );

    expect(visits.isChallengeOpened('course-1', 'tower-2')).toBe(true);
    visits.openChallenge('course-1', 'tower-3');

    const saved = JSON.parse(localStorage.getItem('educa.visited.course-1') ?? '{}') as object;
    expect(saved).toEqual({ o: ['tower-2', 'tower-3'] });
  });

  it('reads the oldest format (a bare list of chests) as nothing opened', () => {
    localStorage.setItem('educa.visited.course-1', JSON.stringify(['chest-1']));

    expect(visits.isChallengeOpened('course-1', 'chest-1')).toBe(false);
  });
});
