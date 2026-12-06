/**
 * The workspace is always `/workspace`, so VS Code's own persisted state (open editors, layout) would
 * carry the tabs of a previous attempt into the next one, pointing at files that do not exist there.
 * Workspaces are non-persistent in this app, so that state is dropped before the services start.
 */
export async function clearPersistedWorkbenchState(
  idb: Pick<IDBFactory, 'databases' | 'deleteDatabase'> | undefined = (
    globalThis as { indexedDB?: IDBFactory }
  ).indexedDB,
): Promise<void> {
  if (idb === undefined || typeof idb.databases !== 'function') return;
  try {
    const names = (await idb.databases())
      .map((db) => db.name)
      .filter((name): name is string => name?.startsWith('vscode-web-state-db') === true);
    await Promise.all(
      names.map(
        (name) =>
          new Promise<void>((resolve) => {
            const request = idb.deleteDatabase(name);
            const done = (): void => {
              resolve();
            };
            request.onsuccess = done;
            request.onerror = done;
            request.onblocked = done;
          }),
      ),
    );
  } catch {
    // Best effort: a stale tab is cosmetic, it must never stop the editor from opening.
  }
}
