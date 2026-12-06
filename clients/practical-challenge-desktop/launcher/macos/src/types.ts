import type {
  GuestVmStartRequest,
  GuestVmHandle,
  GuestVmHealth,
  GuestVmChannel,
  GuestVmFrame,
} from '@tpi/core';
import type { Duplex } from 'node:stream';

export type MacosVmEngineType = 'virtualization-framework';

export interface MacosVmHardwareRequirements {
  readonly minMemoryBytes: number; // e.g. 4 * 1024 * 1024 * 1024 (4 GiB)
  readonly minFreeMemoryBytes: number; // e.g. 1.5 * 1024 * 1024 * 1024 (1.5 GiB)
  readonly minDarwinMajorVersion: number; // 22 for macOS 13 Ventura
  readonly minCpuCores: number; // min 2
}

export interface MacosPreflightReport {
  readonly ok: boolean;
  readonly platform: string;
  readonly arch: string;
  readonly osRelease: string;
  readonly darwinMajorVersion: number;
  readonly hvSupported: boolean;
  readonly totalMemoryBytes: number;
  readonly freeMemoryBytes: number;
  readonly cpuCores: number;
  readonly errors: string[];
}

export interface MacosVmConfig {
  readonly engineType: MacosVmEngineType;
  readonly vmId: string;
  readonly sessionId: string;
  readonly cpus: number;
  readonly memoryMB: number;
  readonly kernelPath: string;
  readonly initrdPath?: string | undefined;
  readonly kernelCmdline: string;
  readonly rootDiskPath: string;
  readonly appDiskPath?: string | undefined;
  /** Verified stack layer (JDK + Maven repository), attached read-only. */
  readonly stackDiskPath?: string | undefined;
  /** Verified stack layers (v2 multi-layer or v1), attached read-only. */
  readonly stackDisks?:
    | readonly {
        family: string;
        path: string;
        isV1?: boolean | undefined;
        serial?: string | undefined;
      }[]
    | undefined;
  readonly rootDiskReadOnly: boolean;
  readonly workspaceDiskPath?: string | undefined;
  readonly serialLogPath?: string | undefined;
  readonly channelType: 'vsock' | 'virtio-serial';
  readonly vsockPort?: number | undefined;
  readonly vsockSocketPath?: string | undefined;
  readonly virtioSerialSocketPath?: string | undefined;
  /** Explicitly MUST be empty: no network devices allowed. */
  readonly networkDevices: never[];
  /** Explicitly MUST be empty: no shared folders/mounts allowed. */
  readonly sharedDirectories: never[];
}

export interface MacosVmProcessHandle {
  readonly pid: number;
  readonly kill: (signal?: NodeJS.Signals | number) => boolean;
  readonly exited: Promise<{ code: number | null; signal: NodeJS.Signals | null }>;
}

export interface ProcessRunner {
  spawn(
    command: string,
    args: string[],
    options?: { env?: NodeJS.ProcessEnv; stdio?: unknown },
  ): MacosVmProcessHandle;
  connectUnixSocket?(path: string): Promise<Duplex>;
}

export interface SystemInspector {
  platform(): string;
  arch(): string;
  release(): string;
  totalmem(): number;
  freemem(): number;
  cpus(): number;
  checkHvSupport(): Promise<boolean>;
  /**
   * Whether this process runs translated by Rosetta: the Intel build of the app on a Mac with an Apple
   * chip, where its x86_64 virtual machine cannot use the hypervisor. Absent means not translated.
   */
  runsTranslated?(): Promise<boolean>;
}

export type { GuestVmStartRequest, GuestVmHandle, GuestVmHealth, GuestVmChannel, GuestVmFrame };
