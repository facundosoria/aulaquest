import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { SuggestionView } from '../../data-access/correction-suggestion.rules';
import { KeyTerm } from '../../data-access/corrector-inputs.models';
import { KeyTermsEditorComponent } from '../key-terms-editor/key-terms-editor.component';

import { KeyTermsPanelComponent } from './key-terms-panel.component';

describe('KeyTermsPanelComponent', () => {
  let fixture: ComponentFixture<KeyTermsPanelComponent>;
  let opened: number;
  let closed: number;
  let saved: KeyTerm[][];

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const openButton = (): HTMLButtonElement | null =>
    host().querySelector<HTMLButtonElement>('[data-key-terms-open] button');
  const editor = (): KeyTermsEditorComponent | undefined =>
    fixture.debugElement.query(By.directive(KeyTermsEditorComponent))?.componentInstance as
      KeyTermsEditorComponent | undefined;
  const status = (): string => host().querySelector('[role="status"]')?.textContent?.trim() ?? '';

  /** Sets what the screen tells the panel; whatever is not named keeps its last value. */
  const show = (inputs: Record<string, unknown>): void => {
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  };
  const byTerms = (): SuggestionView => ({
    kind: 'terms',
    correct: false,
    points: '0',
    matchedTerms: ['herencia'],
    missingTerms: ['polimorfismo'],
    aiFailed: false,
    aiFailedReason: null,
  });

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(KeyTermsPanelComponent);
    opened = 0;
    closed = 0;
    saved = [];
    fixture.componentInstance.opened.subscribe(() => opened++);
    fixture.componentInstance.closed.subscribe(() => closed++);
    fixture.componentInstance.saved.subscribe(terms => saved.push(terms));
  });

  it('always offers the key terms, whatever the suggestion', () => {
    for (const view of [
      byTerms(),
      { kind: 'noMaterial' },
      { kind: 'none' },
      { kind: 'unavailable', reason: null },
      { kind: 'review' },
    ] as const) {
      show({ view });
      expect(openButton()?.textContent, view.kind).toContain('Ajustar términos clave');
      expect(openButton()?.disabled, view.kind).toBe(false);
    }
  });

  it('waits, with a spinner beside the button, while the suggestion is on its way', () => {
    show({ view: { kind: 'requested' } });

    expect(openButton()?.disabled).toBe(true);
    expect(host().querySelector('.open-row generic-spinner')).not.toBeNull();

    show({ view: byTerms() });

    expect(openButton()?.disabled).toBe(false);
    expect(host().querySelector('generic-spinner')).toBeNull();
  });

  it('stops waiting when the screen says the wait ended', () => {
    show({ view: { kind: 'requested' }, waitEnded: true });

    expect(openButton()?.disabled).toBe(false);
    expect(host().querySelector('generic-spinner')).toBeNull();
  });

  it('asks the screen to open the editor', () => {
    show({ view: byTerms() });

    openButton()?.click();

    expect(opened).toBe(1);
  });

  it('shows the editor with the terms it was given, instead of the button', () => {
    show({
      view: byTerms(),
      open: true,
      terms: [{ term: 'herencia', synonyms: ['herencia simple'] }],
      own: true,
    });

    expect(openButton()).toBeNull();
    expect(editor()?.initial()).toEqual([{ term: 'herencia', synonyms: ['herencia simple'] }]);
    expect(editor()?.own()).toBe(true);
  });

  it('passes the save and the reason of a failure to the editor', () => {
    show({ view: byTerms(), open: true, saving: true, error: 'Revisá la conexión.' });

    expect(editor()?.saving()).toBe(true);
    expect(editor()?.error()).toBe('Revisá la conexión.');
  });

  it('says what the editor sends and when it is closed', () => {
    show({ view: byTerms(), open: true });

    editor()?.saved.emit([{ term: 'polimorfismo', synonyms: [] }]);
    editor()?.cancelled.emit();

    expect(saved).toEqual([[{ term: 'polimorfismo', synonyms: [] }]]);
    expect(closed).toBe(1);
  });

  it('shows a spinner while the kept terms are read', () => {
    show({ view: byTerms(), open: true, loading: true });

    expect(editor()).toBeUndefined();
    expect(host().querySelector('generic-spinner')).not.toBeNull();
  });

  it('waits while something else on the screen is saving', () => {
    show({ view: byTerms(), disabled: true });

    expect(openButton()?.disabled).toBe(true);
  });

  it('keeps the note of the last save in a polite region that is always there', () => {
    show({ view: byTerms() });
    expect(host().querySelector('[role="status"]')).not.toBeNull();
    expect(status()).toBe('');

    show({ confirmation: 'Términos guardados.' });

    expect(status()).toBe('Términos guardados.');
  });
});
