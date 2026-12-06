import test from 'node:test';
import assert from 'node:assert/strict';
import {
  validateSandboxedPath,
  buildLandlockPolicy,
  PolicyViolationError,
} from '../../runtime/landlock-policy.mjs';

/**
 * Disallowed QEMU/engine CLI flags, device models, and parameters that introduce network devices.
 * Under DSK-039, the guest VM MUST NOT have any network interface (NIC-free).
 */
export const DISALLOWED_NETWORK_PATTERNS = Object.freeze([
  /(?:^|\s)-{1,2}(?!no-)(?:net|network)\b/i,
  /(?:^|\s)-{1,2}netdev\b/i,
  /(?:^|\s)-{1,2}nic\b/i,
  /virtio-net/i,
  /virtio-net-pci/i,
  /virtio-net-device/i,
  /\be1000\b/i,
  /\be1000e\b/i,
  /\brtl8139\b/i,
  /\bvmxnet3\b/i,
  /\bvmnet\b/i,
  /\btap\b/i,
  /\bbridge\b/i,
  /\bmacvtap\b/i,
  /\bvhost-net\b/i,
  /\buser,net\b/i,
  /\bslirp\b/i,
  /\bip=[^\s]+/i,
  /\bnet\.[^\s]+/i,
  /\bbootp=/i,
  /\bdhcp=/i,
  /VZNetworkDevice/i,
  /krun_set_net/i,
]);

/**
 * Disallowed patterns for TCP endpoints or network listeners in guest VM arguments.
 * Under DSK-037 & DSK-038, no TCP control or serial endpoints are allowed.
 */
export const DISALLOWED_TCP_PATTERNS = Object.freeze([
  /\btcp:/i,
  /\btcp6:/i,
  /\blocalhost:\d+/i,
  /\b127\.0\.0\.1:\d+/i,
  /\b0\.0\.0\.0:\d+/i,
  /\b\[::\]:\d+/i,
  /--qmp\s+tcp/i,
  /--monitor\s+tcp/i,
  /\btelnet:/i,
  /\bwebsocket:/i,
]);

/**
 * Disallowed patterns for host directory sharing or filesystem mounts.
 * Under DSK-037, no host folder may be mounted into the guest.
 */
export const DISALLOWED_MOUNT_PATTERNS = Object.freeze([
  /virtio-fs/i,
  /virtiofs/i,
  /vhost-user-fs/i,
  /\b9p\b/i,
  /\b9pnet\b/i,
  /virtio-9p/i,
  /\bvirtfs\b/i,
  /\bfsdev\b/i,
  /--mount\b/i,
  /--bind\b/i,
  /VZDirectorySharing/i,
  /krun_add_disk_fs/i,
]);

/**
 * Disallowed software emulation flags.
 * Under DSK-036, fallback to software emulation (TCG) is strictly forbidden.
 */
export const DISALLOWED_SOFTWARE_EMULATION_PATTERNS = Object.freeze([
  /\baccel=tcg\b/i,
  /-accel\s+tcg\b/i,
]);

export class UnsafeVmConfigurationError extends Error {
  constructor(message) {
    super(message);
    this.name = 'UnsafeVmConfigurationError';
  }
}

/**
 * Pure validator for guest VM startup commands and options.
 */
export function validateVmArgv(argv) {
  const fullCmd = Array.isArray(argv) ? argv.join(' ') : String(argv);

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

  for (const pattern of DISALLOWED_SOFTWARE_EMULATION_PATTERNS) {
    if (pattern.test(fullCmd)) {
      throw new UnsafeVmConfigurationError(
        'Security violation: software emulation (TCG) is forbidden; hardware acceleration is mandatory.',
      );
    }
  }

  const hasHardwareAccel =
    argv.includes('-enable-kvm') ||
    argv.some((arg) => /accel=(?:kvm|hvf)|-accel\s+(?:kvm|hvf)/.test(arg)) ||
    argv.some((arg) => /Virtualization\.framework|virtualization-framework/i.test(arg));

  if (!hasHardwareAccel) {
    throw new UnsafeVmConfigurationError(
      'Security violation: VM must be configured with hardware acceleration (KVM or HVF).',
    );
  }
}

test('rejects any host-path filesystem mounts and directory sharing options in VM argv', () => {
  const unsafeMountFlags = [
    '--mount hostpath:/host,target=/target',
    '--bind /home/student:/workspace',
    '-device virtio-9p-pci,fsdev=hshare',
    '-virtfs local,path=/tmp,mount_tag=hostshare,security_model=none',
    '-device virtio-fs-pci,queue-size=1024',
    '-device vhost-user-fs-pci',
    '--fsdev local,id=myid,path=/var',
    'VZDirectorySharing',
    'krun_add_disk_fs',
  ];

  const validBase = [
    'qemu-system-x86_64',
    '-enable-kvm',
    '-cpu',
    'host',
    '-m',
    '2048',
    '-kernel',
    '/opt/tpi/guest/vmlinuz-6.6.78',
    '-drive',
    'file=/opt/tpi/guest/rootfs.squashfs,if=virtio,format=raw,readonly=on',
    '-chardev',
    'socket,id=vsock0,path=/tmp/tpi-vm.sock,server=on,wait=off',
  ];

  for (const flag of unsafeMountFlags) {
    const tampered = [...validBase, flag];
    assert.throws(
      () => validateVmArgv(tampered),
      (err) => {
        assert(err instanceof UnsafeVmConfigurationError);
        assert.match(err.message, /forbidden host mount parameter/);
        return true;
      },
      `Should reject unsafe mount option: ${flag}`,
    );
  }
});

test('rejects host filesystem escaping and sensitive paths in sandboxed guest paths', () => {
  const forbiddenGuestPaths = [
    '/host/home/student/workspace',
    '/mnt/host/c/Users',
    '/var/run/docker.sock',
    '/dev/kmem',
    '/dev/mem',
    '/dev/port',
    '/etc/shadow',
    '/etc/sudoers',
    '/proc/kcore',
    '/sys/firmware/efi',
  ];

  for (const p of forbiddenGuestPaths) {
    assert.throws(
      () => validateSandboxedPath(p, 'testPath'),
      (err) => {
        assert(err instanceof PolicyViolationError);
        assert.equal(err.code, 'FORBIDDEN_PATH_ACCESS');
        return true;
      },
      `Should reject path: ${p}`,
    );
  }
});

test('rejects software emulation (TCG) and unaccelerated VM execution', () => {
  const validBase = [
    'qemu-system-x86_64',
    '-cpu',
    'host',
    '-m',
    '2048',
    '-kernel',
    '/opt/tpi/guest/vmlinuz-6.6.78',
    '-drive',
    'file=/opt/tpi/guest/rootfs.squashfs,if=virtio,format=raw,readonly=on',
    '-chardev',
    'socket,id=vsock0,path=/tmp/tpi-vm.sock,server=on,wait=off',
  ];

  // 1. TCG explicitly requested
  assert.throws(
    () => validateVmArgv([...validBase, '-accel', 'tcg']),
    /software emulation \(TCG\) is forbidden/,
  );

  // 2. Hardware acceleration omitted entirely
  assert.throws(
    () => validateVmArgv(validBase),
    /VM must be configured with hardware acceleration/,
  );
});

test('rejects TCP endpoints and network sockets in VM runtime options', () => {
  const unsafeEndpoints = [
    'tcp:127.0.0.1:4444',
    'tcp6:[::1]:9999',
    'localhost:8080',
    '0.0.0.0:1234',
    'telnet:127.0.0.1:2323',
    '--qmp tcp:localhost:4444',
  ];

  const validBase = [
    'qemu-system-x86_64',
    '-enable-kvm',
    '-cpu',
    'host',
    '-m',
    '2048',
    '-kernel',
    '/opt/tpi/guest/vmlinuz-6.6.78',
    '-drive',
    'file=/opt/tpi/guest/rootfs.squashfs,if=virtio,format=raw,readonly=on',
  ];

  for (const ep of unsafeEndpoints) {
    assert.throws(() => validateVmArgv([...validBase, ep]), /forbidden TCP endpoint/);
  }
});

test('rejects any network flags, NIC devices, or bridge options', () => {
  const unsafeNetworkArgs = [
    '-net nic,model=virtio',
    '-netdev user,id=net0,net=192.168.76.0/24',
    '-nic tap',
    '-device e1000',
    '-device virtio-net-pci',
    '-device rtl8139',
    'ip=10.0.2.15::10.0.2.2:255.255.255.0',
    'dhcp=1',
  ];

  const validBase = [
    'qemu-system-x86_64',
    '-enable-kvm',
    '-cpu',
    'host',
    '-m',
    '2048',
    '-kernel',
    '/opt/tpi/guest/vmlinuz-6.6.78',
    '-drive',
    'file=/opt/tpi/guest/rootfs.squashfs,if=virtio,format=raw,readonly=on',
    '-chardev',
    'socket,id=vsock0,path=/tmp/tpi-vm.sock,server=on,wait=off',
  ];

  for (const netArg of unsafeNetworkArgs) {
    assert.throws(() => validateVmArgv([...validBase, netArg]), /forbidden network parameter/);
  }
});

test('rejects privileged execution and secret leakage in runner landlock policy', () => {
  // 1. Root execution rejected
  assert.throws(
    () =>
      buildLandlockPolicy({
        workspacePath: '/guest/workspace',
        tmpPath: '/guest/tmp',
        uid: 0,
        gid: 0,
      }),
    (err) => err instanceof PolicyViolationError && err.code === 'PRIVILEGED_EXECUTION_DENIED',
  );

  // 2. Secret in environment rejected
  assert.throws(
    () =>
      buildLandlockPolicy({
        workspacePath: '/guest/workspace',
        tmpPath: '/guest/tmp',
        env: { GITHUB_TOKEN: 'ghp_secrettoken123456789' },
      }),
    (err) => err instanceof PolicyViolationError && err.code === 'SECRET_IN_ENV',
  );

  // 3. Network permission request rejected
  assert.throws(
    () =>
      buildLandlockPolicy({
        workspacePath: '/guest/workspace',
        tmpPath: '/guest/tmp',
        networkAllowed: true,
      }),
    (err) => err instanceof PolicyViolationError && err.code === 'NETWORK_NOT_PERMITTED',
  );
});
