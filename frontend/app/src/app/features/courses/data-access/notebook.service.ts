import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { AgentChat, AgentChatTurn } from './agent-chat.models';
import {
  NotebookConversation,
  NotebookInfo,
  NotebookKeyModels,
  NotebookKeySource,
  NotebookLabel,
  NotebookNote,
  NotebookNoteRequest,
  NotebookPdfRequest,
  NotebookProfile,
  NotebookProfileInput,
  NotebookSource,
  NotebookSourceText,
  NotebookSources,
  SummaryPlan,
  SummaryPlanInput,
} from './notebook.models';

/** The page tells every failure itself, so no call raises the global toast. */
const QUIET = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/** A random hex id of `bytes` bytes. */
function randomHex(bytes: number): string {
  const values = crypto.getRandomValues(new Uint8Array(bytes));
  return Array.from(values, value => value.toString(16).padStart(2, '0')).join('');
}

/**
 * Correlation headers the notebook contract asks for on every call: a fresh W3C `traceparent`
 * (version 00, sampled) and an `X-Request-Id`, merged with the call's own headers.
 */
export function notebookTraceHeaders(extra: Record<string, string> = {}): Record<string, string> {
  return {
    traceparent: `00-${randomHex(16)}-${randomHex(8)}-01`,
    'X-Request-Id': crypto.randomUUID(),
    ...extra,
  };
}

const notebookPath = (cohortId: string): string =>
  `/llm/courses/${encodeURIComponent(cohortId)}/agent/notebook`;

const sourcePath = (cohortId: string, sourceId: string): string =>
  `${notebookPath(cohortId)}/sources/${encodeURIComponent(sourceId)}`;

/** What a student can change about an own source. */
export interface NotebookSourceChanges {
  readonly name?: string;
  /** Ids of the labels the source ends up with. */
  readonly labelIds?: readonly string[];
}

/** What a question can narrow down; without `documentIds` it asks the whole course material. */
export interface NotebookQuestionOptions {
  readonly documentIds?: readonly string[];
  readonly ownSourceIds?: readonly string[];
  /** Conversation to ask in; without it, the default one (F5). */
  readonly conversationId?: string;
}

/** The body of a question; the case interceptor sends the ids in snake case. */
interface NotebookQuestion extends NotebookQuestionOptions {
  readonly text: string;
}

/** The body of `PUT .../key`. */
interface NotebookKeyChoiceInput {
  readonly source: NotebookKeySource;
}

/** The body of `PUT .../key/model`. */
interface NotebookKeyModelInput {
  readonly deploymentId: string | null;
}

/** What a student can change about a label. */
export interface NotebookLabelChanges {
  readonly name?: string;
  readonly color?: string | null;
}

/** The notebook of a student in a course (llm-service): sources, own uploads and labels. */
@Injectable({ providedIn: 'root' })
export class NotebookService {
  private readonly http = inject(HttpGenericService);

  /** Limits, questions left and availability; idle while there is no cohort. */
  info(cohortId: () => string | undefined): HttpResourceRef<NotebookInfo | undefined> {
    return this.http.resource<NotebookInfo>(() => {
      const id = cohortId();
      return id
        ? { url: notebookPath(id), context: QUIET(), headers: notebookTraceHeaders() }
        : undefined;
    });
  }

  /** Models the student can pick for their own key; idle while there is no cohort. */
  keyModels(cohortId: () => string | undefined): HttpResourceRef<NotebookKeyModels | undefined> {
    return this.http.resource<NotebookKeyModels>(() => {
      const id = cohortId();
      return id
        ? {
            url: `${notebookPath(id)}/key/model`,
            context: QUIET(),
            headers: notebookTraceHeaders(),
          }
        : undefined;
    });
  }

  /** Course and own sources with their labels; idle while there is no cohort. */
  sources(cohortId: () => string | undefined): HttpResourceRef<NotebookSources | undefined> {
    return this.http.resource<NotebookSources>(() => {
      const id = cohortId();
      return id
        ? { url: `${notebookPath(id)}/sources`, context: QUIET(), headers: notebookTraceHeaders() }
        : undefined;
    });
  }

  /** The messages of a conversation, oldest first; idle while there is no cohort. */
  history(
    cohortId: () => string | undefined,
    conversationId: () => string | undefined = () => undefined,
  ): HttpResourceRef<AgentChat | undefined> {
    return this.http.resource<AgentChat>(() => {
      const id = cohortId();
      if (!id) return undefined;
      const conversation = conversationId();
      return {
        url: `${notebookPath(id)}/messages`,
        params: conversation ? { conversation_id: conversation } : undefined,
        context: QUIET(),
      };
    });
  }

  /** Asks the agent as the notebook. The same key on a retry replays the stored turn. */
  ask(
    cohortId: string,
    text: string,
    idempotencyKey: string,
    options: NotebookQuestionOptions = {},
  ): Observable<AgentChatTurn> {
    return this.http.post<AgentChatTurn, NotebookQuestion>(
      `${notebookPath(cohortId)}/messages`,
      { text, ...options },
      { context: QUIET(), headers: notebookTraceHeaders({ 'Idempotency-Key': idempotencyKey }) },
    );
  }

  /** The state of one own source. */
  source(cohortId: string, sourceId: string): Observable<NotebookSource> {
    return this.http.get<NotebookSource>(sourcePath(cohortId, sourceId), {
      context: QUIET(),
      headers: notebookTraceHeaders(),
    });
  }

  /** Adds a file as an own source. The same key on a retry returns the same source. */
  addFile(cohortId: string, file: File, idempotencyKey: string): Observable<NotebookSource> {
    const body = new FormData();
    body.append('file', file, file.name);
    return this.http.post<NotebookSource, FormData>(
      `${notebookPath(cohortId)}/sources/files`,
      body,
      {
        context: QUIET(),
        headers: notebookTraceHeaders({ 'Idempotency-Key': idempotencyKey }),
      },
    );
  }

  /** Adds a web page or a YouTube video as an own source. */
  addLink(cohortId: string, url: string, idempotencyKey: string): Observable<NotebookSource> {
    return this.http.post<NotebookSource, { url: string }>(
      `${notebookPath(cohortId)}/sources/links`,
      { url: url.trim() },
      { context: QUIET(), headers: notebookTraceHeaders({ 'Idempotency-Key': idempotencyKey }) },
    );
  }

  /** Writes a note as an own source; it comes back queued to be read, like an upload. */
  createNote(cohortId: string, note: NotebookNoteRequest): Observable<NotebookSource> {
    return this.http.post<NotebookSource, NotebookNoteRequest>(
      `${notebookPath(cohortId)}/sources/notes`,
      note,
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Opens an own note with its text, to edit it. */
  note(cohortId: string, sourceId: string): Observable<NotebookNote> {
    return this.http.get<NotebookNote>(
      `${notebookPath(cohortId)}/sources/notes/${encodeURIComponent(sourceId)}`,
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Reads the text taken from an own source, page by page, to show it read-only. */
  sourceText(cohortId: string, sourceId: string): Observable<NotebookSourceText> {
    return this.http.get<NotebookSourceText>(
      `${notebookPath(cohortId)}/sources/${encodeURIComponent(sourceId)}/text`,
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /**
   * The original of an own file, as it was added (`GET .../sources/{id}/file`): a PDF to show, or
   * another format to download. 404 when the backend did not keep it.
   */
  sourceFile(cohortId: string, sourceId: string): Observable<Blob> {
    return this.http.getBlob(
      `${notebookPath(cohortId)}/sources/${encodeURIComponent(sourceId)}/file`,
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Replaces an own note; a new text or format sends it to be read again. */
  updateNote(
    cohortId: string,
    sourceId: string,
    note: NotebookNoteRequest,
  ): Observable<NotebookSource> {
    return this.http.put<NotebookSource, NotebookNoteRequest>(
      `${notebookPath(cohortId)}/sources/notes/${encodeURIComponent(sourceId)}`,
      note,
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Renames an own source and/or sets its labels. */
  change(
    cohortId: string,
    sourceId: string,
    changes: NotebookSourceChanges,
  ): Observable<NotebookSource> {
    return this.http.patch<NotebookSource, NotebookSourceChanges>(
      sourcePath(cohortId, sourceId),
      changes,
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Tries again an own source that failed for a reason that can pass. */
  retry(cohortId: string, sourceId: string): Observable<NotebookSource> {
    return this.http.post<NotebookSource, Record<string, never>>(
      `${sourcePath(cohortId, sourceId)}/retry`,
      {},
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Deletes an own source with everything read from it. */
  remove(cohortId: string, sourceId: string): Observable<void> {
    return this.http.delete<void>(sourcePath(cohortId, sourceId), {
      context: QUIET(),
      headers: notebookTraceHeaders(),
    });
  }

  /** Creates a label. */
  createLabel(cohortId: string, name: string, color: string | null): Observable<NotebookLabel> {
    return this.http.post<NotebookLabel, { name: string; color: string | null }>(
      `${notebookPath(cohortId)}/labels`,
      { name: name.trim(), color },
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Renames a label or changes its colour. */
  changeLabel(
    cohortId: string,
    labelId: string,
    changes: NotebookLabelChanges,
  ): Observable<NotebookLabel> {
    return this.http.patch<NotebookLabel, NotebookLabelChanges>(
      `${notebookPath(cohortId)}/labels/${encodeURIComponent(labelId)}`,
      changes,
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Deletes a label; the sources that had it keep existing without it. */
  removeLabel(cohortId: string, labelId: string): Observable<void> {
    return this.http.delete<void>(
      `${notebookPath(cohortId)}/labels/${encodeURIComponent(labelId)}`,
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Every conversation of the student, most recent first; idle while there is no cohort. */
  conversations(
    cohortId: () => string | undefined,
  ): HttpResourceRef<readonly NotebookConversation[] | undefined> {
    return this.http.resource<readonly NotebookConversation[]>(() => {
      const id = cohortId();
      return id
        ? {
            url: `${notebookPath(id)}/conversations`,
            context: QUIET(),
            headers: notebookTraceHeaders(),
          }
        : undefined;
    });
  }

  /** Starts a conversation. */
  createConversation(cohortId: string, title: string): Observable<NotebookConversation> {
    return this.http.post<NotebookConversation, { title: string }>(
      `${notebookPath(cohortId)}/conversations`,
      { title: title.trim() },
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Renames a conversation. */
  renameConversation(
    cohortId: string,
    conversationId: string,
    title: string,
  ): Observable<NotebookConversation> {
    return this.http.patch<NotebookConversation, { title: string }>(
      `${notebookPath(cohortId)}/conversations/${encodeURIComponent(conversationId)}`,
      { title: title.trim() },
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Deletes a conversation with its messages. */
  /** Pins a conversation so it shows first in the history; pinning it again changes nothing. */
  pinConversation(cohortId: string, conversationId: string): Observable<NotebookConversation> {
    return this.http.put<NotebookConversation, Record<string, never>>(
      `${notebookPath(cohortId)}/conversations/${encodeURIComponent(conversationId)}/pin`,
      {},
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Takes a conversation out of the pinned ones. */
  unpinConversation(cohortId: string, conversationId: string): Observable<NotebookConversation> {
    return this.http.delete<NotebookConversation>(
      `${notebookPath(cohortId)}/conversations/${encodeURIComponent(conversationId)}/pin`,
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  removeConversation(cohortId: string, conversationId: string): Observable<void> {
    return this.http.delete<void>(
      `${notebookPath(cohortId)}/conversations/${encodeURIComponent(conversationId)}`,
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /**
   * Cancels a question still being answered, by the Idempotency-Key it was sent with. 204 also
   * when it was already cancelled; 409 `LLM_NOTEBOOK_TURN_ALREADY_COMPLETED` when it finished.
   */
  cancelQuestion(cohortId: string, idempotencyKey: string): Observable<void> {
    return this.http.post<void, Record<string, never>>(
      `${notebookPath(cohortId)}/questions/${encodeURIComponent(idempotencyKey)}/cancel`,
      {},
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Deletes the messages of a conversation; without one, the default (shared with the bubble). */
  clearChat(cohortId: string, conversationId?: string): Observable<void> {
    return this.http.delete<void>(`${notebookPath(cohortId)}/messages`, {
      params: conversationId ? { conversation_id: conversationId } : undefined,
      context: QUIET(),
      headers: notebookTraceHeaders(),
    });
  }

  /** Saves a summary of the agent (`kind: summary`) as an own markdown note. */
  saveSummaryAsNote(cohortId: string, messageId: string): Observable<NotebookSource> {
    return this.http.post<NotebookSource, Record<string, never>>(
      `${notebookPath(cohortId)}/messages/${encodeURIComponent(messageId)}/save-as-note`,
      {},
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Gets the structured plan of a summary message (SDD 22). */
  getSummaryPlan(cohortId: string, messageId: string): Observable<SummaryPlan> {
    return this.http.get<SummaryPlan>(
      `${notebookPath(cohortId)}/messages/${encodeURIComponent(messageId)}/summary-plan`,
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Retouches the summary plan manually without AI cost (SDD 22, D3). */
  updateSummaryPlan(
    cohortId: string,
    messageId: string,
    input: SummaryPlanInput,
  ): Observable<SummaryPlan> {
    return this.http.put<SummaryPlan, SummaryPlanInput>(
      `${notebookPath(cohortId)}/messages/${encodeURIComponent(messageId)}/summary-plan`,
      input,
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Requests generating a PDF summary asynchronously in worker (SDD 22, 202 Accepted). */
  requestPdf(
    cohortId: string,
    messageId: string,
    request: NotebookPdfRequest,
    idempotencyKey: string = crypto.randomUUID(),
  ): Observable<NotebookSource> {
    return this.http.post<NotebookSource, NotebookPdfRequest>(
      `${notebookPath(cohortId)}/messages/${encodeURIComponent(messageId)}/summary-pdf`,
      request,
      {
        context: QUIET(),
        headers: notebookTraceHeaders({ 'Idempotency-Key': idempotencyKey }),
      },
    );
  }

  /** Downloads the generated PDF source as a binary Blob (SDD 22). */
  downloadPdf(cohortId: string, sourceId: string): Observable<Blob> {
    return this.http.getBlob(`${sourcePath(cohortId, sourceId)}/file`, {
      context: QUIET(),
      headers: notebookTraceHeaders(),
    });
  }

  /** The tutor profile in force: of the conversation, else the default, else the system's. */
  profile(
    cohortId: () => string | undefined,
    conversationId: () => string | undefined = () => undefined,
  ): HttpResourceRef<NotebookProfile | undefined> {
    return this.http.resource<NotebookProfile>(() => {
      const id = cohortId();
      return id
        ? {
            url: profilePath(id, conversationId()),
            context: QUIET(),
            headers: notebookTraceHeaders(),
          }
        : undefined;
    });
  }

  /** Saves the profile of the conversation, or the default one without a conversation. */
  saveProfile(
    cohortId: string,
    profile: NotebookProfileInput,
    conversationId?: string,
  ): Observable<NotebookProfile> {
    return this.http.put<NotebookProfile, NotebookProfileInput>(
      profilePath(cohortId, conversationId),
      profile,
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /**
   * Chooses the key the notebook answers with (`PUT .../key`). `course` is always accepted;
   * `student` answers 422 when the own key cannot answer in the course. The page reads the
   * notebook again afterwards, so the answer body is not needed.
   */
  setKeyChoice(cohortId: string, source: NotebookKeySource): Observable<void> {
    return this.http.put<void, NotebookKeyChoiceInput>(
      `${notebookPath(cohortId)}/key`,
      { source },
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Picks the model the own key answers with; `null` goes back to the default one. */
  setKeyModel(cohortId: string, deploymentId: string | null): Observable<NotebookKeyModels> {
    return this.http.put<NotebookKeyModels, NotebookKeyModelInput>(
      `${notebookPath(cohortId)}/key/model`,
      { deploymentId },
      { context: QUIET(), headers: notebookTraceHeaders() },
    );
  }

  /** Makes the conversation inherit the default again, or the default go back to the system's. */
  resetProfile(cohortId: string, conversationId?: string): Observable<void> {
    return this.http.delete<void>(profilePath(cohortId, conversationId), {
      context: QUIET(),
      headers: notebookTraceHeaders(),
    });
  }
}

const profilePath = (cohortId: string, conversationId?: string): string =>
  conversationId
    ? `${notebookPath(cohortId)}/conversations/${encodeURIComponent(conversationId)}/profile`
    : `${notebookPath(cohortId)}/profile`;
