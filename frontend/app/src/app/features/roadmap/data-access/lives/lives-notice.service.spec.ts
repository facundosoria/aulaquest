import { describe, expect, it } from 'vitest';

import { LivesNoticeService } from './lives-notice.service';

describe('LivesNoticeService', () => {
  it('does not greet a page that simply opens with no lives', () => {
    const notice = new LivesNoticeService().observe('c-1', 0);

    expect(notice).toBeNull();
  });

  it('says it once when the attempt spends the last life', () => {
    const service = new LivesNoticeService();
    service.markAttemptOpened('c-1', 's-1', 1);

    expect(service.observe('c-1', 0)).toEqual({ sectionId: 's-1' });
    // The attempt was explained: a second read of the same zero does not nag again.
    expect(service.observe('c-1', 0)).toBeNull();
  });

  it('ignores another course, and a student who still has a life', () => {
    const service = new LivesNoticeService();
    service.markAttemptOpened('c-1', 's-1', 2);

    expect(service.observe('c-2', 0)).toBeNull();
    expect(service.observe('c-1', 1)).toBeNull();
  });

  it('falls back to the lives the screen saw when it could not read them on opening', () => {
    const service = new LivesNoticeService();
    expect(service.observe('c-1', 2)).toBeNull();

    service.markAttemptOpened('c-1', 's-1', null);

    expect(service.observe('c-1', 0)).toEqual({ sectionId: 's-1' });
  });

  it('does not claim a depletion when the student already had none', () => {
    const service = new LivesNoticeService();
    expect(service.observe('c-1', 0)).toBeNull();

    service.markAttemptOpened('c-1', 's-1', null);

    expect(service.observe('c-1', 0)).toBeNull();
  });
});
