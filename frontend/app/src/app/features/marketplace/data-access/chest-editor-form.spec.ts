import { describe, expect, it } from 'vitest';

import {
  ChestEditorFormValue,
  chestEditorFormFromResponse,
  chestEditorFormToRequest,
  emptyChestEditorForm,
  isChestDataStepValid,
  isChestEditorDirty,
  validateChestDataStep,
} from './chest-editor-form';
import { ChestResponse } from './chest.models';

describe('chest-editor-form', () => {
  const dummyChestResponse: ChestResponse = {
    chestId: 42,
    courseId: 'c-prog4',
    name: 'Cofre Dorado',
    description: 'Premios especiales',
    coinPrice: 150,
    showProbabilities: true,
    status: 'DRAFT',
    version: 3,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    purchaseLimit: {
      maxPerStudent: 5,
      period: 'WEEK',
    },
    rarityWeights: {
      common: 50,
      rare: 30,
      epic: 15,
      legendary: 5,
    },
    prizes: [
      {
        prizeId: 1,
        rewardKind: 'ITEM',
        sourceOfferId: 101,
        name: 'Escudo',
        itemType: 'SHIELD',
        rarity: 'COMMON',
        suggestedRarity: 'COMMON',
        probability: 50,
        position: 0,
        itemValue: 20,
      },
    ],
    warnings: [],
  };

  describe('emptyChestEditorForm', () => {
    it('initializes with default values according to DEC-032', () => {
      const form = emptyChestEditorForm();
      expect(form.name).toBe('');
      expect(form.description).toBe('');
      expect(form.coinPrice).toBe('');
      expect(form.showProbabilities).toBe(true);
      expect(form.limitEnabled).toBe(false);
      expect(form.limitMax).toBe('');
      expect(form.limitPeriod).toBe('DAY');
      expect(form.iconShape).toBe(1);
      expect(form.iconVariant).toBe('default');
      expect(form.rarityWeights).toEqual({ common: '60', rare: '25', epic: '12', legendary: '3' });
      expect(form.prizes).toEqual([]);
    });
  });

  describe('chestEditorFormFromResponse', () => {
    it('populates editor form fields from a saved ChestResponse', () => {
      const form = chestEditorFormFromResponse(dummyChestResponse);
      expect(form.name).toBe('Cofre Dorado');
      expect(form.description).toBe('Premios especiales');
      expect(form.coinPrice).toBe('150');
      expect(form.showProbabilities).toBe(true);
      expect(form.limitEnabled).toBe(true);
      expect(form.limitMax).toBe('5');
      expect(form.limitPeriod).toBe('WEEK');
      expect(form.rarityWeights).toEqual({ common: '50', rare: '30', epic: '15', legendary: '5' });
      expect(form.prizes).toHaveLength(1);
      expect(form.prizes[0].sourceOfferId).toBe(101);
      expect(form.prizes[0].rarity).toBe('COMMON');
    });

    it('reads the stored icon, and the classic chest when the answer has none', () => {
      expect(
        chestEditorFormFromResponse({ ...dummyChestResponse, iconShape: 4, iconVariant: 'azure' }),
      ).toMatchObject({ iconShape: 4, iconVariant: 'azure' });
      expect(chestEditorFormFromResponse(dummyChestResponse)).toMatchObject({
        iconShape: 1,
        iconVariant: 'default',
      });
    });

    it('handles chest without purchaseLimit and null description', () => {
      const simpleChest: ChestResponse = {
        ...dummyChestResponse,
        description: null,
        purchaseLimit: null,
      };
      const form = chestEditorFormFromResponse(simpleChest);
      expect(form.description).toBe('');
      expect(form.limitEnabled).toBe(false);
      expect(form.limitMax).toBe('');
      expect(form.limitPeriod).toBe('DAY');
    });
  });

  describe('chestEditorFormToRequest', () => {
    it('creates request payload with purchase limit and version', () => {
      const form = chestEditorFormFromResponse(dummyChestResponse);
      const req = chestEditorFormToRequest(form, 3);

      expect(req.name).toBe('Cofre Dorado');
      expect(req.description).toBe('Premios especiales');
      expect(req.coinPrice).toBe(150);
      expect(req.showProbabilities).toBe(true);
      expect(req.version).toBe(3);
      expect(req.purchaseLimit).toEqual({
        maxPerStudent: 5,
        period: 'WEEK',
      });
      expect(req.prizes).toEqual([{ rewardKind: 'ITEM', sourceOfferId: 101, rarity: 'COMMON' }]);
    });

    it('sends the picked icon', () => {
      const form = { ...emptyChestEditorForm(), iconShape: 6, iconVariant: 'crimson' as const };

      expect(chestEditorFormToRequest(form)).toMatchObject({
        iconShape: 6,
        iconVariant: 'crimson',
      });
    });

    it('omits purchaseLimit when limitEnabled is false and description when empty', () => {
      const form: ChestEditorFormValue = {
        ...emptyChestEditorForm(),
        name: 'Cofre Simple',
        coinPrice: '75',
      };
      const req = chestEditorFormToRequest(form);

      expect(req.name).toBe('Cofre Simple');
      expect(req.description).toBeUndefined();
      expect(req.coinPrice).toBe(75);
      expect(req.purchaseLimit).toBeUndefined();
      expect(req.version).toBeUndefined();
    });
  });

  describe('validateChestDataStep', () => {
    it('fails when name is empty or whitespace', () => {
      const form: ChestEditorFormValue = {
        ...emptyChestEditorForm(),
        name: '   ',
        coinPrice: '50',
      };
      const errors = validateChestDataStep(form);
      expect(errors.name).toBe('marketplace.chests.editor.errors.nameRequired');
    });

    it('fails when name exceeds 50 characters', () => {
      const form: ChestEditorFormValue = {
        ...emptyChestEditorForm(),
        name: 'A'.repeat(51),
        coinPrice: '50',
      };
      const errors = validateChestDataStep(form);
      expect(errors.name).toBe('marketplace.chests.editor.errors.nameTooLong');
    });

    it('fails when price is empty', () => {
      const form: ChestEditorFormValue = {
        ...emptyChestEditorForm(),
        name: 'Cofre',
        coinPrice: '',
      };
      const errors = validateChestDataStep(form);
      expect(errors.coinPrice).toBe('marketplace.chests.editor.errors.priceRequired');
    });

    it('fails when price is 0, negative, decimal or above 999999', () => {
      const testCases = ['0', '-10', '15.5', '1000000', '1e5', 'abc'];
      for (const price of testCases) {
        const form: ChestEditorFormValue = {
          ...emptyChestEditorForm(),
          name: 'Cofre',
          coinPrice: price,
        };
        const errors = validateChestDataStep(form);
        expect(errors.coinPrice).toBe('marketplace.chests.editor.errors.priceRange');
      }
    });

    it('fails when description exceeds 500 characters', () => {
      const form: ChestEditorFormValue = {
        ...emptyChestEditorForm(),
        name: 'Cofre',
        coinPrice: '100',
        description: 'D'.repeat(501),
      };
      const errors = validateChestDataStep(form);
      expect(errors.description).toBe('marketplace.chests.editor.errors.descriptionTooLong');
    });

    it('fails when limit is enabled but limitMax is invalid', () => {
      const testCases = ['', '0', '-2', '3.5', '1000', 'abc'];
      for (const limit of testCases) {
        const form: ChestEditorFormValue = {
          ...emptyChestEditorForm(),
          name: 'Cofre',
          coinPrice: '100',
          limitEnabled: true,
          limitMax: limit,
        };
        const errors = validateChestDataStep(form);
        expect(errors.limitMax).toBe('marketplace.chests.manage.form.limitMaxError');
      }
    });

    it('passes when all fields in data step are valid', () => {
      const form: ChestEditorFormValue = {
        ...emptyChestEditorForm(),
        name: 'Cofre Válido',
        description: 'Descripción breve',
        coinPrice: '250',
        showProbabilities: false,
        limitEnabled: true,
        limitMax: '3',
        limitPeriod: 'COHORT',
      };
      const errors = validateChestDataStep(form);
      expect(errors).toEqual({});
      expect(isChestDataStepValid(form)).toBe(true);
    });
  });

  describe('isChestEditorDirty', () => {
    it('detects changes between current and pristine form values', () => {
      const initial = emptyChestEditorForm();
      const current = { ...initial, name: 'Modificado' };
      expect(isChestEditorDirty(current, initial)).toBe(true);
      expect(isChestEditorDirty(initial, initial)).toBe(false);
    });
  });
});
