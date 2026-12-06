// git-commands.mjs: handlers for git status, git diff, git log, and git commit.
// Executes in-process in the agent or delegates to tpi-fsd.

export const GIT_DIFF_MAX_BYTES = 256 * 1024;
export const GIT_DIFF_TIMEOUT_MS = 10_000;
export const GIT_LOG_TIMEOUT_MS = 5_000;

function mapFsdGitError(err) {
  const msg = err instanceof Error ? err.message : String(err);
  if (
    msg === 'invalid-path' ||
    msg.includes('invalid-path') ||
    msg.includes('symlink-in-git') ||
    msg === 'ELOOP' ||
    msg === 'SYMLOOP'
  ) {
    return 'ruta-invalida\n';
  }
  if (msg === 'sin-cambios' || msg.includes('sin-cambios')) {
    return 'sin-cambios\n';
  }
  if (msg === 'rama-no-permitida' || msg.includes('rama-no-permitida')) {
    return 'rama-no-permitida\n';
  }
  if (msg === 'ENOENT' || msg.includes('ENOENT') || msg === 'ENOTDIR' || msg.includes('ENOTDIR')) {
    return 'no-existe\n';
  }
  return 'error-git\n';
}

/**
 * Registers git status, git diff, git log, and git commit handlers on dispatcher.
 * onCommitted runs after `git commit` creates a commit, so the next push sends it.
 */
export function registerGitCommands({ dispatcher, fsdClient, onCommitted = () => {} }) {
  const { send, sendOutputChunks, registerHandler } = dispatcher;

  registerHandler('git', async ({ execId, parsed, outputSink }) => {
    const { subcommand, args } = parsed;

    try {
      if (subcommand === 'commit') {
        const res = await fsdClient.send('git-commit', {});
        if (!res.ok) {
          throw new Error(res.error ?? 'error-git');
        }
        onCommitted();

        sendOutputChunks(execId, 'stdout', `${res.oid}\n`, outputSink);
        send({
          s: 'runner',
          t: 'exec-done',
          execId,
          exitCode: 0,
          terminatedBy: 'EXIT',
          truncated: false,
        });
        return;
      }

      if (subcommand === 'status') {
        const res = await fsdClient.send('git-status', {});
        if (!res.ok) {
          throw new Error(res.error ?? 'error-git');
        }

        const lines = res.lines ?? [];
        if (lines.length > 0) {
          const text = lines.map((l) => `${l}\n`).join('');
          sendOutputChunks(execId, 'stdout', text, outputSink);
        } else {
          sendOutputChunks(
            execId,
            'stdout',
            'No hay cambios sin guardar en un commit.\n',
            outputSink,
          );
        }

        send({
          s: 'runner',
          t: 'exec-done',
          execId,
          exitCode: 0,
          terminatedBy: 'EXIT',
          truncated: false,
        });
        return;
      }

      if (subcommand === 'diff') {
        const relPath = args['path'];
        const res = await fsdClient.send('git-diff', { path: relPath });
        if (!res.ok) {
          throw new Error(res.error ?? 'error-git');
        }

        const text = res.diff ?? '';
        if (text.length > 0) {
          sendOutputChunks(execId, 'stdout', text, outputSink);
        }

        send({
          s: 'runner',
          t: 'exec-done',
          execId,
          exitCode: 0,
          terminatedBy: 'EXIT',
          truncated: res.truncated === true,
        });
        return;
      }

      if (subcommand === 'log') {
        const n = args['n'] ?? 10;
        const res = await fsdClient.send('git-log', { n });
        if (!res.ok) {
          throw new Error(res.error ?? 'error-git');
        }

        const entries = res.entries ?? [];
        if (entries.length > 0) {
          const text = entries.map((e) => `${e.oid} ${e.author} ${e.date} ${e.message}\n`).join('');
          sendOutputChunks(execId, 'stdout', text, outputSink);
        }

        send({
          s: 'runner',
          t: 'exec-done',
          execId,
          exitCode: 0,
          terminatedBy: 'EXIT',
          truncated: false,
        });
        return;
      }

      // Any unhandled git subcommand
      sendOutputChunks(execId, 'stderr', 'comando-no-permitido\n', outputSink);
      send({
        s: 'runner',
        t: 'exec-done',
        execId,
        exitCode: null,
        terminatedBy: 'REJECTED',
        truncated: false,
        reason: 'comando-no-permitido',
      });
    } catch (err) {
      const errText = mapFsdGitError(err);
      sendOutputChunks(execId, 'stderr', errText, outputSink);
      send({
        s: 'runner',
        t: 'exec-done',
        execId,
        exitCode: 1,
        terminatedBy: 'EXIT',
        truncated: false,
      });
    }
  });
}
