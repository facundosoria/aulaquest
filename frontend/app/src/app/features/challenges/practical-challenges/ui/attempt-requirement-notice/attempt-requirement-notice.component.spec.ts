import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { MandatoryConditionKind } from '../../data-access/mandatory-conditions';
import { AttemptRequirementNoticeComponent } from './attempt-requirement-notice.component';

describe('AttemptRequirementNoticeComponent', () => {
  let fixture: ComponentFixture<AttemptRequirementNoticeComponent>;

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  const render = (kind: MandatoryConditionKind, keepsPassingTests = true): void => {
    fixture.componentRef.setInput('kind', kind);
    fixture.componentRef.setInput('keepsPassingTests', keepsPassingTests);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AttemptRequirementNoticeComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(AttemptRequirementNoticeComponent);
  });

  it('tells a bug-fixing student to fix the failing tests and keep the passing ones', () => {
    render('BUG_FIXING');

    expect(text()).toContain('Qué tenés que cumplir para aprobar');
    expect(text()).toContain('no se aprueba aunque el puntaje sea alto');
    expect(text()).toContain('Los tests que fallaban con el código original tienen que pasar.');
    expect(text()).toContain('Los tests que ya pasaban tienen que seguir pasando');
  });

  it('does not promise the no-regression check to an attempt under the historical rule', () => {
    render('BUG_FIXING', false);

    expect(text()).toContain('Los tests que fallaban con el código original tienen que pasar.');
    expect(text()).not.toContain('Los tests que ya pasaban');
  });

  it('tells a refactoring student to preserve behavior and improve the code', () => {
    render('REFACTORING');

    expect(text()).toContain('Todos los tests de regresión tienen que ejecutarse y pasar');
    expect(text()).toContain('El código tiene que mejorar en complejidad');
    expect(text()).not.toContain('Los tests que fallaban');
  });

  it('ignores the keep-passing flag for refactoring', () => {
    render('REFACTORING', false);

    expect(text()).toContain('Todos los tests de regresión');
  });

  it('reveals no test name, threshold or policy file', () => {
    render('REFACTORING');

    expect(text()).not.toContain('tests/refactoring.yml');
    expect(text()).not.toMatch(/\d\s?%/);
  });

  it('never shows an untranslated key', () => {
    for (const kind of ['BUG_FIXING', 'REFACTORING'] as const) {
      for (const keepsPassingTests of [true, false]) {
        render(kind, keepsPassingTests);
        expect(text()).not.toContain('practicalUi.requirement.');
      }
    }
  });

  it('is not announced as a live region every time the page opens', () => {
    render('BUG_FIXING');

    const callout = (fixture.nativeElement as HTMLElement).querySelector('generic-callout');
    expect(callout?.getAttribute('role')).not.toBe('alert');
    expect(callout?.querySelector('[role="alert"], [role="status"]')).toBeNull();
  });
});
