import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { PersonalPreferencesService } from '../../data-access/services/personal-preferences.service';
import { DiscordUserCallbackPageComponent } from './discord-user-callback-page.component';

describe('DiscordUserCallbackPageComponent', () => {
  let router: { navigate: ReturnType<typeof vi.fn> };
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };
  let preferencesService: { confirmDiscordOAuth: ReturnType<typeof vi.fn> };

  function setup(
    queryParams: Record<string, string>,
  ): ComponentFixture<DiscordUserCallbackPageComponent> {
    router = { navigate: vi.fn().mockResolvedValue(true) };
    toast = { success: vi.fn(), error: vi.fn() };
    preferencesService = { confirmDiscordOAuth: vi.fn().mockReturnValue(of({})) };

    TestBed.configureTestingModule({
      imports: [DiscordUserCallbackPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: Router, useValue: router },
        { provide: ToastService, useValue: toast },
        { provide: PersonalPreferencesService, useValue: preferencesService },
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

    const fixture = TestBed.createComponent(DiscordUserCallbackPageComponent);
    fixture.detectChanges();
    return fixture;
  }

  beforeEach(() => {
    TestBed.resetTestingModule();
  });

  it('confirms OAuth and navigates to channels tab on success', () => {
    setup({ code: 'oauth-code', state: 'state-val' });

    expect(preferencesService.confirmDiscordOAuth).toHaveBeenCalledWith({
      state: 'state-val',
      code: 'oauth-code',
    });
    expect(toast.success).toHaveBeenCalled();
    expect(router.navigate).toHaveBeenCalledWith(['/notifications'], {
      queryParams: { tab: 'channels' },
    });
  });

  it('shows error and returns if discord returned error query param', () => {
    setup({ error: 'access_denied' });

    expect(preferencesService.confirmDiscordOAuth).not.toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalledWith('Cancelaste la autorización de Discord.');
    expect(router.navigate).toHaveBeenCalledWith(['/notifications'], {
      queryParams: { tab: 'channels' },
    });
  });

  it('shows error and returns if code or state are missing', () => {
    setup({ code: 'code-only' });

    expect(preferencesService.confirmDiscordOAuth).not.toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalledWith(
      'La vinculación de Discord venció o no contiene los parámetros esperados.',
    );
    expect(router.navigate).toHaveBeenCalledWith(['/notifications'], {
      queryParams: { tab: 'channels' },
    });
  });

  it('handles backend confirm failure gracefully', () => {
    router = { navigate: vi.fn().mockResolvedValue(true) };
    toast = { success: vi.fn(), error: vi.fn() };
    preferencesService = {
      confirmDiscordOAuth: vi.fn().mockReturnValue(throwError(() => new Error('failed'))),
    };

    TestBed.configureTestingModule({
      imports: [DiscordUserCallbackPageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: Router, useValue: router },
        { provide: ToastService, useValue: toast },
        { provide: PersonalPreferencesService, useValue: preferencesService },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: convertToParamMap({ code: 'c', state: 's' }),
            },
          },
        },
      ],
    });

    const fixture = TestBed.createComponent(DiscordUserCallbackPageComponent);
    fixture.detectChanges();

    expect(toast.error).toHaveBeenCalled();
    expect(router.navigate).toHaveBeenCalledWith(['/notifications'], {
      queryParams: { tab: 'channels' },
    });
  });
});
