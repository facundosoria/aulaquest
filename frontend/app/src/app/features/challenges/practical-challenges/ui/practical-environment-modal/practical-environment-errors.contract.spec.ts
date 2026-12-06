import { describe, expect, it } from 'vitest';

import en from '../../../../../../assets/i18n/en.json';
import es from '../../../../../../assets/i18n/es.json';
import pt from '../../../../../../assets/i18n/pt.json';
import { ERRORS } from './practical-environment-modal.component';

interface CatalogErrorEntry {
  readonly title?: string;
  readonly cause?: string;
  readonly solution?: string;
  readonly solutionWindows?: string;
  readonly solutionLinux?: string;
  readonly text?: string;
}

const ERROR_CODES = [
  'e01',
  'e02',
  'e03',
  'e04',
  'e05',
  'e06',
  'e07',
  'e08',
  'e09',
  'e10',
  'e11',
  'e12',
  'e13',
] as const;

const WARNING_CODES = ['w01', 'w02', 'w03', 'w04'] as const;

const ALL_CODES = [...ERROR_CODES, ...WARNING_CODES] as const;

const OS_SPLIT_CODES = ['e03', 'e04', 'e06'] as const;

const DICTIONARIES = [
  { lang: 'es', data: es },
  { lang: 'en', data: en },
  { lang: 'pt', data: pt },
] as const;

describe('practical environment frequent errors contract', () => {
  it('defines every APP-E01..E13 and APP-W01..W04 code in all three dictionaries without missing any', () => {
    for (const { lang, data } of DICTIONARIES) {
      const errorMap = data.practicalEnvironment.errors as Record<string, unknown>;
      for (const code of ALL_CODES) {
        expect(errorMap[code], `${lang} is missing code ${code}`).toBeDefined();
      }
    }

    const esCatalogCodes = Object.keys(es.practicalEnvironment.errors)
      .filter(key => /^[ew]\d+$/.test(key))
      .sort();
    const enCatalogCodes = Object.keys(en.practicalEnvironment.errors)
      .filter(key => /^[ew]\d+$/.test(key))
      .sort();
    const ptCatalogCodes = Object.keys(pt.practicalEnvironment.errors)
      .filter(key => /^[ew]\d+$/.test(key))
      .sort();

    expect(enCatalogCodes).toEqual(esCatalogCodes);
    expect(ptCatalogCodes).toEqual(esCatalogCodes);
    expect(esCatalogCodes).toEqual([...ALL_CODES].sort());
  });

  it('provides a title and fix entry for each error and warning code across es, en, and pt', () => {
    for (const { lang, data } of DICTIONARIES) {
      const errors = data.practicalEnvironment.errors as Record<string, CatalogErrorEntry>;

      for (const code of ERROR_CODES) {
        const entry = errors[code];
        expect(entry, `${lang}.${code} must exist`).toBeDefined();
        expect(
          entry.title?.trim().length,
          `${lang}.${code}.title must not be empty`,
        ).toBeGreaterThan(0);

        if (OS_SPLIT_CODES.includes(code as (typeof OS_SPLIT_CODES)[number])) {
          expect(
            entry.solutionWindows?.trim().length,
            `${lang}.${code}.solutionWindows must not be empty`,
          ).toBeGreaterThan(0);
          expect(
            entry.solutionLinux?.trim().length,
            `${lang}.${code}.solutionLinux must not be empty`,
          ).toBeGreaterThan(0);
          expect(
            entry.solution,
            `${lang}.${code}.solution must be replaced by split solutions`,
          ).toBeUndefined();
        } else {
          expect(
            entry.solution?.trim().length,
            `${lang}.${code}.solution must not be empty`,
          ).toBeGreaterThan(0);
        }
      }

      for (const code of WARNING_CODES) {
        const entry = errors[code];
        expect(entry, `${lang}.${code} must exist`).toBeDefined();
        expect(
          entry.title?.trim().length,
          `${lang}.${code}.title must not be empty`,
        ).toBeGreaterThan(0);

        if (code === 'w04') {
          expect(
            entry.cause?.trim().length,
            `${lang}.${code}.cause must not be empty`,
          ).toBeGreaterThan(0);
          expect(
            entry.solution?.trim().length,
            `${lang}.${code}.solution must not be empty`,
          ).toBeGreaterThan(0);
        } else {
          expect(
            entry.text?.trim().length,
            `${lang}.${code}.text must not be empty`,
          ).toBeGreaterThan(0);
        }
      }
    }
  });

  it('maps each error code to ERRORS.windows and/or ERRORS.linux according to backend script templates', () => {
    // Windows install script (install.ps1.tpl) + InstallScriptController (E13)
    const expectedWindows = [
      'e01',
      'e02',
      'e03',
      'e04',
      'e06',
      'e07',
      'e08',
      'e09',
      'e10',
      'e12',
      'e13',
    ];
    // Linux install script (install.sh.tpl) + InstallScriptController (E13)
    const expectedLinux = [
      'e01',
      'e03',
      'e04',
      'e05',
      'e06',
      'e08',
      'e09',
      'e10',
      'e11',
      'e12',
      'e13',
    ];

    expect([...ERRORS.windows]).toEqual(expectedWindows);
    expect([...ERRORS.linux]).toEqual(expectedLinux);

    for (const code of ERROR_CODES) {
      const inWindows = ERRORS.windows.includes(code);
      const inLinux = ERRORS.linux.includes(code);
      expect(
        inWindows || inLinux,
        `Error ${code} must appear in ERRORS.windows and/or ERRORS.linux`,
      ).toBe(true);

      if (code === 'e02' || code === 'e07') {
        expect(inWindows, `${code} applies to Windows`).toBe(true);
        expect(inLinux, `${code} does not apply to Linux`).toBe(false);
      } else if (code === 'e05' || code === 'e11') {
        expect(inLinux, `${code} applies to Linux`).toBe(true);
        expect(inWindows, `${code} does not apply to Windows`).toBe(false);
      } else {
        expect(inWindows && inLinux, `${code} applies to both Windows and Linux`).toBe(true);
      }
    }
  });

  it('requires solutionWindows and solutionLinux for e03, e04, and e06 in all three languages', () => {
    for (const { lang, data } of DICTIONARIES) {
      const errors = data.practicalEnvironment.errors as Record<string, CatalogErrorEntry>;
      for (const code of OS_SPLIT_CODES) {
        const entry = errors[code];
        expect(entry, `${lang}.${code} must exist`).toBeDefined();
        expect(entry.solutionWindows, `${lang}.${code} must have solutionWindows`).toBeDefined();
        expect(
          entry.solutionWindows?.trim().length,
          `${lang}.${code}.solutionWindows must not be empty`,
        ).toBeGreaterThan(0);
        expect(entry.solutionLinux, `${lang}.${code} must have solutionLinux`).toBeDefined();
        expect(
          entry.solutionLinux?.trim().length,
          `${lang}.${code}.solutionLinux must not be empty`,
        ).toBeGreaterThan(0);
        expect(
          entry.solution,
          `${lang}.${code} must not have obsolete solution property`,
        ).toBeUndefined();
      }
    }
  });
});
