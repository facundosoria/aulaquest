import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { JAVA_LANGUAGE, LanguageDescriptor } from '../../data-access/language-registry';
import {
  TEST_CATALOG,
  TEST_DOCUMENT,
  TEST_DOCUMENT_WITH_CRITERIA,
  TEST_PRESET,
  validationOf,
} from '../../data-access/rubric-document-testing';
import { RubricDocument, RubricValidationState } from '../../data-access/rubric-document.models';
import { RubricEditorComponent } from './rubric-editor.component';

describe('RubricEditorComponent', () => {
  let fixture: ComponentFixture<RubricEditorComponent>;
  const editor = (): RubricEditorComponent => fixture.componentInstance;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const javascript: LanguageDescriptor = {
    ...JAVA_LANGUAGE,
    code: 'JAVASCRIPT',
    applicableDimensions: ['correctness'],
    availableStyleChecks: [],
    defaultStyleChecks: [],
  };

  const render = (
    document: RubricDocument = TEST_DOCUMENT_WITH_CRITERIA,
    descriptor: LanguageDescriptor | null = JAVA_LANGUAGE,
  ): void => {
    fixture = TestBed.createComponent(RubricEditorComponent);
    fixture.componentRef.setInput('document', document);
    fixture.componentRef.setInput('catalog', TEST_CATALOG);
    fixture.componentRef.setInput('presets', [TEST_PRESET]);
    fixture.componentRef.setInput('languageDescriptor', descriptor ?? undefined);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  it('shows the five areas and read-only threshold without duplicating their sidebar shares', () => {
    render();

    expect(host().querySelectorAll('app-rubric-weight-slider').length).toBe(5);
    expect(host().querySelector('app-rubric-split-summary')).toBeNull();
    expect(host().querySelector('app-plan-total')?.textContent).toContain('100 % de 100 %');
    expect(host().textContent).toContain('Umbral de corrección');
    expect(host().textContent).toContain('50');
  });

  it('has no "Para aprobar" block: the threshold is a gate explained in the panels', () => {
    render();

    expect(host().querySelector('.approve')).toBeNull();
    expect(host().textContent).not.toContain('Para aprobar');
    expect(host().textContent).toContain('Si la solución no llega, las otras áreas no suman.');
  });

  it('puts the starting point in the heading row, not in the sidebar, with no help popover', () => {
    render();

    expect(host().querySelector('.rubric-heading .preset generic-select')).not.toBeNull();
    expect(host().querySelector('.rubric-heading app-help-hint')).toBeNull();
    expect(host().querySelector('.rubric-heading .preset app-help-hint')).toBeNull();
    expect(host().querySelector('app-plan-nav generic-select')).toBeNull();
  });

  it('starts with nothing to save and rebuilds the stored document', () => {
    render();

    expect(editor().pendingChanges()).toBe(0);
    expect(editor().builtDocument()?.base.weights).toEqual(
      TEST_DOCUMENT_WITH_CRITERIA.base.weights,
    );
    expect(editor().builtDocument()?.criteria?.blockWeight).toBe(40);
  });

  it('keeps the relative weights and normalizes them only when it builds the document', () => {
    render();

    editor().changeArea('performance', 100);

    const weights = editor().builtDocument()?.base.weights;
    const total = (weights?.correctness ?? 0) + (weights?.performance ?? 0);
    expect(editor().split()).not.toBeNull();
    expect(
      total +
        (weights?.complexity ?? 0) +
        (weights?.style ?? 0) +
        (editor().builtDocument()?.criteria?.blockWeight ?? 0),
    ).toBe(100);
    expect(editor().pendingChanges()).toBe(1);
  });

  it('turns a criterion on and builds the document with it listed', () => {
    render(TEST_DOCUMENT);

    editor().changeCriterion({ criterionId: 'project_structure', patch: { enabled: true } });

    expect(editor().pendingChanges()).toBe(1);
    expect(
      editor()
        .builtDocument()
        ?.criteria?.items.map(item => item.criterionId),
    ).toEqual(['project_structure']);
  });

  it('edits a parameter of a criterion in the document it builds', () => {
    render();

    editor().changeCriterion({
      criterionId: 'short_functions',
      patch: { params: { maxStatements: 45 } },
    });

    expect(editor().builtDocument()?.criteria?.items[0].params).toEqual({ maxStatements: 45 });
  });

  it('loads a ready-made level and reads Custom as soon as something changes', () => {
    render(TEST_DOCUMENT);
    expect(editor().presetKey()).toBe('custom');

    editor().choosePreset('introductory');

    expect(editor().presetKey()).toBe('introductory');
    expect(editor().builtDocument()?.criteria?.blockWeight).toBe(30);

    editor().changeArea('correctness', 10);

    expect(editor().presetKey()).toBe('custom');
  });

  it('asks before a ready-made level replaces an edited rubric', () => {
    render(TEST_DOCUMENT);
    editor().changeArea('correctness', 10);
    const edited = editor().builtDocument();

    editor().requestPreset('introductory');
    expect(editor().pendingPreset()).toBe('introductory');
    expect(editor().builtDocument()).toEqual(edited);

    editor().cancelPreset();
    expect(editor().pendingPreset()).toBeNull();
    expect(editor().presetChoice()).toBe('custom');
    expect(editor().builtDocument()).toEqual(edited);

    editor().requestPreset('introductory');
    editor().confirmPreset();
    expect(editor().presetKey()).toBe('introductory');
  });

  it('goes back to the stored rubric when reset', () => {
    render();
    editor().changeArea('correctness', 10);

    editor().reset();

    expect(editor().pendingChanges()).toBe(0);
  });

  it('explains the starting point on screen in its own words, and hides it once it is custom', () => {
    render(TEST_DOCUMENT);
    expect(host().querySelector('.preset-description')).toBeNull();

    editor().choosePreset('introductory');
    fixture.detectChanges();

    expect(host().querySelector('.preset-description')?.textContent).toContain(
      TEST_PRESET.description,
    );

    editor().changeArea('correctness', 10);
    fixture.detectChanges();

    expect(host().querySelector('.preset-description')).toBeNull();
  });

  it('shows an area the language cannot evaluate off, with the reason', () => {
    render({ ...TEST_DOCUMENT_WITH_CRITERIA, language: 'JAVASCRIPT' }, javascript);

    const sliders = Array.from(host().querySelectorAll<HTMLElement>('[role="slider"]'));

    expect(sliders[2].getAttribute('aria-disabled')).toBe('true');
    expect(host().textContent).toContain('Este lenguaje no evalúa esta dimensión');
  });

  it('blocks saving when Style weighs something but has no criterion left', () => {
    render();
    editor().changeArea('style', 50);
    editor().applyStyleChecks([]);

    expect(editor().styleBlocked()).toBe(true);
    expect(editor().canSave()).toBe(false);
  });

  it('assumes no language when the catalog has no descriptor: correctness only, no style checks', () => {
    render(TEST_DOCUMENT_WITH_CRITERIA, null);

    expect(editor().allStyleChecks()).toEqual([]);
    expect(editor().defaultStyleChecks()).toEqual([]);
    expect(editor().applicable()).toContain('correctness');
    expect(editor().applicable()).not.toContain('style');
    expect(editor().applicable()).not.toContain('performance');
  });

  it('turns Style back on with its usual criteria when it was saved at 0', () => {
    render({
      ...TEST_DOCUMENT_WITH_CRITERIA,
      base: { ...TEST_DOCUMENT_WITH_CRITERIA.base, styleChecks: [] },
    });

    editor().changeArea('style', 25);

    expect(editor().activeStyleChecks()).toEqual(JAVA_LANGUAGE.defaultStyleChecks);
  });

  describe('validation', () => {
    const invalid = (): RubricValidationState => ({
      status: 'invalid',
      document: TEST_DOCUMENT_WITH_CRITERIA,
      result: null,
      issues: [{ field: 'criteria.items[0].params.max_statements', code: 'RUBRIC_OUT_OF_RANGE' }],
    });

    it('lists the problems on top and marks them on the criterion they belong to', () => {
      render();
      fixture.componentRef.setInput('validation', invalid());
      fixture.detectChanges();

      expect(host().textContent).toContain('Corregí esto para poder guardar');
      expect(host().textContent).toContain('Funciones cortas y simples');
      expect(host().textContent).toContain('fuera de los límites');
      expect(host().querySelector('app-rubric-criterion-row [role="alert"]')).toBeNull();
      expect(host().querySelector('app-rubric-param-field')).not.toBeNull();
      expect(editor().canSave()).toBe(false);
    });

    it('shows the share of the grade of a criterion only while the answer is fresh', () => {
      render();
      const document = editor().builtDocument()!;
      fixture.componentRef.setInput('validation', {
        status: 'valid',
        document,
        result: validationOf(document),
        issues: [],
      });
      fixture.detectChanges();

      expect(editor().weightsOfTotal()).toEqual({ short_functions: 40 });

      editor().changeArea('correctness', 10);

      expect(editor().weightsOfTotal()).toEqual({});
    });
  });
  describe('plan layout', () => {
    const rows = (): HTMLElement[] =>
      Array.from(host().querySelectorAll<HTMLElement>('app-plan-nav .row'));
    const panel = (area: string): HTMLElement | null =>
      Array.from(host().querySelectorAll<HTMLElement>('app-plan-area-panel')).find(
        element =>
          element.getAttribute('aria-label') === area ||
          element.querySelector('section')?.getAttribute('aria-label') === area,
      ) ?? null;

    it('lists the five areas in the sidebar with their final share and opens Correctness first', () => {
      render();

      expect(rows().length).toBe(5);
      expect(rows()[0].textContent).toContain('60 %');
      expect(rows()[0].getAttribute('aria-current')).toBe('true');
      expect(host().querySelector('app-plan-total')?.textContent).toContain('100 % de 100 %');
    });

    it('switching the open item keeps the draft and the pending changes', () => {
      render();
      editor().changeArea('performance', 100);
      const pending = editor().pendingChanges();

      rows()[3].click();
      fixture.detectChanges();

      expect(editor().selectedKey()).toBe('area:style');
      expect(rows()[3].getAttribute('aria-current')).toBe('true');
      expect(editor().pendingChanges()).toBe(pending);
      expect(panel('Estilo')?.hasAttribute('hidden')).toBe(false);
      expect(panel('Corrección')?.hasAttribute('hidden')).toBe(true);
    });

    it('marks the criteria row for review when a parameter has an issue', () => {
      render();
      fixture.componentRef.setInput('validation', {
        status: 'invalid',
        document: TEST_DOCUMENT_WITH_CRITERIA,
        result: null,
        issues: [{ field: 'criteria.items[0].params.max_statements', code: 'RUBRIC_OUT_OF_RANGE' }],
      } satisfies RubricValidationState);
      fixture.detectChanges();

      expect(rows()[4].textContent).toContain('Revisar');
      expect(rows()[0].textContent).not.toContain('Revisar');
    });

    it('shows an area the language cannot weigh with no share and its reason', () => {
      render({ ...TEST_DOCUMENT_WITH_CRITERIA, language: 'JAVASCRIPT' }, javascript);

      expect(rows()[2].getAttribute('data-applicable')).toBe('false');
      expect(rows()[2].textContent).toContain('No aplica a este lenguaje');
      expect(host().textContent).toContain('Este lenguaje no evalúa esta dimensión');
    });
  });
});
