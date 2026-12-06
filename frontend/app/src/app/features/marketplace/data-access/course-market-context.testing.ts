import { Provider, Signal, signal } from '@angular/core';

import { courseMarketContextDouble } from '../../../testing/course-market-context.testing';
import { CourseMarketContextService } from './course-market-context.service';

/** Editor tests keep the shared context double and add the calendar deadline. */
export function courseMarketContextDoubleWithEndDate(
  ...args: Parameters<typeof courseMarketContextDouble>
): Provider {
  const provider = courseMarketContextDouble(...args) as {
    provide: typeof CourseMarketContextService;
    useValue: Record<string, unknown>;
  };
  return {
    ...provider,
    useValue: { ...provider.useValue, courseEndDate: (): Signal<string> => signal('2099-11-30') },
  };
}
