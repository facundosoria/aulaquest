import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { RubricDimension } from '../../data-access/calibration.models';
import { AnchorChange, RubricDimensionFieldsComponent } from './rubric-dimension-fields.component';

const DIMENSION: RubricDimension = {
  key: 'AUTONOMY',
  label: null,
  criterion: 'Qué mira',
  weight: 20,
  anchors: {
    low: { behavior: 'bajo', reference_score: 30, example: '' },
    medium: { behavior: 'medio', reference_score: 60, example: '' },
    high: { behavior: 'alto', reference_score: 90, example: '' },
  },
};

describe('RubricDimensionFieldsComponent', () => {
  let fixture: ComponentFixture<RubricDimensionFieldsComponent>;

  function render(errors: Record<string, string> = {}, editable = true): HTMLElement {
    TestBed.configureTestingModule({
      imports: [RubricDimensionFieldsComponent],
      providers: [provideFakeI18n()],
    });
    fixture = TestBed.createComponent(RubricDimensionFieldsComponent);
    fixture.componentRef.setInput('dimension', DIMENSION);
    fixture.componentRef.setInput('heading', 'Autonomía');
    fixture.componentRef.setInput('editable', editable);
    fixture.componentRef.setInput('errors', errors);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('addresses every field as KEY.field so the page can focus the first invalid one', () => {
    const host = render();

    for (const field of ['criterion', 'weight', 'low.behavior', 'high.reference_score']) {
      expect(host.querySelector(`[data-field="AUTONOMY.${field}"]`)).not.toBeNull();
    }
  });

  it('shows the error of its own fields only', () => {
    const host = render({
      'AUTONOMY.weight': 'peso inválido',
      'CLARITY.weight': 'de otra dimensión',
    });

    expect(host.textContent).toContain('peso inválido');
    expect(host.textContent).not.toContain('de otra dimensión');
  });

  it('reports what is typed without changing the dimension itself', () => {
    render();
    const weights: string[] = [];
    const anchors: AnchorChange[] = [];
    fixture.componentInstance.weightChange.subscribe(value => weights.push(value));
    fixture.componentInstance.anchorChange.subscribe(change => anchors.push(change));

    fixture.componentInstance.weightChange.emit('35');
    fixture.componentInstance.setAnchor('low', 'reference_score', '25');

    expect(weights).toEqual(['35']);
    expect(anchors).toEqual([{ level: 'low', field: 'reference_score', value: '25' }]);
    expect(DIMENSION.weight).toBe(20);
  });

  it('disables every field when it is not editable', () => {
    const host = render({}, false);

    const controls = Array.from(host.querySelectorAll('input, textarea'));
    expect(controls.length).toBeGreaterThan(0);
    expect(controls.every(control => (control as HTMLInputElement).disabled)).toBe(true);
  });
});
