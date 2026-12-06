import { DOCUMENT } from '@angular/common';
import { Injectable, inject, signal } from '@angular/core';

import { AppearanceService } from '@2026-p4-fe/ui';

/** Short effects of the launch wizard. */
export type LaunchSound = 'tab' | 'ready' | 'start' | 'shot' | 'kill' | 'file-lost' | 'game-over';

const SOUND_FILES: Readonly<Record<LaunchSound, string>> = {
  tab: 'assets/sounds/launch/tab_click.mp3',
  ready: 'assets/sounds/launch/ready_button.mp3',
  start: 'assets/sounds/launch/ready_button.mp3',
  shot: 'assets/sounds/bug-guard/shot.mp3',
  kill: 'assets/sounds/bug-guard/kill.mp3',
  'file-lost': 'assets/sounds/bug-guard/file-lost.mp3',
  'game-over': 'assets/sounds/bug-guard/game-over.mp3',
};

const VOLUME = 0.5;
/** Shortest gap between two plays of the same effect, so a burst of clicks is not a burst of sound. */
const MIN_GAP_MS: Readonly<Record<LaunchSound, number>> = {
  tab: 60,
  ready: 150,
  start: 150,
  shot: 90,
  kill: 60,
  'file-lost': 80,
  'game-over': 250,
};
/** Below this share of the peak a sample counts as the silence the MP3 encoder adds in front. */
const LEAD_THRESHOLD = 0.03;
const PREFERENCE_KEY = 'tpi.launch.sound';

/**
 * Launch wizard effects follow student actions. Game sounds play only while the student is actively
 * playing (the game starts from their click); they never run in the Sober appearance. The audio
 * context is created on the first student action because browsers refuse it earlier. The student's choice is a per-browser
 * convenience, so a blocked storage only means it is not remembered.
 */
@Injectable({ providedIn: 'root' })
export class LaunchSoundsService {
  private readonly document = inject(DOCUMENT);
  private readonly appearance = inject(AppearanceService, { optional: true });
  private readonly buffers = new Map<LaunchSound, Promise<AudioBuffer | null>>();
  private context: AudioContext | null = null;
  private readonly lastPlayed = new Map<LaunchSound, number>();

  private readonly enabledState = signal(this.readPreference());
  /** Whether the effects are on. */
  readonly enabled = this.enabledState.asReadonly();

  /**
   * Turns the effects on or off and remembers the choice in this browser.
   * @param enabled the new state
   */
  setEnabled(enabled: boolean): void {
    this.enabledState.set(enabled);
    try {
      this.document.defaultView?.localStorage.setItem(PREFERENCE_KEY, enabled ? 'on' : 'off');
    } catch {
      // Storage can be blocked: the choice then lasts until the page is closed.
    }
  }

  /**
   * Plays one effect, unless the student turned them off, the appearance is Sober or the browser
   * has no Web Audio. Never throws: a sound is never worth a broken screen.
   * @param sound effect to play
   */
  play(sound: LaunchSound): void {
    if (!this.enabledState() || this.appearance?.appearance() === 'sober') {
      return;
    }
    const now = Date.now();
    if (now - (this.lastPlayed.get(sound) ?? -Infinity) < MIN_GAP_MS[sound]) {
      return;
    }
    const context = this.audioContext();
    if (context === null) {
      return;
    }
    this.lastPlayed.set(sound, now);
    void context.resume?.();
    void this.buffer(context, sound).then(buffer => {
      if (buffer === null) {
        return;
      }
      const source = context.createBufferSource();
      const gain = context.createGain();
      gain.gain.value = VOLUME;
      source.buffer = buffer;
      source.connect(gain).connect(context.destination);
      source.start(0, leadOf(buffer));
    });
  }

  private audioContext(): AudioContext | null {
    if (this.context === null) {
      const view = this.document.defaultView as
        (typeof globalThis & { webkitAudioContext?: typeof AudioContext }) | null;
      const Context = view?.AudioContext ?? view?.webkitAudioContext;
      if (Context === undefined) {
        return null;
      }
      try {
        this.context = new Context();
      } catch {
        return null;
      }
    }
    return this.context;
  }

  private buffer(context: AudioContext, sound: LaunchSound): Promise<AudioBuffer | null> {
    let cached = this.buffers.get(sound);
    if (cached === undefined) {
      cached = fetch(SOUND_FILES[sound])
        .then(response => response.arrayBuffer())
        .then(data => context.decodeAudioData(data))
        .catch(() => null);
      this.buffers.set(sound, cached);
    }
    return cached;
  }

  private readPreference(): boolean {
    try {
      return this.document.defaultView?.localStorage.getItem(PREFERENCE_KEY) !== 'off';
    } catch {
      return true;
    }
  }
}

/**
 * Seconds of silence at the start of an effect, skipped so the click sounds with the press.
 * @param buffer decoded effect
 * @returns where the sound starts, a few milliseconds early
 */
function leadOf(buffer: AudioBuffer): number {
  const samples = buffer.getChannelData(0);
  let peak = 0;
  for (const sample of samples) {
    peak = Math.max(peak, Math.abs(sample));
  }
  let first = 0;
  while (first < samples.length && Math.abs(samples[first]) < peak * LEAD_THRESHOLD) {
    first++;
  }
  return Math.max(0, first / buffer.sampleRate - 0.003);
}
