import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { emptyChestEditorForm } from '../../../data-access/chest-editor-form';
import { ChestEditorPrizeItem } from '../../../data-access/chest-editor-prizes';
import { ChestPreviewComponent } from './chest-preview.component';

describe('ChestPreviewComponent', () => {
  let fixture: ComponentFixture<ChestPreviewComponent>;

  const text = (): string =>
    ((fixture.nativeElement as HTMLElement).textContent ?? '').replace(/\s+/g, ' ');

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ChestPreviewComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(ChestPreviewComponent);
  });

  it('draws the icon picked in the form', () => {
    const art = (iconShape: number): string => {
      fixture.componentRef.setInput('form', { ...emptyChestEditorForm(), iconShape });
      fixture.detectChanges();
      return (
        (fixture.nativeElement as HTMLElement).querySelector('.chest-art-wrap svg')?.innerHTML ?? ''
      );
    };
    const classic = art(1);

    expect(classic).not.toBe('');
    expect(art(3)).not.toBe(classic);
  });

  it('renders fallback title and placeholder price when empty', () => {
    fixture.componentRef.setInput('form', emptyChestEditorForm());
    fixture.detectChanges();

    expect(text()).toContain('Vista previa');
    expect(text()).toContain('En vivo');
    expect(text()).toContain('Cofre sin nombre');
    expect(text()).toContain('—');
    expect(text()).toContain('Sin límite por alumno');
    expect(text()).toContain('Probabilidades visibles');
    expect(text()).toContain('Sin premios todavía');
  });

  it('renders customized name, price, description and limit text', () => {
    const form = {
      ...emptyChestEditorForm(),
      name: 'Cofre Legendario',
      description: 'Gran botín para los mejores estudiantes',
      coinPrice: '150',
      showProbabilities: false,
      limitEnabled: true,
      limitMax: '3',
      limitPeriod: 'WEEK' as const,
    };
    fixture.componentRef.setInput('form', form);
    fixture.detectChanges();

    expect(text()).toContain('Cofre Legendario');
    expect(text()).toContain('150 monedas');
    expect(text()).toContain('Gran botín para los mejores estudiantes');
    expect(text()).toContain('Hasta 3 por semana');
    expect(text()).toContain('Probabilidades ocultas');
  });

  it('renders prizes count when prizes are present', () => {
    const form = {
      ...emptyChestEditorForm(),
      name: 'Cofre con Premios',
      prizes: [
        { sourceOfferId: 101, rarity: 'COMMON' as const },
        { sourceOfferId: 102, rarity: 'RARE' as const },
      ],
    };
    fixture.componentRef.setInput('form', form);
    fixture.detectChanges();

    expect(text()).toContain('2 premios');
  });
  describe('prize list (#14154)', () => {
    const item = (
      id: number,
      overrides: Partial<ChestEditorPrizeItem> = {},
    ): ChestEditorPrizeItem => ({
      id,
      sourceOfferId: id * 10,
      name: `Premio ${id}`,
      kind: 'shield',
      icon: { shape: 1, variant: 'default' },
      rarity: 'RARE',
      ...overrides,
    });
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const removeButtons = (): HTMLButtonElement[] =>
      Array.from(host().querySelectorAll<HTMLButtonElement>('.prize-remove button'));

    /** Renders the list and, like the editor, drops the removed prize from the input. */
    const render = (items: ChestEditorPrizeItem[]): void => {
      fixture.componentRef.setInput('form', emptyChestEditorForm());
      fixture.componentRef.setInput('prizes', items);
      fixture.componentRef.setInput('canRemove', true);
      fixture.componentInstance.prizeRemoved.subscribe(id => {
        items = items.filter(i => i.id !== id);
        fixture.componentRef.setInput('prizes', items);
      });
      fixture.detectChanges();
    };

    it('lists each prize with its rarity and a named remove button', () => {
      render([item(1), item(2, { rarity: 'LEGENDARY' })]);

      expect(text()).toContain('Premios del cofre');
      expect(text()).toContain('Premio 2');
      expect(text()).toContain('Legendaria');
      expect(removeButtons().map(b => b.getAttribute('aria-label'))).toEqual([
        'Quitar Premio 1 del cofre',
        'Quitar Premio 2 del cofre',
      ]);
    });

    it('has no remove buttons when the prizes are fixed', () => {
      fixture.componentRef.setInput('form', emptyChestEditorForm());
      fixture.componentRef.setInput('prizes', [item(1)]);
      fixture.detectChanges();

      expect(removeButtons()).toHaveLength(0);
    });

    it('keeps the focus on the next remove button, then the previous, then the count', async () => {
      render([item(1), item(2), item(3)]);

      removeButtons()[1].click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(document.activeElement?.getAttribute('aria-label')).toBe('Quitar Premio 3 del cofre');

      removeButtons()[1].click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(document.activeElement?.getAttribute('aria-label')).toBe('Quitar Premio 1 del cofre');

      removeButtons()[0].click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(document.activeElement?.classList).toContain('preview-prizes-summary');
    });
  });
});
