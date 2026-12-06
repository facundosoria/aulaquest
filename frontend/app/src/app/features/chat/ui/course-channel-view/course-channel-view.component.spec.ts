import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CHAT_COMPACT_LAYOUT } from '../../data-access/chat-layout.token';
import type { ChannelPresenceCount } from '../../data-access/presence.models';
import { CourseChannelMessage } from '../channel-message-item/channel-message-item.component';
import { CourseChannelViewComponent } from './course-channel-view.component';

describe('CourseChannelViewComponent', () => {
  let fixture: ComponentFixture<CourseChannelViewComponent>;

  const message: CourseChannelMessage = {
    id: '1',
    text: 'Hola',
    from: 'them',
    authorRole: 'STUDENT',
    status: 'DELIVERED',
  };

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [CourseChannelViewComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(CourseChannelViewComponent);
    fixture.componentRef.setInput('channelName', 'Canal del curso');
    fixture.componentRef.setInput('status', 'ACTIVE');
    fixture.componentRef.setInput('messages', [message]);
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
      imports: [CourseChannelViewComponent],
      providers: [provideSpanishI18n(), { provide: CHAT_COMPACT_LAYOUT, useValue: true }],
    }).compileComponents();
    const compact = TestBed.createComponent(CourseChannelViewComponent);
    compact.componentRef.setInput('channelName', 'Canal del curso');
    compact.componentRef.setInput('status', 'ACTIVE');
    compact.componentRef.setInput('messages', [message]);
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

    fixture.componentRef.setInput('messages', [message, { ...message, id: '2', text: 'Otro' }]);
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

    fixture.componentRef.setInput('messages', [{ ...message, audioSource: { status: 'loading' } }]);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(writes).toEqual([]);
  });

  it('forwards report output when a message is reported', () => {
    fixture.detectChanges();
    const reported = vi.fn();
    fixture.componentInstance.report.subscribe(reported);

    fixture.componentInstance.report.emit(message);

    expect(reported).toHaveBeenCalledWith(message);
  });

  it('exposes the feed as a polite live log region', () => {
    fixture.detectChanges();
    const feed = (fixture.nativeElement as HTMLElement).querySelector('[role="log"]');

    expect(feed).not.toBeNull();
    expect(feed?.getAttribute('aria-live')).toBe('polite');
    expect(feed?.getAttribute('aria-relevant')).toBe('additions');
  });

  it('moves focus to the composer once the channel is ready', () => {
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();

    const input = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      '.channel__composer input',
    );
    expect(document.activeElement).toBe(input);

    document.body.removeChild(fixture.nativeElement);
  });

  it('does not move focus to the composer while the channel is read-only', () => {
    fixture.componentRef.setInput('status', 'READ_ONLY');
    fixture.componentRef.setInput('readOnly', true);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();

    const input = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      '.channel__composer input',
    );
    expect(document.activeElement).not.toBe(input);

    document.body.removeChild(fixture.nativeElement);
  });

  it('gives the focus to the mentioned message instead of the composer (HU3/16)', async () => {
    fixture.componentRef.setInput('messages', [
      { ...message, id: 'older', highlighted: true },
      { ...message, id: 'newer' },
    ]);
    fixture.componentRef.setInput('showingOlder', true);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
    await fixture.whenStable();

    const element = fixture.nativeElement as HTMLElement;
    expect(document.activeElement).toBe(
      element.querySelector('[data-message-id="older"] .message'),
    );
    expect(element.textContent).toContain('Ver los mensajes más recientes');

    document.body.removeChild(fixture.nativeElement);
  });

  it('asks for the newest messages from the older window', () => {
    fixture.componentRef.setInput('showingOlder', true);
    fixture.detectChanges();
    const emitted = vi.fn();
    fixture.componentInstance.jumpToLatest.subscribe(emitted);

    const button = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
    ).find(candidate => candidate.textContent?.includes('Ver los mensajes más recientes'));
    button?.click();

    expect(emitted).toHaveBeenCalled();
  });

  it('disables the input and the send control while the channel is read-only', () => {
    fixture.componentRef.setInput('status', 'READ_ONLY');
    fixture.componentRef.setInput('readOnly', true);
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    const input = element.querySelector<HTMLInputElement>('.channel__composer input');
    const sendButton = element.querySelector<HTMLButtonElement>('button[type="submit"]');

    expect(input?.disabled).toBe(true);
    expect(sendButton?.disabled).toBe(true);
    expect(element.textContent).toContain('Solo lectura');
  });

  it('shows the mute control with the state of the room', () => {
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
        'button.channel__clear',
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

    it('hides the control when the room is read-only', () => {
      fixture.componentRef.setInput('readOnly', true);
      fixture.detectChanges();

      expect(clearButton()).toBeNull();
    });
  });

  it('renders the send error when the broker rejects a message', () => {
    fixture.componentRef.setInput('sendError', 'No se pudo enviar el mensaje.');
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'No se pudo enviar el mensaje.',
    );
  });

  it('emits the trimmed draft on submit and clears it', () => {
    fixture.detectChanges();
    const emitted = vi.fn();
    fixture.componentInstance.send.subscribe(emitted);
    fixture.componentInstance.draft.set('  hola  ');

    fixture.componentInstance.submit();

    expect(emitted).toHaveBeenCalledWith({ text: 'hola', mentions: [] });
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

      expect(emitted).toHaveBeenCalledWith({ text: 'hola', mentions: [] });
    });
  });

  describe('mentions (HU3/16)', () => {
    const candidates = [
      { userId: 'u-bruno', name: 'Bruno Pérez', role: 'STUDENT' },
      { userId: 'u-brenda', name: 'Brenda Gil', role: 'PROFESSOR' },
      { userId: 'u-ana', name: 'Ana Álvarez', role: 'STUDENT' },
    ];

    function field(): HTMLInputElement {
      return (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
        '.channel__composer input',
      )!;
    }

    function type(text: string): void {
      const input = field();
      input.value = text;
      input.setSelectionRange(text.length, text.length);
      input.dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();
    }

    function press(key: string): KeyboardEvent {
      const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true });
      field().dispatchEvent(event);
      fixture.detectChanges();
      return event;
    }

    function options(): string[] {
      return Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('[role="option"] .mentions-name'),
        option => option.textContent?.trim() ?? '',
      );
    }

    beforeEach(() => {
      fixture.componentRef.setInput('mentionCandidates', candidates);
      fixture.detectChanges();
    });

    it('lists the members matching the word typed after @ and wires the combobox', () => {
      type('hola @br');

      expect(options()).toEqual(['Brenda Gil', 'Bruno Pérez']);
      expect(field().getAttribute('role')).toBe('combobox');
      expect(field().getAttribute('aria-expanded')).toBe('true');
      expect(field().getAttribute('aria-activedescendant')).toBe(
        `${fixture.componentInstance.mentionListId}-option-0`,
      );
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('[role="status"].channel__sr-only')
          ?.textContent,
      ).toContain('2 personas para mencionar');
    });

    it('picks with the keyboard and sends the id of the person mentioned', () => {
      const emitted = vi.fn();
      fixture.componentInstance.send.subscribe(emitted);
      type('hola @br');

      press('ArrowDown');
      const enter = press('Enter');
      fixture.componentInstance.submit();

      expect(enter.defaultPrevented).toBe(true);
      expect(emitted).toHaveBeenCalledWith({ text: 'hola @Bruno Pérez', mentions: ['u-bruno'] });
    });

    it('picks with the pointer without leaving the field', () => {
      type('@an');

      const option = (fixture.nativeElement as HTMLElement).querySelector('[role="option"]')!;
      option.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true }));
      fixture.detectChanges();

      expect(fixture.componentInstance.draft()).toBe('@Ana Álvarez ');
      expect(options()).toEqual([]);
    });

    it('closes the list with Escape until another @ is typed', () => {
      type('@br');

      press('Escape');
      expect(options()).toEqual([]);
      expect(field().getAttribute('aria-expanded')).toBe('false');

      type('@br hola @a');
      expect(options()).toEqual(['Ana Álvarez']);
    });

    it('does not send a mention whose name was edited away', () => {
      const emitted = vi.fn();
      fixture.componentInstance.send.subscribe(emitted);
      type('@br');
      press('Enter');

      type('@Bruno mirá');
      fixture.componentInstance.submit();

      expect(emitted).toHaveBeenCalledWith({ text: '@Bruno mirá', mentions: [] });
    });

    it('leaves the field a plain text box where nobody can be mentioned', () => {
      fixture.componentRef.setInput('mentionCandidates', []);
      fixture.detectChanges();
      type('@br');

      expect(options()).toEqual([]);
      expect(field().hasAttribute('role')).toBe(false);
    });
  });

  it('does not emit while read-only', () => {
    fixture.componentRef.setInput('readOnly', true);
    fixture.detectChanges();
    const emitted = vi.fn();
    fixture.componentInstance.send.subscribe(emitted);
    fixture.componentInstance.draft.set('hola');

    fixture.componentInstance.submit();

    expect(emitted).not.toHaveBeenCalled();
  });

  // ── Online count under the channel title (HU3/18 T07) ──────────────────────

  describe('online count', () => {
    function withCount(count: ChannelPresenceCount): HTMLElement {
      fixture.componentRef.setInput('onlineCount', count);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    }

    function line(element: HTMLElement): Element | null {
      return element.querySelector('.channel__header .online-count');
    }

    it('states the count as a readable sentence under the title', () => {
      const element = withCount({ available: true, online: 3 });

      expect(line(element)?.textContent?.trim()).toBe('3 personas en línea');
    });

    it('states a count of one in the singular', () => {
      const element = withCount({ available: true, online: 1 });

      expect(line(element)?.textContent?.trim()).toBe('1 persona en línea');
    });

    it('shows NO line when the count is unavailable', () => {
      const element = withCount({ available: false });

      expect(line(element)).toBeNull();
    });

    it('never falls back to "0 personas en línea" when the count is unavailable', () => {
      const element = withCount({ available: false });

      expect(element.textContent).not.toContain('personas en línea');
      expect(element.textContent).not.toContain('Nadie en línea');
    });

    it('shows no line by default, before any count is known', () => {
      fixture.detectChanges();

      expect(line(fixture.nativeElement as HTMLElement)).toBeNull();
    });

    it('states an available zero, which is a real answer unlike an unavailable one', () => {
      const element = withCount({ available: true, online: 0 });

      expect(line(element)?.textContent?.trim()).toBe('Nadie en línea');
    });

    it('announces a change politely, without stealing focus from the composer', () => {
      const element = withCount({ available: true, online: 2 });

      expect(line(element)?.getAttribute('aria-live')).toBe('polite');
    });

    it('keeps the channel title as the heading next to the count', () => {
      const element = withCount({ available: true, online: 2 });

      expect(element.querySelector('.channel__heading h2')?.textContent).toContain(
        'Canal del curso',
      );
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
      return Array.from(host.querySelectorAll('.channel__day')).map(day => ({
        label: day.querySelector('app-chat-day-separator')?.textContent?.trim() ?? '',
        messages: day.querySelectorAll('app-channel-message-item').length,
      }));
    }

    it('puts each message under its day, read in the system zone', () => {
      fixture.componentRef.setInput('messages', [
        { ...message, id: 'old', createdAt: '2026-11-01T15:00:00Z' },
        // Already the 5th in UTC, still the 4th in the system zone.
        { ...message, id: 'night', createdAt: '2026-11-05T02:30:00Z' },
        { ...message, id: 'y1', createdAt: '2026-11-05T15:00:00Z' },
        { ...message, id: 'y2', createdAt: '2026-11-05T16:00:00Z' },
        { ...message, id: 't', createdAt: '2026-11-06T14:00:00Z' },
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
        host.querySelector('.channel__controls app-chat-day-separator')?.textContent?.trim();
      const scrollToDay = (index: number) => {
        host.querySelectorAll('.channel__day').forEach((day, i) => {
          day.getBoundingClientRect = () => ({ top: (i - index) * 100 }) as DOMRect;
        });
        const feed = host.querySelector<HTMLElement>('[role="log"]')!;
        feed.getBoundingClientRect = () => ({ top: 0 }) as DOMRect;
        feed.dispatchEvent(new Event('scroll'));
        fixture.detectChanges();
      };

      fixture.componentRef.setInput('messages', [
        { ...message, id: 'old', createdAt: '2026-11-01T15:00:00Z' },
        { ...message, id: 'y', createdAt: '2026-11-05T15:00:00Z' },
        { ...message, id: 't', createdAt: '2026-11-06T14:00:00Z' },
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
      fixture.componentRef.setInput('messages', [message]);
      fixture.detectChanges();

      expect(days()).toEqual([{ label: '', messages: 1 }]);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-chat-day-separator'),
      ).toBeNull();
    });
  });
});
