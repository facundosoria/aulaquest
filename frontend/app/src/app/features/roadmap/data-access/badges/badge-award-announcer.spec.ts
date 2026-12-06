import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { BadgeAwardAnnouncer } from './badge-award-announcer';

describe('BadgeAwardAnnouncer', () => {
  const announcer = (): BadgeAwardAnnouncer => TestBed.inject(BadgeAwardAnnouncer);

  it('announces the badges a course granted', () => {
    const service = announcer();
    service.announce('course-1', ['badge-1']);
    expect(service.latest()).toMatchObject({ courseId: 'course-1', badgeIds: ['badge-1'] });
  });

  it('ignores an empty or missing list', () => {
    const service = announcer();
    service.announce('course-1', []);
    service.announce('course-1', undefined);
    expect(service.latest()).toBeNull();
  });

  it('numbers each announcement, so a repeated one still reaches the listener', () => {
    const service = announcer();
    service.announce('course-1', ['badge-1']);
    const first = service.latest()?.sequence;
    service.announce('course-1', ['badge-1']);
    expect(service.latest()?.sequence).toBe((first ?? 0) + 1);
  });
});
