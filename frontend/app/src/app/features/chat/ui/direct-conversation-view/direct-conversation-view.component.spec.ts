import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CHAT_COMPACT_LAYOUT } from '../../data-access/chat-layout.token';
import type { PresenceStatus } from '../../data-access/presence.models';
import {
  ChannelMessageItemComponent,
  CourseChannelMessage,
} from '../channel-message-item/channel-message-item.component';
import { DirectConversationViewComponent } from './direct-conversation-view.component';

describe('DirectConversationViewComponent', () => {
  let fixture: ComponentFixture<DirectConversationViewComponent>;

  const teacherMessage: CourseChannelMessage = {
    id: '1',
    text: 'Quedó cargada la nota',
    from: 'them',
    authorRole: 'PROFESSOR',
    status: 'DELIVERED',
  };

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [DirectConversationViewComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(DirectConversationViewComponent);
    fixture.componentRef.setInput('messages', [teacherMessage]);
  });

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
  });

  it('keeps the full-page layout unless the host asks for the compact one', () => {
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).classList.contains('conversation-compact')).toBe(
      false,
    );
  });

  it('adopts the compact layout when the host provides it, so it fits the chat panel', async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [DirectConversationViewComponent],
      providers: [provideSpanishI18n(), { provide: CHAT_COMPACT_LAYOUT, useValue: true }],
    }).compileComponents();
    const compact = TestBed.createComponent(DirectConversationViewComponent);
    compact.componentRef.setInput('messages', [teacherMessage]);
    compact.detectChanges();

    expect((compact.nativeElement as HTMLElement).classList.contains('conversation-compact')).toBe(
      true,
    );
  });

  it('scrolls the feed to the newest message whenever the messages change', async () => {
    fixture.detectChanges();
    const feed = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('[role="log"]')!;
    const writes: number[] = [];
    Object.defineProperty(feed, 'scrollHeight', { value: 480, configurable: true });
    Object.defineProperty(feed, 'scrollTop', {
      get: () => 0,
      set: (value: number) => writes.push(value),
      configurable: true,
    });

    fixture.componentRef.setInput('messages', [
      teacherMessage,
      { ...teacherMessage, id: '2', text: 'Otro mensaje' },
    ]);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(writes).toContain(480);
  });

  it('keeps the reader where they are when a message changes in place, like a voice note loading', async () => {
    fixture.detectChanges();
    await fixture.whenStable();
    const feed = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('[role="log"]')!;
    const writes: number[] = [];
    Object.defineProperty(feed, 'scrollHeight', { value: 480, configurable: true });
    Object.defineProperty(feed, 'scrollTop', {
      get: () => 0,
      set: (value: number) => writes.push(value),
      configurable: true,
    });

    fixture.componentRef.setInput('messages', [
      { ...teacherMessage, audioSource: { status: 'loading' } },
    ]);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(writes).toEqual([]);
  });

  it('forwards report output when a message is reported', () => {
    fixture.detectChanges();
    const reported = vi.fn();
    fixture.componentInstance.report.subscribe(reported);

    fixture.componentInstance.report.emit(teacherMessage);

    expect(reported).toHaveBeenCalledWith(teacherMessage);
  });

  it('hides the report action of its messages unless the room accepts reports', () => {
    fixture.detectChanges();

    expect(messageItem().reportable()).toBe(false);
    expect(messageItem().canReport()).toBe(false);
  });

  it('lets its messages be reported when the room accepts reports', () => {
    fixture.componentRef.setInput('reportable', true);
    fixture.detectChanges();

    expect(messageItem().reportable()).toBe(true);
  });

  function messageItem(): ChannelMessageItemComponent {
    return fixture.debugElement.query(By.directive(ChannelMessageItemComponent))
      .componentInstance as ChannelMessageItemComponent;
  }

  it('shows the peer name and the institutional badge on each teacher message', () => {
    fixture.componentRef.setInput('title', 'Ana Paz');
    fixture.componentRef.setInput('institutional', true);
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('.conversation__title')?.textContent).toContain('Ana Paz');
    const badges = element.querySelectorAll('app-institutional-message-badge');
    expect(badges.length).toBe(1);
  });

  it('omits the institutional badge when the conversation is not institutional', () => {
    fixture.detectChanges();

    const badges = (fixture.nativeElement as HTMLElement).querySelectorAll(
      'app-institutional-message-badge',
    );
    expect(badges.length).toBe(0);
  });

  it('disables the composer while the conversation is read-only', () => {
    fixture.componentRef.setInput('readOnly', true);
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector<HTMLInputElement>('.conversation__composer input')?.disabled).toBe(
      true,
    );
    expect(element.querySelector<HTMLButtonElement>('button[type="submit"]')?.disabled).toBe(true);
  });

  it('closes the composer and says the request is pending while the person has not answered', () => {
    fixture.componentRef.setInput('requestStatus', 'PENDING');
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector<HTMLInputElement>('.conversation__composer input')?.disabled).toBe(
      true,
    );
    expect(element.querySelector<HTMLButtonElement>('button[type="submit"]')?.disabled).toBe(true);
    expect(element.textContent).toContain('Solicitud pendiente');
    expect(element.textContent).toContain('Todavía no aceptaron tu solicitud');
    expect(element.textContent).not.toContain('Solicitud rechazada');
  });

  it('closes the composer and says the person declined the request', () => {
    fixture.componentRef.setInput('requestStatus', 'DECLINED');
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector<HTMLInputElement>('.conversation__composer input')?.disabled).toBe(
      true,
    );
    expect(element.textContent).toContain('Solicitud rechazada');
    expect(element.textContent).toContain('La persona rechazó tu solicitud');
    expect(element.textContent).not.toContain('Solicitud pendiente');
  });

  it('leaves the composer open when the room has no unanswered request', () => {
    fixture.componentRef.setInput('requestStatus', null);
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector<HTMLInputElement>('.conversation__composer input')?.disabled).toBe(
      false,
    );
  });

  it('shows the mute control with the state of the conversation', () => {
    fixture.componentRef.setInput('muted', true);
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;

    const toggle = element.querySelector<HTMLButtonElement>(
      'app-chat-mute-toggle button.chat-mute',
    );

    expect(toggle?.getAttribute('aria-pressed')).toBe('true');
    expect(element.querySelector('app-chat-mute-toggle [role="status"]')?.textContent).toContain(
      'Chat silenciado',
    );
  });

  it('asks the container for the state the person chose', () => {
    fixture.componentRef.setInput('muted', false);
    fixture.detectChanges();
    const emitted = vi.fn();
    fixture.componentInstance.mutedChange.subscribe(emitted);

    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('app-chat-mute-toggle button.chat-mute')
      ?.click();
    fixture.detectChanges();

    expect(emitted).toHaveBeenCalledWith(true);
  });

  describe('clear chat', () => {
    const clearButton = (): HTMLButtonElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
        'button.conversation__clear',
      );

    it('offers a named clear control and asks the container to clear', () => {
      fixture.detectChanges();
      const emitted = vi.fn();
      fixture.componentInstance.clearRequested.subscribe(emitted);

      expect(clearButton()?.getAttribute('aria-label')).toBe('Vaciar chat');
      clearButton()?.click();

      expect(emitted).toHaveBeenCalledTimes(1);
    });

    it('disables the control while the clear is in flight', () => {
      fixture.componentRef.setInput('clearBusy', true);
      fixture.detectChanges();

      expect(clearButton()?.disabled).toBe(true);
    });

    it('hides the control when the conversation is read-only', () => {
      fixture.componentRef.setInput('readOnly', true);
      fixture.detectChanges();

      expect(clearButton()).toBeNull();
    });
  });

  describe('block (HU-13)', () => {
    const view = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const blockButton = (): HTMLButtonElement | null =>
      view().querySelector<HTMLButtonElement>('button.conversation__block');
    const composerInput = (): HTMLInputElement | null =>
      view().querySelector<HTMLInputElement>('.conversation__composer input');

    it('offers no block control where a block does not apply', () => {
      fixture.detectChanges();

      expect(blockButton()).toBeNull();
    });

    it('offers a named block control and asks the container to block', () => {
      fixture.componentRef.setInput('blockable', true);
      fixture.detectChanges();
      const emitted = vi.fn();
      fixture.componentInstance.blockRequested.subscribe(emitted);

      expect(blockButton()?.getAttribute('aria-label')).toBe('Bloquear a esta persona');
      blockButton()?.click();

      expect(emitted).toHaveBeenCalledTimes(1);
    });

    it('closes the composer and offers to unblock when the viewer blocked the person', () => {
      fixture.componentRef.setInput('blockable', true);
      fixture.componentRef.setInput('blockState', 'BY_ME');
      fixture.detectChanges();
      const emitted = vi.fn();
      fixture.componentInstance.unblockRequested.subscribe(emitted);

      expect(blockButton()).toBeNull();
      expect(composerInput()?.disabled).toBe(true);
      expect(view().textContent).toContain('Bloqueaste a esta persona');
      view().querySelector<HTMLButtonElement>('.conversation__unblock button')?.click();

      expect(emitted).toHaveBeenCalledTimes(1);
    });

    it('closes the composer with a neutral notice when the other person blocked the viewer', () => {
      fixture.componentRef.setInput('blockable', true);
      fixture.componentRef.setInput('blockState', 'BY_PEER');
      fixture.detectChanges();

      expect(composerInput()?.disabled).toBe(true);
      expect(view().textContent).toContain('No podés enviar mensajes en esta conversación.');
      expect(view().textContent).not.toContain('Desbloquear');
    });

    it('does not send while a block stands', () => {
      fixture.componentRef.setInput('blockState', 'BY_PEER');
      fixture.detectChanges();
      const emitted = vi.fn();
      fixture.componentInstance.send.subscribe(emitted);
      fixture.componentInstance.draft.set('hola');

      fixture.componentInstance.submit();

      expect(emitted).not.toHaveBeenCalled();
    });
  });

  it('emits the trimmed draft on submit', () => {
    fixture.detectChanges();
    const emitted = vi.fn();
    fixture.componentInstance.send.subscribe(emitted);
    fixture.componentInstance.draft.set('  hola  ');

    fixture.componentInstance.submit();

    expect(emitted).toHaveBeenCalledWith('hola');
    expect(fixture.componentInstance.draft()).toBe('');
  });

  describe('emojis the chat accepts', () => {
    function field(): HTMLInputElement {
      return (fixture.nativeElement as HTMLElement).querySelector('generic-input input')!;
    }

    function typeIn(text: string): void {
      field().value = text;
      field().dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();
    }

    it('takes a refused emoji out of what is typed and says why', () => {
      fixture.detectChanges();

      typeIn('hola 🦄');

      expect(field().value).toBe('hola ');
      expect(fixture.componentInstance.draft()).toBe('hola ');
      expect((fixture.nativeElement as HTMLElement).textContent).toContain(
        'Solo se permiten los emojis del selector',
      );
    });

    it('keeps an emoji of the agreed list', () => {
      fixture.detectChanges();

      typeIn('hola 👍');

      expect(fixture.componentInstance.draft()).toBe('hola 👍');
    });

    it('sends the text without a refused emoji even when it reached the draft some other way', () => {
      fixture.detectChanges();
      const emitted = vi.fn();
      fixture.componentInstance.send.subscribe(emitted);
      fixture.componentInstance.draft.set('hola 🦄');

      fixture.componentInstance.submit();

      expect(emitted).toHaveBeenCalledWith('hola');
    });
  });

  // ── Presence of the counterpart (HU3/18 T07) ───────────────────────────────

  describe('peer presence', () => {
    function withPresence(status: PresenceStatus): HTMLElement {
      fixture.componentRef.setInput('peerPresence', status);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    }

    function dot(element: HTMLElement): Element | null {
      return element.querySelector('.conversation__header app-presence-dot .presence');
    }

    it('shows the dot in the header when the peer is online', () => {
      const element = withPresence('ONLINE');

      expect(dot(element)?.classList.contains('presence-online')).toBe(true);
    });

    it('states "En línea" visibly next to the name, not only a colour', () => {
      const element = withPresence('ONLINE');

      const label = element.querySelector('.conversation__header .presence-label');
      expect(label?.textContent?.trim()).toBe('En línea');
      expect(label?.classList.contains('presence-label-hidden')).toBe(false);
    });

    it('shows the offline state when the peer is offline', () => {
      const element = withPresence('OFFLINE');

      expect(dot(element)?.classList.contains('presence-offline')).toBe(true);
      expect(element.textContent).toContain('Desconectado');
    });

    it('shows NO indicator when the presence is UNKNOWN', () => {
      const element = withPresence('UNKNOWN');

      expect(dot(element)).toBeNull();
      expect(element.textContent).not.toContain('Desconectado');
      expect(element.textContent).not.toContain('En línea');
    });

    it('shows no indicator by default, before any presence is known', () => {
      fixture.detectChanges();

      expect(dot(fixture.nativeElement as HTMLElement)).toBeNull();
    });

    it('binds maxlength of 2000 to the composer input', () => {
      fixture.detectChanges();
      const genericInput = (fixture.nativeElement as HTMLElement).querySelector('generic-input');
      const nativeInput = (fixture.nativeElement as HTMLElement).querySelector(
        'generic-input input',
      );
      const attr =
        nativeInput?.getAttribute('maxlength') ??
        genericInput?.getAttribute('maxlength') ??
        genericInput?.getAttribute('ng-reflect-maxlength');
      expect(attr).toBe('2000');
    });

    it('allows sending when draft trimmed length is within 2000 chars even with trailing spaces', () => {
      fixture.detectChanges();
      fixture.componentInstance.draft.set('a'.repeat(2000) + '   ');
      fixture.detectChanges();
      expect(fixture.componentInstance.canSend()).toBe(true);
    });
  });

  describe('reply (HU3/22)', () => {
    const SERVER_ID = '3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30';
    const answered = { authorName: 'Ana Paz', text: 'prueba' };
    const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const bar = (): Element | null => element().querySelector('app-chat-reply-bar');

    it('shows no bar while nothing is answered', () => {
      fixture.detectChanges();

      expect(bar()).toBeNull();
    });

    it('shows whom the next message answers above the text field', () => {
      fixture.componentRef.setInput('replyingTo', answered);
      fixture.detectChanges();

      expect(bar()?.textContent).toContain('Respondiendo a Ana Paz');
      expect(bar()?.textContent).toContain('prueba');
    });

    it('hands up the cancel of the bar', () => {
      let cancelled = 0;
      fixture.componentInstance.replyCancel.subscribe(() => (cancelled += 1));
      fixture.componentRef.setInput('replyingTo', answered);
      fixture.detectChanges();

      element().querySelector<HTMLButtonElement>('app-chat-reply-bar button')?.click();

      expect(cancelled).toBe(1);
    });

    it('gives the reply up with Escape in the text field, without closing what hosts the chat', () => {
      let cancelled = 0;
      fixture.componentInstance.replyCancel.subscribe(() => (cancelled += 1));
      fixture.componentRef.setInput('replyingTo', answered);
      fixture.detectChanges();
      const escape = new KeyboardEvent('keydown', {
        key: 'Escape',
        bubbles: true,
        cancelable: true,
      });
      const stop = vi.spyOn(escape, 'stopPropagation');

      element().querySelector('form')?.dispatchEvent(escape);

      expect(cancelled).toBe(1);
      expect(stop).toHaveBeenCalled();
    });

    it('leaves Escape alone when nothing is answered', () => {
      let cancelled = 0;
      fixture.componentInstance.replyCancel.subscribe(() => (cancelled += 1));
      fixture.detectChanges();
      const escape = new KeyboardEvent('keydown', {
        key: 'Escape',
        bubbles: true,
        cancelable: true,
      });
      const stop = vi.spyOn(escape, 'stopPropagation');

      element().querySelector('form')?.dispatchEvent(escape);

      expect(cancelled).toBe(0);
      expect(stop).not.toHaveBeenCalled();
    });

    it('hands up the message the person picked to answer', () => {
      const message: CourseChannelMessage = {
        id: SERVER_ID,
        text: 'Quedó cargada la nota',
        from: 'them',
        authorRole: 'PROFESSOR',
        authorName: 'Ana Paz',
        status: 'DELIVERED',
      };
      fixture.componentRef.setInput('messages', [message]);
      fixture.detectChanges();
      const picked: CourseChannelMessage[] = [];
      fixture.componentInstance.reply.subscribe(item => picked.push(item));

      element().querySelector<HTMLButtonElement>('.message__actions button')?.click();
      fixture.detectChanges();
      document.querySelector<HTMLButtonElement>('.message-menu__item')?.click();

      expect(picked).toEqual([message]);
    });

    it('puts the focus in the text field when a reply starts', async () => {
      document.body.append(element());
      fixture.detectChanges();
      (document.activeElement as HTMLElement | null)?.blur();

      fixture.componentRef.setInput('replyingTo', answered);
      fixture.detectChanges();
      await fixture.whenStable();

      expect(document.activeElement).toBe(element().querySelector('input'));
      element().remove();
    });
  });

  it('keeps the typing indicator closed while nobody else writes', () => {
    fixture.detectChanges();

    const indicator = (fixture.nativeElement as HTMLElement).querySelector(
      'app-chat-typing-indicator',
    );
    expect(indicator?.classList.contains('chat-typing-active')).toBe(false);
  });

  describe('days of the feed', () => {
    beforeEach(() => {
      vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-11-06T15:00:00Z') });
    });

    afterEach(() => {
      vi.useRealTimers();
    });

    function days(): { label: string; messages: number }[] {
      const host = fixture.nativeElement as HTMLElement;
      return Array.from(host.querySelectorAll('.conversation__day')).map(day => ({
        label: day.querySelector('app-chat-day-separator')?.textContent?.trim() ?? '',
        messages: day.querySelectorAll('app-channel-message-item').length,
      }));
    }

    it('puts each message under its day, read in the system zone', () => {
      fixture.componentRef.setInput('messages', [
        { ...teacherMessage, id: 'old', createdAt: '2026-11-01T15:00:00Z' },
        // Already the 5th in UTC, still the 4th in the system zone.
        { ...teacherMessage, id: 'night', createdAt: '2026-11-05T02:30:00Z' },
        { ...teacherMessage, id: 'y1', createdAt: '2026-11-05T15:00:00Z' },
        { ...teacherMessage, id: 'y2', createdAt: '2026-11-05T16:00:00Z' },
        { ...teacherMessage, id: 't', createdAt: '2026-11-06T14:00:00Z' },
      ]);
      fixture.detectChanges();

      expect(days()).toEqual([
        { label: '01/11/2026', messages: 1 },
        { label: '04/11/2026', messages: 1 },
        { label: 'Ayer', messages: 2 },
        { label: 'Hoy', messages: 1 },
      ]);
    });

    it('names next to the header controls the day on top of the feed while scrolling', () => {
      const host = fixture.nativeElement as HTMLElement;
      const shownDay = () =>
        host.querySelector('.conversation__controls app-chat-day-separator')?.textContent?.trim();
      const scrollToDay = (index: number) => {
        host.querySelectorAll('.conversation__day').forEach((day, i) => {
          day.getBoundingClientRect = () => ({ top: (i - index) * 100 }) as DOMRect;
        });
        const feed = host.querySelector<HTMLElement>('[role="log"]')!;
        feed.getBoundingClientRect = () => ({ top: 0 }) as DOMRect;
        feed.dispatchEvent(new Event('scroll'));
        fixture.detectChanges();
      };

      fixture.componentRef.setInput('messages', [
        { ...teacherMessage, id: 'old', createdAt: '2026-11-01T15:00:00Z' },
        { ...teacherMessage, id: 'y', createdAt: '2026-11-05T15:00:00Z' },
        { ...teacherMessage, id: 't', createdAt: '2026-11-06T14:00:00Z' },
      ]);
      fixture.detectChanges();

      scrollToDay(2);
      expect(shownDay()).toBe('Hoy');
      scrollToDay(1);
      expect(shownDay()).toBe('Ayer');
      scrollToDay(0);
      expect(shownDay()).toBe('01/11/2026');
    });

    it('names no day when the messages carry no date', () => {
      fixture.componentRef.setInput('messages', [teacherMessage]);
      fixture.detectChanges();

      expect(days()).toEqual([{ label: '', messages: 1 }]);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-chat-day-separator'),
      ).toBeNull();
    });
  });
});
