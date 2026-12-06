import { describe, expect, it } from 'vitest';

import {
  chestEditorActions,
  chestEditorChangedFields,
  chestEditorFieldStep,
  emptyChestEditorForm,
} from './chest-editor-form';
import { ChestStatus } from './chest.models';

describe('chest editor form: review step (#14156)', () => {
  it.each<[ChestStatus | null, string, string]>([
    [null, 'publish', 'saveDraft'],
    ['DRAFT', 'publish', 'saveDraft'],
    ['PUBLISHED', 'saveChanges', 'deactivate'],
    ['DEACTIVATED', 'saveChanges', 'reactivate'],
  ])('a %s chest offers %s and %s', (status, primary, secondary) => {
    expect(chestEditorActions(status)).toEqual({ primary, secondary });
  });

  it.each([
    ['name', 0],
    ['coinPrice', 0],
    ['limitMax', 0],
    ['description', 0],
    ['prizes', 1],
    ['rarityWeights', 2],
  ])('opens %s on step %i', (field, step) => {
    expect(chestEditorFieldStep(field)).toBe(step);
  });

  it('names the refusable fields that changed', () => {
    const before = emptyChestEditorForm();
    expect(chestEditorChangedFields(before, before)).toEqual([]);
    expect(
      chestEditorChangedFields(before, { ...before, coinPrice: '5', limitPeriod: 'WEEK' }),
    ).toEqual(['coinPrice', 'limitMax']);
    expect(
      chestEditorChangedFields(before, {
        ...before,
        rarityWeights: { ...before.rarityWeights, rare: '1' },
        prizes: [{ id: 1, sourceOfferId: 3, rarity: 'COMMON' }],
      }),
    ).toEqual(['rarityWeights', 'prizes']);
  });
});
