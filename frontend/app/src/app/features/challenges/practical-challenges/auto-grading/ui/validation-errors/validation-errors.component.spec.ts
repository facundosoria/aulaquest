import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { FakeI18nPort, spanishSubset } from '../../../../../../core/i18n/i18n-testing';
import { ServerFieldError } from '../../data-access/validation/grading-validation.models';
import { LangTaggedI18nPort } from '../../testing/lang-tagged-i18n';
import { ValidationErrorsComponent } from './validation-errors.component';

const POINTS_SUM: ServerFieldError = {
  field: 'suites',
  rule: 'POINTS_SUM',
  params: { expected: 100, actual: 90 },
  target: { kind: 'totals' },
};

const OVERLAP: ServerFieldError = {
  field: 'suites[1].select.classes',
  rule: 'OVERLAP',
  params: { otherSuiteIndex: 0 },
  target: { kind: 'card', cardUid: 'uid-2', field: 'classes' },
};

describe('ValidationErrorsComponent', () => {
  let fixture: ComponentFixture<ValidationErrorsComponent>;
  let host: HTMLElement;
  let i18n: FakeI18nPort;

  beforeEach(() => {
    i18n = new LangTaggedI18nPort(spanishSubset('grading'));
    TestBed.configureTestingModule({
      imports: [ValidationErrorsComponent],
      providers: [{ provide: I18nPort, useValue: i18n }],
    });
    fixture = TestBed.createComponent(ValidationErrorsComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  function render(errors: ServerFieldError[], showField = false): void {
    fixture.componentRef.setInput('errors', errors);
    fixture.componentRef.setInput('showField', showField);
    fixture.detectChanges();
  }

  const texts = (): string[] =>
    [...host.querySelectorAll('li')].map(item => item.textContent?.trim() ?? '');

  it('shows the POINTS_SUM error with its expected and actual points', () => {
    render([POINTS_SUM]);

    expect(texts()).toEqual(['Los puntos suman 90 y tienen que sumar 100.']);
  });

  it('names the other test 1-based for an OVERLAP with otherSuiteIndex 0', () => {
    render([OVERLAP]);

    expect(texts()[0]).toContain('prueba 1');
    expect(texts()[0]).not.toContain('prueba 0');
  });

  it('takes the text from the t pipe, so it follows the active language', async () => {
    render([POINTS_SUM]);
    await i18n.setLang('en');
    fixture.detectChanges();

    expect(texts()).toEqual(['[en] Los puntos suman 90 y tienen que sumar 100.']);
  });

  it('uses the UNSPECIFIED text for a rule it has no text for, never the server detail', () => {
    render([{ ...POINTS_SUM, rule: 'SOMETHING_NEW', params: {} }]);

    expect(texts()).toEqual(['El Sandbox rechazó este valor.']);
  });

  it('shows the reported path before the text when asked to', () => {
    render(
      [{ field: 'schemaVersion', rule: 'REQUIRED', params: {}, target: { kind: 'general' } }],
      true,
    );

    expect(host.querySelector('code')?.textContent).toBe('schemaVersion');
    expect(texts()[0]).toContain('Este campo es obligatorio.');
  });

  it('renders nothing without errors', () => {
    render([]);

    expect(host.querySelector('ul')).toBeNull();
  });
});
