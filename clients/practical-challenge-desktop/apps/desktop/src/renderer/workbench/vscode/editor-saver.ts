/**
 * Saves the editors with unsaved changes before something reads the files from the guest disk:
 * Compilar, Probar, Ejecutar, a typed command, "Commit y subir cambios" and the submission. Without
 * it they would read the last saved copy, not the code the student sees. The mounted workbench
 * registers how to save; with none mounted there is nothing to save.
 */
export type EditorSaver = () => Promise<void>;

let current: EditorSaver | null = null;

/** Registers how the mounted workbench saves its editors. Returns the function that unregisters it. */
export function registerEditorSaver(saver: EditorSaver): () => void {
  current = saver;
  return () => {
    if (current === saver) current = null;
  };
}

/**
 * Saves every editor with unsaved changes. A failed save never stops the action that asked for it.
 * @returns undefined when no workbench is mounted, so a caller can go on without waiting a turn
 */
export function saveOpenEditors(): Promise<void> | undefined {
  const saver = current;
  if (saver === null) return undefined;
  return saver().catch(() => {
    // The action still runs: the student sees its result and the editor keeps the unsaved mark.
  });
}
