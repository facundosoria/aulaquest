import { describe, expect, it } from 'vitest';

import { AuditEntry } from './admin-audit.models';
import {
  changeStatusKey,
  changeSummary,
  changedFieldCount,
  createdFieldCount,
  diffRows,
  hasChange,
  isCreation,
  isRemoval,
  removedFieldCount,
  valueText,
  EMPTY_TEXT,
} from './audit-diff.view';

function entry(oldValue: unknown, newValue: unknown): AuditEntry {
  return {
    eventId: 'evt-1',
    eventType: 'PARAMETER_CHANGED',
    occurredAt: '2026-10-20T17:30:00Z',
    oldValue,
    newValue,
  };
}

describe('audit diff view (S3-15)', () => {
  it('phaseTwoSnapshots_preserveAllFieldsOnCreationAndRemovalIncludingUnknownData', () => {
    const snapshot = { model_name: 'gpt-x', max_tokens: 1024, future_field: { limit: 2 } };
    expect(diffRows(null, snapshot)).toEqual([
      { field: 'model_name', before: null, after: 'gpt-x', changed: false },
      { field: 'max_tokens', before: null, after: '1024', changed: false },
      { field: 'future_field', before: null, after: '{"limit":2}', changed: false },
    ]);
    expect(diffRows(snapshot, null)).toEqual([
      { field: 'model_name', before: 'gpt-x', after: null, changed: true },
      { field: 'max_tokens', before: '1024', after: null, changed: true },
      { field: 'future_field', before: '{"limit":2}', after: null, changed: true },
    ]);
  });

  describe('diffRows', () => {
    it('diffRows_plainValues_answersOneLineWithBeforeAndAfter', () => {
      // GIVEN
      const before = 3;
      const after = 5;

      // WHEN
      const rows = diffRows(before, after);

      // THEN
      expect(rows).toEqual([{ field: null, before: '3', after: '5', changed: true }]);
    });

    it('diffRows_twoObjects_comparesThemKeyByKeyWithTheKeysAsStored', () => {
      // GIVEN
      const before = { initialLives: 3, maxLives: 3 };
      const after = { initialLives: 3, maxLives: 5 };

      // WHEN
      const rows = diffRows(before, after);

      // THEN
      expect(rows).toEqual([
        { field: 'initialLives', before: '3', after: '3', changed: false },
        { field: 'maxLives', before: '3', after: '5', changed: true },
      ]);
    });

    it('diffRows_keyOnlyInTheOldValue_listsItLastAsRemoved', () => {
      // GIVEN
      const before = { average: 5, legacy: true };
      const after = { average: 6 };

      // WHEN
      const rows = diffRows(before, after);

      // THEN
      expect(rows).toEqual([
        { field: 'average', before: '5', after: '6', changed: true },
        { field: 'legacy', before: 'true', after: null, changed: true },
      ]);
    });

    it('diffRows_nullFieldRemoved_marksTheMissingKeyAsChanged', () => {
      // GIVEN a stored null value followed by an absent key
      const before = { a: null };
      const after = {};

      // WHEN
      const rows = diffRows(before, after);

      // THEN
      expect(rows).toEqual([{ field: 'a', before: null, after: null, changed: true }]);
      expect(changedFieldCount(entry(before, after))).toBe(1);
    });

    it('diffRows_nullFieldAdded_marksTheNewKeyAsChanged', () => {
      // GIVEN an absent key followed by a stored null value
      const before = {};
      const after = { a: null };

      // WHEN
      const rows = diffRows(before, after);

      // THEN
      expect(rows).toEqual([{ field: 'a', before: null, after: null, changed: true }]);
      expect(changedFieldCount(entry(before, after))).toBe(1);
    });

    it('diffRows_creation_hasNoBefore', () => {
      // GIVEN
      const before = null;
      const after = { average: 5, dimension: 10 };

      // WHEN
      const rows = diffRows(before, after);

      // THEN
      // Nothing existed to change: the lines show what the record starts with
      expect(rows.every(row => row.before === null && !row.changed)).toBe(true);
      expect(rows.map(row => row.field)).toEqual(['average', 'dimension']);
    });

    it('diffRows_objectAgainstAPlainValue_comparesTheWholeValues', () => {
      // GIVEN
      const before = 'legacy';
      const after = { average: 5 };

      // WHEN
      const rows = diffRows(before, after);

      // THEN
      expect(rows).toEqual([
        { field: null, before: 'legacy', after: '{"average":5}', changed: true },
      ]);
    });

    it('diffRows_emptyObjects_answersOneLineInsteadOfAnEmptyComparison', () => {
      // GIVEN
      const before = null;
      const after = {};

      // WHEN
      const rows = diffRows(before, after);

      // THEN
      expect(rows).toEqual([{ field: null, before: null, after: '{}', changed: false }]);
    });

    it('diffRows_sameValue_marksTheLineAsUnchanged', () => {
      // GIVEN
      const value = 'dd/MM/yyyy';

      // WHEN
      const rows = diffRows(value, value);

      // THEN
      expect(rows[0].changed).toBe(false);
    });
  });

  describe('valueText', () => {
    it('valueText_anyValue_readsItAsStored', () => {
      expect(valueText('texto')).toBe('texto');
      expect(valueText(0.7)).toBe('0.7');
      expect(valueText(false)).toBe('false');
      expect(valueText([1, 2])).toBe('[1,2]');
      expect(valueText({ max_lives: 3 })).toBe('{"max_lives":3}');
    });
  });

  describe('changeSummary', () => {
    it('changeSummary_plainChange_answersBeforeAndAfter', () => {
      expect(changeSummary(entry(3, 5))).toEqual({ before: '3', after: '5' });
    });

    it('changeSummary_creation_answersOnlyTheNewValue', () => {
      expect(changeSummary(entry(null, 5))).toEqual({ before: null, after: '5' });
    });

    it('changeSummary_removal_answersOnlyTheOldValue', () => {
      expect(changeSummary(entry(3, null))).toEqual({ before: '3', after: null });
    });

    it('changeSummary_objectChange_answersNullSoTheRowCountsTheFields', () => {
      expect(changeSummary(entry({ a: 1 }, { a: 2 }))).toBeNull();
    });

    it('changeSummary_longValue_clipsItForTheRow', () => {
      // GIVEN
      const long = 'x'.repeat(40);

      // WHEN
      const summary = changeSummary(entry(null, long));

      // THEN
      expect(summary?.after?.length).toBe(24);
      expect(summary?.after?.endsWith('…')).toBe(true);
    });

    it('changeSummary_entryWithoutValues_answersNull', () => {
      expect(changeSummary(entry(undefined, undefined))).toBeNull();
    });
  });

  describe('hasChange, isCreation and changedFieldCount', () => {
    it('hasChange_entryWithValues_isTrueAndWithoutThemFalse', () => {
      expect(hasChange(entry(3, 5))).toBe(true);
      expect(hasChange(entry(null, 5))).toBe(true);
      expect(hasChange(entry(undefined, undefined))).toBe(false);
    });

    it('isCreation_onlyAnAfter_isTrue', () => {
      expect(isCreation(entry(null, 5))).toBe(true);
      expect(isCreation(entry(3, 5))).toBe(false);
    });

    it('changedFieldCount_objectChange_countsTheLinesThatChanged', () => {
      expect(changedFieldCount(entry({ a: 1, b: 2 }, { a: 1, b: 3 }))).toBe(1);
    });

    it('changedFieldCount_creation_isZeroAndCreatedFieldCountCountsEveryField', () => {
      // GIVEN a created object, one of its fields still empty
      const created = entry(null, { param_key: 'PAR-25', name: 'Intentos', description: null });

      // WHEN / THEN
      expect(changedFieldCount(created)).toBe(0);
      expect(createdFieldCount(created)).toBe(3);
    });

    it('diffRows_removalAgainstAPlainValue_isStillAChange', () => {
      expect(diffRows(3, null)).toEqual([{ field: null, before: '3', after: null, changed: true }]);
    });
  });

  describe('review of the author (#878)', () => {
    it('diffRows_removedObject_listsEveryFieldAsRemoved', () => {
      // GIVEN an object that was there and is gone
      const before = { initialLives: 3, maxLives: 5 };

      // WHEN
      const rows = diffRows(before, null);

      // THEN: one line per key, each one a change with no after
      expect(rows).toEqual([
        { field: 'initialLives', before: '3', after: null, changed: true },
        { field: 'maxLives', before: '5', after: null, changed: true },
      ]);
    });

    it('removedFieldCount_removedObject_countsItsFieldsAndIsRemovalTellsIt', () => {
      // GIVEN
      const removed = entry({ initialLives: 3, maxLives: 5 }, null);

      // WHEN / THEN
      expect(isRemoval(removed)).toBe(true);
      expect(isRemoval(entry(3, 5))).toBe(false);
      expect(removedFieldCount(removed)).toBe(2);
      expect(createdFieldCount(entry(null, {}))).toBe(0);
    });

    it('diffRows_numberAgainstTheSameText_isAChangeShownWithQuotes', () => {
      // GIVEN 3 and "3", which read the same
      const before = 3;
      const after = '3';

      // WHEN
      const rows = diffRows(before, after);

      // THEN: the type is part of the change, and the quotes show it
      expect(rows).toEqual([{ field: null, before: '3', after: '"3"', changed: true }]);
    });

    it('diffRows_typeChangeInsideAnObject_marksThatField', () => {
      // GIVEN true against "true" and a list against its text
      const before = { enabled: true, ids: [1] };
      const after = { enabled: 'true', ids: '[1]' };

      // WHEN
      const rows = diffRows(before, after);

      // THEN
      expect(rows).toEqual([
        { field: 'enabled', before: 'true', after: '"true"', changed: true },
        { field: 'ids', before: '[1]', after: '"[1]"', changed: true },
      ]);
    });

    it('valueText_emptyString_readsAsEmptyQuotes', () => {
      // GIVEN
      const empty = '';

      // WHEN
      const text = valueText(empty);

      // THEN
      expect(text).toBe(EMPTY_TEXT);
    });

    it('changeSummary_valueClearedToAnEmptyText_neverEndsInAnArrow', () => {
      // GIVEN a text parameter left empty
      const cleared = entry('Recursión', '');

      // WHEN
      const summary = changeSummary(cleared);

      // THEN
      expect(summary).toEqual({ before: 'Recursión', after: '""' });
    });

    it('changeSummary_longValueWithAnEmoji_cutsByCharactersWithoutSplittingIt', () => {
      // GIVEN 22 letters and an emoji that sits on the cut
      const long = `${'a'.repeat(22)}🎯🎯🎯`;

      // WHEN
      const summary = changeSummary(entry(null, long));

      // THEN: 23 whole characters and the ellipsis
      expect(summary?.after).toBe(`${'a'.repeat(22)}🎯…`);
    });
  });

  describe('changeStatusKey', () => {
    it.each([
      { changed: false, added: false, removed: false, key: 'unchanged' },
      { changed: false, added: true, removed: true, key: 'unchanged' },
      { changed: true, added: true, removed: false, key: 'added' },
      { changed: true, added: true, removed: true, key: 'added' },
      { changed: true, added: false, removed: true, key: 'removed' },
      { changed: true, added: false, removed: false, key: 'changed' },
    ])('changeStatusKey_changed added removed', ({ changed, added, removed, key }) => {
      // GIVEN: the three facts a diff line already computed
      // WHEN: the status key is picked
      const result = changeStatusKey(changed, added, removed);

      // THEN: unchanged wins, then added, then removed, all under the detail namespace
      expect(result).toBe('admin.backoffice.audit.detail.' + key);
    });
  });
});
