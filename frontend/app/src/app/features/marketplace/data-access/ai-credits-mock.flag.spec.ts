import { environment as production } from '../../../../environments/environment.production';
import { englishI18n, spanishI18n } from '../../../core/i18n/i18n-testing';
import {
  AI_CREDITS_MOCK_TEMPLATE_ID,
  aiCreditsMockListed,
  aiCreditsMockTemplate,
  withAiCreditsMock,
} from './ai-credits-mock.flag';
import { BaseTemplate } from './catalog-manage.models';

const BOOST: BaseTemplate = {
  templateId: 'tpl-boost-xp',
  itemType: 'BOOST_XP',
  name: 'Boost de XP',
  defaultCoinPrice: 200,
  parameters: [],
  defaultConfiguration: {},
};

/** `tpl-ai-credits` as tpi-market lists it once `market.ai-credits.enabled` is on. */
const REAL: BaseTemplate = {
  ...aiCreditsMockTemplate(spanishI18n()),
  name: 'From tpi-market',
};

describe('aiCreditsMockTemplate', () => {
  it('names and describes itself in the language of the session', () => {
    const spanish = aiCreditsMockTemplate(spanishI18n());
    const english = aiCreditsMockTemplate(englishI18n());

    expect(spanish.templateId).toBe(AI_CREDITS_MOCK_TEMPLATE_ID);
    expect(spanish.name).toBe('Paquete de Créditos de IA');
    expect(spanish.description).toContain('Otorga créditos de IA');
    expect(english.templateId).toBe(AI_CREDITS_MOCK_TEMPLATE_ID);
    expect(english.name).toBe('AI Credits Package');
    expect(english.description).toContain('Grants AI credits');
  });

  it('starts from a package of 50 credits at 250 coins', () => {
    const template = aiCreditsMockTemplate(spanishI18n());

    expect(template.itemType).toBe('AI_CREDITS');
    expect(template.defaultCoinPrice).toBe(250);
    expect(template.defaultConfiguration).toEqual({ creditsQuantity: 50 });
  });
});

describe('withAiCreditsMock', () => {
  it('adds nothing while the mock is off', () => {
    expect(withAiCreditsMock([BOOST], false, spanishI18n())).toEqual([BOOST]);
  });

  it('adds the mock template when tpi-market lists no AI credits template', () => {
    expect(withAiCreditsMock([BOOST], true, englishI18n())).toEqual([
      BOOST,
      aiCreditsMockTemplate(englishI18n()),
    ]);
  });

  it('keeps the template of tpi-market when it lists one', () => {
    expect(withAiCreditsMock([BOOST, REAL], true, spanishI18n())).toEqual([BOOST, REAL]);
  });
});

describe('aiCreditsMockListed', () => {
  it('is true only when the mock is on and tpi-market lists no AI credits template', () => {
    expect(aiCreditsMockListed([BOOST], true)).toBe(true);
    expect(aiCreditsMockListed([BOOST], false)).toBe(false);
  });

  it('is false when tpi-market lists the real tpl-ai-credits, which shares the id of the mock', () => {
    expect(REAL.templateId).toBe(AI_CREDITS_MOCK_TEMPLATE_ID);
    expect(aiCreditsMockListed([BOOST, REAL], true)).toBe(false);
  });
});

describe('production build', () => {
  it('never offers the mock AI credits template (guide MK5)', () => {
    expect(production.aiCreditsMockEnabled).toBe(false);
    expect(aiCreditsMockListed([BOOST], production.aiCreditsMockEnabled)).toBe(false);
  });
});
