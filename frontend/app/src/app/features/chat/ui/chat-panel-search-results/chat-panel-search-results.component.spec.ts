import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by the test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { PanelSearchResult } from '../../data-access/chat-panel.models';
import { ChatPanelSearchResultsComponent } from './chat-panel-search-results.component';

const RESULTS: readonly PanelSearchResult[] = [
  {
    userId: 'ana',
    name: 'Ana Gómez',
    legajo: '100',
    role: 'STUDENT',
    kind: 'STUDENT_PAIR',
    access: 'OPEN',
    existingConversationId: null,
  },
  {
    userId: 'luis',
    name: 'Luis Paz',
    legajo: null,
    role: 'PROFESSOR',
    kind: 'STUDENT_TEACHER',
    access: 'OPEN',
    existingConversationId: 'conv-1',
  },
];

describe('ChatPanelSearchResultsComponent', () => {
  let fixture: ComponentFixture<ChatPanelSearchResultsComponent>;
  let element: HTMLElement;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ChatPanelSearchResultsComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ChatPanelSearchResultsComponent);
    element = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('results', RESULTS);
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
  });

  function rows(): readonly HTMLButtonElement[] {
    return Array.from(element.querySelectorAll<HTMLButtonElement>('.search-item'));
  }

  function hints(): readonly HTMLElement[] {
    return Array.from(element.querySelectorAll<HTMLElement>('.search-hint'));
  }

  it('renders one row per result with the name and a screen-reader role', () => {
    expect(rows()).toHaveLength(2);
    expect(rows()[0].querySelector('.search-name')?.textContent?.trim()).toBe('Ana Gómez');
    expect(rows()[0].querySelector('.visually-hidden')?.textContent?.trim()).toBe('Alumno');
    expect(rows()[1].querySelector('.search-name')?.textContent?.trim()).toBe('Luis Paz');
  });

  it('marks a professor with a colour cue and a screen-reader role', () => {
    const professor = rows()[1];

    expect(professor.querySelector('.search-name-professor')?.textContent?.trim()).toBe('Luis Paz');
    expect(professor.querySelector('.visually-hidden')?.textContent?.trim()).toBe('Docente');
  });

  it('disables every row and ignores clicks while a conversation is being opened', () => {
    const emitted = vi.fn();
    fixture.componentInstance.personSelect.subscribe(emitted);
    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();

    expect(rows().every(row => row.disabled)).toBe(true);
    rows()[0].click();
    expect(emitted).not.toHaveBeenCalled();
  });

  it('hides the avatar from assistive technology because the name is already read', () => {
    const avatars = Array.from(element.querySelectorAll('.search-item generic-avatar'));

    expect(avatars).toHaveLength(2);
    expect(avatars.every(avatar => avatar.getAttribute('aria-hidden') === 'true')).toBe(true);
  });

  it('announces the number of results in a polite live region', () => {
    const live = element.querySelector('[aria-live="polite"]');

    expect(live?.textContent).toContain('Resultados: 2');
  });

  it('invites to start a chat when the person has no room yet', () => {
    expect(hints()).toHaveLength(2);
    expect(hints()[0].textContent).toContain('Iniciar chat');
  });

  it('names the existing chat when the person already has a room', () => {
    expect(hints()[1].textContent).toContain('Ya tenés un chat');
  });

  it('says a request is pending, ahead of the existing chat', () => {
    fixture.componentRef.setInput('results', [
      { ...RESULTS[1], requestStatus: 'PENDING' as const },
    ]);
    fixture.detectChanges();

    expect(hints()[0].textContent).toContain('Pendiente');
    expect(hints()[0].textContent).not.toContain('Ya tenés un chat');
  });

  it('says a request waits for the caller instead of inviting to start a chat', () => {
    fixture.componentRef.setInput('results', [
      { ...RESULTS[0], incomingRequestFolder: 'INBOX' as const },
    ]);
    fixture.detectChanges();

    expect(hints()[0].textContent).toContain('Tenés una solicitud');
    expect(hints()[0].textContent).not.toContain('Iniciar chat');
  });

  it('says a request was declined', () => {
    fixture.componentRef.setInput('results', [
      { ...RESULTS[1], requestStatus: 'DECLINED' as const },
    ]);
    fixture.detectChanges();

    expect(hints()[0].textContent).toContain('Rechazada');
  });

  it('keeps the existing chat hint once a request was accepted', () => {
    fixture.componentRef.setInput('results', [
      { ...RESULTS[1], requestStatus: 'ACCEPTED' as const },
    ]);
    fixture.detectChanges();

    expect(hints()[0].textContent).toContain('Ya tenés un chat');
  });

  it('marks a closed room as read-only, ahead of the existing chat', () => {
    fixture.componentRef.setInput('results', [{ ...RESULTS[1], access: 'CLOSED' as const }]);
    fixture.detectChanges();

    expect(hints()[0].textContent).toContain('Solo lectura');
    expect(hints()[0].textContent).not.toContain('Ya tenés un chat');
  });

  it('emits the selected row when it is clicked', () => {
    const emitted = vi.fn();
    fixture.componentInstance.personSelect.subscribe(emitted);

    rows()[1].click();
    fixture.detectChanges();

    expect(emitted).toHaveBeenCalledWith(RESULTS[1]);
  });

  it('shows a polite loading skeleton and no rows while the search loads', () => {
    fixture.componentRef.setInput('loading', true);
    fixture.detectChanges();

    expect(element.querySelector('[role="status"]')?.textContent).toContain(
      'Cargando conversaciones',
    );
    expect(element.querySelector('generic-skeleton')).not.toBeNull();
    expect(element.querySelector('generic-spinner')).toBeNull();
    expect(rows()).toHaveLength(0);
  });

  it('shows the empty state when nobody matches and the search is not loading', () => {
    fixture.componentRef.setInput('results', []);
    fixture.detectChanges();

    expect(element.querySelector('generic-empty-state')).not.toBeNull();
    expect(rows()).toHaveLength(0);
  });
});
