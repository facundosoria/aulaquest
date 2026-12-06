import { ChallengeIntro } from './challenge-intro.service';
import { IntroRules, introFacts } from './challenge-intro-facts';

const intro: ChallengeIntro = {
  challengeId: 'c',
  title: 'Challenge',
  description: null,
  type: 'PRACTICAL',
  difficulty: 'BASIC',
  retries: 9,
  timeLimitMinutes: 45,
  dueDate: null,
  approvalThreshold: null,
  thresholdInclusive: null,
  xp: null,
  coins: null,
  itemsAllowed: true,
  llmAllowed: true,
};
const translate = (key: string, params?: Record<string, unknown>): string =>
  `${key}${params ? JSON.stringify(params) : ''}`;
const base: IntroRules = {
  retries: 2,
  timeLimitMinutes: 0,
  used: 1,
  isExam: false,
  livesPolicy: null,
  itemsAllowed: false,
  llmAllowed: false,
};

describe('introFacts', () => {
  it('uses effective overrides and treats zero minutes as unlimited', () => {
    const facts = introFacts(intro, translate, base, value => value);
    expect(facts[0]).toEqual({
      key: 'attempts',
      label: 'facts.freeAttempts',
      value: 'facts.attemptsFreeOf{"used":1,"total":2}',
    });
    expect(facts[1].value).toBe('facts.noTimeLimit');
  });

  it('uses recovery policy and exam attempt budgets', () => {
    expect(
      introFacts(intro, translate, { ...base, livesPolicy: 'RECOVERY' }, value => value)[0],
    ).toEqual({ key: 'attempts', label: 'facts.lives', value: 'facts.recoveryAttempts' });
    expect(
      introFacts(
        intro,
        translate,
        { ...base, isExam: true, timeLimitMinutes: 10 },
        value => value,
      )[0],
    ).toEqual({
      key: 'attempts',
      label: 'facts.attempts',
      value: 'facts.attemptsOf{"used":1,"total":3}',
    });
    expect(introFacts(intro, translate, { ...base, used: 2 }, value => value)[0].value).toBe(
      'facts.attemptsFreeUsed',
    );
  });

  it('leaves the attempts without losing a life out of a challenge that uses no lives', () => {
    const facts = introFacts(intro, translate, { ...base, livesPolicy: 'LLM' }, value => value);
    expect(facts.map(fact => fact.key)).not.toContain('attempts');
    expect(facts[0].key).toBe('time');
  });

  it('keeps the attempt budget of an exam even when it uses no lives', () => {
    const facts = introFacts(
      intro,
      translate,
      { ...base, livesPolicy: 'LLM', isExam: true },
      value => value,
    );
    expect(facts[0]).toEqual({
      key: 'attempts',
      label: 'facts.attempts',
      value: 'facts.attemptsOf{"used":1,"total":3}',
    });
  });
});
