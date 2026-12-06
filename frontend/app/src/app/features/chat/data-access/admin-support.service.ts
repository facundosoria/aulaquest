import { computed, inject, Injectable, signal } from '@angular/core';

import { Observable, throwError } from 'rxjs';

import { AuthService } from '../../../core/auth/auth.service';
import { HttpGenericService, skipErrorToast } from '../../../core/http';
import {
  Conversation,
  DirectoryPerson,
  OpenConversationRequest,
  ParticipantRole,
} from './chat.models';
import {
  ADMIN_SEARCH_MIN_LENGTH,
  DirectorySearchPage,
  DirectoryUser,
} from './admin-support.models';

/**
 * Chat admin search endpoint (tpi-notifications).
 * Requires the ADMIN role; returns paginated, cached results.
 */
const ADMIN_DIRECTORY_ENDPOINT = '/chat/admin/users';

/** Page size for the admin directory search. */
const ADMIN_DIRECTORY_PAGE_SIZE = 20;

/** Chat conversations endpoint (get-or-create). */
const CONVERSATIONS_ENDPOINT = '/notifications/chat/conversations';

const PARTICIPANT_ROLES: readonly ParticipantRole[] = ['STUDENT', 'PROFESSOR', 'ADMIN', 'GESTOR'];

/** The chat role of a directory account, or null when the chat does not know it. */
function participantRole(role: string): ParticipantRole | null {
  const normalized = role.trim().toUpperCase();
  return PARTICIPANT_ROLES.find(known => known === normalized) ?? null;
}

/**
 * Data access for the admin support console (HU3/5 T08).
 *
 * The directory is searched server-side via `GET /api/chat/admin/users?q=&page=0&size=20`
 * (tpi-notifications). The search fires only when the query reaches
 * {@link ADMIN_SEARCH_MIN_LENGTH} characters, preventing spurious full-table scans.
 * Opening the room uses the shared conversations endpoint.
 */
@Injectable({ providedIn: 'root' })
export class AdminSupportService {
  private readonly http = inject(HttpGenericService);
  private readonly auth = inject(AuthService);

  /** The current search query; the admin types into the search input. */
  readonly search = signal('');

  /**
   * First-page directory results, reactive to {@link search}.
   * Stays idle (undefined) while the query is shorter than {@link ADMIN_SEARCH_MIN_LENGTH}.
   * Pagination is intentionally not exposed: the admin refines the query to narrow results
   * rather than browsing pages. {@link ADMIN_DIRECTORY_PAGE_SIZE} covers the expected
   * result set for any non-trivial query.
   */
  readonly directory = this.http.resource<DirectorySearchPage>(() => {
    const q = this.search().trim();
    if (q.length < ADMIN_SEARCH_MIN_LENGTH) {
      return undefined;
    }
    return {
      url: ADMIN_DIRECTORY_ENDPOINT,
      params: { q, page: '0', size: String(ADMIN_DIRECTORY_PAGE_SIZE) },
    };
  });

  /** Users returned by the last successful search. */
  readonly users = computed<readonly DirectoryUser[]>(() => this.directory.value()?.content ?? []);

  readonly adminId = computed(() => this.auth.currentUser()?.id ?? null);

  /** Opens (get-or-create) the support room between the admin and one user. */
  openSupportConversation(recipient: DirectoryUser, reason: string): Observable<Conversation> {
    const adminId = this.adminId();
    if (!adminId) {
      return throwError(() => new Error('No authenticated admin'));
    }
    const peerRole = participantRole(recipient.role);
    if (!peerRole) {
      return throwError(() => new Error(`Unsupported chat role: ${recipient.role}`));
    }

    const actor: DirectoryPerson = { id: adminId, role: 'ADMIN' };
    const peer: DirectoryPerson = { id: recipient.id, role: peerRole };
    const request: OpenConversationRequest = { actor, peer, course: null, reason };
    // The support page says a failed opening next to the form (openError).
    return this.http.post<Conversation, OpenConversationRequest>(CONVERSATIONS_ENDPOINT, request, {
      context: skipErrorToast(),
    });
  }
}
