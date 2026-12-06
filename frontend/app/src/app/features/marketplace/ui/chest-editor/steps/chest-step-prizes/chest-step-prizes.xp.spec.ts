import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { afterEach, describe, expect, it } from 'vitest';

import { GenericButton, GenericItemIcon, GenericSelect } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { CHEST_COIN_PRIZES_ENABLED } from '../../../../data-access/chest-coin-prizes.flag';
import {
  ChestEditorFormValue,
  MAX_CHEST_PRIZES,
  emptyChestEditorForm,
} from '../../../../data-access/chest-editor-form';
import { CHEST_XP_PRIZES_ENABLED } from '../../../../data-access/chest-xp-prizes.flag';
import { ChestStepPrizesComponent } from './chest-step-prizes.component';

/** The "XP" card of the prizes step (DEC-033), behind `chestXpPrizesEnabled`. */
describe('ChestStepPrizesComponent XP prizes', () => {
  let fixture: ComponentFixture<ChestStepPrizesComponent>;
  let added: number[];
  let removed: number[];

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const card = (): HTMLElement | null => host().querySelector('.xp-card');
  const amountInput = (): HTMLInputElement =>
    host().querySelector<HTMLInputElement>('.xp-amount input')!;
  const addButton = (): HTMLButtonElement =>
    host().querySelector<HTMLButtonElement>('.xp-card generic-button button')!;
  const variantOf = (selector: string): string =>
    (
      fixture.debugElement.query(By.css(selector)).query(By.directive(GenericButton))
        .componentInstance as GenericButton
    ).variant();
  const form = (overrides: Partial<ChestEditorFormValue> = {}): ChestEditorFormValue => ({
    ...emptyChestEditorForm(),
    name: 'Cofre',
    coinPrice: '100',
    ...overrides,
  });

  function render(
    enabled: boolean,
    value: ChestEditorFormValue = form(),
    frozen = false,
    coins = false,
  ): void {
    TestBed.configureTestingModule({
      imports: [ChestStepPrizesComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: CHEST_COIN_PRIZES_ENABLED, useValue: coins },
        { provide: CHEST_XP_PRIZES_ENABLED, useValue: enabled },
      ],
    });
    fixture = TestBed.createComponent(ChestStepPrizesComponent);
    added = [];
    removed = [];
    fixture.componentInstance.xpPrizeAdded.subscribe(amount => added.push(amount));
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

  function add(): void {
    addButton().click();
    fixture.detectChanges();
  }

  afterEach(() => TestBed.resetTestingModule());

  it('has no XP card with the flag off', () => {
    render(false);

    expect(card()).toBeNull();
  });

  it('has no XP card in a chest whose prizes are fixed', () => {
    render(true, form(), true);

    expect(card()).toBeNull();
  });

  it('offers XP with its sprite even when the course has no offer to give', () => {
    render(true);

    expect(card()!.textContent).toContain('XP');
    expect(card()!.textContent).toContain('No desbloquea nodos ni cuenta para la racha.');
    expect(host().textContent).toContain('El curso no tiene ofertas para dar como premio');
    expect(amountInput().maxLength).toBe(6);
    const icon = fixture.debugElement.query(By.css('.xp-card')).query(By.directive(GenericItemIcon))
      .componentInstance as GenericItemIcon;
    expect(icon.kind()).toBe('xp');
  });

  it('asks only for the amount: no rarity to pick', () => {
    render(true);

    expect(
      fixture.debugElement.query(By.css('.xp-card')).query(By.directive(GenericSelect)),
    ).toBeNull();
  });

  it('shows the rarity the typed amount suggests at the current price, as for coins', () => {
    render(true);
    expect(card()!.textContent).toContain('De 1 a 999.999 XP.');

    type('150');
    expect(card()!.textContent).toContain('Rareza sugerida: Épica');
  });

  it('adds the typed amount and clears the field', () => {
    render(true);
    type('1500');
    add();

    expect(added).toEqual([1500]);
    expect(amountInput().value).toBe('');
  });

  it('does not add an invalid amount and says why', () => {
    render(true);
    add();

    expect(added).toEqual([]);
    expect(card()!.textContent).toContain('Ingresá un número entero de 1 a 999.999.');

    type('0');
    add();
    expect(added).toEqual([]);
  });

  it('has the same button as the coins card', () => {
    render(true, form(), false, true);

    expect(variantOf('.xp-card')).toBe(variantOf('.coins-card'));
    expect(variantOf('.xp-card')).toBe('primary');
  });

  it('disables "Agregar XP" when the chest is full', () => {
    const prizes = Array.from({ length: MAX_CHEST_PRIZES }, (_, i) => ({
      id: i + 1,
      sourceOfferId: i + 1,
      rarity: 'COMMON' as const,
    }));
    render(true, form({ prizes }));

    expect(addButton().disabled).toBe(true);
  });

  it('renders already added XP prizes with icon, amount, rarity and accessible remove button', () => {
    const initialForm = form({
      prizes: [
        {
          id: 55,
          kind: 'XP',
          sourceOfferId: null,
          xpAmount: 500,
          rarity: 'RARE',
          suggestedRarity: 'RARE',
          isCustomRarity: false,
        },
      ],
    });
    render(true, initialForm);

    const list = card()!.querySelector('ul.added-prizes')!;
    expect(list.getAttribute('aria-label')).toBe('Premios de XP cargados');

    const prizeRow = card()!.querySelector('.added-prize-row')!;
    expect(prizeRow).not.toBeNull();
    expect(prizeRow.textContent).toContain('500');
    expect(prizeRow.textContent).toContain('XP');
    expect(prizeRow.textContent).toContain('Rara');

    const icon = prizeRow.querySelector('generic-item-icon')!;
    expect(icon).not.toBeNull();

    const removeBtn = prizeRow.querySelector<HTMLButtonElement>('.prize-remove button')!;
    expect(removeBtn).not.toBeNull();
    expect(removeBtn.getAttribute('aria-label')).toBe('Quitar 500 XP de los premios');

    removeBtn.click();
    fixture.detectChanges();

    expect(removed).toEqual([55]);

    fixture.componentRef.setInput('form', form({ prizes: [] }));
    fixture.detectChanges();

    expect(card()!.querySelector('.added-prize-row')).toBeNull();
  });
});
