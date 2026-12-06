import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { ChatRecencyService } from './chat-recency.service';

describe('ChatRecencyService', () => {
  function service(): ChatRecencyService {
    return TestBed.inject(ChatRecencyService);
  }

  it('keeps the newest time of each room', () => {
    service().touch('room', '2026-11-06T10:00:00Z');
    service().touch('room', '2026-11-06T12:00:00Z');
    service().touch('room', '2026-11-06T11:00:00Z');

    expect(service().latest().get('room')).toBe('2026-11-06T12:00:00Z');
  });

  it('uses the current time when the event carries none, and ignores a missing room', () => {
    service().touch('room', null);
    service().touch(null, '2026-11-06T10:00:00Z');

    expect(service().latest().size).toBe(1);
    expect(Number.isNaN(Date.parse(service().latest().get('room') ?? ''))).toBe(false);
  });

  it('forgets everything when the session ends', () => {
    service().touch('room', '2026-11-06T10:00:00Z');

    service().reset();

    expect(service().latest().size).toBe(0);
  });
});
