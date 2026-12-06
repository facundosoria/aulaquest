import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { GradingPlanItem } from '../../data-access/grading-plan.models';
import { GradingPlanItemBodyComponent, PlanItemChange } from './grading-plan-item-body.component';

describe('GradingPlanItemBodyComponent', () => {
  let fixture: ComponentFixture<GradingPlanItemBodyComponent>;
  let changes: PlanItemChange[];
  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const item = (extra: Partial<GradingPlanItem> = {}): GradingPlanItem => ({
    itemId: 'correctness',
    source: 'DETERMINISTIC',
    refType: 'DIMENSION',
    refId: 'CORRECTNESS',
    weight: 60,
    priority: 1,
    minimum: null,
    configuration: { label: '', description: '', params: {} },
    ...extra,
  });
  const render = (value: GradingPlanItem): void => {
    fixture.componentRef.setInput('item', value);
    fixture.detectChanges();
  };

  beforeEach(() => {
    changes = [];
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(GradingPlanItemBodyComponent);
    fixture.componentInstance.itemChange.subscribe(change => changes.push(change));
  });

  it('puts what it looks at on the left and the settings and the remove action on the right', () => {
    render(item({ minimum: 40 }));
    const info = root().querySelector<HTMLElement>('.cols > .col-info');
    const config = root().querySelector<HTMLElement>('.cols > .col-config');

    expect(info).not.toBeNull();
    expect(config).not.toBeNull();
    expect(info?.querySelector('app-dimension-explanation')).not.toBeNull();
    expect(info?.textContent).toContain('Qué mira');
    expect(info?.querySelector('.minimum')).toBeNull();
    expect(config?.textContent).toContain('Cuándo suma');
    expect(config?.textContent).toContain('¿Es obligatoria?');
    expect(config?.querySelector('.minimum generic-switch')).not.toBeNull();
    expect(config?.querySelector('app-dimension-explanation')).toBeNull();
    expect(config?.querySelector('.foot')?.textContent).toContain('Quitar');
  });

  describe('code example', () => {
    const catalogItem = (refId: string): GradingPlanItem =>
      item({ itemId: refId, refType: 'CATALOG_CRITERION', refId });

    it('shows a flagged and an accepted snippet in the left column only', () => {
      fixture.componentRef.setInput('criterion', {
        id: 'short_functions',
        name: 'Funciones cortas y simples',
        description: 'Cada función tiene que ser corta.',
        defaultImportance: 'HIGH',
        params: [],
      });
      render(catalogItem('short_functions'));
      const info = root().querySelector<HTMLElement>('.col-info');
      const config = root().querySelector<HTMLElement>('.col-config');
      const blocks = info?.querySelectorAll('.samples generic-code-block') ?? [];

      expect(blocks.length).toBe(2);
      const bad = info?.querySelector('app-code-verdict[data-verdict="bad"]');
      const good = info?.querySelector('app-code-verdict[data-verdict="good"]');
      expect(bad?.getAttribute('aria-label')).toBe('Ejemplo que no cumple');
      expect(good?.getAttribute('aria-label')).toBe('Ejemplo que cumple');
      expect(bad?.textContent).toContain('No cumple');
      expect(bad?.textContent).toContain('5 parámetros');
      expect(good?.textContent).toContain('Cumple');
      expect(config?.querySelector('generic-code-block')).toBeNull();
    });

    it('replaces the plain-text example of a dimension, so "Ejemplo" is not repeated', () => {
      render(item());
      const info = root().querySelector<HTMLElement>('.col-info');

      expect(info?.querySelectorAll('.samples generic-code-block').length).toBe(2);
      expect(info?.querySelector('app-dimension-explanation .example')).toBeNull();
      expect(info?.textContent?.match(/Ejemplo(?! que)/g)?.length).toBe(1);
    });

    it('shows nothing for a criterion without a registered example', () => {
      render(catalogItem('some_new_criterion'));

      expect(root().querySelector('generic-code-block')).toBeNull();
      expect(root().querySelector('.samples')).toBeNull();
    });

    it('shows nothing for an AI criterion, even when its id looks like a known one', () => {
      render(
        item({
          itemId: 'short_functions',
          source: 'NON_DETERMINISTIC',
          refType: 'LLM_CRITERION',
          refId: 'short_functions',
          configuration: { label: 'Nombres', description: 'Claros', params: {} },
        }),
      );

      expect(root().querySelector('generic-code-block')).toBeNull();
      expect(root().querySelector('.samples')).toBeNull();
    });
  });

  it('keeps the advanced options in the right column', () => {
    fixture.componentRef.setInput('advanced', true);
    render(item());

    expect(root().querySelector('.col-config')?.textContent).toContain('Prioridad');
    expect(root().querySelector('.col-info')?.textContent).not.toContain('Prioridad');
  });

  it('turns the minimum on without assuming a number, and off by clearing it', () => {
    render(item());
    expect(root().textContent).toContain('¿Es obligatoria?');
    expect(root().querySelector('.minimum generic-input')).toBeNull();

    root()
      .querySelector<HTMLInputElement>('.minimum input[role="switch"], .minimum input')
      ?.click();
    fixture.detectChanges();
    expect(root().querySelector('.minimum generic-input')).not.toBeNull();
    expect(changes).toEqual([]);

    render(item({ minimum: 50 }));
    expect(root().textContent).toContain('Si no llega al 50 %');
    fixture.componentInstance.minimumOn.set(true);
    root().querySelector<HTMLInputElement>('.minimum input')?.click();
    fixture.detectChanges();
    expect(changes).toEqual([{ minimum: null }]);
  });

  it('shows the priority with the advanced options or when it has a problem', () => {
    render(item());
    expect(root().textContent).not.toContain('Prioridad');

    fixture.componentRef.setInput('advanced', true);
    fixture.detectChanges();
    expect(root().textContent).toContain('Prioridad');

    fixture.componentRef.setInput('advanced', false);
    fixture.componentRef.setInput('issues', [
      { target: 'item', index: 0, field: 'priority', key: 'priorityInvalid' },
    ]);
    fixture.detectChanges();
    expect(root().textContent).toContain('Prioridad');
  });

  it('offers to review the prompt of an AI criterion', () => {
    let opened = 0;
    fixture.componentInstance.openPrompt.subscribe(() => opened++);
    render(
      item({
        itemId: 'names',
        source: 'NON_DETERMINISTIC',
        refType: 'LLM_CRITERION',
        refId: 'names',
        configuration: { label: 'Nombres', description: 'Claros', params: {} },
      }),
    );
    fixture.componentRef.setInput('promptState', 'pending');
    fixture.detectChanges();

    expect(root().textContent).toContain('Hasta que lo apruebes');
    [...root().querySelectorAll<HTMLButtonElement>('button')]
      .find(button => button.textContent?.includes('Revisar y aprobar'))
      ?.click();
    expect(opened).toBe(1);
  });

  it('keeps the minimum switch on while other parts of the item change', () => {
    render(item());
    root().querySelector<HTMLInputElement>('.minimum input')?.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.minimumOn()).toBe(true);

    // Auto-balance moved the weight and the label changed: the box the teacher opened stays.
    render(item({ weight: 45, configuration: { label: 'Otro', description: '', params: {} } }));
    expect(fixture.componentInstance.minimumOn()).toBe(true);
    expect(root().querySelector('.minimum generic-input')).not.toBeNull();
  });

  it('explains the Style dimension next to its checks', () => {
    fixture.componentRef.setInput('styleAvailable', ['NAMING']);
    render(item({ itemId: 'style', refId: 'STYLE' }));
    expect(root().querySelector('app-dimension-explanation')).not.toBeNull();
    expect(root().querySelector('app-rubric-style-criteria')).not.toBeNull();
  });

  describe('wide layout (Style)', () => {
    const style = (): GradingPlanItem => item({ itemId: 'style', refId: 'STYLE', minimum: 40 });

    it('uses one full-width column: information first, settings after it', () => {
      fixture.componentRef.setInput('styleAvailable', ['NAMING']);
      fixture.componentRef.setInput('advanced', true);
      render(style());
      const cols = root().querySelector<HTMLElement>('.cols');
      const info = cols?.querySelector<HTMLElement>(':scope > .col-info');
      const config = cols?.querySelector<HTMLElement>(':scope > .col-config');

      expect(cols?.classList).toContain('cols-wide');
      expect(cols?.getAttribute('data-layout')).toBe('wide');
      expect(info?.nextElementSibling).toBe(config);
      expect(info?.querySelector('app-rubric-style-criteria.wide')).not.toBeNull();
      expect(config?.textContent).toContain('Cuándo suma');
      expect(config?.textContent).toContain('¿Es obligatoria?');
      expect(config?.textContent).toContain('Prioridad');
      expect(config?.querySelector('.foot')?.textContent).toContain('Quitar');
      expect(config?.lastElementChild).toBe(config?.querySelector('.foot') ?? null);
    });

    it('does not repeat the generic example pair, since the checks carry their own', () => {
      fixture.componentRef.setInput('styleAvailable', ['NAMING']);
      render(style());

      expect(root().querySelector('.samples')).toBeNull();
      expect(root().querySelector('app-dimension-explanation .example')).toBeNull();
    });

    it('keeps two columns and the example pair for another dimension', () => {
      render(item({ itemId: 'complexity', refId: 'COMPLEXITY' }));

      expect(root().querySelector('.cols')?.classList).not.toContain('cols-wide');
      expect(root().querySelector('.cols > .col-info + .col-config')).not.toBeNull();
      expect(root().querySelectorAll('.samples generic-code-block').length).toBe(2);
      expect(root().querySelector('app-rubric-style-criteria')).toBeNull();
    });

    it('keeps two columns and the example pair for a catalog criterion', () => {
      render(
        item({ itemId: 'short_functions', refType: 'CATALOG_CRITERION', refId: 'short_functions' }),
      );

      expect(root().querySelector('.cols')?.getAttribute('data-layout')).toBe('columns');
      expect(root().querySelector('.cols > .col-info + .col-config')).not.toBeNull();
      expect(root().querySelectorAll('.samples generic-code-block').length).toBe(2);
    });
  });

  it('says when the item counts, its order and its minimum without advanced options', () => {
    fixture.componentRef.setInput('order', 2);
    render(item({ minimum: 40 }));
    const text = root().textContent ?? '';
    expect(text).toContain('Cuándo suma');
    expect(text).toContain('Suma a la nota en todos los intentos');
    expect(text).toContain('Se evalúa en el orden 2');
    expect(text).toContain('Si no llega al 40 %, el intento no aprueba aunque la nota final');
  });

  it('says a partly applicable criterion counts only in part, with the reason', () => {
    fixture.componentRef.setInput('support', { applicability: 'PARTIAL', reason: 'solo clases' });
    render(item({ refType: 'CATALOG_CRITERION', refId: 'x', itemId: 'x' }));
    expect(root().textContent).toContain('Aplica en parte');
    expect(root().textContent).toContain('solo clases');
  });
});
