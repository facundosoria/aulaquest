const resets = new Set<() => void>();

/**
 * Registers work that must run when the signed-in person leaves, so the next
 * person on this tab does not see the previous one's chat or notification state.
 * Returns an unregister function.
 */
export function onSessionReset(reset: () => void): () => void {
  resets.add(reset);
  return () => {
    resets.delete(reset);
  };
}

/** Runs every reset registered with {@link onSessionReset}. */
export function resetSessionState(): void {
  for (const reset of resets) {
    reset();
  }
}
