import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericSurvey } from './survey';
import { SurveyQuestion } from './survey.models';

const QUESTIONS: SurveyQuestion[] = [
  {
    id: 'level',
    type: 'single',
    prompt: '¿Qué tan clara fue la clase?',
    options: [
      { id: 'a', label: 'Muy clara' },
      { id: 'b', label: 'Poco clara' },
    ],
  },
  { id: 'notes', type: 'text', prompt: 'Comentarios' },
];

describe('GenericSurvey', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericSurvey);
    fixture.componentRef.setInput('questions', QUESTIONS);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;
    return { fixture, host };
  }

  it('should render one fieldset per question', () => {
    expect(setup().host.querySelectorAll('fieldset').length).toBe(2);
  });

  it('should read an answer back in the right shape', () => {
    const { fixture } = setup({ value: { level: 'a', notes: 'todo bien' } });
    expect(fixture.componentInstance.asText('notes')).toBe('todo bien');
    expect(fixture.componentInstance.asList('level')).toEqual([]);
    expect(fixture.componentInstance.asNumber('notes')).toBe(0);
  });

  it('should store a single-choice answer in the value model', () => {
    const { fixture } = setup();
    fixture.componentInstance.setSingle('level', 'b');
    expect(fixture.componentInstance.value()['level']).toBe('b');
  });

  it('should emit every answer on submit', () => {
    const { fixture, host } = setup({ value: { level: 'a' } });
    let emitted: Record<string, unknown> | undefined;
    fixture.componentInstance.submitted.subscribe(v => (emitted = v));
    host.querySelector('form')?.dispatchEvent(new Event('submit'));
    expect(emitted).toEqual({ level: 'a' });
  });

  it('should expose an overridable submit label', () => {
    expect(setup().host.querySelector('[type=submit]')?.textContent).toContain('Enviar');
    const custom = setup({ submitLabel: 'Submit' });
    expect(custom.host.querySelector('[type=submit]')?.textContent).toContain('Submit');
  });
});
