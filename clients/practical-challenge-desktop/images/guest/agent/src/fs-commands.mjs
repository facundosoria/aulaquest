// fs-commands: implements ls, tree, and cat terminal commands for the guest agent.
// Invokes tpi-fsd (running as student uid 1000 under Landlock) for read operations.
// Formats results into text, chunks into <= 16 KiB frames, and emits exec-output / exec-done.

export function formatLsOutput(entries = []) {
  if (entries.length === 0) return '';
  const lines = entries.map((e) => (e.type === 'directory' ? `${e.name}/\n` : `${e.name}\n`));
  return lines.join('');
}

export function formatTreeOutput(nodes = []) {
  if (nodes.length === 0) return '';
  const lines = nodes.map((node) => {
    const indent = '  '.repeat(node.depth - 1);
    const suffix = node.type === 'directory' ? '/' : '';
    return `${indent}${node.name}${suffix}\n`;
  });
  return lines.join('');
}

function mapFsdErrorToStderr(err) {
  const msg = err instanceof Error ? err.message : String(err);
  if (
    msg === 'invalid-path' ||
    msg.includes('invalid-path') ||
    msg === 'ELOOP' ||
    msg === 'SYMLOOP'
  ) {
    return 'ruta-invalida\n';
  }
  if (msg === 'ENOENT' || msg.includes('ENOENT') || msg === 'ENOTDIR' || msg.includes('ENOTDIR')) {
    return 'no-existe\n';
  }
  return 'error-lectura\n';
}

/**
 * Registers ls, tree, and cat handlers in the exec dispatcher.
 */
export function registerFsCommands({ dispatcher, fsdClient }) {
  const { send, sendOutputChunks, registerHandler } = dispatcher;

  // ls [path]
  registerHandler('ls', async ({ execId, parsed, outputSink }) => {
    const relPath = parsed.args['path'] ?? '.';
    try {
      const res = await fsdClient.send('ls', { path: relPath });
      if (!res.ok) {
        throw new Error(res.error ?? 'error-lectura');
      }

      const formatted = formatLsOutput(res.entries);
      if (formatted.length > 0) {
        sendOutputChunks(execId, 'stdout', formatted, outputSink);
      }

      send({
        s: 'runner',
        t: 'exec-done',
        execId,
        exitCode: 0,
        terminatedBy: 'EXIT',
        truncated: false,
      });
    } catch (err) {
      const errText = mapFsdErrorToStderr(err);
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

  // tree [path] [--depth N]
  registerHandler('tree', async ({ execId, parsed, outputSink }) => {
    const relPath = parsed.args['path'] ?? '.';
    const depth = parsed.args['depth'] ?? 3;
    try {
      const res = await fsdClient.send('tree', { path: relPath, depth });
      if (!res.ok) {
        throw new Error(res.error ?? 'error-lectura');
      }

      const formatted = formatTreeOutput(res.nodes);
      if (formatted.length > 0) {
        sendOutputChunks(execId, 'stdout', formatted, outputSink);
      }

      send({
        s: 'runner',
        t: 'exec-done',
        execId,
        exitCode: 0,
        terminatedBy: 'EXIT',
        truncated: false,
      });
    } catch (err) {
      const errText = mapFsdErrorToStderr(err);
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

  // cat <path>
  registerHandler('cat', async ({ execId, parsed, outputSink }) => {
    const relPath = parsed.args['path'];
    try {
      const res = await fsdClient.send('cat', { path: relPath });
      if (!res.ok) {
        throw new Error(res.error ?? 'error-lectura');
      }

      if (res.isBinary) {
        sendOutputChunks(execId, 'stdout', `${res.text}\n`, outputSink);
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

      const text = res.text ?? '';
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
    } catch (err) {
      const errText = mapFsdErrorToStderr(err);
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
