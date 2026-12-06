import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { TestBed } from '@angular/core/testing';
import { beforeAll, beforeEach, describe, expect, it } from 'vitest';

import { I18nPort } from '../../../core/i18n';
import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { resolveAuctionBenefit, resolveGoalBenefit } from './market-benefit';

beforeAll(() => registerLocaleData(localeEsAr, 'es-AR'));

describe('market-benefit', () => {
  let i18n: I18nPort;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
    });
    i18n = TestBed.inject(I18nPort);
  });

  describe('resolveGoalBenefit', () => {
    it('returns null if goal or benefitType is missing', () => {
      expect(resolveGoalBenefit(i18n, null)).toBeNull();
      expect(resolveGoalBenefit(i18n, undefined)).toBeNull();
      expect(resolveGoalBenefit(i18n, {})).toBeNull();
    });

    it('resolves an external benefit with badge, title and description', () => {
      const benefit = resolveGoalBenefit(i18n, {
        benefitType: 'EXTERNAL',
        externalBenefit: {
          title: 'Punto extra en el parcial',
          description: 'Aplica al primer parcial de la materia',
        },
      });

      expect(benefit).toEqual({
        type: 'EXTERNAL',
        title: 'Punto extra en el parcial',
        description: 'Aplica al primer parcial de la materia',
        badgeLabel: 'Beneficio externo',
        icon: 'trophy',
      });
    });

    it('resolves the picked icon of an external benefit', () => {
      const benefit = resolveGoalBenefit(i18n, {
        benefitType: 'EXTERNAL',
        externalBenefit: { title: 'Pizza', icon: 'chest-coins' },
      });

      expect(benefit?.type === 'EXTERNAL' && benefit.icon).toBe('chest-coins');
    });

    it('falls back to default title for external benefit if title is empty', () => {
      const benefit = resolveGoalBenefit(i18n, {
        benefitType: 'EXTERNAL',
        externalBenefit: {
          title: '   ',
          description: 'Aplica a fin de año',
        },
      });

      expect(benefit?.type).toBe('EXTERNAL');
      if (benefit?.type === 'EXTERNAL') {
        expect(benefit.title).toBe('Beneficio externo');
        expect(benefit.description).toBe('Aplica a fin de año');
      }
    });

    it('resolves an item benefit with icon, custom name, description, summary and lines', () => {
      const benefit = resolveGoalBenefit(i18n, {
        benefitType: 'ITEM',
        rewardItem: {
          customName: 'Escudo protector',
          customDescription: 'Protege contra 2 fallas en teóricos',
          itemType: 'SHIELD',
          configuration: {
            charges: 2,
            applicableChallenges: 'THEORETICAL_ONLY',
            usableInExams: false,
          },
          iconShape: 2,
          iconVariant: 'emerald',
        },
      });

      expect(benefit).toEqual({
        type: 'ITEM',
        name: 'Escudo protector',
        description: 'Protege contra 2 fallas en teóricos',
        itemType: 'SHIELD',
        itemKind: 'shield',
        itemIcon: { shape: 2, variant: 'emerald' },
        summary: 'Cargas: 2 · Solo teóricos · No se permite en exámenes',
        lines: [
          { label: 'Protecciones', value: '2 protecciones' },
          { label: 'Dónde sirve', value: 'Sirve solo en cuestionarios teóricos' },
          { label: 'Uso en exámenes', value: 'No se permite en exámenes' },
        ],
      });
    });

    it('falls back to item type label when custom name is missing', () => {
      const benefit = resolveGoalBenefit(i18n, {
        benefitType: 'ITEM',
        rewardItem: {
          itemType: 'BOOST_XP',
          configuration: {
            multiplier: 2,
            boostMode: 'TTL',
            durationMinutes: 60,
          },
        },
      });

      expect(benefit?.type).toBe('ITEM');
      if (benefit?.type === 'ITEM') {
        expect(benefit.name).toBe('Potenciador de XP');
        expect(benefit.summary).toBe('x2 · Por tiempo: 60 min');
        expect(benefit.lines).toHaveLength(2);
      }
    });
  });

  describe('resolveAuctionBenefit', () => {
    it('returns null if lot is missing', () => {
      expect(resolveAuctionBenefit(i18n, null)).toBeNull();
      expect(resolveAuctionBenefit(i18n, undefined)).toBeNull();
    });

    it('resolves an auction lot with name, description, summary and config lines', () => {
      const benefit = resolveAuctionBenefit(i18n, {
        templateId: 'tpl-1',
        name: 'Poción de Vida',
        description: 'Otorga una vida adicional',
        itemType: 'LIFE',
        configuration: {
          livesGranted: 1,
        },
        iconShape: 1,
        iconVariant: 'default',
      });

      expect(benefit).toEqual({
        type: 'ITEM',
        name: 'Poción de Vida',
        description: 'Otorga una vida adicional',
        itemType: 'LIFE',
        itemKind: 'heart',
        itemIcon: { shape: 1, variant: 'default' },
        summary: 'Te da 1 vida extra',
        lines: [{ label: 'Vidas', value: 'Te da 1 vida extra' }],
      });
    });
  });
});
