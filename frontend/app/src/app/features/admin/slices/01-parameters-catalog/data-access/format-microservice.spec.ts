import { TestBed } from '@angular/core/testing';

import { I18nPort } from '../../../../../core/i18n';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { formatMicroserviceList, formatMicroserviceName } from './format-microservice';

describe('format-microservice', () => {
  let t: (key: string) => string;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const i18n = TestBed.inject(I18nPort);
    t = (key: string): string => i18n.t(key);
  });

  describe('formatMicroserviceName', () => {
    it('formatMicroserviceName_empty_isEmpty', () => {
      expect(formatMicroserviceName('', t)).toBe('');
      expect(formatMicroserviceName('   ', t)).toBe('');
    });

    it('formatMicroserviceName_teamCode_namesTheTeamFromTheDictionary', () => {
      expect(formatMicroserviceName('T03', t)).toBe('Desafíos de Código (T03)');
      expect(formatMicroserviceName('T08', t)).toBe('Banco y Vidas (T08)');
      expect(formatMicroserviceName('t12', t)).toBe('Backoffice y Gobernanza (T12)');
    });

    it('formatMicroserviceName_enumOrPrefixedCode_namesItsTeam', () => {
      expect(formatMicroserviceName('T03_CHALLENGES', t)).toBe('Desafíos de Código (T03)');
      expect(formatMicroserviceName('T07_LLM', t)).toBe('Evaluación IA y Feedback (T07)');
      expect(formatMicroserviceName('T02_ANYTHING', t)).toBe('Cursos y Materias (T02)');
    });

    it('formatMicroserviceName_unknownCode_isShownAsItCame', () => {
      expect(formatMicroserviceName(' CUSTOM_SERVICE ', t)).toBe('CUSTOM_SERVICE');
    });

    it('formatMicroserviceName_missingTranslation_isShownAsItCame', () => {
      expect(formatMicroserviceName('T03_CHALLENGES', key => key)).toBe('T03_CHALLENGES');
    });
  });

  describe('formatMicroserviceList', () => {
    it('formatMicroserviceList_codesOfTheSameTeam_listItOnce', () => {
      expect(formatMicroserviceList(['T03_CHALLENGES', 'T03', 'T08_ACCOUNTING'], t)).toEqual([
        'Desafíos de Código (T03)',
        'Banco y Vidas (T08)',
      ]);
    });

    it('formatMicroserviceList_emptyOrBlank_isEmpty', () => {
      expect(formatMicroserviceList([], t)).toEqual([]);
      expect(formatMicroserviceList(['', '   '], t)).toEqual([]);
    });
  });
});
