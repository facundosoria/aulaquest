import { signal } from '@angular/core';
import { vi } from 'vitest';

import { CourseChallengeCalibration } from './course-challenges.models';

/**
 * A fake of the challenges of a course for the specs: the ids llm-service reports and the names
 * Roadmap gives them.
 *
 * @param challenges the challenges of the course, as `{ id, title }`
 * @returns the fake and the spies of the resources it opened
 */
export function fakeCourseChallenges(challenges: readonly { id: string; title?: string }[] = []): {
  challengesResource: ReturnType<typeof vi.fn>;
  titlesResource: ReturnType<typeof vi.fn>;
} {
  const items: CourseChallengeCalibration[] = challenges.map(item => ({
    challenge_id: item.id,
    governing: 'INHERITS',
    course_calibration_newer: false,
    copilot_session_active: false,
  }));
  const titles = new Map(challenges.flatMap(item => (item.title ? [[item.id, item.title]] : [])));
  const resource = <T>(value: T): unknown => ({
    value: signal<T | undefined>(value).asReadonly(),
    error: signal<unknown>(undefined).asReadonly(),
    isLoading: signal(false).asReadonly(),
    reload: vi.fn(),
  });
  return {
    challengesResource: vi.fn((courseId: () => string | undefined) => {
      courseId();
      return resource({ challenges: items });
    }),
    titlesResource: vi.fn((courseId: () => string | undefined) => {
      courseId();
      return resource(titles);
    }),
  };
}
