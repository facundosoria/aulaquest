import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MeResponse } from '../models/auth.model';
import { TokenStoreService } from './token-store.service';

function meFor(overrides: Partial<MeResponse> = {}): MeResponse {
  return {
    id: 'u1',
    firstNames: 'Ada',
    lastNames: 'Lovelace',
    email: 'usuario16@example.com',
    role: 'STUDENT',
    accountStatus: 'ACTIVE',
    mustChangePassword: false,
    firstLogin: false,
    guidedTourCompleted: true,
    emailVerified: true,
    ...overrides,
  };
}

/** Captures the listener the service registers, so a spec can deliver another tab's message. */
let receiveMessage: ((data: unknown) => void) | null = null;

describe('TokenStoreService', () => {
  let service: TokenStoreService;
  let postedMessages: unknown[] = [];

  beforeEach(() => {
    // Specs share the worker's localStorage: start clean so what another spec left behind (the
    // roadmap mock, for instance) is never read as something this service stored.
    localStorage.clear();
    postedMessages = [];
    receiveMessage = null;
    // The URL the browser shows: no claims means the tab takes its namespace from here.
    history.replaceState({}, '', '/platform/organizations');
    // Capture the listener the service registers, so a spec can deliver another tab's message
    // without depending on the test runner's BroadcastChannel implementation.
    if (typeof BroadcastChannel !== 'undefined') {
      const addEventListener = BroadcastChannel.prototype.addEventListener;
      vi.spyOn(BroadcastChannel.prototype, 'addEventListener').mockImplementation(function (
        this: BroadcastChannel,
        type: string,
        listener: EventListenerOrEventListenerObject,
        options?: boolean | AddEventListenerOptions,
      ) {
        if (type === 'message') {
          receiveMessage =
            typeof listener === 'function'
              ? (data: unknown): void => listener({ data } as MessageEvent)
              : (data: unknown): void => listener.handleEvent({ data } as MessageEvent);
        }
        addEventListener.call(this, type, listener, options);
      });
    }
    TestBed.configureTestingModule({
      providers: [provideRouter([]), TokenStoreService],
    });
    service = TestBed.inject(TokenStoreService);

    // Spy on the private channel's postMessage if BroadcastChannel exists
    const channel = (service as unknown as { channel: BroadcastChannel | null }).channel;
    if (channel) {
      vi.spyOn(channel, 'postMessage').mockImplementation((data: unknown) => {
        postedMessages.push(data);
      });
    }
  });

  afterEach(() => {
    history.replaceState({}, '', '/');
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
  });

  function receive(data: unknown): void {
    if (!receiveMessage) throw new Error('The service did not register a message listener');
    receiveMessage(data);
  }

  it('broadcasts SESSION_CLEARED with the platform namespace when clear() is called with default options', () => {
    service.setFromMe(meFor({ organizationId: null, organizationSlug: null }));
    postedMessages = [];

    service.clear();

    expect(service.isAuthenticated()).toBe(false);
    expect(service.claims()).toBeNull();
    expect(postedMessages).toContainEqual({ type: 'session-cleared', namespace: 'platform' });
  });

  it('broadcasts SESSION_CLEARED with the organization namespace for an organization session', () => {
    service.setFromMe(meFor({ organizationId: 'org-tup', organizationSlug: 'tup' }));
    postedMessages = [];

    service.clear();

    expect(postedMessages).toContainEqual({ type: 'session-cleared', namespace: 'organization' });
  });

  it('does NOT broadcast when clear({ broadcast: false }) is called', () => {
    service.markSessionEstablished();
    expect(service.isAuthenticated()).toBe(true);

    service.clear({ broadcast: false });

    expect(service.isAuthenticated()).toBe(false);
    expect(service.claims()).toBeNull();
    expect(postedMessages).toHaveLength(0);
  });

  it('keeps the same legacy session when another tab broadcasts absent organization fields as null', () => {
    service.setFromMe(meFor());
    const revision = service.scopeRevision();
    const tab = service as unknown as {
      handleRemoteSessionChange(message: {
        userId: string;
        organizationId: string | null;
        organizationSlug: string | null;
      }): void;
    };

    for (let notification = 0; notification < 5; notification++) {
      tab.handleRemoteSessionChange({
        userId: 'u1',
        organizationId: null,
        organizationSlug: null,
      });
      expect(service.isAuthenticated()).toBe(true);
      expect(service.claims()?.sub).toBe('u1');
      expect(service.scopeRevision()).toBe(revision);
    }
  });

  it('keeps an unchanged organization session when another tab announces it', () => {
    service.setFromMe(meFor({ organizationId: 'org-tup', organizationSlug: 'tup' }));
    const revision = service.scopeRevision();
    const tab = service as unknown as {
      handleRemoteSessionChange(message: {
        userId: string;
        organizationId: string | null;
        organizationSlug: string | null;
      }): void;
    };
    tab.handleRemoteSessionChange({
      userId: 'u1',
      organizationId: 'org-tup',
      organizationSlug: 'tup',
    });
    expect(service.isAuthenticated()).toBe(true);
    expect(service.scopeRevision()).toBe(revision);
  });

  it('closes its channel when the injector is destroyed, so it ignores later logouts', () => {
    const channel = (service as unknown as { channel: BroadcastChannel | null }).channel;
    if (!channel) return;
    const close = vi.spyOn(channel, 'close');

    TestBed.resetTestingModule();

    expect(close).toHaveBeenCalledTimes(1);
  });

  describe('session channel namespaces', () => {
    beforeEach(() => {
      vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    });

    it('announces the namespace of the session it loads from /me', () => {
      service.setFromMe(meFor({ organizationId: 'org-tup', organizationSlug: 'tup' }));

      expect(postedMessages).toContainEqual({
        type: 'session-changed',
        namespace: 'organization',
        userId: 'u1',
        organizationId: 'org-tup',
        organizationSlug: 'tup',
      });
    });

    it('ignores a sign-out broadcast from the other namespace', () => {
      service.setFromMe(meFor({ organizationId: null, organizationSlug: null }));
      const revision = service.scopeRevision();

      receive({ type: 'session-cleared', namespace: 'organization' });

      expect(service.isAuthenticated()).toBe(true);
      expect(service.claims()?.sub).toBe('u1');
      expect(service.scopeRevision()).toBe(revision);
      expect(TestBed.inject(Router).navigateByUrl).not.toHaveBeenCalled();
    });

    it('acts on a sign-out broadcast from its own namespace', () => {
      service.setFromMe(meFor({ organizationId: null, organizationSlug: null }));

      receive({ type: 'session-cleared', namespace: 'platform' });

      expect(service.isAuthenticated()).toBe(false);
      expect(service.claims()).toBeNull();
      expect(TestBed.inject(Router).navigateByUrl).toHaveBeenCalled();
    });

    it('still acts on a legacy sign-out broadcast without a namespace', () => {
      service.setFromMe(meFor({ organizationId: 'org-tup', organizationSlug: 'tup' }));

      receive('session-cleared');

      expect(service.isAuthenticated()).toBe(false);
    });

    it('ignores a session change of the other namespace instead of reloading the tab', () => {
      service.setFromMe(meFor({ organizationId: null, organizationSlug: null }));
      const revision = service.scopeRevision();

      receive({
        type: 'session-changed',
        namespace: 'organization',
        userId: 'u2',
        organizationId: 'org-tup',
        organizationSlug: 'tup',
      });

      expect(service.isAuthenticated()).toBe(true);
      expect(service.claims()?.sub).toBe('u1');
      expect(service.scopeRevision()).toBe(revision);
    });

    it('does not navigate a signed-out tab on a sign-out of the other namespace', () => {
      receive({ type: 'session-cleared', namespace: 'organization' });

      expect(TestBed.inject(Router).navigateByUrl).not.toHaveBeenCalled();
    });
  });

  describe('session hint', () => {
    const PLATFORM_KEY = 'fu-session-hint:platform';
    const ORGANIZATION_KEY = 'fu-session-hint:organization';
    const LEGACY_KEY = 'fu-session-hint';

    beforeEach(() => localStorage.clear());
    afterEach(() => localStorage.clear());

    it('is unknown on a browser with no recorded answer', () => {
      expect(service.sessionHint('platform')).toBe('unknown');
      expect(service.sessionHint('organization')).toBe('unknown');
    });

    it('is signed-in for the platform namespace when those claims come from /me', () => {
      service.setFromMe(meFor({ organizationId: null, organizationSlug: null }));

      expect(service.sessionHint('platform')).toBe('signed-in');
      expect(service.sessionHint('organization')).toBe('unknown');
    });

    it('is signed-in for the organization namespace when those claims come from /me', () => {
      service.setFromMe(meFor({ organizationId: 'org-tup', organizationSlug: 'tup' }));

      expect(service.sessionHint('organization')).toBe('signed-in');
      expect(service.sessionHint('platform')).toBe('unknown');
    });

    it('is signed-out for the namespace of the session that is cleared', () => {
      service.setFromMe(meFor({ organizationId: 'org-tup', organizationSlug: 'tup' }));
      service.clear();
      expect(service.sessionHint('organization')).toBe('signed-out');
      expect(service.sessionHint('platform')).toBe('unknown');

      service.setFromMe(meFor({ organizationId: null, organizationSlug: null }));
      service.clear({ broadcast: false });
      expect(service.sessionHint('platform')).toBe('signed-out');
      expect(service.sessionHint('organization')).toBe('signed-out');
    });

    it('keeps the previous answer when clear() is asked to keep the hint', () => {
      service.setFromMe(meFor({ organizationId: 'org-tup', organizationSlug: 'tup' }));

      service.clear({ broadcast: false, keepHint: true });

      expect(service.isAuthenticated()).toBe(false);
      expect(service.sessionHint('organization')).toBe('signed-in');
    });

    it('is signed-out only for the requested namespace after rememberSignedOut()', () => {
      service.rememberSignedOut('organization');

      expect(service.sessionHint('organization')).toBe('signed-out');
      expect(service.sessionHint('platform')).toBe('unknown');
    });

    it('is signed-out for its namespace when another tab of that namespace signs out', () => {
      vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      service.setFromMe(meFor({ organizationId: 'org-tup', organizationSlug: 'tup' }));

      (service as unknown as { clearRemote(): void }).clearRemote();

      expect(service.sessionHint('organization')).toBe('signed-out');
      expect(service.sessionHint('platform')).toBe('unknown');
    });

    it('stores a plain flag under the namespaced key, never a token or a role', () => {
      const writes = vi.spyOn(Storage.prototype, 'setItem');

      service.setFromMe(meFor({ role: 'ADMIN', organizationId: null }));

      expect(localStorage.getItem(PLATFORM_KEY)).toBe('1');
      // Other features may already have stored data; verify every write made by this service.
      expect(writes.mock.calls).toEqual([[PLATFORM_KEY, '1']]);
    });

    it('does not read the legacy shared key, which cannot say which namespace it described', () => {
      localStorage.setItem(LEGACY_KEY, '0');

      expect(service.sessionHint('platform')).toBe('unknown');
      expect(service.sessionHint('organization')).toBe('unknown');
    });

    it('deletes the legacy shared key as soon as it writes a namespaced hint', () => {
      localStorage.setItem(LEGACY_KEY, '0');

      service.setFromMe(meFor({ organizationId: 'org-tup', organizationSlug: 'tup' }));

      expect(localStorage.getItem(LEGACY_KEY)).toBeNull();
      expect(localStorage.getItem(ORGANIZATION_KEY)).toBe('1');
    });

    it('is unknown, so the boot asks the server, when the storage is blocked', () => {
      vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
        throw new Error('blocked');
      });
      vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
        throw new Error('blocked');
      });

      expect(() => service.markSessionEstablished()).not.toThrow();
      expect(service.sessionHint('platform')).toBe('unknown');
    });
  });

  describe('claimsFromMe() terms fields', () => {
    it('maps a pending, newer and enforced terms version from /me', () => {
      service.setFromMe(
        meFor({
          termsReacceptanceRequired: true,
          newerTermsAvailable: true,
          currentTermsEnforcementDate: '2026-01-01T00:00:00Z',
        }),
      );

      expect(service.termsReacceptanceRequired()).toBe(true);
      expect(service.newerTermsAvailable()).toBe(true);
      expect(service.termsEnforcementDate()).toBe('2026-01-01T00:00:00Z');
    });

    it('requires the terms of an account that never accepted any version', () => {
      service.setFromMe(
        meFor({
          termsVersion: null,
          currentTermsVersion: 'v1.0.0',
          termsReacceptanceRequired: false,
        }),
      );

      expect(service.termsReacceptanceRequired()).toBe(true);
    });

    it('does not trap an account with no accepted version when the platform has no active one', () => {
      service.setFromMe(meFor({ termsVersion: null, termsReacceptanceRequired: false }));

      expect(service.termsReacceptanceRequired()).toBe(false);
    });

    it('does not require the terms of an account that already accepted a version', () => {
      service.setFromMe(meFor({ termsVersion: 'v1.0.0', termsReacceptanceRequired: false }));

      expect(service.termsReacceptanceRequired()).toBe(false);
    });

    it('defaults to no pending terms when /me omits the fields', () => {
      service.setFromMe(meFor());

      expect(service.termsReacceptanceRequired()).toBe(false);
      expect(service.newerTermsAvailable()).toBe(false);
      expect(service.termsEnforcementDate()).toBeNull();
    });

    it('reports no pending terms before any session is established', () => {
      expect(service.termsReacceptanceRequired()).toBe(false);
      expect(service.newerTermsAvailable()).toBe(false);
      expect(service.termsEnforcementDate()).toBeNull();
    });
  });

  describe('organization session fields', () => {
    it('maps the organization identity from /me into memory', () => {
      service.setFromMe(meFor({ organizationId: 'org-tup', organizationSlug: 'tup' }));

      expect(service.organizationId()).toBe('org-tup');
      expect(service.organizationSlug()).toBe('tup');
    });

    it('remembers the slug after clear(), and forgets it when a platform session starts', () => {
      service.setFromMe(meFor({ organizationId: 'org-tup', organizationSlug: 'tup' }));
      service.clear({ broadcast: false });

      expect(service.organizationSlug()).toBeNull();
      expect(service.rememberedOrganizationSlug()).toBe('tup');

      service.setFromMe(meFor({ organizationId: null, organizationSlug: null }));

      expect(service.rememberedOrganizationSlug()).toBeNull();
    });
  });

  describe('mascot', () => {
    it('is none before a session and when /me does not say', () => {
      expect(service.mascot()).toBe('NONE');
      service.setFromMe(meFor());
      expect(service.mascot()).toBe('NONE');
    });

    it('follows /me', () => {
      service.setFromMe(meFor({ mascot: 'ROBOT' }));
      expect(service.mascot()).toBe('ROBOT');
      service.setFromMe(meFor({ mascot: 'NONE' }));
      expect(service.mascot()).toBe('NONE');
    });

    it('goes back to none when the session is cleared', () => {
      service.setFromMe(meFor({ mascot: 'ROBOT' }));
      service.clear({ broadcast: false });
      expect(service.mascot()).toBe('NONE');
    });
  });

  describe('gitLinkRequired', () => {
    it('follows /me and defaults to required when absent or before a session', () => {
      expect(service.gitLinkRequired()).toBe(true);
      service.setFromMe(meFor());
      expect(service.gitLinkRequired()).toBe(true);
      service.setFromMe(meFor({ gitLinkRequired: false }));
      expect(service.gitLinkRequired()).toBe(false);
    });
  });
});
