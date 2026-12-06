import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { PlanTotalComponent } from './plan-total.component';

describe('PlanTotalComponent', () => {
  const create = (total: number, adjustable = true) => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(PlanTotalComponent);
    fixture.componentRef.setInput('total', total);
    fixture.componentRef.setInput('adjustable', adjustable);
    let adjusted = 0;
    fixture.componentInstance.adjust.subscribe(() => adjusted++);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    return {
      root,
      adjusted: () => adjusted,
      status: () => root.querySelector('[role="status"]')?.textContent?.trim() ?? '',
      button: () => root.querySelector('button'),
    };
  };

  it('shows the assigned weight as balanced with nothing to fix at 100', () => {
    const view = create(100);

    expect(view.root.textContent).toContain('Peso asignado');
    expect(view.root.textContent).toContain('100 % de 100 %');
    expect(view.root.querySelector('[data-state="ok"]')).not.toBeNull();
    expect(view.status()).toBe('');
    expect(view.button()).toBeNull();
  });

  it('says how much is missing and offers to adjust when the total is short', () => {
    const view = create(90);

    expect(view.root.querySelector('[data-state="bad"]')).not.toBeNull();
    expect(view.status()).toContain('Faltan 10 %');
    expect(view.button()?.textContent).toContain('Ajustar a 100 %');
  });

  it('says how much is over when the total passes 100', () => {
    expect(create(105.5).status()).toContain('Sobran 5,5 %');
  });

  it('writes the amounts with the separators of the active language', () => {
    const view = create(63.64);

    expect(view.root.textContent).toContain('63,64 % de 100 %');
    expect(view.status()).toContain('Faltan 36,36 %');
  });

  it('emits adjust when the button is pressed', () => {
    const view = create(90);

    view.button()?.click();

    expect(view.adjusted()).toBe(1);
  });

  it('hides the button when not adjustable or when nothing is assigned', () => {
    expect(create(90, false).button()).toBeNull();
    TestBed.resetTestingModule();
    expect(create(0).button()).toBeNull();
  });
});
