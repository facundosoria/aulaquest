import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { OrganizationScopedStorageService } from '../../core/organization/organization-scoped-storage.service';
import { StudentTourState } from './student-tour.state';

describe('StudentTourState', () => {
  const navigateByUrl = vi.fn().mockResolvedValue(true);
  const setSessionItem = vi.fn();
  const getSessionItem = vi.fn((): string | null => null);
  const removeSessionItem = vi.fn();
  const resumeIfPending = vi.fn();
  let state: StudentTourState;

  beforeEach(() => {
    navigateByUrl.mockClear();
    setSessionItem.mockClear();
    getSessionItem.mockReset();
    getSessionItem.mockReturnValue(null);
    removeSessionItem.mockClear();
    resumeIfPending.mockClear();
    TestBed.configureTestingModule({
      providers: [
        { provide: Router, useValue: { navigateByUrl } },
        {
          provide: OrganizationScopedStorageService,
          useValue: { setSessionItem, getSessionItem, removeSessionItem },
        },
      ],
    });
    state = TestBed.inject(StudentTourState);
    // The real tour (and driver.js) stays out: the state would load it on demand.
    vi.spyOn(
      state as unknown as { withTour: (use: (tour: unknown) => void) => Promise<void> },
      'withTour',
    ).mockImplementation(use => {
      use({ resumeIfPending });
      return Promise.resolve();
    });
  });

  it('starts without the practice unit', () => {
    expect(state.practiceUnit()).toBe(false);
  });

  it('enters the theory node: leaves the flag for the practical one and opens the quiz', () => {
    state.enter('theory', 'c1');

    expect(setSessionItem).toHaveBeenCalledWith('student-tour', 'resume', 'practical:c1');
    expect(state.keepResume).toBe(true);
    expect(navigateByUrl).toHaveBeenCalledWith(
      '/challenges/theoretical/attempts/practica?courseId=c1&tour=1',
    );
  });

  it('enters the practical node: leaves the flag for the shop and opens the setup', () => {
    state.enter('practical', 'c1');

    expect(setSessionItem).toHaveBeenCalledWith('student-tour', 'resume', 'goShop:c1');
    expect(navigateByUrl).toHaveBeenCalledWith('/desktop-setup?courseId=c1');
  });

  it('encodes the course, so an odd id never changes the route', () => {
    state.enter('practical', 'a/b?c');

    expect(navigateByUrl).toHaveBeenCalledWith('/desktop-setup?courseId=a%2Fb%3Fc');
  });

  describe('resumeIn', () => {
    it('lets the tour go on in the course the flag names', () => {
      getSessionItem.mockReturnValue('practical:c1');

      state.resumeIn('c1');

      expect(resumeIfPending).toHaveBeenCalledTimes(1);
      expect(removeSessionItem).not.toHaveBeenCalled();
    });

    it('lets it go on from a flag that names no course', () => {
      getSessionItem.mockReturnValue('practical');

      state.resumeIn('c1');

      expect(resumeIfPending).toHaveBeenCalledTimes(1);
    });

    it('drops the flag of another course and takes the unit away, so the tour stays out', () => {
      getSessionItem.mockReturnValue('practical:c1');
      state.practiceUnit.set(true);

      state.resumeIn('c2');

      expect(resumeIfPending).not.toHaveBeenCalled();
      expect(removeSessionItem).toHaveBeenCalledWith('student-tour', 'resume');
      expect(state.practiceUnit()).toBe(false);
    });

    it('does not go on in a course it cannot name yet', () => {
      getSessionItem.mockReturnValue('practical:c1');

      state.resumeIn(undefined);

      expect(resumeIfPending).not.toHaveBeenCalled();
    });

    it('takes the unit away without a flag, unless the tour is running', () => {
      state.practiceUnit.set(true);
      state.resumeIn('c1');
      expect(state.practiceUnit()).toBe(false);

      state.practiceUnit.set(true);
      state.running.set(true);
      state.resumeIn('c1');
      expect(state.practiceUnit()).toBe(true);
    });

    it('keeps the unit while it goes on from a flag', () => {
      getSessionItem.mockReturnValue('practical:c1');
      state.practiceUnit.set(true);

      state.resumeIn('c1');

      expect(state.practiceUnit()).toBe(true);
    });
  });

  it('forgets the flag when the student turns the tour down', () => {
    state.clearResume();

    expect(removeSessionItem).toHaveBeenCalledWith('student-tour', 'resume');
  });
});
