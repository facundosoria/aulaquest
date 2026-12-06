import { AnimationClip, AnimationLoader } from 'three';
import { afterEach, expect, it, vi } from 'vitest';

afterEach(() => vi.restoreAllMocks());

it('keeps the three podium dances separate and caches each one', async () => {
  vi.resetModules();
  const load = vi
    .spyOn(AnimationLoader.prototype, 'loadAsync')
    .mockResolvedValue([new AnimationClip('test', 1, [])]);
  const { loadPodiumAnimation } = await import('./winner-animation');
  await loadPodiumAnimation('gold');
  await loadPodiumAnimation('silver');
  await loadPodiumAnimation('gold');
  await loadPodiumAnimation('silver');
  await loadPodiumAnimation('bronze');
  await loadPodiumAnimation('bronze');
  expect(load.mock.calls.map(call => call[0])).toEqual([
    'assets/ranking/animations/winner-samba.json?v=contact-3',
    'assets/ranking/animations/silver-thriller.json?v=contact-3',
    'assets/ranking/animations/winner-breakdance.json?v=contact-3',
  ]);
});
