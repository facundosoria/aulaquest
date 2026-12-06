import { describe, it, expect } from 'vitest';
import {
  generateMacosVmConfig,
  validateEngineConfig,
  validateEngineArgv,
  buildVirtualizationFrameworkArgv,
  UnsafeVmConfigurationError,
} from '../src/engine-config.js';
import type { MacosVmConfig } from '../src/types.js';

describe('engine-config (NIC-free & security invariants)', () => {
  const dummyRequest = {
    sessionId: 'session-123',
    diskPath: '/tmp/workspace.img',
  };

  it('generates a valid NIC-free config with empty network devices and host shares', () => {
    const config = generateMacosVmConfig(dummyRequest);

    expect(config.sessionId).toBe('session-123');
    expect(config.networkDevices).toEqual([]);
    expect(config.sharedDirectories).toEqual([]);
    expect(config.rootDiskReadOnly).toBe(true);
    expect(config.channelType).toBe('vsock');
    expect(config.workspaceDiskPath).toBe('/tmp/workspace.img');
    expect(() => {
      validateEngineConfig(config);
    }).not.toThrow();
  });

  it('rejects any configuration containing network devices', () => {
    const validConfig = generateMacosVmConfig(dummyRequest);
    const unsafeConfig = {
      ...validConfig,
      networkDevices: [{ type: 'virtio-net' }] as unknown as never[],
    };

    expect(() => {
      validateEngineConfig(unsafeConfig);
    }).toThrow(UnsafeVmConfigurationError);
    expect(() => {
      validateEngineConfig(unsafeConfig);
    }).toThrow(/NIC-free/);
  });

  it('rejects any configuration containing shared host directories', () => {
    const validConfig = generateMacosVmConfig(dummyRequest);
    const unsafeConfig = {
      ...validConfig,
      sharedDirectories: [{ hostPath: '/Users/test', guestPath: '/mnt' }] as unknown as never[],
    };

    expect(() => {
      validateEngineConfig(unsafeConfig);
    }).toThrow(UnsafeVmConfigurationError);
    expect(() => {
      validateEngineConfig(unsafeConfig);
    }).toThrow(/must not mount host directories/);
  });

  it('rejects configuration if root disk is not read-only', () => {
    const validConfig = generateMacosVmConfig(dummyRequest);
    const unsafeConfig: MacosVmConfig = {
      ...validConfig,
      rootDiskReadOnly: false,
    };

    expect(() => {
      validateEngineConfig(unsafeConfig);
    }).toThrow(UnsafeVmConfigurationError);
    expect(() => {
      validateEngineConfig(unsafeConfig);
    }).toThrow(/root disk must be read-only/);
  });

  it('rejects kernel command-line arguments that attempt to configure networking', () => {
    const validConfig = generateMacosVmConfig(dummyRequest);

    const forbiddenCmdlines = [
      'console=hvc0 ip=dhcp',
      'console=hvc0 net.ifnames=0',
      'console=hvc0 virtio-net.enable=1',
      'console=hvc0 tap=tap0',
    ];

    for (const cmdline of forbiddenCmdlines) {
      const unsafeConfig: MacosVmConfig = {
        ...validConfig,
        kernelCmdline: cmdline,
      };
      expect(() => {
        validateEngineConfig(unsafeConfig);
      }).toThrow(UnsafeVmConfigurationError);
    }
  });

  it('rejects TCP endpoints in channel socket configurations', () => {
    const validConfig = generateMacosVmConfig(dummyRequest);

    const unsafeVsock: MacosVmConfig = {
      ...validConfig,
      vsockSocketPath: 'tcp:127.0.0.1:9999',
    };
    expect(() => {
      validateEngineConfig(unsafeVsock);
    }).toThrow(UnsafeVmConfigurationError);

    const unsafeVirtioSerial: MacosVmConfig = {
      ...validConfig,
      virtioSerialSocketPath: 'localhost:8080',
    };
    expect(() => {
      validateEngineConfig(unsafeVirtioSerial);
    }).toThrow(UnsafeVmConfigurationError);
  });

  it('builds Virtualization.framework argv with --no-network and --no-shared-dirs', () => {
    const config = generateMacosVmConfig(dummyRequest, {
      engineType: 'virtualization-framework',
    });
    const argv = buildVirtualizationFrameworkArgv(config);

    expect(argv).toContain('--no-network');
    expect(argv).toContain('--no-shared-dirs');
    expect(argv).toContain('--root-ro');
    expect(argv).toContain('--kernel');
    expect(argv).toContain(config.kernelPath);
    expect(() => {
      validateEngineArgv(argv);
    }).not.toThrow();
  });

  it('gives the Virtualization.framework runner the app disk and each stack layer with its serial', () => {
    const config: MacosVmConfig = {
      ...generateMacosVmConfig(dummyRequest, { engineType: 'virtualization-framework' }),
      appDiskPath: '/vm/app.squashfs',
      stackDisks: [
        { family: 'maven', path: '/vm/layers/maven.squashfs' },
        { family: 'node', path: '/vm/layers/node.squashfs' },
      ],
    };
    const argv = buildVirtualizationFrameworkArgv(config);

    expect(argv[argv.indexOf('--app-disk') + 1]).toBe('/vm/app.squashfs');
    expect(argv.filter((_, i) => argv[i - 1] === '--stack-disk')).toEqual([
      'tpi-stack-maven=/vm/layers/maven.squashfs',
      'tpi-stack-node=/vm/layers/node.squashfs',
    ]);
    expect(() => {
      validateEngineArgv(argv);
    }).not.toThrow();
  });

  it('gives the Virtualization.framework guest its only console, hvc0, and always a console device', () => {
    const config: MacosVmConfig = {
      ...generateMacosVmConfig(dummyRequest, { engineType: 'virtualization-framework' }),
      kernelCmdline: 'console=ttyAMA0 root=/dev/vda rootfstype=squashfs ro init=/init',
    };

    const argv = buildVirtualizationFrameworkArgv(config);
    const logged = buildVirtualizationFrameworkArgv({
      ...config,
      serialLogPath: '/logs/vm-serial.log',
    });

    expect(argv[argv.indexOf('--cmdline') + 1]).toBe(
      'console=hvc0 root=/dev/vda rootfstype=squashfs ro init=/init',
    );
    expect(argv[argv.indexOf('--serial-log') + 1]).toBe('/dev/null');
    expect(logged[logged.indexOf('--serial-log') + 1]).toBe('/logs/vm-serial.log');
    expect(() => {
      validateEngineArgv(logged);
    }).not.toThrow();
  });

  it('refuses a stack layer without a known family for the Virtualization.framework runner', () => {
    const config: MacosVmConfig = {
      ...generateMacosVmConfig(dummyRequest, { engineType: 'virtualization-framework' }),
      stackDisks: [{ family: 'python', path: '/vm/layers/python.squashfs' }],
    };

    expect(() => buildVirtualizationFrameworkArgv(config)).toThrow(UnsafeVmConfigurationError);
  });

  it('builds argv with initrd and the virtio-serial channel', () => {
    const config = generateMacosVmConfig(dummyRequest, {
      engineType: 'virtualization-framework',
      initrdPath: '/usr/local/share/tpi/guest/initrd.img',
      channelType: 'virtio-serial',
      virtioSerialSocketPath: '/tmp/tpi-serial.sock',
    });

    const vzArgv = buildVirtualizationFrameworkArgv(config);
    expect(vzArgv).toContain('--initrd');
    expect(vzArgv).toContain('/usr/local/share/tpi/guest/initrd.img');
    expect(vzArgv).toContain('--virtio-serial-socket');
    expect(vzArgv).toContain('/tmp/tpi-serial.sock');
  });

  describe('validateEngineArgv negative test: rejects network, mount and TCP parameters', () => {
    it.each([
      ['-netdev', 'user,id=net0'],
      ['-nic', 'user,model=virtio-net-pci'],
      ['-device', 'virtio-net-device'],
      ['-device', 'virtio-net'],
      ['--net', 'tap'],
      ['--vmnet', 'shared'],
      ['--bridge', 'br0'],
      ['--macvtap', 'eth0'],
      ['--device', 'virtio-fs-pci'],
      ['--mount', '/host:/guest'],
      ['--bind', '/Users/test:/workspace'],
      ['--qmp', 'tcp:127.0.0.1:4444,server'],
      ['--monitor', 'tcp:localhost:5555'],
    ])('rejects unsafe arguments: %s %s', (...args) => {
      expect(() => {
        validateEngineArgv(args);
      }).toThrow(UnsafeVmConfigurationError);
    });

    it('rejects a stack layer without a valid family instead of producing serial tpi-stack-unknown', () => {
      // Unknown family string
      expect(() =>
        generateMacosVmConfig(dummyRequest, {
          engineType: 'virtualization-framework',
          kernelPath: '/img/Image',
          rootDiskPath: '/img/rootfs.squashfs',
          appDiskPath: '/img/app.squashfs',
          stackDisks: [{ family: 'unknown', path: '/cache/unknown.squashfs' }],
          channelType: 'virtio-serial',
          virtioSerialSocketPath: '/tmp/tpi-serial.sock',
        }),
      ).toThrow(UnsafeVmConfigurationError);

      // Missing family when not marked as v1
      expect(() =>
        generateMacosVmConfig(dummyRequest, {
          engineType: 'virtualization-framework',
          kernelPath: '/img/Image',
          rootDiskPath: '/img/rootfs.squashfs',
          appDiskPath: '/img/app.squashfs',
          stackDisks: [
            { path: '/cache/unknown.squashfs' } as unknown as { family: string; path: string },
          ],
          channelType: 'virtio-serial',
          virtioSerialSocketPath: '/tmp/tpi-serial.sock',
        }),
      ).toThrow(UnsafeVmConfigurationError);
    });
  });
});
