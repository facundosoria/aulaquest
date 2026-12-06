import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ChestCatalogOffer } from '../../data-access/chest-editor-prizes';
import { ChestResponse } from '../../data-access/chest.models';
import { fakeOfferPicker } from '../../data-access/offer-picker.testing';
import { ChestEditorComponent } from './chest-editor.component';

/** A course offer as the manage catalog sends it. */
function rawOffer(id: number, coinPrice: number): ChestCatalogOffer {
  return {
    id,
    courseId: 'c-prog4',
    templateId: 'shield-basic',
    itemType: 'SHIELD',
    name: `Escudo ${id}`,
    coinPrice,
    unitsSold: 0,
    limitedStock: false,
    active: true,
    configuration: { charges: 1, applicableChallenges: 'ALL' },
  };
}

describe('ChestEditorComponent: rarities step (#14155)', () => {
  let fixture: ComponentFixture<ChestEditorComponent>;
  let component: ChestEditorComponent;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => (host().textContent ?? '').replace(/\s+/g, ' ');

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ChestEditorComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ChestEditorComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('courseId', 'c-prog4');
    // At 100 coins: 50 is Common, 120 Rare, 300 Legendary.
    fixture.componentRef.setInput(
      'prizePicker',
      fakeOfferPicker([rawOffer(1, 50), rawOffer(2, 120), rawOffer(3, 300)]),
    );
    fixture.detectChanges();
  });

  /** Data and prizes filled in, on the rarities step. */
  const toRarities = (...offerIds: number[]): void => {
    component.patch({ name: 'Cofre', coinPrice: '100' });
    for (const id of offerIds) component.toggleOffer(id);
    component.goTo(2);
    fixture.detectChanges();
  };

  it('shows the four columns with the prizes in their suggested rarity', () => {
    toRarities(1, 2, 3);

    const heads = Array.from(host().querySelectorAll<HTMLElement>('.column-top'));
    const lists = Array.from(host().querySelectorAll<HTMLElement>('.column-body'));
    expect(heads.map(head => head.querySelector('.column-title')?.textContent?.trim())).toEqual([
      'Común',
      'Rara',
      'Épica',
      'Legendaria',
    ]);
    expect(lists[0].textContent).toContain('Escudo 1');
    expect(lists[1].textContent).toContain('Escudo 2');
    expect(lists[2].textContent).toContain('Soltá un premio acá');
    expect(lists[3].textContent).toContain('Escudo 3');
    // 60 + 25 + 3 = 88: Common 68,18 %, Rare 28,41 %, Legendary 3,41 %.
    expect(heads[0].textContent).toContain('68,18\u00a0%');
    expect(heads[2].querySelector('.column-count')?.textContent).toContain('Sin premios');
    expect(heads[2].querySelector('.column-share')?.textContent).toContain('0\u00a0%');
  });

  it('moves a prize with its arrow, keeps it there when the price changes, and goes back', () => {
    toRarities(1, 2);

    host().querySelector<HTMLButtonElement>('[data-prize="1"] button[data-move="1"]')!.click();
    fixture.detectChanges();

    expect(component.value().prizes[0]).toMatchObject({ rarity: 'RARE', isCustomRarity: true });
    expect(host().querySelectorAll('.column-body')[1].textContent).toContain('Escudo 1');

    component.patch({ coinPrice: '40' });
    expect(component.value().prizes[0]).toMatchObject({
      rarity: 'RARE',
      suggestedRarity: 'RARE',
      isCustomRarity: true,
    });

    component.patch({ coinPrice: '100' });
    component.goTo(2);
    fixture.detectChanges();
    const resuggest = Array.from(host().querySelectorAll<HTMLElement>('.step-tools generic-button'))
      .find(button => button.textContent?.includes('Volver a lo sugerido'))!
      .querySelector('button')!;
    resuggest.click();
    fixture.detectChanges();

    expect(component.value().prizes[0]).toMatchObject({ rarity: 'COMMON', isCustomRarity: false });
  });

  it('starts a prize added after the rarities step in its suggested rarity', () => {
    toRarities(1);
    component.goTo(1);
    component.toggleOffer(3);

    expect(component.value().prizes[1]).toMatchObject({
      rarity: 'LEGENDARY',
      isCustomRarity: false,
    });
  });

  it('does not move on to Revisar with a weight out of range', () => {
    toRarities(1);
    component.patch({ rarityWeights: { ...component.value().rarityWeights, rare: '1001' } });

    component.next();
    fixture.detectChanges();

    expect(component.step()).toBe(2);
    expect(text()).toContain('Ingresá un número entero de 0 a 1000.');
  });

  it('does not move on to Revisar when nothing can be drawn, and says why', () => {
    toRarities(1);
    component.patch({ rarityWeights: { ...component.value().rarityWeights, common: '0' } });

    component.next();
    fixture.detectChanges();

    expect(component.step()).toBe(2);
    expect(text()).toContain('Ninguna rareza con premios tiene peso');
    expect(host().querySelectorAll('.column-share')[0].textContent).toContain('0\u00a0%');
    expect(component.raritiesView().summary).toBeNull();
  });

  it('sets the weights back to 60/25/12/3 without moving the prizes', () => {
    toRarities(1, 2);
    host().querySelector<HTMLButtonElement>('[data-prize="1"] button[data-move="1"]')!.click();
    component.patch({ rarityWeights: { common: '0', rare: '1', epic: '2', legendary: '3' } });
    fixture.detectChanges();

    host().querySelector<HTMLButtonElement>('.reset-weights button')!.click();
    fixture.detectChanges();

    expect(component.value().rarityWeights).toEqual({
      common: '60',
      rare: '25',
      epic: '12',
      legendary: '3',
    });
    expect(component.value().prizes[0].rarity).toBe('RARE');
  });

  it('shows the probability of each prize and the average value in the preview', () => {
    toRarities(1, 2);

    const preview = host().querySelector('app-chest-preview')!;
    // 60 + 25 = 85: 70,59 % and 29,41 %; average (60 * 50 + 25 * 120) / 85 = 70,59 coins.
    expect(preview.textContent).toContain('70,59\u00a0%');
    expect(preview.textContent).toContain('29,41\u00a0%');
    expect(preview.textContent).toContain('Valor promedio');
    expect(preview.textContent).toContain('70,59\u00a0% del precio');
  });

  it('shows a published chest read only, with its weights and prizes fixed', () => {
    const published: ChestResponse = {
      chestId: 9,
      courseId: 'c-prog4',
      name: 'Publicado',
      coinPrice: 100,
      showProbabilities: true,
      status: 'PUBLISHED',
      version: 2,
      createdAt: '2026-01-01T00:00:00Z',
      updatedAt: '2026-01-01T00:00:00Z',
      rarityWeights: { common: 60, rare: 25, epic: 12, legendary: 3 },
      prizes: [
        {
          prizeId: 90,
          rewardKind: 'ITEM',
          position: 0,
          rarity: 'EPIC',
          suggestedRarity: 'COMMON',
          probability: 100,
          sourceOfferId: 1,
          itemValue: 50,
          itemType: 'SHIELD',
          name: 'Escudo guardado',
        },
      ],
      warnings: [],
    };
    fixture.componentRef.setInput('initialChest', published);
    fixture.detectChanges();
    component.goTo(2);
    fixture.detectChanges();

    expect(text()).toContain('Los premios y pesos de rareza quedan fijos');
    expect(host().querySelector('[data-move]')).toBeNull();
    expect(host().querySelector('.reset-weights')).toBeNull();
    expect(
      Array.from(host().querySelectorAll<HTMLInputElement>('.column-weight input')).every(
        input => input.disabled,
      ),
    ).toBe(true);

    component.patch({ rarityWeights: { common: '0', rare: '0', epic: '0', legendary: '0' } });
    expect(component.value().rarityWeights.common).toBe('60');
    expect(component.isDirty()).toBe(false);
  });
});
