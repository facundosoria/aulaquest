import { Injectable, inject } from '@angular/core';
import { Observable, forkJoin, map, of } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../core/http';
import {
  AssistantKeyConnectionTest,
  AssistantKeyCourseView,
  AssistantKeyItem,
  AssistantKeyOverview,
  AssistantKeyProvider,
  ChatGptCodexDeviceAuthorization,
  ChatGptCodexPoll,
} from './assistant-key.models';

/** Base path of the student's own assistant key in llm-service. */
export const ASSISTANT_KEY_BASE = '/llm/me/assistant-key';

/** Path of the ChatGPT device login. */
export const CHATGPT_CODEX_DEVICE_PATH = `${ASSISTANT_KEY_BASE}/chatgpt-codex/device-authorization`;

/** The server answers the per-course view for up to this many course ids at a time. */
export const ASSISTANT_KEY_COURSES_CHUNK = 30;

/** Query of the routes that admit catalog providers by course; no courses, no param (the caller caps it at 30). */
function courseScope(courseIds: readonly string[]): { params?: { course_ids: string } } {
  return courseIds.length > 0 ? { params: { course_ids: courseIds.join(',') } } : {};
}

function chunksOf(courseIds: readonly string[]): string[][] {
  const chunks: string[][] = [];
  for (let at = 0; at < courseIds.length; at += ASSISTANT_KEY_COURSES_CHUNK) {
    chunks.push(courseIds.slice(at, at + ASSISTANT_KEY_COURSES_CHUNK));
  }
  return chunks;
}

/** Joins the per-chunk overviews: the union of providers, each one tied to the chunk that admits it. */
function mergeOverviews(
  views: readonly AssistantKeyOverview[],
  chunks: readonly string[][],
): AssistantKeyOverview {
  const providers = new Map<string, AssistantKeyProvider>();
  const courseScopes: Record<string, readonly string[]> = {};
  views.forEach((view, index) => {
    for (const item of view.admittedProviders) {
      if (providers.has(item.provider)) continue;
      providers.set(item.provider, item);
      courseScopes[item.provider] = chunks[index];
    }
  });
  return { ...views[0], admittedProviders: [...providers.values()], courseScopes };
}

/**
 * llm-service API of the student's own AI key. The key is write-only: it only travels in the body
 * of a PUT or a connection test, and this service never keeps it. The screen tells every failure,
 * so the requests skip the global toast. Case conversion (snake_case on the wire) is done by the
 * interceptor.
 */
@Injectable({ providedIn: 'root' })
export class AssistantKeyService {
  private readonly http = inject(HttpGenericService);

  /**
   * @param courseIds the student's active courses, so the providers their catalogs add are admitted;
   * the server takes 30 at a time, so a longer list is read in chunks and the providers are joined
   * @returns the admitted providers, the consent version and the stored keys (masked)
   */
  load(courseIds: readonly string[] = []): Observable<AssistantKeyOverview> {
    const chunks = chunksOf(courseIds);
    if (chunks.length <= 1) {
      return this.http.get<AssistantKeyOverview>(ASSISTANT_KEY_BASE, {
        ...courseScope(courseIds),
        context: skipErrorToast(),
      });
    }
    return forkJoin(
      chunks.map(chunk =>
        this.http.get<AssistantKeyOverview>(ASSISTANT_KEY_BASE, {
          ...courseScope(chunk),
          context: skipErrorToast(),
        }),
      ),
    ).pipe(map(views => mergeOverviews(views, chunks)));
  }

  /**
   * Stores or rotates the key of a provider. The provider validates it first: when it rejects it
   * (424) nothing is stored.
   *
   * @param provider provider id
   * @param apiKey the key typed by the student
   * @param consentVersion version of the consent shown by the GET
   * @param courseIds the student's active courses, so a provider of their catalogs is accepted
   * @returns the stored key, masked
   */
  save(
    provider: string,
    apiKey: string,
    consentVersion: string,
    courseIds: readonly string[] = [],
  ): Observable<AssistantKeyItem> {
    return this.http.put<AssistantKeyItem>(
      `${ASSISTANT_KEY_BASE}/${encodeURIComponent(provider)}`,
      { apiKey, consentVersion, consentAccepted: true },
      { ...courseScope(courseIds), context: skipErrorToast() },
    );
  }

  /** @param provider provider whose stored key is deleted */
  remove(provider: string): Observable<void> {
    return this.http.delete<void>(`${ASSISTANT_KEY_BASE}/${encodeURIComponent(provider)}`, {
      context: skipErrorToast(),
    });
  }

  /**
   * @param provider provider to test
   * @param apiKey the typed key, or `undefined` to test the stored one
   * @param courseIds the student's active courses, so a provider of their catalogs is accepted
   * @returns latency when the provider accepts the key
   */
  test(
    provider: string,
    apiKey?: string,
    courseIds: readonly string[] = [],
  ): Observable<AssistantKeyConnectionTest> {
    return this.http.post<AssistantKeyConnectionTest>(
      `${ASSISTANT_KEY_BASE}/${encodeURIComponent(provider)}/connection-test`,
      apiKey ? { apiKey } : {},
      { ...courseScope(courseIds), context: skipErrorToast() },
    );
  }

  /**
   * Sets which stored key is the primary and which the backup.
   *
   * @param providers the providers of the stored keys, primary first, without repeats
   * @returns the overview, with the keys in the new order
   */
  reorder(providers: readonly string[]): Observable<AssistantKeyOverview> {
    return this.http.put<AssistantKeyOverview>(
      `${ASSISTANT_KEY_BASE}/order`,
      { providers },
      { context: skipErrorToast() },
    );
  }

  /**
   * Which key each of the student's courses would use. The server takes up to 30 ids, so a longer
   * list is split and the answers are merged.
   *
   * @param courseIds ids of the courses the student is enrolled in
   * @returns the providers some course admits and the view of each course
   */
  courses(courseIds: readonly string[]): Observable<AssistantKeyCourseView> {
    if (courseIds.length === 0) return of({ offeredProviders: [], courses: [] });
    return forkJoin(
      chunksOf(courseIds).map(chunk =>
        this.http.get<AssistantKeyCourseView>(`${ASSISTANT_KEY_BASE}/courses`, {
          params: { course_ids: chunk.join(',') },
          context: skipErrorToast(),
        }),
      ),
    ).pipe(
      map(views => ({
        offeredProviders: [...new Set(views.flatMap(view => view.offeredProviders))],
        courses: views.flatMap(view => view.courses),
      })),
    );
  }

  /**
   * Starts the device login of the student's ChatGPT account.
   *
   * @param consentVersion version of the consent shown by the GET
   */
  startCodexLogin(consentVersion: string): Observable<ChatGptCodexDeviceAuthorization> {
    return this.http.post<ChatGptCodexDeviceAuthorization>(
      CHATGPT_CODEX_DEVICE_PATH,
      { consentVersion, consentAccepted: true },
      { context: skipErrorToast() },
    );
  }

  /** @param loginHandle the handle of the start; it is sent only in this body */
  pollCodexLogin(loginHandle: string): Observable<ChatGptCodexPoll> {
    return this.http.post<ChatGptCodexPoll>(
      `${CHATGPT_CODEX_DEVICE_PATH}/poll`,
      { loginHandle },
      { context: skipErrorToast() },
    );
  }
}
