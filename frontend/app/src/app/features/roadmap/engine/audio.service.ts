import { effect, inject, Injectable, OnDestroy } from '@angular/core';
import { WorldAudioPreferences } from '../../../core/services/world-audio-preferences.service';

@Injectable({
  providedIn: 'root',
})
export class AudioService implements OnDestroy {
  private readonly preferences = inject(WorldAudioPreferences);
  private ctx: AudioContext | null = null;
  // Every generated game effect uses this gain; music and notifications keep their own channels.
  private master: GainNode | null = null;
  private lastClick = -Infinity;

  constructor() {
    effect(() => {
      const volume = this.preferences.effects() / 100;
      if (this.master && this.ctx)
        this.master.gain.setTargetAtTime(volume, this.ctx.currentTime, 0.015);
    });
  }

  private getContext(): AudioContext | null {
    if (typeof window === 'undefined') return null;
    if (!this.ctx) {
      const AudioCtx =
        window.AudioContext ||
        (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      if (AudioCtx) {
        try {
          this.ctx = new AudioCtx();
          this.master = this.ctx.createGain();
          this.master.gain.value = this.preferences.effects() / 100;
          this.master.connect(this.ctx.destination);
        } catch {
          return null;
        }
      }
    }
    if (this.ctx?.state === 'suspended') {
      this.ctx.resume().catch(() => undefined);
    }
    return this.ctx;
  }

  playCoin(): void {
    const ctx = this.getContext();
    if (!ctx) return;
    const now = ctx.currentTime;

    const osc = ctx.createOscillator();
    const gain = ctx.createGain();

    osc.type = 'sine';
    osc.frequency.setValueAtTime(987.77, now); // B5
    osc.frequency.setValueAtTime(1318.51, now + 0.08); // E6

    gain.gain.setValueAtTime(0.15, now);
    gain.gain.exponentialRampToValueAtTime(0.001, now + 0.35);

    osc.connect(gain);
    gain.connect(this.master ?? ctx.destination);

    osc.start(now);
    osc.stop(now + 0.35);
  }

  playUnlock(): void {
    const ctx = this.getContext();
    if (!ctx) return;
    const now = ctx.currentTime;

    const notes = [523.25, 659.25, 783.99, 1046.5]; // C5, E5, G5, C6
    notes.forEach((freq, idx) => {
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();

      osc.type = 'triangle';
      osc.frequency.setValueAtTime(freq, now + idx * 0.06);

      gain.gain.setValueAtTime(0.12, now + idx * 0.06);
      gain.gain.exponentialRampToValueAtTime(0.001, now + idx * 0.06 + 0.25);

      osc.connect(gain);
      gain.connect(this.master ?? ctx.destination);

      osc.start(now + idx * 0.06);
      osc.stop(now + idx * 0.06 + 0.25);
    });
  }

  playFanfare(): void {
    const ctx = this.getContext();
    if (!ctx) return;
    const now = ctx.currentTime;

    const melody = [
      { f: 523.25, d: 0.12, t: 0 },
      { f: 659.25, d: 0.12, t: 0.12 },
      { f: 783.99, d: 0.12, t: 0.24 },
      { f: 1046.5, d: 0.4, t: 0.36 },
      { f: 880.0, d: 0.15, t: 0.8 },
      { f: 1046.5, d: 0.6, t: 0.95 },
    ];

    melody.forEach(note => {
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();

      osc.type = 'triangle';
      osc.frequency.setValueAtTime(note.f, now + note.t);

      gain.gain.setValueAtTime(0.2, now + note.t);
      gain.gain.exponentialRampToValueAtTime(0.001, now + note.t + note.d);

      osc.connect(gain);
      gain.connect(this.master ?? ctx.destination);

      osc.start(now + note.t);
      osc.stop(now + note.t + note.d);
    });
  }

  playClick(): void {
    if (Date.now() - this.lastClick < 60) return;
    this.lastClick = Date.now();
    const ctx = this.getContext();
    if (!ctx) return;
    const now = ctx.currentTime;

    const osc = ctx.createOscillator();
    const gain = ctx.createGain();

    osc.type = 'sine';
    osc.frequency.setValueAtTime(400, now);
    osc.frequency.exponentialRampToValueAtTime(80, now + 0.04);

    gain.gain.setValueAtTime(0.1, now);
    gain.gain.exponentialRampToValueAtTime(0.001, now + 0.04);

    osc.connect(gain);
    gain.connect(this.master ?? ctx.destination);

    osc.start(now);
    osc.stop(now + 0.04);
  }

  /** A short, muted footfall; running adds a little body without overpowering music. */
  playFootstep(running: boolean): void {
    if (this.preferences.effects() === 0) return;
    const ctx = this.getContext();
    if (!ctx) return;
    const now = ctx.currentTime;
    const oscillator = ctx.createOscillator();
    const gain = ctx.createGain();
    oscillator.type = 'triangle';
    oscillator.frequency.setValueAtTime(running ? 145 : 115, now);
    oscillator.frequency.exponentialRampToValueAtTime(45, now + 0.075);
    gain.gain.setValueAtTime(running ? 0.1 : 0.07, now);
    gain.gain.exponentialRampToValueAtTime(0.001, now + 0.085);
    oscillator.connect(gain);
    gain.connect(this.master ?? ctx.destination);
    oscillator.start(now);
    oscillator.stop(now + 0.09);
  }

  /** A separate confirmation for finishing character customization. */
  playConfirm(): void {
    this.lastClick = Date.now();
    this.playUnlock();
  }

  ngOnDestroy(): void {
    void this.ctx?.close().catch(() => undefined);
  }
}
