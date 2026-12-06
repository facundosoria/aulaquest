import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { GradingPlanFirstRunComponent } from './grading-plan-first-run.component';

describe('GradingPlanFirstRunComponent', () => {
  it('offers one card per level, the templates and the Correctness-only start', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(GradingPlanFirstRunComponent);
    fixture.componentRef.setInput('levels', [
      {
        value: 'intro',
        title: 'Introductorio',
        description: 'Hábitos básicos',
        tag: 'Corrección 70 %',
      },
      { value: 'mid', title: 'Intermedio', description: 'Funciones cortas' },
    ]);
    fixture.componentRef.setInput('hasTemplates', true);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const picked: string[] = [];
    let blank = 0;
    let templates = 0;
    fixture.componentInstance.pickLevel.subscribe(id => picked.push(id));
    fixture.componentInstance.startBlank.subscribe(() => blank++);
    fixture.componentInstance.useTemplates.subscribe(() => templates++);

    expect(root.textContent).toContain('Elegí un punto de partida');
    expect(root.textContent).toContain('Introductorio');
    expect(root.textContent).toContain('Corrección 70 %');

    // Selecting a card (by click or by arrow keys) applies nothing by itself.
    root.querySelectorAll<HTMLInputElement>('input[type="radio"]')[1].click();
    fixture.detectChanges();
    expect(picked).toEqual([]);
    const use = [...root.querySelectorAll<HTMLButtonElement>('.use button')][0];
    expect(use.disabled).toBe(false);
    use.click();
    expect(picked).toEqual(['mid']);

    const buttons = [...root.querySelectorAll<HTMLButtonElement>('.alt button')];
    buttons.find(button => button.textContent?.includes('plantillas'))?.click();
    buttons.find(button => button.textContent?.includes('solo con Corrección'))?.click();
    expect(templates).toBe(1);
    expect(blank).toBe(1);
  });

  it('keeps "Usar este nivel" off until a card is picked, and everything off when locked', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(GradingPlanFirstRunComponent);
    fixture.componentRef.setInput('levels', [{ value: 'intro', title: 'Introductorio' }]);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector<HTMLButtonElement>('.use button')?.disabled).toBe(true);

    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();
    const radio = root.querySelector<HTMLInputElement>('input[type="radio"]');
    const locked = (radio?.disabled ?? false) || radio?.closest('[aria-disabled="true"]') != null;
    expect(locked).toBe(true);
  });
});
