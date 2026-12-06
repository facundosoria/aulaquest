import { describe, expect, it } from 'vitest';

import { withFragment } from './with-fragment';

describe('withFragment', () => {
  it('points the address at an element of the page', () => {
    expect(withFragment('/courses/c1/general', 'section-s1')).toBe(
      '/courses/c1/general#section-s1',
    );
  });

  it('keeps the query and replaces a fragment it already had', () => {
    expect(withFragment('/courses/c1/general?roadmap=r2#section-old', 'section-new')).toBe(
      '/courses/c1/general?roadmap=r2#section-new',
    );
  });
});
