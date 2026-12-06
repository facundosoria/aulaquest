import {
  buildCleanEnv,
  buildMvnArgs,
  classifyRepoLocal,
  cleanupEphemeralHome,
  createEphemeralHome,
  relaySettingsPath,
  validateMvnConfig,
} from './runner-env.mjs';

/**
 * Maven strategy (toolchain `maven`): compile, test and the java RUN of a Maven project.
 * Output and exit semantics are the ones the dispatcher always had.
 */
export function createMavenRunner({
  workspace,
  send,
  sendOutputChunks,
  spawnSandboxed,
  toolchainResolver,
  fsImpl,
  fsClient,
  releaseExec,
  onStateChange,
}) {
  return {
    run: executeTpiRun,
  };

  async function executeTpiRun({ execId, parsed, execRecord }) {
    let ephemeralHome;
    let runCgroupPath;
    let child;
    let timer;

    try {
      await validateMvnConfig({ workspace, fsImpl });

      const toolchain = toolchainResolver('maven');
      const subcommand = parsed.subcommand;
      if (!['build', 'test', 'run'].includes(subcommand)) throw new Error('comando-no-permitido');
      const kind = subcommand === 'build' ? 'BUILD' : subcommand === 'test' ? 'TEST' : 'RUN';
      ephemeralHome = await createEphemeralHome({ parentDir: '/tmp', fsImpl });
      // The run's settings carry the egress relay as proxy (C6), so a new dependency resolves through it.
      const settingsPath = await relaySettingsPath({ fsImpl, homeDir: ephemeralHome });
      const baseArgs = buildMvnArgs({
        kind: kind === 'RUN' ? 'BUILD' : kind,
        extraArgs: toolchain.extraArgs,
        settingsPath,
      });

      const args =
        parsed.command === 'mvn'
          ? [
              ...buildMvnArgs({ kind: 'TEST', settingsPath }).slice(0, -1),
              ...parsed.args['goals'],
              ...toolchain.extraArgs,
            ]
          : [...baseArgs];
      if (parsed.command === 'mvn' && parsed.args['quiet'] && !args.includes('-q'))
        args.splice(5, 0, '-q');
      if (kind === 'TEST') {
        const cls = parsed.args['class'];
        const method = parsed.args['method'];
        if (cls) {
          if (method) {
            args.push(`-Dtest=${cls}#${method}`);
          } else {
            args.push(`-Dtest=${cls}`);
          }
        }
      }

      const readOnlyPaths = ['/usr', '/lib', '/lib64', '/bin', '/opt'];
      if (toolchain.javaHome) readOnlyPaths.push(toolchain.javaHome);
      if (toolchain.mavenHome) readOnlyPaths.push(toolchain.mavenHome);
      const repoPaths = classifyRepoLocal(toolchain.repoLocal);
      readOnlyPaths.push(...repoPaths.readOnly);

      const env = buildCleanEnv({ toolchain, home: ephemeralHome });

      const sandboxed = spawnSandboxed({
        command: toolchain.mvn,
        args,
        cwd: workspace,
        readOnlyPaths,
        readWritePaths: repoPaths.readWrite,
        homeDir: ephemeralHome,
        env,
      });

      child = sandboxed.child;
      timer = sandboxed.timer;
      runCgroupPath = sandboxed.runCgroupPath;

      execRecord.child = child;
      execRecord.homeDir = ephemeralHome;
      execRecord.runCgroupPath = runCgroupPath;
      execRecord.timer = timer;
      onStateChange();

      const cleanupCgroup = (path = runCgroupPath) => {
        if (execRecord.killTimer) {
          clearTimeout(execRecord.killTimer);
          execRecord.killTimer = null;
        }
        if (path && fsClient) {
          try {
            fsClient.writeFileSync(`${path}/cgroup.kill`, '1');
          } catch {
            // Ignore if unsupported or missing
          }
          try {
            fsClient.rmdirSync(path);
          } catch {
            // Ignore
          }
        }
      };
      const cleanupCgroupAndHome = async () => {
        cleanupCgroup();
        runCgroupPath = null;
        if (ephemeralHome) {
          try {
            await cleanupEphemeralHome(ephemeralHome, { fsImpl });
          } catch {
            // Ignore
          }
        }
        releaseExec(execRecord);
      };

      return new Promise((resolve) => {
        child.stdout?.on('data', (chunk) => {
          sendOutputChunks(execId, 'stdout', chunk, execRecord.outputSink);
        });
        child.stderr?.on('data', (chunk) => {
          sendOutputChunks(execId, 'stderr', chunk, execRecord.outputSink);
        });

        child.on('error', async (error) => {
          if (timer) clearTimeout(timer);
          await cleanupCgroupAndHome();
          send({
            s: 'runner',
            t: 'exec-output',
            execId,
            stream: 'stderr',
            data: `${error instanceof Error ? error.message : String(error)}\n`,
          });
          send({
            s: 'runner',
            t: 'exec-done',
            execId,
            exitCode: null,
            terminatedBy: 'SIGNAL',
            truncated: execRecord.outputSink?.truncated === true,
          });
          await execRecord.outputSink?.write(
            `${error instanceof Error ? error.message : String(error)}\n`,
          );
          await execRecord.outputSink?.finish();
          resolve();
        });

        child.on('close', async (code, signal) => {
          if (kind === 'RUN' && code === 0 && signal === null && !execRecord.cancelled) {
            try {
              const mainClass = `${workspace}/target/classes/ar/edu/utn/Main.class`;
              let mainClassExists = false;
              try {
                mainClassExists = (await fsImpl.stat(mainClass)).isFile();
              } catch (error) {
                if (error?.code !== 'ENOENT') throw error;
              }
              if (!mainClassExists) {
                const message =
                  'No se encontró la clase principal ar.edu.utn.Main. Revisá que exista src/main/java/ar/edu/utn/Main.java.';
                sendOutputChunks(execId, 'stderr', `${message}\n`, execRecord.outputSink);
                await cleanupCgroupAndHome();
                await execRecord.outputSink?.finish();
                send({
                  s: 'runner',
                  t: 'exec-done',
                  execId,
                  exitCode: 1,
                  terminatedBy: 'EXIT',
                  truncated: execRecord.outputSink?.truncated === true,
                });
                resolve();
                return;
              }
              cleanupCgroup();
              const run = spawnSandboxed({
                command: `${toolchain.javaHome}/bin/java`,
                args: ['-cp', 'target/classes', 'ar.edu.utn.Main'],
                cwd: workspace,
                readOnlyPaths,
                readWritePaths: repoPaths.readWrite,
                homeDir: ephemeralHome,
                env,
                stdin: 'ignore',
              });
              child = run.child;
              timer = run.timer;
              runCgroupPath = run.runCgroupPath;
              execRecord.child = child;
              execRecord.timer = timer;
              execRecord.runCgroupPath = runCgroupPath;
              child.stdout?.on('data', (chunk) =>
                sendOutputChunks(execId, 'stdout', chunk, execRecord.outputSink),
              );
              child.stderr?.on('data', (chunk) =>
                sendOutputChunks(execId, 'stderr', chunk, execRecord.outputSink),
              );
              child.once('error', (error) =>
                sendOutputChunks(execId, 'stderr', `${error.message}\n`, execRecord.outputSink),
              );
              child.once('close', async (runCode, runSignal) => {
                if (timer) clearTimeout(timer);
                await cleanupCgroupAndHome();
                await execRecord.outputSink?.finish();
                send({
                  s: 'runner',
                  t: 'exec-done',
                  execId,
                  exitCode: runCode,
                  terminatedBy: runSignal === null && !execRecord.cancelled ? 'EXIT' : 'SIGNAL',
                  truncated: execRecord.outputSink?.truncated === true,
                });
                resolve();
              });
              return;
            } catch (error) {
              sendOutputChunks(
                execId,
                'stderr',
                `${error instanceof Error ? error.message : String(error)}\n`,
                execRecord.outputSink,
              );
              code = 1;
            }
          }
          if (timer) clearTimeout(timer);
          await cleanupCgroupAndHome();

          const terminatedBy = signal === null && !execRecord.cancelled ? 'EXIT' : 'SIGNAL';
          await execRecord.outputSink?.finish();
          send({
            s: 'runner',
            t: 'exec-done',
            execId,
            exitCode: code,
            terminatedBy,
            truncated: execRecord.outputSink?.truncated === true,
          });
          resolve();
        });
      });
    } catch (error) {
      if (ephemeralHome) {
        try {
          await cleanupEphemeralHome(ephemeralHome, { fsImpl });
        } catch {
          // Ignore
        }
      }
      if (runCgroupPath && fsClient) {
        try {
          fsClient.writeFileSync(`${runCgroupPath}/cgroup.kill`, '1');
        } catch {
          // Ignore
        }
        try {
          fsClient.rmdirSync(runCgroupPath);
        } catch {
          // Ignore
        }
      }
      releaseExec(execRecord);
      send({
        s: 'runner',
        t: 'exec-output',
        execId,
        stream: 'stderr',
        data: `${error instanceof Error ? error.message : String(error)}\n`,
      });
      send({
        s: 'runner',
        t: 'exec-done',
        execId,
        exitCode: 1,
        terminatedBy: 'EXIT',
        truncated: execRecord.outputSink?.truncated === true,
      });
      await execRecord.outputSink?.write(
        `${error instanceof Error ? error.message : String(error)}\n`,
      );
      await execRecord.outputSink?.finish();
    }
  }
}
