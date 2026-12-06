import { InjectionToken } from '@angular/core';

/** Explicit demo fixture values, never the source of the production course policy. */
export const DEMO_LIFE_POLICY = { initialLives: 3, maxLives: 3 } as const;

export interface MockLifePolicy {
  readonly initialLives: number;
  readonly maxLives: number;
}

export type MockCourseLifePolicy = (courseId: string) => MockLifePolicy;

/** Test/demo callers can provide a different effective policy for each course. */
export const MOCK_COURSE_LIFE_POLICY = new InjectionToken<MockCourseLifePolicy>(
  'Roadmap mock course life policy',
  {
    providedIn: 'root',
    factory: (): MockCourseLifePolicy => (): MockLifePolicy => DEMO_LIFE_POLICY,
  },
);
