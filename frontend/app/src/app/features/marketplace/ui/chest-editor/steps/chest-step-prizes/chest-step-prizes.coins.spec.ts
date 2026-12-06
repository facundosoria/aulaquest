import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { CHEST_COIN_PRIZES_ENABLED } from '../../../../data-access/chest-coin-prizes.flag';
import {
  ChestEditorFormValue,
  MAX_CHEST_PRIZES,
  emptyChestEditorForm,
} from '../../../../data-access/chest-editor-form';
import { ChestStepPrizesComponent } from './chest-step-prizes.component';

/** The "Monedas" card of the prizes step (DEC-035 H6), behind `chestCoinPrizesEnabled`. */
describe('ChestStepPrizesComponent coins prizes', () => {
  let fixture: ComponentFixture<ChestStepPrizesComponent>;
  let added: number[];
  let removed: number[];

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const card = (): HTMLElement | null => host().querySelector('.coins-card');
  const amountInput = (): HTMLInputElement =>
    host().querySelector<HTMLInputElement>('.coins-amount input')!;
  const addButton = (): HTMLButtonElement =>
    host().querySelector<HTMLButtonElement>('.coins-add generic-button button')!;
  const form = (overrides: Partial<ChestEditorFormValue> = {}): ChestEditorFormValue => ({
    ...emptyChestEditorForm(),
    name: 'Cofre',
    coinPrice: '100',
    ...overrides,
  });

  function render(enabled: boolean, value: ChestEditorFormValue = form(), frozen = false): void {
    TestBed.configureTestingModule({
      imports: [ChestStepPrizesComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: CHEST_COIN_PRIZES_ENABLED, useValue: enabled },
      ],
    });
    fixture = TestBed.createComponent(ChestStepPrizesComponent);
    added = [];
    removed = [];
    fixture.componentInstance.coinsPrizeAdded.subscribe(amount => added.push(amount));
    fixture.componentInstance.prizeRemoved.subscribe(id => removed.push(id));
    fixture.componentRef.setInput('form', value);
    fixture.componentRef.setInput('isFrozen', frozen);
    fixture.detectChanges();
  }

  function type(value: string): void {
    amountInput().value = value;
    amountInput().dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  afterEach(() => TestBed.resetTestingModule());

  it('has no coins card with the flag off', () => {
    render(false);

    expect(card()).toBeNull();
  });

  it('has no coins card in a chest whose prizes are fixed', () => {
    render(true, form(), true);

    expect(card()).toBeNull();
  });

  it('offers coins even when the course has no offer to give', () => {
    render(true);

    expect(card()!.textContent).toContain('Monedas');
    expect(host().textContent).toContain('El curso no tiene ofertas para dar como premio');
    expect(amountInput().maxLength).toBe(6);
  });

  it('shows the rarity the amount would get and adds it, clearing the field', () => {
    render(true);
    type('200');

    expect(card()!.textContent).toContain('Rareza sugerida: Épica');
    addButton().click();
    fixture.detectChanges();

    expect(added).toEqual([200]);
    expect(amountInput().value).toBe('');
  });

  it('does not add an invalid amount and says why', () => {
    render(true);
    addButton().click();
    fixture.detectChanges();

    expect(added).toEqual([]);
    expect(card()!.textContent).toContain('Ingresá un número entero de 1 a 999.999.');

    type('0');
    addButton().click();
    expect(added).toEqual([]);
  });

  it('disables "Agregar monedas" when the chest is full', () => {
    const prizes = Array.from({ length: MAX_CHEST_PRIZES }, (_, i) => ({
      id: i + 1,
      sourceOfferId: i + 1,
      rarity: 'COMMON' as const,
    }));
    render(true, form({ prizes }));

    expect(addButton().disabled).toBe(true);
  });

  it('renders already added coins prizes with icon, amount, rarity and accessible remove button', () => {
    const initialForm = form({
      prizes: [
        {
          id: 42,
          kind: 'COINS',
          sourceOfferId: null,
          coinAmount: 250,
          rarity: 'EPIC',
          suggestedRarity: 'EPIC',
          isCustomRarity: false,
        },
      ],
    });
    render(true, initialForm);

    const list = card()!.querySelector('ul.added-prizes')!;
    expect(list.getAttribute('aria-label')).toBe('Premios de monedas cargados');

    const prizeRow = card()!.querySelector('.added-prize-row')!;
    expect(prizeRow).not.toBeNull();
    expect(prizeRow.textContent).toContain('250');
    expect(prizeRow.textContent).toContain('monedas');
    expect(prizeRow.textContent).toContain('Épica');

    const icon = prizeRow.querySelector('generic-item-icon')!;
    expect(icon).not.toBeNull();

    const removeBtn = prizeRow.querySelector<HTMLButtonElement>('.prize-remove button')!;
    expect(removeBtn).not.toBeNull();
    expect(removeBtn.getAttribute('aria-label')).toBe('Quitar 250 monedas de los premios');

    removeBtn.click();
    fixture.detectChanges();

    expect(removed).toEqual([42]);

    fixture.componentRef.setInput('form', form({ prizes: [] }));
    fixture.detectChanges();

    expect(card()!.querySelector('.added-prize-row')).toBeNull();
  });
});
