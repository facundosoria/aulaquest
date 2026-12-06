import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { RUBRIC_STYLE_CHECKS, RubricStyleCheck } from '../../data-access/rubric-authoring.models';
import { RubricStyleCriteriaComponent } from './rubric-style-criteria.component';

describe('RubricStyleCriteriaComponent', () => {
  const COMMON: RubricStyleCheck[] = ['NAMING', 'LONG_METHOD', 'DUPLICATE_LITERAL'];

  let fixture: ComponentFixture<RubricStyleCriteriaComponent>;
  let changes: (readonly RubricStyleCheck[])[];

  const view = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const boxes = (): HTMLInputElement[] => [
    ...view().querySelectorAll<HTMLInputElement>('input[type="checkbox"]'),
  ];
  const render = (selected: readonly RubricStyleCheck[] = COMMON, inputs = {}): void => {
    fixture = TestBed.createComponent(RubricStyleCriteriaComponent);
    changes = [];
    fixture.componentInstance.selectedChange.subscribe(next => changes.push(next));
    fixture.componentRef.setInput('selected', selected);
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  it('keeps its default layout and opts in to the wide one only when asked', () => {
    render();
    expect(view().classList).not.toContain('wide');

    render(COMMON, { layout: 'wide' });
    expect(view().classList).toContain('wide');
    expect(view().querySelectorAll('.criterion').length).toBe(RUBRIC_STYLE_CHECKS.length);
  });

  it('is listed in place, with no drawer around it', () => {
    render();
    expect(view().querySelector('generic-drawer')).toBeNull();
    expect(view().querySelector('.criteria-panel')).not.toBeNull();
  });

  it('splits the criteria in the usual ones and the optional ones', () => {
    render();
    const groups = [...view().querySelectorAll('.group')];

    expect(groups.map(group => group.querySelector('.group-title')?.textContent?.trim())).toEqual([
      'Habituales',
      'Opcionales',
    ]);
    expect(groups[0].querySelectorAll('input[type="checkbox"]').length).toBe(3);
    expect(groups[1].querySelectorAll('input[type="checkbox"]').length).toBe(4);
    expect(view().querySelector('.group')?.getAttribute('aria-labelledby')).toBe(
      'style-group-common',
    );
  });

  it('explains every criterion with a title, its points and an example pair', () => {
    render();
    const items = [...view().querySelectorAll('.criterion')];

    expect(items.length).toBe(RUBRIC_STYLE_CHECKS.length);
    items.forEach((item, index) => {
      const id = RUBRIC_STYLE_CHECKS[index];
      expect(item.textContent).toContain(
        spanishI18n().t(`rubricAuthoring.style.criteria.${id}.title`),
      );
      expect(item.querySelector('.penalty')?.textContent).toContain('puntos por hallazgo');
      expect(item.querySelectorAll('generic-code-block').length).toBe(2);
    });
  });

  it('frames every EVITAR block as "bad" and every PREFERIR block as "good"', () => {
    render();
    const items = [...view().querySelectorAll('.criterion')];

    expect(items.length).toBe(RUBRIC_STYLE_CHECKS.length);
    items.forEach(item => {
      const bad = item.querySelectorAll('app-code-verdict[data-verdict="bad"]');
      const good = item.querySelectorAll('app-code-verdict[data-verdict="good"]');

      expect(bad.length).toBe(1);
      expect(good.length).toBe(1);
      expect(bad[0].querySelectorAll('generic-code-block').length).toBe(1);
      expect(good[0].querySelectorAll('generic-code-block').length).toBe(1);
      expect(bad[0].textContent).toContain('Evitar');
      expect(good[0].textContent).toContain('Preferir');
      expect(bad[0].getAttribute('aria-label')).toBe('Ejemplo que no cumple');
      expect(good[0].getAttribute('aria-label')).toBe('Ejemplo que cumple');
    });
  });

  it('shows the criteria that are active', () => {
    render(['NAMING', 'UNUSED_CODE']);
    const checked = boxes()
      .map((box, index) => (box.checked ? RUBRIC_STYLE_CHECKS[index] : null))
      .filter(Boolean);

    expect(checked).toEqual(['NAMING', 'UNUSED_CODE']);
  });

  it('hands the whole choice back on every change, in catalog order', () => {
    render(['NAMING']);
    boxes()[3].click(); // UNUSED_CODE on
    boxes()[1].click(); // LONG_METHOD on

    expect(changes[0]).toEqual(['NAMING', 'UNUSED_CODE']);
    boxes()[0].click(); // NAMING off, from the selected input still being NAMING
    expect(changes[changes.length - 1]).toEqual([]);
  });

  it('does not change while it is disabled', () => {
    render(COMMON, { disabled: true });
    boxes()[3].click();

    expect(changes).toEqual([]);
  });

  describe('with weight on Style', () => {
    it('warns when no criterion is left', () => {
      render([], { styleWeight: 20 });

      expect(view().textContent).toContain('Estilo no tiene criterios activos');
      expect(view().textContent).toContain('20');
    });

    it('does not warn once one criterion is back, or when Style weighs nothing', () => {
      render(['NAMING'], { styleWeight: 20 });
      expect(view().querySelector('generic-callout')).toBeNull();

      render([], { styleWeight: 0 });
      expect(view().querySelector('generic-callout')).toBeNull();
    });
  });
});
