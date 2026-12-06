import { describe, expect, it } from 'vitest';
import { VirtualizationFrameworkEngine } from '../src/engine.js';

describe('VirtualizationFrameworkEngine', () => {
  const request = { sessionId: 'session-123', diskPath: '/tmp/workspace.img' };

  it('reaches the guest through the tpi-control console port, never vsock', () => {
    const engine = new VirtualizationFrameworkEngine(
      '/apps/TPI.app/Contents/Resources/tpi-vz-runner',
    );

    const config = engine.buildConfig(request, { imageDir: '/vm/guest' });
    const argv = engine.buildArgv(config);

    expect(config.channelType).toBe('virtio-serial');
    expect(config.virtioSerialSocketPath).toBe('/tmp/tpi-mvm-macos-session-123.sock');
    expect(argv[argv.indexOf('--virtio-serial-socket') + 1]).toBe(
      '/tmp/tpi-mvm-macos-session-123.sock',
    );
    expect(argv).not.toContain('--vsock-socket');
    expect(argv[argv.indexOf('--kernel') + 1]).toBe('/vm/guest/Image');
    expect(argv[argv.indexOf('--root-disk') + 1]).toBe('/vm/guest/rootfs.squashfs');
  });
});
