import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Subject, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { PermissionsService } from '../../../core/services/permissions.service';
import { CourseCohortDetail } from '../../courses/data-access/cohort-detail.models';
import { CoursesService } from '../../courses/data-access/courses.service';
import { CourseMarketContextService } from './course-market-context.service';

function cohort(overrides: Partial<CourseCohortDetail> = {}): CourseCohortDetail {
  return {
    id: 'c-1',
    courseBaseId: 'base-1',
    courseBaseName: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-03-01',
    endDate: '2026-07-31',
    ...overrides,
  };
}

/** Lets the cohort resources start their stream and publish what it emitted. */
async function settle(): Promise<void> {
  TestBed.tick();
  await new Promise(resolve => setTimeout(resolve));
  TestBed.tick();
}

describe('CourseMarketContextService', () => {
  let getCohortById: ReturnType<typeof vi.fn>;
  let can: ReturnType<typeof vi.fn>;
  let service: CourseMarketContextService;

  beforeEach(() => {
    getCohortById = vi.fn();
    can = vi.fn().mockReturnValue(false);
    TestBed.configureTestingModule({
      providers: [
        { provide: CoursesService, useValue: { getCohortById } },
        { provide: PermissionsService, useValue: { can } },
      ],
    });
    service = TestBed.inject(CourseMarketContextService);
  });

  it('maps the storefront and catalog capabilities from the permission policy', () => {
    can.mockImplementation((capability: string) => capability === 'manageCourseCatalog');

    expect(service.canManageCatalog()).toBe(true);
    expect(service.canSeeOwnInventory()).toBe(false);
    expect(can).toHaveBeenCalledWith('manageCourseCatalog');
  });

  it('is null without a course and asks for nothing', async () => {
    const name = service.courseName(() => undefined);

    await settle();

    expect(name()).toBeNull();
    expect(getCohortById).not.toHaveBeenCalled();
  });

  it('is null while loading and then the configured display name', async () => {
    const response = new Subject<CourseCohortDetail>();
    getCohortById.mockReturnValue(response);
    const name = service.courseName(() => 'c-1');

    expect(name()).toBeNull();
    await settle();
    response.next(cohort({ settings: { displayName: 'Comisión 3K1' } }));
    await settle();

    expect(name()).toBe('Comisión 3K1');
    expect(getCohortById).toHaveBeenCalledWith('c-1', { quiet: true });
  });

  it('exposes the calendar endDate from the same cached cohort', async () => {
    getCohortById.mockReturnValue(of(cohort()));
    const endDate = service.courseEndDate(() => 'c-1');
    const name = service.courseName(() => 'c-1');

    endDate();
    name();
    await settle();

    expect(endDate()).toBe('2026-07-31');
    expect(name()).toBe('Programación IV');
    expect(getCohortById).toHaveBeenCalledTimes(1);
  });

  it('fetches each course once and serves the next headers from the cache', async () => {
    getCohortById.mockReturnValue(of(cohort()));
    const first = service.courseName(() => 'c-1');
    first();
    await settle();

    const second = service.courseName(() => 'c-1');

    expect(first()).toBe('Programación IV');
    expect(second()).toBe('Programación IV');
    await settle();
    expect(getCohortById).toHaveBeenCalledTimes(1);
  });

  it('follows the course id when it changes', async () => {
    getCohortById.mockImplementation((id: string) =>
      of(cohort({ id, courseBaseName: id === 'c-1' ? 'Programación IV' : 'Programación III' })),
    );
    const courseId = signal('c-1');
    const name = service.courseName(courseId);

    name();
    await settle();
    expect(name()).toBe('Programación IV');

    courseId.set('c-2');
    expect(name()).toBeNull();
    await settle();

    expect(name()).toBe('Programación III');
  });

  it('is read-only only for a read-only professor, from the same lookup', async () => {
    getCohortById.mockReturnValue(of(cohort({ professorRole: 'PROFESSOR_READ_ONLY' })));
    const readOnly = service.professorReadOnly(() => 'c-1');
    const closed = service.courseClosed(() => 'c-1');

    readOnly();
    closed();
    await settle();

    expect(readOnly()).toBe(true);
    expect(closed()).toBe(false);
    expect(getCohortById).toHaveBeenCalledTimes(1);
  });

  it('is not read-only for a titular professor or while the role is unknown', async () => {
    getCohortById.mockReturnValue(of(cohort({ professorRole: 'PROFESSOR' })));
    const readOnly = service.professorReadOnly(() => 'c-1');

    expect(readOnly()).toBe(false);
    await settle();

    expect(readOnly()).toBe(false);
    expect(service.professorReadOnly(() => undefined)()).toBe(false);
  });

  describe('canMutate', () => {
    it('is false until the cohort lookup answers, then true for a titular professor', async () => {
      const response = new Subject<CourseCohortDetail>();
      getCohortById.mockReturnValue(response);
      const canMutate = service.canMutate(() => 'c-1');

      expect(canMutate()).toBe(false);
      await settle();
      response.next(cohort({ professorRole: 'PROFESSOR' }));
      await settle();

      expect(canMutate()).toBe(true);
    });

    it('stays false for a read-only professor and for an archived cohort', async () => {
      getCohortById.mockImplementation((id: string) =>
        of(
          id === 'c-1'
            ? cohort({ professorRole: 'PROFESSOR_READ_ONLY' })
            : cohort({ id, status: 'ARCHIVED' }),
        ),
      );
      const readOnly = service.canMutate(() => 'c-1');
      const archived = service.canMutate(() => 'c-2');

      readOnly();
      archived();
      await settle();

      expect(readOnly()).toBe(false);
      expect(archived()).toBe(false);
    });

    it('stays false when the lookup fails or there is no course', async () => {
      getCohortById.mockReturnValue(throwError(() => new Error('boom')));
      const failing = service.canMutate(() => 'c-1');

      failing();
      await settle();

      expect(failing()).toBe(false);
      expect(service.canMutate(() => undefined)()).toBe(false);
    });
  });

  it('is closed only for an archived course, from the same single lookup as the name', async () => {
    getCohortById.mockReturnValue(of(cohort({ status: 'ARCHIVED' })));
    const closed = service.courseClosed(() => 'c-1');
    const name = service.courseName(() => 'c-1');

    closed();
    name();
    await settle();

    expect(closed()).toBe(true);
    expect(name()).toBe('Programación IV');
    expect(getCohortById).toHaveBeenCalledTimes(1);
  });

  it('is open for a draft course, and while the course is unknown', async () => {
    const response = new Subject<CourseCohortDetail>();
    getCohortById.mockReturnValue(response);
    const closed = service.courseClosed(() => 'c-1');

    expect(closed()).toBe(false);
    await settle();
    response.next(cohort({ status: 'DRAFT' }));
    await settle();

    expect(closed()).toBe(false);
    expect(service.courseClosed(() => undefined)()).toBe(false);
  });

  it('retries a course whose lookup failed the next time it is shown', async () => {
    getCohortById.mockReturnValueOnce(throwError(() => new Error('down')));
    getCohortById.mockReturnValueOnce(of(cohort()));
    const first = service.courseName(() => 'c-1');

    first();
    await settle();
    expect(first()).toBeNull();

    const shownAgain = service.courseName(() => 'c-1');
    expect(shownAgain()).toBeNull();
    await settle();

    expect(shownAgain()).toBe('Programación IV');
    expect(getCohortById).toHaveBeenCalledTimes(2);
  });

  describe('failed lookups', () => {
    it('reports a failed lookup, and not a pending or answered one', async () => {
      const response = new Subject<CourseCohortDetail>();
      getCohortById.mockReturnValue(response);
      const failed = service.courseFailed(() => 'c-1');

      expect(failed()).toBe(false);
      await settle();
      response.error(new Error('down'));
      await settle();

      expect(failed()).toBe(true);
      expect(service.canMutate(() => 'c-1')()).toBe(false);
      expect(service.courseFailed(() => undefined)()).toBe(false);
    });

    it('asks again on retry and clears the failure once the lookup answers', async () => {
      const first = new Subject<CourseCohortDetail>();
      getCohortById.mockReturnValueOnce(first);
      getCohortById.mockReturnValueOnce(of(cohort({ professorRole: 'PROFESSOR' })));
      const failed = service.courseFailed(() => 'c-1');
      const canMutate = service.canMutate(() => 'c-1');

      expect(canMutate()).toBe(false);
      expect(failed()).toBe(false);
      await settle();
      first.error(new Error('down'));
      await settle();
      expect(failed()).toBe(true);

      service.retryCourse('c-1');
      await settle();

      expect(canMutate()).toBe(true);
      expect(getCohortById).toHaveBeenCalledTimes(2);
      expect(failed()).toBe(false);
    });
  });
});
