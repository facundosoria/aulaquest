import { expect, it } from 'vitest';
import { CeremonyEffects } from '../../src/app/features/ranking/ui/ranking-podium-3d/podium-scene/ceremony-effects.ts';

it('confetti remains hidden for other places and clears immediately on skip', () => {
  const effect = new CeremonyEffects();
  effect.update({ tier: 'silver', progress: 0.5 });
  expect(effect.group.visible).toBe(false);
  for (const progress of [0, 0.2, 0.5, 1]) {
    effect.update({ tier: 'gold', progress });
    expect(effect.group.visible).toBe(true);
    expect([...effect.group.children[0].instanceMatrix.array].every(Number.isFinite)).toBe(true);
  }
  effect.update(null);
  expect(effect.group.visible).toBe(false);
});
