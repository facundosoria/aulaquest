import { afterEach, describe, expect, it, vi } from 'vitest';
import { PodiumScore } from '../../src/app/features/ranking/ui/ranking-podium-3d/podium-score.ts';
import { CeremonyEffects } from '../../src/app/features/ranking/ui/ranking-podium-3d/podium-scene/ceremony-effects.ts';
function audio() {
  const listeners = {};
  const media = {
    currentTime: 0,
    volume: 1,
    play: vi.fn(async () => {}),
    pause: vi.fn(),
    load: vi.fn(),
    removeAttribute: vi.fn(),
    addEventListener: vi.fn((name, cb) => {
      listeners[name] = cb;
    }),
    removeEventListener: vi.fn(),
  };
  vi.stubGlobal(
    'Audio',
    vi.fn(function () {
      return media;
    }),
  );
  return { media, listeners };
}
afterEach(() => vi.unstubAllGlobals());
describe('local soundtrack', () => {
  it('does not load audio without a gesture', () => {
    audio();
    new PodiumScore().cue({ tier: 'gold', progress: 0 });
    expect(Audio).not.toHaveBeenCalled();
  });
  it('plays the soundtrack continuously across shots and fades the ending', async () => {
    const { media, listeners } = audio();
    const score = new PodiumScore();
    expect(await score.enable()).toBe(true);
    expect(media.currentTime).toBe(0);
    expect(Audio).toHaveBeenCalledWith('assets/ranking/audio/podium-epic.webm');
    media.currentTime = 12;
    score.cue({ tier: 'gold', progress: 0 });
    expect(media.currentTime).toBe(12);
    expect(media.play).toHaveBeenCalledTimes(1);
    media.currentTime = 21;
    score.cue({ tier: null, progress: 0 });
    media.currentTime = 23;
    listeners.timeupdate();
    expect(media.volume).toBeCloseTo(0.275);
    score.stop();
    expect(media.pause).toHaveBeenCalled();
    expect(media.currentTime).toBe(0);
    score.cue({ tier: 'bronze', progress: 0 });
    expect(media.currentTime).toBe(0);
    expect(media.play).toHaveBeenCalledTimes(2);
    score.dispose();
    expect(media.removeAttribute).toHaveBeenCalledWith('src');
    expect(media.load).toHaveBeenCalled();
  });
  it('cancels a late play promise', async () => {
    const { media } = audio();
    let resolve;
    media.play.mockImplementation(
      () =>
        new Promise(done => {
          resolve = done;
        }),
    );
    const score = new PodiumScore();
    const pending = score.enable();
    score.stop();
    resolve();
    expect(await pending).toBe(false);
    expect(media.pause).toHaveBeenCalled();
  });
  it('handles blocked playback and pauses on hidden tabs', async () => {
    const { media } = audio();
    const score = new PodiumScore();
    await score.enable();
    score.pause(true);
    expect(media.pause).toHaveBeenCalled();
    score.pause(false);
    expect(media.play).toHaveBeenCalledTimes(2);
    media.play.mockRejectedValue(new Error('blocked'));
    expect(await score.enable()).toBe(false);
    score.dispose();
  });
});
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
