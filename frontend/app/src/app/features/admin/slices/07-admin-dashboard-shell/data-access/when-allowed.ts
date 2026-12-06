import {
  Injector,
  ProviderToken,
  Signal,
  computed,
  effect,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';

import { TokenStoreService } from '../../../../../core/services/token-store.service';

/**
 * Who the data on screen belongs to: the account and its organization. A permission is not enough
 * to keep a read alive: an account or organization that takes over the session starts from nothing,
 * even when it holds the same permission as the one before.
 *
 * @param tokenStore the session
 * @returns a key that changes with the account or the organization
 */
export function sessionScope(tokenStore: TokenStoreService): Signal<string> {
  return computed(
    () => `${tokenStore.organizationId() ?? 'platform'}:${tokenStore.userId() ?? ''}`,
  );
}

/**
 * A service of the root injector, created the first time `allowed()` holds. Some services read as
 * soon as they exist, so an account that may never read what they fetch must not even create them,
 * and a permission that arrives later (the snapshot leaving `loading`) still finds the service.
 * Losing the permission gives `undefined` again; the instance is kept, but nobody reads from it.
 *
 * The service is created by an effect, never while a signal is being read: it would otherwise be
 * created from the `params` of whatever resource happened to read it first, where a resource
 * cannot be created. So it shows up one effect flush after the permission does.
 *
 * Call it in an injection context (a field initializer): the effect belongs to it.
 *
 * @param injector injector the service is resolved from
 * @param token the service
 * @param allowed reactive permission to read what the service fetches
 * @returns the service while `allowed()` holds, `undefined` otherwise
 */
export function serviceWhenAllowed<T>(
  injector: Injector,
  token: ProviderToken<T>,
  allowed: () => boolean,
): Signal<T | undefined> {
  const created = signal<T | undefined>(undefined);
  effect(
    () => {
      if (allowed()) {
        untracked(() => created.update(current => current ?? injector.get(token)));
      }
    },
    { injector },
  );
  return computed(() => (allowed() ? created() : undefined));
}

/** What {@link lastLoaded} needs from a request. */
export interface LoadedRequest<T> {
  hasValue(): boolean;
  value(): T | undefined;
}

/**
 * Last value a request loaded fine. A reload in flight keeps it, and so does a failed one, as the
 * data monitor does: the block stays with the latest data instead of falling back to its error.
 *
 * It is dropped, not kept, as soon as the person may no longer read it (`scope()` is `null`) or
 * the session changed hands (`scope()` is another key): data that was allowed to be seen is not
 * allowed to stay on screen after that.
 *
 * @param request the request behind the block, or `undefined` while there is none
 * @param scope `null` while the permission does not hold, otherwise the key of the session scope
 * @returns the last value loaded for the current scope
 */
export function lastLoaded<T>(
  request: () => LoadedRequest<T> | undefined,
  scope: () => string | null,
): Signal<T | undefined> {
  return linkedSignal<{ scope: string | null; value: T | undefined }, T | undefined>({
    // Resource.value() throws while the resource is in error: read it only through hasValue().
    source: () => {
      const current = request();
      return { scope: scope(), value: current?.hasValue() ? current.value() : undefined };
    },
    computation: (current, previous) => {
      if (current.scope === null) {
        return undefined;
      }
      if (current.value !== undefined) {
        return current.value;
      }
      return previous?.source.scope === current.scope ? previous.value : undefined;
    },
  });
}
