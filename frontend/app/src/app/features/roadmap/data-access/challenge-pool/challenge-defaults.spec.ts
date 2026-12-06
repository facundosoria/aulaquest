import { availableItemEffects, challengeDefaultsOf } from './challenge-defaults';
import type { MotorChallengeDefaults } from './challenge-pool.models';

function defaults(overrides: Partial<MotorChallengeDefaults> = {}): MotorChallengeDefaults {
  return {
    retries: null,
    timeLimitMinutes: null,
    allowedItemEffects: null,
    usesAi: null,
    difficulty: null,
    ...overrides,
  };
}

describe('challengeDefaultsOf', () => {
  it('reads whether the challenge takes items', () => {
    expect(challengeDefaultsOf({ settings: { itemsAllowed: true } })?.itemsAllowed).toBe(true);
    expect(challengeDefaultsOf({ settings: { itemsAllowed: false } })?.itemsAllowed).toBe(false);
  });

  it('leaves the item rule unknown when the Motor does not send it', () => {
    expect(challengeDefaultsOf({ settings: {} })?.itemsAllowed).toBeNull();
    expect(challengeDefaultsOf({ settings: null })?.itemsAllowed).toBeNull();
    expect(challengeDefaultsOf({})?.itemsAllowed).toBeNull();
  });

  it('maps the aliases and the wire codes of the Motor to the roadmap effects', () => {
    const read = challengeDefaultsOf({
      settings: { itemsAllowed: true, allowedItemEffects: ['SHIELD', 'COIN_MULTIPLIER'] },
    });

    expect(read?.allowedItemEffects).toEqual(['ABSORB_FAILURE', 'COIN_MULTIPLIER']);
  });

  it('reads an empty list of effects as no restriction', () => {
    expect(
      challengeDefaultsOf({ settings: { itemsAllowed: true, allowedItemEffects: [] } })
        ?.allowedItemEffects,
    ).toBeNull();
  });

  it('answers null without a challenge', () => {
    expect(challengeDefaultsOf(null)).toBeNull();
    expect(challengeDefaultsOf(undefined)).toBeNull();
  });
});

describe('availableItemEffects', () => {
  it('offers every effect without a challenge', () => {
    expect(availableItemEffects(null)).toBeNull();
    expect(availableItemEffects(undefined)).toBeNull();
  });

  it('offers every effect when the challenge does not restrict them', () => {
    expect(availableItemEffects(defaults({ itemsAllowed: true }))).toBeNull();
    expect(availableItemEffects(defaults())).toBeNull();
  });

  it('offers only the effects the challenge allows', () => {
    expect(
      availableItemEffects(
        defaults({ itemsAllowed: true, allowedItemEffects: ['ABSORB_FAILURE', 'XP_MULTIPLIER'] }),
      ),
    ).toEqual(['ABSORB_FAILURE', 'XP_MULTIPLIER']);
  });

  it('offers no effect when the challenge takes no item, whatever list it kept', () => {
    expect(availableItemEffects(defaults({ itemsAllowed: false }))).toEqual([]);
    expect(
      availableItemEffects(
        defaults({ itemsAllowed: false, allowedItemEffects: ['COIN_MULTIPLIER'] }),
      ),
    ).toEqual([]);
  });

  it('trusts the effect list when the Motor does not say whether items are allowed', () => {
    expect(
      availableItemEffects(defaults({ itemsAllowed: null, allowedItemEffects: ['XP_MULTIPLIER'] })),
    ).toEqual(['XP_MULTIPLIER']);
  });
});
