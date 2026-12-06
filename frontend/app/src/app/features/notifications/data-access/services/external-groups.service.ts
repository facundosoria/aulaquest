import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, Signal, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';
import { SKIP_CASE_CONVERSION } from '../../../../core/interceptors/case-converter.interceptor';
import {
  DiscordBotCallbackRequest,
  DiscordBotInviteResponse,
  DiscordGuildChannelsResponse,
  ExternalGroupView,
  TelegramBindCodeResponse,
  UpdateExternalGroupRequest,
} from '../external-groups.model';

/**
 * Bodies keep the snake_case of the wire. Every caller shows its own failure (the groups panel,
 * the Discord bot callback) or absorbs it (the course settings summary, where a professor who does
 * not manage the course gets a 403), so the global toast is skipped. A new context per call,
 * because the interceptor writes to it.
 */
function groupsRequestOptions(): { context: HttpContext } {
  return { context: skipErrorToast(new HttpContext().set(SKIP_CASE_CONVERSION, true)) };
}

/**
 * Course external groups (Telegram / Discord), Telegram bind-code, Discord bot invite
 * and campaign lifecycle. Paths live under `/api/notifications/courses/{courseId}/external-groups`.
 * Bodies stay snake_case to match the Jackson wire.
 */
@Injectable({ providedIn: 'root' })
export class ExternalGroupsService {
  private readonly http = inject(HttpGenericService);

  /** Reactive query for the course's saved group URLs. */
  watch(courseId: Signal<string>): HttpResourceRef<ExternalGroupView | undefined> {
    return this.http.resource<ExternalGroupView>(() => {
      const id = courseId();
      if (!id) {
        return undefined;
      }
      return {
        url: `/notifications/courses/${encodeURIComponent(id)}/external-groups`,
        context: groupsRequestOptions().context,
      };
    });
  }

  /** Replaces the course group URLs and Discord channel. */
  save(courseId: string, update: UpdateExternalGroupRequest): Observable<ExternalGroupView> {
    return this.http.put<ExternalGroupView, UpdateExternalGroupRequest>(
      `/notifications/courses/${encodeURIComponent(courseId)}/external-groups`,
      update,
      groupsRequestOptions(),
    );
  }

  /** Asks the backend for a fresh Telegram bind code. */
  createBindCode(courseId: string): Observable<TelegramBindCodeResponse> {
    return this.http.post<TelegramBindCodeResponse, Record<string, never>>(
      `/notifications/courses/${encodeURIComponent(courseId)}/external-groups/telegram/bind-code`,
      {},
      groupsRequestOptions(),
    );
  }

  /** One-time Discord OAuth URL that adds the faculty bot to a server. */
  issueDiscordInvite(courseId: string): Observable<DiscordBotInviteResponse> {
    return this.http.post<DiscordBotInviteResponse, Record<string, never>>(
      `/notifications/courses/${encodeURIComponent(courseId)}/external-groups/discord/invite`,
      {},
      groupsRequestOptions(),
    );
  }

  /** Stores the guild Discord returned after the professor invited the bot. */
  confirmDiscordInvite(
    courseId: string,
    request: DiscordBotCallbackRequest,
  ): Observable<ExternalGroupView> {
    return this.http.put<ExternalGroupView, DiscordBotCallbackRequest>(
      `/notifications/courses/${encodeURIComponent(courseId)}/external-groups/discord/callback`,
      request,
      groupsRequestOptions(),
    );
  }

  /** Text channels the faculty bot can see in the course guild. */
  listDiscordChannels(courseId: string): Observable<DiscordGuildChannelsResponse> {
    return this.http.get<DiscordGuildChannelsResponse>(
      `/notifications/courses/${encodeURIComponent(courseId)}/external-groups/discord/channels`,
      groupsRequestOptions(),
    );
  }

  /** Pauses the course groups. Nothing is deleted. */
  closeCampaign(courseId: string): Observable<ExternalGroupView> {
    return this.http.post<ExternalGroupView, Record<string, never>>(
      `/notifications/courses/${encodeURIComponent(courseId)}/external-groups/close`,
      {},
      groupsRequestOptions(),
    );
  }

  /** Reactivates a paused campaign with the saved groups. */
  reopenCampaign(courseId: string): Observable<ExternalGroupView> {
    return this.http.post<ExternalGroupView, Record<string, never>>(
      `/notifications/courses/${encodeURIComponent(courseId)}/external-groups/reopen`,
      {},
      groupsRequestOptions(),
    );
  }

  /** Says goodbye in the groups and deletes the course configuration. */
  purge(courseId: string): Observable<ExternalGroupView> {
    return this.http.delete<ExternalGroupView>(
      `/notifications/courses/${encodeURIComponent(courseId)}/external-groups`,
      groupsRequestOptions(),
    );
  }
}
