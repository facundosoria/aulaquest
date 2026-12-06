import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/http';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { CreatedAgentToken } from './agent-access.models';
import { AgentAccessService } from './agent-access.service';

/** GET /api/users/auth/agent-tokens as users-service writes it on the wire. */
const LIST_WIRE = [
  {
    id: 'pat-1',
    client_id: 'claude-code',
    name: 'Laptop',
    scopes: ['agent.read', 'agent.draft'],
    token_hint: 'a1b2',
    created_at: '2026-11-18T12:00:00Z',
    last_used_at: null,
    expires_at: '2026-12-18T12:00:00Z',
    revoked_at: null,
    status: 'ACTIVE',
  },
];

describe('AgentAccessService (users-service wire contract)', () => {
  let service: AgentAccessService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(AgentAccessService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('reads the list from snake_case as camelCase and leaves the failure to the page', async () => {
    const resource = TestBed.runInInjectionContext(() => service.tokensResource());
    TestBed.tick();

    const request = http.expectOne('/api/users/auth/agent-tokens');
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(LIST_WIRE);
    await TestBed.inject(ApplicationRef).whenStable();

    const token = resource.value()?.[0];
    expect(token?.clientId).toBe('claude-code');
    expect(token?.tokenHint).toBe('a1b2');
    expect(token?.lastUsedAt).toBeNull();
    expect(token?.expiresAt).toBe('2026-12-18T12:00:00Z');
    expect(token?.scopes).toEqual(['agent.read', 'agent.draft']);
  });

  it('creates with the step-up in the body as snake_case, and returns the secret once', () => {
    let created: CreatedAgentToken | undefined;
    service
      .create({
        name: 'Laptop',
        clientId: 'claude-code',
        scopes: ['agent.read'],
        expiresInDays: 30,
        currentPassword: 'hunter2',
        code: '123456',
      })
      .subscribe(answer => (created = answer));

    const request = http.expectOne('/api/users/auth/agent-tokens');
    expect(request.request.method).toBe('POST');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.body).toEqual({
      name: 'Laptop',
      client_id: 'claude-code',
      scopes: ['agent.read'],
      expires_in_days: 30,
      current_password: 'hunter2',
      code: '123456',
    });
    request.flush({
      id: 'pat-1',
      token: 'tpi_agent_secret',
      client_id: 'claude-code',
      name: 'Laptop',
      scopes: ['agent.read'],
      created_at: '2026-11-18T12:00:00Z',
      expires_at: '2026-12-18T12:00:00Z',
    });

    expect(created?.token).toBe('tpi_agent_secret');
    expect(created?.clientId).toBe('claude-code');
    expect(created?.expiresAt).toBe('2026-12-18T12:00:00Z');
  });

  it('revokes by id with no body', () => {
    let completed = false;
    service.revoke('pat-9').subscribe(() => (completed = true));

    const request = http.expectOne('/api/users/auth/agent-tokens/pat-9');
    expect(request.request.method).toBe('DELETE');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(null);

    expect(completed).toBe(true);
  });
});
