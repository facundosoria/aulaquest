import type { ConsentView } from '../shared/ipc';
export interface ConsentLoaderDeps {
  readonly load: () => Promise<ConsentView>;
  readonly display: (consent: ConsentView) => void;
  readonly enableAccept: (enabled: boolean) => void;
  readonly failed: () => void;
}
/** Keeps consent requests behind checks and ignores replies after the consent screen is left. */
export function createConsentLoader(deps: ConsentLoaderDeps) {
  let generation = 0;
  let loaded = false;
  let loading = false;
  return {
    update(checksPassed: boolean, needed: boolean): void {
      if (!checksPassed || !needed) {
        generation += 1;
        loaded = false;
        loading = false;
        deps.enableAccept(false);
        return;
      }
      deps.enableAccept(loaded);
      if (loaded || loading) return;
      loading = true;
      const request = generation;
      void deps.load().then(
        (consent) => {
          if (request !== generation) return;
          deps.display(consent);
          loading = false;
          loaded = true;
          deps.enableAccept(true);
        },
        () => {
          if (request !== generation) return;
          loading = false;
          deps.failed();
        },
      );
    },
  };
}
