import { convertToParamMap } from '@angular/router';
import { describe, expect, it } from 'vitest';

import {
  moderationQuery,
  readModerationQuery,
  readModerationReturn,
  threadFromModerationQuery,
} from './moderation-return';

describe('moderation return', () => {
  it('leaves the defaults out, so a plain screen keeps a clean address', () => {
    expect(moderationQuery({ tab: 'REPORTS', page: 0, status: 'PENDING' })).toEqual({});
  });

  it('writes the tab, status, page, search and filters it is not at the default of', () => {
    expect(
      moderationQuery({ tab: 'REPORTS', page: 2, status: 'RESOLVED', search: 'spam' }),
    ).toEqual({ status: 'RESOLVED', page: 2, search: 'spam' });
    expect(
      moderationQuery({ tab: 'AUDIT', page: 1, action: 'HIDE_CONTENT', moderator: 'u-1' }),
    ).toEqual({ tab: 'auditoria', page: 1, action: 'HIDE_CONTENT', moderator: 'u-1' });
  });

  it('reads back what it wrote', () => {
    const place = { tab: 'AUDIT', page: 3, search: 'ana', action: 'LOCK_POST' } as const;

    expect(readModerationQuery(convertToParamMap(moderationQuery(place)))).toEqual(place);
  });

  it('falls back to the defaults for a value edited by hand', () => {
    const query = convertToParamMap({ tab: 'nada', status: 'ROTO', page: '-4', search: '  ' });

    expect(readModerationQuery(query)).toEqual({ tab: 'REPORTS', page: 0 });
  });

  it('marks a thread as opened from moderation, and only then offers the way back', () => {
    const query = threadFromModerationQuery({ tab: 'REPORTS', page: 1 });

    expect(query).toEqual({ from: 'moderation', page: 1 });
    expect(readModerationReturn(convertToParamMap(query))).toEqual({ tab: 'REPORTS', page: 1 });
    expect(readModerationReturn(convertToParamMap({ page: 1 }))).toBeNull();
  });
});
