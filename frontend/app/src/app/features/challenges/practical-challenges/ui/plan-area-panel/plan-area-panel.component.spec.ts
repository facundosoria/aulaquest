import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import {
  TEST_CATALOG,
  TEST_DOCUMENT_WITH_CRITERIA,
} from '../../data-access/rubric-document-testing';
import { RubricArea } from '../../data-access/rubric-document.models';
import { draftFromDocument } from '../../data-access/rubric-draft';
import { PlanAreaPanelComponent } from './plan-area-panel.component';

describe('PlanAreaPanelComponent', () => {
  const draft = draftFromDocument(TEST_DOCUMENT_WITH_CRITERIA, TEST_CATALOG);

  const render = (
    area: RubricArea,
    inputs: Record<string, unknown> = {},
  ): ComponentFixture<PlanAreaPanelComponent> => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(PlanAreaPanelComponent);
    const base: Record<string, unknown> = {
      area,
      applicable: true,
      position: 60,
      share: 60,
      threshold: 50,
      styleSelected: ['NAMING', 'LONG_METHOD'],
      styleAvailable: ['NAMING', 'LONG_METHOD', 'DUPLICATE_LITERAL'],
      styleDefaults: ['NAMING', 'LONG_METHOD'],
      activeCriteriaCount: 1,
      applicableCriteriaCount: 2,
      showCriteria: true,
      catalog: TEST_CATALOG,
      language: 'JAVA',
      criteria: draft.criteria,
      pendingPolicy: 'HOLD',
    };
    for (const [name, value] of Object.entries({ ...base, ...inputs })) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture;
  };
  const root = (fixture: ComponentFixture<PlanAreaPanelComponent>): HTMLElement =>
    fixture.nativeElement as HTMLElement;

  it('correctness explains the threshold as a gate for the other areas', () => {
    const view = root(render('correctness'));

    expect(view.textContent).toContain(
      'Umbral de corrección: 50 %. Si la solución no llega, las otras áreas no suman.',
    );
    expect(view.querySelector('[role="slider"]')?.getAttribute('aria-valuenow')).toBe('60');
  });

  it('the other areas count only when correctness reaches the threshold', () => {
    const view = root(render('style'));

    expect(view.textContent).toContain(
      'Suma solo si Corrección llega al 50 %. Si no llega, esta área no suma.',
    );
  });

  it('correctness always counts', () => {
    expect(root(render('correctness')).textContent).toContain('Siempre suma a la nota');
  });

  it('keeps the area explanation in “What it looks at” instead of repeating it under the title', () => {
    const view = root(render('correctness'));

    expect(view.querySelector('.head .desc')).toBeNull();
    expect(view.querySelector('generic-disclosure app-dimension-explanation')).not.toBeNull();
  });

  it('explains the area in a lead, three points and an example, with no hint labels', () => {
    const view = root(render('correctness'));
    const explanation = view.querySelector('app-dimension-explanation');

    expect(explanation?.querySelector('.lead')?.textContent).toContain('pruebas automáticas');
    expect(explanation?.querySelectorAll('.points li').length).toBe(3);
    expect(explanation?.querySelector('.points')?.textContent).toContain(
      'cuenta cuántas finalizan correctamente',
    );
    expect(explanation?.querySelector('.example')?.textContent).toContain('Ejemplo');
    expect(explanation?.querySelector('.example')?.textContent).toContain(
      'seis de cada diez puntos',
    );
  });

  it('leaves the explanation out for an area the language cannot weigh', () => {
    const view = root(render('complexity', { applicable: false }));
    const explanation = view.querySelector('app-dimension-explanation')?.textContent ?? '';

    expect(explanation).not.toContain('Cómo se mide');
    expect(explanation).toContain('Este lenguaje no evalúa esta dimensión');
  });

  it('style lists its criteria in place and reports a new choice', () => {
    const fixture = render('style');
    const chosen: (readonly string[])[] = [];
    fixture.componentInstance.styleChange.subscribe(checks => chosen.push(checks));
    const boxes = root(fixture).querySelectorAll<HTMLInputElement>('input[type="checkbox"]');

    expect(root(fixture).querySelector('app-rubric-style-criteria')).not.toBeNull();
    expect(root(fixture).querySelector('generic-drawer')).toBeNull();
    expect(boxes.length).toBe(3);
    boxes[2].click();

    expect(chosen).toEqual([['NAMING', 'LONG_METHOD', 'DUPLICATE_LITERAL']]);
  });

  it('style with no weight reads as switched off and its criteria cannot change', () => {
    const view = root(render('style', { styleWeightless: true }));

    expect(view.textContent).toContain('Estilo no pesa en la nota');
    expect(view.querySelector<HTMLInputElement>('input[type="checkbox"]')?.disabled).toBe(true);
  });

  it('style that weighs something but has no criterion warns', () => {
    const view = root(render('style', { styleSelected: [] }));

    expect(view.textContent).toContain('Estilo no tiene criterios activos');
  });

  it('customCriteria renders the criteria panel and the pending policy', () => {
    const view = root(render('customCriteria'));

    expect(view.querySelector('app-rubric-criteria-panel')).not.toBeNull();
    expect(view.textContent).toContain('1 de 2 criterios activos');
    // The area is explained above the panel: what it weighs, how it is measured and an example.
    expect(view.querySelector('app-dimension-explanation')?.textContent).toContain(
      'catálogo institucional',
    );
    expect(view.querySelector('.criteria-policy')).not.toBeNull();
  });

  it('a criterion param issue opens the criteria panel with that row expanded', () => {
    const view = root(
      render('customCriteria', {
        issuesByCriterion: new Map([
          ['short_functions', [{ text: 'fuera de los límites', paramId: 'max_statements' }]],
        ]),
      }),
    );

    expect(view.textContent).toContain('fuera de los límites');
    expect(view.querySelector('app-rubric-param-field')).not.toBeNull();
  });

  it('a non-applicable area shows the reason and keeps the slider disabled', () => {
    const view = root(render('performance', { applicable: false, position: 0, share: 0 }));

    expect(view.textContent).toContain('Este lenguaje no evalúa esta dimensión');
    expect(view.querySelector('[role="slider"]')?.getAttribute('aria-disabled')).toBe('true');
  });

  it('re-emits a weight change of the slider', () => {
    const fixture = render('correctness');
    const emitted: number[] = [];
    fixture.componentInstance.weightChange.subscribe(value => emitted.push(value));

    root(fixture)
      .querySelector('[role="slider"]')
      ?.dispatchEvent(new KeyboardEvent('keydown', { key: 'End', cancelable: true }));

    expect(emitted).toEqual([100]);
  });

  it('lays out the name and the weight in a header and the rest in numbered sections', () => {
    const view = root(render('correctness'));

    expect(view.querySelector('.head h2')?.textContent).toContain('Corrección');
    expect(view.querySelector('.head generic-badge .tpi-badge-secondary')).not.toBeNull();
    expect(view.querySelector('.head app-rubric-weight-slider')).not.toBeNull();
    expect(view.querySelectorAll('generic-disclosure').length).toBe(2);
    expect(view.textContent).toContain('Cuándo suma');
  });

  it('keeps the area title vertically centered and uses a compact horizontal weight stepper', () => {
    const view = root(render('correctness'));
    const header = view.querySelector<HTMLElement>('.head')!;
    const stepper = view.querySelector<HTMLElement>('.stepper-block')!;
    const stepperColumns = getComputedStyle(stepper).gridTemplateColumns.split(' ').filter(Boolean);

    expect(getComputedStyle(header).alignItems).toBe('center');
    expect(stepperColumns.length).toBe(2);
  });

  it('has no minimum to pass in any area: the legacy rubric has none', () => {
    expect(root(render('correctness')).textContent).not.toContain('Mínimo para aprobar');
  });
});
