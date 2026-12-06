import { TestBed } from '@angular/core/testing';

import { describe, expect, it } from 'vitest';

import { I18nPort } from '../../../../../core/i18n';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AssistantTokenCapsRequest } from '../../data-access/assistant-token-caps.models';

import { AssistantTokenCapsSectionComponent } from './assistant-token-caps-section.component';

interface SectionInternals {
  change(level: string, value: string): void;
  messageFor(level: string): string;
  submit(event: Event): void;
}

describe('AssistantTokenCapsSectionComponent', () => {
  function create(): {
    component: AssistantTokenCapsSectionComponent;
    emitted: AssistantTokenCapsRequest[];
    section: SectionInternals;
  } {
    TestBed.configureTestingModule({
      providers: [{ provide: I18nPort, useValue: { t: (key: string) => key } }],
    });
    const fixture = TestBed.createComponent(AssistantTokenCapsSectionComponent);
    fixture.componentRef.setInput('caps', {
      challengeId: 'c-1',
      socraticTutorMaxTokens: null,
      assistedMaxTokens: 40000,
      agentMaxTokens: null,
      updatedAt: null,
    });
    const emitted: AssistantTokenCapsRequest[] = [];
    fixture.componentInstance.saveCaps.subscribe(value => emitted.push(value));
    return {
      component: fixture.componentInstance,
      emitted,
      section: fixture.componentInstance as unknown as SectionInternals,
    };
  }

  it('cannot save until something changes', () => {
    expect(create().component.canSave()).toBe(false);
  });

  it('reports an edited cap as dirty', () => {
    const { component, section } = create();
    expect(component.dirty()).toBe(false);
    section.change('agent', '150000');
    expect(component.dirty()).toBe(true);
  });

  it('saves the three values, empty ones as null', () => {
    const { component, emitted, section } = create();
    section.change('agent', '150000');
    expect(component.canSave()).toBe(true);
    section.submit(new Event('submit'));
    expect(emitted).toEqual([
      { socraticTutorMaxTokens: null, assistedMaxTokens: 40000, agentMaxTokens: 150000 },
    ]);
  });

  it('blocks the save and names the problem of an invalid field', () => {
    const { component, emitted, section } = create();
    section.change('assisted', '0');
    expect(section.messageFor('assisted')).toBe('assistantTokenCaps.errors.tooSmall');
    section.change('agent', '2.5');
    expect(section.messageFor('agent')).toBe('assistantTokenCaps.errors.notInteger');
    expect(component.canSave()).toBe(false);
    section.submit(new Event('submit'));
    expect(emitted).toEqual([]);
  });

  it('allows clearing a cap', () => {
    const { component, emitted, section } = create();
    section.change('assisted', '');
    expect(component.canSave()).toBe(true);
    section.submit(new Event('submit'));
    expect(emitted[0].assistedMaxTokens).toBeNull();
  });
});

describe('AssistantTokenCapsSectionComponent states', () => {
  function render(inputs: Record<string, unknown>): HTMLElement {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(AssistantTokenCapsSectionComponent);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('tellsThatTheCapAppliesToAnyKeyThatPaysTheTurn', () => {
    const host = render({ caps: undefined });

    expect(host.querySelector('.context-note')?.textContent).toContain(
      'cualquier key que pague el turno',
    );
  });

  it('explainsA403WithoutOfferingARetry', () => {
    const host = render({ loadFailed: true, loadStatus: 403 });

    expect(host.querySelector('.load-forbidden')?.textContent).toContain(
      'No tenés permiso para ver los topes de este desafío',
    );
    expect(host.querySelector('button')).toBeNull();
    expect(host.querySelector('form')).toBeNull();
  });

  it('explainsA404WithoutOfferingARetry', () => {
    const host = render({ loadFailed: true, loadStatus: 404 });

    expect(host.querySelector('.load-not-found')?.textContent).toContain(
      'No encontramos los topes de este desafío',
    );
    expect(host.querySelector('button')).toBeNull();
  });

  it('keepsTheRetryForAnyOtherFailure', () => {
    const host = render({ loadFailed: true, loadStatus: 503 });

    expect(host.querySelector('.load-forbidden')).toBeNull();
    expect(host.querySelector('button')?.textContent).toContain('Reintentar');
  });
});
