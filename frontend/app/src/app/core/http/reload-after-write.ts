import { Injector, Signal, effect, untracked } from '@angular/core';

/** What `reloadAfterWrite` needs from a resource: `HttpResourceRef` and `SafeResource` both fit. */
export interface ReloadableResource {
  readonly isLoading: Signal<boolean>;
  reload(): boolean;
}

/**
 * Reads a resource again after a write. Angular's `reload()` does nothing while the resource is
 * loading (it returns `false`), and that load may have left before the write: it would land the old
 * value and nothing would correct it until the next poll. In that case the read is asked again as
 * soon as the current load ends.
 *
 * @param resource what to read again
 * @param injector the component's, so a pending read ends with it
 */
export function reloadAfterWrite(resource: ReloadableResource, injector: Injector): void {
  if (resource.reload() || !untracked(resource.isLoading)) return;
  const watcher = effect(
    () => {
      if (resource.isLoading()) return;
      watcher.destroy();
      untracked(() => resource.reload());
    },
    { injector },
  );
}
