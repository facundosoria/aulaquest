// @vitest-environment jsdom
import '@angular/compiler';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { WorldAudioPreferences } from './world-audio-preferences.service';

describe('WorldAudioPreferences', () => {
  beforeEach(() => localStorage.clear());

  it('starts music at 30 and sound effects at 50 percent', () => {
    const preferences = new WorldAudioPreferences();
    expect(preferences.music()).toBe(30);
    expect(preferences.effects()).toBe(50);
  });

  it('persists independent volumes including mute across visits', () => {
    const preferences = new WorldAudioPreferences();
    preferences.setMusic(0);
    preferences.setEffects(85);
    const restored = new WorldAudioPreferences();
    expect(restored.music()).toBe(0);
    expect(restored.effects()).toBe(85);
  });

  it('mutes the music and brings it back at the volume it had, also on a later visit', () => {
    const preferences = new WorldAudioPreferences();
    preferences.setMusic(70);

    preferences.toggleMusic();
    expect(preferences.music()).toBe(0);
    expect(preferences.musicMuted()).toBe(true);

    const restored = new WorldAudioPreferences();
    restored.toggleMusic();
    expect(restored.music()).toBe(70);
    expect(restored.musicMuted()).toBe(false);
  });

  it('brings back a volume saved before the audible volume was remembered', () => {
    localStorage.setItem('world_music_volume', '70');
    const preferences = new WorldAudioPreferences();

    preferences.toggleMusic();
    expect(preferences.music()).toBe(0);
    preferences.toggleMusic();

    expect(preferences.music()).toBe(70);
  });

  it('brings the music back at the default volume when it was never audible', () => {
    localStorage.setItem('world_music_volume', '0');
    localStorage.setItem('world_music_audible_volume', '0');
    const preferences = new WorldAudioPreferences();

    preferences.toggleMusic();

    expect(preferences.music()).toBe(30);
  });

  it('clamps out of range values and ignores non-finite input', () => {
    const preferences = new WorldAudioPreferences();
    preferences.setEffects(200);
    expect(preferences.effects()).toBe(100);
    preferences.setMusic(-20);
    expect(preferences.music()).toBe(0);
    preferences.setEffects(Number.NaN);
    expect(preferences.effects()).toBe(100);
  });

  it('works when storage is unavailable', () => {
    const spy = vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('blocked');
    });
    const preferences = new WorldAudioPreferences();
    preferences.setMusic(75);
    expect(preferences.music()).toBe(75);
    spy.mockRestore();
  });
});
