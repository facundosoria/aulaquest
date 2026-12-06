import { beforeEach, describe, expect, it } from 'vitest';

import { ChatPanelStateService } from './chat-panel-state.service';

describe('ChatPanelStateService', () => {
  let service: ChatPanelStateService;

  beforeEach(() => {
    service = new ChatPanelStateService();
  });

  it('starts closed with the default state', () => {
    expect(service.isOpen()).toBe(false);
    expect(service.courseId()).toBeNull();
    expect(service.tab()).toBe('individual');
    expect(service.target()).toBeNull();
    expect(service.view()).toBe('list');
  });

  it('opens, closes and toggles the panel', () => {
    service.open();
    expect(service.isOpen()).toBe(true);

    service.close();
    expect(service.isOpen()).toBe(false);

    service.toggle();
    expect(service.isOpen()).toBe(true);

    service.toggle();
    expect(service.isOpen()).toBe(false);
  });

  it('keeps course, tab and target when the panel closes', () => {
    service.open();
    service.selectCourse('course-1');
    service.selectTab('group');
    service.openTarget({ kind: 'direct', conversationId: 'conversation-1' });

    service.close();

    expect(service.isOpen()).toBe(false);
    expect(service.courseId()).toBe('course-1');
    expect(service.tab()).toBe('group');
    expect(service.target()).toEqual({ kind: 'direct', conversationId: 'conversation-1' });
  });

  it('sets a new course and clears the target', () => {
    service.selectCourse('course-1');
    service.openTarget({ kind: 'course', courseId: 'course-1' });

    service.selectCourse('course-2');

    expect(service.courseId()).toBe('course-2');
    expect(service.target()).toBeNull();
  });

  it('keeps the target when the same course is selected again', () => {
    service.selectCourse('course-1');
    service.openTarget({ kind: 'course', courseId: 'course-1' });

    service.selectCourse('course-1');

    expect(service.courseId()).toBe('course-1');
    expect(service.target()).toEqual({ kind: 'course', courseId: 'course-1' });
  });

  it('changes only the tab when a tab is selected', () => {
    service.selectCourse('course-1');
    service.openTarget({ kind: 'direct', conversationId: 'conversation-1' });

    service.selectTab('group');

    expect(service.tab()).toBe('group');
    expect(service.courseId()).toBe('course-1');
    expect(service.target()).toEqual({ kind: 'direct', conversationId: 'conversation-1' });
  });

  it('opens a direct target and switches the view to conversation', () => {
    service.openTarget({ kind: 'direct', conversationId: 'conversation-1' });

    expect(service.target()).toEqual({ kind: 'direct', conversationId: 'conversation-1' });
    expect(service.view()).toBe('conversation');
  });

  it('opens a course target and switches the view to conversation', () => {
    service.openTarget({ kind: 'course', courseId: 'course-1' });

    expect(service.target()).toEqual({ kind: 'course', courseId: 'course-1' });
    expect(service.view()).toBe('conversation');
  });

  it('clears the target and returns to the list when going back', () => {
    service.openTarget({ kind: 'direct', conversationId: 'conversation-1' });

    service.back();

    expect(service.target()).toBeNull();
    expect(service.view()).toBe('list');
  });

  it('restores every default on reset', () => {
    service.open();
    service.selectCourse('course-1');
    service.selectTab('group');
    service.openTarget({ kind: 'course', courseId: 'course-1' });

    service.reset();

    expect(service.isOpen()).toBe(false);
    expect(service.courseId()).toBeNull();
    expect(service.tab()).toBe('individual');
    expect(service.target()).toBeNull();
    expect(service.view()).toBe('list');
  });

  it('starts with an empty search query', () => {
    expect(service.query()).toBe('');
  });

  it('keeps the raw search text, spaces included', () => {
    service.setQuery('  matias ');

    expect(service.query()).toBe('  matias ');
  });

  describe('opening from a notification url', () => {
    const ID = '3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30';

    beforeEach(() => service.setAvailable(true));

    it('opens the panel on a pending target for a chat url and reports it handled', () => {
      const handled = service.openFromUrl(`/chat/direct/${ID}`);

      expect(handled).toBe(true);
      expect(service.isOpen()).toBe(true);
      expect(service.pendingTarget()).toEqual({ kind: 'direct', conversationId: ID });
    });

    it('closes the conversation open before, so a target that cannot be found shows the list', () => {
      service.openTarget({ kind: 'direct', conversationId: 'previous-room' });

      service.openFromUrl(`/chat/direct/${ID}`);

      expect(service.target()).toBeNull();
      expect(service.pendingTarget()).toEqual({ kind: 'direct', conversationId: ID });
    });

    it('leaves the open conversation alone for a url it does not handle', () => {
      service.openTarget({ kind: 'direct', conversationId: 'previous-room' });

      expect(service.openFromUrl('/courses')).toBe(false);
      expect(service.target()).toEqual({ kind: 'direct', conversationId: 'previous-room' });
    });

    it('opens the panel on the list for the pending group invitations', () => {
      service.openTarget({ kind: 'direct', conversationId: ID });
      service.setQuery('ana');

      expect(service.openFromUrl('/chat/invitations')).toBe(true);

      expect(service.isOpen()).toBe(true);
      expect(service.view()).toBe('list');
      expect(service.query()).toBe('');
      expect(service.pendingTarget()).toBeNull();
    });

    it('does nothing and reports it unhandled for any other url', () => {
      expect(service.openFromUrl('/courses')).toBe(false);
      expect(service.openFromUrl(null)).toBe(false);
      expect(service.isOpen()).toBe(false);
      expect(service.pendingTarget()).toBeNull();
    });

    it('leaves a chat url unhandled while the signed-in role has no panel', () => {
      service.setAvailable(false);

      expect(service.openFromUrl(`/chat/direct/${ID}`)).toBe(false);
      expect(service.isOpen()).toBe(false);
      expect(service.pendingTarget()).toBeNull();
    });

    it('clears the pending target once it is consumed and on reset', () => {
      service.openFromUrl(`/chat/courses/${ID}`);
      service.clearPending();
      expect(service.pendingTarget()).toBeNull();

      service.openFromUrl(`/chat/courses/${ID}`);
      service.reset();
      expect(service.pendingTarget()).toBeNull();
    });
  });

  it('clears the search query on reset', () => {
    service.open();
    service.setQuery('ana');

    service.reset();

    expect(service.query()).toBe('');
  });
});
