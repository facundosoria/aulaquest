import { afterEach, beforeEach, describe, expect, it, type Mock, vi } from 'vitest';

import { MechanicSound } from './mechanic-sound';

interface AudioParameterMock {
  value: number;
  setValueAtTime: Mock;
  exponentialRampToValueAtTime: Mock;
}

interface GainNodeMock {
  gain: AudioParameterMock;
  connect: Mock;
}

interface AudioGraphMock {
  context: {
    currentTime: number;
    sampleRate: number;
    state: string;
    destination: object;
    resume: Mock;
    createGain: Mock;
    createOscillator: Mock;
    createBufferSource: Mock;
    createBiquadFilter: Mock;
    createBuffer: Mock;
  };
  constructor: Mock;
  master: GainNodeMock;
  gains: GainNodeMock[];
  oscillator: {
    type: string;
    frequency: AudioParameterMock;
    connect: Mock;
    start: Mock;
    stop: Mock;
  };
  source: { buffer: unknown; connect: Mock; start: Mock; stop: Mock };
  filter: { type: string; Q: { value: number }; frequency: AudioParameterMock; connect: Mock };
  samples: Float32Array;
  buffer: { getChannelData: Mock };
}

const audioParameter = (): AudioParameterMock => ({
  value: 0,
  setValueAtTime: vi.fn(),
  exponentialRampToValueAtTime: vi.fn(),
});

const audioGraph = (): AudioGraphMock => {
  const master = { gain: audioParameter(), connect: vi.fn() };
  const gains: (typeof master)[] = [];
  const oscillator = {
    type: '',
    frequency: audioParameter(),
    connect: vi.fn(),
    start: vi.fn(),
    stop: vi.fn(),
  };
  const source = { buffer: null as unknown, connect: vi.fn(), start: vi.fn(), stop: vi.fn() };
  const filter = { type: '', Q: { value: 0 }, frequency: audioParameter(), connect: vi.fn() };
  const samples = new Float32Array(50);
  const buffer = { getChannelData: vi.fn(() => samples) };
  const context = {
    currentTime: 4,
    sampleRate: 100,
    state: 'running',
    destination: {},
    resume: vi.fn(() => Promise.resolve()),
    createGain: vi.fn(() => {
      const gain = gains.length === 0 ? master : { gain: audioParameter(), connect: vi.fn() };
      gains.push(gain);
      return gain;
    }),
    createOscillator: vi.fn(() => oscillator),
    createBufferSource: vi.fn(() => source),
    createBiquadFilter: vi.fn(() => filter),
    createBuffer: vi.fn(() => buffer),
  };
  const constructor = vi.fn(function MockAudioContext() {
    return context;
  });
  return { context, constructor, master, gains, oscillator, source, filter, samples, buffer };
};

describe('MechanicSound public audio behavior', () => {
  let graph: ReturnType<typeof audioGraph>;
  let sound: MechanicSound;

  beforeEach(() => {
    localStorage.clear();
    graph = audioGraph();
    vi.stubGlobal('AudioContext', graph.constructor);
    vi.stubGlobal('webkitAudioContext', undefined);
    sound = new MechanicSound();
  });

  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
    localStorage.clear();
  });

  it('starts enabled when no preference was saved and does not create audio eagerly', () => {
    expect(sound.enabled()).toBe(true);
    expect(graph.constructor).not.toHaveBeenCalled();
  });

  it('reads a saved off preference without opening an audio context', () => {
    localStorage.setItem('arcade-mechanic-sound', 'off');
    const muted = new MechanicSound();
    expect(muted.enabled()).toBe(false);
    expect(muted.unlock()).toBeNull();
    expect(graph.constructor).not.toHaveBeenCalled();
  });

  it('persists both enabled and disabled preferences for the next visit', () => {
    sound.setEnabled(false);
    expect(localStorage.getItem('arcade-mechanic-sound')).toBe('off');
    expect(new MechanicSound().enabled()).toBe(false);
    sound.setEnabled(true);
    expect(localStorage.getItem('arcade-mechanic-sound')).toBe('on');
    expect(new MechanicSound().enabled()).toBe(true);
  });

  it('keeps sound available when reading storage is forbidden', () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new Error('Storage blocked');
    });
    expect(new MechanicSound().enabled()).toBe(true);
  });

  it('still applies a preference in memory when persisting it fails', () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('Storage blocked');
    });
    expect(() => sound.setEnabled(false)).not.toThrow();
    expect(sound.enabled()).toBe(false);
    expect(sound.unlock()).toBeNull();
  });

  it('creates one quiet master channel and reuses the context on later gestures', () => {
    expect(sound.unlock()).toBe(graph.context);
    expect(sound.unlock()).toBe(graph.context);
    expect(graph.constructor).toHaveBeenCalledOnce();
    expect(graph.master.gain.value).toBe(0.15);
    expect(graph.master.connect).toHaveBeenCalledExactlyOnceWith(graph.context.destination);
    expect(graph.context.createBuffer).toHaveBeenCalledExactlyOnceWith(1, 50, 100);
  });

  it('resumes a suspended context on the next user gesture', () => {
    graph.context.state = 'suspended';
    expect(sound.unlock()).toBe(graph.context);
    expect(graph.context.resume).toHaveBeenCalledOnce();
  });

  it('does not resume a running context unnecessarily', () => {
    sound.unlock();
    expect(graph.context.resume).not.toHaveBeenCalled();
  });

  it('uses the prefixed browser constructor when the standard API is absent', () => {
    vi.stubGlobal('AudioContext', undefined);
    vi.stubGlobal('webkitAudioContext', graph.constructor);
    expect(sound.unlock()).toBe(graph.context);
    expect(graph.constructor).toHaveBeenCalledOnce();
  });

  it('silently skips playback when Web Audio is unavailable', () => {
    vi.stubGlobal('AudioContext', undefined);
    expect(sound.unlock()).toBeNull();
    expect(() => {
      sound.beep();
      sound.clac();
      sound.carriageReturn();
    }).not.toThrow();
    expect(graph.context.createOscillator).not.toHaveBeenCalled();
  });

  it('recovers on a later gesture after audio initialization fails', () => {
    graph.constructor.mockImplementationOnce(function BrokenAudioContext() {
      throw new Error('Audio blocked');
    });
    expect(sound.unlock()).toBeNull();
    expect(sound.unlock()).toBe(graph.context);
    expect(graph.constructor).toHaveBeenCalledTimes(2);
  });

  it('treats a failed resume as unavailable for that gesture', () => {
    graph.context.state = 'suspended';
    graph.context.resume.mockImplementationOnce(() => {
      throw new Error('Resume blocked');
    });
    expect(sound.unlock()).toBeNull();
    expect(sound.unlock()).toBe(graph.context);
  });

  it('makes the key beep short, high and connected to the master channel', () => {
    sound.beep();
    expect(graph.oscillator.type).toBe('square');
    expect(graph.oscillator.frequency.setValueAtTime).toHaveBeenCalledWith(1800, 4);
    expect(graph.oscillator.start).toHaveBeenCalledWith(4);
    expect(graph.oscillator.stop).toHaveBeenCalledWith(expect.closeTo(4.09));
    expect(graph.oscillator.connect).toHaveBeenCalledWith(graph.gains[1]);
    expect(graph.gains[1].connect).toHaveBeenCalledWith(graph.master);
  });

  it('fades a tone in and out to avoid an abrupt click', () => {
    sound.beep();
    const envelope = graph.gains[1].gain;
    expect(envelope.setValueAtTime).toHaveBeenCalledWith(0.0001, 4);
    expect(envelope.exponentialRampToValueAtTime).toHaveBeenCalledWith(0.6, 4.004);
    expect(envelope.exponentialRampToValueAtTime).toHaveBeenCalledWith(0.0001, 4.04);
  });

  it('schedules the confirmation beep after the first beep', () => {
    sound.doubleBeep();
    expect(graph.context.createOscillator).toHaveBeenCalledTimes(2);
    expect(graph.oscillator.start).toHaveBeenNthCalledWith(1, 4);
    expect(graph.oscillator.start).toHaveBeenNthCalledWith(2, 4.09);
    expect(graph.constructor).toHaveBeenCalledOnce();
  });

  it('combines filtered noise and a descending tone for a typebar clack', () => {
    sound.clac();
    expect(graph.source.buffer).toBe(graph.buffer);
    expect(graph.filter.type).toBe('bandpass');
    expect(graph.filter.frequency.setValueAtTime).toHaveBeenCalledWith(2500, 4);
    expect(graph.oscillator.type).toBe('triangle');
    expect(graph.oscillator.frequency.exponentialRampToValueAtTime).toHaveBeenCalledWith(60, 4.04);
    expect(graph.source.connect).toHaveBeenCalledWith(graph.filter);
  });

  it('uses filtered noise without a pitched tone for the space bar', () => {
    sound.softClac();
    expect(graph.filter.frequency.setValueAtTime).toHaveBeenCalledWith(1400, 4);
    expect(graph.filter.Q.value).toBe(0.8);
    expect(graph.context.createOscillator).not.toHaveBeenCalled();
    expect(graph.gains[1].gain.setValueAtTime).toHaveBeenCalledWith(0.35, 4);
  });

  it('plays both bell frequencies at the same time', () => {
    sound.bell();
    expect(graph.context.createOscillator).toHaveBeenCalledTimes(2);
    expect(graph.oscillator.frequency.setValueAtTime).toHaveBeenNthCalledWith(1, 2000, 4);
    expect(graph.oscillator.frequency.setValueAtTime).toHaveBeenNthCalledWith(2, 3000, 4);
    expect(graph.oscillator.start.mock.calls).toEqual([[4], [4]]);
  });

  it('sweeps the carriage return noise upward and stops its source', () => {
    vi.spyOn(Math, 'random').mockReturnValue(0.5);
    sound.carriageReturn();
    expect(graph.filter.frequency.setValueAtTime).toHaveBeenCalledWith(300, 4);
    expect(graph.filter.frequency.exponentialRampToValueAtTime).toHaveBeenCalledWith(3000, 4.25);
    expect(graph.source.start).toHaveBeenCalledWith(4, 0.1);
    expect(graph.source.stop).toHaveBeenCalledWith(expect.closeTo(4.27));
  });

  it('uses low-pass noise for backspace without sweeping the frequency', () => {
    sound.backspace();
    expect(graph.filter.type).toBe('lowpass');
    expect(graph.filter.frequency.setValueAtTime).toHaveBeenCalledWith(900, 4);
    expect(graph.filter.frequency.exponentialRampToValueAtTime).not.toHaveBeenCalled();
    expect(graph.source.stop).toHaveBeenCalledWith(expect.closeTo(4.07));
  });

  it('fills a reusable mono noise buffer with bounded sample values', () => {
    vi.spyOn(Math, 'random').mockReturnValue(0.25);
    sound.softClac();
    sound.backspace();
    expect(graph.buffer.getChannelData).toHaveBeenCalledExactlyOnceWith(0);
    expect([...graph.samples]).toEqual(Array.from({ length: 50 }, () => -0.5));
    expect(graph.context.createBuffer).toHaveBeenCalledOnce();
  });

  it('stops scheduling every effect when muted after the context was unlocked', () => {
    sound.unlock();
    sound.setEnabled(false);
    sound.beep();
    sound.doubleBeep();
    sound.clac();
    sound.softClac();
    sound.bell();
    sound.carriageReturn();
    sound.backspace();
    expect(graph.context.createOscillator).not.toHaveBeenCalled();
    expect(graph.context.createBufferSource).not.toHaveBeenCalled();
    sound.setEnabled(true);
    sound.beep();
    expect(graph.context.createOscillator).toHaveBeenCalledOnce();
    expect(graph.constructor).toHaveBeenCalledOnce();
  });
});
