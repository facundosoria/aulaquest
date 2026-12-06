/** Only obsolete page attempts are silent; every failure of the active attempt clears its spinner. */
export async function completeWorldInitialization(
  initialization: Promise<void>,
  onReady: () => void,
  onError: (error: unknown) => void,
  isCurrent: () => boolean,
): Promise<void> {
  try {
    await initialization;
    if (isCurrent()) onReady();
  } catch (error) {
    if (isCurrent()) onError(error);
  }
}
