import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { Observable, tap } from 'rxjs';

import { HttpGenericService, SafeResource, safeResource, skipErrorToast } from '../../../core/http';
import { API } from '../../../core/config/api.config';
import { I18nPort } from '../../../core/i18n';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import {
  AcceptTermsRequest,
  DismissCancelledTermsNoticeRequest,
  DismissTermsNoticeRequest,
  MyTermsHistoryPageResponse,
  TermsHistoryPageResponse,
  TermsOfServiceDocument,
} from '../../../core/models/auth.model';
import { PAGE_SIZE } from '../../../core/pagination';

/** How many entries of the caller's own log are read to know whether it accepted another version. */
const HISTORY_LOOKUP = 100;

/** Data access for the versionable terms of service (DEC-T01..T16). */
@Injectable({ providedIn: 'root' })
export class TermsService {
  private readonly http = inject(HttpGenericService);
  private readonly i18n = inject(I18nPort);

  private readonly ownChanges = signal(0);
  /**
   * Counts the caller's own acceptances and withdrawals made in this tab. The screens that list
   * the caller's acceptance log read it again on each tick, so the change shows without a reload.
   */
  readonly ownAcceptanceChanges = this.ownChanges.asReadonly();

  /** One `enabled` predicate per live consumer of {@link currentTermsResource}. */
  private readonly currentTermsConsumers = signal<ReadonlySet<() => boolean>>(new Set());

  /**
   * Single `GET /legal/terms` shared by every consumer: the shell's banner, the profile and
   * each terms widget would otherwise fetch the same full legal text in parallel. Idle while
   * no live consumer wants it, so the banner alone never downloads it just to stay hidden.
   * Every consumer explains a failed read where the terms would go, so it is never toasted.
   */
  private readonly currentTerms = safeResource(
    this.http.resource<TermsOfServiceDocument>(() =>
      [...this.currentTermsConsumers()].some(enabled => enabled())
        ? { url: API.terms, params: { locale: this.i18n.lang() }, context: skipErrorToast() }
        : undefined,
    ),
  );

  /**
   * The active version plus the next `SCHEDULED` one, if any (DEC-T11), resolved in the
   * active language. Refetches automatically when the language changes. Its `value()` never
   * throws: it stays undefined while the read is loading or failed, so check `error()` first.
   *
   * Must be called in an injection context: the caller stays registered as a consumer until
   * it is destroyed, and only counts while `enabled()` is true.
   */
  currentTermsResource(enabled: () => boolean = () => true): SafeResource<TermsOfServiceDocument> {
    this.currentTermsConsumers.update(consumers => new Set(consumers).add(enabled));
    inject(DestroyRef).onDestroy(() =>
      this.currentTermsConsumers.update(consumers => {
        const next = new Set(consumers);
        next.delete(enabled);
        return next;
      }),
    );
    return this.currentTerms;
  }

  /**
   * One past version by its `versionCode`, resolved in the active language. Its readers show
   * their own error where the text goes (or leave out a comparison), so it is never toasted.
   */
  versionResource(
    versionCode: () => string | null,
  ): HttpResourceRef<TermsOfServiceDocument | undefined> {
    return this.http.resource<TermsOfServiceDocument>(() => {
      const code = versionCode();
      return code
        ? {
            url: API.termsVersion(code),
            params: { locale: this.i18n.lang() },
            context: skipErrorToast(),
          }
        : undefined;
    });
  }

  /**
   * Public, paginated, lightweight list of every `RETIRED` version (DEC-T14). The versions list
   * shows its own error, so it is never toasted.
   */
  historyResource(
    page: () => number,
    pageSize: number | (() => number) = PAGE_SIZE.list,
  ): HttpResourceRef<TermsHistoryPageResponse | undefined> {
    return this.http.resource<TermsHistoryPageResponse>(() => ({
      url: API.termsHistory,
      params: {
        locale: this.i18n.lang(),
        page: page(),
        size: typeof pageSize === 'function' ? pageSize() : pageSize,
      },
      context: skipErrorToast(),
    }));
  }

  /** The caller's own `ACCEPTED`/`REVOKED` log, paginated (DEC-T13); its list shows its error. */
  myHistoryResource(
    page: () => number,
    pageSize: number | (() => number) = PAGE_SIZE.list,
  ): HttpResourceRef<MyTermsHistoryPageResponse | undefined> {
    return this.http.resource<MyTermsHistoryPageResponse>(() => ({
      url: API.myTermsHistory,
      params: { page: page(), size: typeof pageSize === 'function' ? pageSize() : pageSize },
      context: skipErrorToast(),
    }));
  }

  /**
   * Optional account history used only to label a prior-version summary. A failed read must not
   * block the terms gate. The request only depends on whether the version has resolved, not its
   * value, so an already-enabled resource does not refetch when a different version is emitted.
   */
  acceptedTermsHistoryResource(
    enabled: () => boolean,
  ): HttpResourceRef<MyTermsHistoryPageResponse | undefined> {
    return this.http.resource<MyTermsHistoryPageResponse>(() => {
      return enabled()
        ? {
            url: API.myTermsHistory,
            params: { page: 0, size: HISTORY_LOOKUP },
            context: new HttpContext().set(SKIP_ERROR_TOAST, true),
          }
        : undefined;
    });
  }

  /** Every caller (the gate and the profile) explains a failed acceptance next to its button. */
  acceptTerms(termsVersion: string): Observable<void> {
    return this.http
      .post<void, AcceptTermsRequest>(
        API.acceptTerms,
        { termsVersion },
        { context: skipErrorToast() },
      )
      .pipe(tap({ complete: () => this.markOwnChange() }));
  }

  /**
   * Marks a notice as seen without formally accepting it (scenarios 4a/5a). Defaults to
   * the current ACTIVE version; pass the upcoming SCHEDULED version's own code to mark
   * that one seen instead, so its "a new version is coming" notice stops nagging.
   * @param options `quiet` skips the interceptor's error toast, for a caller that explains the failure itself.
   */
  dismissTermsNotice(versionCode?: string, options: { quiet?: boolean } = {}): Observable<void> {
    return this.http.post<void, DismissTermsNoticeRequest>(
      API.dismissTermsNotice,
      { versionCode },
      { context: new HttpContext().set(SKIP_ERROR_TOAST, options.quiet ?? false) },
    );
  }

  /**
   * Marks a cancelled launch's notice as seen (DEC-T24), so it stops showing once acknowledged.
   * The profile explains a failure next to the notice.
   */
  dismissCancelledTermsNotice(versionCode: string): Observable<void> {
    return this.http.post<void, DismissCancelledTermsNoticeRequest>(
      API.dismissCancelledTermsNotice,
      { versionCode },
      { context: skipErrorToast() },
    );
  }

  /**
   * Leaves the trace of declining the terms at the gate, so admins can tell who said no. A
   * background call: declining is ending the session, which must go ahead whatever this answers.
   */
  rejectTerms(): Observable<void> {
    return this.http.post<void, Record<string, never>>(
      API.rejectTerms,
      {},
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }

  /**
   * Voluntary withdrawal: clears the acceptance and ends the session (DEC-T10). The profile tells
   * the person that the outcome is unknown when it fails.
   */
  revokeTerms(): Observable<void> {
    return this.http.post<void, Record<string, never>>(
      API.revokeTerms,
      {},
      { context: skipErrorToast() },
    );
  }

  /**
   * Withdraws an early acceptance of the upcoming SCHEDULED version (DEC-T01).
   * Unlike {@link revokeTerms}, this never ends the session: the ACTIVE
   * version's own acceptance was never touched by accepting early. The profile explains a failure.
   */
  withdrawPreAcceptance(): Observable<void> {
    return this.http
      .post<void, Record<string, never>>(
        API.withdrawPreAcceptance,
        {},
        { context: skipErrorToast() },
      )
      .pipe(tap({ complete: () => this.markOwnChange() }));
  }

  private markOwnChange(): void {
    this.ownChanges.update(count => count + 1);
  }
}
