import { spawn, type ChildProcess } from 'node:child_process';
import { connect } from 'node:net';
import { randomBytes } from 'node:crypto';
import type { Duplex } from 'node:stream';
import { rmSync, existsSync } from 'node:fs';
import type {
  GuestVmPort,
  GuestVmStartRequest,
  GuestVmHandle,
  GuestVmHealth,
  GuestVmChannel,
} from '@tpi/core';
import type {
  MacosVmConfig,
  MacosVmProcessHandle,
  ProcessRunner,
  SystemInspector,
  MacosVmHardwareRequirements,
} from './types.js';
import {
  runMacosPreflight,
  assertPreflightOk,
  DefaultSystemInspector,
  DEFAULT_MACOS_REQUIREMENTS,
} from './preflight.js';
import { createMacosVmEngine, type MacosVmEngine } from './engine.js';
import { MacosGuestVmChannel } from './channel.js';
import type { MacosVmConfigOptions } from './engine-config.js';
import { verifyGuestImage } from './image.js';

const HELLO_RETRY_MS = 1_000;
const SHUTDOWN_ACK_TIMEOUT_MS = 3_000;

export class DefaultProcessRunner implements ProcessRunner {
  spawn(
    command: string,
    args: string[],
    options?: { env?: NodeJS.ProcessEnv; stdio?: unknown },
  ): MacosVmProcessHandle {
    const cp: ChildProcess = spawn(command, args, {
      env: options?.env ?? process.env,
      stdio: 'pipe',
      detached: false,
    });

    const exited = new Promise<{ code: number | null; signal: NodeJS.Signals | null }>(
      (resolve) => {
        cp.on('exit', (code, signal) => {
          resolve({ code, signal });
        });
        cp.on('error', () => {
          resolve({ code: -1, signal: null });
        });
      },
    );

    return {
      pid: cp.pid ?? 0,
      kill: (signal = 'SIGTERM') => cp.kill(signal),
      exited,
    };
  }
  connectUnixSocket(path: string): Promise<Duplex> {
    return new Promise((resolve, reject) => {
      const socket = connect(path);
      socket.once('connect', () => {
        resolve(socket);
      });
      socket.once('error', reject);
    });
  }
}

interface ActiveVmInstance {
  readonly handle: GuestVmHandle;
  readonly config: MacosVmConfig;
  readonly process: MacosVmProcessHandle;
  readonly channel: MacosGuestVmChannel;
  health: GuestVmHealth;
}

export interface MacosLauncherOptions {
  readonly engine?: MacosVmEngine;
  readonly configOptions?: MacosVmConfigOptions;
  readonly processRunner?: ProcessRunner;
  readonly systemInspector?: SystemInspector;
  readonly requirements?: MacosVmHardwareRequirements;
  readonly verifyImage?: (config: MacosVmConfig) => void;
  /** Verified stack layer disk(s) for this start (null/undefined: boot without one). */
  readonly resolveStackDisk?: (request: GuestVmStartRequest) => Promise<
    | string
    | readonly {
        family: string;
        path: string;
        isV1?: boolean | undefined;
        serial?: string | undefined;
      }[]
    | undefined
  >;
  readonly resolveImage?: () => Promise<{
    kernelPath: string;
    rootfsPath: string;
    appDiskPath: string;
    stackDiskPath?: string;
    stackDisks?: readonly {
      family: string;
      path: string;
      isV1?: boolean | undefined;
      serial?: string | undefined;
    }[];
    kernelCmdline: string;
  }>;
}

export class MacosGuestVmLauncher implements GuestVmPort {
  private readonly engine: MacosVmEngine;
  private readonly configOptions: MacosVmConfigOptions;
  private readonly processRunner: ProcessRunner;
  private readonly systemInspector: SystemInspector;
  private readonly requirements: MacosVmHardwareRequirements;
  private readonly verifyImage: ((config: MacosVmConfig) => void) | undefined;
  private readonly resolveImage: MacosLauncherOptions['resolveImage'];
  private readonly resolveStackDisk: MacosLauncherOptions['resolveStackDisk'];
  private readonly vms = new Map<string, ActiveVmInstance>();

  constructor(options: MacosLauncherOptions = {}) {
    this.engine = options.engine ?? createMacosVmEngine();
    this.configOptions = options.configOptions ?? {};
    this.processRunner = options.processRunner ?? new DefaultProcessRunner();
    this.systemInspector = options.systemInspector ?? new DefaultSystemInspector();
    this.requirements = options.requirements ?? DEFAULT_MACOS_REQUIREMENTS;
    this.verifyImage = options.verifyImage;
    this.resolveImage = options.resolveImage;
    this.resolveStackDisk = options.resolveStackDisk;
  }

  async start(request: GuestVmStartRequest): Promise<GuestVmHandle> {
    if (!request.sessionId || request.sessionId.trim().length === 0) {
      throw new Error('Invalid start request: sessionId must not be empty.');
    }

    // 1. Fail-closed preflight check: Apple virtualization & RAM
    const preflight = await runMacosPreflight(this.systemInspector, this.requirements);
    assertPreflightOk(preflight);

    // 2. Build and strictly validate NIC-free configuration
    const image = this.resolveImage ? await this.resolveImage() : undefined;
    const stackDiskResult = this.resolveStackDisk
      ? await this.resolveStackDisk(request)
      : (image?.stackDisks ?? image?.stackDiskPath);
    let stackDiskPath: string | undefined;
    let stackDisks:
      | readonly {
          family: string;
          path: string;
          isV1?: boolean | undefined;
          serial?: string | undefined;
        }[]
      | undefined;
    if (typeof stackDiskResult === 'string') {
      stackDiskPath = stackDiskResult;
    } else if (Array.isArray(stackDiskResult)) {
      stackDisks = stackDiskResult;
    }
    const config = this.engine.buildConfig(request, {
      ...this.configOptions,
      ...(image
        ? {
            kernelPath: image.kernelPath,
            rootDiskPath: image.rootfsPath,
            appDiskPath: image.appDiskPath,
            kernelCmdline: image.kernelCmdline,
          }
        : {}),
      ...(stackDiskPath ? { stackDiskPath } : {}),
      ...(stackDisks ? { stackDisks } : {}),
    });
    this.engine.validate(config);
    if (this.verifyImage) this.verifyImage(config);
    else if (image === undefined && this.processRunner instanceof DefaultProcessRunner) {
      const imageDir = config.kernelPath.endsWith('/Image')
        ? config.kernelPath.slice(0, -'/Image'.length)
        : undefined;
      if (imageDir) verifyGuestImage(imageDir);
    }

    // 3. Generate argv for the engine runner
    const argv = this.engine.buildArgv(config);

    // 4. Create channel
    let vmChannel: MacosGuestVmChannel;

    // 5. Spawn the microVM engine process
    const proc = this.processRunner.spawn(this.engine.binaryPath, argv);

    try {
      if (
        config.channelType === 'virtio-serial' &&
        config.virtioSerialSocketPath &&
        this.processRunner.connectUnixSocket
      ) {
        const stream = await this.connectWithRetry(
          config.virtioSerialSocketPath,
          request.timeoutMs ?? 10_000,
        );
        vmChannel = new MacosGuestVmChannel(stream);
        await this.handshake(vmChannel, request.timeoutMs ?? 10_000);
      } else {
        vmChannel = new MacosGuestVmChannel();
      }
    } catch (error) {
      try {
        proc.kill('SIGKILL');
      } catch {
        // Process may have exited while the channel was starting.
      }
      this.cleanupSockets(config);
      throw error;
    }

    const handle: GuestVmHandle = {
      vmId: config.vmId,
      sessionId: request.sessionId,
      engineVersion: this.engine.engineVersion,
    };

    const instance: ActiveVmInstance = {
      handle,
      config,
      process: proc,
      channel: vmChannel,
      health: 'healthy',
    };

    this.vms.set(config.vmId, instance);

    // Handle process termination in the background
    void proc.exited.then(({ code }) => {
      if (instance.health !== 'stopped') {
        instance.health = code === 0 ? 'stopped' : 'unhealthy';
      }
      vmChannel.close();
      this.cleanupSockets(config);
    });

    return handle;
  }

  private async connectWithRetry(path: string, timeoutMs: number): Promise<Duplex> {
    const deadline = Date.now() + timeoutMs;
    let lastError: unknown;
    while (Date.now() < deadline) {
      try {
        if (!this.processRunner.connectUnixSocket) {
          throw new Error('Unix socket connector is unavailable.');
        }
        return await this.processRunner.connectUnixSocket(path);
      } catch (error) {
        lastError = error;
        await new Promise((resolve) => setTimeout(resolve, 100));
      }
    }
    throw new Error(`Timed out connecting to guest channel: ${String(lastError)}`);
  }

  // Bytes sent before the guest agent opens its port are dropped: resend hello until it is acked.
  private async handshake(channel: MacosGuestVmChannel, timeoutMs: number): Promise<void> {
    const id = `hello-${randomBytes(8).toString('hex')}`;
    const secret = demo-Ush0gKhsaXzSurgjdqyVOgmJGV;
    const hello = (): void => {
      channel.send({
        v: 1,
        s: 'sys',
        id,
        t: 'hello',
        secret,
        payload: { secret, hostTimeMs: Date.now() },
      });
    };
    await new Promise<void>((resolve, reject) => {
      const timer = setTimeout(() => {
        finish();
        reject(new Error('Guest hello handshake timed out.'));
      }, timeoutMs);
      const retry = setInterval(hello, HELLO_RETRY_MS);
      const unsubscribe = channel.onMessage((frame) => {
        if (frame.s === 'sys' && frame.t === 'hello-ack' && frame.id === id) {
          finish();
          resolve();
        }
      });
      function finish(): void {
        clearTimeout(timer);
        clearInterval(retry);
        unsubscribe();
      }
      hello();
    });
  }

  /** Asks the guest to flush the workspace disk and waits briefly for its acknowledgement. */
  private async requestShutdown(channel: MacosGuestVmChannel): Promise<void> {
    if (channel.isClosed) return;
    const id = `shutdown-${randomBytes(8).toString('hex')}`;
    await new Promise<void>((resolve) => {
      const timer = setTimeout(done, SHUTDOWN_ACK_TIMEOUT_MS);
      const unsubscribe = channel.onMessage((frame) => {
        if (frame.s === 'sys' && frame.t === 'shutdown-ack' && frame.id === id) done();
      });
      function done(): void {
        clearTimeout(timer);
        unsubscribe();
        resolve();
      }
      try {
        channel.send({
          v: 1,
          s: 'sys',
          id,
          t: 'shutdown',
          payload: { reason: 'Host requested VM stop' },
        });
      } catch {
        done();
      }
    });
  }

  async stop(vmId: string): Promise<void> {
    const instance = this.vms.get(vmId);
    if (!instance) {
      return;
    }

    instance.health = 'stopped';

    await this.requestShutdown(instance.channel);

    // Graceful process termination with fallback to SIGKILL
    try {
      instance.process.kill('SIGTERM');

      const exitedGracefully = await Promise.race([
        instance.process.exited.then(() => true),
        new Promise<boolean>((resolve) => {
          setTimeout(() => {
            resolve(false);
          }, 800);
        }),
      ]);

      if (!exitedGracefully) {
        instance.process.kill('SIGKILL');
      }
    } catch {
      // Process may already be dead
    }

    instance.channel.close();
    this.cleanupSockets(instance.config);
    this.vms.delete(vmId);
  }

  health(vmId: string): Promise<GuestVmHealth> {
    const instance = this.vms.get(vmId);
    if (!instance) {
      return Promise.resolve('stopped');
    }
    return Promise.resolve(instance.health);
  }

  channel(vmId: string): GuestVmChannel {
    const instance = this.vms.get(vmId);
    if (!instance) {
      throw new Error(`Cannot retrieve channel: microVM "${vmId}" was not found or is stopped.`);
    }
    return instance.channel;
  }

  private cleanupSockets(config: MacosVmConfig): void {
    if (config.vsockSocketPath && existsSync(config.vsockSocketPath)) {
      try {
        rmSync(config.vsockSocketPath, { force: true });
      } catch {
        // Ignore socket cleanup failures
      }
    }

    if (config.virtioSerialSocketPath && existsSync(config.virtioSerialSocketPath)) {
      try {
        rmSync(config.virtioSerialSocketPath, { force: true });
      } catch {
        // Ignore socket cleanup failures
      }
    }
  }
}
