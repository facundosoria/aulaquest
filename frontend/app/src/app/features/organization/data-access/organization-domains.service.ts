import { Injectable, Signal, computed, inject } from '@angular/core';

import { Observable, map } from 'rxjs';

import { API } from '../../../core/config/api.config';
import {
  SYSTEM_SETTING_KEYS,
  parseInstitutionalDomains,
} from '../../../core/config/system-settings/system-settings.models';
import { SystemSettingsService } from '../../../core/config/system-settings/system-settings.service';
import { skipErrorToast } from '../../../core/http/http-context-tokens';
import { HttpGenericService } from '../../../core/http/http-generic.service';
import { TokenStoreService } from '../../../core/services/token-store.service';
import {
  OrganizationEmailDomains,
  OrganizationEmailDomainsImpact,
  UpdateMyOrganizationEmailDomainsRequest,
} from './organization-domains.models';

/** What the domains screen reads: the policy, whether it arrived, and why it did not. */
export interface OrganizationDomainsPolicy {
  readonly value: Signal<OrganizationEmailDomains | undefined>;
  readonly hasValue: Signal<boolean>;
  readonly error: Signal<Error | undefined>;
  reload(): void;
}

/**
 * The current organization's email-domain policy.
 *
 * The domains live in the Backoffice (SYS-06, backed by PAR-26 of the organization) and an empty
 * list means no restriction. They are read from, and saved through, the same settings the settings
 * screen uses, so both editors share one store and cannot diverge; that store is read again when
 * the organization or account changes. The impact preview still asks Users, which owns the
 * accounts it counts.
 *
 * Its only screen shows every failure itself (load state, impact notice, field and save errors),
 * so no request toasts: the settings requests skip the toast in `SystemSettingsService`, and the
 * impact preview skips it here.
 */
@Injectable({ providedIn: 'root' })
export class OrganizationDomainsService {
  private readonly http = inject(HttpGenericService);
  private readonly settings = inject(SystemSettingsService);
  private readonly tokenStore = inject(TokenStoreService);

  /** SYS-06 as the settings carry it; null while they have not arrived or hold no readable list. */
  private readonly domains = computed(() => {
    if (!this.settings.isLoaded()) return null;
    const entry = this.settings
      .entries()
      .find(setting => setting.key === SYSTEM_SETTING_KEYS.institutionalDomain);
    return entry ? parseInstitutionalDomains(entry.value) : null;
  });

  private readonly policy: OrganizationDomainsPolicy = {
    value: computed(() => {
      const domains = this.domains();
      return domains === null
        ? undefined
        : { organizationId: this.tokenStore.organizationId() ?? '', allowedEmailDomains: domains };
    }),
    hasValue: computed(() => this.domains() !== null),
    // A list of settings without a readable SYS-06 fails, it never reads as "no restriction".
    error: computed(() =>
      this.settings.hasLoadError() ||
      (this.settings.isLoaded() && !this.settings.isLoading() && this.domains() === null)
        ? new Error('The organization settings carry no readable email-domain list.')
        : undefined,
    ),
    reload: () => this.settings.reload(),
  };

  currentOrganization(): OrganizationDomainsPolicy {
    return this.policy;
  }

  previewCurrentOrganization(
    domains: readonly string[],
  ): Observable<OrganizationEmailDomainsImpact> {
    return this.http.post<OrganizationEmailDomainsImpact, UpdateMyOrganizationEmailDomainsRequest>(
      API.myOrganizationEmailDomainsImpact,
      { domains },
      { context: skipErrorToast() },
    );
  }

  /** Saves the full list; `[]` is valid and lifts the restriction. */
  updateCurrentOrganization(domains: readonly string[]): Observable<void> {
    return this.settings
      .update(SYSTEM_SETTING_KEYS.institutionalDomain, [...domains])
      .pipe(map(() => undefined));
  }
}
