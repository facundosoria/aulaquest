import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { CourseCatalogManageOffer } from '../../../marketplace/data-access/catalog-manage.models';
import {
  ITEM_EFFECTS,
  type ItemEffect,
  type NodeType,
} from '../../data-access/roadmap/roadmap.models';
import { itemOffer } from '../../testing/item-offer.fixtures';
import { EntityEditorDialogComponent, type EditorResult } from './entity-editor-dialog.component';

/** A shield and an XP boost the challenge can restrict, plus a life the list never shows. */
const COURSE_OFFERS: readonly CourseCatalogManageOffer[] = [
  itemOffer(1, 'SHIELD', { customName: 'Escudo de bronce' }),
  itemOffer(2, 'BOOST_XP', { customName: 'Poción de XP' }),
  itemOffer(3, 'LIFE', { customName: 'Vida extra' }),
];

describe('EntityEditorDialogComponent — allowed items of a challenge node', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  async function openNode(
    options: {
      isNew?: boolean;
      nodeType?: NodeType;
      initialItemEffects?: readonly ItemEffect[];
      itemOffers?: readonly CourseCatalogManageOffer[];
    } = {},
  ): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', options.isNew ?? true);
    fixture.componentRef.setInput('initialTitle', 'Parcial');
    fixture.componentRef.setInput('initialNodeType', options.nodeType ?? 'practical-challenge');
    fixture.componentRef.setInput('initialChallengeId', '11111111-1111-1111-1111-111111111111');
    fixture.componentRef.setInput('initialItemEffects', options.initialItemEffects);
    fixture.componentRef.setInput('itemOffers', options.itemOffers ?? []);
    await fixture.whenStable();
    component.activeTab.set('availability');
    fixture.detectChanges();
  }

  function saved(): EditorResult {
    let result: EditorResult | undefined;
    component.saveResult.subscribe(r => (result = r));
    component.save();
    if (!result) throw new Error('The dialog did not emit a result');
    return result;
  }

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  /** Names of the rows of the item list ticked right now. */
  function selectedRows(): string[] {
    return Array.from(
      host().querySelectorAll('[role="option"][aria-selected="true"] .item-name'),
    ).map(name => name.textContent?.trim() ?? '');
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n()],
    });
  });

  describe('default selection', () => {
    it('allows every item on a new challenge with no list from the host', async () => {
      await openNode();

      expect(component.itemEffects()).toEqual([...ITEM_EFFECTS]);
      // Every item allowed is what the backend already reads as «no override»: the node inherits
      // the challenge's list instead of pinning one of its own.
      expect(component.itemEffectsInherited()).toBe(true);
      expect(saved().allowedItemEffects).toBeUndefined();
    });

    it('pins only a list narrower than the whole catalogue', async () => {
      await openNode();

      component.itemEffects.set(['ABSORB_FAILURE']);
      expect(component.itemEffectsInherited()).toBe(false);
      expect(saved().allowedItemEffects).toEqual(['ABSORB_FAILURE']);

      // Giving it back is restoring the whole catalogue, which is «no override» again.
      component.itemEffects.set([...ITEM_EFFECTS]);
      expect(saved().allowedItemEffects).toBeUndefined();
    });

    it('ticks every course offer the challenge can restrict', async () => {
      await openNode({ itemOffers: COURSE_OFFERS });

      expect(selectedRows()).toEqual(['Escudo de bronce', 'Poción de XP']);
    });

    it('keeps the list a restored draft brings, even an empty one', async () => {
      await openNode({ initialItemEffects: [] });

      expect(component.itemEffects()).toEqual([]);
      expect(selectedRows()).toEqual([]);
    });

    it('keeps the saved list of an existing challenge', async () => {
      await openNode({ isNew: false, initialItemEffects: ['ABSORB_FAILURE'] });

      expect(component.itemEffects()).toEqual(['ABSORB_FAILURE']);
    });

    it('ticks every item on an existing challenge without an override, as the Motor allows', async () => {
      await openNode({ isNew: false });

      expect(component.itemEffects()).toEqual([...ITEM_EFFECTS]);
    });
  });

  describe('item list', () => {
    it('lists the course offers in the availability tab of a challenge', async () => {
      await openNode({ itemOffers: COURSE_OFFERS });

      expect(host().querySelector('app-allowed-items-picker')).not.toBeNull();
      expect(host().textContent).not.toContain('Vida extra');
    });

    it('saves the items the teacher leaves ticked in the list', async () => {
      await openNode({ itemOffers: COURSE_OFFERS });
      const shield = Array.from(host().querySelectorAll<HTMLElement>('[role="option"]')).find(
        option => option.textContent?.includes('Escudo de bronce'),
      );

      shield?.click();
      fixture.detectChanges();

      expect(saved().allowedItemEffects).toEqual(['XP_MULTIPLIER', 'COIN_MULTIPLIER']);
    });

    it('is not shown on a reading node', async () => {
      await openNode({ nodeType: 'theory' });

      expect(host().querySelector('app-allowed-items-picker')).toBeNull();
    });

    it('sends no item list for a reading node, so the host leaves it without an override', async () => {
      await openNode({ isNew: false, nodeType: 'theory' });

      expect(saved().allowedItemEffects).toBeUndefined();
    });

    it('saves an empty list when the teacher unticks "select all"', async () => {
      await openNode({ itemOffers: COURSE_OFFERS });
      const selectAll = host().querySelector<HTMLInputElement>(
        '.select-all input[type="checkbox"]',
      );

      selectAll?.click();
      fixture.detectChanges();

      expect(saved().allowedItemEffects).toEqual([]);
    });
  });
});
