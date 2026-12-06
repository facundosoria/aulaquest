import { describe, expect, it } from 'vitest';

import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';
import type { PostStatus } from '../../data-access/community.models';

/**
 * The thread badge reads `community.thread.status.<status>`; the key is built at run time, so a
 * missing one shows the raw key. The record makes a new `PostStatus` fail to compile here.
 */
const STATUSES: Record<PostStatus, true> = {
  OPEN: true,
  ANSWERED: true,
  SOLVED: true,
  CLOSED: true,
  LOCKED: true,
  DUPLICATE: true,
  HIDDEN: true,
};

describe('thread status labels', () => {
  it.each([
    ['es', es.community.thread.status],
    ['en', en.community.thread.status],
  ])('has a %s label for every post status', (_, labels: Record<string, string>) => {
    for (const status of Object.keys(STATUSES)) {
      expect(labels[status], status).toBeTruthy();
    }
  });

  it('labels a hidden thread «OCULTO»', () => {
    expect(es.community.thread.status.HIDDEN).toBe('OCULTO');
  });
});
