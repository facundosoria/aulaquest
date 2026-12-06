import type { GuestVmStartRequest } from '@tpi/core';
import { existsSync } from 'node:fs';
import { join } from 'node:path';
import type { MacosVmConfig, MacosVmEngineType } from './types.js';
import {
  generateMacosVmConfig,
  buildVirtualizationFrameworkArgv,
  validateEngineConfig,
  type MacosVmConfigOptions,
} from './engine-config.js';

export interface MacosVmEngine {
  readonly engineType: MacosVmEngineType;
  readonly engineVersion: string;
  readonly binaryPath: string;
  buildConfig(request: GuestVmStartRequest, options?: MacosVmConfigOptions): MacosVmConfig;
  buildArgv(config: MacosVmConfig): string[];
  validate(config: MacosVmConfig): void;
}

/**
 * Native Apple Virtualization.framework engine.
 * Selected as the primary engine for macOS due to deep integration with macOS Ventura (13+) /
 * Sonoma (14+) / Sequoia (15+), native vsock (VZVirtioSocketDeviceConfiguration),
 * hardware-enforced isolation, zero external dynamic library distribution requirement,
 * and physical absence of virtual network devices.
 */
export class VirtualizationFrameworkEngine implements MacosVmEngine {
  public readonly engineType: MacosVmEngineType = 'virtualization-framework';
  public readonly engineVersion = 'apple-virtualization-framework-1.0.0';
  public readonly binaryPath: string;

  constructor(binaryPath: string = discoverVzRunner()) {
    this.binaryPath = binaryPath;
  }

  buildConfig(request: GuestVmStartRequest, options?: MacosVmConfigOptions): MacosVmConfig {
    // The guest only listens on the virtio console port tpi-control, so the runner serves that port behind
    // a Unix socket; vsock would never reach the guest agent.
    const imageDir =
      options?.imageDir ??
      `${process.cwd()}/out/guest/${process.arch === 'arm64' ? 'aarch64' : 'x86_64'}`;
    return generateMacosVmConfig(request, {
      ...options,
      engineType: 'virtualization-framework',
      channelType: 'virtio-serial',
      kernelPath: options?.kernelPath ?? join(imageDir, 'Image'),
      rootDiskPath: options?.rootDiskPath ?? join(imageDir, 'rootfs.squashfs'),
      virtioSerialSocketPath:
        options?.virtioSerialSocketPath ?? `/tmp/tpi-mvm-macos-${request.sessionId}.sock`,
    });
  }

  buildArgv(config: MacosVmConfig): string[] {
    return buildVirtualizationFrameworkArgv(config);
  }

  validate(config: MacosVmConfig): void {
    validateEngineConfig(config);
  }
}

/**
 * Finds the Virtualization.framework runner (`tpi-vz-runner`). A packaged app carries it in its resources,
 * so the student needs nothing installed; no other location is consulted.
 * @param resourcesPath the app's resources folder, set by Electron in a packaged app
 * @param exists tells whether a file exists
 * @returns the path of the runner executable (bundled if present, otherwise the fallback)
 */
export function discoverVzRunner(
  resourcesPath: string | undefined = (process as { resourcesPath?: string }).resourcesPath,
  exists: (path: string) => boolean = existsSync,
): string {
  const bundled = resourcesPath === undefined ? [] : [join(resourcesPath, 'tpi-vz-runner')];
  // A development checkout has no bundle: it falls back to the administrator location, and a missing
  // binary fails when the VM starts.
  const fallback = '/usr/local/bin/tpi-vz-runner';
  return bundled.find((candidate) => exists(candidate)) ?? fallback;
}

/**
 * The engine that runs the guest on macOS: Apple's Virtualization.framework through `tpi-vz-runner`.
 * @param customBinaryPath the runner to use instead of the discovered one
 * @returns the engine
 */
export function createMacosVmEngine(customBinaryPath?: string): MacosVmEngine {
  return new VirtualizationFrameworkEngine(customBinaryPath);
}
