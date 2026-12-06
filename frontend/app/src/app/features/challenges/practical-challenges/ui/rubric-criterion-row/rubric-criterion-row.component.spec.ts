import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { TEST_CATALOG } from '../../data-access/rubric-document-testing';
import { CriterionDraft } from '../../data-access/rubric-draft';
import { RubricCriterionRowComponent } from './rubric-criterion-row.component';

describe('RubricCriterionRowComponent', () => {
  const [shortFunctions, inheritance] = TEST_CATALOG.categories[0].criteria;
  const draft: CriterionDraft = {
    enabled: true,
    importance: 'HIGH',
    exactWeight: null,
    params: { maxStatements: 25 },
  };
  let fixture: ComponentFixture<RubricCriterionRowComponent>;
  let emitted: Partial<CriterionDraft>[];
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const render = (
    inputs: Record<string, unknown> = {},
    criterion = shortFunctions,
    support = { applicability: 'APPLICABLE', reason: '' },
  ): void => {
    fixture = TestBed.createComponent(RubricCriterionRowComponent);
    fixture.componentRef.setInput('criterion', criterion);
    fixture.componentRef.setInput('support', support);
    fixture.componentRef.setInput('draft', draft);
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    emitted = [];
    fixture.componentInstance.changed.subscribe(change => emitted.push(change));
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  it('shows the name and the whole description as text, with no hint hiding it', () => {
    render();

    expect(host().textContent).toContain('Funciones cortas y simples');
    expect(host().querySelector('.criterion-brief')?.textContent).toBe(
      'Cada función tiene que ser corta. Se mide la cantidad de sentencias.',
    );
    expect(host().querySelector('app-help-hint')).toBeNull();
    expect(host().querySelector('generic-tooltip')).toBeNull();
  });

  it('offers to adjust only a criterion that has parameters, and unfolds them on demand', () => {
    render();
    expect(host().querySelector('app-rubric-param-field')).toBeNull();

    fixture.componentInstance.adjusting.set(true);
    fixture.detectChanges();

    expect(host().querySelector('app-rubric-param-field')).not.toBeNull();
    expect(host().textContent).toContain('Máximo de sentencias por función');
  });

  it('does not offer to adjust a criterion without parameters', () => {
    render({}, inheritance);

    expect(host().textContent).not.toContain('Ajustar');
  });

  it('unfolds the parameters by itself when one has a problem', () => {
    render({ issues: [{ text: 'Fuera de rango', paramId: 'max_statements' }] });

    expect(host().querySelector('app-rubric-param-field')).not.toBeNull();
    expect(fixture.componentInstance.paramError('max_statements')).toBe('Fuera de rango');
  });

  it('emits the importance chosen, dropping an exact weight', () => {
    render();

    fixture.componentInstance.chooseImportance('LOW');

    expect(emitted).toEqual([{ importance: 'LOW', exactWeight: null }]);
  });

  it('emits the parameter changed keyed as the document carries it', () => {
    render();

    fixture.componentInstance.changeParam('max_statements', 40);

    expect(emitted).toEqual([{ params: { maxStatements: 40 } }]);
  });

  it('keeps a criterion the language cannot evaluate visible, off, with the reason', () => {
    render({}, inheritance, {
      applicability: 'NOT_APPLICABLE',
      reason: 'Las interfaces no existen en JavaScript',
    });

    expect(host().textContent).toContain('No aplica a este lenguaje');
    expect(host().textContent).toContain('Las interfaces no existen en JavaScript');
    expect(fixture.componentInstance.active()).toBe(false);
    expect(host().querySelector('generic-segmented')).toBeNull();
  });

  it('shows the share of the grade the backend computed', () => {
    render({ weightOfTotal: 12 });

    expect(host().textContent).toContain('Pesa 12% de la nota');
  });
});
