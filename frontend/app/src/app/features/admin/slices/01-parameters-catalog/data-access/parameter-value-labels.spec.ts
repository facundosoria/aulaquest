import { englishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  entryLabelOf,
  humanizeEntryKey,
  ownValue,
  PARAMETER_VALUE_DISPLAY,
  unitOf,
} from './parameter-value-labels';

describe('humanizeEntryKey', () => {
  it('should split a camelCase name into words', () => {
    expect(humanizeEntryKey('initialLives')).toBe('Initial lives');
  });

  it('should split snake_case and kebab-case names', () => {
    expect(humanizeEntryKey('max_lives')).toBe('Max lives');
    expect(humanizeEntryKey('max-lives')).toBe('Max lives');
  });

  it('should read level_N as plain words: naming the levels is up to entryLabelOf', () => {
    expect(humanizeEntryKey('level_6')).toBe('Level 6');
  });

  it('should capitalize a single lowercase word', () => {
    expect(humanizeEntryKey('easy')).toBe('Easy');
  });

  it('should return an empty text for an empty name', () => {
    expect(humanizeEntryKey('')).toBe('');
  });

  it('should collapse repeated separators', () => {
    expect(humanizeEntryKey('a__b')).toBe('A b');
  });
});

describe('ownValue', () => {
  it('should return the value of an own key', () => {
    expect(ownValue({ easy: 'Fácil' }, 'easy')).toBe('Fácil');
  });

  it('should return undefined for a missing key', () => {
    expect(ownValue({ easy: 'Fácil' }, 'hard')).toBeUndefined();
  });

  it('should not reach inherited members such as constructor', () => {
    expect(ownValue({ easy: 'Fácil' }, 'constructor')).toBeUndefined();
    expect(ownValue({ easy: 'Fácil' }, 'toString')).toBeUndefined();
  });
});

describe('PARAMETER_VALUE_DISPLAY', () => {
  it('should only describe keys of the PAR-01..24 catalog', () => {
    const outsideCatalog = Object.keys(PARAMETER_VALUE_DISPLAY).filter(
      key => !/^PAR-(0[1-9]|1\d|2[0-4])$/.test(key),
    );

    expect(outsideCatalog).toEqual([]);
  });

  it('should not describe PAR-21, which Backoffice does not seed', () => {
    expect('PAR-21' in PARAMETER_VALUE_DISPLAY).toBe(false);
  });

  it('should give every object parameter at least one entry label', () => {
    const withoutLabels = Object.entries(PARAMETER_VALUE_DISPLAY)
      .filter(
        ([, display]) => display.entryLabelKeys && Object.keys(display.entryLabelKeys).length === 0,
      )
      .map(([key]) => key);

    expect(withoutLabels).toEqual([]);
  });
});

describe('entryLabelOf', () => {
  const difficulties = PARAMETER_VALUE_DISPLAY['PAR-01'];

  it('translates the labels the platform ships, by their exact key', () => {
    expect(entryLabelOf(spanishI18n(), difficulties, 'easy')).toBe('Fácil');
    expect(entryLabelOf(englishI18n(), difficulties, 'easy')).toBe('Easy');
  });

  it('keeps an option a user added as its author wrote it, in any language', () => {
    expect(entryLabelOf(englishI18n(), difficulties, 'muy_fácil')).toBe('Muy fácil');
    expect(entryLabelOf(spanishI18n(), difficulties, 'very_easy')).toBe('Very easy');
  });

  it('names the levels the curve adds after the fifth', () => {
    const curve = PARAMETER_VALUE_DISPLAY['PAR-09'];
    expect(entryLabelOf(spanishI18n(), curve, 'level_6')).toBe('Nivel 6');
    expect(entryLabelOf(englishI18n(), curve, 'level_6')).toBe('Level 6');
  });

  it('keeps a user option named like a level outside the level curve', () => {
    expect(entryLabelOf(spanishI18n(), difficulties, 'level_7')).toBe('Level 7');
  });
});

describe('unitOf', () => {
  it('translates a unit that has a word and keeps one that reads the same everywhere', () => {
    expect(unitOf(spanishI18n(), PARAMETER_VALUE_DISPLAY['PAR-03'])).toBe('monedas');
    expect(unitOf(englishI18n(), PARAMETER_VALUE_DISPLAY['PAR-03'])).toBe('coins');
    expect(unitOf(englishI18n(), PARAMETER_VALUE_DISPLAY['PAR-08'])).toBe('XP');
  });
});
