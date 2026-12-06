import { ComponentFixture, TestBed } from '@angular/core/testing';
import type { CdkDragDrop } from '@angular/cdk/drag-drop';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import {
  ChestEditorFormValue,
  ChestEditorPrize,
  emptyChestEditorForm,
} from '../../../../data-access/chest-editor-form';
import { ChestEditorPrizeItem } from '../../../../data-access/chest-editor-prizes';
import {
  ChestRarityPrizeRow,
  chestRaritiesView,
} from '../../../../data-access/chest-editor-rarities';
import { ChestRarity } from '../../../../data-access/chest.models';
import { ChestStepRaritiesComponent } from './chest-step-rarities.component';

function prize(
  id: number,
  rarity: ChestRarity,
  overrides: Partial<ChestEditorPrize> = {},
): ChestEditorPrize {
  return {
    id,
    sourceOfferId: id,
    rarity,
    suggestedRarity: rarity,
    isCustomRarity: false,
    ...overrides,
  };
}

function item(value: ChestEditorPrize): ChestEditorPrizeItem {
  return {
    id: value.id,
    sourceOfferId: value.sourceOfferId,
    name: `Escudo ${value.id}`,
    kind: 'shield',
    icon: { shape: 1, variant: 'default' },
    rarity: value.rarity,
  };
}

describe('ChestStepRaritiesComponent (#14155)', () => {
  let fixture: ComponentFixture<ChestStepRaritiesComponent>;
  let form: ChestEditorFormValue;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => (host().textContent ?? '').replace(/\s+/g, ' ');
  const flush = async (): Promise<void> => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  };

  /** Renders `value`, and applies every change the step emits, as the editor does. */
  const render = (value: ChestEditorFormValue, frozen = false): void => {
    form = value;
    fixture.componentRef.setInput('form', form);
    fixture.componentRef.setInput(
      'view',
      chestRaritiesView(form, form.prizes.map(item), new Map()),
    );
    fixture.componentRef.setInput('isFrozen', frozen);
    fixture.detectChanges();
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ChestStepRaritiesComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(ChestStepRaritiesComponent);
    fixture.componentInstance.formChange.subscribe(changes => render({ ...form, ...changes }));
  });

  const start = (): ChestEditorFormValue => ({
    ...emptyChestEditorForm(),
    name: 'Cofre',
    coinPrice: '100',
    prizes: [prize(1, 'COMMON'), prize(2, 'COMMON'), prize(3, 'RARE')],
  });

  const moveButton = (prizeId: number, step: -1 | 1): HTMLButtonElement =>
    host().querySelector<HTMLButtonElement>(
      `[data-prize="${prizeId}"] button[data-move="${step}"]`,
    )!;

  it('disables the arrow that would leave the rarities, at each end', () => {
    render({
      ...start(),
      prizes: [prize(1, 'COMMON'), prize(2, 'LEGENDARY')],
    });

    expect(moveButton(1, -1).disabled).toBe(true);
    expect(moveButton(1, 1).disabled).toBe(false);
    expect(moveButton(1, 1).getAttribute('aria-label')).toBe('Subir Escudo 1 a Rara');
    expect(moveButton(2, 1).disabled).toBe(true);
    expect(moveButton(2, -1).getAttribute('aria-label')).toBe('Bajar Escudo 2 a Épica');
  });

  const prizeRow = (prizeId: number): HTMLElement =>
    host().querySelector<HTMLElement>(`[data-prize="${prizeId}"]`)!;
  const press = (target: HTMLElement, key: string): void => {
    target.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
  };

  it('moves with the arrow, leaves the focus on the moved prize and says where it went', async () => {
    render(start());

    moveButton(1, 1).click();
    await flush();

    expect(form.prizes[0]).toMatchObject({ rarity: 'RARE', isCustomRarity: true });
    // On the prize, not on its arrow: the arrows would cover the new probability (#14228).
    expect(document.activeElement).toBe(prizeRow(1));
    // Rare has 2 prizes and Common 1: 60 / 85 and 25 / 85 / 2.
    expect(host().querySelector('[role="status"]')!.textContent).toContain(
      'Escudo 1 pasó a Rara: 14,71 %.',
    );
  });

  it('puts one Tab stop per prize, after the four weights, and none on its arrows (#14228)', () => {
    render(start());

    const stops = Array.from(
      host().querySelectorAll<HTMLElement>('input, button, [tabindex]'),
    ).filter(element => element.tabIndex >= 0 && !(element as HTMLButtonElement).disabled);
    const kinds = stops
      .map(element =>
        element.matches('.column-weight input')
          ? 'weight'
          : element.matches('.prize')
            ? 'prize'
            : '',
      )
      .filter(Boolean);

    expect(kinds).toEqual(['weight', 'weight', 'weight', 'weight', 'prize', 'prize', 'prize']);
    expect(moveButton(1, 1).tabIndex).toBe(-1);
    expect(prizeRow(1).getAttribute('aria-describedby')).toBeTruthy();
  });

  it('moves a prize with ← and → at once and keeps the focus on it (#14228)', async () => {
    render(start());
    prizeRow(1).focus();

    // Common is the first rarity: ← has nowhere to go.
    press(prizeRow(1), 'ArrowLeft');
    await flush();
    expect(form.prizes[0].rarity).toBe('COMMON');

    press(prizeRow(1), 'ArrowRight');
    await flush();
    expect(form.prizes[0]).toMatchObject({ rarity: 'RARE', isCustomRarity: true });
    expect(document.activeElement).toBe(prizeRow(1));

    press(prizeRow(1), 'ArrowLeft');
    await flush();
    expect(form.prizes[0].rarity).toBe('COMMON');
  });

  it('goes up and down through the prizes of a column and stops at its ends (#14228)', () => {
    render(start());
    prizeRow(1).focus();

    press(prizeRow(1), 'ArrowUp');
    expect(document.activeElement).toBe(prizeRow(1));
    press(prizeRow(1), 'ArrowDown');
    expect(document.activeElement).toBe(prizeRow(2));
    // Prize 3 is Rare: the column of Common ends at prize 2.
    press(prizeRow(2), 'ArrowDown');
    expect(document.activeElement).toBe(prizeRow(2));
    press(prizeRow(2), 'ArrowUp');
    expect(document.activeElement).toBe(prizeRow(1));
  });

  it('adds or takes 1 from a weight with ↑ and ↓, within 0 and 1000 (#14228)', () => {
    render({ ...start(), rarityWeights: { common: '1000', rare: '0', epic: '', legendary: '3' } });
    const weight = (index: number): HTMLInputElement =>
      host().querySelectorAll<HTMLInputElement>('.column-weight input')[index];

    press(weight(0), 'ArrowUp');
    press(weight(1), 'ArrowDown');
    expect(form.rarityWeights).toMatchObject({ common: '1000', rare: '0' });

    press(weight(0), 'ArrowDown');
    press(weight(2), 'ArrowUp');
    press(weight(3), 'ArrowUp');
    expect(form.rarityWeights).toEqual({ common: '999', rare: '0', epic: '1', legendary: '4' });
  });

  it('shows every prize in one line, with no undo and no mark of its suggestion (#14228)', () => {
    render({
      ...start(),
      prizes: [
        prize(1, 'EPIC', { suggestedRarity: 'COMMON', isCustomRarity: true }),
        prize(2, 'COMMON'),
      ],
    });

    expect(text()).not.toContain('Sugerida');
    expect(text()).not.toContain('Elegida');
    expect(host().querySelector('.prize generic-icon[name="undo"]')).toBeNull();
    // Only the two arrows of each prize.
    expect(host().querySelectorAll('.prize button[data-move]')).toHaveLength(4);
    const tooltip = host().querySelector('[data-prize="1"] generic-tooltip')!;
    expect(tooltip.querySelector('.prize-name')!.textContent).toContain('Escudo 1');
  });

  it('drops a dragged prize in another column, and ignores a drop in its own column', () => {
    render(start());
    const step = fixture.componentInstance as unknown as {
      dropped(event: CdkDragDrop<ChestRarity, ChestRarity, ChestRarityPrizeRow>): void;
    };
    const row = chestRaritiesView(form, form.prizes.map(item), new Map()).columns[0].rows[0];
    const list = (rarity: ChestRarity): { data: ChestRarity } => ({ data: rarity });

    step.dropped({
      item: { data: row },
      container: list('COMMON'),
      previousContainer: list('COMMON'),
    } as unknown as CdkDragDrop<ChestRarity, ChestRarity, ChestRarityPrizeRow>);
    expect(form.prizes[0].rarity).toBe('COMMON');

    const epic = list('EPIC');
    step.dropped({
      item: { data: row },
      container: epic,
      previousContainer: list('COMMON'),
    } as unknown as CdkDragDrop<ChestRarity, ChestRarity, ChestRarityPrizeRow>);
    expect(form.prizes[0]).toMatchObject({ rarity: 'EPIC', isCustomRarity: true });
    expect(form.prizes.map(p => p.id)).toEqual([1, 2, 3]);
  });

  it('names each weight field by its rarity for a screen reader', () => {
    render(start());

    const names = Array.from(host().querySelectorAll<HTMLInputElement>('.column-weight input')).map(
      input => input.labels?.[0]?.textContent?.trim(),
    );

    expect(names).toEqual(['Peso de Común', 'Peso de Rara', 'Peso de Épica', 'Peso de Legendaria']);
  });

  it('shows a weight error once the field loses the focus, not while typing', () => {
    render(start());
    const field = host().querySelectorAll<HTMLElement>('.column-weight generic-input')[1];
    const input = field.querySelector('input')!;

    input.value = '';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(form.rarityWeights.rare).toBe('');
    expect(text()).not.toContain('Ingresá un número entero de 0 a 1000.');

    field.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    fixture.detectChanges();
    expect(text()).toContain('Ingresá un número entero de 0 a 1000.');
  });

  it('shows only the share next to the weight, 0 % with no warning when it takes no part', () => {
    render({ ...start(), rarityWeights: { common: '60', rare: '0', epic: '12', legendary: '3' } });

    const shares = Array.from(host().querySelectorAll<HTMLElement>('.column-share')).map(share =>
      (share.textContent ?? '').replace(/\s+/g, ' ').trim(),
    );
    const columns = host().querySelectorAll<HTMLElement>('.column-top');
    // Rara has prizes and weight 0; Épica has weight and no prizes.
    expect(shares[1]).toBe('Parte del sorteo: 0 %');
    expect(shares[2]).toBe('Parte del sorteo: 0 %');
    expect(host().querySelector('.column-share generic-icon')).toBeNull();
    expect(columns[2].querySelector('.column-count')!.textContent).toContain('Sin premios');
    expect(columns[2].textContent).not.toContain('este peso no entra en el sorteo');
  });

  it('says what the step is for, with its help beside the text and not inside it', () => {
    render(start());

    const intro = host().querySelector('.step-intro')!;
    const help = host().querySelector<HTMLButtonElement>('.title-row app-help-hint button')!;
    expect(intro.textContent).toContain('Asigná rarezas y pesos');
    expect(help.getAttribute('aria-label')).toBe('Ayuda: Rarezas y pesos');
    expect(intro.contains(help)).toBe(false);
  });

  it('shows the error of a chest that cannot be drawn only after "Siguiente"', () => {
    render({ ...start(), rarityWeights: { common: '0', rare: '0', epic: '12', legendary: '3' } });
    expect(host().querySelector('[data-step-error]')).toBeNull();

    fixture.componentRef.setInput('touched', true);
    fixture.detectChanges();

    expect(host().querySelector('[data-step-error]')!.textContent).toContain(
      'Ninguna rareza con premios tiene peso',
    );
    expect(text()).toContain('—');
  });

  it('offers "Volver a lo sugerido" only while a prize is out of its suggestion', async () => {
    render(start());
    expect(text()).not.toContain('Volver a lo sugerido');

    moveButton(2, 1).click();
    await flush();
    const resuggest = Array.from(host().querySelectorAll('.step-tools generic-button')).find(
      button => button.textContent?.includes('Volver a lo sugerido'),
    )!;
    resuggest.querySelector('button')!.click();
    await flush();

    expect(form.prizes.every(p => !p.isCustomRarity)).toBe(true);
    expect(text()).not.toContain('Volver a lo sugerido');
    expect(document.activeElement).toBe(host().querySelector('.reset-weights button'));
  });

  it('is read only in a published or deactivated chest', () => {
    render(start(), true);

    expect(text()).toContain('Los premios y pesos de rareza quedan fijos');
    expect(text()).not.toContain('Mové un premio');
    expect(host().querySelector('[data-move]')).toBeNull();
    expect(host().querySelector('.step-tools')).toBeNull();
    expect(host().querySelector('.drop-hint')).toBeNull();
    expect(host().querySelector('.prize.cdk-drag-disabled')).not.toBeNull();
    expect(
      Array.from(host().querySelectorAll<HTMLInputElement>('.column-weight input')).every(
        input => input.disabled,
      ),
    ).toBe(true);
  });
});
