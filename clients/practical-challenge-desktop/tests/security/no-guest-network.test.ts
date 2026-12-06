import { readFileSync, readdirSync, statSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import {
  buildVirtualizationFrameworkArgv,
  generateMacosVmConfig,
  validateEngineArgv,
} from '../../launcher/macos/src/engine-config.js';

const repositoryRoot = resolve(import.meta.dirname, '../..');
const kernelDirectory = join(repositoryRoot, 'images/guest/kernel');

const forbiddenKernelOptions = [
  'CONFIG_NETDEVICES',
  'CONFIG_ETHERNET',
  'CONFIG_VIRTIO_NET',
  'CONFIG_TUN',
  'CONFIG_TAP',
  'CONFIG_WLAN',
  'CONFIG_PPP',
  'CONFIG_SLIP',
  'CONFIG_USB_NET_DRIVERS',
  'CONFIG_IPV6',
  'CONFIG_NETFILTER',
  'CONFIG_IP_ADVANCED_ROUTER',
] as const;

const launcherForbiddenTokens = [
  /(?:^|\s)--(?:nic|net(?:dev)?)(?:[=\s]|$)/i,
  /(?:^|\s)-net(?:dev)?(?:[=\s]|$)/i,
  /virtio[-_]net/i,
  /\beth0\b/i,
];

const launcherDenylistDefinitions = new Set([
  join(repositoryRoot, 'launcher/macos/src/engine-config.ts'),
]);

function parseKernelConfig(content: string): Map<string, string> {
  const settings = new Map<string, string>();
  for (const line of content.split('\n')) {
    const disabled = line.match(/^#\s+(CONFIG_[A-Za-z0-9_]+)\s+is not set/);
    if (disabled?.[1]) {
      settings.set(disabled[1], 'n');
      continue;
    }
    const enabled = line.match(/^(CONFIG_[A-Za-z0-9_]+)=(.*)$/);
    if (enabled?.[1] && enabled[2] !== undefined) settings.set(enabled[1], enabled[2]);
  }
  return settings;
}

function filesUnder(directory: string): string[] {
  if (!statSafe(directory)?.isDirectory()) return [];
  const files: string[] = [];
  for (const entry of readdirSync(directory, { withFileTypes: true })) {
    const path = join(directory, entry.name);
    if (entry.isDirectory()) files.push(...filesUnder(path));
    else if (/\.(json|mjs|cjs|ts|sh|yaml|yml)$/.test(entry.name)) files.push(path);
  }
  return files;
}

function statSafe(path: string) {
  try {
    return statSync(path);
  } catch {
    return undefined;
  }
}

describe('E8 guest no-NIC policy', () => {
  it.each(['microvm-x86_64.config', 'microvm-aarch64.config'])(
    'rejects enabled network-device options in %s',
    (configName) => {
      const config = parseKernelConfig(readFileSync(join(kernelDirectory, configName), 'utf8'));
      const enabled = forbiddenKernelOptions.filter((option) => {
        const value = config.get(option);
        return value !== undefined && value !== 'n';
      });
      expect(enabled, `${configName} enables forbidden network options`).toEqual([]);
    },
  );

  it.each(['microvm-x86_64.config', 'microvm-aarch64.config'])(
    'allows only the loopback TCP stack needed by the egress relay in %s',
    (configName) => {
      const config = parseKernelConfig(readFileSync(join(kernelDirectory, configName), 'utf8'));
      expect(config.get('CONFIG_NET')).toBe('y'); // Base networking APIs for vsock and loopback.
      expect(config.get('CONFIG_INET')).toBe('y'); // AF_INET lets the relay bind 127.0.0.1:3128.
      expect(config.get('CONFIG_NETDEVICES')).toBe('n'); // Loopback is built with CONFIG_NET alone.
      expect(config.get('CONFIG_IPV6')).toBe('n');
      expect(config.get('CONFIG_NETFILTER')).toBe('n');
    },
  );

  it('checks guest runtime sources for NIC arguments', () => {
    // Launcher denylist definitions contain the rejected tokens by design. They are excluded
    // from this textual scan and exercised through each launcher's real builder APIs below.
    const sources = filesUnder(join(repositoryRoot, 'images/guest/runtime')).filter(
      (path) => !launcherDenylistDefinitions.has(path),
    );

    for (const source of sources) {
      const content = readFileSync(source, 'utf8');
      const violations = launcherForbiddenTokens.filter((token) => token.test(content));
      expect(violations, `${source} contains a guest NIC argument`).toEqual([]);
    }
  });

  it('proves the macOS launcher emits no NIC and rejects hostile network requests', () => {
    const request = { sessionId: 'security-session', diskPath: '/tmp/security-workspace.img' };
    const assertNoNic = (argv: readonly string[]) => {
      expect(argv.some((arg) => /(?:^|[=,\s])-?(?:nic|netdev|net)(?:$|[=,\s])/i.test(arg))).toBe(
        false,
      );
      expect(argv.some((arg) => /virtio-net|\beth0\b/i.test(arg))).toBe(false);
    };

    const macosConfig = generateMacosVmConfig(request);
    assertNoNic(buildVirtualizationFrameworkArgv(macosConfig));
    expect(() => {
      generateMacosVmConfig(request, { kernelCmdline: 'console=hvc0 -nic none' });
    }).toThrow();
    expect(() => {
      validateEngineArgv(['--no-network', '-netdev', 'user,id=net0']);
    }).toThrow();
    expect(() => {
      validateEngineArgv(['--no-network', 'virtio-net-pci']);
    }).toThrow();
  });
});
