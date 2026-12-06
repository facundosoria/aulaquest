import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { ExternalGroupsService } from '../../data-access/services/external-groups.service';
import { DiscordBotCallbackPageComponent } from './discord-bot-callback-page.component';

describe('DiscordBotCallbackPageComponent', () => {
  let router: { navigate: ReturnType<typeof vi.fn> };
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };
  let groupsApi: { confirmDiscordInvite: ReturnType<typeof vi.fn> };

  function setup(
    queryParams: Record<string, string>,
    sessionCourseId: string | null = null,
    localCourseId: string | null = null,
  ): ComponentFixture<DiscordBotCallbackPageComponent> {
    router = { navigate: vi.fn().mockResolvedValue(true) };
    toast = { success: vi.fn(), error: vi.fn() };
    groupsApi = { confirmDiscordInvite: vi.fn().mockReturnValue(of({})) };

    if (sessionCourseId) {
      sessionStorage.setItem('discord_bot_course_id', sessionCourseId);
    } else {
      sessionStorage.removeItem('discord_bot_course_id');
    }

    if (localCourseId) {
      localStorage.setItem('discord_bot_course_id', localCourseId);
    } else {
      localStorage.removeItem('discord_bot_course_id');
    }

    TestBed.configureTestingModule({
      imports: [DiscordBotCallbackPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: Router, useValue: router },
        { provide: ToastService, useValue: toast },
        { provide: ExternalGroupsService, useValue: groupsApi },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: convertToParamMap(queryParams),
            },
          },
        },
      ],
    });

    const fixture = TestBed.createComponent(DiscordBotCallbackPageComponent);
    fixture.detectChanges();
    return fixture;
  }

  beforeEach(() => {
    TestBed.resetTestingModule();
    sessionStorage.clear();
    localStorage.clear();
  });

  afterEach(() => {
    sessionStorage.clear();
    localStorage.clear();
  });

  it('confirms bot invite and navigates to invitations tab on success (sessionStorage)', () => {
    setup({ code: 'bot-code', state: 'state-val', guild_id: 'guild-123' }, 'course-456');

    expect(groupsApi.confirmDiscordInvite).toHaveBeenCalledWith('course-456', {
      state: 'state-val',
      code: 'bot-code',
      guild_id: 'guild-123',
    });
    expect(toast.success).toHaveBeenCalled();
    expect(router.navigate).toHaveBeenCalledWith(['/notifications'], {
      queryParams: { tab: 'invitations' },
    });
    expect(sessionStorage.getItem('discord_bot_course_id')).toBeNull();
    expect(localStorage.getItem('discord_bot_course_id')).toBeNull();
  });

  it('recovers courseId from localStorage when sessionStorage is empty (cross-tab flow)', () => {
    setup({ code: 'bot-code', state: 'state-val', guild_id: 'guild-123' }, null, 'course-local');

    expect(groupsApi.confirmDiscordInvite).toHaveBeenCalledWith('course-local', {
      state: 'state-val',
      code: 'bot-code',
      guild_id: 'guild-123',
    });
    expect(toast.success).toHaveBeenCalled();
    expect(router.navigate).toHaveBeenCalledWith(['/notifications'], {
      queryParams: { tab: 'invitations' },
    });
    expect(localStorage.getItem('discord_bot_course_id')).toBeNull();
  });

  it('shows error and clears storage if discord returned error query param', () => {
    setup({ error: 'access_denied' }, null, 'course-456');

    expect(groupsApi.confirmDiscordInvite).not.toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalledWith('Cancelaste la instalación del bot en Discord.');
    expect(router.navigate).toHaveBeenCalledWith(['/notifications'], {
      queryParams: { tab: 'invitations' },
    });
    expect(localStorage.getItem('discord_bot_course_id')).toBeNull();
  });

  it('shows error and clears storage if courseId is missing from both storages and query params', () => {
    setup({ code: 'bot-code', state: 'state-val', guild_id: 'guild-123' }, null, null);

    expect(groupsApi.confirmDiscordInvite).not.toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalledWith(
      'La invitación del bot venció o faltan parámetros requeridos.',
    );
    expect(router.navigate).toHaveBeenCalledWith(['/notifications'], {
      queryParams: { tab: 'invitations' },
    });
  });

  it('handles backend confirm failure gracefully and clears storage', () => {
    router = { navigate: vi.fn().mockResolvedValue(true) };
    toast = { success: vi.fn(), error: vi.fn() };
    groupsApi = {
      confirmDiscordInvite: vi.fn().mockReturnValue(throwError(() => new Error('failed'))),
    };
    localStorage.setItem('discord_bot_course_id', 'course-456');

    TestBed.configureTestingModule({
      imports: [DiscordBotCallbackPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: Router, useValue: router },
        { provide: ToastService, useValue: toast },
        { provide: ExternalGroupsService, useValue: groupsApi },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: convertToParamMap({
                code: 'bot-code',
                state: 'state-val',
                guild_id: 'guild-123',
              }),
            },
          },
        },
      ],
    });

    const fixture = TestBed.createComponent(DiscordBotCallbackPageComponent);
    fixture.detectChanges();

    expect(toast.error).toHaveBeenCalled();
    expect(router.navigate).toHaveBeenCalledWith(['/notifications'], {
      queryParams: { tab: 'invitations' },
    });
    expect(localStorage.getItem('discord_bot_course_id')).toBeNull();
  });
});
