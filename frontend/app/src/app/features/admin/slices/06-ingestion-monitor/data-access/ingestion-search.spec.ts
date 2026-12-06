import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { I18nPort } from '../../../../../core/i18n';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { sourceOverview } from '../testing/ingestion-monitor.testing';

import { NO_SEARCH } from './ingestion-monitor.model';
import { debouncedText, resolveIngestionSearch, SEARCH_DEBOUNCE_MS } from './ingestion-search';

describe('resolveIngestionSearch', () => {
  let i18n: I18nPort;
  const sources = [
    sourceOverview({
      sourceTeam: 'T02',
      eventTypes: [{ eventType: 'COURSE_CREATED', events: 3 }],
    }),
    sourceOverview({
      sourceTeam: 'T03',
      eventTypes: [{ eventType: 'CHALLENGE_COMPLETED', events: 5 }],
    }),
  ];

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    i18n = TestBed.inject(I18nPort);
  });

  it('blankText_searchesNothing', () => {
    expect(resolveIngestionSearch('   ', sources, i18n)).toBe(NO_SEARCH);
  });

  it('sourceName_withoutAccentsOrCase_resolvesToItsTeam', () => {
    // WHEN: "Desafíos" typed without the accent
    const search = resolveIngestionSearch(' DESAFIOS ', sources, i18n);

    // THEN: the trimmed text travels as typed, the team as its code
    expect(search.text).toBe('DESAFIOS');
    expect(search.sourceTeams).toEqual(['T03']);
    expect(search.eventTypes).toEqual([]);
  });

  it('eventName_resolvesToTheTypesTheSourcesHad', () => {
    // WHEN: "Curso creado" and "Desafío completado" are the names on screen
    const search = resolveIngestionSearch('curso', sources, i18n);

    // THEN: the T02 source is "Cursos" too
    expect(search.eventTypes).toEqual(['COURSE_CREATED']);
    expect(search.sourceTeams).toEqual(['T02']);
  });

  it('reasonName_resolvesToItsCode', () => {
    expect(resolveIngestionSearch('formato incorrecto', sources, i18n).reasons).toEqual([
      'INVALID_PAYLOAD',
    ]);
  });

  it('identifier_resolvesToNoName', () => {
    // WHEN: an id or a key is not a name the lists show
    const search = resolveIngestionSearch('5b0e7c1a-uuid', sources, i18n);

    // THEN: only the text goes, which the backend looks for in the event type alone
    expect(search).toEqual({ text: '5b0e7c1a-uuid', sourceTeams: [], eventTypes: [], reasons: [] });
  });
});

@Component({ template: '' })
class DebounceHostComponent {
  readonly typed = signal('');
  readonly settled = debouncedText(() => this.typed());
}

describe('debouncedText', () => {
  afterEach(() => vi.useRealTimers());

  it('typing_settlesOnceTheAdminStops', () => {
    // GIVEN
    vi.useFakeTimers();
    const fixture = TestBed.createComponent(DebounceHostComponent);
    const host = fixture.componentInstance;

    // WHEN
    host.typed.set('des');
    fixture.detectChanges();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS - 1);

    // THEN: nothing yet, then the last text
    expect(host.settled()).toBe('');
    host.typed.set('desafios');
    fixture.detectChanges();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);
    expect(host.settled()).toBe('desafios');
  });

  it('clearing_appliesAtOnce', () => {
    // GIVEN
    vi.useFakeTimers();
    const fixture = TestBed.createComponent(DebounceHostComponent);
    const host = fixture.componentInstance;
    host.typed.set('desafios');
    fixture.detectChanges();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);

    // WHEN
    host.typed.set('');
    fixture.detectChanges();

    // THEN
    expect(host.settled()).toBe('');
  });
});
