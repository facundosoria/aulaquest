import { effect, inject, Injectable, OnDestroy } from '@angular/core';
import { LoggerService } from '../logger/logger.service';
import { WorldAudioPreferences } from './world-audio-preferences.service';

export type MusicStage =
  | 'harbor'
  | 'archipelago'
  | 'meadow'
  | 'desert'
  | 'snow'
  | 'japan'
  | 'pirate'
  | 'lava'
  | 'cemetery'
  | 'cyberpunk'
  | 'space'
  | 'zombie';

/** One looping track for the resolved scene, isolated from Web Audio game effects. */
@Injectable({ providedIn: 'root' })
export class StageMusicService implements OnDestroy {
  private readonly preferences = inject(WorldAudioPreferences);
  private readonly logger = inject(LoggerService);
  private player: HTMLAudioElement | null = null;
  private stage: MusicStage | null = null;
  // Invalidate delayed play() promises and autoplay retries after a scene changes or closes.
  private generation = 0;
  private retry: (() => void) | null = null;
  private fadeTimer: ReturnType<typeof setInterval> | null = null;
  private level = 0;
  private playing = false;

  constructor() {
    effect(() => {
      const volume = this.preferences.music() / 100;
      if (this.player) this.player.volume = this.level * volume;
    });
  }

  select(stage: MusicStage): void {
    if (typeof Audio === 'undefined' || stage === this.stage) return;
    this.clearRetry();
    this.cancelFade();
    const generation = ++this.generation;
    this.stage = stage;
    const start = (): void => {
      this.player ??= new Audio();
      this.player.pause();
      this.playing = false;
      this.level = 0;
      this.player.loop = true;
      this.player.volume = 0;
      this.player.preload = 'none';
      this.player.src = `assets/music/stages/${stage}.opus`;
      this.play(generation);
    };
    if (this.playing && this.level > 0) this.fade(0, start);
    else start();
  }

  stop(): void {
    ++this.generation;
    this.clearRetry();
    this.cancelFade();
    this.stage = null;
    if (!this.player) return;
    if (this.playing && this.level > 0) this.fade(0, () => this.release());
    else this.release();
  }

  private release(): void {
    if (!this.player) return;
    this.player.pause();
    this.player.removeAttribute('src');
    this.player.load();
    this.player = null;
    this.playing = false;
    this.level = 0;
  }

  ngOnDestroy(): void {
    ++this.generation;
    this.clearRetry();
    this.cancelFade();
    this.release();
  }

  private play(generation: number): void {
    if (generation !== this.generation || !this.player) return;
    void this.player
      .play()
      .then(() => {
        if (generation !== this.generation) return;
        this.playing = true;
        this.fade(1);
      })
      .catch((error: unknown) => {
        if (generation !== this.generation) return;
        if (!(error instanceof DOMException) || error.name !== 'NotAllowedError') {
          // Codec/network failures stay non-blocking but remain visible to diagnostics.
          this.logger.error('Stage music playback failed', {
            stage: this.stage,
            name:
              error instanceof Error || error instanceof DOMException ? error.name : 'UnknownError',
          });
          // A later explicit selection may retry this scene after a transient failure.
          this.stage = null;
          return;
        }
        this.clearRetry();
        this.retry = (): void => {
          this.clearRetry();
          this.play(generation);
        };
        document.addEventListener('pointerdown', this.retry);
        document.addEventListener('keydown', this.retry);
      });
  }

  /** Fade the envelope, not the preference: volume changes remain live during transitions. */
  private fade(target: number, done?: () => void): void {
    this.cancelFade();
    const initial = this.level;
    const started = Date.now();
    this.fadeTimer = setInterval(() => {
      const progress = Math.min(1, (Date.now() - started) / 600);
      this.level = initial + (target - initial) * progress;
      if (this.player) this.player.volume = (this.level * this.preferences.music()) / 100;
      if (progress === 1) {
        this.cancelFade();
        done?.();
      }
    }, 20);
  }

  private cancelFade(): void {
    if (this.fadeTimer !== null) clearInterval(this.fadeTimer);
    this.fadeTimer = null;
  }

  private clearRetry(): void {
    if (!this.retry) return;
    document.removeEventListener('pointerdown', this.retry);
    document.removeEventListener('keydown', this.retry);
    this.retry = null;
  }
}
