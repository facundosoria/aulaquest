import { describe, expect, it } from 'vitest';

import { agentChatVisibleAt } from './agent-chat.models';

describe('agentChatVisibleAt', () => {
  it.each([
    '/courses/c1/general',
    '/courses/c1/general/pages/p1',
    '/courses/c1/files/f1',
    '/courses/c1/repositories/r1',
    '/courses/c1/repositories/r1/file',
    '/courses/c1/sections/s1',
    '/courses/c1/general?tab=units',
    '/courses/c1/files/f1#page=2',
    '/courses/c1/general/',
    '/o/tup/courses/c1/general',
    '/o/tup/courses/c1/files/f1?tab=x',
  ])('shows on the material page %s', url => {
    expect(agentChatVisibleAt(url)).toBe(true);
  });

  it.each([
    '/courses/c1/challenges/ch1/intro',
    '/courses/c1/progress',
    '/courses/c1/progress/students/u1',
    '/courses/c1/ranking',
    '/courses/c1/market',
    '/courses/c1/inventory',
    '/courses/c1/community/threads/t1',
    '/courses/c1/my-ai-credits',
    '/courses/c1/grades',
    '/courses/c1/attendance',
    '/courses/c1',
    '/courses',
    '/dashboard/general',
    '/courses/c1/general/pages/p1/edit',
    '/o/tup/courses/c1/progress',
  ])('hides on %s', url => {
    expect(agentChatVisibleAt(url)).toBe(false);
  });
});
