// @vitest-environment jsdom
import '@angular/compiler';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { AppearanceService } from '@2026-p4-fe/ui';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import {
  AUDIO_COOLDOWN_MS,
  DEFAULT_NOTIFICATION_VOLUME,
  NOTIFICATION_VOLUME_STORAGE_KEY,
  NotificationSoundEngineService,
  playFallbackSynthChime,
  readStoredVolume,
  resolveSoundKindFromCategory,
  soundAssetPath,
  volumeToGain,
} from './notification-sound-engine.service';

interface PrivateSoundEngine {
  playFileAudio: (kind: string, mode: string) => boolean;
  outputFor: (ctx: AudioContext) => AudioNode;
  lastPlayedTimestamp: number;
}

interface FakeGain {
  gain: { value: number };
  connect: ReturnType<typeof vi.fn>;
  context: unknown;
}

/** An audio context that only knows how to make gain nodes, enough for the master volume. */
function fakeAudioContext(): { ctx: AudioContext; gains: FakeGain[] } {
  const gains: FakeGain[] = [];
  const ctx = {
    destination: {},
    createGain: (): FakeGain => {
      const node: FakeGain = { gain: { value: 1 }, connect: vi.fn(), context: ctx };
      gains.push(node);
      return node;
    },
  };
  return { ctx: ctx as unknown as AudioContext, gains };
}

describe('NotificationSoundEngineService', () => {
  let service: NotificationSoundEngineService;
  let appearanceSignal: ReturnType<typeof signal<'arcade' | 'sober'>>;

  beforeEach(() => {
    appearanceSignal = signal<'arcade' | 'sober'>('arcade');
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        NotificationSoundEngineService,
        {
          provide: AppearanceService,
          useValue: { appearance: appearanceSignal },
        },
      ],
    });
    service = TestBed.inject(NotificationSoundEngineService);
    service.resetState();
  });

  afterEach(() => {
    service.resetState();
    vi.restoreAllMocks();
  });

  it('initializes with custom sounds feature flag enabled', () => {
    expect(service.customSoundsEnabled()).toBe(true);
  });

  it('maps sounds to appearance mode folders', () => {
    expect(service.soundMode()).toBe('Arcade');
    expect(soundAssetPath('Mensajes', 'Arcade')).toBe('/assets/sounds/Arcade/Mensajes.mp3');
    appearanceSignal.set('sober');
    expect(service.soundMode()).toBe('Sobrio');
    expect(soundAssetPath('Mensajes', 'Sobrio')).toBe('/assets/sounds/Sobrio/Mensajes.mp3');
  });

  describe('preloading the sound files', () => {
    function freshEngine(): () => void {
      const preload = vi
        .spyOn(NotificationSoundEngineService.prototype, 'preloadAllBuffers')
        .mockImplementation(() => undefined);
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({ providers: [NotificationSoundEngineService] });
      TestBed.inject(NotificationSoundEngineService);
      return preload;
    }

    it('downloads nothing while the page loads', () => {
      const preload = freshEngine();
      expect(preload).not.toHaveBeenCalled();
    });

    it('preloads once, on the first pointer or key press', () => {
      const preload = freshEngine();
      window.dispatchEvent(new Event('pointerdown'));
      window.dispatchEvent(new Event('keydown'));
      expect(preload).toHaveBeenCalledTimes(1);
    });
  });

  it('plays sound and suppresses immediate burst within cooldown window', () => {
    const priv = service as unknown as PrivateSoundEngine;
    const playSpy = vi.spyOn(priv, 'playFileAudio').mockReturnValue(true);

    const firstResult = service.playSound('Mensajes', 'msg-1');
    expect(firstResult).toBe(true);
    expect(playSpy).toHaveBeenCalledWith('Mensajes', 'Arcade');

    const burstResult = service.playSound('Mensajes', 'msg-2');
    expect(burstResult).toBe(false);
    expect(playSpy).toHaveBeenCalledTimes(1);
  });

  it('suppresses duplicate event IDs even after cooldown', () => {
    const priv = service as unknown as PrivateSoundEngine;
    const playSpy = vi.spyOn(priv, 'playFileAudio').mockReturnValue(true);

    expect(service.playSound('Desafios', 'challenge-event-1')).toBe(true);
    priv.lastPlayedTimestamp = Date.now() - (AUDIO_COOLDOWN_MS + 100);
    expect(service.playSound('Desafios', 'challenge-event-1')).toBe(false);
    expect(playSpy).toHaveBeenCalledTimes(1);
  });

  it('delegates to fallback synthesizer chime when feature flag is disabled', () => {
    service.setCustomSoundsEnabled(false);
    const priv = service as unknown as PrivateSoundEngine;
    const fileSpy = vi.spyOn(priv, 'playFileAudio');

    expect(service.playSound('Calificaciones', 'course-evt-1')).toBe(true);
    expect(fileSpy).not.toHaveBeenCalled();
  });

  it('supports fallback synth chime without throwing exceptions', () => {
    expect(() => playFallbackSynthChime()).not.toThrow();
  });

  it('suppresses non-chat audio when the global sound preference is disabled', () => {
    service.setUserSoundEnabled(false);
    const priv = service as unknown as PrivateSoundEngine;
    const playSpy = vi.spyOn(priv, 'playFileAudio');

    expect(service.playSound('Desafios', 'challenge-user-1')).toBe(false);
    expect(playSpy).not.toHaveBeenCalled();
  });

  it('silences the chat chime when the global sound preference is disabled', () => {
    service.setUserSoundEnabled(false);
    const priv = service as unknown as PrivateSoundEngine;
    const playSpy = vi.spyOn(priv, 'playFileAudio').mockReturnValue(true);

    expect(service.playSound('Mensajes', 'msg-user-1')).toBe(false);
    expect(playSpy).not.toHaveBeenCalled();
  });

  it('uses sober folder when appearance is sober', () => {
    appearanceSignal.set('sober');
    const priv = service as unknown as PrivateSoundEngine;
    const playSpy = vi.spyOn(priv, 'playFileAudio').mockReturnValue(true);

    expect(service.playSound('Sistema', 'sober-evt-1')).toBe(true);
    expect(playSpy).toHaveBeenCalledWith('Sistema', 'Sobrio');
  });

  describe('master volume', () => {
    function freshEngine(): NotificationSoundEngineService {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({ providers: [NotificationSoundEngineService] });
      return TestBed.inject(NotificationSoundEngineService);
    }

    beforeEach(() => {
      localStorage.clear();
    });

    afterEach(() => {
      localStorage.clear();
    });

    it('maps the slider to a squared gain and keeps it within 0 to 100', () => {
      expect(volumeToGain(100)).toBe(1);
      expect(volumeToGain(50)).toBe(0.25);
      expect(volumeToGain(0)).toBe(0);
      expect(volumeToGain(150)).toBe(1);
      expect(volumeToGain(-20)).toBe(0);
      expect(volumeToGain(Number.NaN)).toBe(1);
    });

    it('starts at full volume on a device that never moved the slider', () => {
      expect(readStoredVolume()).toBe(DEFAULT_NOTIFICATION_VOLUME);
      expect(freshEngine().volume()).toBe(100);
    });

    it('reads the volume saved on this device and ignores an unreadable one', () => {
      localStorage.setItem(NOTIFICATION_VOLUME_STORAGE_KEY, '40');
      expect(freshEngine().volume()).toBe(40);

      localStorage.setItem(NOTIFICATION_VOLUME_STORAGE_KEY, 'loud');
      expect(freshEngine().volume()).toBe(100);
    });

    it('rounds, clamps and saves the volume on this device', () => {
      const engine = freshEngine();

      engine.setVolume(37.6);
      expect(engine.volume()).toBe(38);
      expect(localStorage.getItem(NOTIFICATION_VOLUME_STORAGE_KEY)).toBe('38');

      engine.setVolume(140);
      expect(engine.volume()).toBe(100);
    });

    it('keeps the volume for the session when storage is blocked', () => {
      vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
        throw new Error('blocked');
      });
      const engine = freshEngine();

      expect(() => engine.setVolume(20)).not.toThrow();
      expect(engine.volume()).toBe(20);
    });

    it('plays nothing at volume 0, chat included', () => {
      const engine = freshEngine();
      engine.setVolume(0);
      const playSpy = vi.spyOn(engine as unknown as PrivateSoundEngine, 'playFileAudio');

      expect(engine.playSound('Desafios', 'quiet-1')).toBe(false);
      expect(engine.playSound('Mensajes', 'quiet-2')).toBe(false);
      expect(playSpy).not.toHaveBeenCalled();
    });

    it('routes every sound through one master gain that follows the slider', () => {
      const engine = freshEngine();
      engine.setVolume(50);
      const { ctx, gains } = fakeAudioContext();
      const priv = engine as unknown as PrivateSoundEngine;

      const output = priv.outputFor(ctx);
      expect(output).toBe(gains[0]);
      expect(gains[0].gain.value).toBe(0.25);
      expect(gains[0].connect).toHaveBeenCalledWith(ctx.destination);

      engine.setVolume(100);
      expect(gains[0].gain.value).toBe(1);
      expect(priv.outputFor(ctx)).toBe(gains[0]);
      expect(gains).toHaveLength(1);
    });

    it('previews the volume with a sample, and stays silent while the sounds are muted', () => {
      const engine = freshEngine();
      const playSpy = vi
        .spyOn(engine as unknown as PrivateSoundEngine, 'playFileAudio')
        .mockReturnValue(true);

      expect(engine.previewVolume()).toBe(true);
      expect(playSpy).toHaveBeenCalledWith('Sistema', 'Arcade');

      engine.setUserSoundEnabled(false);
      expect(engine.previewVolume()).toBe(false);

      engine.setUserSoundEnabled(true);
      engine.setVolume(0);
      expect(engine.previewVolume()).toBe(false);
    });

    it('skips the synthesized chime entirely at volume 0', () => {
      const audioContext = vi.fn();
      vi.stubGlobal('AudioContext', audioContext);
      try {
        playFallbackSynthChime(0);
        expect(audioContext).not.toHaveBeenCalled();
      } finally {
        vi.unstubAllGlobals();
      }
    });

    it('does not swallow the sound that arrives right after the preview', () => {
      const engine = freshEngine();
      const priv = engine as unknown as PrivateSoundEngine;
      const playSpy = vi.spyOn(priv, 'playFileAudio').mockReturnValue(true);

      expect(engine.previewVolume()).toBe(true);
      expect(engine.playSound('Desafios', 'event-1')).toBe(true);
      expect(playSpy).toHaveBeenCalledWith('Desafios', 'Arcade');
    });
  });

  describe('local sounds', () => {
    class FakeAudio {
      volume = 1;
      readonly play = vi.fn(() => Promise.resolve());

      constructor(readonly src: string) {}
    }

    let created: FakeAudio[];

    beforeEach(() => {
      created = [];
      vi.stubGlobal(
        'Audio',
        class extends FakeAudio {
          constructor(src: string) {
            super(src);
            created.push(this);
          }
        },
      );
    });

    afterEach(() => {
      vi.unstubAllGlobals();
    });

    it('plays a local sound at the volume of the app', () => {
      const engine = TestBed.inject(NotificationSoundEngineService);
      engine.setVolume(100);

      expect(engine.playLocalSound('/assets/sounds/PanelChat/APLAUSOS.mp3')).toBe(true);
      expect(created).toHaveLength(1);
      expect(created[0].volume).toBe(1);
      expect(created[0].play).toHaveBeenCalled();
    });

    it('lowers a local sound with the volume of the app', () => {
      const engine = TestBed.inject(NotificationSoundEngineService);
      engine.setVolume(50);

      expect(engine.playLocalSound('/assets/sounds/PanelChat/APLAUSOS.mp3')).toBe(true);
      expect(created[0].volume).toBe(0.25);
    });

    it('plays no local sound at volume 0', () => {
      const engine = TestBed.inject(NotificationSoundEngineService);
      engine.setVolume(0);

      expect(engine.playLocalSound('/assets/sounds/PanelChat/APLAUSOS.mp3')).toBe(false);
      expect(created).toHaveLength(0);
    });

    it('plays no local sound while the sounds are muted', () => {
      const engine = TestBed.inject(NotificationSoundEngineService);
      engine.setUserSoundEnabled(false);

      expect(engine.playLocalSound('/assets/sounds/PanelChat/APLAUSOS.mp3')).toBe(false);
      expect(created).toHaveLength(0);
    });
  });

  describe('resolveSoundKindFromCategory', () => {
    it('resolves new category mappings', () => {
      expect(resolveSoundKindFromCategory('CHALLENGES')).toBe('Desafios');
      expect(resolveSoundKindFromCategory('COURSES')).toBe('Calificaciones');
      expect(resolveSoundKindFromCategory('GRADES')).toBe('Calificaciones');
      expect(resolveSoundKindFromCategory('MARKET')).toBe('Tienda');
      expect(resolveSoundKindFromCategory('COMMUNITY')).toBe('Comunidad');
      expect(resolveSoundKindFromCategory('ALERTS')).toBe('Alertas');
      expect(resolveSoundKindFromCategory('BIENESTAR')).toBe('Bienestar');
      expect(resolveSoundKindFromCategory('CHAT')).toBe('Mensajes');
      expect(resolveSoundKindFromCategory('SYSTEM')).toBe('Sistema');
    });

    it('falls back to heuristics and returns null for unknown', () => {
      expect(resolveSoundKindFromCategory(null, 'DESAFIO_COMPLETADO')).toBe('Desafios');
      expect(resolveSoundKindFromCategory('UNKNOWN_CAT')).toBeNull();
      expect(resolveSoundKindFromCategory(null, 'UNKNOWN_TYPE')).toBeNull();
    });
  });
});
