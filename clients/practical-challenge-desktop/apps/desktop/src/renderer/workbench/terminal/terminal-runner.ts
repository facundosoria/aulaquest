/**
 * Lets the toolbar commands (Compilar, Probar) run their line in the bounded terminal, so their output
 * is shown there like a typed command. The mounted terminal registers itself; without one the caller
 * falls back to a plain exec.
 */
export type TerminalRunner = (line: string) => Promise<boolean>;
export type TerminalNotice = (text: string) => void;

let current: TerminalRunner | null = null;
let notice: TerminalNotice | null = null;

/** Registers the terminal that runs toolbar commands. Returns the function that unregisters it. */
export function registerTerminalRunner(
  runner: TerminalRunner,
  writeNotice?: TerminalNotice,
): () => void {
  current = runner;
  notice = writeNotice ?? null;
  return () => {
    if (current === runner) {
      current = null;
      notice = null;
    }
  };
}

/**
 * Runs the line in the registered terminal.
 * @returns false when no terminal is mounted, so the caller can run it some other way.
 */
export async function runInTerminal(line: string): Promise<boolean> {
  if (current === null) return false;
  return await current(line);
}

/** Writes localized toolbar feedback to the mounted bounded terminal. */
export function writeTerminalNotice(text: string): void {
  notice?.(text);
}
