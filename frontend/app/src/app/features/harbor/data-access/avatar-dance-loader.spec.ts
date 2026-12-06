import { AnimationClip, AnimationLoader } from 'three';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { loadAvatarDance } from './avatar-dance-loader';

describe('emote clip loading', () => {
  afterEach(() => vi.restoreAllMocks());

  it('holds single-frame poses long enough to display and blend back', async () => {
    const pose = new AnimationClip('pose', 1 / 30, []);
    const load = vi.spyOn(AnimationLoader.prototype, 'loadAsync').mockResolvedValue([pose]);
    expect((await loadAvatarDance('taunt')).duration).toBe(3);
    expect(load).toHaveBeenCalledWith('assets/ranking/animations/emote-taunt.json?v=contact-3');
  });

  it('caches a requested emote without loading the rest of the catalog', async () => {
    const clip = new AnimationClip('kick', 2, []);
    const load = vi.spyOn(AnimationLoader.prototype, 'loadAsync').mockResolvedValue([clip]);
    const first = loadAvatarDance('flip-kick');
    expect(loadAvatarDance('flip-kick')).toBe(first);
    expect(await first).toBe(clip);
    expect(load).toHaveBeenCalledTimes(1);
    expect(clip.duration).toBe(2);
  });

  it('allows retrying a failed request', async () => {
    const clip = new AnimationClip('headspin', 2, []);
    const load = vi
      .spyOn(AnimationLoader.prototype, 'loadAsync')
      .mockRejectedValueOnce(new Error('Offline'))
      .mockResolvedValueOnce([clip]);
    await expect(loadAvatarDance('headspin')).rejects.toThrow('Offline');
    expect(await loadAvatarDance('headspin')).toBe(clip);
    expect(load).toHaveBeenCalledTimes(2);
  });
});
