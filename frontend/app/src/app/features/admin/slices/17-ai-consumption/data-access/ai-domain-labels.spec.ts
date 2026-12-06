import es from '../../../../../../assets/i18n/es.json';
import en from '../../../../../../assets/i18n/en.json';

import { AI_DOMAINS } from './ai-consumption.models';
import { domainLabel, domainLabelKey } from './ai-domain-labels';

/** Reads a dotted key from a nested dictionary. */
function lookup(dictionary: unknown, key: string): unknown {
  return key
    .split('.')
    .reduce<unknown>(
      (node, part) =>
        typeof node === 'object' && node !== null
          ? (node as Record<string, unknown>)[part]
          : undefined,
      dictionary,
    );
}

/** Domain that runs through one of the model functions, and the function code of `admin.llm`. */
const FUNCTION_BY_DOMAIN: Readonly<Record<string, string>> = {
  tutor: 'TUTOR',
  agent: 'AGENT',
  evaluator: 'EVALUATOR',
  generator: 'GENERATOR',
  open_answer_grader: 'OPEN_ANSWER_GRADER',
  practical_grader: 'PRACTICAL_GRADER',
  authoring: 'AUTHORING',
  rag: 'EMBEDDING',
  assistant: 'CODE_AGENT',
};

describe('domainLabelKey', () => {
  it('turns the snake_case domain into the camelCase key of the dictionaries', () => {
    expect(domainLabelKey('personalized_challenge')).toBe(
      'admin.aiConsumption.domains.personalizedChallenge',
    );
    expect(domainLabelKey('open_answer_grader')).toBe(
      'admin.aiConsumption.domains.openAnswerGrader',
    );
  });

  it('has a name for every domain in both languages', () => {
    for (const domain of AI_DOMAINS) {
      expect(typeof lookup(es, domainLabelKey(domain))).toBe('string');
      expect(typeof lookup(en, domainLabelKey(domain))).toBe('string');
    }
  });

  it('names each domain as the model function it runs through', () => {
    // GIVEN the function configured in the providers screen for each domain
    // WHEN the consumption screens label that domain
    // THEN both screens call the same function by the same name, in both languages
    for (const [domain, fn] of Object.entries(FUNCTION_BY_DOMAIN)) {
      const functionNameKey = `admin.llm.functions.${fn}.name`;
      expect(lookup(es, domainLabelKey(domain))).toBe(lookup(es, functionNameKey));
      expect(lookup(en, domainLabelKey(domain))).toBe(lookup(en, functionNameKey));
    }
  });
});

describe('the chat moderation domain', () => {
  it('isNamedAsTheChatModerator_notAsTheTutorClassifier', () => {
    // The tutor classifier is counted inside the domain that asked for it (tutor, assistant).
    expect(lookup(es, domainLabelKey('moderation'))).toBe(
      lookup(es, 'admin.llm.chatModeration.name'),
    );
    expect(lookup(en, domainLabelKey('moderation'))).toBe(
      lookup(en, 'admin.llm.chatModeration.name'),
    );
  });
});

describe('domainLabel', () => {
  const i18n = { t: (key: string): string => `<${key}>` };

  it('translates a domain the closed list knows', () => {
    expect(domainLabel('tutor', i18n)).toBe('<admin.aiConsumption.domains.tutor>');
  });

  it('reads none reported as unattributed', () => {
    expect(domainLabel('', i18n)).toBe('<admin.aiConsumption.domains.unattributed>');
  });

  it('labels unknown domains without exposing internal or prototype keys', () => {
    expect(domainLabel('brand_new', i18n)).toBe('<admin.aiConsumption.domains.unknown>');
    expect(domainLabel('constructor', i18n)).toBe('<admin.aiConsumption.domains.unknown>');
  });
});
