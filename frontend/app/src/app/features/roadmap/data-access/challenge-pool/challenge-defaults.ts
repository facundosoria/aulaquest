import type { ItemEffect } from '../roadmap/roadmap.models';
import type { MotorChallengeDefaults } from './challenge-pool.models';

/**
 * Effects the Motor accepts, as the aliases of its authoring form and as the wire codes the
 * Accounting module publishes, each mapped to the roadmap effect it means.
 */
const EFFECT_BY_TOKEN: Readonly<Record<string, ItemEffect>> = {
  SHIELD: 'ABSORB_FAILURE',
  ABSORB_FAILURE: 'ABSORB_FAILURE',
  BOOST_XP: 'XP_MULTIPLIER',
  XP_MULTIPLIER: 'XP_MULTIPLIER',
  BOOST_COINS: 'COIN_MULTIPLIER',
  COIN_MULTIPLIER: 'COIN_MULTIPLIER',
};

/** The part of a challenge (or of one of its versions) the defaults are read from. */
export interface ChallengeDefaultsSource {
  retries?: number | null;
  difficulty?: string | null;
  settings?: {
    timeLimitMinutes?: number | null;
    allowedItemEffects?: readonly string[] | null;
    itemsAllowed?: boolean | null;
    llmAllowed?: boolean | null;
  } | null;
}

/**
 * Configuration a challenge already carries in the Motor, so the node editor shows the real values
 * instead of an empty field (E-03). `null` when there is no challenge to read.
 *
 * The mapping is deliberately conservative: a value the challenge does not send comes back as
 * `null`, which leaves the node's field empty and the Motor deciding, never as a zero or a made-up
 * default. An empty effect list in the Motor means "every effect", so it also maps to `null`
 * (no restriction, nothing to show as an override).
 */
export function challengeDefaultsOf(
  source: ChallengeDefaultsSource | null | undefined,
): MotorChallengeDefaults | null {
  if (!source) return null;
  const settings = source.settings;
  return {
    retries: typeof source.retries === 'number' ? source.retries : null,
    timeLimitMinutes:
      typeof settings?.timeLimitMinutes === 'number' ? settings.timeLimitMinutes : null,
    allowedItemEffects: toItemEffects(settings?.allowedItemEffects),
    itemsAllowed: typeof settings?.itemsAllowed === 'boolean' ? settings.itemsAllowed : null,
    usesAi: typeof settings?.llmAllowed === 'boolean' ? settings.llmAllowed : null,
    difficulty: typeof source.difficulty === 'string' ? source.difficulty : null,
  };
}

/** Motor effect tokens as the roadmap effects, dropping the ones it does not know. */
function toItemEffects(tokens: readonly string[] | null | undefined): ItemEffect[] | null {
  if (!tokens || tokens.length === 0) return null;
  const effects = new Set<ItemEffect>();
  for (const token of tokens) {
    const effect = EFFECT_BY_TOKEN[token.trim().toUpperCase()];
    if (effect) effects.add(effect);
  }
  // Nothing recognizable is not a restriction either: the node keeps the Motor's own setting.
  return effects.size > 0 ? [...effects] : null;
}

/**
 * Effects a node of this challenge can allow: the node only narrows what the challenge version
 * allows, never adds to it (Gate contract v1.15, Motor `NodeItemPolicyRules`).
 *
 * @returns `null` when every effect is available (no challenge, or one that does not restrict
 *   them), `[]` when the challenge takes no item, or the effects it allows
 */
export function availableItemEffects(
  defaults: MotorChallengeDefaults | null | undefined,
): readonly ItemEffect[] | null {
  if (!defaults) return null;
  if (defaults.itemsAllowed === false) return [];
  return defaults.allowedItemEffects ?? null;
}
