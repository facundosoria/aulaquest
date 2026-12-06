import { decodeOutput, runCommand } from '../../src/main/adapters/exec';

/**
 * Runs the `docker` CLI for the demos and the integration tests (unit tests use fakes). Shared so
 * every copy behaves the same: argument vector, generous timeout, trimmed stdout and a clear
 * error carrying the daemon's own message.
 */
export async function docker(...args: string[]): Promise<string> {
  const result = await runCommand('docker', args, { timeoutMs: 120_000 });
  if (result.exitCode !== 0 || result.failure !== undefined) {
    const detail =
      decodeOutput(result.stderr).trim() || result.failure || `exit ${String(result.exitCode)}`;
    throw new Error(`docker ${args.join(' ')} failed: ${detail}`);
  }
  return decodeOutput(result.stdout).trim();
}
