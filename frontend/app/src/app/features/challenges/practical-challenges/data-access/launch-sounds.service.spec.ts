import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { LaunchSoundsService } from './launch-sounds.service';

describe('LaunchSoundsService', () => {
  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({});
  });

  afterEach(() => {
    localStorage.clear();
  });

  it('is on until the student turns it off', () => {
    expect(TestBed.inject(LaunchSoundsService).enabled()).toBe(true);
  });

  it('remembers the choice in this browser', () => {
    TestBed.inject(LaunchSoundsService).setEnabled(false);
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({});

    expect(TestBed.inject(LaunchSoundsService).enabled()).toBe(false);
  });

  it('plays nothing while it is off and never throws without Web Audio', () => {
    const service = TestBed.inject(LaunchSoundsService);
    service.setEnabled(false);
    expect(() => service.play('tab')).not.toThrow();

    service.setEnabled(true);
    expect(() => service.play('ready')).not.toThrow();
  });

  it('skips the silence in front of an effect and drops a burst of the same click', async () => {
    const starts: number[][] = [];
    const samples = new Float32Array(1_000);
    samples.fill(1, 500);
    const buffer = { sampleRate: 1_000, getChannelData: () => samples } as unknown as AudioBuffer;
    const node = { connect: (next: unknown) => next };
    class FakeContext {
      readonly destination = {};
      resume = (): Promise<void> => Promise.resolve();
      decodeAudioData = (): Promise<AudioBuffer> => Promise.resolve(buffer);
      createGain = (): unknown => ({ ...node, gain: { value: 0 } });
      createBufferSource = (): unknown => ({
        ...node,
        buffer: null,
        start: (...args: number[]) => starts.push(args),
      });
    }
    vi.stubGlobal('AudioContext', FakeContext);
    vi.stubGlobal('fetch', () => Promise.resolve({ arrayBuffer: () => new ArrayBuffer(8) }));
    const service = TestBed.inject(LaunchSoundsService);

    service.play('tab');
    service.play('tab');
    await vi.waitFor(() => expect(starts).toHaveLength(1));

    expect(starts[0]?.[1]).toBeCloseTo(0.497, 3);
    vi.unstubAllGlobals();
  });
});
