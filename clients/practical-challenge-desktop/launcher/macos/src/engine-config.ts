import type { GuestVmStartRequest } from '@tpi/core';
import { randomBytes } from 'node:crypto';
import { join } from 'node:path';
import { tmpdir } from 'node:os';
import type { MacosVmConfig, MacosVmEngineType } from './types.js';

export class UnsafeVmConfigurationError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'UnsafeVmConfigurationError';
  }
}

/** Disallowed CLI flags and engine options that could introduce network devices. */
export const DISALLOWED_NETWORK_PATTERNS: readonly RegExp[] = [
  /(?:^|\s)-{1,2}(?!no-)(?:net|network)\b/i,
  /(?:^|\s)-{1,2}netdev\b/i,
  /(?:^|\s)-{1,2}nic\b/i,
  /virtio-net/i,
  /virtio-net-pci/i,
  /virtio-net-device/i,
  /\bvmnet\b/i,
  /\btap\b/i,
  /\bbridge\b/i,
  /\bmacvtap\b/i,
  /\buser,net\b/i,
  /\bip=[^\s]+/i,
  /\bnet\.[^\s]+/i,
  /VZNetworkDevice/i,
];

/** Disallowed patterns for TCP endpoints or network listeners. */
export const DISALLOWED_TCP_PATTERNS: readonly RegExp[] = [
  /\btcp:/i,
  /\btcp6:/i,
  /\blocalhost:\d+/i,
  /\b127\.0\.0\.1:\d+/i,
  /\b0\.0\.0\.0:\d+/i,
  /\b\[::\]:\d+/i,
  /--qmp\s+tcp/i,
  /--monitor\s+tcp/i,
];

/** Disallowed patterns for host directory sharing. */
export const DISALLOWED_MOUNT_PATTERNS: readonly RegExp[] = [
  /virtio-fs/i,
  /virtiofs/i,
  /\b9p\b/i,
  /VZDirectorySharing/i,
  /--mount\b/i,
  /--bind\b/i,
];

export const VALID_STACK_FAMILIES = new Set<string>(['maven', 'node']);

export interface MacosVmConfigOptions {
  readonly engineType?: MacosVmEngineType;
  readonly cpus?: number;
  readonly memoryMB?: number;
  readonly kernelPath?: string;
  readonly initrdPath?: string;
  readonly kernelCmdline?: string;
  readonly rootDiskPath?: string;
  readonly appDiskPath?: string;
  readonly stackDiskPath?: string;
  readonly stackDisks?:
    | readonly {
        family: string;
        path: string;
        isV1?: boolean | undefined;
        serial?: string | undefined;
      }[]
    | undefined;
  readonly serialLogPath?: string;
  readonly channelType?: 'vsock' | 'virtio-serial';
  readonly vsockPort?: number;
  readonly vsockSocketPath?: string;
  readonly virtioSerialSocketPath?: string;
  readonly imageDir?: string;
  readonly manifestPath?: string;
  readonly publicKeyPath?: string;
}

export const DEFAULT_MACOS_VM_OPTIONS: Required<
  Omit<
    MacosVmConfigOptions,
    | 'initrdPath'
    | 'vsockPort'
    | 'vsockSocketPath'
    | 'virtioSerialSocketPath'
    | 'imageDir'
    | 'manifestPath'
    | 'publicKeyPath'
    | 'appDiskPath'
    | 'stackDiskPath'
    | 'stackDisks'
    | 'serialLogPath'
  >
> = {
  engineType: 'virtualization-framework',
  cpus: 2,
  memoryMB: 2048,
  kernelPath: '/usr/local/share/tpi/guest/vmlinux',
  kernelCmdline: 'console=hvc0 root=/dev/vda ro quiet tpi.isolated=1',
  rootDiskPath: '/usr/local/share/tpi/guest/rootfs.img',
  channelType: 'vsock',
};

/**
 * Validates that an engine configuration strictly satisfies the security invariants:
 * - NO network devices
 * - NO TCP control endpoints
 * - NO host mounts
 * - Read-only root disk
 */
export function validateEngineConfig(config: MacosVmConfig): void {
  // 1. Invariant: network devices list must be strictly empty
  if (config.networkDevices.length > 0) {
    throw new UnsafeVmConfigurationError(
      `Security violation: microVM must be NIC-free. Found ${config.networkDevices.length} network device(s).`,
    );
  }

  // 2. Invariant: shared directories list must be strictly empty
  if (config.sharedDirectories.length > 0) {
    throw new UnsafeVmConfigurationError(
      `Security violation: microVM must not mount host directories. Found ${config.sharedDirectories.length} shared folder(s).`,
    );
  }

  // 3. Invariant: root disk must be read-only
  if (!config.rootDiskReadOnly) {
    throw new UnsafeVmConfigurationError('Security violation: guest root disk must be read-only.');
  }

  // 4. Invariant: kernel cmdline must not enable networking or unsafe options
  for (const pattern of DISALLOWED_NETWORK_PATTERNS) {
    if (pattern.test(config.kernelCmdline)) {
      throw new UnsafeVmConfigurationError(
        `Security violation: kernel cmdline contains forbidden network pattern: ${pattern}`,
      );
    }
  }

  // 5. Invariant: channel must use local IPC (vsock or virtio-serial UNIX domain socket / stdio), never TCP
  if (config.vsockSocketPath) {
    for (const pattern of DISALLOWED_TCP_PATTERNS) {
      if (pattern.test(config.vsockSocketPath)) {
        throw new UnsafeVmConfigurationError(
          `Security violation: vsock socket path contains forbidden TCP endpoint: ${config.vsockSocketPath}`,
        );
      }
    }
  }

  if (config.virtioSerialSocketPath) {
    for (const pattern of DISALLOWED_TCP_PATTERNS) {
      if (pattern.test(config.virtioSerialSocketPath)) {
        throw new UnsafeVmConfigurationError(
          `Security violation: virtio-serial path contains forbidden TCP endpoint: ${config.virtioSerialSocketPath}`,
        );
      }
    }
  }

  // 6. Invariant: each multi-layer stack disk must declare a supported family ('maven' | 'node')
  if (config.stackDisks) {
    for (const disk of config.stackDisks) {
      if (!disk.isV1 && (!disk.family || !VALID_STACK_FAMILIES.has(disk.family))) {
        throw new UnsafeVmConfigurationError(
          `Invalid stack disk configuration: layer without a valid family ('maven' | 'node') cannot be attached, got '${disk.family}'.`,
        );
      }
    }
  }
}

/**
 * Validates command line arguments for the VM runner process to ensure no unsafe flags are present.
 */
export function validateEngineArgv(argv: string[]): void {
  const fullCmd = argv.join(' ');

  for (const pattern of DISALLOWED_NETWORK_PATTERNS) {
    if (pattern.test(fullCmd)) {
      throw new UnsafeVmConfigurationError(
        `Security violation: command line contains forbidden network parameter matching ${pattern}`,
      );
    }
  }

  for (const pattern of DISALLOWED_TCP_PATTERNS) {
    if (pattern.test(fullCmd)) {
      throw new UnsafeVmConfigurationError(
        `Security violation: command line contains forbidden TCP endpoint matching ${pattern}`,
      );
    }
  }

  for (const pattern of DISALLOWED_MOUNT_PATTERNS) {
    if (pattern.test(fullCmd)) {
      throw new UnsafeVmConfigurationError(
        `Security violation: command line contains forbidden host mount parameter matching ${pattern}`,
      );
    }
  }
}

/**
 * Generates a strictly validated, NIC-free configuration for a macOS microVM.
 */
export function generateMacosVmConfig(
  request: GuestVmStartRequest,
  options: MacosVmConfigOptions = {},
): MacosVmConfig {
  const engineType = options.engineType ?? DEFAULT_MACOS_VM_OPTIONS.engineType;
  const cpus = options.cpus ?? DEFAULT_MACOS_VM_OPTIONS.cpus;
  const memoryMB = options.memoryMB ?? DEFAULT_MACOS_VM_OPTIONS.memoryMB;
  const kernelPath = options.kernelPath ?? DEFAULT_MACOS_VM_OPTIONS.kernelPath;
  const kernelCmdline = options.kernelCmdline ?? DEFAULT_MACOS_VM_OPTIONS.kernelCmdline;
  const rootDiskPath = options.rootDiskPath ?? DEFAULT_MACOS_VM_OPTIONS.rootDiskPath;
  const channelType = options.channelType ?? DEFAULT_MACOS_VM_OPTIONS.channelType;

  const vmId = `vm-${request.sessionId}`;
  const vsockSocketPath = options.vsockSocketPath ?? `/tmp/tpi-${vmId}.vsock`;
  const virtioSerialSocketPath =
    options.virtioSerialSocketPath ?? join(tmpdir(), `tpi-${randomBytes(8).toString('hex')}.sock`);

  const config: MacosVmConfig = {
    engineType,
    vmId,
    sessionId: request.sessionId,
    cpus,
    memoryMB,
    kernelPath,
    initrdPath: options.initrdPath,
    kernelCmdline,
    rootDiskPath,
    appDiskPath: options.appDiskPath,
    stackDiskPath: options.stackDiskPath,
    stackDisks: options.stackDisks,
    rootDiskReadOnly: true,
    workspaceDiskPath: request.diskPath,
    serialLogPath: options.serialLogPath,
    channelType,
    vsockPort: options.vsockPort ?? 1024,
    vsockSocketPath: channelType === 'vsock' ? vsockSocketPath : undefined,
    virtioSerialSocketPath: channelType === 'virtio-serial' ? virtioSerialSocketPath : undefined,
    networkDevices: [],
    sharedDirectories: [],
  };

  validateEngineConfig(config);
  return config;
}

/**
 * The stack layers to attach, each with the serial the guest finds it by: `tpi-stack-<family>`, or
 * `tpi-stack` for the v1 single layer. Both engines use it, so the guest sees the same disks.
 */
function stackDisksOf(
  config: MacosVmConfig,
): { serial: string; path: string; family?: string | undefined; isV1: boolean }[] {
  const disks =
    config.stackDisks && config.stackDisks.length > 0
      ? config.stackDisks
      : config.stackDiskPath
        ? [{ path: config.stackDiskPath, isV1: true, serial: 'tpi-stack', family: undefined }]
        : [];
  return disks.map((disk) => {
    if (!disk.isV1 && (!disk.family || !VALID_STACK_FAMILIES.has(disk.family))) {
      throw new UnsafeVmConfigurationError(
        `Invalid stack disk configuration: layer without a valid family ('maven' | 'node') cannot be attached, got '${disk.family}'.`,
      );
    }
    return {
      serial: disk.serial ?? (disk.isV1 ? 'tpi-stack' : `tpi-stack-${disk.family}`),
      path: disk.path,
      family: disk.family,
      isV1: disk.isV1 === true,
    };
  });
}

/**
 * The guest image's cmdline names the serial console of the boot test's machine (ttyAMA0 or ttyS0). Virtualization.framework
 * has only the virtio console, hvc0, so every console= is replaced by that one.
 */
export function virtualizationFrameworkCmdline(cmdline: string): string {
  const rest = cmdline.split(/\s+/).filter((arg) => arg !== '' && !arg.startsWith('console='));
  return ['console=hvc0', ...rest].join(' ');
}

/**
 * Builds CLI argument vector for Apple Virtualization.framework runner helper executable.
 * The runner attaches the disks in the order the guest expects them (root, app, workspace, then
 * the stack layers) and sets each serial, because the guest finds its disks by name and serial.
 */
export function buildVirtualizationFrameworkArgv(config: MacosVmConfig): string[] {
  validateEngineConfig(config);

  const argv: string[] = [
    '--vm-id',
    config.vmId,
    '--cpus',
    config.cpus.toString(),
    '--memory-mb',
    config.memoryMB.toString(),
    '--kernel',
    config.kernelPath,
    '--cmdline',
    virtualizationFrameworkCmdline(config.kernelCmdline),
    '--root-disk',
    config.rootDiskPath,
    '--root-ro',
  ];

  if (config.appDiskPath) {
    argv.push('--app-disk', config.appDiskPath);
  }

  for (const disk of stackDisksOf(config)) {
    argv.push('--stack-disk', `${disk.serial}=${disk.path}`);
  }

  if (config.initrdPath) {
    argv.push('--initrd', config.initrdPath);
  }

  if (config.workspaceDiskPath) {
    argv.push('--workspace-disk', config.workspaceDiskPath);
  }

  if (config.channelType === 'vsock') {
    if (config.vsockSocketPath) {
      argv.push('--vsock-socket', config.vsockSocketPath);
    }
    if (config.vsockPort) {
      argv.push('--vsock-port', config.vsockPort.toString());
    }
  } else if (config.virtioSerialSocketPath) {
    argv.push('--virtio-serial-socket', config.virtioSerialSocketPath);
  }

  // The kernel console is required, not a diagnostic: without it /init has no /dev/console and the guest
  // agent never starts. Without a log file it goes to /dev/null.
  argv.push('--serial-log', config.serialLogPath ?? '/dev/null');

  // Ensure strict NIC-free and no-share flags
  argv.push('--no-network', '--no-shared-dirs');

  validateEngineArgv(argv);
  return argv;
}
