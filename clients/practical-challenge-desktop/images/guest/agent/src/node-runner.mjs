import {
  buildNodeCleanEnv,
  classifyRepoLocal,
  cleanupEphemeralHome,
  createEphemeralHome,
} from './runner-env.mjs';
import { PROFILE_BUILD, PROFILE_SERVER } from './sandbox-profile.mjs';

/** Package-spec alphabet of `tpi-run install` (C2): the grammar checks it, the runner checks it again. */
export const NPM_SPEC_REGEX =
  /^(@[a-z0-9~-][a-z0-9._~-]*\/)?[a-z0-9~-][a-z0-9._~-]*(@[A-Za-z0-9.^~=-]+)?$/;

/**
 * Plain install: `npm ci` from the lockfile. `--prefer-offline` (not `--offline`, C5): a package the
 * cache already holds is used without a request, and a miss goes through the egress relay (C6).
 */
export const NPM_CI_ARGS = Object.freeze(['ci', '--prefer-offline', '--no-audit', '--no-fund']);

/**
 * Maps a parsed `tpi-run` subcommand to npm arguments (C5). INSTALL without a spec is `npm ci`
 * from the lockfile; with a spec it installs that package, its misses going through the egress relay.
 */
export function npmArgsFor(subcommand, spec) {
  switch (subcommand) {
    case 'build':
      return ['run', 'build'];
    case 'test':
      return ['test'];
    case 'run':
      return ['start'];
    case 'install':
      return spec === undefined ? [...NPM_CI_ARGS] : ['install', spec, '--no-audit', '--no-fund'];
    default:
      return undefined;
  }
}

/**
 * Node strategy (toolchain `node`). BUILD → `npm run build`, TEST → `npm test`, RUN → `npm start`.
 * A RUN while the host has allowed ports is a session server: no command timeout, it binds only
 * the allowed ports, and it lives until it is stopped or the session ends.
 */
export function createNodeRunner({
  workspace,
  sendOutputChunks,
  spawnSandboxed,
  toolchainResolver,
  fsImpl,
  releaseExec,
  onStateChange,
  declaredPorts = () => [],
  send,
}) {
  async function emitRejection(execId, execRecord, reason, message) {
    releaseExec(execRecord);
    sendOutputChunks(execId, 'stderr', message, execRecord.outputSink);
    await execRecord.outputSink?.finish();
    send({
      s: 'runner',
      t: 'exec-done',
      execId,
      exitCode: null,
      terminatedBy: 'REJECTED',
      truncated: execRecord.outputSink?.truncated === true,
      reason,
    });
  }

  async function run({ execId, parsed, execRecord, limits }) {
    const { subcommand } = parsed;
    const spec = parsed.args['spec'];
    if (subcommand === 'install' && spec !== undefined && !NPM_SPEC_REGEX.test(spec)) {
      return emitRejection(execId, execRecord, 'argumento-invalido', 'argumento-invalido\n');
    }
    const script = parsed.args['script'];
    if (script !== undefined) {
      if (typeof script !== 'string' || !/^[a-zA-Z0-9][a-zA-Z0-9:._-]{0,63}$/.test(script)) {
        return emitRejection(execId, execRecord, 'argumento-invalido', 'argumento-invalido\n');
      }
      try {
        const packageJson = JSON.parse(await fsImpl.readFile(`${workspace}/package.json`, 'utf8'));
        if (!Object.hasOwn(packageJson.scripts ?? {}, script)) {
          return emitRejection(
            execId,
            execRecord,
            'argumento-invalido',
            'El script no está declarado en package.json.\n',
          );
        }
      } catch {
        return emitRejection(
          execId,
          execRecord,
          'argumento-invalido',
          'No se pudo leer package.json del workspace.\n',
        );
      }
    }

    const toolchain = toolchainResolver('node');
    if (!toolchain) {
      return emitRejection(
        execId,
        execRecord,
        'toolchain-no-disponible',
        'toolchain-no-disponible\n',
      );
    }

    const ports = declaredPorts();
    const isServer = subcommand === 'run' && ports.length > 0;
    const profile = isServer ? PROFILE_SERVER : PROFILE_BUILD;

    let homeDir;
    try {
      homeDir = await createEphemeralHome({ parentDir: '/tmp', fsImpl });
      const env = buildNodeCleanEnv({ toolchain, home: homeDir });
      const cache = classifyRepoLocal(toolchain.npmCache);
      const sandboxed = spawnSandboxed({
        command: toolchain.npm,
        args: script === undefined ? npmArgsFor(subcommand, spec) : ['run', script],
        cwd: workspace,
        readOnlyPaths: [
          '/usr',
          '/lib',
          '/lib64',
          '/bin',
          '/opt',
          toolchain.nodeHome,
          ...cache.readOnly,
        ],
        readWritePaths: cache.readWrite,
        homeDir,
        env,
        profile,
        bindTcpPorts: isServer ? ports : [],
        limits,
      });
      const { child } = sandboxed;
      execRecord.child = child;
      execRecord.homeDir = homeDir;
      execRecord.timer = sandboxed.timer;
      onStateChange();

      return await new Promise((resolve) => {
        let settled = false;
        const finish = async (exitCode, terminatedBy) => {
          if (settled) return;
          settled = true;
          if (sandboxed.timer) clearTimeout(sandboxed.timer);
          releaseExec(execRecord);
          await cleanupEphemeralHome(homeDir, { fsImpl });
          await execRecord.outputSink?.finish();
          send({
            s: 'runner',
            t: 'exec-done',
            execId,
            exitCode,
            terminatedBy,
            truncated: execRecord.outputSink?.truncated === true,
          });
          resolve();
        };

        child.stdout?.on('data', (chunk) => {
          sendOutputChunks(execId, 'stdout', chunk, execRecord.outputSink);
        });
        child.stderr?.on('data', (chunk) => {
          sendOutputChunks(execId, 'stderr', chunk, execRecord.outputSink);
        });
        child.on('error', (error) => {
          const message = error instanceof Error ? error.message : String(error);
          sendOutputChunks(execId, 'stderr', `${message}\n`, execRecord.outputSink);
          void finish(null, 'SIGNAL');
        });
        child.on('close', (code, signal) => {
          void finish(code, signal === null && !execRecord.cancelled ? 'EXIT' : 'SIGNAL');
        });
      });
    } catch (error) {
      if (homeDir) await cleanupEphemeralHome(homeDir, { fsImpl });
      const message = error instanceof Error ? error.message : String(error);
      sendOutputChunks(execId, 'stderr', `${message}\n`, execRecord.outputSink);
      releaseExec(execRecord);
      await execRecord.outputSink?.finish();
      send({
        s: 'runner',
        t: 'exec-done',
        execId,
        exitCode: 1,
        terminatedBy: 'EXIT',
        truncated: execRecord.outputSink?.truncated === true,
      });
    }
    return undefined;
  }

  return { run };
}
