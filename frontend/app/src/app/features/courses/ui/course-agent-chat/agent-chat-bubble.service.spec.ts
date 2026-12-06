import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { AgentChatBubbleService } from './agent-chat-bubble.service';

describe('AgentChatBubbleService', () => {
  beforeEach(() => sessionStorage.clear());
  afterEach(() => sessionStorage.clear());

  it('starts visible', () => {
    expect(TestBed.inject(AgentChatBubbleService).hidden()).toBe(false);
  });

  it('hides the bubble for the session and brings it back', () => {
    const service = TestBed.inject(AgentChatBubbleService);

    service.hide();
    expect(service.hidden()).toBe(true);
    expect(sessionStorage.getItem('agent-chat-bubble-hidden')).toBe('1');

    service.show();
    expect(service.hidden()).toBe(false);
    expect(sessionStorage.getItem('agent-chat-bubble-hidden')).toBeNull();
  });

  it('starts hidden when the student hid it earlier in the session', () => {
    sessionStorage.setItem('agent-chat-bubble-hidden', '1');

    expect(TestBed.inject(AgentChatBubbleService).hidden()).toBe(true);
  });
});
