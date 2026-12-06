import { TestBed } from '@angular/core/testing';
import { Params, Router, UrlTree, convertToParamMap, provideRouter } from '@angular/router';
import { it } from 'vitest';

import { attemptReturnLink } from './attempt-roadmap-link';

const ATTEMPT_URL = '/challenges/theoretical/attempts/attempt-1';
const ORGANIZATION_ATTEMPT_URL = `/o/acme${ATTEMPT_URL}`;
const WORLD = '/roadmap/play/course-1/unit-1?roadmap=map-2';
const COURSE = '/courses/course-1/general?sectionId=unit-1#section-unit-1';

describe('attemptReturnLink', () => {
  let router: Router;

  const linkFor = (query: Params, currentUrl = ATTEMPT_URL) =>
    attemptReturnLink(router, currentUrl, convertToParamMap(query));

  const serialized = (link: ReturnType<typeof linkFor>): string => {
    expect(link?.target).toBeInstanceOf(UrlTree);
    return router.serializeUrl(link?.target as UrlTree);
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    router = TestBed.inject(Router);
  });

  describe('when the course list opened the attempt', () => {
    it('goes back to that course page, keeping its unit and fragment', () => {
      const link = linkFor({ returnUrl: COURSE, courseId: 'course-1', sectionId: 'unit-1' });

      expect(link?.kind).toBe('course');
      expect(serialized(link)).toBe(COURSE);
    });

    it('prefers the origin over the unit the roadmap would use', () => {
      const link = linkFor({
        returnUrl: COURSE,
        courseId: 'course-1',
        sectionId: 'unit-1',
      });

      expect(serialized(link)).toBe(COURSE);
    });
  });

  describe('when the roadmap opened the attempt', () => {
    it('goes back to the unit', () => {
      const link = linkFor({ courseId: 'course-1', sectionId: 'unit-1' });

      expect(link?.kind).toBe('world');
      expect(link?.target).toEqual(['/roadmap/play', 'course-1', 'unit-1']);
    });

    it('prefers the world the entry point named over the unit alone', () => {
      const link = linkFor({
        courseId: 'course-1',
        sectionId: 'unit-1',
        returnUrl: '/roadmap/play/course-2/unit-9',
      });

      expect(link?.kind).toBe('world');
      expect(serialized(link)).toBe('/roadmap/play/course-2/unit-9');
    });
  });

  describe('when an attempts list opened from the world resumed it', () => {
    it('returns to that world keeping the selected roadmap', () => {
      expect(serialized(linkFor({ returnUrl: WORLD }))).toBe(WORLD);
    });

    it('prefers the world over the course alone', () => {
      expect(serialized(linkFor({ courseId: 'course-1', returnUrl: WORLD }))).toBe(WORLD);
    });

    it('returns to a world of the current organization', () => {
      const world = `/o/acme${WORLD}`;

      expect(serialized(linkFor({ returnUrl: world }, ORGANIZATION_ATTEMPT_URL))).toBe(world);
    });
  });

  describe('when only the course is known', () => {
    it('goes to the worlds of the course', () => {
      const link = linkFor({ courseId: 'course-1' });

      expect(link?.kind).toBe('world');
      expect(link?.target).toEqual(['/roadmap/play', 'course-1']);
    });

    it('falls back to the course when the returnUrl is rejected', () => {
      const link = linkFor({ courseId: 'course-1', returnUrl: 'https://evil.example/x' });

      expect(link?.target).toEqual(['/roadmap/play', 'course-1']);
    });

    it('ignores an empty unit', () => {
      expect(linkFor({ courseId: 'course-1', sectionId: '' })?.target).toEqual([
        '/roadmap/play',
        'course-1',
      ]);
    });
  });

  describe('when the origin is unknown', () => {
    it('offers no way back without query params', () => {
      expect(linkFor({})).toBeNull();
    });

    it('does not go back with a unit and no course', () => {
      expect(linkFor({ sectionId: 'unit-1' })).toBeNull();
    });

    it.each([
      ['an external host', 'https://evil.example/roadmap/play/course-1/unit-1'],
      ['a protocol-relative URL', '//evil.example/roadmap/play/course-1/unit-1'],
      ['a backslash path', '/\\evil.example/roadmap/play/course-1/unit-1'],
      ['a screen that is neither a world nor a course', '/challenges/theoretical/quizzes'],
      ['the worlds of a course without a unit', '/roadmap/play/course-1'],
    ])('rejects %s as returnUrl', (_name: string, returnUrl: string) => {
      expect(linkFor({ returnUrl })).toBeNull();
    });

    it('rejects a world of another organization', () => {
      expect(
        linkFor({ returnUrl: '/o/other/roadmap/play/course-1/unit-1' }, ORGANIZATION_ATTEMPT_URL),
      ).toBeNull();
    });

    it('rejects a course of another organization', () => {
      expect(
        linkFor({ returnUrl: '/o/other/courses/course-1/general' }, ORGANIZATION_ATTEMPT_URL),
      ).toBeNull();
    });
  });
});
