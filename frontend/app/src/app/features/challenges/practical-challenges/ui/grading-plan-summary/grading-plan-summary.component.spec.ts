import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { GradingPlanSummaryComponent } from './grading-plan-summary.component';

describe('GradingPlanSummaryComponent', () => {
  let fixture: ComponentFixture<GradingPlanSummaryComponent>;
  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const adjust = (): HTMLButtonElement | undefined =>
    [...root().querySelectorAll<HTMLButtonElement>('app-plan-total button')].find(button =>
      button.textContent?.includes('Ajustar a 100'),
    );

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(GradingPlanSummaryComponent);
    fixture.componentRef.setInput('threshold', 60);
    fixture.componentRef.setInput('parts', [
      { key: 'item:correctness', label: 'Corrección', value: 60, tone: 0 },
      { key: 'item:style', label: 'Estilo', value: 30, tone: 2 },
    ]);
  });

  it('offers "Ajustar a 100 %" whenever the total is not 100, even with auto-balance on', () => {
    fixture.componentRef.setInput('total', 90);
    fixture.detectChanges();
    expect(fixture.componentInstance.autoBalance()).toBe(true);
    expect(adjust()).toBeTruthy();

    let adjusted = 0;
    fixture.componentInstance.adjust.subscribe(() => adjusted++);
    adjust()?.click();
    expect(adjusted).toBe(1);
  });

  it('has nothing to adjust when the total is 100', () => {
    fixture.componentRef.setInput('total', 100);
    fixture.detectChanges();
    expect(adjust()).toBeUndefined();
  });

  describe('saving as a template', () => {
    const labels = (): (string | undefined)[] =>
      [...root().querySelectorAll<HTMLButtonElement>('button')].map(button =>
        button.textContent?.trim(),
      );

    it('does not render the save button: the host owns it, above the card', () => {
      fixture.componentRef.setInput('total', 100);
      fixture.detectChanges();
      expect(labels()).not.toContain('Guardar como plantilla');
      expect(labels()).toContain('Probar con un estudiante de ejemplo');
      expect(root().querySelector('#grading-plan-template-reason')).toBeNull();
    });

    it('has no kebab menu: the template actions live in the host', () => {
      fixture.detectChanges();
      expect(root().querySelector('.title generic-dropdown')).toBeNull();
      expect(root().querySelector('.title button')).toBeNull();
    });
  });

  it('puts the passing grade back to the stored one after an empty commit', () => {
    fixture.componentRef.setInput('total', 100);
    fixture.detectChanges();
    const changes: number[] = [];
    fixture.componentInstance.thresholdChange.subscribe(value => changes.push(value));
    const input = root().querySelector<HTMLInputElement>('.pass input')!;
    input.value = '';
    input.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    expect(changes).toEqual([]);
    expect(input.value).toBe('60');
  });
});
