import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import {
  type ChatReportCreatedResponse,
  type CreateChatReportPayload,
} from './chat-reports.models';

const NOTIFICATIONS_CHAT_API = '/notifications/chat';

/**
 * Service orchestrating chat message report operations for students (HU 5/3).
 */
@Injectable({ providedIn: 'root' })
export class ChatReportsService {
  private readonly http = inject(HttpGenericService);

  /**
   * Reports a chat message as inappropriate or violating community guidelines.
   * POST /api/notifications/chat/messages/{messageId}/report
   *
   * @param messageId Identifier of the message being reported.
   * @param payload Reason category and optional contextual comment.
   * @returns Observable with report ID and status.
   */
  createReport(
    messageId: string,
    payload: CreateChatReportPayload,
  ): Observable<ChatReportCreatedResponse> {
    return this.http.post<ChatReportCreatedResponse, CreateChatReportPayload>(
      `${NOTIFICATIONS_CHAT_API}/messages/${messageId}/report`,
      payload,
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }
}
