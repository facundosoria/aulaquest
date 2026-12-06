import { Injectable, Signal, computed, inject } from '@angular/core';

import { OrganizationContextService } from '../organization/organization-context.service';
import { TokenStoreService } from '../services/token-store.service';
import { MascotKind } from './mascot.models';

/**
 * Which mascot to render. The backend decides; this only reads the answer. The platform itself
 * never shows one: without an organization (platform sign-in, platform accounts) it is `NONE`.
 */
@Injectable({ providedIn: 'root' })
export class MascotVisibilityService {
  private readonly organizationContext = inject(OrganizationContextService);
  private readonly tokenStore = inject(TokenStoreService);

  /** Before a session exists: the public context of the organization, or none. */
  readonly signInMascot: Signal<MascotKind> = computed(
    () => this.organizationContext.organization()?.signInMascot ?? 'NONE',
  );

  /** Once signed in: the `/me` answer for this person. */
  readonly appMascot: Signal<MascotKind> = computed(() => this.tokenStore.mascot());

  /** For pages reachable with and without a session (not found): whichever applies right now. */
  readonly currentMascot: Signal<MascotKind> = computed(() =>
    this.tokenStore.isAuthenticated() ? this.appMascot() : this.signInMascot(),
  );
}
