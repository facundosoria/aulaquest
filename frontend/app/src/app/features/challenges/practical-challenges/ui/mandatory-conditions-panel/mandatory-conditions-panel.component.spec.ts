import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { MandatoryConditionKind, ReferenceRunState } from '../../data-access/mandatory-conditions';
import { MandatoryConditionsPanelComponent } from './mandatory-conditions-panel.component';

describe('MandatoryConditionsPanelComponent', () => {
  let fixture: ComponentFixture<MandatoryConditionsPanelComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent ?? '';

  const render = (
    kind: MandatoryConditionKind,
    inputs: {
      referenceRun?: ReferenceRunState;
      min?: number | null;
      max?: number | null;
    } = {},
  ): void => {
    fixture.componentRef.setInput('kind', kind);
    fixture.componentRef.setInput('referenceRun', inputs.referenceRun ?? 'unknown');
    fixture.componentRef.setInput('minComplexityImprovementPct', inputs.min ?? null);
    fixture.componentRef.setInput('maxStyleRegressionPct', inputs.max ?? null);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [MandatoryConditionsPanelComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(MandatoryConditionsPanelComponent);
  });

  it('states the bug-fixing condition, including that earlier attempts keep their rule', () => {
    render('BUG_FIXING');

    expect(text()).toContain(
      'Condición obligatoria: corregir el error sin romper lo que ya funcionaba',
    );
    expect(text()).toContain('Todos los tests que fallaban con el código original deben pasar.');
    expect(text()).toContain('deben seguir ejecutándose y pasando');
    expect(text()).toContain('los anteriores se corrigen con la regla que tenían al empezar');
  });

  it('states the refactoring condition', () => {
    render('REFACTORING');

    expect(text()).toContain('Condición obligatoria: conservar el comportamiento');
    expect(text()).toContain('Todos los tests de regresión deben ejecutarse y pasar.');
  });

  it('states that both the condition and the rubric must be met', () => {
    render('BUG_FIXING');

    expect(text()).toContain('el intento debe cumplir las dos cosas, sin importar el puntaje');
  });

  it('never shows an untranslated key, whatever the type or the state of the starter run', () => {
    const states: ReferenceRunState[] = [
      'unknown',
      'ready',
      'pending',
      'notRun',
      'stale',
      'invalid',
      'failed',
    ];
    for (const kind of ['BUG_FIXING', 'REFACTORING'] as const) {
      for (const referenceRun of states) {
        render(kind, { referenceRun, min: 10, max: 0 });
        expect(text()).not.toContain('rubricAuthoring.mandatory.');
        render(kind, { referenceRun });
        expect(text()).not.toContain('rubricAuthoring.mandatory.');
      }
    }
  });

  it('says the condition cannot be disabled and that scoring is additional', () => {
    render('BUG_FIXING');

    expect(text()).toContain(
      'Ningún peso, preset, perfil de la biblioteca ni criterio de IA puede desactivar',
    );
    expect(text()).toContain('solo suman puntaje');
  });

  it('offers no control that could switch the condition off', () => {
    render('BUG_FIXING');

    expect(
      host().querySelector('input, select, textarea, generic-switch, generic-checkbox'),
    ).toBeNull();
    expect(host().querySelector('button')).toBeNull();
  });

  it('shows the thresholds the backend reported for a refactoring draft', () => {
    render('REFACTORING', { min: 10, max: 5 });

    expect(text()).toContain('Mejora mínima de complejidad: 10 %.');
    expect(text()).toContain('Empeoramiento máximo de estilo: 5 %.');
    expect(text()).not.toContain('Probá el borrador');
  });

  it('shows a zero threshold as a threshold, not as missing', () => {
    render('REFACTORING', { min: 0, max: 0 });

    expect(text()).toContain('Mejora mínima de complejidad: 0 %.');
  });

  it('does not invent thresholds when none are known yet', () => {
    render('REFACTORING');

    expect(text()).toContain('Los umbrales se leen de tests/refactoring.yml');
    expect(text()).not.toContain('Mejora mínima de complejidad');
  });

  it('routes to the existing policy editor instead of offering a second form', () => {
    let opened = 0;
    fixture.componentInstance.editPolicy.subscribe(() => (opened += 1));
    render('REFACTORING');

    const button = host().querySelector<HTMLButtonElement>('generic-button button');
    expect(button?.textContent).toContain('Editar la política');
    button?.click();

    expect(opened).toBe(1);
    expect(host().querySelector('input, select, textarea')).toBeNull();
  });

  it('has no policy editor entry for bug fixing', () => {
    render('BUG_FIXING');

    expect(text()).not.toContain('Editar la política');
    expect(text()).not.toContain('tests/refactoring.yml');
  });

  const references: readonly (readonly [ReferenceRunState, string])[] = [
    ['ready', 'lista.'],
    ['pending', 'se está calculando.'],
    ['notRun', 'todavía no se calculó'],
    ['stale', 'está desactualizada'],
    ['invalid', 'el código inicial o sus tests tienen un problema'],
    ['failed', 'un problema del servicio, no del código'],
  ];
  for (const [state, expected] of references) {
    it('spells out the reference run in words when it is ' + state, () => {
      render('REFACTORING', { referenceRun: state });

      expect(text()).toContain('Referencia del código inicial:');
      expect(text()).toContain(expected);
    });
  }

  it('says nothing about the reference run while nothing is known', () => {
    render('BUG_FIXING', { referenceRun: 'unknown' });

    expect(text()).not.toContain('Referencia del código inicial');
  });

  it('tells a service failure apart from a problem with the code', () => {
    render('BUG_FIXING', { referenceRun: 'failed' });
    expect(text()).not.toContain('el código inicial o sus tests tienen un problema');

    render('BUG_FIXING', { referenceRun: 'invalid' });
    expect(text()).not.toContain('un problema del servicio');
  });
});
