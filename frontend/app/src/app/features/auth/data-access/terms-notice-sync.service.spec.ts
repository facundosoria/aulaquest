import { TestBed } from '@angular/core/testing';
import { Observable, Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../core/auth/auth.service';
import { MeResponse } from '../../../core/models/auth.model';
import { TokenStoreService } from '../../../core/services/token-store.service';
import { TermsNoticeSyncService } from './terms-notice-sync.service';

interface MeOptions {
  silent?: boolean;
}

describe('TermsNoticeSyncService', () => {
  let me: ReturnType<typeof vi.fn<(options?: MeOptions) => Observable<Partial<MeResponse>>>>;
  let patchClaims: ReturnType<typeof vi.fn>;
  let claim: boolean;
  let required: boolean;
  let userId: string | null;
  let service: TermsNoticeSyncService;

  beforeEach(() => {
    claim = false;
    me = vi.fn(() => of({ newerTermsAvailable: false }));
    required = false;
    userId = 'user-a';
    patchClaims = vi.fn(
      (partial: { newerTermsAvailable?: boolean; termsReacceptanceRequired?: boolean }): void => {
        if (partial.newerTermsAvailable !== undefined) claim = partial.newerTermsAvailable;
        if (partial.termsReacceptanceRequired !== undefined) {
          required = partial.termsReacceptanceRequired;
        }
      },
    );
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        { provide: AuthService, useValue: { me } },
        {
          provide: TokenStoreService,
          useValue: {
            newerTermsAvailable: () => claim,
            termsReacceptanceRequired: () => required,
            userId: () => userId,
            patchClaims,
          },
        },
      ],
    });
    service = TestBed.inject(TermsNoticeSyncService);
  });

  it('reads /me without an error toast, since it runs on a timer', () => {
    service.check();

    expect(me).toHaveBeenCalledWith({ silent: true });
  });

  it('raises the flag, and reports the change, when the server now has news', () => {
    me.mockReturnValue(of({ newerTermsAvailable: true }));

    service.check();

    expect(patchClaims).toHaveBeenCalledWith({ newerTermsAvailable: true });
    expect(service.serverChanges()).toBe(1);
  });

  it('lowers the flag when the news is gone (for example the admin cancelled it)', () => {
    claim = true;
    me.mockReturnValue(of({ newerTermsAvailable: true, scheduledTermsVersion: 'v2' }));
    service.check();
    expect(service.serverChanges()).toBe(0);

    me.mockReturnValue(of({ newerTermsAvailable: false }));
    service.check();

    expect(patchClaims).toHaveBeenCalledWith({ newerTermsAvailable: false });
    expect(service.serverChanges()).toBe(1);
  });

  it('takes the re-acceptance requirement from the server too', () => {
    me.mockReturnValue(of({ termsReacceptanceRequired: true }));
    service.check();
    expect(patchClaims).toHaveBeenCalledWith({ termsReacceptanceRequired: true });

    me.mockReturnValue(of({ termsReacceptanceRequired: false }));
    service.check({ own: true });
    expect(patchClaims).toHaveBeenCalledWith({ termsReacceptanceRequired: false });
  });

  describe('when the session changes hands', () => {
    it('starts from scratch for the next account instead of comparing with the previous one', () => {
      me.mockReturnValue(of({ scheduledTermsVersion: 'v2', scheduledTermsRevision: 'r1' }));
      service.check();

      userId = 'user-b';
      claim = false;
      me.mockReturnValue(of({ scheduledTermsVersion: 'v3', scheduledTermsRevision: 'r9' }));
      service.check();

      // Another account's first read is not a change behind anybody's back.
      expect(service.serverChanges()).toBe(0);

      me.mockReturnValue(of({ scheduledTermsVersion: 'v4', scheduledTermsRevision: 'r10' }));
      service.check();
      expect(service.serverChanges()).toBe(1);
    });

    it('drops an answer that came back after the account changed', () => {
      const pending = new Subject<Partial<MeResponse>>();
      me.mockReturnValueOnce(pending);
      service.check();

      userId = 'user-b';
      pending.next({ newerTermsAvailable: true });
      pending.complete();

      expect(patchClaims).not.toHaveBeenCalled();
      expect(service.serverChanges()).toBe(0);
    });
  });

  it('does nothing when the server agrees with the local flag on the first read', () => {
    service.check();

    expect(patchClaims).not.toHaveBeenCalled();
    expect(service.serverChanges()).toBe(0);
  });

  it('treats a missing flag as no news', () => {
    me.mockReturnValue(of({}));

    service.check();

    expect(patchClaims).not.toHaveBeenCalled();
  });

  it('does not report a change when nothing behind the notice moved', () => {
    claim = true;
    me.mockReturnValue(of({ newerTermsAvailable: true, scheduledTermsVersion: 'v2' }));
    service.check();
    service.check();

    expect(service.serverChanges()).toBe(0);
  });

  describe('when the flag stays true but the notice changes', () => {
    beforeEach(() => {
      claim = true;
    });

    it('notices a cancelled launch relaunched under the same code (cancel v2, reschedule v2)', () => {
      me.mockReturnValue(of({ newerTermsAvailable: true, cancelledTermsVersion: 'v2' }));
      service.check();
      expect(service.serverChanges()).toBe(0);

      // Relaunched: the cancellation and the old dismissal are gone, v2 is announced again.
      me.mockReturnValue(of({ newerTermsAvailable: true, scheduledTermsVersion: 'v2' }));
      service.check();

      expect(patchClaims).not.toHaveBeenCalled();
      expect(service.serverChanges()).toBe(1);
    });

    it('notices a cancel + edit + reschedule of the same code that fell between two reads', () => {
      me.mockReturnValue(
        of({
          newerTermsAvailable: true,
          scheduledTermsVersion: 'v2',
          scheduledTermsRevision: 'r1',
        }),
      );
      service.check();

      // Nothing else moved for an account that dismissed nothing: only the schedule revision.
      me.mockReturnValue(
        of({
          newerTermsAvailable: true,
          scheduledTermsVersion: 'v2',
          scheduledTermsRevision: 'r2',
        }),
      );
      service.check();

      expect(patchClaims).not.toHaveBeenCalled();
      expect(service.serverChanges()).toBe(1);
    });

    it('notices another version being announced in place of the previous one', () => {
      me.mockReturnValue(of({ newerTermsAvailable: true, scheduledTermsVersion: 'v2' }));
      service.check();

      me.mockReturnValue(of({ newerTermsAvailable: true, scheduledTermsVersion: 'v3' }));
      service.check();

      expect(service.serverChanges()).toBe(1);
    });

    it('notices a different dismissal or pre-acceptance', () => {
      me.mockReturnValue(of({ newerTermsAvailable: true, scheduledTermsVersion: 'v2' }));
      service.check();

      me.mockReturnValue(
        of({
          newerTermsAvailable: true,
          scheduledTermsVersion: 'v2',
          preAcceptedTermsVersion: 'v1',
        }),
      );
      service.check();

      expect(service.serverChanges()).toBe(1);
    });
  });

  describe('when the caller itself changed the terms', () => {
    it('aligns the dots but does not make screens reload', () => {
      claim = true;
      me.mockReturnValue(of({ newerTermsAvailable: true, scheduledTermsVersion: 'v2' }));
      service.check();

      me.mockReturnValue(
        of({
          newerTermsAvailable: false,
          scheduledTermsVersion: 'v2',
          termsLastSeenVersion: 'v2',
        }),
      );
      service.check({ own: true });

      expect(patchClaims).toHaveBeenCalledWith({ newerTermsAvailable: false });
      expect(service.serverChanges()).toBe(0);
    });

    it('still reports an admin relaunch that lands while the caller own action is in flight', () => {
      claim = true;
      me.mockReturnValue(
        of({
          newerTermsAvailable: true,
          scheduledTermsVersion: 'v2',
          scheduledTermsRevision: 'r1',
        }),
      );
      service.check();

      // The caller dismissed v2, but before that read an admin relaunched it: r1 -> r2.
      me.mockReturnValue(
        of({
          newerTermsAvailable: true,
          scheduledTermsVersion: 'v2',
          scheduledTermsRevision: 'r2',
        }),
      );
      service.check({ own: true });
      expect(service.serverChanges()).toBe(1);

      // The poll that follows finds nothing new: it must not be the only chance to notice.
      service.check();
      expect(service.serverChanges()).toBe(1);
    });

    it('keeps the dot on when another notice is still waiting', () => {
      claim = true;
      me.mockReturnValue(
        of({ newerTermsAvailable: true, scheduledTermsVersion: 'v3', cancelledTermsVersion: 'v2' }),
      );
      service.check();

      // Dismissing v3 leaves the cancellation of v2 pending: the server keeps the flag up.
      me.mockReturnValue(
        of({
          newerTermsAvailable: true,
          scheduledTermsVersion: 'v3',
          cancelledTermsVersion: 'v2',
          termsLastSeenVersion: 'v3',
        }),
      );
      service.check({ own: true });

      expect(patchClaims).not.toHaveBeenCalled();
      expect(claim).toBe(true);
    });
  });

  it('keeps the flag when the read fails, and tries again on the next tick', () => {
    me.mockReturnValueOnce(throwError(() => new Error('down')));
    service.check();
    expect(patchClaims).not.toHaveBeenCalled();

    me.mockReturnValue(of({ newerTermsAvailable: true }));
    service.check();

    expect(patchClaims).toHaveBeenCalledTimes(1);
  });

  it('reads again after the caller own change while an older read is in flight', () => {
    const pending = new Subject<Partial<MeResponse>>();
    me.mockReturnValueOnce(pending);

    service.check();
    // The caller changes the terms while the older read is in flight: its answer may predate that.
    service.check({ own: true });
    expect(me).toHaveBeenCalledTimes(1);

    pending.next({ newerTermsAvailable: true, scheduledTermsVersion: 'v2' });
    pending.complete();

    expect(me).toHaveBeenCalledTimes(2);
  });
});
