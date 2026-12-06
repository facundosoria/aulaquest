// @vitest-environment jsdom
import '@angular/compiler';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { WorldAudioPreferences } from '../../../core/services/world-audio-preferences.service';
import { AudioService } from './audio.service';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  /* Shared test environment. */
}

describe('world audio', () => {
  let context: AudioContext;
  const parameter = (): AudioParam =>
    ({
      value: 0,
      setValueAtTime: vi.fn(),
      setTargetAtTime: vi.fn(),
      exponentialRampToValueAtTime: vi.fn(),
    }) as unknown as AudioParam;

  beforeEach(() => {
    localStorage.clear();
    context = {
      currentTime: 0,
      state: 'running',
      destination: {},
      createGain: vi.fn(() => ({ gain: parameter(), connect: vi.fn() })),
      createOscillator: vi.fn(() => ({
        frequency: parameter(),
        connect: vi.fn(),
        start: vi.fn(),
        stop: vi.fn(),
      })),
      close: vi.fn().mockResolvedValue(undefined),
    } as unknown as AudioContext;
    vi.stubGlobal(
      'AudioContext',
      vi.fn(function () {
        return context;
      }),
    );
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    vi.unstubAllGlobals();
  });

  it('routes footsteps and rewards through one master gain, starting at 50 percent', () => {
    const audio = TestBed.inject(AudioService);
    audio.playFootstep(false);
    const master = vi.mocked(context.createGain).mock.results[0].value as GainNode;
    expect(master.gain.value).toBe(0.5);
    audio.playCoin();
    const rewardGain = vi.mocked(context.createGain).mock.results[2].value as GainNode;
    expect(rewardGain.connect).toHaveBeenCalledWith(master);
    TestBed.inject(WorldAudioPreferences).setEffects(0);
    TestBed.tick();
    expect(master.gain.setTargetAtTime).toHaveBeenLastCalledWith(0, 0, 0.015);
    const count = vi.mocked(context.createOscillator).mock.calls.length;
    audio.playFootstep(true);
    expect(context.createOscillator).toHaveBeenCalledTimes(count);
  });

  it('deduplicates the same click and gives Listo a distinct multi-note confirmation', () => {
    const audio = TestBed.inject(AudioService);
    audio.playClick();
    audio.playClick();
    expect(context.createOscillator).toHaveBeenCalledTimes(1);
    audio.playConfirm();
    expect(context.createOscillator).toHaveBeenCalledTimes(5);
  });
});
