import '@angular/compiler';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PanelRow } from '../../data-access/chat-panel.logic';
import { ChatPeopleNamesService } from '../../data-access/chat-people-names.service';
import type { PanelPersonRow } from '../../data-access/chat-panel.models';
import type { PresenceStatus } from '../../data-access/presence.models';
import { ChatPanelListComponent } from './chat-panel-list.component';

const INDIVIDUAL_ROWS: readonly PanelRow[] = [
  {
    key: 'direct:1',
    target: { kind: 'direct', conversationId: '1' },
    title: 'Ana Pérez',
    peerId: 'u-ana',
    isGroup: false,
    isProfessor: false,
    memberCount: null,
    unread: 0,
    muted: true,
  },
  {
    key: 'direct:2',
    target: { kind: 'direct', conversationId: '2' },
    title: 'Bruno Gómez',
    peerId: 'u-bruno',
    isGroup: false,
    isProfessor: true,
    memberCount: null,
    unread: 3,
    muted: false,
  },
];

const GROUP_ROWS: readonly PanelRow[] = [
  {
    key: 'course:1',
    target: { kind: 'course', courseId: '1' },
    title: null,
    peerId: null,
    isGroup: true,
    isProfessor: false,
    memberCount: 5,
    unread: 2,
    muted: false,
  },
];

function person(userId: string, name: string, courseId: string, courseTag: string): PanelPersonRow {
  return {
    userId,
    name,
    legajo: null,
    role: 'STUDENT',
    kind: 'STUDENT_PAIR',
    access: 'OPEN',
    existingConversationId: null,
    unread: 0,
    muted: false,
    courseId,
    courseTag,
  };
}

describe('ChatPanelListComponent', () => {
  let fixture: ComponentFixture<ChatPanelListComponent>;
  let element: HTMLElement;
  let directoryNames: ReturnType<typeof signal<ReadonlyMap<string, string>>>;
  let askedNames: string[];

  beforeEach(async () => {
    directoryNames = signal<ReadonlyMap<string, string>>(new Map());
    askedNames = [];
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ChatPanelListComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: ChatPeopleNamesService,
          useValue: {
            request: (ids: Iterable<string>): number => askedNames.push(...ids),
            nameOf: (id: string): string | null => directoryNames().get(id) ?? null,
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ChatPanelListComponent);
    element = fixture.nativeElement as HTMLElement;
    applyDefaults();
  });

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
  });

  function applyDefaults(): void {
    fixture.componentRef.setInput('tab', 'individual');
    fixture.componentRef.setInput('individualRows', INDIVIDUAL_ROWS);
    fixture.componentRef.setInput('groupRows', GROUP_ROWS);
    fixture.componentRef.setInput('status', 'ready');
    fixture.detectChanges();
  }

  function items(): readonly HTMLButtonElement[] {
    return Array.from(element.querySelectorAll<HTMLButtonElement>('.conv-item'));
  }

  it('heads the list with the active contacts and how many of the people listed are online', () => {
    fixture.componentRef.setInput('directory', [
      person('u-ana', 'Ana Pérez', 'c-1', 'PIV'),
      person('u-ana', 'Ana Pérez', 'c-2', 'AS'),
      person('u-bruno', 'Bruno Gómez', 'c-1', 'PIV'),
    ]);
    fixture.componentRef.setInput('presence', new Map([['u-ana', 'ONLINE']]));
    fixture.detectChanges();

    expect(element.querySelector('.list-heading-label')?.textContent?.trim()).toBe(
      'Contactos activos',
    );
    expect(element.querySelector('.list-heading-online')?.textContent?.trim()).toBe('1 online');
  });

  describe('online count without a directory', () => {
    function onlineText(): string | undefined {
      return element.querySelector('.list-heading-online')?.textContent?.trim();
    }

    it('counts the online counterparts of the direct conversations', () => {
      fixture.componentRef.setInput(
        'presence',
        new Map([
          ['u-ana', 'ONLINE'],
          ['u-bruno', 'ONLINE'],
        ]),
      );
      fixture.detectChanges();

      expect(onlineText()).toBe('2 online');
    });

    it('counts a person with several conversations once and skips offline and unknown people', () => {
      fixture.componentRef.setInput('individualRows', [
        ...INDIVIDUAL_ROWS,
        { ...INDIVIDUAL_ROWS[0], key: 'direct:3', target: { kind: 'direct', conversationId: '3' } },
      ]);
      fixture.componentRef.setInput(
        'presence',
        new Map([
          ['u-ana', 'ONLINE'],
          ['u-bruno', 'OFFLINE'],
        ]),
      );
      fixture.detectChanges();

      expect(onlineText()).toBe('1 online');
    });

    it('keeps the count on the group tab and never counts group rows', () => {
      fixture.componentRef.setInput('tab', 'group');
      fixture.componentRef.setInput('presence', new Map([['u-ana', 'ONLINE']]));
      fixture.detectChanges();

      expect(onlineText()).toBe('1 online');
    });

    it('shows 0 while nobody listed is online', () => {
      fixture.componentRef.setInput('presence', new Map([['u-someone-else', 'ONLINE']]));
      fixture.detectChanges();

      expect(onlineText()).toBe('0 online');
    });
  });

  it('tags each person with the course they were listed under', () => {
    fixture.componentRef.setInput('directory', [
      person('u-ana', 'Ana Pérez', 'c-1', 'PIV'),
      person('u-ana', 'Ana Pérez', 'c-2', 'AS'),
    ]);
    fixture.detectChanges();

    const chips = Array.from(element.querySelectorAll('.conv-course')).map(chip =>
      chip.textContent?.trim(),
    );
    expect(chips).toEqual(['PIV', 'AS']);
    expect(items()[0].querySelector('.conv-sub')?.textContent?.trim()).toBe('Alumno');
  });

  it('lists one row per conversation and no group row in the individual tab', () => {
    expect(items().length).toBe(2);
  });

  it('marks a request the other person declined, not as waiting', () => {
    fixture.componentRef.setInput('individualRows', [
      { ...INDIVIDUAL_ROWS[0], title: 'Bruno Alumno', requestStatus: 'DECLINED' },
      INDIVIDUAL_ROWS[1],
    ]);
    fixture.detectChanges();

    expect(element.querySelectorAll('.conv-pending')).toHaveLength(0);
    const marks = element.querySelectorAll('.conv-declined');
    expect(marks).toHaveLength(1);
    expect(marks[0].textContent?.trim()).toBe('Rechazada');
  });

  it('marks the rooms still waiting for the other person to accept', () => {
    fixture.componentRef.setInput('individualRows', [
      { ...INDIVIDUAL_ROWS[0], title: 'Bruno Alumno', requestStatus: 'PENDING' },
      INDIVIDUAL_ROWS[1],
    ]);
    fixture.detectChanges();

    const marks = element.querySelectorAll('.conv-pending');
    expect(marks).toHaveLength(1);
    expect(marks[0].textContent?.trim()).toBe('Pendiente');
    expect(items()[0].textContent).toContain('Bruno Alumno');
  });

  it('hides the avatar from assistive technology because the name is already read', () => {
    const avatars = Array.from(element.querySelectorAll('.conv-item generic-avatar'));

    expect(avatars.length).toBeGreaterThan(0);
    expect(avatars.every(avatar => avatar.getAttribute('aria-hidden') === 'true')).toBe(true);
  });

  it('emits the clicked row', () => {
    const emitted = vi.fn();
    fixture.componentInstance.rowSelect.subscribe(emitted);

    items()[1].click();
    fixture.detectChanges();

    expect(emitted).toHaveBeenCalledWith(INDIVIDUAL_ROWS[1]);
  });

  it('gives the unread badge an accessible text and omits it when nothing is unread', () => {
    expect(items()[1].querySelector('.conv-unread-text')?.textContent?.trim()).toBe('3 sin leer');
    expect(items()[0].querySelector('.conv-unread-text')).toBeNull();
  });

  it('marks a silenced room with text, not with a colour or an icon alone', () => {
    const indicator = items()[0].querySelector('.conv-muted');

    expect(indicator).not.toBeNull();
    expect(indicator?.textContent?.trim()).toBe('Silenciado');
    expect(items()[1].querySelector('.conv-muted')).toBeNull();
  });

  it('marks a professor row with colour and a screen-reader role', () => {
    expect(items()[1].classList.contains('conv-item-professor')).toBe(true);
    expect(items()[0].classList.contains('conv-item-professor')).toBe(false);
    expect(items()[1].querySelector('.conv-name')?.textContent?.trim()).toBe('Bruno Gómez');
    expect(items()[1].querySelector('.conv-sub')?.textContent?.trim()).toBe('Docente');
    expect(items()[0].querySelector('.conv-sub')).toBeNull();
  });

  it('shows the member count on a group row', () => {
    fixture.componentRef.setInput('tab', 'group');
    fixture.detectChanges();

    expect(element.textContent).toContain('5 miembros');
    expect(items().length).toBe(1);
  });

  it('names a group by its own title and tags it with its course', () => {
    fixture.componentRef.setInput('tab', 'group');
    fixture.componentRef.setInput('groupRows', [
      { ...GROUP_ROWS[0], title: 'Programación IV', courseTag: 'PIV' },
    ]);
    fixture.detectChanges();

    expect(items()[0].querySelector('.conv-name')?.textContent?.trim()).toBe('Programación IV');
    expect(items()[0].querySelector('.conv-course')?.textContent?.trim()).toBe('PIV');
  });

  it('marks unread rows with the highlighted class', () => {
    expect(items()[0].classList.contains('conv-item-unread')).toBe(false);
    expect(items()[1].classList.contains('conv-item-unread')).toBe(true);
  });

  it('shows a polite loading skeleton and no rows while loading', () => {
    fixture.componentRef.setInput('status', 'loading');
    fixture.detectChanges();

    expect(element.querySelector('[role="status"]')?.textContent).toContain(
      'Cargando conversaciones',
    );
    expect(element.querySelector('generic-skeleton')).not.toBeNull();
    expect(element.querySelector('generic-spinner')).toBeNull();
    expect(items().length).toBe(0);
  });

  it('says some courses could not be read while still listing the rest, and emits retry', () => {
    fixture.componentRef.setInput('status', 'ready');
    fixture.componentRef.setInput('partial', true);
    fixture.detectChanges();

    const retry = vi.fn();
    fixture.componentInstance.retry.subscribe(retry);

    expect(element.textContent).toContain('No pudimos leer algunos cursos');
    Array.from(element.querySelectorAll<HTMLButtonElement>('.list-partial button'))
      .find(button => button.textContent?.includes('Reintentar'))
      ?.click();

    expect(retry).toHaveBeenCalledTimes(1);
  });

  it('says nothing about missing courses when every one was read', () => {
    fixture.componentRef.setInput('status', 'ready');
    fixture.detectChanges();

    expect(element.textContent).not.toContain('No pudimos leer algunos cursos');
  });

  it('shows the error callout and emits retry', () => {
    fixture.componentRef.setInput('status', 'error');
    fixture.detectChanges();

    const retry = vi.fn();
    fixture.componentInstance.retry.subscribe(retry);

    expect(element.querySelector('.tpi-alert')).not.toBeNull();
    expect(element.textContent).toContain('No pudimos cargar tus chats');

    Array.from(element.querySelectorAll<HTMLButtonElement>('button'))
      .find(button => button.textContent?.includes('Reintentar'))
      ?.click();

    expect(retry).toHaveBeenCalled();
  });

  it('shows the tab-specific empty state when there are no rows', () => {
    fixture.componentRef.setInput('individualRows', []);
    fixture.detectChanges();
    expect(element.textContent).toContain('No tenés conversaciones');

    fixture.componentRef.setInput('tab', 'group');
    fixture.componentRef.setInput('groupRows', []);
    fixture.detectChanges();
    expect(element.textContent).toContain('Todavía no hay sala grupal');
  });

  it('falls back to the unknown-person copy when the counterpart name is missing', () => {
    fixture.componentRef.setInput('individualRows', [
      {
        key: 'direct:9',
        target: { kind: 'direct', conversationId: '9' },
        title: null,
        peerId: null,
        isGroup: false,
        isProfessor: false,
        memberCount: null,
        unread: 0,
        muted: false,
      },
    ]);
    fixture.detectChanges();

    expect(items()[0].textContent).toContain('Persona');
  });

  it('names an untitled direct row from the chat directory', () => {
    fixture.componentRef.setInput('individualRows', [
      { ...INDIVIDUAL_ROWS[0], key: 'direct:7', title: null, peerId: 'u-teacher' },
    ]);
    fixture.detectChanges();

    expect(askedNames).toEqual(['u-teacher']);
    expect(items()[0].textContent).toContain('Persona');

    directoryNames.set(new Map([['u-teacher', 'Profesor 1 Demo']]));
    fixture.detectChanges();

    expect(items()[0].textContent).toContain('Profesor 1 Demo');
  });

  // ── Presence (HU3/18 T07) ──────────────────────────────────────────────────

  describe('presence', () => {
    function withPresence(entries: readonly [string, PresenceStatus][]): void {
      fixture.componentRef.setInput('presence', new Map(entries));
      fixture.detectChanges();
    }

    function dots(): readonly Element[] {
      return Array.from(element.querySelectorAll('app-presence-dot .presence'));
    }

    it('shows a dot next to a person who is online', () => {
      withPresence([['u-ana', 'ONLINE']]);

      const dot = items()[0].querySelector('app-presence-dot .presence');
      expect(dot).not.toBeNull();
      expect(dot?.classList.contains('presence-online')).toBe(true);
    });

    it('states "En línea" in text next to the name, not only a colour', () => {
      withPresence([['u-ana', 'ONLINE']]);

      expect(items()[0].textContent).toContain('En línea');
    });

    it('shows the offline state for a person who is offline', () => {
      withPresence([['u-ana', 'OFFLINE']]);

      const dot = items()[0].querySelector('app-presence-dot .presence');
      expect(dot?.classList.contains('presence-offline')).toBe(true);
      expect(items()[0].textContent).toContain('Desconectado');
    });

    it('shows NO indicator for a person whose presence is UNKNOWN', () => {
      withPresence([['u-ana', 'UNKNOWN']]);

      expect(items()[0].querySelector('app-presence-dot .presence')).toBeNull();
    });

    it('shows no indicator at all while nothing is known, so an outage draws no grey dots', () => {
      withPresence([]);

      expect(dots()).toHaveLength(0);
      expect(element.textContent).not.toContain('Desconectado');
    });

    it('leaves a person the backend omitted without an indicator', () => {
      withPresence([['u-ana', 'ONLINE']]);

      expect(items()[1].querySelector('app-presence-dot .presence')).toBeNull();
    });

    it('never shows a presence dot on the group room row', () => {
      fixture.componentRef.setInput('tab', 'group');
      withPresence([['u-ana', 'ONLINE']]);

      expect(element.querySelector('app-presence-dot')).toBeNull();
    });
  });
});
