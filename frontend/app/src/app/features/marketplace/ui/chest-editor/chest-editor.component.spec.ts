import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ChestCatalogOffer } from '../../data-access/chest-editor-prizes';
import { ChestResponse } from '../../data-access/chest.models';
import { FakeOfferPicker, fakeOfferPicker } from '../../data-access/offer-picker.testing';
import { ChestEditorComponent } from './chest-editor.component';

describe('ChestEditorComponent', () => {
  let fixture: ComponentFixture<ChestEditorComponent>;
  let component: ChestEditorComponent;

  const text = (): string =>
    ((fixture.nativeElement as HTMLElement).textContent ?? '').replace(/\s+/g, ' ');

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ChestEditorComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ChestEditorComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('courseId', 'c-prog4');
  });

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  it('renders all four stepper steps and the preview', () => {
    fixture.detectChanges();

    const stepperText = text();
    expect(stepperText).toContain('Datos');
    expect(stepperText).toContain('Premios');
    expect(stepperText).toContain('Rarezas');
    expect(stepperText).toContain('Revisar');

    expect(host().querySelector('app-chest-step-data')).not.toBeNull();
    expect(host().querySelector('app-chest-preview')).not.toBeNull();
    expect(component.step()).toBe(0);
    expect(component.nextStepLabel()).toBe('Siguiente: Premios');
    expect(component.prevStepLabel()).toBe('Cancelar');
  });

  it('prevents advancing to step 1 when step 0 is invalid', () => {
    fixture.detectChanges();

    component.next();
    fixture.detectChanges();

    expect(component.step()).toBe(0);
    expect(component.dataStepTouched()).toBe(true);
    expect(text()).toContain('El nombre es obligatorio.');
  });

  it('advances to step 1 when step 0 is valid and allows going back', () => {
    fixture.detectChanges();

    component.patch({
      name: 'Cofre Épico',
      coinPrice: '100',
    });
    fixture.detectChanges();

    component.next();
    fixture.detectChanges();

    expect(component.step()).toBe(1);
    expect(component.prevStepLabel()).toBe('Volver a Datos');
    expect(component.nextStepLabel()).toBe('Siguiente: Rarezas');
    expect(host().querySelector('app-chest-step-prizes')).not.toBeNull();
    expect(text()).not.toContain('Task #');

    component.back();
    fixture.detectChanges();

    expect(component.step()).toBe(0);
    expect(component.value().name).toBe('Cofre Épico');
    expect(component.value().coinPrice).toBe('100');
  });

  it('emits cancelled when back is clicked on step 0', () => {
    let cancelled = false;
    component.cancelled.subscribe(() => {
      cancelled = true;
    });

    fixture.detectChanges();
    component.back();

    expect(cancelled).toBe(true);
  });

  it('prevents direct navigation to subsequent steps when step 0 is invalid', () => {
    fixture.detectChanges();

    component.goTo(2);
    fixture.detectChanges();

    expect(component.step()).toBe(0);
    expect(component.dataStepTouched()).toBe(true);
  });

  it('tracks isDirty correctly when fields change', () => {
    fixture.detectChanges();
    expect(component.isDirty()).toBe(false);

    component.patch({ name: 'Nuevo Nombre' });
    fixture.detectChanges();
    expect(component.isDirty()).toBe(true);

    component.patch({ name: '' });
    fixture.detectChanges();
    expect(component.isDirty()).toBe(false);
  });

  it('populates form and detects frozen status when editing an existing published chest', () => {
    const existingChest: ChestResponse = {
      chestId: 99,
      courseId: 'c-prog4',
      name: 'Cofre Antiguo',
      description: 'Publicado previamente',
      coinPrice: 300,
      showProbabilities: true,
      status: 'PUBLISHED',
      version: 2,
      createdAt: '2026-01-01T00:00:00Z',
      updatedAt: '2026-01-01T00:00:00Z',
      rarityWeights: { common: 60, rare: 25, epic: 12, legendary: 3 },
      prizes: [],
      warnings: [],
    };

    fixture.componentRef.setInput('initialChest', existingChest);
    fixture.detectChanges();

    expect(component.value().name).toBe('Cofre Antiguo');
    expect(component.value().coinPrice).toBe('300');
    expect(component.frozen()).toBe(true);
    expect(text()).toContain(
      'Los premios y pesos de rareza quedan fijos porque este cofre ya fue publicado.',
    );
  });

  describe('prizes step (#14154)', () => {
    /** A course offer as the manage catalog sends it. */
    const rawOffer = (
      id: number,
      coinPrice: number,
      overrides: Partial<ChestCatalogOffer> = {},
    ): ChestCatalogOffer => ({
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
      ...overrides,
    });
    let picker: FakeOfferPicker;

    const toStep1 = (): void => {
      component.patch({ name: 'Cofre', coinPrice: '100' });
      component.next();
      fixture.detectChanges();
    };

    beforeEach(() => {
      picker = fakeOfferPicker([rawOffer(1, 50), rawOffer(2, 300)]);
      fixture.componentRef.setInput('prizePicker', picker);
    });

    it('hands the grid the page the server sent', () => {
      fixture.detectChanges();

      expect(component.pickerOffers().map(offer => offer.option.id)).toEqual([1, 2]);

      picker.offers.set([rawOffer(9, 20)]);

      expect(component.pickerOffers().map(offer => offer.option.id)).toEqual([9]);
    });

    it('keeps a prize picked on another page, with its name and its value', () => {
      fixture.detectChanges();
      toStep1();
      component.toggleOffer(2);
      // The professor goes to another page of the grid: offer 2 is no longer on it.
      picker.offers.set([rawOffer(9, 20)]);
      fixture.detectChanges();

      expect(host().querySelector('app-chest-preview')!.textContent).toContain('Escudo 2');
      // At 250 coins, an offer worth 300 is suggested Rare: its value was kept.
      component.patch({ coinPrice: '250' });
      expect(component.value().prizes[0]).toMatchObject({ sourceOfferId: 2, rarity: 'RARE' });
    });

    it('forgets the picked offers in another course', () => {
      fixture.detectChanges();
      toStep1();
      component.toggleOffer(2);
      picker.offers.set([]);
      fixture.componentRef.setInput('courseId', 'c-other');
      fixture.detectChanges();

      expect(component.prizeItems()[0]?.name).toBe('');
    });

    it('does not move on to Rarezas without a prize, and says why', () => {
      fixture.detectChanges();
      toStep1();

      component.next();
      fixture.detectChanges();

      expect(component.step()).toBe(1);
      expect(text()).toContain('Elegí al menos un premio para el cofre.');
    });

    it('adds and removes a prize with the suggested rarity, then moves on', () => {
      fixture.detectChanges();
      toStep1();

      component.toggleOffer(2);
      expect(component.value().prizes).toEqual([
        {
          id: 1,
          sourceOfferId: 2,
          rarity: 'LEGENDARY',
          suggestedRarity: 'LEGENDARY',
          isCustomRarity: false,
        },
      ]);

      component.toggleOffer(2);
      expect(component.value().prizes).toEqual([]);

      component.toggleOffer(1);
      component.next();
      expect(component.step()).toBe(2);
    });

    it('suggests the rarities again when the price changes', () => {
      fixture.detectChanges();
      toStep1();
      component.toggleOffer(2);

      component.patch({ coinPrice: '250' });

      expect(component.value().prizes[0]).toMatchObject({
        rarity: 'RARE',
        suggestedRarity: 'RARE',
      });
    });

    it('does not let the stepper jump past an empty prizes step', () => {
      fixture.detectChanges();
      component.patch({ name: 'Cofre', coinPrice: '100' });

      component.goTo(3);

      expect(component.step()).toBe(1);
      expect(component.prizesStepTouched()).toBe(true);
    });

    it('lists the prizes in the preview and takes one out from there', () => {
      fixture.detectChanges();
      toStep1();
      component.toggleOffer(1);
      component.toggleOffer(2);
      fixture.detectChanges();

      const preview = host().querySelector('app-chest-preview')!;
      expect(preview.textContent).toContain('Escudo 1');
      expect(preview.textContent).toContain('Escudo 2');

      preview.querySelector<HTMLButtonElement>('.prize-remove button')!.click();
      fixture.detectChanges();

      expect(component.value().prizes.map(p => p.sourceOfferId)).toEqual([2]);
    });

    it('lets a saved prize whose copy is a boost by duration stay in the chest', () => {
      const draft: ChestResponse = {
        chestId: 7,
        courseId: 'c-prog4',
        name: 'Borrador',
        coinPrice: 100,
        showProbabilities: true,
        status: 'DRAFT',
        version: 1,
        createdAt: '2026-01-01T00:00:00Z',
        updatedAt: '2026-01-01T00:00:00Z',
        rarityWeights: { common: 60, rare: 25, epic: 12, legendary: 3 },
        prizes: [
          {
            prizeId: 70,
            rewardKind: 'ITEM',
            position: 0,
            rarity: 'COMMON',
            suggestedRarity: 'COMMON',
            probability: 100,
            sourceOfferId: 3,
            itemValue: 80,
            itemType: 'BOOST_XP',
            boostMode: 'TTL',
            multiplier: 2,
            name: 'XP de fin de semana',
          },
        ],
        warnings: [],
      };
      fixture.componentRef.setInput('initialChest', draft);
      fixture.detectChanges();
      component.next();

      component.next();
      fixture.detectChanges();

      expect(component.step()).toBe(2);
      expect(text()).not.toContain('no pueden ser premio');
    });

    it('changes nothing in a published chest', () => {
      fixture.componentRef.setInput('isFrozen', true);
      fixture.detectChanges();

      component.toggleOffer(1);
      component.addCoinsPrize(50);
      component.removePrize(1);

      expect(component.value().prizes).toEqual([]);
    });

    it('adds a coins prize that the preview shows as the coin named by its amount', () => {
      component.patch({ name: 'Cofre', coinPrice: '100' });
      component.addCoinsPrize(1500);
      fixture.detectChanges();

      expect(component.value().prizes[0]).toMatchObject({ kind: 'COINS', coinAmount: 1500 });
      const row = host().querySelector('app-chest-preview .prize-row')!;
      expect(row.textContent).toContain('1.500 monedas');
      expect(row.textContent).toContain('Legendaria');

      component.removePrize(component.value().prizes[0].id);
      expect(component.value().prizes).toEqual([]);
    });

    it('adds an XP prize in its suggested rarity that the preview names by its amount (DEC-033)', () => {
      component.patch({ name: 'Cofre', coinPrice: '100' });
      component.addXpPrize(120);
      fixture.detectChanges();

      expect(component.value().prizes[0]).toMatchObject({
        kind: 'XP',
        xpAmount: 120,
        rarity: 'RARE',
        suggestedRarity: 'RARE',
        isCustomRarity: false,
      });
      const row = host().querySelector('app-chest-preview .prize-row')!;
      expect(row.textContent).toContain('120 XP');
      expect(row.textContent).toContain('Rara');
    });

    it('names the XP prizes among the sent ones for the server errors', () => {
      component.patch({ name: 'Cofre', coinPrice: '100' });
      component.addXpPrize(300);
      let names: readonly string[] = [];
      component.submitted.subscribe(event => (names = event.prizeNames));

      component.act('saveDraft');

      expect(names).toEqual(['300 XP']);
    });
  });

  describe('single layout (side panel)', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('layout', 'single');
    });

    const button = (label: string): HTMLButtonElement | undefined =>
      Array.from(host().querySelectorAll('button')).find(candidate =>
        candidate.textContent?.trim().startsWith(label),
      );

    it('draws the data and the folded sections on one screen, without stepper or side preview', () => {
      fixture.detectChanges();

      expect(host().querySelector('generic-stepper')).toBeNull();
      expect(host().querySelector('.form-card')).toBeNull();
      expect(host().querySelector('app-chest-step-data')).not.toBeNull();
      expect(host().querySelectorAll('generic-disclosure').length).toBe(3);
      expect(text()).toContain('Todavía sin premios');
    });

    it('opens the folded section of a field the server refused', () => {
      fixture.detectChanges();
      expect(component.prizesOpen()).toBe(false);

      fixture.componentRef.setInput('serverErrors', { prizes: 'No se puede premiar eso.' });
      fixture.detectChanges();

      expect(component.prizesOpen()).toBe(true);
    });

    it('keeps cancel, save and publish in view, and cancel leaves the editor', () => {
      let cancelled = 0;
      component.cancelled.subscribe(() => cancelled++);
      fixture.detectChanges();

      expect(button('Guardar borrador')).toBeDefined();
      expect(button('Publicar cofre')).toBeDefined();
      button('Cancelar')?.click();

      expect(cancelled).toBe(1);
    });

    it('opens the section with the problem when publishing is refused', () => {
      fixture.detectChanges();
      component.patch({ name: 'Cofre Épico', coinPrice: '100' });
      expect(component.prizesOpen()).toBe(false);

      button('Publicar cofre')?.click();
      fixture.detectChanges();

      expect(component.prizesOpen()).toBe(true);
    });

    it('renders warnings as a list inside a single callout when present', () => {
      const offer = (id: number, coinPrice: number): ChestCatalogOffer => ({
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
      });
      fixture.componentRef.setInput(
        'prizePicker',
        fakeOfferPicker([offer(1, 50), offer(2, 120), offer(3, 300)]),
      );
      component.patch({ name: 'Cofre', coinPrice: '100' });
      component.toggleOffer(2);
      component.toggleOffer(3);
      fixture.detectChanges();

      expect(component.warningTexts().length).toBeGreaterThan(1);
      const callouts = host().querySelectorAll('generic-callout[tone="warning"].single-warning');
      expect(callouts.length).toBe(1);
      expect(callouts[0].textContent).toContain('Advertencias de configuración');
      const listItems = callouts[0].querySelectorAll('ul.warnings-list li');
      expect(listItems.length).toBe(component.warningTexts().length);
    });

    it('renders no warning callout when there are no warnings', () => {
      fixture.detectChanges();
      const callout = host().querySelector('generic-callout[tone="warning"].single-warning');
      expect(callout).toBeNull();
    });
  });
});
