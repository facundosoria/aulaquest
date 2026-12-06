import test from 'node:test';
import assert from 'node:assert/strict';
import {
  validateResourceLimits,
  computeCgroupsV2Config,
  toOciLinuxResources,
  applyCgroupsV2Limits,
  CgroupsError,
} from './cgroups-limiter.mjs';
import {
  buildLandlockPolicy,
  validateBindTcpPorts,
  validateSandboxedPath,
  validateEnvironment,
  evaluateLandlockAccess,
  PolicyViolationError,
} from './landlock-policy.mjs';

test('validateResourceLimits accepts valid stack limits', () => {
  const limits = { cpus: 2, memoryMb: 512, pids: 64, timeoutSec: 120 };
  assert.equal(validateResourceLimits(limits), true);
});

test('validateResourceLimits rejects negative or non-integer memory and pids', () => {
  assert.throws(
    () => validateResourceLimits({ cpus: 0, memoryMb: 512, pids: 64 }),
    (err) => err instanceof CgroupsError && err.code === 'INVALID_CPU_LIMIT',
  );

  assert.throws(
    () => validateResourceLimits({ cpus: 1, memoryMb: -10, pids: 64 }),
    (err) => err instanceof CgroupsError && err.code === 'INVALID_MEMORY_LIMIT',
  );

  assert.throws(
    () => validateResourceLimits({ cpus: 1, memoryMb: 512, pids: 0 }),
    (err) => err instanceof CgroupsError && err.code === 'INVALID_PIDS_LIMIT',
  );

  assert.throws(
    () => validateResourceLimits({ cpus: 1, memoryMb: 512, pids: 64, timeoutSec: -5 }),
    (err) => err instanceof CgroupsError && err.code === 'INVALID_TIMEOUT_LIMIT',
  );
});

test('computeCgroupsV2Config calculates correct quota, period, and bytes', () => {
  const cfg = computeCgroupsV2Config({ cpus: 1.5, memoryMb: 1024, pids: 100 });
  assert.equal(cfg.cpu.period, 100_000);
  assert.equal(cfg.cpu.quota, 150_000);
  assert.equal(cfg.cpu.max, '150000 100000');
  assert.equal(cfg.memory.max, 1024 * 1024 * 1024);
  assert.equal(cfg.memory.high, Math.floor(1024 * 1024 * 1024 * 0.9));
  assert.equal(cfg.pids.max, 100);
});

test('toOciLinuxResources translates limits for OCI bundle spec', () => {
  const oci = toOciLinuxResources({ cpus: 2, memoryMb: 256, pids: 50 });
  assert.deepEqual(oci, {
    cpu: { quota: 200_000, period: 100_000 },
    memory: { limit: 256 * 1024 * 1024 },
    pids: { limit: 50 },
  });
});

test('applyCgroupsV2Limits operates in safe double mode when not on native Linux', () => {
  const cfg = computeCgroupsV2Config({ cpus: 1, memoryMb: 512, pids: 50 });
  const result = applyCgroupsV2Limits('/sys/fs/cgroup/tpi-test', cfg, { isSafeDouble: true });
  assert.equal(result.applied, true);
  assert.equal(result.safeDouble, true);
});

test('validateSandboxedPath prohibits host mounts and kernel device paths', () => {
  assert.throws(
    () => validateSandboxedPath('/host/etc/passwd'),
    (err) => err instanceof PolicyViolationError && err.code === 'FORBIDDEN_PATH_ACCESS',
  );

  assert.throws(
    () => validateSandboxedPath('/var/run/docker.sock'),
    (err) => err instanceof PolicyViolationError && err.code === 'FORBIDDEN_PATH_ACCESS',
  );

  assert.throws(
    () => validateSandboxedPath('/dev/kmem'),
    (err) => err instanceof PolicyViolationError && err.code === 'FORBIDDEN_PATH_ACCESS',
  );

  assert.throws(
    () => validateSandboxedPath('/etc/shadow'),
    (err) => err instanceof PolicyViolationError && err.code === 'FORBIDDEN_PATH_ACCESS',
  );
});

test('validateEnvironment rejects secrets per CON-400', () => {
  assert.throws(
    () => validateEnvironment({ API_KEY: 'secret-val' }),
    (err) => err instanceof PolicyViolationError && err.code === 'SECRET_IN_ENV',
  );

  assert.throws(
    () => validateEnvironment({ DB_PASSWORD: 'password123' }),
    (err) => err instanceof PolicyViolationError && err.code === 'SECRET_IN_ENV',
  );

  assert.equal(validateEnvironment({ RUN_MODE: 'test', JAVA_HOME: '/opt/java' }), true);
});

test('buildLandlockPolicy enforces guest no-NIC and non-root execution', () => {
  // Network request must be rejected
  assert.throws(
    () =>
      buildLandlockPolicy({
        workspacePath: '/tmp/workspace',
        tmpPath: '/tmp/tpi-scratch',
        networkAllowed: true,
      }),
    (err) => err instanceof PolicyViolationError && err.code === 'NETWORK_NOT_PERMITTED',
  );

  // Root execution must be rejected
  assert.throws(
    () =>
      buildLandlockPolicy({
        workspacePath: '/tmp/workspace',
        tmpPath: '/tmp/tpi-scratch',
        uid: 0,
      }),
    (err) => err instanceof PolicyViolationError && err.code === 'PRIVILEGED_EXECUTION_DENIED',
  );

  const policy = buildLandlockPolicy({
    workspacePath: '/tmp/workspace',
    tmpPath: '/tmp/tpi-scratch',
    readOnlyPaths: ['/toolchains/maven'],
    uid: 1001,
    gid: 1000,
  });

  assert.equal(policy.sandboxing, 'landlock');
  assert.equal(policy.noHostMounts, true);
  assert.equal(policy.network.enabled, false);
  assert.equal(policy.user.uid, 1001);

  // Evaluate access
  assert.equal(evaluateLandlockAccess(policy, '/tmp/workspace/src/App.java', 'rw'), true);
  assert.equal(evaluateLandlockAccess(policy, '/toolchains/maven/bin/mvn', 'ro'), true);
  assert.equal(evaluateLandlockAccess(policy, '/toolchains/maven/bin/mvn', 'rw'), false);
  assert.equal(evaluateLandlockAccess(policy, '/var/log/messages', 'rw'), false);
});

test('default policy binds no TCP port: build and test profiles stay without network rules', () => {
  const policy = buildLandlockPolicy({
    workspacePath: '/tmp/workspace',
    tmpPath: '/tmp/tpi-scratch',
  });

  assert.equal(policy.network.bindTcp, false);
  assert.deepEqual(policy.network.bindTcpPorts, []);
  assert.equal(policy.network.connectTcp, false);
});

test('server profile policy grants bind only on the declared ports', () => {
  const policy = buildLandlockPolicy({
    workspacePath: '/tmp/workspace',
    tmpPath: '/tmp/tpi-scratch',
    bindTcpPorts: [5173, 4200],
  });

  assert.equal(policy.network.bindTcp, true);
  assert.deepEqual(policy.network.bindTcpPorts, [5173, 4200]);
  assert.equal(policy.network.connectTcp, false);
  assert.equal(policy.network.enabled, false);
});

test('server profile rejects ports outside 1024..65535, duplicates and more than 8 ports', () => {
  const base = { workspacePath: '/tmp/workspace', tmpPath: '/tmp/tpi-scratch' };
  for (const bindTcpPorts of [
    [80],
    [65536],
    [3000.5],
    [3000, 3000],
    Array.from({ length: 9 }, (_, i) => 3000 + i),
  ]) {
    assert.throws(
      () => buildLandlockPolicy({ ...base, bindTcpPorts }),
      (err) => err instanceof PolicyViolationError && err.code === 'BIND_PORT_INVALID',
    );
  }
});

test('validateBindTcpPorts returns a copy of an accepted port list', () => {
  const ports = [1024, 65535];
  const accepted = validateBindTcpPorts(ports);
  assert.deepEqual(accepted, ports);
  assert.notEqual(accepted, ports);
});
