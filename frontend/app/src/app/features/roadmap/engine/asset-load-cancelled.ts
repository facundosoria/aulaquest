/** Only the cache's own lifecycle invalidation; native/network aborts are ordinary failures. */
export class AssetLoadCancelledError extends Error {
  override readonly name = 'AbortError';

  constructor() {
    super('Asset load belongs to an obsolete world');
  }
}

export function isAssetLoadCancelled(error: unknown): error is AssetLoadCancelledError {
  return error instanceof AssetLoadCancelledError;
}
