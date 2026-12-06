import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { PodiumScore } from './podium-score';

class AudioDouble {
  currentTime = 0;
  volume = 0;
  preload = '';
  readonly play = vi.fn((): Promise<void> => Promise.resolve());
  readonly pause = vi.fn();
  readonly addEventListener = vi.fn<(event: string, listener: () => void) => void>();
  readonly removeEventListener = vi.fn();
  readonly removeAttribute = vi.fn();
  readonly load = vi.fn();
}

function pendingPlay(): {
  promise: Promise<void>;
  resolve: () => void;
  reject: (error: unknown) => void;
} {
  let resolve!: () => void;
  let reject!: (error: unknown) => void;
  const promise = new Promise<void>((yes, no) => {
    resolve = yes;
    reject = no;
  });
  return { promise, resolve, reject };
}

describe('PodiumScore playback ownership', () => {
  let created: AudioDouble[];
  let initialPlay: Promise<void> | undefined;

  beforeEach(() => {
    created = [];
    initialPlay = undefined;
    vi.stubGlobal(
      'Audio',
      class extends AudioDouble {
        constructor() {
          super();
          if (initialPlay) this.play.mockReturnValueOnce(initialPlay);
          created.push(this);
        }
      },
    );
  });
  afterEach(() => vi.unstubAllGlobals());

  it('does not create or play audio before enable is requested', () => {
    const score = new PodiumScore();
    score.pause(false);
    score.stop();
    score.dispose();
    expect(created).toHaveLength(0);
  });

  it('enables playback and pauses the active audio when hidden', async () => {
    const score = new PodiumScore();
    expect(await score.enable()).toBe(true);
    score.pause(true);
    expect(created[0].play).toHaveBeenCalledTimes(1);
    expect(created[0].pause).toHaveBeenCalledTimes(1);
  });

  it.each([
    [1, 0.2],
    [0.1, 0.1],
  ])('plays softly and fades from the configured limit (%s)', async (preference, level) => {
    const score = new PodiumScore(() => preference);
    await score.enable();
    const audio = created[0];
    expect(audio.volume).toBe(level);

    score.cue({ tier: 'silver', progress: 0 });
    score.cue({ tier: null, progress: 0 });
    expect(audio.play).toHaveBeenCalledOnce();
    audio.currentTime = 2;
    const [, updateVolume] = audio.addEventListener.mock.calls.find(
      ([event]) => event === 'timeupdate',
    )!;
    updateVolume();
    expect(audio.volume).toBeCloseTo(level / 2);

    score.stop();
    expect(audio.pause).toHaveBeenCalledOnce();
    expect(audio.currentTime).toBe(0);
  });

  it('does not load the soundtrack while music is muted', async () => {
    const score = new PodiumScore(() => 0);
    expect(await score.enable()).toBe(false);
    expect(created).toHaveLength(0);
  });

  it('pauses the initial pending play and resumes without resetting the position', async () => {
    const score = new PodiumScore();
    const waiting = pendingPlay();
    initialPlay = waiting.promise;
    const enabled = score.enable();
    const audio = created[0];
    audio.currentTime = 2;

    score.pause(true);
    expect(audio.pause).toHaveBeenCalledTimes(1);
    score.pause(false);
    expect(audio.play).toHaveBeenCalledTimes(2);
    waiting.reject(new DOMException('Paused by visibility', 'AbortError'));

    expect(await enabled).toBe(true);
    expect(audio.currentTime).toBe(2);
    score.cue({ tier: 'gold', progress: 0 });
    expect(audio.play).toHaveBeenCalledTimes(2);
  });

  it('does not resume on visibility after a pending enable was stopped', async () => {
    const score = new PodiumScore();
    const waiting = pendingPlay();
    initialPlay = waiting.promise;
    const enabled = score.enable();
    score.pause(true);
    score.stop();
    waiting.reject(new DOMException('Playback stopped', 'AbortError'));

    expect(await enabled).toBeUndefined();
    score.pause(false);
    expect(created[0].play).toHaveBeenCalledTimes(1);
  });

  it('reports a rejected playback without throwing', async () => {
    const score = new PodiumScore();
    const first = score.enable();
    await first;
    created[0].play.mockRejectedValueOnce(new Error('playback denied'));
    expect(await score.enable()).toBe(false);
  });

  it('does not pause a newer enable when an older call resolves on the same audio', async () => {
    const score = new PodiumScore();
    await score.enable();
    const waiting = pendingPlay();
    created[0].play.mockReturnValueOnce(waiting.promise);
    const older = score.enable();
    expect(await score.enable()).toBe(true);

    waiting.resolve();
    expect(await older).toBeUndefined();
    expect(created[0].pause).not.toHaveBeenCalled();
  });

  it('does not pause the new audio after disposal when an older enable resolves', async () => {
    const score = new PodiumScore();
    await score.enable();
    const waiting = pendingPlay();
    created[0].play.mockReturnValueOnce(waiting.promise);
    const older = score.enable();
    score.dispose();
    expect(await score.enable()).toBe(true);

    waiting.resolve();
    expect(await older).toBeUndefined();
    expect(created).toHaveLength(2);
    expect(created[1].pause).not.toHaveBeenCalled();
  });

  it('keeps the newer playback active when an older call rejects after disposal', async () => {
    const score = new PodiumScore();
    await score.enable();
    const waiting = pendingPlay();
    created[0].play.mockReturnValueOnce(waiting.promise);
    const older = score.enable();
    score.dispose();
    expect(await score.enable()).toBe(true);

    waiting.reject(new Error('old playback failed'));
    expect(await older).toBeUndefined();
    score.pause(true);
    expect(created[1].pause).toHaveBeenCalledTimes(1);
  });

  it('leaves stop in control when a pending enable resolves late', async () => {
    const score = new PodiumScore();
    await score.enable();
    const waiting = pendingPlay();
    created[0].play.mockReturnValueOnce(waiting.promise);
    const older = score.enable();
    score.stop();

    waiting.resolve();
    expect(await older).toBeUndefined();
    expect(created[0].pause).toHaveBeenCalledTimes(1);
  });

  it('ignores a rejected old cue after a newer enable owns playback', async () => {
    const score = new PodiumScore();
    await score.enable();
    score.stop();
    const waiting = pendingPlay();
    created[0].play.mockReturnValueOnce(waiting.promise);
    score.cue({ tier: 'gold', progress: 0 });
    expect(await score.enable()).toBe(true);
    created[0].pause.mockClear();

    waiting.reject(new Error('old cue failed'));
    await Promise.resolve();
    score.pause(true);
    expect(created[0].pause).toHaveBeenCalledTimes(1);
  });

  it('ignores a rejected old resume after disposal and a newer enable', async () => {
    const score = new PodiumScore();
    await score.enable();
    const waiting = pendingPlay();
    created[0].play.mockReturnValueOnce(waiting.promise);
    score.pause(true);
    score.pause(false);
    score.dispose();
    expect(await score.enable()).toBe(true);

    waiting.reject(new Error('old resume failed'));
    await Promise.resolve();
    score.pause(true);
    expect(created[1].pause).toHaveBeenCalledTimes(1);
  });
});
