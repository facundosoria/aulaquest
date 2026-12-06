import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { BadgeSpotlight } from './badge-spotlight';

describe('BadgeSpotlight', () => {
  const spotlight = (): BadgeSpotlight => TestBed.inject(BadgeSpotlight);

  it('asks to point out the badges just earned', () => {
    const service = spotlight();
    service.show('course-1', ['b-1', 'b-2']);
    expect(service.request()).toEqual({ courseId: 'course-1', badgeIds: ['b-1', 'b-2'] });
  });

  it('ignores an empty list', () => {
    const service = spotlight();
    service.show('course-1', []);
    expect(service.request()).toBeNull();
  });

  it('is taken once', () => {
    const service = spotlight();
    service.show('course-1', ['b-1']);
    service.clear();
    expect(service.request()).toBeNull();
  });
});
