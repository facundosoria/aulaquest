// `tpi-run`: the provided Runner client of the IDE terminal (IDE-014). The IDE has no Docker CLI
// and no Docker socket; builds, programs and tests run in toolchain containers that the app starts,
// and their output streams back here, live, into the terminal (RUN-008).
//
//   tpi-run [--kind BUILD|RUN|TEST] [--cwd DIR] <alias> [--] <command...>
//   tpi-run attach <runId>
//
// Examples:   tpi-run maven test          (same as `mvn test`, see the shim)
//             tpi-run node test           (same as `npm test`; the `npm` and `npx` shims call this)
//             tpi-run maven -- sleep 5    (anything after `--` is the exact command)
//
// It speaks newline-delimited JSON over the unix socket of the bridge (tpi-bridge.mjs). Runs with
// code-server's bundled Node; no dependencies. Exit status: the command's exit code, or
// 124 timeout, 137 out of memory, 130 cancelled, 125 engine failure, 64 usage, 2 rejected request,
// 69 bridge unavailable.

import net from 'node:net';
import {
  canonicalAlias,
  defaultCommand,
  explicitCommand,
  inferKind,
  noDefaultCommandMessage,
  shapingAlias,
  withFrontendHost,
  withMavenRunDefaults,
} from './tpi-run-args.mjs';

const SOCKET = process.env.TPI_RUNNER_SOCKET ?? '/run/tpi/runner.sock';
const KINDS = ['BUILD', 'RUN', 'TEST'];
const EXIT_BY_TERMINATION = { TIMEOUT: 124, OOM: 137, CANCELLED: 130, DAEMON_ERROR: 125 };

const say = (message) => process.stderr.write(`tpi-run: ${message}\n`);

function usage(code) {
  const text = [
    'Usage: tpi-run [--kind BUILD|RUN|TEST] [--cwd DIR] <alias> [--] <command...>',
    '       tpi-run attach <runId>',
    '',
    '  tpi-run maven test           run `mvn test` in the Maven toolchain container',
    '  tpi-run node test            run `npm test` in the Node toolchain container',
    '  tpi-run dotnet test          run `dotnet test` in the .NET toolchain container',
    '  tpi-run maven spring-boot:run  start a Spring Boot app (tests are skipped: -DskipTests)',
    '  tpi-run maven -- sleep 5     run exactly `sleep 5` in the toolchain container',
    '  (mvn, npm and npx are accepted as aliases: `tpi-run mvn test` is `tpi-run maven test`)',
    '',
    'The command runs in a toolchain container started by the app, on this workspace.',
    '',
  ].join('\n');
  (code === 0 ? process.stdout : process.stderr).write(text);
  process.exit(code);
}

function parseArgs(argv) {
  const options = { kind: undefined, cwd: process.cwd() };
  const rest = [];
  let i = 0;
  for (; i < argv.length; i += 1) {
    const arg = argv[i];
    if (arg === '--') break;
    if (arg === '--kind') {
      options.kind = argv[(i += 1)];
    } else if (arg === '--cwd') {
      options.cwd = argv[(i += 1)];
    } else if (arg === '-h' || arg === '--help') {
      usage(0);
    } else if (arg.startsWith('--kind=')) {
      options.kind = arg.slice('--kind='.length);
    } else if (arg.startsWith('--cwd=')) {
      options.cwd = arg.slice('--cwd='.length);
    } else {
      // First positional: the alias; everything after it belongs to the command.
      break;
    }
  }
  rest.push(...argv.slice(i));
  return { options, rest };
}

function buildRequest(argv) {
  const { options, rest } = parseArgs(argv);
  const [typedAlias, ...tail] = rest;
  const alias = typedAlias === undefined ? undefined : canonicalAlias(typedAlias);
  if (alias === undefined || alias === '--') usage(64);
  let command;
  if (tail[0] === '--') {
    command = explicitCommand(typedAlias, tail.slice(1));
  } else {
    command = defaultCommand(typedAlias, tail);
    if (command === undefined) {
      say(noDefaultCommandMessage(typedAlias));
      process.exit(64);
    }
  }
  if (command.length === 0) usage(64);
  // `tpi-run <component id> -- <tool> ...` from the assistant: the id names the component, the tool shapes
  // the run. Everything else is shaped by the alias, as always.
  const shaping = shapingAlias(
    typedAlias,
    { explicit: tail[0] === '--', agent: process.env.TPI_LAUNCHED_BY === 'AGENT' },
    command,
  );
  command = withMavenRunDefaults(shaping, withFrontendHost(shaping, command));
  let kind = options.kind;
  if (kind === undefined) kind = inferKind(shaping, command);
  if (!KINDS.includes(kind)) {
    say(`--kind must be one of ${KINDS.join(', ')}`);
    process.exit(64);
  }
  // The assistant's terminal sets TPI_LAUNCHED_BY=AGENT; anything else is the student's own run.
  const launchedBy = process.env.TPI_LAUNCHED_BY === 'AGENT' ? { launchedBy: 'AGENT' } : {};
  return { t: 'run', request: { alias, kind, command, cwd: options.cwd, ...launchedBy } };
}

function main() {
  const argv = process.argv.slice(2);
  if (argv.length === 0) usage(64);
  const first = argv[0] === 'attach' ? { t: 'attach', runId: argv[1] } : buildRequest(argv);
  if (first.t === 'attach' && (argv.length !== 2 || !argv[1])) usage(64);

  const socket = net.connect(SOCKET);
  socket.setEncoding('utf8');
  let finished = false;
  let exitCode = 2;
  let cancelling = false;

  socket.on('connect', () => {
    socket.write(`${JSON.stringify(first)}\n`);
  });
  socket.on('error', (error) => {
    if (error.code === 'ENOENT' || error.code === 'ECONNREFUSED') {
      say('the Runner bridge is not available (is the session running?)');
      process.exit(69);
    }
    if (error.code === 'EACCES') {
      say('not allowed to use the Runner bridge');
      process.exit(69);
    }
    say(`connection error: ${error.message}`);
    process.exit(69);
  });

  let pending = '';
  socket.on('data', (text) => {
    pending += text;
    for (;;) {
      const newline = pending.indexOf('\n');
      if (newline === -1) break;
      const line = pending.slice(0, newline);
      pending = pending.slice(newline + 1);
      if (line.trim() !== '') handle(line);
    }
  });
  socket.on('close', () => {
    if (!finished) {
      say(
        'the connection to the Runner was lost; the run may still be going (tpi-run attach <runId>)',
      );
      process.exit(cancelling ? 130 : 69);
    }
    process.exit(exitCode);
  });

  function handle(line) {
    let frame;
    try {
      frame = JSON.parse(line);
    } catch {
      return;
    }
    if (frame.t === 'accepted') {
      say(`run ${frame.runId} started (${frame.alias}, ${frame.kind})`);
    } else if (frame.t === 'out') {
      (frame.stream === 'stderr' ? process.stderr : process.stdout).write(frame.data);
    } else if (frame.t === 'done') {
      finished = true;
      exitCode =
        frame.terminatedBy === 'EXIT'
          ? (frame.exitCode ?? 1)
          : (EXIT_BY_TERMINATION[frame.terminatedBy] ?? 1);
      const seconds = (frame.durationMs / 1000).toFixed(1);
      const detail = frame.exitCode === null ? '' : ` (exit ${frame.exitCode})`;
      say(`run ${frame.runId} finished: ${frame.terminatedBy}${detail} in ${seconds}s`);
      if (frame.message) say(frame.message);
    } else if (frame.t === 'error') {
      finished = true;
      exitCode = frame.code === 'too-many-runs' || frame.code === 'busy' ? 75 : 2;
      say(`${frame.message} [${frame.code}]`);
    }
  }

  // Ctrl-C asks the Runner to stop the run; the final status still arrives and is printed.
  const cancel = () => {
    if (cancelling) return;
    cancelling = true;
    say('cancelling...');
    socket.write(`${JSON.stringify({ t: 'cancel' })}\n`);
    setTimeout(() => {
      process.exit(130);
    }, 15_000).unref();
  };
  process.on('SIGINT', cancel);
  process.on('SIGTERM', cancel);
}

main();
