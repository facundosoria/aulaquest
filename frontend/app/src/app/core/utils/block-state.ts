/** How a block of a dashboard is doing: its own request decides, so one failure hides nothing else. */
export type BlockState = 'loading' | 'error' | 'ready';

/** What a dashboard needs to know about a request to tell how its block is doing. */
export interface RequestLike {
  error(): unknown;
  isLoading(): boolean;
  hasValue(): boolean;
}

/**
 * State of a block from its request.
 *
 * @param request resource behind the block; absent when the user cannot read it.
 * @param kept whether the block still holds data from an earlier read: a reload that is running or
 *   failed keeps it on screen (the overview polls, so a failed reload is routine).
 * @returns `error` when it failed with nothing to show, `loading` while it has nothing to show
 *   yet, `ready` otherwise.
 */
export function blockStateOf(request: RequestLike | undefined, kept = false): BlockState {
  if (!request || kept) {
    return 'ready';
  }
  if (request.error()) {
    return 'error';
  }
  return request.isLoading() && !request.hasValue() ? 'loading' : 'ready';
}
