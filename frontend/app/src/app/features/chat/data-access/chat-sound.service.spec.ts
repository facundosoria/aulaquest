// @vitest-environment jsdom
import '@angular/compiler';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}
import { Observable, of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../core/auth/auth.service';
import { NotificationSoundEngineService } from '../../../core/services/notification-sound-engine.service';
import { NotificationPreferencesResponse } from '../../notifications/data-access/models/notification-preferences.model';
import { NotificationPreferencesService } from '../../notifications/data-access/services/notification-preferences.service';
import { ChatMuteService } from './chat-mute.service';
import { CHAT_AUDIO_PLAYER, ChatSoundService, defaultWebAudioChime } from './chat-sound.service';

describe('ChatSoundService (HU-15: Sonido al recibir un mensaje)', () => {
  let service: ChatSoundService;
  let audioPlayerMock: ReturnType<typeof vi.fn>;
  let muteServiceMock: { isMuted: ReturnType<typeof vi.fn> };
  let soundEngineMock: { playSound: ReturnType<typeof vi.fn> };
  const currentUserSignal = signal<{ id: string } | null>({ id: 'user-ana' });

  const preferenceSound = signal(true);
  let lastPayload: unknown = null;

  beforeEach(() => {
    preferenceSound.set(true);
    lastPayload = null;
    audioPlayerMock = vi.fn();
    muteServiceMock = {
      isMuted: vi.fn((_channelId: string): boolean => false),
    };
    soundEngineMock = {
      playSound: vi.fn((_kind: string, _id?: string | null): boolean => true),
    };
    currentUserSignal.set({ id: 'user-ana' });

    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        ChatSoundService,
        { provide: CHAT_AUDIO_PLAYER, useValue: audioPlayerMock },
        { provide: ChatMuteService, useValue: muteServiceMock },
        { provide: AuthService, useValue: { currentUser: currentUserSignal } },
        {
          provide: NotificationSoundEngineService,
          useFactory: (): null => null,
        },
        {
          provide: NotificationPreferencesService,
          useValue: {
            // The global sound stays on: the chat follows its own switch.
            soundEnabled: signal(true).asReadonly(),
            chatSoundEnabled: preferenceSound.asReadonly(),
            setChatSoundEnabled: (enabled: boolean): void => preferenceSound.set(enabled),
            updatePreferences: (payload: {
              chat_sound_enabled?: boolean;
            }): Observable<NotificationPreferencesResponse> => {
              lastPayload = payload;
              return of({
                categories: {},
                sound_enabled: true,
                chat_sound_enabled: preferenceSound(),
              });
            },
          },
        },
      ],
    });

    service = TestBed.inject(ChatSoundService);
  });

  it('CA1: plays sound exactly 1 time when another user sends a message in an unmuted channel', () => {
    const played = service.onIncomingMessage('channel-1', 'user-beto', 'msg-101');

    expect(played).toBe(true);
    expect(audioPlayerMock).toHaveBeenCalledTimes(1);
  });

  it('CA1: deduplicates so identical messageId only triggers sound once', () => {
    const firstCall = service.onIncomingMessage('channel-1', 'user-beto', 'msg-101');
    const secondCall = service.onIncomingMessage('channel-1', 'user-beto', 'msg-101');

    expect(firstCall).toBe(true);
    expect(secondCall).toBe(false);
    expect(audioPlayerMock).toHaveBeenCalledTimes(1);
  });

  it('CA2: plays 0 sounds when message is sent by the current user (own message)', () => {
    const played = service.onIncomingMessage('channel-1', 'user-ana', 'msg-own');

    expect(played).toBe(false);
    expect(audioPlayerMock).not.toHaveBeenCalled();
  });

  it('CA3: plays 0 sounds if the channel is silenced (HU-16)', () => {
    muteServiceMock.isMuted.mockImplementation(
      (channelId: string) => channelId === 'channel-muted',
    );

    const played = service.onIncomingMessage('channel-muted', 'user-beto', 'msg-102');

    expect(played).toBe(false);
    expect(audioPlayerMock).not.toHaveBeenCalled();
    expect(muteServiceMock.isMuted).toHaveBeenCalledWith('channel-muted');
  });

  it('CA4: catches audio device or autoplay restriction exceptions without throwing', () => {
    audioPlayerMock.mockImplementation(() => {
      throw new Error(
        "NotAllowedError: play() failed because the user didn't interact with the document first.",
      );
    });

    expect(() => {
      const result = service.onIncomingMessage('channel-1', 'user-beto', 'msg-103');
      expect(result).toBe(false);
    }).not.toThrow();
  });

  it('disables sound when user sound preference is turned off', () => {
    service.setSoundEnabled(false);
    expect(service.soundEnabled()).toBe(false);

    const played = service.onIncomingMessage('channel-1', 'user-beto', 'msg-104');

    expect(played).toBe(false);
    expect(audioPlayerMock).not.toHaveBeenCalled();
  });

  it('saves the chat sound on its own flag, not on the global one', () => {
    service.setSoundEnabled(false);
    expect(lastPayload).toEqual({ chat_sound_enabled: false });
  });

  it('re-enabling sound allows audio chime to play again', () => {
    service.setSoundEnabled(false);
    service.setSoundEnabled(true);
    expect(service.soundEnabled()).toBe(true);

    const played = service.onIncomingMessage('channel-1', 'user-beto', 'msg-105');

    expect(played).toBe(true);
    expect(audioPlayerMock).toHaveBeenCalledTimes(1);
  });

  it('ignores invalid channel or author identifiers gracefully', () => {
    expect(service.onIncomingMessage('', 'user-beto', 'msg-106')).toBe(false);
    expect(service.onIncomingMessage('channel-1', '', 'msg-107')).toBe(false);
    expect(service.onIncomingMessage(null, 'user-beto', 'msg-108')).toBe(false);
    expect(service.onIncomingMessage('channel-1', null, 'msg-109')).toBe(false);
    expect(audioPlayerMock).not.toHaveBeenCalled();
  });

  it('defaultWebAudioChime handles missing AudioContext safely in headless test environment', () => {
    expect(() => defaultWebAudioChime()).not.toThrow();
  });

  describe('with NotificationSoundEngineService', () => {
    let serviceWithEngine: ChatSoundService;

    beforeEach(() => {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({
        providers: [
          ChatSoundService,
          { provide: CHAT_AUDIO_PLAYER, useValue: audioPlayerMock },
          { provide: ChatMuteService, useValue: muteServiceMock },
          { provide: AuthService, useValue: { currentUser: currentUserSignal } },
          { provide: NotificationSoundEngineService, useValue: soundEngineMock },
          {
            provide: NotificationPreferencesService,
            useValue: {
              soundEnabled: signal(true).asReadonly(),
              chatSoundEnabled: preferenceSound.asReadonly(),
              setChatSoundEnabled: (enabled: boolean): void => preferenceSound.set(enabled),
              updatePreferences: (payload: {
                chat_sound_enabled?: boolean;
              }): Observable<NotificationPreferencesResponse> => {
                lastPayload = payload;
                return of({
                  categories: {},
                  sound_enabled: true,
                  chat_sound_enabled: preferenceSound(),
                });
              },
            },
          },
        ],
      });
      serviceWithEngine = TestBed.inject(ChatSoundService);
    });

    it('routes direct channel incoming message to the Mensajes sound', () => {
      const result = serviceWithEngine.onIncomingMessage(
        'channel-1',
        'user-beto',
        'msg-dir-1',
        false,
      );
      expect(result).toBe(true);
      expect(soundEngineMock.playSound).toHaveBeenCalledWith('Mensajes', 'msg-dir-1');
      expect(audioPlayerMock).not.toHaveBeenCalled();
    });

    it('routes group channel incoming message to the Mensajes sound', () => {
      const result = serviceWithEngine.onIncomingMessage(
        'channel-grp',
        'user-beto',
        'msg-grp-1',
        true,
      );
      expect(result).toBe(true);
      expect(soundEngineMock.playSound).toHaveBeenCalledWith('Mensajes', 'msg-grp-1');
      expect(audioPlayerMock).not.toHaveBeenCalled();
    });
  });
});
