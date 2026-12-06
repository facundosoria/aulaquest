import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';
import { SKIP_CASE_CONVERSION } from '../../../../core/interceptors/case-converter.interceptor';
import {
  DiscordUserCallbackRequest,
  DiscordUserOAuthResponse,
  TelegramBindCodeResponse,
  UpdatePersonalPreferencesRequest,
  UserExternalAccountView,
} from '../models/personal-preferences.model';

/**
 * Bodies keep the snake_case of the wire, and every screen that calls this service shows its own
 * failure (the channels tab, the Discord callback), so the global toast is skipped. A new context
 * per call, because the interceptor writes to it.
 */
function accountRequestOptions(): { context: HttpContext } {
  return { context: skipErrorToast(new HttpContext().set(SKIP_CASE_CONVERSION, true)) };
}

/**
 * Personal 1:1 Telegram and Discord accounts and category preferences.
 * Paths live under `/api/notifications/users/me/external-account`.
 * Bodies stay snake_case to match the Jackson wire.
 */
@Injectable({ providedIn: 'root' })
export class PersonalPreferencesService {
  private readonly http = inject(HttpGenericService);

  getPreferences(): Observable<UserExternalAccountView> {
    return this.http.get<UserExternalAccountView>(
      '/notifications/users/me/external-account',
      accountRequestOptions(),
    );
  }

  createPreferencesResource(): HttpResourceRef<UserExternalAccountView | undefined> {
    return this.http.resource<UserExternalAccountView>(() => ({
      url: '/notifications/users/me/external-account',
      context: accountRequestOptions().context,
    }));
  }

  generateTelegramBindCode(): Observable<TelegramBindCodeResponse> {
    return this.http.post<TelegramBindCodeResponse, Record<string, never>>(
      '/notifications/users/me/external-account/telegram/bind-code',
      {},
      accountRequestOptions(),
    );
  }

  issueDiscordOAuth(): Observable<DiscordUserOAuthResponse> {
    return this.http.post<DiscordUserOAuthResponse, Record<string, never>>(
      '/notifications/users/me/external-account/discord/oauth',
      {},
      accountRequestOptions(),
    );
  }

  confirmDiscordOAuth(request: DiscordUserCallbackRequest): Observable<UserExternalAccountView> {
    return this.http.put<UserExternalAccountView, DiscordUserCallbackRequest>(
      '/notifications/users/me/external-account/discord/callback',
      request,
      accountRequestOptions(),
    );
  }

  updatePreferences(req: UpdatePersonalPreferencesRequest): Observable<UserExternalAccountView> {
    return this.http.put<UserExternalAccountView, UpdatePersonalPreferencesRequest>(
      '/notifications/users/me/external-account/preferences',
      req,
      accountRequestOptions(),
    );
  }

  unlinkTelegram(): Observable<void> {
    return this.http.delete<void>(
      '/notifications/users/me/external-account/telegram',
      accountRequestOptions(),
    );
  }

  unlinkDiscord(): Observable<void> {
    return this.http.delete<void>(
      '/notifications/users/me/external-account/discord',
      accountRequestOptions(),
    );
  }
}
