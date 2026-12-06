import '@angular/compiler';
import { signal } from '@angular/core';
import { HttpResourceRequest } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Observable, of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { AuthService } from '../../../core/auth/auth.service';
import { HttpGenericService } from '../../../core/http/http-generic.service';
import { DirectoryUser } from './admin-support.models';
import { AdminSupportService } from './admin-support.service';
import { PlatformDirectoryService } from './platform-directory.service';

type RequestFn = () => HttpResourceRequest | string | undefined;

class HttpGenericServiceStub {
  postEndpoint = '';
  postBody: unknown;
  readonly capturedRequestFns: RequestFn[] = [];

  resource<T>(_urlOrRequestFn: RequestFn): unknown {
    this.capturedRequestFns.push(_urlOrRequestFn);
    return {
      value: () => undefined as T | undefined,
      isLoading: () => false,
      error: () => undefined,
      reload(): void {
        /* stub */
      },
    };
  }

  post<T>(endpoint: string, body: unknown): Observable<T> {
    this.postEndpoint = endpoint;
    this.postBody = body;
    return of({ id: 'conv-1' } as unknown as T);
  }
}

describe('AdminSupportService', () => {
  let service: AdminSupportService;
  let httpStub: HttpGenericServiceStub;

  beforeEach(() => {
    httpStub = new HttpGenericServiceStub();
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpGenericService, useValue: httpStub },
        { provide: AuthService, useValue: { currentUser: signal({ id: 'admin-1' }) } },
        {
          provide: PlatformDirectoryService,
          useValue: { users: (): Observable<DirectoryUser[]> => of([]) },
        },
      ],
    });
    service = TestBed.inject(AdminSupportService);
  });

  afterEach(() => {
    // no shared state between tests
  });

  it('returns undefined from the request fn when the query is shorter than 2 characters', () => {
    service.search.set('a');
    const requestFn = httpStub.capturedRequestFns[0];
    expect(requestFn()).toBeUndefined();
  });

  it('reads the admin directory from GET /chat/admin/users when query has 2+ characters', () => {
    service.search.set('an');
    const requestFn = httpStub.capturedRequestFns[0];
    const request = requestFn() as HttpResourceRequest;
    expect(request.url).toBe('/chat/admin/users');
    const params = request.params as Record<string, string>;
    expect(params['q']).toBe('an');
  });

  it('posts the actor, peer and course the backend OpenConversationRequest reads', () => {
    service.openSupportConversation(recipient('student'), 'verificar incidente').subscribe();

    expect(httpStub.postEndpoint).toBe('/notifications/chat/conversations');
    expect(httpStub.postBody).toEqual({
      actor: { id: 'admin-1', role: 'ADMIN' },
      peer: { id: 'u-1', role: 'STUDENT' },
      course: null,
      reason: 'verificar incidente',
    });
  });

  it('does not post when the directory role is not a chat role', () => {
    let failed = false;
    service.openSupportConversation(recipient('GUEST'), 'verificar incidente').subscribe({
      error: () => (failed = true),
    });

    expect(failed).toBe(true);
    expect(httpStub.postEndpoint).toBe('');
  });
});

function recipient(role: string): DirectoryUser {
  return {
    id: 'u-1',
    firstNames: 'Ana',
    lastNames: 'Pérez',
    fullName: 'Ana Pérez',
    email: 'usuario14@example.com',
    role,
  };
}
