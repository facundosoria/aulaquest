import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable } from 'rxjs';

import { API } from '../../../core/config/api.config';
import { HttpGenericService, skipErrorToast } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';

/** Where the callback returns after a successful link (§9.4). One-shot flag. */
export type GitLinkReturn = 'onboarding' | 'profile';

const RETURN_KEY = 'fu.gitLinkReturn';
const PROVIDER_KEY = 'fu.gitLinkProvider';
const NOTICE_KEY = 'fu.gitLinkNotice';

/** Shown inside the providers list after the OAuth return. Read once. */
export interface GitLinkNotice {
  kind: 'success' | 'error';
  message: string;
}

export type GitLinkProvider = 'GITHUB' | 'BITBUCKET' | 'GITLAB';

export interface GitLinkStartResponse {
  authorizationUrl: string;
}

export interface GitLinkCallbackRequest {
  code: string;
  state: string;
}

export interface GitLinkResponse {
  provider: string;
  username: string;
}

export interface GitProviderLinkView {
  provider: string;
  username: string;
  linkedAt: string;
}

/** Git hosting provider linking (SPEC-git-provider-linking §9). */
@Injectable({ providedIn: 'root' })
export class GitLinkService {
  private readonly http = inject(HttpGenericService);

  /** Both callers (the profile list and the callback's retry) explain a failure themselves. */
  start(provider: string): Observable<GitLinkStartResponse> {
    return this.http.post<GitLinkStartResponse, Record<string, never>>(
      API.gitLinkStart(provider),
      {},
      { context: skipErrorToast() },
    );
  }

  callback(provider: string, body: GitLinkCallbackRequest): Observable<GitLinkResponse> {
    return this.http.post<GitLinkResponse, GitLinkCallbackRequest>(
      API.gitLinkCallback(provider),
      body,
      // Its only caller, the callback page, explains every failure: inline or in the list notice.
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }

  /** The profile list explains a failure in its own toast. */
  unlink(provider: string): Observable<void> {
    return this.http.delete<void>(API.gitLinkByProvider(provider), { context: skipErrorToast() });
  }

  /** @param options `quiet` skips the interceptor's error toast, for a caller that explains the failure itself. */
  list(options: { quiet?: boolean } = {}): Observable<GitProviderLinkView[]> {
    return this.http.get<GitProviderLinkView[]>(API.gitLinks, {
      context: new HttpContext().set(SKIP_ERROR_TOAST, options.quiet ?? false),
    });
  }

  /**
   * sessionStorage, not localStorage: it belongs to the tab that is leaving
   * for GitHub and cleans itself up. Read-once: the callback consumes it.
   */
  rememberReturn(where: GitLinkReturn): void {
    sessionStorage.setItem(RETURN_KEY, where);
  }

  takeReturn(): GitLinkReturn | null {
    const value = sessionStorage.getItem(RETURN_KEY);
    sessionStorage.removeItem(RETURN_KEY);
    return value === 'onboarding' || value === 'profile' ? value : null;
  }

  /**
   * Which provider the tab is authorizing. Read-once, same lifetime as the
   * return flag. Missing means GitHub, so the current onboarding keeps working.
   */
  rememberProvider(provider: GitLinkProvider): void {
    sessionStorage.setItem(PROVIDER_KEY, provider);
  }

  takeProvider(): GitLinkProvider {
    const value = sessionStorage.getItem(PROVIDER_KEY);
    sessionStorage.removeItem(PROVIDER_KEY);
    return value === 'BITBUCKET' || value === 'GITLAB' ? value : 'GITHUB';
  }

  /** True while a return notice is waiting for the providers list. */
  hasNotice(): boolean {
    return sessionStorage.getItem(NOTICE_KEY) !== null;
  }

  /** Written on our origin, after the provider redirect, then read by the list. */
  rememberNotice(notice: GitLinkNotice): void {
    sessionStorage.setItem(NOTICE_KEY, JSON.stringify(notice));
  }

  takeNotice(): GitLinkNotice | null {
    const raw = sessionStorage.getItem(NOTICE_KEY);
    sessionStorage.removeItem(NOTICE_KEY);
    if (!raw) return null;
    try {
      const parsed = JSON.parse(raw) as GitLinkNotice;
      if (
        (parsed.kind === 'success' || parsed.kind === 'error') &&
        typeof parsed.message === 'string' &&
        parsed.message.length > 0
      ) {
        return parsed;
      }
    } catch {
      return null;
    }
    return null;
  }
}
