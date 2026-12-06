import { computed, Injectable, signal } from '@angular/core';

const DEFAULT_MUSIC_VOLUME = 30;

@Injectable({ providedIn: 'root' })
export class WorldAudioPreferences {
  private readonly musicValue = signal(this.read('world_music_volume', DEFAULT_MUSIC_VOLUME));
  private readonly effectsValue = signal(this.read('world_effects_volume', 50));
  /** The last audible music volume: turning the sound back on returns to it. */
  private audibleMusic = this.read(
    'world_music_audible_volume',
    // A volume saved before this key existed is the one to come back to.
    this.musicValue() > 0 ? this.musicValue() : DEFAULT_MUSIC_VOLUME,
  );
  readonly music = this.musicValue.asReadonly();
  readonly effects = this.effectsValue.asReadonly();
  readonly musicMuted = computed(() => this.music() === 0);

  setMusic(value: number): void {
    if (!Number.isFinite(value)) return;
    this.musicValue.set(this.clamp(value));
    this.save('world_music_volume', this.music());
    if (this.music() > 0) {
      this.audibleMusic = this.music();
      this.save('world_music_audible_volume', this.audibleMusic);
    }
  }

  /** Mutes the music, or brings it back at the volume it had. */
  toggleMusic(): void {
    if (this.musicMuted()) this.setMusic(this.audibleMusic || DEFAULT_MUSIC_VOLUME);
    else this.setMusic(0);
  }

  setEffects(value: number): void {
    if (!Number.isFinite(value)) return;
    this.effectsValue.set(this.clamp(value));
    this.save('world_effects_volume', this.effects());
  }

  private clamp(value: number): number {
    return Math.round(Math.min(100, Math.max(0, value)));
  }

  private read(key: string, fallback: number): number {
    try {
      const saved = localStorage.getItem(key);
      if (saved === null || saved.trim() === '') return fallback;
      const value = Number(saved);
      return Number.isFinite(value) ? this.clamp(value) : fallback;
    } catch {
      return fallback;
    }
  }

  private save(key: string, value: number): void {
    try {
      localStorage.setItem(key, String(value));
    } catch {
      // The in-memory preference still works when storage is unavailable.
    }
  }
}
