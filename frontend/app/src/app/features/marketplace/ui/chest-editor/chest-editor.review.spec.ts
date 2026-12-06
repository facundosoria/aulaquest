import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ChestCatalogOffer } from '../../data-access/chest-editor-prizes';
import { ChestEditorSaveError, ChestEditorSubmit } from '../../data-access/chest-editor-session';
import { ChestResponse, ChestStatus } from '../../data-access/chest.models';
import { FakeOfferPicker, fakeOfferPicker } from '../../data-access/offer-picker.testing';
import { ChestEditorComponent } from './chest-editor.component';

/** A course offer as the manage catalog sends it. */
function rawOffer(id: number, coinPrice: number, availableStock?: number): ChestCatalogOffer {
  return {
    id,
    courseId: 'c-prog4',
    templateId: 'shield-basic',
    itemType: 'SHIELD',
    name: `Escudo ${id}`,
    coinPrice,
    unitsSold: 0,
    limitedStock: availableStock !== undefined,
    availableStock,
    active: true,
    configuration: { charges: 1, applicableChallenges: 'ALL' },
  };
}

/** A saved chest with one prize of offer 1. */
function savedChest(status: ChestStatus): ChestResponse {
  return {
    chestId: 42,
    courseId: 'c-prog4',
    name: 'Cofre Guardado',
    coinPrice: 100,
    status,
    showProbabilities: true,
    rarityWeights: { common: 60, rare: 0, epic: 0, legendary: 0 },
    prizes: [
      {
        prizeId: 1,
        rewardKind: 'ITEM',
        position: 0,
        rarity: 'COMMON',
        suggestedRarity: 'COMMON',
        probability: 100,
        sourceOfferId: 1,
        itemValue: 50,
        itemType: 'SHIELD',
        name: 'Escudo 1',
      },
    ],
    warnings: [],
    createdAt: '',
    updatedAt: '',
    version: 3,
  };
}

describe('ChestEditorComponent: review step and actions (#14156)', () => {
  let fixture: ComponentFixture<ChestEditorComponent>;
  let component: ChestEditorComponent;
  let emitted: ChestEditorSubmit[];
  let reloads: number;
  let picker: FakeOfferPicker;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => (host().textContent ?? '').replace(/\s+/g, ' ');
  const buttons = (): HTMLButtonElement[] =>
    Array.from(host().querySelectorAll<HTMLButtonElement>('.actions button'));
  const button = (label: string): HTMLButtonElement => {
    const found = Array.from(host().querySelectorAll<HTMLButtonElement>('button')).find(
      b => b.textContent?.trim() === label,
    );
    if (!found) throw new Error(`No button "${label}" in: ${text()}`);
    return found;
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ChestEditorComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ChestEditorComponent);
    component = fixture.componentInstance;
    emitted = [];
    reloads = 0;
    component.submitted.subscribe(event => emitted.push(event));
    component.reloadRequested.subscribe(() => reloads++);
    fixture.componentRef.setInput('courseId', 'c-prog4');
    // At 100 coins: 50 is Common, 120 Rare, 300 Legendary.
    picker = fakeOfferPicker([rawOffer(1, 50), rawOffer(2, 120), rawOffer(3, 300, 0)]);
    fixture.componentRef.setInput('prizePicker', picker);
    fixture.detectChanges();
  });

  /** Data and prizes filled in, on the review step. */
  const toReview = (...offerIds: number[]): void => {
    component.patch({ name: 'Cofre Nuevo', coinPrice: '100' });
    for (const id of offerIds) component.toggleOffer(id);
    component.goTo(3);
    fixture.detectChanges();
  };

  it('shows the summary, the average value and the warnings naming their prize (CA5)', () => {
    toReview(1, 2, 3);

    const review = host().querySelector('app-chest-step-review')!;
    expect(review.textContent).toContain('Cofre Nuevo');
    expect(review.textContent).toContain('Sin guardar');
    expect(review.textContent).toContain('Sin límite');
    expect(review.textContent).toContain('Legendaria 3 · Épica 12 · Rara 25 · Común 60');
    expect(review.textContent).toContain('3 premios en 3 rarezas');
    expect(review.textContent).toContain('Valor promedio');
    expect(review.textContent).toContain('Escudo 3');
    // Offer 3 is sold out and new to the chest: tpi-market warns when it copies it.
    expect(component.warningTexts()).toEqual([
      'Escudo 2 vale más que el cofre.',
      'Escudo 3 vale más que el cofre.',
      'La rareza Épica tiene peso pero ningún premio: no entra en el sorteo.',
      'La oferta de Escudo 3 está agotada, pero el cofre sigue entregando el premio: el sorteo no descuenta stock.',
    ]);
  });

  it('keeps warning about a sold-out prize once the grid shows another page', () => {
    toReview(3);
    // The professor went to another page of the grid: offer 3 is no longer on it.
    picker.offers.set([rawOffer(7, 20)]);
    fixture.detectChanges();

    expect(component.warningTexts()).toContain(
      'La oferta de Escudo 3 está agotada, pero el cofre sigue entregando el premio: el sorteo no descuenta stock.',
    );
    expect(host().querySelector('app-chest-step-review')!.textContent).toContain('Escudo 3');
  });

  it('says there are no warnings when there are none', () => {
    toReview(1);
    picker.offers.set([rawOffer(1, 50)]);
    component.patch({ rarityWeights: { common: '1', rare: '0', epic: '0', legendary: '0' } });
    fixture.detectChanges();

    expect(component.warningTexts()).toEqual([]);
    expect(text()).toContain('Sin avisos');
  });

  it('offers to save a draft or publish a new chest', () => {
    toReview(1);
    expect(buttons().map(b => b.textContent?.trim())).toEqual([
      'Volver a Rarezas',
      'Guardar borrador',
      'Publicar cofre',
    ]);
  });

  it.each<[ChestStatus, string[]]>([
    ['DRAFT', ['Guardar borrador', 'Publicar cofre']],
    ['PUBLISHED', ['Desactivar', 'Guardar cambios']],
    ['DEACTIVATED', ['Reactivar', 'Guardar cambios']],
  ])('offers a %s chest %j', (status, labels) => {
    fixture.componentRef.setInput('initialChest', savedChest(status));
    fixture.detectChanges();
    component.goTo(3);
    fixture.detectChanges();

    expect(
      buttons()
        .slice(1)
        .map(b => b.textContent?.trim()),
    ).toEqual(labels);
  });

  it('saves a draft with the request and whether something changed', () => {
    toReview(1);
    button('Guardar borrador').click();

    expect(emitted).toHaveLength(1);
    expect(emitted[0]).toEqual(
      expect.objectContaining({ action: 'saveDraft', dirty: true, prizeNames: ['Escudo 1'] }),
    );
    expect(emitted[0].request).toEqual(
      expect.objectContaining({ name: 'Cofre Nuevo', coinPrice: 100 }),
    );
  });

  it('publishes at once, with no confirmation: only the chest list asks (CA2, #14228)', () => {
    toReview(1);
    button('Publicar cofre').click();
    fixture.detectChanges();

    expect(emitted.map(e => e.action)).toEqual(['publish']);
    expect(host().querySelector('generic-confirm-modal')).toBeNull();
  });

  it('opens the first invalid step instead of saving', () => {
    toReview(1);
    component.patch({ name: '' });
    component.act('saveDraft');
    fixture.detectChanges();

    expect(emitted).toEqual([]);
    expect(component.step()).toBe(0);
    expect(text()).toContain('El nombre es obligatorio.');
  });

  it('deactivates and reactivates without asking', () => {
    fixture.componentRef.setInput('initialChest', savedChest('PUBLISHED'));
    fixture.detectChanges();
    component.goTo(3);
    fixture.detectChanges();
    button('Desactivar').click();

    expect(emitted.map(e => [e.action, e.dirty])).toEqual([['deactivate', false]]);
    expect(host().querySelector('generic-confirm-modal')).toBeNull();
  });

  it('waits while an action runs: disabled buttons, busy text and locked steps', () => {
    toReview(1);
    fixture.componentRef.setInput('busy', 'publish');
    fixture.detectChanges();

    expect(buttons().every(b => b.disabled)).toBe(true);
    expect(buttons().map(b => b.textContent?.trim())).toContain('Publicando…');
    expect(host().querySelector('[role="status"]')?.textContent).toContain('Publicando…');
    expect(component.steps().every(step => step.locked)).toBe(true);

    component.act('saveDraft');
    component.back();
    component.goTo(0);
    expect(emitted).toEqual([]);
    expect(component.step()).toBe(3);
  });

  it('shows a failure above the step and retries the same action', () => {
    toReview(1);
    component.act('saveDraft');
    const error: ChestEditorSaveError = {
      action: 'saveDraft',
      message: 'No pudimos conectar con la tienda. Probá de nuevo en unos momentos.',
      recovery: 'retry',
      saved: false,
      refusedPrizes: [],
    };
    fixture.componentRef.setInput('saveError', error);
    fixture.detectChanges();

    const callout = host().querySelector('generic-callout[tone="danger"]')!;
    expect(callout.textContent).toContain('No pudimos guardar el borrador');
    expect(callout.textContent).toContain('No pudimos conectar con la tienda');
    // The callout comes before the step, right under the stepper.
    expect(
      callout.compareDocumentPosition(host().querySelector('.pane')!) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();

    button('Reintentar').click();
    expect(emitted.map(e => e.action)).toEqual(['saveDraft', 'saveDraft']);
  });

  it('retries a publication without asking again', () => {
    toReview(1);
    component.act('publish');
    fixture.componentRef.setInput('saveError', {
      action: 'publish',
      message: 'x',
      recovery: 'retry',
      saved: true,
      refusedPrizes: [],
    } satisfies ChestEditorSaveError);
    fixture.detectChanges();

    expect(text()).toContain('Los cambios sí quedaron guardados.');
    button('Reintentar').click();
    fixture.detectChanges();

    expect(emitted.map(e => e.action)).toEqual(['publish', 'publish']);
    expect(host().querySelector('generic-confirm-modal')).toBeNull();
  });

  it('offers to reload the chest after a conflict, and says so once reloaded (CA4)', () => {
    fixture.componentRef.setInput('initialChest', savedChest('DRAFT'));
    fixture.componentRef.setInput('saveError', {
      action: 'saveDraft',
      message: 'Alguien guardó cambios en este cofre mientras lo editabas.',
      recovery: 'reload',
      saved: false,
      refusedPrizes: [],
    } satisfies ChestEditorSaveError);
    fixture.detectChanges();

    button('Recargar cofre').click();
    expect(reloads).toBe(1);

    fixture.componentRef.setInput('saveError', null);
    fixture.componentRef.setInput('reloaded', true);
    fixture.detectChanges();

    const notice = host().querySelector('generic-callout[tone="warning"]');
    expect(notice?.textContent).toContain('Cargamos la versión guardada del cofre');
  });

  it('names the prizes tpi-market refused', () => {
    fixture.componentRef.setInput('saveError', {
      action: 'saveDraft',
      message: 'El Mercado no aceptó algunos datos.',
      recovery: null,
      saved: false,
      refusedPrizes: ['Escudo 1', 'Vida extra'],
    } satisfies ChestEditorSaveError);
    fixture.detectChanges();

    expect(text()).toContain('Premios que no se pueden dar: Escudo 1, Vida extra.');
    expect(text()).not.toContain('Reintentar');
  });

  it('opens the step of the first field tpi-market refused and marks it', () => {
    toReview(1);
    fixture.componentRef.setInput('serverErrors', {
      coinPrice: 'La tienda no aceptó este valor. Revisalo y probá de nuevo.',
      prizes: 'La tienda no aceptó este valor. Revisalo y probá de nuevo.',
    });
    fixture.detectChanges();

    expect(component.step()).toBe(0);
    expect(text()).toContain('La tienda no aceptó este valor.');

    fixture.componentRef.setInput('serverErrors', { rarityWeights: 'x' });
    fixture.detectChanges();
    expect(component.step()).toBe(2);
  });

  it('names a coins prize by its amount in the warnings and in the request names', () => {
    component.patch({ name: 'Cofre Nuevo', coinPrice: '100' });
    component.addCoinsPrize(1500);
    component.goTo(3);
    fixture.detectChanges();

    expect(component.warningTexts()).toContain('1.500 monedas vale más que el cofre.');

    component.act('saveDraft');
    expect(emitted[0].prizeNames).toEqual(['1.500 monedas']);
    expect(emitted[0].request.prizes).toEqual([
      expect.objectContaining({ rewardKind: 'COINS', coinAmount: 1500 }),
    ]);
  });

  it('drops the refusal of a field once the professor changes it', () => {
    toReview(1);
    fixture.componentRef.setInput('serverErrors', {
      coinPrice: 'La tienda no aceptó este valor. Revisalo y probá de nuevo.',
      name: 'La tienda no aceptó este valor. Revisalo y probá de nuevo.',
    });
    fixture.detectChanges();

    component.patch({ coinPrice: '120' });
    fixture.detectChanges();

    expect(Object.keys(component.fieldErrors())).toEqual(['name']);
  });

  it('moves the focus to the failure, and to the notice once reloaded', async () => {
    toReview(1);
    fixture.componentRef.setInput('saveError', {
      action: 'saveDraft',
      message: 'x',
      recovery: 'retry',
      saved: false,
      refusedPrizes: [],
    } satisfies ChestEditorSaveError);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(document.activeElement?.hasAttribute('data-save-feedback')).toBe(true);

    fixture.componentRef.setInput('saveError', null);
    fixture.componentRef.setInput('reloaded', true);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(document.activeElement?.textContent).toContain('Cargamos la versión guardada del cofre');
  });
});
