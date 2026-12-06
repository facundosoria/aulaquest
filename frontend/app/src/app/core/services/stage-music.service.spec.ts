// @vitest-environment jsdom
import '@angular/compiler';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { WorldAudioPreferences } from './world-audio-preferences.service';
try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  /* Shared test environment. */
}
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { LoggerService } from '../logger/logger.service';
import { StageMusicService, type MusicStage } from './stage-music.service';

describe('StageMusicService', () => {
  let service: StageMusicService;
  let player: HTMLAudioElement;

  beforeEach(() => {
    vi.useFakeTimers();
    localStorage.clear();
    player = {
      src: '',
      loop: false,
      volume: 1,
      preload: '',
      play: vi.fn().mockResolvedValue(undefined),
      pause: vi.fn(),
      load: vi.fn(),
      removeAttribute: vi.fn(),
    } as unknown as HTMLAudioElement;
    vi.stubGlobal(
      'Audio',
      vi.fn(function () {
        return player;
      }),
    );
    service = TestBed.inject(StageMusicService);
  });

  afterEach(() => {
    service.ngOnDestroy();
    TestBed.resetTestingModule();
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('resolves assets under the application base path', () => {
    const base = document.createElement('base');
    base.href = 'https://example.test/campus/';
    document.head.prepend(base);
    try {
      service.select('harbor');
      expect(new URL(player.src, document.baseURI).pathname).toBe(
        '/campus/assets/music/stages/harbor.opus',
      );
    } finally {
      base.remove();
    }
  });

  it('records unsupported playback without scheduling an autoplay retry', async () => {
    const log = vi
      .spyOn(TestBed.inject(LoggerService), 'error')
      .mockImplementation(() => undefined);
    vi.mocked(player.play).mockRejectedValueOnce(
      new DOMException('Unsupported codec', 'NotSupportedError'),
    );
    service.select('harbor');
    await Promise.resolve();
    await Promise.resolve();
    expect(log).toHaveBeenCalledWith('Stage music playback failed', {
      stage: 'harbor',
      name: 'NotSupportedError',
    });
    document.dispatchEvent(new Event('pointerdown'));
    expect(player.play).toHaveBeenCalledTimes(1);
    log.mockRestore();
  });

  it('allows selecting the same stage again after a transient playback failure', async () => {
    const log = vi
      .spyOn(TestBed.inject(LoggerService), 'error')
      .mockImplementation(() => undefined);
    vi.mocked(player.play).mockRejectedValueOnce(
      new DOMException('Temporary network failure', 'NotSupportedError'),
    );
    try {
      service.select('meadow');
      await Promise.resolve();
      await Promise.resolve();
      expect(player.play).toHaveBeenCalledTimes(1);
      service.select('meadow');
      await vi.advanceTimersByTimeAsync(600);
      expect(player.play).toHaveBeenCalledTimes(2);
      expect(player.volume).toBeCloseTo(0.3);
    } finally {
      log.mockRestore();
    }
  });

  it('updates a playing track when the volume changes and restores mute', async () => {
    service.select('meadow');
    await vi.advanceTimersByTimeAsync(600);
    TestBed.inject(WorldAudioPreferences).setMusic(80);
    TestBed.tick();
    expect(player.volume).toBeCloseTo(0.8);
    TestBed.inject(WorldAudioPreferences).setMusic(0);
    TestBed.tick();
    expect(player.volume).toBe(0);
  });

  it('fades out the previous track before starting the latest requested stage', async () => {
    service.select('meadow');
    await vi.advanceTimersByTimeAsync(600);
    service.select('lava');
    await vi.advanceTimersByTimeAsync(200);
    service.select('snow');
    expect(player.src).toContain('meadow.opus');
    await vi.advanceTimersByTimeAsync(600);
    expect(player.src).toContain('snow.opus');
    expect(player.volume).toBe(0);
    await vi.advanceTimersByTimeAsync(600);
    expect(player.volume).toBeCloseTo(0.3);
    expect(Audio).toHaveBeenCalledTimes(1);
  });

  it('fades in and fades out before releasing the player', async () => {
    vi.useFakeTimers();
    service.select('meadow');
    await vi.advanceTimersByTimeAsync(0);
    expect(player.volume).toBe(0);
    await vi.advanceTimersByTimeAsync(300);
    expect(player.volume).toBeGreaterThan(0);
    expect(player.volume).toBeLessThan(0.3);
    await vi.advanceTimersByTimeAsync(300);
    expect(player.volume).toBeCloseTo(0.3);
    service.stop();
    expect(player.removeAttribute).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(600);
    expect(player.volume).toBe(0);
    expect(player.removeAttribute).toHaveBeenCalledWith('src');
    vi.useRealTimers();
  });

  it.each<MusicStage>([
    'harbor',
    'archipelago',
    'meadow',
    'desert',
    'snow',
    'japan',
    'pirate',
    'lava',
    'cemetery',
    'cyberpunk',
    'space',
    'zombie',
  ])('selects the asset for %s', stage => {
    service.select(stage);
    expect(player.src).toBe(`assets/music/stages/${stage}.opus`);
  });

  it('ignores autoplay rejection after the page has stopped', async () => {
    let reject!: (reason: unknown) => void;
    vi.mocked(player.play).mockReturnValueOnce(
      new Promise((_, fail) => {
        reject = fail;
      }),
    );
    service.select('harbor');
    service.stop();
    reject(new DOMException('', 'NotAllowedError'));
    await vi.advanceTimersByTimeAsync(0);
    document.dispatchEvent(new Event('pointerdown'));
    expect(player.play).toHaveBeenCalledTimes(1);
  });

  it('loops the selected track at 30 percent without restarting the same stage', async () => {
    service.select('meadow');
    service.select('meadow');
    expect(player.src).toBe('assets/music/stages/meadow.opus');
    expect(player.loop).toBe(true);
    await vi.advanceTimersByTimeAsync(600);
    expect(player.volume).toBe(0.3);
    expect(player.play).toHaveBeenCalledTimes(1);
  });

  it('reuses one player and pauses before changing tracks', () => {
    service.select('harbor');
    service.select('archipelago');
    expect(Audio).toHaveBeenCalledTimes(1);
    expect(player.pause).toHaveBeenCalled();
    expect(player.src).toContain('archipelago.opus');
  });

  it('retries autoplay on interaction and removes the retry after stopping', async () => {
    vi.mocked(player.play).mockRejectedValueOnce(new DOMException('', 'NotAllowedError'));
    service.select('snow');
    await vi.advanceTimersByTimeAsync(0);
    document.dispatchEvent(new Event('pointerdown'));
    expect(player.play).toHaveBeenCalledTimes(2);
    service.stop();
    document.dispatchEvent(new Event('keydown'));
    expect(player.play).toHaveBeenCalledTimes(2);
    expect(player.removeAttribute).toHaveBeenCalledWith('src');
  });

  it('ignores a blocked request from a previous stage', async () => {
    let reject!: (reason: unknown) => void;
    vi.mocked(player.play).mockReturnValueOnce(
      new Promise((_, fail) => {
        reject = fail;
      }),
    );
    service.select('lava');
    service.select('space');
    reject(new DOMException('', 'NotAllowedError'));
    await vi.advanceTimersByTimeAsync(0);
    document.dispatchEvent(new Event('pointerdown'));
    expect(player.play).toHaveBeenCalledTimes(2);
  });

  it('does not retry media errors on interaction', async () => {
    vi.mocked(player.play).mockRejectedValueOnce(new DOMException('', 'NotSupportedError'));
    service.select('pirate');
    await vi.advanceTimersByTimeAsync(0);
    document.dispatchEvent(new Event('pointerdown'));
    expect(player.play).toHaveBeenCalledTimes(1);
  });
});
