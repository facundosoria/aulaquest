import { HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { API } from '../../../core/config/api.config';
import { HttpGenericService, skipErrorToast } from '../../../core/http';
import { AgentToken, CreateAgentTokenRequest, CreatedAgentToken } from './agent-access.models';

/**
 * users-service API of the professor's agent access tokens. The page tells every failure itself
 * (a callout, the dialog or its own toast), so none is toasted here. This service never keeps the
 * secret that the creation returns: it only hands it to the caller. Case conversion is done by the
 * interceptor.
 */
@Injectable({ providedIn: 'root' })
export class AgentAccessService {
  private readonly http = inject(HttpGenericService);

  /** The own tokens, newest first. Must be called in an injection context. */
  tokensResource(): HttpResourceRef<AgentToken[] | undefined> {
    return this.http.resource<AgentToken[]>(() => ({
      url: API.agentTokens,
      context: skipErrorToast(),
    }));
  }

  /** Creates a token. The answer carries the secret, once. */
  create(request: CreateAgentTokenRequest): Observable<CreatedAgentToken> {
    return this.http.post<CreatedAgentToken>(API.agentTokens, request, {
      context: skipErrorToast(),
    });
  }

  /** Revokes a token. It is idempotent, and needs no password. */
  revoke(id: string): Observable<void> {
    return this.http.delete<void>(API.agentToken(id), { context: skipErrorToast() });
  }
}
