import { signal, WritableSignal } from '@angular/core';

import { englishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { I18nPort } from '../../../../../core/i18n';

import {
  createParameterValueDraft,
  ParameterValueDraft,
  ParameterValueSource,
} from './parameter-value-draft';

/** A level curve with `count` levels of strictly increasing XP. */
function levelCurve(count: number): Record<string, number> {
  return Object.fromEntries(
    Array.from({ length: count }, (_, index) => [`level_${index + 1}`, (index + 1) * 100]),
  );
}

describe('createParameterValueDraft', () => {
  const par01 = { easy: 100, medium: 250, hard: 500 };

  function draftOf(
    source: ParameterValueSource,
    showErrors = false,
    i18n: I18nPort = spanishI18n(),
  ): {
    draft: ParameterValueDraft;
    source: WritableSignal<ParameterValueSource>;
    showErrors: WritableSignal<boolean>;
  } {
    const sourceSignal = signal(source);
    const errorsSignal = signal(showErrors);
    return {
      draft: createParameterValueDraft(sourceSignal, errorsSignal, i18n),
      source: sourceSignal,
      showErrors: errorsSignal,
    };
  }

  it('preloads the value in force and starts over when another parameter arrives', () => {
    const { draft, source } = draftOf({ key: 'PAR-01', value: par01 });
    draft.setObjectField('easy', 120);
    draft.addOption();

    source.set({ key: 'PAR-13', value: 3 });

    expect(draft.draftValue()).toBe(3);
    expect(draft.extras()).toEqual([]);
  });

  it('saves the added options under a snake_case key made from their name', () => {
    const { draft } = draftOf({ key: 'PAR-01', value: par01 });
    draft.addOption();
    const [row] = draft.extras();
    draft.setExtraName(row.id, '  Muy   difícil ');
    draft.setExtraValue(row.id, 900);

    const [added] = draft.extraRows();
    expect([added.key, added.label]).toEqual(['muy_difícil', 'Muy difícil']);
    expect(draft.finalValue()).toEqual({ ...par01, muy_difícil: 900 });
  });

  it('keeps the value untouched while no option was added', () => {
    const { draft } = draftOf({ key: 'PAR-01', value: par01 });

    expect(draft.finalValue()).toBe(draft.draftValue());
  });

  it('only lets the user grow PAR-01, PAR-02 and PAR-09 when their value is an object', () => {
    expect(draftOf({ key: 'PAR-01', value: par01 }).draft.canAddOptions()).toBe(true);
    expect(draftOf({ key: 'PAR-03', value: { mandatory: 10 } }).draft.canAddOptions()).toBe(false);
    expect(draftOf({ key: 'PAR-09', value: [100, 200] }).draft.canAddOptions()).toBe(false);
  });

  it('protects the base difficulties of PAR-01 and lets a custom one be removed', () => {
    const { draft } = draftOf({ key: 'PAR-01', value: { ...par01, ultra: 900 } });

    expect(draft.canDeleteField('easy')).toBe(false);
    expect(draft.canDeleteField('ultra')).toBe(true);

    draft.removeExistingField('easy');
    draft.removeExistingField('ultra');

    expect(draft.draftValue()).toEqual(par01);
  });

  it('says why a base difficulty cannot be deleted, for PAR-01 and PAR-02, and null otherwise', () => {
    const par01Draft = draftOf({ key: 'PAR-01', value: { ...par01, ultra: 900 } }).draft;
    const par02Draft = draftOf({ key: 'PAR-02', value: { low: 10, medium: 20, high: 30 } }).draft;

    expect(par01Draft.deleteBlockReason('easy')).toBe('base-difficulty');
    expect(par01Draft.deleteBlockReason('HARD')).toBe('base-difficulty');
    expect(par01Draft.deleteBlockReason('ultra')).toBeNull();
    expect(par02Draft.deleteBlockReason('low')).toBe('base-difficulty');
    expect(par02Draft.deleteBlockReason('easy')).toBeNull();
  });

  it('lists the difficulties from the lowest XP to the highest, with the saved value deciding', () => {
    const { draft } = draftOf({
      key: 'PAR-01',
      value: { ...par01, ultra: 900, tiny: 50, mid: 300 },
    });

    expect(draft.sortsByValue()).toBe(true);
    expect(draft.objectFields().map(field => field.key)).toEqual([
      'tiny',
      'easy',
      'medium',
      'mid',
      'hard',
      'ultra',
    ]);

    // Typing a bigger XP does not move the row under the cursor; it moves once it is saved.
    draft.setObjectField('tiny', 5000);
    expect(draft.objectFields().map(field => field.key)[0]).toBe('tiny');
  });

  it('keeps the dictionary order for the parameters that do not sort by value', () => {
    const { draft } = draftOf({ key: 'PAR-03', value: { optional: 50, mandatory: 100 } });

    expect(draft.sortsByValue()).toBe(false);
    expect(draft.objectFields().map(field => field.key)).toEqual(['mandatory', 'optional']);
  });

  describe('dynamic parameters', () => {
    it('uses the declared BOOLEAN type and accepts false as a value', () => {
      const { draft } = draftOf(
        {
          key: 't10.unit.enabled',
          value: false,
          valueType: 'BOOLEAN',
          isDynamic: true,
        },
        true,
      );

      expect(draft.isBooleanScalar()).toBe(true);
      expect(draft.booleanScalarValue()).toBe(false);
      draft.setBooleanValue(true);
      expect(draft.finalValue()).toBe(true);
      expect(draft.hasValueError()).toBe(false);
    });

    it('validates dynamic numeric bounds from declared constraints', () => {
      const { draft } = draftOf(
        {
          key: 't10.unit.characters_limit',
          value: 6,
          valueType: 'INTEGER',
          isDynamic: true,
          constraints: { min: 1, max: 12 },
        },
        true,
      );

      draft.setValue(13);
      expect(draft.valueErrorKey()).toBe('courses.parameters.dynamicValue.errors.numberRange');

      draft.setValue(12);
      expect(draft.hasValueError()).toBe(false);

      draft.setValue(1.5);
      expect(draft.valueErrorKey()).toBe('courses.parameters.dynamicValue.errors.integerType');
    });

    it('uses JSON for dynamic arrays and enforces declared item bounds', () => {
      const { draft } = draftOf(
        {
          key: 't10.unit.allowed_tags',
          value: ['story'],
          valueType: 'ARRAY',
          isDynamic: true,
          constraints: { min_items: 2, max_items: 4 },
        },
        true,
      );

      expect(draft.isJsonStructure()).toBe(true);
      draft.setJsonValueText('["story"]');
      expect(draft.finalValue()).toEqual(['story']);
      expect(draft.valueErrorKey()).toBe('courses.parameters.dynamicValue.errors.arrayRange');

      draft.setJsonValueText('{invalid');
      expect(draft.valueErrorKey()).toBe('courses.parameters.invalidJson');
    });

    it('validates dynamic strings with snake_case and camelCase constraints', () => {
      const { draft } = draftOf(
        {
          key: 't09.market.code',
          value: 'AB-1',
          valueType: 'STRING',
          isDynamic: true,
          constraints: {
            min_length: 3,
            maxLength: 8,
            pattern: '^[A-Z]{2}-[0-9]+$',
            allow_blank: true,
          },
        },
        true,
      );

      draft.setValue('x');
      expect(draft.valueErrorKey()).toBe('courses.parameters.dynamicValue.errors.stringLength');

      draft.setValue('invalid');
      expect(draft.valueErrorKey()).toBe('courses.parameters.dynamicValue.errors.stringPattern');

      draft.setValue('CD-42');
      expect(draft.hasValueError()).toBe(false);

      draft.setValue('');
      expect(draft.hasValueError()).toBe(false);
    });

    it('validates dynamic object shape, required keys and numeric property bounds', () => {
      const { draft } = draftOf(
        {
          key: 't10.course.window',
          value: { minimum: 1, maximum: 10 },
          valueType: 'OBJECT',
          isDynamic: true,
          constraints: {
            required_keys: ['minimum', 'maximum'],
            min_properties: 2,
            max_properties: 3,
            value_min: 1,
            value_max: 20,
          },
        },
        true,
      );

      draft.setJsonValueText('{"minimum":0,"maximum":10}');
      expect(draft.valueErrorKey()).toBe('courses.parameters.dynamicValue.errors.objectValueRange');

      draft.setJsonValueText('{"minimum":1}');
      expect(draft.valueErrorKey()).toBe(
        'courses.parameters.dynamicValue.errors.objectRequiredKeys',
      );

      draft.setJsonValueText('{"minimum":1,"maximum":10}');
      expect(draft.hasValueError()).toBe(false);
    });
  });

  describe('level curve (PAR-09)', () => {
    it('names the new levels after the last one and stops adding at the tenth', () => {
      const { draft } = draftOf({ key: 'PAR-09', value: levelCurve(9) });

      draft.addOption();

      const [added] = draft.extraRows();
      expect([added.key, added.label]).toEqual(['level_10', 'Nivel 10']);
      expect(draft.isAddLevelsDisabled()).toBe(true);
      draft.addOption();
      expect(draft.extras().length).toBe(1);
    });

    it('is valid only from one up to ten levels', () => {
      const validFor = (count: number): boolean =>
        draftOf({ key: 'PAR-09', value: levelCurve(count) }).draft.hasValidLevelCount();

      expect(validFor(0)).toBe(false);
      expect(validFor(1)).toBe(true);
      expect(validFor(2)).toBe(true);
      expect(validFor(9)).toBe(true);
      expect(validFor(10)).toBe(true);
      expect(validFor(11)).toBe(false);
    });

    it('lets an added level be dropped even while the curve is at the minimum', () => {
      const { draft } = draftOf({ key: 'PAR-09', value: levelCurve(1) });
      draft.addOption();
      expect(draft.totalLevelsCount()).toBe(2);

      draft.removeOption(draft.extras()[0].id);

      expect(draft.extras()).toEqual([]);
      expect(draft.totalLevelsCount()).toBe(1);
    });

    it('deletes a level when the curve is above the minimum and renumbers the rest', () => {
      const { draft } = draftOf({ key: 'PAR-09', value: levelCurve(10) });
      expect(draft.canDeleteField('level_3')).toBe(true);

      draft.removeExistingField('level_3');

      expect(draft.draftValue()).toEqual({
        level_1: 100,
        level_2: 200,
        level_3: 400,
        level_4: 500,
        level_5: 600,
        level_6: 700,
        level_7: 800,
        level_8: 900,
        level_9: 1000,
      });
    });

    it('never leaves the curve empty: its only level is level 1, which cannot be deleted', () => {
      const { draft } = draftOf({ key: 'PAR-09', value: levelCurve(1) });

      expect(draft.deleteBlockReason('level_1')).toBe('first-level');
      draft.removeExistingField('level_1');

      expect(Object.keys(draft.draftValue() as object).length).toBe(1);
    });

    it('never deletes level 1: it starts at 0 XP and Roadmap needs it', () => {
      const { draft } = draftOf({ key: 'PAR-09', value: { ...levelCurve(10), level_1: 0 } });

      expect(draft.deleteBlockReason('level_1')).toBe('first-level');
      expect(draft.deleteBlockReason('level_2')).toBeNull();
      expect(draft.canDeleteField('level_1')).toBe(false);
      draft.removeExistingField('level_1');

      expect(Object.keys(draft.draftValue() as object).length).toBe(10);
    });

    it('locks the value of level 1 while it is 0, and frees it if a stored one is not', () => {
      const zero = draftOf({ key: 'PAR-09', value: { level_1: 0, level_2: 500 } }).draft;
      const notZero = draftOf({ key: 'PAR-09', value: { level_1: 100, level_2: 500 } }).draft;

      expect(zero.isFixedField('level_1')).toBe(true);
      expect(zero.isFixedField('level_2')).toBe(false);
      expect(notZero.isFixedField('level_1')).toBe(false);
      expect(draftOf({ key: 'PAR-01', value: par01 }).draft.isFixedField('easy')).toBe(false);
    });

    it('renumbers the levels after removing one, so the curve has no gaps', () => {
      const { draft } = draftOf({ key: 'PAR-09', value: levelCurve(11) });

      draft.removeExistingField('level_3');

      const value = draft.draftValue() as Record<string, number>;
      expect(Object.keys(value)).toEqual(Object.keys(levelCurve(10)));
      // The old fourth level (400 XP) moves up to fill the gap.
      expect(value['level_3']).toBe(400);
    });

    it('lists the levels in numeric order, not in text order', () => {
      const { draft } = draftOf({ key: 'PAR-09', value: levelCurve(10) });

      expect(draft.objectFields().map(field => field.key)).toEqual(Object.keys(levelCurve(10)));
    });
  });

  describe('errors', () => {
    it('reports nothing until errors are turned on', () => {
      const { draft, showErrors } = draftOf({ key: 'PAR-13', value: 3 });
      draft.setValue(undefined);

      expect(draft.valueError()).toBe('');

      showErrors.set(true);

      expect(draft.valueError()).toBe('El valor es obligatorio.');
    });

    it('asks for a number in every field of an object value', () => {
      const { draft } = draftOf({ key: 'PAR-01', value: par01 }, true);
      draft.setObjectField('medium', undefined);

      expect(draft.valueError()).toBe('Completá todos los campos con un número.');
    });

    it('rejects an added option named like an existing one, by key or by label', () => {
      const { draft } = draftOf({ key: 'PAR-01', value: par01 }, true);
      draft.addOption();
      const [row] = draft.extras();
      draft.setExtraValue(row.id, 900);

      draft.setExtraName(row.id, 'Fácil');
      expect(draft.extrasError()).toBe('Ya existe una opción llamada "Fácil".');

      draft.setExtraName(row.id, 'hard');
      expect(draft.extrasError()).toBe('Ya existe una opción llamada "hard".');
    });

    it('asks for a name and a value in each added option', () => {
      const { draft } = draftOf({ key: 'PAR-01', value: par01 }, true);
      draft.addOption();
      const [row] = draft.extras();

      expect(draft.extrasError()).toBe('Poné un nombre a cada opción nueva.');

      draft.setExtraName(row.id, 'Ultra');
      expect(draft.extrasError()).toBe('Completá el valor de cada opción nueva.');
    });
  });

  it('reports an unfinished added option once, in extrasError and not in valueError', () => {
    const { draft } = draftOf({ key: 'PAR-01', value: par01 }, true);
    draft.addOption();

    expect(draft.extrasError()).toBe('Poné un nombre a cada opción nueva.');
    expect(draft.valueError()).toBe('');
  });

  it('rejects two added options with the same name', () => {
    const { draft } = draftOf({ key: 'PAR-01', value: par01 }, true);
    draft.addOption();
    draft.addOption();
    const [first, second] = draft.extras();
    draft.setExtraName(first.id, 'Ultra');
    draft.setExtraValue(first.id, 900);
    draft.setExtraName(second.id, 'ultra');
    draft.setExtraValue(second.id, 950);

    expect(draft.extrasError()).toBe('Ya existe una opción llamada "ultra".');
  });

  it('treats a text value as a string scalar and never lets its fields be deleted', () => {
    const { draft } = draftOf({ key: 'PAR-99', value: 'abc' });

    expect(draft.isStringScalar()).toBe(true);
    expect(draft.stringScalarValue()).toBe('abc');
    expect(draft.deleteBlockReason('anything')).toBeNull();
    draft.setValue('xyz');
    expect(draft.stringScalarValue()).toBe('xyz');
  });

  it('removes an added option by its id', () => {
    const { draft } = draftOf({ key: 'PAR-01', value: par01 });
    draft.addOption();
    draft.addOption();
    const [first, second] = draft.extras();

    draft.removeOption(first.id);

    expect(draft.extras().map(extra => extra.id)).toEqual([second.id]);
  });

  it('labels an option by its added name, its dictionary label or its readable key', () => {
    const { draft } = draftOf({ key: 'PAR-01', value: { ...par01, extra_hard: 800 } });
    draft.addOption();
    draft.setExtraName(draft.extras()[0].id, 'Ultra');

    expect(draft.labelOf('ultra')).toBe('Ultra');
    expect(draft.labelOf('easy')).toBe('Fácil');
    expect(draft.labelOf('extra_hard')).toBe('Extra hard');
  });

  it('ignores a field change when the value is not an object', () => {
    const { draft } = draftOf({ key: 'PAR-13', value: 3 });

    draft.setObjectField('easy', 5);

    expect(draft.draftValue()).toBe(3);
  });

  it('shows the unit and prefix of the parameter, and nothing for one without them', () => {
    const par04 = draftOf({ key: 'PAR-04', value: 10 }).draft;
    const unknown = draftOf({ key: 'PAR-99', value: 10 }).draft;

    expect([par04.prefixLabel(), par04.unitLabel()]).toEqual(['±', '%']);
    expect([unknown.prefixLabel(), unknown.unitLabel()]).toEqual(['', '']);
  });
});

describe('createParameterValueDraft labels', () => {
  it('names the options the platform ships in the language of the app', () => {
    const source = { key: 'PAR-01', value: { easy: 100, medium: 250, hard: 500 } };
    const english = createParameterValueDraft(signal(source), signal(false), englishI18n());
    const spanish = createParameterValueDraft(signal(source), signal(false), spanishI18n());

    expect(english.labelOf('easy')).toBe('Easy');
    expect(spanish.labelOf('easy')).toBe('Fácil');
    expect(english.unitLabel()).toBe('XP');
  });

  it('keeps the name of an option a user wrote, whatever the language', () => {
    const source = { key: 'PAR-01', value: { easy: 100, muy_fácil: 50 } };
    const english = createParameterValueDraft(signal(source), signal(false), englishI18n());

    expect(english.labelOf('muy_fácil')).toBe('Muy fácil');
  });
});
