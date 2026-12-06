import { HttpErrorResponse, HttpResourceRef } from '@angular/common/http';
import { computed, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, Subject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { SystemSettingsService } from '../../../../core/config/system-settings';
import {
  SystemSettingsStub,
  provideSystemSettingsTesting,
} from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  AgentChat,
  AgentChatMessage,
  AgentChatSources,
  AgentChatTurn,
} from '../../data-access/agent-chat.models';
import { dragTransform } from '../../../../core/ui/assistant-chat/bubble/agent-chat-bubble-motion';
import { AgentChatBubbleService } from './agent-chat-bubble.service';
import { AgentChatService } from '../../data-access/agent-chat.service';
import { SOURCES_WAIT_MS } from './agent-chat-sources';
import { CourseAgentChatComponent } from './course-agent-chat.component';

const message = (
  id: string,
  role: 'student' | 'agent',
  kind: AgentChatMessage['kind'] = role === 'agent' ? 'material' : null,
): AgentChatMessage => ({
  id,
  role,
  text: `texto ${id}`,
  kind,
  citations:
    kind === 'material'
      ? [{ documentId: 'd1', documentName: 'apunte.pdf', pageNumber: 2, excerpt: 'x' }]
      : [],
  createdAt: '2026-11-06T10:00:00Z',
});

class AgentChatServiceStub {
  readonly value = signal<AgentChat | undefined>({
    available: true,
    remainingQuestions: 3,
    messages: [
      message('m1', 'student'),
      message('m2', 'agent'),
      message('m3', 'agent', 'small_talk'),
    ],
  });
  readonly reload = vi.fn<() => void>();
  /** The history request failed: `value()` throws, like the real resource. */
  readonly chatFailed = signal(false);
  /** No sources by default: the chat then asks with all the material, as before sources. */
  readonly sourcesValue = signal<AgentChatSources | undefined>(undefined);
  readonly reloadSources = vi.fn<() => void>();
  /** `resolved` by default; a spec sets `loading` or `error` to see the list on its way or failed. */
  readonly sourcesStatus = signal<'idle' | 'loading' | 'reloading' | 'resolved' | 'error'>(
    'resolved',
  );
  readonly sourcesError = signal<unknown>(undefined);
  replies = new Subject<AgentChatTurn>();
  readonly ask = vi.fn<
    (
      cohortId: string,
      text: string,
      key: string,
      documentIds?: readonly string[],
    ) => Observable<AgentChatTurn>
  >(() => {
    this.replies = new Subject<AgentChatTurn>();
    return this.replies;
  });

  chat(): HttpResourceRef<AgentChat | undefined> {
    return {
      value: computed(() => {
        if (this.chatFailed()) throw new Error('Resource is in an error state');
        return this.value();
      }),
      hasValue: () => !this.chatFailed() && this.value() !== undefined,
      reload: this.reload,
    } as unknown as HttpResourceRef<AgentChat | undefined>;
  }

  sources(): HttpResourceRef<AgentChatSources | undefined> {
    return {
      value: computed(() => {
        if (this.sourcesStatus() === 'error') throw new Error('Resource is in an error state');
        return this.sourcesValue();
      }),
      hasValue: () => this.sourcesStatus() !== 'error' && this.sourcesValue() !== undefined,
      status: this.sourcesStatus,
      error: this.sourcesError,
      reload: this.reloadSources,
    } as unknown as HttpResourceRef<AgentChatSources | undefined>;
  }
}

describe('CourseAgentChatComponent', () => {
  let fixture: ComponentFixture<CourseAgentChatComponent>;
  let service: AgentChatServiceStub;
  let host: HTMLElement;

  async function render(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
  }

  async function open(): Promise<void> {
    host.querySelector<HTMLButtonElement>('.agent-chat-launcher')?.click();
    await render();
  }

  async function ask(text: string): Promise<void> {
    fixture.componentInstance.state.setDraft(text);
    await render();
    fixture.componentInstance.send();
    await render();
  }

  function fail(status: number, code?: string): Promise<void> {
    service.replies.error(new HttpErrorResponse({ status, error: code ? { code } : null }));
    return render();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CourseAgentChatComponent],
      providers: [
        provideSpanishI18n(),
        provideSystemSettingsTesting(),
        provideRouter([]),
        { provide: AgentChatService, useClass: AgentChatServiceStub },
      ],
    }).compileComponents();
    service = TestBed.inject(AgentChatService) as unknown as AgentChatServiceStub;
    fixture = TestBed.createComponent(CourseAgentChatComponent);
    fixture.componentRef.setInput('cohortId', 'c1');
    host = fixture.nativeElement as HTMLElement;
    await render();
  });

  describe('telling the course page the course has an agent', () => {
    const bubble = (): AgentChatBubbleService => TestBed.inject(AgentChatBubbleService);

    it('says so while the chat is available, even with the bubble hidden', async () => {
      expect(bubble().available()).toBe(true);

      bubble().hide();
      await render();

      expect(host.querySelector('.agent-chat-launcher')).toBeNull();
      expect(bubble().available()).toBe(true);
    });

    it('says the opposite when the agent is unavailable, and when the widget goes away', async () => {
      service.value.set({ available: false, remainingQuestions: 0, messages: [] });
      await render();
      expect(bubble().available()).toBe(false);

      service.value.set({ available: true, remainingQuestions: 1, messages: [] });
      await render();
      fixture.destroy();

      expect(bubble().available()).toBe(false);
    });

    it('says there is no agent, without throwing, when the history could not be read', async () => {
      service.chatFailed.set(true);
      await render();

      expect(bubble().available()).toBe(false);
      expect(host.querySelector('.agent-chat-launcher')).toBeNull();
    });

    afterEach(() => sessionStorage.clear());
  });

  it('shows nothing while the chat is not available', async () => {
    service.value.set({ available: false, remainingQuestions: 0, messages: [] });
    await render();

    expect(host.querySelector('.agent-chat-launcher')).toBeNull();
  });

  it('opens the history with the questions left and focuses the composer', async () => {
    const launcher = host.querySelector<HTMLButtonElement>('.agent-chat-launcher');
    expect(launcher?.getAttribute('aria-expanded')).toBe('false');
    expect(launcher?.hasAttribute('aria-controls')).toBe(false);
    await open();

    expect(launcher?.getAttribute('aria-expanded')).toBe('true');
    expect(host.querySelector(`#${launcher?.getAttribute('aria-controls')}`)).not.toBeNull();
    expect(host.querySelectorAll('.agent-chat-message')).toHaveLength(3);
    expect(host.querySelector('[role="log"]')?.getAttribute('aria-live')).toBe('polite');
    expect(host.querySelector('.agent-chat-launcher')?.getAttribute('aria-label')).toContain(
      'Te quedan 3 preguntas hoy',
    );
    expect(document.activeElement).toBe(host.querySelector('textarea'));
  });

  it('focuses the history when no questions are left', async () => {
    service.value.set({ available: true, remainingQuestions: 0, messages: [] });
    await render();
    await open();

    expect(document.activeElement).toBe(host.querySelector('.agent-chat-log'));
  });

  it('names the launcher by its action and the questions left for screen readers', () => {
    const launcher = host.querySelector('.agent-chat-launcher');

    // The aria-label is the whole accessible name: any text inside the button is not read.
    expect(launcher?.getAttribute('aria-label')).toBe(
      'Preguntale al agente. Te quedan 3 preguntas hoy',
    );
  });

  it('gives the focus back to the composer once the answer arrives, so the student keeps writing', async () => {
    await open();
    const composer = host.querySelector<HTMLTextAreaElement>('textarea')!;
    composer.focus();
    await ask('¿Qué es un join?');
    // A browser drops the focus of a field that gets disabled; jsdom does not.
    composer.blur();

    service.replies.next({ question: message('q', 'student'), reply: message('r', 'agent') });
    await render();

    expect(document.activeElement).toBe(composer);
  });

  it('gives the focus back to the composer after a failure too', async () => {
    await open();
    const composer = host.querySelector<HTMLTextAreaElement>('textarea')!;
    composer.focus();
    await ask('¿Qué es un join?');
    composer.blur();

    await fail(400);

    expect(document.activeElement).toBe(composer);
  });

  it('does not take the focus from where the student went while waiting', async () => {
    await open();
    await ask('¿Qué es un join?');
    const close = host.querySelector<HTMLButtonElement>('.agent-chat-close')!;
    close.focus();

    service.replies.next({ question: message('q', 'student'), reply: message('r', 'agent') });
    await render();

    expect(document.activeElement).toBe(close);
  });

  describe('the hour of each message', () => {
    const hours = (): (string | undefined)[] =>
      [...host.querySelectorAll('.agent-chat-time')].map(t => t.textContent?.trim());

    async function openWith(...createdAt: string[]): Promise<void> {
      service.value.set({
        available: true,
        remainingQuestions: 3,
        messages: createdAt.map((at, i) => ({ ...message(`m${i}`, 'student'), createdAt: at })),
      });
      await open();
    }

    it('is read in the zone the admin set, with the 24-hour pattern of the settings', async () => {
      const settings = TestBed.inject(SystemSettingsService) as unknown as SystemSettingsStub;
      settings.settings.update(current => ({ ...current, timeZone: 'UTC' }));
      await openWith('2026-11-06T09:03:00Z', '2026-11-06T21:45:10.123456Z');

      expect(hours()).toEqual(['09:03', '21:45']);

      settings.settings.update(current => ({ ...current, timeZone: 'America/Argentina/Cordoba' }));
      await render();

      expect(hours()).toEqual(['06:03', '18:45']);
    });

    it('keeps the datetime attribute and shows nothing for a date it cannot read', async () => {
      await openWith('2026-11-06T09:03:00Z', 'not a date');

      expect(host.querySelectorAll('.agent-chat-time').length).toBe(1);
      expect(host.querySelector('.agent-chat-time')?.getAttribute('datetime')).toBe(
        '2026-11-06T09:03:00Z',
      );
    });
  });

  it('puts the focus on the bubble when it is brought back by keyboard', async () => {
    const bubble = TestBed.inject(AgentChatBubbleService);
    bubble.hide();
    await render();
    expect(host.querySelector('.agent-chat-launcher')).toBeNull();

    bubble.show();
    bubble.requestLauncherFocus();
    await render();

    expect(document.activeElement).toBe(host.querySelector('.agent-chat-launcher'));
  });

  it('ignores focus requests made before the widget existed', async () => {
    TestBed.inject(AgentChatBubbleService).requestLauncherFocus();
    fixture.destroy();
    fixture = TestBed.createComponent(CourseAgentChatComponent);
    fixture.componentRef.setInput('cohortId', 'c1');
    host = fixture.nativeElement as HTMLElement;
    await render();

    expect(document.activeElement).not.toBe(host.querySelector('.agent-chat-launcher'));
  });

  it('shows agent answers without their inline source references', async () => {
    service.value.set({
      available: true,
      remainingQuestions: 3,
      messages: [{ ...message('m9', 'agent'), text: 'Una pila es LIFO (ver apunte.pdf).' }],
    });
    await render();
    await open();

    // The first node is the text; the hour is an element after it.
    expect(host.querySelector('.agent-chat-text')?.firstChild?.textContent?.trim()).toBe(
      'Una pila es LIFO.',
    );
  });

  it('shows the sources only on material answers', async () => {
    await open();

    expect(host.querySelectorAll('app-agent-sources')).toHaveLength(1);
  });

  it('closes with Escape and gives the focus back to the launcher', async () => {
    await open();
    host.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    await render();

    expect(host.querySelector('.agent-chat-panel')).toBeNull();
    expect(document.activeElement).toBe(host.querySelector('.agent-chat-launcher'));
  });

  it('sends, shows "Pensando…" and appends the turn', async () => {
    await open();
    await ask('¿Qué es un join?');

    expect(service.ask).toHaveBeenCalledWith(
      'c1',
      '¿Qué es un join?',
      expect.any(String),
      undefined,
    );
    expect(host.querySelector('[role="status"]')?.textContent).toContain('Pensando');
    expect(host.querySelector<HTMLTextAreaElement>('textarea')?.disabled).toBe(true);

    service.replies.next({ question: message('q', 'student'), reply: message('r', 'agent') });
    await render();

    expect(host.querySelectorAll('.agent-chat-message')).toHaveLength(5);
    expect(host.querySelector('.agent-chat-launcher')?.getAttribute('aria-label')).toContain(
      'Te quedan 2 preguntas hoy',
    );
  });

  it('sends with the button inside the input, which is off without a question', async () => {
    await open();
    const sendButton = host.querySelector<HTMLButtonElement>('.agent-chat-send');
    expect(sendButton?.getAttribute('aria-label')).toBe('Enviar');
    expect(sendButton?.disabled).toBe(true);

    fixture.componentInstance.state.setDraft('Hola');
    await render();
    expect(sendButton?.disabled).toBe(false);
    sendButton?.click();
    await render();

    expect(service.ask).toHaveBeenCalledTimes(1);
  });

  it('sends with Enter and not with Shift+Enter', async () => {
    await open();
    fixture.componentInstance.state.setDraft('Hola');
    const textarea = host.querySelector('generic-textarea')!;
    textarea.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', shiftKey: true }));
    expect(service.ask).not.toHaveBeenCalled();
    textarea.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));

    expect(service.ask).toHaveBeenCalledTimes(1);
  });

  describe('moving the bubble', () => {
    const launcher = (): HTMLButtonElement =>
      host.querySelector<HTMLButtonElement>('.agent-chat-launcher')!;

    function pointer(type: string, x: number, y: number): void {
      const event = new MouseEvent(type, { clientX: x, clientY: y, button: 0, bubbles: true });
      Object.assign(event, { pointerId: 1 });
      launcher().dispatchEvent(event);
    }

    async function drag(to: { x: number; y: number }, from = { x: 500, y: 500 }): Promise<void> {
      pointer('pointerdown', from.x, from.y);
      pointer('pointermove', to.x, to.y);
      await render();
    }

    // The bubble placement lives in the browser storage: leave none behind for the other tests.
    beforeEach(() => {
      localStorage.clear();
      sessionStorage.clear();
    });

    afterEach(() => {
      localStorage.clear();
      sessionStorage.clear();
    });

    it('opens the chat on a click that barely moves', async () => {
      pointer('pointerdown', 500, 500);
      pointer('pointermove', 502, 503);
      pointer('pointerup', 502, 503);
      launcher().click();
      await render();

      expect(fixture.componentInstance.drag.dragging()).toBe(false);
      expect(host.querySelector('.agent-chat-panel')).not.toBeNull();
    });

    it('follows the pointer and shows the hide target while it is dragged', async () => {
      await drag({ x: 500, y: 300 });

      expect(fixture.componentInstance.drag.dragging()).toBe(true);
      expect(launcher().style.transform).toBe(dragTransform(0, -200));
      expect(host.querySelector('.agent-chat-hide-target')).not.toBeNull();
    });

    it('does not open the chat when a drag ends', async () => {
      await drag({ x: 500, y: 300 });
      pointer('pointerup', 500, 300);
      pointerClick();
      await render();

      expect(host.querySelector('.agent-chat-panel')).toBeNull();
    });

    const wait = (ms: number): Promise<void> => new Promise(resolve => setTimeout(resolve, ms));

    it('eases the first move in, then follows the pointer on the element with no delay', async () => {
      await drag({ x: 500, y: 300 });
      expect(launcher().style.transition).toBe('transform 90ms ease-out');

      await wait(100);
      pointer('pointermove', 520, 250);

      expect(launcher().style.transition).toBe('none');
      expect(launcher().style.transform).toBe(dragTransform(20, -250));
    });

    it('keeps the dragged look until the drop is rendered, then glides to its place', async () => {
      await drag({ x: 400, y: 300 });
      pointer('pointerup', 400, 300);

      // Not cleared yet: clearing it before the new place renders would flash it back.
      expect(launcher().style.transform).not.toBe('');

      await render();
      expect(launcher().style.transition).toContain('transform 220ms');

      await wait(300);
      expect(launcher().style.transform).toBe('');
      expect(launcher().style.transition).toBe('');
    });

    it('keeps the launcher tooltip off after a drop until the kit tooltip has had time to close', async () => {
      await drag({ x: 400, y: 300 });
      expect(fixture.componentInstance.drag.suppressTooltip()).toBe(true);

      // A leave while the bubble is still held must not bring the tooltip back.
      launcher().dispatchEvent(new MouseEvent('pointerleave'));
      await wait(300);
      expect(fixture.componentInstance.drag.suppressTooltip()).toBe(true);

      pointer('pointerup', 400, 300);
      await render();
      expect(fixture.componentInstance.drag.suppressTooltip()).toBe(true);

      launcher().dispatchEvent(new MouseEvent('pointerleave'));
      // Right after the leave the kit tooltip is still closing (120 ms): it must stay off.
      await wait(100);
      expect(fixture.componentInstance.drag.suppressTooltip()).toBe(true);

      await wait(250);
      expect(fixture.componentInstance.drag.suppressTooltip()).toBe(false);
    });

    it('lets the tooltip show at once on a fresh hover', async () => {
      await drag({ x: 400, y: 300 });
      pointer('pointerup', 400, 300);
      await render();

      launcher().dispatchEvent(new MouseEvent('pointerenter'));

      expect(fixture.componentInstance.drag.suppressTooltip()).toBe(false);
    });

    it('ignores a second finger while a press is in progress', async () => {
      pointer('pointerdown', 500, 500);
      const second = new MouseEvent('pointerdown', { clientX: 100, clientY: 100, button: 0 });
      Object.assign(second, { pointerId: 2 });
      launcher().dispatchEvent(second);
      pointer('pointermove', 500, 300);
      await render();

      expect(fixture.componentInstance.drag.dragging()).toBe(true);
      expect(launcher().style.transform).toBe(dragTransform(0, -200));
    });

    const pointerClick = (): void => {
      launcher().dispatchEvent(new MouseEvent('click', { detail: 1, bubbles: true }));
    };

    it('swallows only the click that follows a drop, not the next one', async () => {
      await drag({ x: 500, y: 300 });
      pointer('pointerup', 500, 300);
      pointerClick();
      await render();
      expect(host.querySelector('.agent-chat-panel')).toBeNull();

      pointerClick();
      await render();
      expect(host.querySelector('.agent-chat-panel')).not.toBeNull();
    });

    it('does not swallow a keyboard activation right after a drop', async () => {
      await drag({ x: 500, y: 300 });
      pointer('pointerup', 500, 300);
      launcher().click();
      await render();

      expect(host.querySelector('.agent-chat-panel')).not.toBeNull();
    });

    it('lets a new press start after the browser took the pointer back', async () => {
      pointer('pointerdown', 500, 500);
      launcher().dispatchEvent(new Event('lostpointercapture'));
      pointer('pointermove', 500, 300);
      await render();
      expect(fixture.componentInstance.drag.dragging()).toBe(false);

      await drag({ x: 500, y: 300 });
      expect(fixture.componentInstance.drag.dragging()).toBe(true);
    });

    it('ignores the pointer while the dropped bubble glides to its place', async () => {
      await drag({ x: 400, y: 300 });
      pointer('pointerup', 400, 300);
      await render();

      expect(launcher().style.pointerEvents).toBe('none');

      await wait(300);
      expect(launcher().style.pointerEvents).toBe('');
    });

    it('keeps the open panel, out of sight, while the bubble moves and brings it back on the drop', async () => {
      await open();
      await drag({ x: 500, y: 300 });

      expect(fixture.componentInstance.state.open()).toBe(true);
      expect(host.querySelector('.agent-chat')?.classList).toContain('is-moving');

      pointer('pointerup', 500, 300);
      await render();

      expect(host.querySelector('.agent-chat')?.classList).not.toContain('is-moving');
      expect(host.querySelector('.agent-chat-panel')).not.toBeNull();
    });

    it('closes the open panel when the bubble is dropped on the hide target', async () => {
      await open();
      const target = { x: window.innerWidth / 2, y: window.innerHeight - 24 - 32 };
      const from = { x: window.innerWidth - 36, y: window.innerHeight - 36 };
      launcher().getBoundingClientRect = (): DOMRect =>
        ({
          left: window.innerWidth - 64,
          right: window.innerWidth - 8,
          top: window.innerHeight - 64,
          bottom: window.innerHeight - 8,
          width: 56,
          height: 56,
        }) as DOMRect;
      pointer('pointerdown', from.x, from.y);
      pointer('pointermove', target.x, target.y);
      pointer('pointerup', target.x, target.y);
      await render();

      expect(fixture.componentInstance.state.open()).toBe(false);
    });

    it('names the launcher by its action, not as closing, while the panel is out of sight', async () => {
      await open();
      expect(launcher().getAttribute('aria-label')).toContain('Cerrar');

      await drag({ x: 500, y: 300 });

      expect(launcher().getAttribute('aria-label')).not.toContain('Cerrar');
    });

    it('measures the root font size again once per frame when the window is resized', async () => {
      const frame = (): Promise<void> =>
        new Promise(resolve => requestAnimationFrame(() => resolve()));
      const root = document.documentElement;
      const spy = vi.spyOn(window, 'getComputedStyle');
      try {
        window.dispatchEvent(new Event('resize'));
        window.dispatchEvent(new Event('resize'));
        window.dispatchEvent(new Event('resize'));
        await frame();
        await frame();

        const reads = spy.mock.calls.filter(([element]) => element === root).length;
        expect(reads).toBe(1);
      } finally {
        spy.mockRestore();
      }
    });

    it('moves with Alt + arrows: up and down by a step, left and right to the other edge', async () => {
      placeBubble(600, 960);
      const key = (name: string, extra: KeyboardEventInit = { altKey: true }): KeyboardEvent => {
        const event = new KeyboardEvent('keydown', {
          key: name,
          bubbles: true,
          cancelable: true,
          ...extra,
        });
        launcher().dispatchEvent(event);
        return event;
      };

      const up = key('ArrowUp');
      await render();
      // The bubble rests 112 px from the bottom of the 768 px window: one step up.
      expect(fixture.componentInstance.bubbleBottom()).toBe(112 + 48);
      expect(up.defaultPrevented).toBe(true);

      key('ArrowLeft');
      await render();
      expect(fixture.componentInstance.bubbleEdge()).toBe('left');
      expect(localStorage.getItem('agent-chat-bubble-edge')).toBe('left');

      key('ArrowRight');
      await render();
      expect(fixture.componentInstance.bubbleEdge()).toBe('right');
    });

    it('leaves the arrow keys alone without Alt', async () => {
      const event = new KeyboardEvent('keydown', {
        key: 'ArrowUp',
        bubbles: true,
        cancelable: true,
      });
      launcher().dispatchEvent(event);
      await render();

      expect(event.defaultPrevented).toBe(false);
      expect(fixture.componentInstance.bubbleBottom()).toBeNull();
    });

    it('hides the bubble from the header of the open panel', async () => {
      await open();
      host.querySelector<HTMLButtonElement>('.agent-chat-hide')?.click();
      await render();

      expect(TestBed.inject(AgentChatBubbleService).hidden()).toBe(true);
      expect(host.querySelector('.agent-chat')).toBeNull();
    });

    it('puts a saved height back on screen when the window is smaller than when it was saved', async () => {
      localStorage.setItem('agent-chat-bubble-bottom', '5000');
      fixture = TestBed.createComponent(CourseAgentChatComponent);
      fixture.componentRef.setInput('cohortId', 'c1');
      await render();

      // The window is 768 px high: the bubble keeps its whole body under the top edge.
      expect(fixture.componentInstance.bubbleBottom()).toBe(768 - 56 - 8);
    });

    it('asks for the focus to go to the way back when it is hidden from the chat header', async () => {
      await open();
      const requests = (): number => TestBed.inject(AgentChatBubbleService).restoreFocus();
      expect(requests()).toBe(0);

      host.querySelector<HTMLButtonElement>('.agent-chat-hide')?.click();
      await render();

      expect(requests()).toBe(1);
    });

    it('does not say the panel is expanded while it is out of sight during a drag', async () => {
      await open();
      expect(launcher().getAttribute('aria-expanded')).toBe('true');

      await drag({ x: 500, y: 300 });

      expect(launcher().getAttribute('aria-expanded')).toBe('false');
      expect(launcher().hasAttribute('aria-controls')).toBe(false);
    });

    it('stays where it was dropped, at the right edge, and remembers it', async () => {
      await drag({ x: 400, y: 300 });
      pointer('pointerup', 400, 300);
      await render();

      const bottom = fixture.componentInstance.bubbleBottom();
      expect(bottom).not.toBeNull();
      expect(localStorage.getItem('agent-chat-bubble-bottom')).toBe(String(Math.round(bottom!)));
      expect(host.querySelector('.agent-chat-hide-target')).toBeNull();
      expect(launcher().style.transform).toBe('');
      expect(host.querySelector('.agent-chat')?.getAttribute('style')).toContain(
        '--agent-chat-bottom',
      );
    });

    /** jsdom has no layout: put the bubble at a given place of a 1024x768 window. */
    function placeBubble(top: number, left = 960): void {
      launcher().getBoundingClientRect = (): DOMRect =>
        ({ top, bottom: top + 56, left, right: left + 56, width: 56, height: 56 }) as DOMRect;
    }

    it('snaps to the left edge when it is dropped on the left half, and remembers it', async () => {
      placeBubble(600, 960);
      await drag({ x: 100, y: 500 }, { x: 988, y: 628 });
      pointer('pointerup', 100, 500);
      await render();

      expect(fixture.componentInstance.bubbleEdge()).toBe('left');
      expect(host.querySelector('.agent-chat')?.classList).toContain('is-left-edge');
      expect(localStorage.getItem('agent-chat-bubble-edge')).toBe('left');
    });

    it('snaps back to the right edge when it is dropped on the right half', async () => {
      localStorage.setItem('agent-chat-bubble-edge', 'left');
      fixture = TestBed.createComponent(CourseAgentChatComponent);
      fixture.componentRef.setInput('cohortId', 'c1');
      host = fixture.nativeElement as HTMLElement;
      await render();
      expect(fixture.componentInstance.bubbleEdge()).toBe('left');

      placeBubble(600, 8);
      await drag({ x: 900, y: 500 }, { x: 36, y: 628 });
      pointer('pointerup', 900, 500);
      await render();

      expect(fixture.componentInstance.bubbleEdge()).toBe('right');
      expect(host.querySelector('.agent-chat')?.classList).not.toContain('is-left-edge');
    });

    it('opens the panel above the bubble when there is room', async () => {
      placeBubble(600);
      await open();

      expect(fixture.componentInstance.panelSide()).toBe('above');
      expect(host.querySelector('.agent-chat')?.classList).not.toContain('is-below');
    });

    it('opens the panel below the bubble when the bubble is too high', async () => {
      placeBubble(40);
      await open();

      expect(fixture.componentInstance.panelSide()).toBe('below');
      expect(host.querySelector('.agent-chat')?.classList).toContain('is-below');
    });

    it('keeps the panel off the floor the stylesheet resolved (bottom navigation, safe area)', async () => {
      placeBubble(40);
      const real = window.getComputedStyle.bind(window);
      const spy = vi
        .spyOn(window, 'getComputedStyle')
        .mockImplementation((element: Element): CSSStyleDeclaration => {
          if (!element.classList.contains('agent-chat')) return real(element);
          return {
            getPropertyValue: (name: string): string =>
              name === '--agent-chat-floor' ? '400px' : '',
          } as CSSStyleDeclaration;
        });
      try {
        await open();

        // Below the bubble there are 664 px minus that floor: no room, and none above either.
        expect(fixture.componentInstance.panelSide()).toBe('beside');
      } finally {
        spy.mockRestore();
      }
    });

    it('puts an open panel on the side with room where the bubble rests, not where it was dropped', async () => {
      await open();
      launcher().getBoundingClientRect = (): DOMRect =>
        ({ top: 600, bottom: 656, left: 960, right: 1016, width: 56, height: 56 }) as DOMRect;
      pointer('pointerdown', 988, 628);
      pointer('pointermove', 988, 40);
      pointer('pointerup', 988, 40);
      await render();

      expect(fixture.componentInstance.panelSide()).toBe('below');
    });

    it('opens the panel beside the bubble when neither side has room', async () => {
      placeBubble(300);
      Object.defineProperty(window, 'innerHeight', { value: 500, configurable: true });
      try {
        await open();

        expect(fixture.componentInstance.panelSide()).toBe('beside');
        expect(host.querySelector('.agent-chat')?.classList).toContain('is-beside');
      } finally {
        Object.defineProperty(window, 'innerHeight', { value: 768, configurable: true });
      }
    });

    it('hides the bubble when it is dropped on the hide target', async () => {
      const target = { x: window.innerWidth / 2, y: window.innerHeight - 24 - 32 };
      const from = { x: window.innerWidth - 36, y: window.innerHeight - 36 };
      // jsdom has no layout: put the bubble where it rests, at the bottom right corner.
      launcher().getBoundingClientRect = (): DOMRect =>
        ({
          left: window.innerWidth - 64,
          right: window.innerWidth - 8,
          top: window.innerHeight - 64,
          bottom: window.innerHeight - 8,
          width: 56,
          height: 56,
        }) as DOMRect;
      pointer('pointerdown', from.x, from.y);
      pointer('pointermove', target.x, target.y);
      await render();
      expect(host.querySelector('.agent-chat-hide-target.is-over')).not.toBeNull();

      pointer('pointerup', target.x, target.y);
      await render();

      // It shrinks and fades first, and goes once that is over.
      expect(launcher().style.opacity).toBe('0');
      expect(host.querySelector('.agent-chat-launcher')).not.toBeNull();

      await wait(200);
      await render();

      expect(host.querySelector('.agent-chat-launcher')).toBeNull();
      expect(sessionStorage.getItem('agent-chat-bubble-hidden')).toBe('1');
    });

    it('comes back where it was when the student shows it again', async () => {
      await drag({ x: 400, y: 300 });
      pointer('pointerup', 400, 300);
      await render();
      const bottom = fixture.componentInstance.bubbleBottom();

      const bubble = TestBed.inject(AgentChatBubbleService);
      bubble.hide();
      await render();
      expect(host.querySelector('.agent-chat-launcher')).toBeNull();

      bubble.show();
      await render();

      expect(host.querySelector('.agent-chat-launcher')).not.toBeNull();
      expect(fixture.componentInstance.bubbleBottom()).toBe(bottom);
    });
  });

  it('drops the answer of a question asked in another course', async () => {
    await open();
    await ask('¿Qué es un join?');
    const replies = service.replies;

    fixture.componentRef.setInput('cohortId', 'c2');
    service.value.set({ available: true, remainingQuestions: 5, messages: [] });
    await render();

    expect(replies.observed).toBe(false);
    replies.next({ question: message('q', 'student'), reply: message('r', 'agent') });
    await render();

    expect(fixture.componentInstance.state.messages()).toEqual([]);
    expect(fixture.componentInstance.state.remaining()).toBe(5);
    expect(fixture.componentInstance.state.sending()).toBe(false);
  });

  it('retries a failed question with the same key', async () => {
    await open();
    await ask('Hola');
    await fail(503);

    expect(host.textContent).toContain('No pude responder ahora');
    const retry = [...host.querySelectorAll('generic-button')].find(button =>
      button.textContent?.includes('Reintentar'),
    );
    retry?.querySelector('button')?.click();
    await render();

    expect(service.ask.mock.calls[1][2]).toBe(service.ask.mock.calls[0][2]);
    expect(document.activeElement).toBe(host.querySelector('.agent-chat-log'));
  });

  it('tells the quota limit and disables the composer', async () => {
    await open();
    await ask('Hola');
    await fail(429, 'LLM_QUOTA_EXCEEDED');

    expect(host.textContent).toContain('Llegaste al límite de preguntas de hoy');
    expect(host.querySelector<HTMLTextAreaElement>('textarea')?.disabled).toBe(true);
  });

  it('links to the AI credits when the balance ran out', async () => {
    await open();
    await ask('Hola');
    await fail(429, 'LLM_AI_BALANCE_EXHAUSTED');

    expect(host.textContent).toContain('Te quedaste sin créditos de IA');
    expect(host.querySelector('a')?.getAttribute('href')).toBe('/courses/c1/my-ai-credits');
  });

  it('reloads the chat when the agent became unavailable', async () => {
    await open();
    await ask('Hola');
    await fail(409, 'LLM_AGENT_CHAT_UNAVAILABLE');

    expect(service.reload).toHaveBeenCalled();
  });

  it('offers a retry and reloads the history on another 409', async () => {
    await open();
    await ask('Hola');
    await fail(409, 'LLM_IDEMPOTENCY_KEY_REUSED');

    expect(host.textContent).toContain('No pude responder ahora');
    expect(host.textContent).not.toContain('no está disponible');
    expect(fixture.componentInstance.state.canRetry()).toBe(true);
    expect(service.reload).toHaveBeenCalled();
  });

  it('keeps the blocked question in the composer', async () => {
    await open();
    await ask('Pregunta rara');
    await fail(400, 'LLM_AGENT_GUARDRAIL_BLOCKED');

    expect(host.textContent).toContain('No puedo responder esa pregunta');
    expect(fixture.componentInstance.state.draft()).toBe('Pregunta rara');
  });

  it('hides when the server says the person is not an active student', async () => {
    await open();
    await ask('Hola');
    await fail(403, 'LLM_STUDENT_NOT_ACTIVE');

    expect(host.querySelector('.agent-chat-launcher')).toBeNull();
  });
  describe('choosing the sources the agent answers from', () => {
    const sources: AgentChatSources = {
      items: [
        { id: 'd1', name: 'pilas.pdf', unit: 'Unidad 1' },
        { id: 'd2', name: 'colas.pdf', unit: 'Unidad 1' },
        { id: 'd3', name: 'anexo.pdf', unit: null },
      ],
    };

    async function withSources(): Promise<void> {
      service.sourcesValue.set(sources);
      await render();
      await open();
    }

    const toggle = (): HTMLButtonElement =>
      host.querySelector<HTMLButtonElement>('.agent-chat-sources-toggle')!;

    const checkbox = (name: string): HTMLInputElement =>
      [...host.querySelectorAll<HTMLElement>('generic-checkbox')]
        .find(box => box.textContent?.includes(name))!
        .querySelector<HTMLInputElement>('input')!;

    async function untick(name: string): Promise<void> {
      checkbox(name).click();
      await render();
    }

    afterEach(() => localStorage.clear());

    it('shows no sources list when the course has none, and asks with all the material', async () => {
      await open();
      expect(host.querySelector('.agent-chat-sources')).toBeNull();

      await ask('¿Qué es una pila?');

      expect(service.ask.mock.calls[0][3]).toBeUndefined();
    });

    it('lists the sources by unit, all ticked, folded under a button', async () => {
      await withSources();

      expect(toggle().textContent).toContain('Fuentes (3 de 3)');
      expect(toggle().getAttribute('aria-expanded')).toBe('false');
      expect(host.querySelector('.agent-chat-sources-list')).toBeNull();

      toggle().click();
      await render();

      expect(toggle().getAttribute('aria-expanded')).toBe('true');
      expect(host.querySelector(`#${toggle().getAttribute('aria-controls')}`)).not.toBeNull();
      const units = [...host.querySelectorAll('.agent-chat-sources-unit')].map(unit =>
        unit.textContent?.trim(),
      );
      expect(units).toEqual(['Unidad 1', 'Otras fuentes']);
      expect(checkbox('pilas.pdf').checked).toBe(true);
      expect(checkbox('anexo.pdf').checked).toBe(true);
    });

    it('asks only from the ticked sources and remembers them for the course', async () => {
      await withSources();
      toggle().click();
      await render();
      await untick('colas.pdf');

      expect(toggle().textContent).toContain('Fuentes (2 de 3)');
      await ask('¿Qué es una pila?');

      expect(service.ask.mock.calls[0][3]).toEqual(['d1', 'd3']);
      expect(JSON.parse(localStorage.getItem('agent-chat-sources-unselected:c1')!)).toEqual(['d2']);
    });

    it('does not start without a ticked source and says to pick one', async () => {
      await withSources();
      toggle().click();
      await render();
      host.querySelectorAll<HTMLButtonElement>('.agent-chat-sources-actions button')[1].click();
      await render();

      fixture.componentInstance.state.setDraft('¿Qué es una pila?');
      await render();
      fixture.componentInstance.send();
      await render();

      expect(service.ask).not.toHaveBeenCalled();
      expect(host.querySelector('generic-callout')?.textContent).toContain(
        'Elegí al menos una fuente para preguntarle al agente.',
      );
      expect(host.querySelector<HTMLButtonElement>('.agent-chat-send')?.disabled).toBe(true);

      host.querySelectorAll<HTMLButtonElement>('.agent-chat-sources-actions button')[0].click();
      await render();
      expect(host.querySelector('generic-callout')).toBeNull();
      expect(fixture.componentInstance.state.canSend()).toBe(true);
    });

    it('brings a remembered choice back, ticking a source it did not know', async () => {
      localStorage.setItem('agent-chat-sources-unselected:c1', JSON.stringify(['d2', 'gone']));
      await withSources();

      expect(toggle().textContent).toContain('Fuentes (2 de 3)');
      expect([...fixture.componentInstance.state.unselected()]).toEqual(['d2']);
    });

    it('reloads the sources and opens them when none of the chosen ones is still available', async () => {
      await withSources();
      await ask('¿Qué es una pila?');

      await fail(422, 'LLM_AGENT_CHAT_NO_SOURCES');

      expect(service.reloadSources).toHaveBeenCalled();
      expect(host.querySelector('.agent-chat-sources-list')).not.toBeNull();
      expect(host.querySelector('generic-callout')?.textContent).toContain(
        'Elegí al menos una fuente para preguntarle al agente.',
      );
      expect(host.textContent).not.toContain('Reintentar');
    });

    it('asks with all the material, without an error, while the endpoint is not there (404)', async () => {
      service.sourcesError.set(new HttpErrorResponse({ status: 404 }));
      service.sourcesStatus.set('error');
      await open();

      await ask('¿Qué es una pila?');

      expect(service.ask.mock.calls[0][3]).toBeUndefined();
      expect(host.textContent).not.toContain('No pudimos cargar tus fuentes');
    });

    it('says the filter does not apply when the sources could not be read', async () => {
      service.sourcesError.set(new HttpErrorResponse({ status: 500 }));
      service.sourcesStatus.set('error');
      await open();

      expect(host.querySelector('generic-callout')?.textContent).toContain(
        'No pudimos cargar tus fuentes',
      );
    });

    it('does not send while the sources are on their way, so a remembered choice is kept', async () => {
      localStorage.setItem('agent-chat-sources-unselected:c1', JSON.stringify(['d2']));
      service.sourcesStatus.set('loading');
      await open();
      fixture.componentInstance.state.setDraft('¿Qué es una pila?');
      fixture.componentInstance.send();
      await render();
      expect(service.ask).not.toHaveBeenCalled();

      service.sourcesValue.set(sources);
      service.sourcesStatus.set('resolved');
      await render();
      fixture.componentInstance.send();
      await render();
      expect(service.ask.mock.calls[0][3]).toEqual(['d1', 'd3']);
    });

    it('keeps the choice in memory when the list comes again, and stores it pruned', async () => {
      localStorage.setItem('agent-chat-sources-unselected:c1', JSON.stringify(['gone']));
      await withSources();
      expect(localStorage.getItem('agent-chat-sources-unselected:c1')).toBeNull();

      toggle().click();
      await render();
      await untick('colas.pdf');
      // Blocked or emptied storage must not tick it again on a reload.
      localStorage.clear();
      service.sourcesValue.set({ items: [...sources.items] });
      await render();

      expect([...fixture.componentInstance.state.unselected()]).toEqual(['d2']);
    });

    it('keeps "Todas" and "Ninguna" enabled, so the focus stays on them', async () => {
      await withSources();
      toggle().click();
      await render();
      const [all, none] = host.querySelectorAll<HTMLButtonElement>(
        '.agent-chat-sources-actions button',
      );

      none.click();
      await render();
      expect(none.disabled).toBe(false);
      expect(all.disabled).toBe(false);
    });

    it('brings the stored choice back after a trip to another course that never loaded', async () => {
      await withSources();
      toggle().click();
      await render();
      await untick('colas.pdf');

      service.sourcesValue.set(undefined);
      service.sourcesStatus.set('loading');
      fixture.componentRef.setInput('cohortId', 'c2');
      await render();
      fixture.componentRef.setInput('cohortId', 'c1');
      service.sourcesValue.set({ items: [...sources.items] });
      service.sourcesStatus.set('resolved');
      await render();

      expect([...fixture.componentInstance.state.unselected()]).toEqual(['d2']);
      expect(localStorage.getItem('agent-chat-sources-unselected:c1')).toBe('["d2"]');
    });

    it('does not say the sources failed on a 403', async () => {
      service.sourcesError.set(new HttpErrorResponse({ status: 403 }));
      service.sourcesStatus.set('error');
      await open();

      expect(host.textContent).not.toContain('No pudimos cargar tus fuentes');
    });

    it('does not claim all the material when a reload fails with the old list still in use', async () => {
      await withSources();
      service.sourcesError.set(new HttpErrorResponse({ status: 500 }));
      service.sourcesStatus.set('error');
      await render();

      expect(host.textContent).not.toContain('No pudimos cargar tus fuentes');
    });

    it('tells a 403 when the student had unticked sources, so the choice is not skipped silently', async () => {
      localStorage.setItem('agent-chat-sources-unselected:c1', JSON.stringify(['d2']));
      service.sourcesError.set(new HttpErrorResponse({ status: 403 }));
      service.sourcesStatus.set('error');
      await open();

      expect(host.querySelector('generic-callout')?.textContent).toContain(
        'No pudimos cargar tus fuentes',
      );
    });

    it('keeps holding the question back when the course changes while both lists load', async () => {
      service.sourcesStatus.set('loading');
      await open();
      fixture.componentRef.setInput('cohortId', 'c2');
      await render();
      await open();

      fixture.componentInstance.state.setDraft('¿Qué es una pila?');
      fixture.componentInstance.send();
      await render();

      expect(fixture.componentInstance.state.sourcesStatus()).toBe('loading');
      expect(service.ask).not.toHaveBeenCalled();
    });

    it('reads the stored choice once per course, whatever the list goes through', async () => {
      localStorage.setItem('agent-chat-sources-unselected:c1', JSON.stringify(['d2']));
      const read = vi.spyOn(Storage.prototype, 'getItem');
      service.sourcesError.set(new HttpErrorResponse({ status: 403 }));
      service.sourcesStatus.set('error');
      await open();
      service.sourcesError.set(undefined);
      service.sourcesValue.set(sources);
      service.sourcesStatus.set('resolved');
      await render();

      const reads = read.mock.calls.filter(([key]) => key === 'agent-chat-sources-unselected:c1');
      read.mockRestore();
      expect(reads).toHaveLength(1);
      expect([...fixture.componentInstance.state.unselected()]).toEqual(['d2']);
    });

    it('leaves a 409 (the agent does not answer in the course) to the chat itself', async () => {
      localStorage.setItem('agent-chat-sources-unselected:c1', JSON.stringify(['d2']));
      service.sourcesError.set(
        new HttpErrorResponse({ status: 409, error: { code: 'LLM_AGENT_CHAT_UNAVAILABLE' } }),
      );
      service.sourcesStatus.set('error');
      await open();

      expect(fixture.componentInstance.state.sourcesStatus()).toBe('ready');
      expect(host.textContent).not.toContain('No pudimos cargar tus fuentes');
    });

    it('says the sources are loading, and stops waiting for them after a while', async () => {
      vi.useFakeTimers();
      try {
        service.sourcesStatus.set('loading');
        await open();
        expect(host.querySelector('generic-callout')?.textContent).toContain(
          'Cargando tus fuentes',
        );
        // The composer does not take a question it would drop.
        expect(host.querySelector<HTMLTextAreaElement>('textarea')?.disabled).toBe(true);

        vi.advanceTimersByTime(SOURCES_WAIT_MS);
        await render();
        expect(host.querySelector<HTMLTextAreaElement>('textarea')?.disabled).toBe(false);

        expect(fixture.componentInstance.state.sourcesStatus()).toBe('unavailable');
        expect(host.querySelector('generic-callout')?.textContent).toContain(
          'No pudimos cargar tus fuentes',
        );
      } finally {
        vi.useRealTimers();
      }
    });

    it('does not count a reload of the list as loading', async () => {
      await withSources();
      service.sourcesStatus.set('reloading');
      await render();

      expect(fixture.componentInstance.state.sourcesStatus()).toBe('ready');
      fixture.componentInstance.state.setDraft('Hola');
      expect(fixture.componentInstance.state.canSend()).toBe(true);
    });

    it('does not carry the choice to another course', async () => {
      await withSources();
      toggle().click();
      await render();
      await untick('colas.pdf');

      service.sourcesValue.set(undefined);
      fixture.componentRef.setInput('cohortId', 'c2');
      await render();

      expect(fixture.componentInstance.state.sources()).toEqual([]);
      expect(fixture.componentInstance.state.unselected().size).toBe(0);
      expect(fixture.componentInstance.sourcesOpen()).toBe(false);
    });
  });
});
