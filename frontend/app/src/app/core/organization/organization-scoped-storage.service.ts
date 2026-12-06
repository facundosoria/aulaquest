import { computed, effect, inject, Injectable } from '@angular/core';

import { OrganizationContextService } from './organization-context.service';
import { TokenStoreService } from '../services/token-store.service';

/** Namespaces non-sensitive local UI state by organization and account. */
@Injectable({ providedIn: 'root' })
export class OrganizationScopedStorageService {
  private readonly organization = inject(OrganizationContextService);
  private readonly tokenStore = inject(TokenStoreService);
  private previousPrefix: string | null = this.currentPrefix();

  /** Stable cross-tab identity for broadcast channels and response lifetimes. */
  readonly scope = computed(() => this.currentPrefix());

  constructor() {
    effect(() => {
      const currentPrefix = this.currentPrefix();
      if (this.previousPrefix && this.previousPrefix !== currentPrefix) {
        this.removePrefix(
          typeof localStorage === 'undefined' ? undefined : localStorage,
          this.previousPrefix,
        );
        this.removePrefix(
          typeof sessionStorage === 'undefined' ? undefined : sessionStorage,
          this.previousPrefix,
        );
      }
      this.previousPrefix = currentPrefix;
    });
  }

  key(feature: string, key: string): string {
    return this.currentPrefix() + feature + ':' + key;
  }

  getItem(feature: string, key: string): string | null {
    try {
      if (typeof localStorage === 'undefined') return null;
      const scopedKey = this.key(feature, key);
      const saved = localStorage.getItem(scopedKey);
      if (saved !== null || !this.isLegacyPreference(feature, key)) return saved;
      const legacy = localStorage.getItem(key);
      if (legacy === null) return null;
      localStorage.setItem(scopedKey, legacy);
      localStorage.removeItem(key);
      return legacy;
    } catch {
      return null;
    }
  }

  setItem(feature: string, key: string, value: string): void {
    try {
      if (typeof localStorage !== 'undefined') localStorage.setItem(this.key(feature, key), value);
    } catch {
      /* Blocked storage falls back to in-memory state. */
    }
  }

  removeItem(feature: string, key: string): void {
    try {
      if (typeof localStorage !== 'undefined') localStorage.removeItem(this.key(feature, key));
    } catch {
      /* Blocked storage has no persisted value to remove. */
    }
  }

  getSessionItem(feature: string, key: string): string | null {
    try {
      return typeof sessionStorage === 'undefined'
        ? null
        : sessionStorage.getItem(this.key(feature, key));
    } catch {
      return null;
    }
  }

  setSessionItem(feature: string, key: string, value: string): void {
    try {
      if (typeof sessionStorage !== 'undefined')
        sessionStorage.setItem(this.key(feature, key), value);
    } catch {
      /* Blocked storage falls back to in-memory state. */
    }
  }

  removeSessionItem(feature: string, key: string): void {
    try {
      if (typeof sessionStorage !== 'undefined') sessionStorage.removeItem(this.key(feature, key));
    } catch {
      /* Blocked storage has no persisted value to remove. */
    }
  }

  /** Returns the scoped local-storage keys for one feature. */
  keys(feature: string): string[] {
    const prefix = this.key(feature, '');
    try {
      if (typeof localStorage === 'undefined') return [];
      const keys: string[] = [];
      for (let index = 0; index < localStorage.length; index += 1) {
        const key = localStorage.key(index);
        if (key?.startsWith(prefix)) keys.push(key.slice(prefix.length));
      }
      return keys;
    } catch {
      return [];
    }
  }

  /** Clears every saved local-state value belonging to the current account. */
  clearCurrentAccount(): void {
    this.removePrefix(
      typeof localStorage === 'undefined' ? undefined : localStorage,
      this.currentPrefix(),
    );
    this.removePrefix(
      typeof sessionStorage === 'undefined' ? undefined : sessionStorage,
      this.currentPrefix(),
    );
  }

  /** Removes legacy feature state after the current account has been restored. */
  clearLegacyState(): void {
    this.clearUnscopedFeatureState();
  }

  private currentPrefix(): string {
    const organizationId =
      this.tokenStore.organizationId() ?? this.organization.slug() ?? 'platform';
    const userId = this.tokenStore.userId() ?? 'prelogin';
    return 'tpi:o:' + organizationId + ':u:' + userId + ':';
  }

  private removePrefix(storage: Storage | undefined, prefix: string): void {
    try {
      if (!storage) return;
      const keysToRemove: string[] = [];
      for (let index = 0; index < storage.length; index += 1) {
        const key = storage.key(index);
        if (key?.startsWith(prefix)) keysToRemove.push(key);
      }
      keysToRemove.forEach(key => storage.removeItem(key));
    } catch {
      /* Blocked storage is already isolated to this tab's memory. */
    }
  }

  private clearUnscopedFeatureState(): void {
    const localPrefixes = [
      'modular_character_config',
      'mock-avatar-v2',
      'roadmap-mock-v3',
      'progress-mock-v3-',
      'bank-mock-v2-',
      'educa.visited.',
      'educa.course-import.publish.',
      'educa_sync_event',
      'practical-challenge:',
    ];
    const sessionPrefixes = [
      'fu.gitLinkReturn',
      'fu.gitLinkProvider',
      'fu.gitLinkNotice',
      'tc.attempt-mode.',
      'tc.dev-deadline.',
    ];
    this.removeLegacyKeys(
      typeof localStorage === 'undefined' ? undefined : localStorage,
      localPrefixes,
    );
    this.removeLegacyKeys(
      typeof sessionStorage === 'undefined' ? undefined : sessionStorage,
      sessionPrefixes,
    );
  }

  private isLegacyPreference(feature: string, key: string): boolean {
    if (feature === 'challenges') return key === 'arcade-walkway-speed';
    if (feature === 'harbor') return key === 'harbor_tod_preference';
    if (feature === 'accounting') return key.startsWith('tpi.accounting.bag-rows.');
    return false;
  }

  private removeLegacyKeys(storage: Storage | undefined, prefixes: readonly string[]): void {
    try {
      if (!storage) return;
      const keysToRemove: string[] = [];
      for (let index = 0; index < storage.length; index += 1) {
        const key = storage.key(index);
        if (key && prefixes.some(prefix => key.startsWith(prefix))) keysToRemove.push(key);
      }
      keysToRemove.forEach(key => storage.removeItem(key));
    } catch {
      /* Blocked storage has no legacy state to clean. */
    }
  }
}
