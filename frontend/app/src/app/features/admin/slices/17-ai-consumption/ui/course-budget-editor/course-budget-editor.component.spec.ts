import { describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { CourseBudgetEditorComponent } from './course-budget-editor.component';

describe('CourseBudgetEditorComponent', () => {
  let fixture: ComponentFixture<CourseBudgetEditorComponent>;

  function setup(
    inputs: Partial<{
      initial: string;
      allocated: string | null;
      market: string | null;
      minimum: string | null;
    }> = {},
  ): CourseBudgetEditorComponent {
    TestBed.configureTestingModule({
      imports: [CourseBudgetEditorComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(CourseBudgetEditorComponent);
    fixture.componentRef.setInput('initialCredits', inputs.initial ?? '1000000');
    fixture.componentRef.setInput('configured', true);
    fixture.componentRef.setInput('allocated', inputs.allocated ?? '300000');
    fixture.componentRef.setInput('market', inputs.market === undefined ? '200000' : inputs.market);
    fixture.componentRef.setInput(
      'minimum',
      inputs.minimum === undefined ? '500000' : inputs.minimum,
    );
    fixture.detectChanges();
    return fixture.componentInstance;
  }
  function type(total: string, reason = 'Ampliación'): void {
    const editor = fixture.componentInstance;
    editor.draft.set({ totalCredits: total, reason });
    editor.fields.totalCredits().markAsDirty();
    fixture.detectChanges();
  }
  async function review(): Promise<ReturnType<typeof vi.fn>> {
    const reviewed = vi.fn();
    fixture.componentInstance.reviewed.subscribe(reviewed);
    fixture.componentInstance.review(new Event('submit', { cancelable: true }));
    await fixture.whenStable();
    fixture.detectChanges();
    return reviewed;
  }
  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent?.replace(/\s+/g, ' ') ?? '';
  }

  it('starts from the current total in credits and says it in US$ beside it', () => {
    const editor = setup();
    expect(editor.draft().totalCredits).toBe('1000000');
    expect(text()).toContain('Nuevo total de créditos del curso');
    expect(editor.amountHint()).toBe('≈ US$ 10,00. Reemplaza el total actual, no se suma.');
    type('250000');
    expect(editor.amountHint()).toBe('≈ US$ 2,50. Reemplaza el total actual, no se suma.');
  });

  it('emits whole credits, also typed with thousands separators', async () => {
    setup();
    type('1.500.000', ' Ampliación autorizada ');
    const reviewed = await review();
    expect(reviewed).toHaveBeenCalledWith({
      totalCredits: '1500000',
      reason: 'Ampliación autorizada',
    });
  });

  it('says live that the total is below what is given out plus Market, and never emits it', async () => {
    const editor = setup();
    type('400000');
    expect(editor.amountError()).toBe(
      'El curso ya tiene 300.000 repartidos y 200.000 en Mercado: el mínimo es 500.000.',
    );
    // The review button stays enabled; reviewing shows the error and emits nothing.
    const button = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find(
      b => b.textContent?.trim() === 'Revisar cambio',
    );
    expect(button?.disabled).toBe(false);
    const reviewed = await review();
    expect(reviewed).not.toHaveBeenCalled();
    type('500000');
    expect(editor.amountError()).toBe('');
  });

  it('uses only what is given out when Market could not be read, and does not block on it', async () => {
    const editor = setup({ market: null, minimum: '300000' });
    type('250000');
    expect(editor.amountError()).toBe(
      'El curso ya tiene 300.000 repartidos: el mínimo es 300.000.',
    );
    type('400000');
    expect(editor.amountError()).toBe('');
    expect(await review()).toHaveBeenCalledWith({ totalCredits: '400000', reason: 'Ampliación' });
  });

  it('asks for whole multiples of ten', async () => {
    const editor = setup({ minimum: null });
    type('12345');
    expect(editor.amountError()).toBe(
      'Ingresá un número entero de créditos, múltiplo de 10 y de hasta 13 dígitos.',
    );
    type('200,5');
    expect(editor.amountError()).toContain('múltiplo de 10');
    expect(await review()).not.toHaveBeenCalled();
  });

  it('requires a reason and says nothing before the field is used', async () => {
    const editor = setup();
    expect(editor.amountError()).toBe('');
    type('1000000', '');
    expect(await review()).not.toHaveBeenCalled();
    expect(editor.fieldError('reason')).toBeTruthy();
  });
});
