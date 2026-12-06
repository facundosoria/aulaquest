import { Injectable, signal } from '@angular/core';

/** Where the on/off choice is remembered between visits. */
const STORAGE_KEY = 'arcade-mechanic-sound';

/** Master volume: the synthesized clicks are loud at full scale. */
const VOLUME = 0.15;

/** Length of the noise buffer the clacks and the carriage return read from. */
const NOISE_SECONDS = 0.5;

/** A quick fade-in avoids a click at the very start of each tone. */
const ATTACK_SECONDS = 0.004;

/** Reads the saved choice. Without storage (private window) sound stays on. */
function readEnabled(): boolean {
  try {
    return localStorage.getItem(STORAGE_KEY) !== 'off';
  } catch {
    return true;
  }
}

/**
 * The sounds of the arcade machines, synthesized with Web Audio so there are no
 * files to load. Nothing plays until the student has made a gesture: browsers
 * refuse to start an AudioContext before that, so the components call
 * `unlock()` on their first key press or click.
 */
@Injectable({ providedIn: 'root' })
export class MechanicSound {
  /** Whether the machines make sound. Remembered in localStorage. */
  readonly enabled = signal(readEnabled());

  private context: AudioContext | null = null;
  private master: GainNode | null = null;
  private noise: AudioBuffer | null = null;

  /** Turns the sound on or off and remembers the choice. */
  setEnabled(on: boolean): void {
    this.enabled.set(on);
    try {
      localStorage.setItem(STORAGE_KEY, on ? 'on' : 'off');
    } catch {
      /* Without storage the choice lasts for this page only. */
    }
  }

  /**
   * Creates the AudioContext on the student's first gesture and resumes it if
   * the browser suspended it. Safe to call on every key press.
   * @returns the context, or null when sound is off or Web Audio is missing
   */
  unlock(): AudioContext | null {
    if (!this.enabled()) return null;
    try {
      if (!this.context) {
        const Ctor =
          window.AudioContext ??
          (window as Window & { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
        if (!Ctor) return null;
        this.context = new Ctor();
        this.master = this.context.createGain();
        this.master.gain.value = VOLUME;
        this.master.connect(this.context.destination);
        this.noise = this.buildNoise(this.context);
      }
      if (this.context.state === 'suspended') void this.context.resume();
      return this.context;
    } catch {
      return null;
    }
  }

  /** A short high beep: each key that changes the display. */
  beep(): void {
    this.tone(1800, 0.04, 'square', 0.6);
  }

  /** Two beeps: the calculator confirmed its answer. */
  doubleBeep(): void {
    this.tone(1800, 0.04, 'square', 0.6);
    this.tone(1800, 0.04, 'square', 0.6, 0.09);
  }

  /** A hard mechanical clack: a typebar hitting the paper. */
  clac(): void {
    this.noiseBurst('bandpass', 2500, 1.2, 0.025, 1);
    this.tone(140, 0.04, 'triangle', 0.7, 0, 60);
  }

  /** A softer clack: the space bar. */
  softClac(): void {
    this.noiseBurst('bandpass', 1400, 0.8, 0.03, 0.35);
  }

  /** The chest opens and spills its gold: a quick run of coin chimes, the second note higher. */
  coins(): void {
    [0, 0.06, 0.12, 0.2, 0.27, 0.35].forEach((delay, i) => {
      this.tone(i % 2 === 0 ? 1319 : 1760, 0.1, 'square', 0.4, delay);
      this.tone(2637, 0.08, 'triangle', 0.25, delay + 0.015);
    });
  }

  /**
   * A heavy rubber stamp hitting the counter: a dull thud, a low knock and a sub-bass punch under
   * it. Its peaks go past 1 on purpose, to stand out over the quiet master volume.
   */
  stamp(): void {
    this.noiseBurst('lowpass', 800, 0.8, 0.14, 2.4);
    this.tone(120, 0.16, 'triangle', 2, 0, 45);
    this.tone(65, 0.22, 'sine', 2.2, 0, 35);
  }

  /**
   * A handful of coins spilling out and scattering: short metallic pings of uneven pitch that thin
   * out over half a second, each with a faint ring above it, then a bright "ching" to close.
   */
  coinSpill(): void {
    const pings: readonly (readonly [delay: number, freq: number])[] = [
      [0.02, 3520],
      [0.05, 2960],
      [0.08, 3951],
      [0.12, 3136],
      [0.17, 4186],
      [0.23, 3322],
      [0.3, 3729],
      [0.38, 3136],
      [0.47, 3951],
    ];
    pings.forEach(([delay, freq], i) => {
      const peak = 0.7 - i * 0.05;
      this.tone(freq, 0.07, 'sine', peak, delay);
      this.tone(freq * 2.76, 0.05, 'sine', peak * 0.4, delay);
    });
    this.tone(2637, 0.35, 'sine', 0.6, 0.55);
    this.tone(5274, 0.3, 'sine', 0.3, 0.56);
  }

  /** The bell that warns the student is near the end of the line. */
  bell(): void {
    this.tone(2000, 0.6, 'sine', 0.5);
    this.tone(3000, 0.6, 'sine', 0.35);
  }

  /** The carriage return: a long sweep of noise. */
  carriageReturn(): void {
    this.noiseBurst('bandpass', 300, 2, 0.25, 0.9, 3000);
  }

  /** The soft thud of erasing a character. */
  backspace(): void {
    this.noiseBurst('lowpass', 900, 0.7, 0.05, 0.4);
  }

  private tone(
    freq: number,
    dur: number,
    type: OscillatorType,
    peak: number,
    delay = 0,
    endFreq = 0,
  ): void {
    const ctx = this.unlock();
    if (!ctx || !this.master) return;
    const t = ctx.currentTime + delay;
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = type;
    osc.frequency.setValueAtTime(freq, t);
    if (endFreq) osc.frequency.exponentialRampToValueAtTime(endFreq, t + dur);
    gain.gain.setValueAtTime(0.0001, t);
    gain.gain.exponentialRampToValueAtTime(peak, t + ATTACK_SECONDS);
    gain.gain.exponentialRampToValueAtTime(0.0001, t + dur);
    osc.connect(gain);
    gain.connect(this.master);
    osc.start(t);
    osc.stop(t + dur + 0.05);
  }

  private noiseBurst(
    filter: BiquadFilterType,
    freq: number,
    q: number,
    dur: number,
    peak: number,
    sweepTo = 0,
  ): void {
    const ctx = this.unlock();
    if (!ctx || !this.master || !this.noise) return;
    const t = ctx.currentTime;
    const src = ctx.createBufferSource();
    src.buffer = this.noise;
    const band = ctx.createBiquadFilter();
    band.type = filter;
    band.Q.value = q;
    band.frequency.setValueAtTime(freq, t);
    if (sweepTo) band.frequency.exponentialRampToValueAtTime(sweepTo, t + dur);
    const gain = ctx.createGain();
    gain.gain.setValueAtTime(peak, t);
    gain.gain.exponentialRampToValueAtTime(0.0001, t + dur);
    src.connect(band);
    band.connect(gain);
    gain.connect(this.master);
    // A random start offset makes each burst sound different from the last.
    src.start(t, Math.random() * 0.2);
    src.stop(t + dur + 0.02);
  }

  private buildNoise(ctx: AudioContext): AudioBuffer {
    const buffer = ctx.createBuffer(1, Math.floor(ctx.sampleRate * NOISE_SECONDS), ctx.sampleRate);
    const data = buffer.getChannelData(0);
    for (let i = 0; i < data.length; i++) data[i] = Math.random() * 2 - 1;
    return buffer;
  }
}
