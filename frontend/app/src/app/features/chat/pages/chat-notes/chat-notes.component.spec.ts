import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { computed, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { Subject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericAvatar, GenericConfirmModal } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { I18nPort } from '../../../../core/i18n';
import { englishI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../core/models/problem-details.model';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { NotesSessionService } from '../../data-access/notes-session.service';
import { EphemeralNote, NotePerson } from '../../data-access/notes.models';
import { ChatNotesComponent } from './chat-notes.component';

const OWNER = '00000000-0000-4000-8000-000000000001';
const PEER = '00000000-0000-4000-8000-000000000002';
const COHORT = '00000000-0000-4000-8000-000000000003';
const note = (authorId = OWNER): EphemeralNote => ({
  id: 'note-' + authorId,
  authorId,
  text: 'A complete note 👩🏽‍💻',
  createdAt: '2026-10-21T12:00:00Z',
  expiresAt: '2026-10-22T12:00:00Z',
});

describe('ChatNotesComponent — actor-scoped HTTP integration', () => {
  let fixture: ComponentFixture<ChatNotesComponent>;
  let http: HttpTestingController;
  const user = signal({ id: OWNER, role: 'STUDENT', firstName: 'A', lastName: 'User' });
  const url = '/api/users/notes';

  beforeEach(() => {
    user.set({ id: OWNER, role: 'STUDENT', firstName: 'A', lastName: 'User' });
    TestBed.configureTestingModule({
      imports: [ChatNotesComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        { provide: AuthService, useValue: { currentUser: user } },
        { provide: TokenStoreService, useValue: { roles: computed(() => [user().role]) } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    try {
      http.verify({ ignoreCancelled: true });
    } finally {
      TestBed.resetTestingModule();
    }
  });

  it.each([
    ['STUDENT', 'STUDENT'],
    ['STUDENT', 'ADMIN'],
    ['ADMIN', 'STUDENT'],
    ['ADMIN', 'ADMIN'],
  ])(
    'does not reconfigure %s A inputs merely because authentication becomes %s B',
    async (from, to) => {
      user.update(value => ({ ...value, role: from }));
      fixture = TestBed.createComponent(ChatNotesComponent);
      fixture.componentRef.setInput('active', true);
      fixture.componentRef.setInput('visible', true);
      fixture.componentRef.setInput('cohortId', COHORT);
      fixture.componentRef.setInput('roster', [
        { userId: PEER, name: 'Previous peer', role: 'STUDENT' },
      ]);
      fixture.detectChanges();
      const previous = http.expectOne(request => request.url === url);
      user.update(value => ({ ...value, id: PEER, role: to }));
      fixture.detectChanges();
      TestBed.tick();
      expect(previous.cancelled).toBe(true);
      http.expectNone(request => request.url === url);
      expect(fixture.componentInstance.session.notes()).toEqual([]);

      // New scope inputs, not the authentication effect, authorize reconfiguration.
      fixture.componentRef.setInput('cohortId', OWNER);
      fixture.componentRef.setInput('roster', [
        { userId: COHORT, name: 'New peer', role: 'PROFESSOR' },
      ]);
      fixture.componentRef.setInput('roleFilter', 'PROFESSOR');
      fixture.detectChanges();
      TestBed.tick();
      const current = http.expectOne(request => request.url === url);
      expect(current.request.params.get('cohort_id')).toBe(to === 'ADMIN' ? null : OWNER);
      expect(current.request.params.get('peer_ids')).toBe(to === 'ADMIN' ? null : COHORT);
      expect(current.request.params.get('author_role')).toBe(to === 'ADMIN' ? 'PROFESSOR' : null);
      expect(() => previous.flush({ notes: [note()] })).toThrow(/cancelled/i);
      current.flush({
        notes: [],
        authors: [],
        nextCursor: null,
        serverTime: new Date().toISOString(),
        visibilityPartial: false,
      });
      await fixture.whenStable();
      fixture.detectChanges();
      http.expectNone(request => request.url === url);
    },
  );
});

describe('ChatNotesComponent interactions', () => {
  let fixture: ComponentFixture<ChatNotesComponent>;
  let element: HTMLElement;
  let component: ChatNotesComponent;
  let publication: Subject<EphemeralNote>;
  let deletion: Subject<void>;
  const user = signal({
    id: OWNER,
    firstName: 'Ana',
    lastName: 'Pérez',
    role: 'STUDENT',
    avatarUrl: '/auth-photo',
  });
  const notes = signal<readonly EphemeralNote[]>([]);
  const session = {
    notes,
    ownNoteKnown: signal(true),
    authors: signal<readonly NotePerson[]>([]),
    loading: signal(false),
    hasMore: signal(true),
    visibilityPartial: signal(false),
    readError: signal<string | null>(null),
    configure: vi.fn(),
    touch: vi.fn(),
    refresh: vi.fn(),
    loadMore: vi.fn(),
    publish: vi.fn(),
    remove: vi.fn(),
  };

  beforeEach(() => {
    vi.clearAllMocks();
    session.touch.mockReset();
    notes.set([]);
    session.authors.set([]);
    session.ownNoteKnown.set(true);
    session.loading.set(false);
    session.readError.set(null);
    user.set({
      id: OWNER,
      firstName: 'Ana',
      lastName: 'Pérez',
      role: 'STUDENT',
      avatarUrl: '/auth-photo',
    });
    publication = new Subject();
    deletion = new Subject();
    session.publish.mockReturnValue(publication);
    session.remove.mockReturnValue(deletion);
    TestBed.configureTestingModule({
      imports: [ChatNotesComponent],
      providers: [
        provideSpanishI18n(),
        { provide: AuthService, useValue: { currentUser: user } },
        {
          provide: TokenStoreService,
          useValue: { roles: computed(() => [user().role.toUpperCase()]) },
        },
      ],
    });
    TestBed.overrideComponent(ChatNotesComponent, {
      set: { providers: [{ provide: NotesSessionService, useValue: session }] },
    });
    fixture = TestBed.createComponent(ChatNotesComponent);
    element = fixture.nativeElement as HTMLElement;
    component = fixture.componentInstance;
    fixture.componentRef.setInput('active', true);
    fixture.componentRef.setInput('visible', true);
    fixture.componentRef.setInput('cohortId', COHORT);
    fixture.componentRef.setInput('roster', [{ userId: PEER, name: 'Lee Gómez', role: 'STUDENT' }]);
    fixture.detectChanges();
  });

  afterEach(() => vi.useRealTimers());

  async function setLanguage(lang: 'es' | 'en'): Promise<void> {
    const i18n = TestBed.inject(I18nPort);
    if (lang === 'en') {
      const english = englishI18n();
      vi.spyOn(i18n, 't').mockImplementation(english.t.bind(english));
    }
    await i18n.setLang(lang);
  }

  it('configures the selected roster and follows real close/reopen transitions without losing the draft', () => {
    expect(session.configure).toHaveBeenLastCalledWith(
      true,
      COHORT,
      [{ userId: PEER, name: 'Lee Gómez', role: 'STUDENT' }],
      'ALL',
    );
    component.select(OWNER);
    component.changeDraft('Unpublished');
    fixture.componentRef.setInput('active', false);
    fixture.componentRef.setInput('visible', false);
    fixture.detectChanges();
    expect(session.configure).toHaveBeenLastCalledWith(false, COHORT, expect.any(Array), 'ALL');
    expect(element.querySelector('section')).toBeNull();
    fixture.componentRef.setInput('active', true);
    fixture.componentRef.setInput('visible', true);
    fixture.detectChanges();
    expect(component.draft()).toBe('Unpublished');
    expect(component.editing()).toBe(true);
  });

  it('connects the strip paging action without changing the editor draft', () => {
    component.select(OWNER);
    component.changeDraft('Keep writing');
    fixture.detectChanges();
    element.querySelector<HTMLButtonElement>('[data-notes-more]')!.click();
    expect(session.loadMore).toHaveBeenCalledOnce();
    expect(component.draft()).toBe('Keep writing');
    expect(component.editing()).toBe(true);
  });

  it('focuses the kit editor and keeps valid draft and confirmed state after a typed mutation failure', async () => {
    component.select(OWNER);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(document.activeElement?.tagName).toBe('TEXTAREA');
    component.changeDraft('Draft 👩🏽‍💻');
    component.submit();
    expect(session.publish).toHaveBeenCalledWith('Draft 👩🏽‍💻');
    expect(component.pending()).toBe(true);
    publication.error(
      new ApiError(
        {
          type: 'https://tpi.utn.frc/errors/notes-unavailable',
          title: 'Technical detail',
          status: 503,
          detail: 'Redis hostname',
          instance: '/',
          requestId: 'r',
        },
        null,
        'Redis hostname',
      ),
    );
    fixture.detectChanges();
    expect(component.pending()).toBe(false);
    expect(component.draft()).toBe('Draft 👩🏽‍💻');
    expect(component.editing()).toBe(true);
    expect(element.textContent).toContain('Las notas no están disponibles');
    expect(element.textContent).not.toContain('Redis hostname');
  });

  it('prevents invalid or duplicate publication and clears the draft only after confirmation', () => {
    component.select(OWNER);
    component.changeDraft('x'.repeat(41));
    component.submit();
    expect(session.publish).not.toHaveBeenCalled();
    component.changeDraft('👩🏽‍💻'.repeat(40));
    component.submit();
    component.submit();
    expect(session.publish).toHaveBeenCalledTimes(1);
    expect(component.draft()).not.toBe('');
    publication.next(note());
    publication.complete();
    fixture.detectChanges();
    expect(component.draft()).toBe('');
    expect(component.editing()).toBe(false);
    expect(element.textContent).toContain('Tu nota se publicó');
  });

  it('discards immediately through close and reopens with confirmed text', () => {
    notes.set([note()]);
    component.select(OWNER);
    component.changeDraft('Keep me');
    component.closeEditor();
    fixture.detectChanges();
    expect(component.draft()).toBe('');
    expect(component.editing()).toBe(false);
    expect(component.selectedAuthorId()).toBeNull();
    expect(component.viewer()).toBeUndefined();
    expect(component.announcement()).toBeNull();
    expect(element.querySelector('generic-confirm-modal')).toBeNull();
    component.select(OWNER);
    expect(component.draft()).toBe(note().text);
  });

  function typeDraft(text: string): HTMLTextAreaElement {
    const textarea = element.querySelector('textarea')!;
    textarea.value = text;
    textarea.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
    return textarea;
  }

  function key(target: Element, key: string, options: KeyboardEventInit = {}): KeyboardEvent {
    const event = new KeyboardEvent('keydown', {
      key,
      bubbles: true,
      cancelable: true,
      ...options,
    });
    target.dispatchEvent(event);
    return event;
  }

  it('submits a new draft on plain Enter exactly once across keyboard and form submission while pending', () => {
    component.select(OWNER);
    fixture.detectChanges();
    const textarea = typeDraft('  Hello\n\nworld 👩🏽‍💻  ');
    expect(key(textarea, 'Enter').defaultPrevented).toBe(true);
    expect(session.publish).toHaveBeenCalledExactlyOnceWith('Hello world 👩🏽‍💻');
    key(textarea, 'Enter');
    element
      .querySelector('form')!
      .dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    expect(session.publish).toHaveBeenCalledTimes(1);
    expect(component.editing()).toBe(true);
    expect(component.draft()).not.toBe('');
  });

  it('updates the directly opened own note on plain Enter', () => {
    notes.set([note()]);
    fixture.detectChanges();
    element.querySelector<HTMLButtonElement>(`[data-note-author="${OWNER}"]`)!.click();
    fixture.detectChanges();
    expect(element.querySelector('textarea')?.value).toBe(note().text);
    const textarea = typeDraft('<b>Updated</b>\r\ntext');
    key(textarea, 'Enter');
    expect(session.publish).toHaveBeenCalledExactlyOnceWith('Updated text');
    expect(notes()[0].text).toBe(note().text);
  });

  it.each(
    Array.from({ length: 15 }, (_, index) => ({
      shiftKey: !!((index + 1) & 1),
      ctrlKey: !!((index + 1) & 2),
      metaKey: !!((index + 1) & 4),
      altKey: !!((index + 1) & 8),
    })),
  )('prevents modified Enter without publishing or inserting a newline (%j)', modifiers => {
    component.select(OWNER);
    fixture.detectChanges();
    const textarea = typeDraft('Single line');
    expect(key(textarea, 'Enter', modifiers).defaultPrevented).toBe(true);
    expect(session.publish).not.toHaveBeenCalled();
    expect(component.pending()).toBe(false);
    expect(component.draft()).toBe('Single line');
    expect(textarea.value).toBe('Single line');
  });

  it('normalizes an unchanged markup draft once for counter, validity and submission', () => {
    component.select(OWNER);
    fixture.detectChanges();
    const createElement = vi.spyOn(document, 'createElement');
    try {
      typeDraft('<b>Hello</b>\nworld');
      const parses = (): number =>
        createElement.mock.calls.filter(([tag]) => tag === 'template').length;
      expect(component.counter()).toBe('11/40');
      expect(component.validDraft()).toBe(true);
      expect(parses()).toBe(1);
      fixture.detectChanges();
      component.draftLength();
      component.validDraft();
      component.submit();
      expect(session.publish).toHaveBeenCalledExactlyOnceWith('Hello world');
      expect(parses()).toBe(1);
      publication.error(new Error('Retry allowed'));
      component.changeDraft('<i>Changed</i>');
      fixture.detectChanges();
      expect(component.counter()).toBe('7/40');
      expect(component.validDraft()).toBe(true);
      expect(parses()).toBe(2);
    } finally {
      createElement.mockRestore();
    }
  });

  it.each([
    ['  Hello\r\n\nworld  ', 'Hello world', 11, true],
    ['<b>e\u0301 👩🏽‍💻</b>', 'e\u0301 👩🏽‍💻', 3, true],
    ['<script>hidden()</script><div>Visible</div>', 'Visible', 7, true],
    ['2 < 3 and 5 > 4', '2 < 3 and 5 > 4', 15, true],
    ['<script>hidden()</script>', '', 0, false],
    ['👨‍👩‍👧‍👦'.repeat(40), '👨‍👩‍👧‍👦'.repeat(40), 40, true],
    ['e\u0301'.repeat(41), 'e\u0301'.repeat(41), 41, false],
    [' '.repeat(4096) + 'x', 'x', 1, false],
    ['<b>Good\u0000</b>', 'Good', 4, false],
  ] as const)(
    'uses the same effective content for counter, validity and payload (%s)',
    (raw, normalized, length, valid) => {
      component.select(OWNER);
      fixture.detectChanges();
      typeDraft(raw);
      expect(component.draftLength()).toBe(length);
      expect(component.counter()).toBe(`${length}/40`);
      expect(component.validDraft()).toBe(valid);
      component.submit();
      if (valid) expect(session.publish).toHaveBeenCalledExactlyOnceWith(normalized);
      else expect(session.publish).not.toHaveBeenCalled();
    },
  );

  it('does not submit composition Enter, legacy IME Enter, or keys outside the textarea', () => {
    component.select(OWNER);
    fixture.detectChanges();
    const textarea = typeDraft('日本語');
    expect(key(textarea, 'Enter', { isComposing: true }).defaultPrevented).toBe(false);
    expect(key(textarea, 'Enter', { keyCode: 229 }).defaultPrevented).toBe(false);
    textarea.dispatchEvent(new CompositionEvent('compositionstart', { bubbles: true }));
    key(textarea, 'Enter');
    textarea.dispatchEvent(new CompositionEvent('compositionend', { bubbles: true }));
    expect(key(element.querySelector('form')!, 'Enter').defaultPrevented).toBe(false);
    expect(key(element.querySelector('section')!, 'Enter').defaultPrevented).toBe(false);
    expect(session.publish).not.toHaveBeenCalled();
    key(textarea, 'Enter');
    expect(session.publish).toHaveBeenCalledExactlyOnceWith('日本語');
  });

  it('discards with Escape, shields parent Chat, clears selection and restores confirmed text', async () => {
    notes.set([note()]);
    component.select(OWNER);
    fixture.detectChanges();
    const textarea = typeDraft('Unsaved');
    const parentKey = vi.fn();
    element.addEventListener('keydown', parentKey);
    expect(key(textarea, 'Escape').defaultPrevented).toBe(true);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(parentKey).not.toHaveBeenCalled();
    expect(component.editing()).toBe(false);
    expect(component.draft()).toBe('');
    expect(component.selectedAuthorId()).toBeNull();
    expect(component.viewer()).toBeUndefined();
    expect(element.querySelector('form')).toBeNull();
    expect(element.querySelector('[role="status"]')?.textContent?.trim()).toBe('');
    expect(element.querySelector('generic-callout, generic-confirm-modal')).toBeNull();
    expect(document.activeElement?.getAttribute('data-note-author')).toBe(OWNER);
    component.select(OWNER);
    expect(component.draft()).toBe(note().text);
    element.removeEventListener('keydown', parentKey);
  });

  it('keeps an accepted publication pending when Escape or close is attempted', () => {
    component.select(OWNER);
    fixture.detectChanges();
    const textarea = typeDraft('Pending draft');
    key(textarea, 'Enter');
    const parentKey = vi.fn();
    element.addEventListener('keydown', parentKey);
    key(textarea, 'Escape');
    component.closeEditor();
    fixture.detectChanges();
    expect(parentKey).not.toHaveBeenCalled();
    expect(component.pending()).toBe(true);
    expect(component.editing()).toBe(true);
    expect(component.draft()).toBe('Pending draft');
    expect(element.querySelector<HTMLButtonElement>('form button[aria-label]')?.disabled).toBe(
      true,
    );
    publication.next(note());
    expect(component.editing()).toBe(false);
    element.removeEventListener('keydown', parentKey);
  });

  it.each(['es', 'en'] as const)(
    'shows only the effective counter and accessible invalid transitions (%s)',
    async lang => {
      await setLanguage(lang);
      component.select(OWNER);
      fixture.detectChanges();
      const textarea = element.querySelector('textarea')!;
      const footer = (): string =>
        element.querySelector('generic-textarea .foot')!.textContent.trim();
      expect(footer()).toBe('0/40');
      expect(textarea.getAttribute('aria-invalid')).not.toBe('true');
      expect(textarea.hasAttribute('maxlength')).toBe(false);
      key(textarea, 'Enter');
      fixture.detectChanges();
      expect(textarea.getAttribute('aria-invalid')).toBe('true');
      expect(footer()).toBe('0/40');
      expect(session.publish).not.toHaveBeenCalled();
      typeDraft('<b>' + '👨‍👩‍👧‍👦'.repeat(40) + '</b>');
      expect(footer()).toBe('40/40');
      expect(textarea.getAttribute('aria-invalid')).not.toBe('true');
      expect(element.querySelector<HTMLButtonElement>('[type="submit"]')?.disabled).toBe(false);
      typeDraft('a'.repeat(41));
      expect(footer()).toBe('41/40');
      expect(textarea.getAttribute('aria-invalid')).toBe('true');
      expect(element.querySelector<HTMLButtonElement>('[type="submit"]')?.disabled).toBe(true);
      key(textarea, 'Enter');
      expect(session.publish).not.toHaveBeenCalled();
      typeDraft('Corrected');
      expect(textarea.getAttribute('aria-invalid')).not.toBe('true');
      typeDraft(' ');
      expect(textarea.getAttribute('aria-invalid')).toBe('true');
      expect(footer()).toBe('0/40');
      expect(element.querySelector('generic-callout')).toBeNull();
      expect(element.textContent).not.toMatch(
        /emojis compuestos|combined emojis|sin etiquetas|without tags|Nueva nota|New note/,
      );
    },
  );

  it('renders complete peer text but not the name, and never owner mutation actions', () => {
    notes.set([note(PEER)]);
    component.select(PEER);
    fixture.detectChanges();
    expect(element.querySelector('[data-note-viewer]')?.textContent).toContain(
      'A complete note 👩🏽‍💻',
    );
    expect(element.querySelector('[data-note-viewer]')?.textContent).not.toContain('Lee Gómez');
    expect(element.querySelector('[data-note-delete]')).toBeNull();
    component.requestDelete();
    expect(session.remove).not.toHaveBeenCalled();
  });

  function peerTile(): HTMLButtonElement {
    return element.querySelector<HTMLButtonElement>(`[data-note-author="${PEER}"]`)!;
  }

  it.each(['x'.repeat(40), '👩🏽‍💻'.repeat(40), 'e\u0301'.repeat(40)])(
    'preserves all 40 graphemes in the viewer and the immediate two-activation Chat flow (%s)',
    text => {
      notes.set([{ ...note(PEER), text }]);
      fixture.detectChanges();
      const opened = vi.fn();
      component.openChat.subscribe(opened);
      const tile = peerTile();
      expect(tile.querySelector('.note-preview-text')?.textContent?.trim()).toBe(text);
      tile.click();
      fixture.detectChanges();
      expect(element.querySelector('[data-note-viewer] .note-full-text')?.textContent?.trim()).toBe(
        text,
      );
      expect(opened).not.toHaveBeenCalled();
      expect(tile.getAttribute('aria-expanded')).toBe('true');
      tile.click();
      expect(opened).toHaveBeenCalledExactlyOnceWith({
        userId: PEER,
        name: 'Lee Gómez',
        role: 'STUDENT',
      });
    },
  );

  it('reads immediately, retains tile focus and opens the same selected external note on its next activation', async () => {
    notes.set([note(PEER)]);
    fixture.detectChanges();
    const opened = vi.fn();
    component.openChat.subscribe(opened);
    const tile = peerTile();
    tile.focus();
    tile.dispatchEvent(new PointerEvent('click', { pointerType: 'mouse', detail: 1 }));
    expect(component.viewer()?.note?.id).toBe(note(PEER).id);
    expect(opened).not.toHaveBeenCalled();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(document.activeElement).toBe(tile);
    expect(tile.getAttribute('aria-expanded')).toBe('true');
    expect(tile.getAttribute('aria-controls')).toBe(component.detailsId);
    tile.click();
    expect(opened).toHaveBeenCalledExactlyOnceWith({
      userId: PEER,
      name: 'Lee Gómez',
      role: 'STUDENT',
    });
    expect(component.viewer()?.note?.text).toBe(note(PEER).text);
  });

  it('keeps selection across minutes and supports touch activation without an interval', () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-10-21T13:00:00Z'));
    notes.set([note(PEER)]);
    fixture.detectChanges();
    const opened = vi.fn();
    component.openChat.subscribe(opened);
    peerTile().dispatchEvent(new PointerEvent('click', { pointerType: 'touch' }));
    expect(component.viewer()?.note?.id).toBe(note(PEER).id);
    vi.setSystemTime(new Date('2026-10-21T13:30:00Z'));
    peerTile().dispatchEvent(new PointerEvent('click', { pointerType: 'touch' }));
    expect(opened).toHaveBeenCalledOnce();
  });

  it.each(['es', 'en'] as const)(
    'has only the discreet close control in an external viewer (%s)',
    async lang => {
      await setLanguage(lang);
      notes.set([note(PEER)]);
      component.select(PEER);
      fixture.detectChanges();
      const viewer = element.querySelector('[data-note-viewer]')!;
      expect(viewer.querySelectorAll('button')).toHaveLength(1);
      expect(viewer.querySelector('.note-actions')).toBeNull();
      expect(viewer.textContent).not.toMatch(/Abrir chat|Open chat/);
      expect(viewer.querySelector('[data-note-open-chat]')).toBeNull();
    },
  );

  it('selects a different author without Chat and preserves selection when more notes append', () => {
    const other = 'another-peer';
    fixture.componentRef.setInput('roster', [
      { userId: PEER, name: 'Lee Gómez', role: 'STUDENT' },
      { userId: other, name: 'Sam', role: 'STUDENT' },
    ]);
    notes.set([note(PEER), note(other)]);
    fixture.detectChanges();
    const opened = vi.fn();
    component.openChat.subscribe(opened);
    component.select(PEER);
    component.select(other);
    expect(component.viewer()?.authorId).toBe(other);
    expect(opened).not.toHaveBeenCalled();
    notes.update(value => [...value, note('later-page')]);
    fixture.detectChanges();
    component.select(other);
    expect(opened).toHaveBeenCalledExactlyOnceWith({ userId: other, name: 'Sam', role: 'STUDENT' });
  });

  it.each(['close', 'escape', 'hide', 'deactivate', 'cohort', 'filter', 'role', 'account'])(
    'resets external selection after %s so the next activation only reads',
    change => {
      notes.set([note(PEER)]);
      component.select(PEER);
      fixture.detectChanges();
      const opened = vi.fn();
      component.openChat.subscribe(opened);
      if (change === 'close') component.closeViewer();
      if (change === 'escape') component.dismiss();
      if (change === 'hide') fixture.componentRef.setInput('visible', false);
      if (change === 'deactivate') fixture.componentRef.setInput('active', false);
      if (change === 'cohort') fixture.componentRef.setInput('cohortId', 'next-cohort');
      if (change === 'filter') fixture.componentRef.setInput('roleFilter', 'STUDENT');
      if (change === 'role') user.update(value => ({ ...value, role: 'PROFESSOR' }));
      if (change === 'account') user.update(value => ({ ...value, id: 'next-account' }));
      fixture.detectChanges();
      expect(component.viewer()).toBeUndefined();
      fixture.componentRef.setInput('visible', true);
      fixture.componentRef.setInput('active', true);
      fixture.detectChanges();
      component.select(PEER);
      expect(component.viewer()?.note?.id).toBe(note(PEER).id);
      expect(opened).not.toHaveBeenCalled();
    },
  );

  it('reads a replacement as a new exact note before allowing Chat', () => {
    notes.set([note(PEER)]);
    component.select(PEER);
    const opened = vi.fn();
    component.openChat.subscribe(opened);
    notes.set([{ ...note(PEER), id: 'replacement', text: 'Changed note' }]);
    component.select(PEER);
    expect(opened).not.toHaveBeenCalled();
    expect(component.viewer()?.note?.id).toBe('replacement');
    component.select(PEER);
    expect(opened).toHaveBeenCalledOnce();
  });

  it.each(['expired', 'removed', 'missing-author', 'account-before-render', 'role-before-render'])(
    'refuses stale selected-note navigation after %s',
    change => {
      notes.set([note(PEER)]);
      component.select(PEER);
      const opened = vi.fn();
      component.openChat.subscribe(opened);
      if (change === 'expired') session.touch.mockImplementationOnce(() => notes.set([]));
      if (change === 'removed') notes.set([]);
      if (change === 'missing-author') fixture.componentRef.setInput('roster', []);
      if (change === 'account-before-render') user.update(value => ({ ...value, id: 'next' }));
      if (change === 'role-before-render') user.update(value => ({ ...value, role: 'ADMIN' }));
      component.select(PEER);
      expect(opened).not.toHaveBeenCalled();
    },
  );

  it('keeps the own editor and CRUD actions without ever emitting self Chat', () => {
    notes.set([note(), note(PEER)]);
    const opened = vi.fn();
    component.openChat.subscribe(opened);
    component.select(OWNER);
    component.select(OWNER);
    fixture.detectChanges();
    expect(component.viewer()?.own).toBe(true);
    expect(element.querySelector('[data-note-open-chat]')).toBeNull();
    expect(opened).not.toHaveBeenCalled();
    expect(element.querySelectorAll('.note-actions button')).toHaveLength(2);
  });

  it('deletes immediately from the native action without a confirmation and prevents repeated requests', () => {
    notes.set([note()]);
    component.select(OWNER);
    fixture.detectChanges();
    const button = element.querySelector<HTMLButtonElement>('[data-note-delete]')!;
    button.click();
    expect(session.remove).toHaveBeenCalledExactlyOnceWith(note().id);
    expect(component.pending()).toBe(true);
    fixture.detectChanges();
    expect(button.disabled).toBe(true);
    expect(element.querySelector('[role="alertdialog"]')).toBeNull();
    expect(fixture.debugElement.queryAll(By.directive(GenericConfirmModal))).toHaveLength(0);
    expect(element.textContent).not.toContain('¿Eliminar tu nota?');
    button.click();
    component.requestDelete();
    expect(session.remove).toHaveBeenCalledTimes(1);
    expect(notes()).toHaveLength(1);
    expect(element.querySelector('form textarea')).not.toBeNull();
  });

  it.each(['es', 'en'] as const)(
    'keeps confirmed state with a localized deletion error and retry (%s)',
    async lang => {
      await setLanguage(lang);
      notes.set([note()]);
      component.select(OWNER);
      component.requestDelete();
      expect(session.remove).toHaveBeenCalledExactlyOnceWith(note().id);
      deletion.error(new Error('Network detail'));
      fixture.detectChanges();
      expect(component.pending()).toBe(false);
      expect(notes()).toHaveLength(1);
      expect(element.querySelector('form textarea')).not.toBeNull();
      expect(component.mutationError()).toBe('chat.notes.errors.generic');
      expect(element.querySelector('generic-callout')?.textContent).toContain(
        lang === 'es' ? 'No pudimos completar' : 'We could not complete',
      );
      expect(element.textContent).not.toContain('Network detail');
      const retry = new Subject<void>();
      session.remove.mockReturnValue(retry);
      element.querySelector<HTMLButtonElement>('[data-note-delete]')!.click();
      expect(session.remove).toHaveBeenCalledTimes(2);
      expect(component.mutationError()).toBeNull();
      expect(component.pending()).toBe(true);
    },
  );

  it('R02: rechecks expiry before deleting and refuses an expired selection', () => {
    notes.set([note()]);
    component.select(OWNER);
    session.touch.mockImplementationOnce(() => notes.set([]));
    component.requestDelete();
    expect(session.touch).toHaveBeenCalled();
    expect(session.remove).not.toHaveBeenCalled();
    component.closeEditor();
    component.select(PEER);
    fixture.detectChanges();
    expect(element.querySelector('[data-note-viewer]')).toBeNull();
    expect(element.textContent).toContain('ya venció');
  });

  it('refuses a stale delete action after the selected note is replaced before rendering', () => {
    notes.set([note()]);
    component.select(OWNER);
    fixture.detectChanges();
    const staleButton = element.querySelector<HTMLButtonElement>('[data-note-delete]')!;
    notes.set([{ ...note(), id: 'newer-note', text: 'Replacement' }]);
    staleButton.click();
    expect(session.remove).not.toHaveBeenCalled();
    expect(notes()[0].id).toBe('newer-note');
    component.closeEditor();
    component.select(OWNER);
    fixture.detectChanges();
    element.querySelector<HTMLButtonElement>('[data-note-delete]')!.click();
    expect(session.remove).toHaveBeenCalledExactlyOnceWith('newer-note');
  });

  it('refuses an old own viewer action when authentication changes before rendering', () => {
    notes.set([note()]);
    component.select(OWNER);
    fixture.detectChanges();
    user.update(value => ({ ...value, id: PEER }));
    element.querySelector<HTMLButtonElement>('[data-note-delete]')!.click();
    expect(session.remove).not.toHaveBeenCalled();
  });

  it('replaces an existing note without lifecycle copy and restores tile focus after success', async () => {
    notes.set([note()]);
    component.select(OWNER);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(component.draft()).toBe(note().text);
    expect(element.textContent).not.toMatch(/24 horas|Vence el|2026-10|Cerrar nota/);
    expect(element.querySelectorAll('form [type="submit"]')).toHaveLength(1);
    component.changeDraft('Replacement');
    component.submit();
    notes.set([{ ...note(), id: 'replacement', text: 'Replacement' }]);
    publication.next(notes()[0]);
    publication.complete();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(element.querySelector('textarea')).toBeNull();
    expect(document.activeElement?.getAttribute('data-note-author')).toBe(OWNER);
    expect(element.textContent).toContain('Replacement');
  });

  it('opens the prefilled own editor immediately with update, delete and discreet close', async () => {
    notes.set([note()]);
    component.select(OWNER);
    fixture.detectChanges();
    await fixture.whenStable();
    const viewer = element.querySelector<HTMLElement>('form')!;
    expect(element.querySelector('[data-note-viewer]')).toBeNull();
    expect(element.querySelector('textarea')?.value).toBe(note().text);
    expect(document.activeElement?.tagName).toBe('TEXTAREA');
    expect(viewer.textContent).toContain('Actualizar nota');
    expect(viewer.textContent).not.toContain('Nueva nota');
    expect(viewer.textContent).toContain('Eliminar');
    expect(viewer.textContent).not.toMatch(/Vence|24 h|2026|Cerrar nota/);
    expect(viewer.querySelectorAll('.note-actions button')).toHaveLength(2);
    expect(viewer.querySelector('button[aria-label="Cerrar"]')).not.toBeNull();
    viewer.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(element.querySelector('form')).toBeNull();
    component.select(OWNER);
    fixture.detectChanges();
    element.querySelector<HTMLButtonElement>('form button[aria-label="Cerrar"]')!.click();
    fixture.detectChanges();
    expect(element.querySelector('form')).toBeNull();
  });

  it('filters admin external authors while retaining the personal note and draft through filter changes', () => {
    user.update(value => ({ ...value, role: 'ADMIN' }));
    session.authors.set([{ userId: PEER, name: 'Professor Lee', role: 'PROFESSOR' }]);
    notes.set([note(), note(PEER)]);
    fixture.componentRef.setInput('roleFilter', 'PROFESSOR');
    fixture.detectChanges();
    expect(session.configure).toHaveBeenLastCalledWith(
      true,
      COHORT,
      expect.any(Array),
      'PROFESSOR',
    );
    expect(component.tiles()[0].note).toEqual(note());
    expect(component.tiles()[1].name).toBe('Professor Lee');
    component.select(OWNER);
    component.changeDraft('Keep my draft');
    fixture.componentRef.setInput('roleFilter', 'ADMIN');
    fixture.detectChanges();
    expect(component.draft()).toBe('Keep my draft');
    expect(component.editing()).toBe(true);
    expect(session.configure).toHaveBeenLastCalledWith(true, COHORT, expect.any(Array), 'ADMIN');
    expect(component.tiles().map(tile => tile.authorId)).toEqual([OWNER]);
    expect(component.tiles()[0].note).toEqual(note());
  });

  it.each(['ALL', 'ADMIN', 'PROFESSOR', 'STUDENT'])(
    'keeps the ADMIN own tile, label and prefill consistent under %s',
    filter => {
      user.update(value => ({ ...value, role: 'ADMIN' }));
      session.authors.set([{ userId: PEER, name: 'Professor Lee', role: 'PROFESSOR' }]);
      notes.set([note(), note(PEER)]);
      fixture.componentRef.setInput('roleFilter', filter);
      fixture.detectChanges();
      const own = element.querySelector<HTMLButtonElement>(`[data-note-author="${OWNER}"]`)!;
      expect(component.tiles()[0].note).toEqual(note());
      expect(component.ownNote()).toEqual(note());
      expect(component.ownEmpty()).toBe(false);
      expect(own.querySelector('.note-placeholder')).toBeNull();
      expect(own.querySelector('.note-preview')?.textContent).toContain(note().text);
      expect(own.getAttribute('aria-label')).toBe(
        TestBed.inject(I18nPort).t('chat.notes.viewLabel', { name: 'Ana Pérez' }),
      );
      expect(
        component
          .tiles()
          .slice(1)
          .map(tile => tile.authorId),
      ).toEqual(['ALL', 'PROFESSOR'].includes(filter) ? [PEER] : []);
      own.click();
      fixture.detectChanges();
      expect(element.querySelector('textarea')?.value).toBe(note().text);
      expect(element.querySelector('form')?.textContent).toContain('Actualizar nota');
      expect(component.deletableNote()).toEqual(note());
    },
  );

  it.each([false, true])(
    'creates or replaces a personal ADMIN note under a PROFESSOR filter (existing=%s)',
    existing => {
      user.update(value => ({ ...value, role: 'ADMIN' }));
      notes.set(existing ? [note()] : []);
      fixture.componentRef.setInput('roleFilter', 'PROFESSOR');
      fixture.detectChanges();
      const own = (): HTMLButtonElement =>
        element.querySelector<HTMLButtonElement>(`[data-note-author="${OWNER}"]`)!;
      expect(component.ownEmpty()).toBe(!existing);
      expect(own().querySelector('.note-placeholder') !== null).toBe(!existing);
      expect(own().getAttribute('aria-label')).toBe(
        TestBed.inject(I18nPort).t(existing ? 'chat.notes.viewLabel' : 'chat.notes.createLabel', {
          name: 'Ana Pérez',
        }),
      );
      own().click();
      fixture.detectChanges();
      expect(element.querySelector('textarea')?.value).toBe(existing ? note().text : '');
      typeDraft('Personal update');
      key(element.querySelector('textarea')!, 'Enter');
      expect(session.publish).toHaveBeenCalledExactlyOnceWith('Personal update');
      const confirmed = { ...note(), id: 'confirmed', text: 'Personal update' };
      notes.set([confirmed]);
      publication.next(confirmed);
      publication.complete();
      fixture.detectChanges();
      expect(component.tiles()[0].note).toEqual(confirmed);
      expect(own().querySelector('.note-placeholder')).toBeNull();
      expect(own().querySelector('.note-preview')?.textContent).toContain('Personal update');
      expect(component.ownEmpty()).toBe(false);
    },
  );

  it('filters academic peer tiles immediately while retaining the own tile first', () => {
    const professor = '00000000-0000-4000-8000-000000000004';
    fixture.componentRef.setInput('roster', [
      { userId: PEER, name: 'Lee', role: 'STUDENT' },
      { userId: professor, name: 'Professor', role: 'PROFESSOR' },
    ]);
    notes.set([note(), note(PEER), note(professor)]);
    fixture.componentRef.setInput('roleFilter', 'PROFESSOR');
    fixture.detectChanges();
    expect(component.tiles().map(tile => tile.authorId)).toEqual([OWNER, professor]);
    fixture.componentRef.setInput('roleFilter', 'STUDENT');
    fixture.detectChanges();
    expect(component.tiles().map(tile => tile.authorId)).toEqual([OWNER, PEER]);
    fixture.componentRef.setInput('roleFilter', 'ALL');
    fixture.detectChanges();
    expect(component.tiles().map(tile => tile.authorId)).toEqual([OWNER, PEER, professor]);
  });

  it.each(['es', 'en'] as const)(
    'quietly restores the empty own tile and its focus after deletion (%s)',
    async lang => {
      await setLanguage(lang);
      notes.set([note()]);
      component.select(OWNER);
      component.requestDelete();
      expect(component.pending()).toBe(true);
      expect(notes()).toHaveLength(1);
      notes.set([]);
      deletion.next();
      deletion.complete();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(component.pending()).toBe(false);
      expect(element.querySelector('[data-note-viewer]')).toBeNull();
      expect(
        element.querySelector(`[data-note-author="${OWNER}"] .note-preview`)?.textContent?.trim(),
      ).toBe(lang === 'es' ? 'Tu nota...' : 'Your note...');
      expect(element.querySelector('.note-placeholder')).not.toBeNull();
      expect(element.textContent).not.toMatch(
        /Tu nota se eliminó|Your note was deleted|eliminada correctamente|chat\.notes\.deleted/,
      );
      expect(element.querySelector('generic-callout')).toBeNull();
      expect(element.querySelector('[role="status"]')?.textContent?.trim()).toBe('');
      expect(element.querySelector('[role="status"]')?.getAttribute('aria-live')).toBe('polite');
      expect(component.announcement()).toBeNull();
      expect(document.activeElement?.getAttribute('data-note-author')).toBe(OWNER);
    },
  );

  it('replaces the clickable placeholder with active content after publishing', () => {
    const own = (): HTMLButtonElement =>
      element.querySelector<HTMLButtonElement>(`[data-note-author="${OWNER}"]`)!;
    expect(own().querySelector('.note-placeholder')).not.toBeNull();
    own().click();
    expect(component.editing()).toBe(true);
    component.changeDraft('Published content');
    component.submit();
    const published = { ...note(), text: 'Published content' };
    notes.set([published]);
    publication.next(published);
    publication.complete();
    fixture.detectChanges();
    expect(own().querySelector('.note-placeholder')).toBeNull();
    expect(own().querySelector('.note-preview')?.textContent).toContain('Published content');
    expect(own().textContent).not.toContain('Tu nota...');
    expect(element.textContent).toContain('Tu nota se publicó');
  });

  it.each(['loading', 'error'])(
    'does not present an unknown own note as confirmed absence during %s',
    state => {
      session.ownNoteKnown.set(false);
      session.loading.set(state === 'loading');
      session.readError.set(state === 'error' ? 'chat.notes.errors.unavailable' : null);
      fixture.detectChanges();
      const own = element.querySelector(`[data-note-author="${OWNER}"]`)!;
      expect(own.querySelector('.note-placeholder')).toBeNull();
      expect(own.querySelector('.note-preview')?.textContent?.trim()).toBe('');
      if (state === 'error')
        expect(element.textContent).toContain('Las notas no están disponibles');
      else expect(element.querySelector('ul')?.getAttribute('aria-busy')).toBe('true');
    },
  );

  it.each(['success', 'error'])(
    'ignores the previous account deletion %s while the new account is editing',
    result => {
      notes.set([note()]);
      component.select(OWNER);
      component.requestDelete();
      expect(session.remove).toHaveBeenCalledOnce();
      user.update(value => ({ ...value, id: PEER }));
      notes.set([]);
      fixture.detectChanges();
      component.select(PEER);
      component.changeDraft('New account draft');
      if (result === 'success') {
        deletion.next();
        deletion.complete();
      } else deletion.error(new Error('Old account failure'));
      fixture.detectChanges();
      expect(component.draft()).toBe('New account draft');
      expect(component.editing()).toBe(true);
      expect(component.pending()).toBe(false);
      expect(component.mutationError()).toBeNull();
      expect(component.announcement()).toBeNull();
    },
  );

  it('renders the backend professor identity for a lowercase admin with no selected cohort or roster', () => {
    user.update(value => ({ ...value, role: 'admin' }));
    fixture.componentRef.setInput('cohortId', null);
    fixture.componentRef.setInput('roster', []);
    fixture.componentRef.setInput('roleFilter', 'PROFESSOR');
    session.authors.set([{ userId: PEER, name: 'Docente Ejemplo', role: 'PROFESSOR' }]);
    notes.set([note(), note(PEER)]);
    fixture.detectChanges();
    expect(component.tiles()[0].note).toEqual(note());
    expect(component.tiles()[1].name).toBe('Docente Ejemplo');
    expect(
      element.querySelector(`[data-note-author="${PEER}"]`)?.getAttribute('aria-label'),
    ).toContain('Docente Ejemplo');
    component.select(PEER);
    fixture.detectChanges();
    expect(element.querySelector('[data-note-viewer]')?.textContent).toContain(note(PEER).text);
  });

  it('retains the unpublished editor on panel hide without obsolete confirmations', () => {
    component.select(OWNER);
    component.changeDraft('Keep me');
    fixture.componentRef.setInput('visible', false);
    fixture.detectChanges();
    expect(component.draft()).toBe('Keep me');
    expect(element.querySelector('generic-confirm-modal')).toBeNull();
  });

  it('R04: uses auth avatar and kit initials after the same profile loses its avatar, without profile loading', () => {
    let avatar = fixture.debugElement.query(By.directive(GenericAvatar))
      .componentInstance as GenericAvatar;
    expect(avatar.src()).toBe('/auth-photo');
    expect(avatar.name()).toBe('Ana Pérez');
    user.update(value => ({ ...value, avatarUrl: '' }));
    fixture.detectChanges();
    avatar = fixture.debugElement.query(By.directive(GenericAvatar))
      .componentInstance as GenericAvatar;
    expect(avatar.src()).toBeUndefined();
    expect(avatar.initials()).toBe('AP');
  });

  it('clears drafts at account boundaries and ignores an old account mutation completion', () => {
    component.select(OWNER);
    component.changeDraft('Private draft');
    component.submit();
    user.update(value => ({ ...value, id: PEER }));
    fixture.detectChanges();
    expect(component.draft()).toBe('');
    expect(component.editing()).toBe(false);
    component.select(PEER);
    component.changeDraft('New account draft');
    publication.next(note());
    publication.complete();
    expect(component.draft()).toBe('New account draft');
  });
});
