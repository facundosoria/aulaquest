import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { parseKconfig, validateKernelConfig } from '../../kernel/check-kconfig.mjs';

const ROOT_DIR = process.cwd();
const SPEC_PATH = join(ROOT_DIR, 'images/guest/kernel/kernel-spec.json');
const X86_CONFIG_PATH = join(ROOT_DIR, 'images/guest/kernel/microvm-x86_64.config');
const AARCH64_CONFIG_PATH = join(ROOT_DIR, 'images/guest/kernel/microvm-aarch64.config');

test('existing x86_64 kernel config strictly satisfies no-NIC invariants and passes check-kconfig', () => {
  const content = readFileSync(X86_CONFIG_PATH, 'utf8');
  const result = validateKernelConfig(content, SPEC_PATH);
  assert.equal(result.valid, true, `x86_64 config had violations: ${result.violations.join('; ')}`);
  assert.equal(result.violations.length, 0);
});

test('existing aarch64 kernel config strictly satisfies no-NIC invariants and passes check-kconfig', () => {
  const content = readFileSync(AARCH64_CONFIG_PATH, 'utf8');
  const result = validateKernelConfig(content, SPEC_PATH);
  assert.equal(
    result.valid,
    true,
    `aarch64 config had violations: ${result.violations.join('; ')}`,
  );
  assert.equal(result.violations.length, 0);

  const settings = parseKconfig(content);
  assert.equal(settings.get('CONFIG_CGROUP_SCHED'), 'y');
  assert.equal(settings.get('CONFIG_FAIR_GROUP_SCHED'), 'y');
  assert.equal(settings.get('CONFIG_CFS_BANDWIDTH'), 'y');
  assert.equal(settings.get('CONFIG_SECURITY_YAMA'), 'y');
});

test('loopback TCP is enabled without network devices and init raises only lo', () => {
  for (const configPath of [X86_CONFIG_PATH, AARCH64_CONFIG_PATH]) {
    const settings = parseKconfig(readFileSync(configPath, 'utf8'));
    assert.equal(settings.get('CONFIG_NET'), 'y');
    assert.equal(settings.get('CONFIG_INET'), 'y');
    assert.equal(settings.get('CONFIG_NETDEVICES'), 'n');
    assert.equal(settings.get('CONFIG_IPV6'), 'n');
    assert.equal(settings.get('CONFIG_NETFILTER'), 'n');
    assert.equal(settings.get('CONFIG_IP_ADVANCED_ROUTER'), 'n');
  }
  const init = readFileSync(join(ROOT_DIR, 'images/guest/build/init'), 'utf8');
  assert.match(init, /ip link set lo up \|\| halt_closed/);
  assert.match(init, /sysctl -w net\.ipv4\.ip_forward=0/);
});

test('kernel config validator fails closed when any forbidden network option is enabled', () => {
  const baseContent = readFileSync(X86_CONFIG_PATH, 'utf8');
  const spec = JSON.parse(readFileSync(SPEC_PATH, 'utf8'));
  const forbiddenOptions = spec.security_invariants.no_nic.forbidden_kconfig;

  for (const forbidden of forbiddenOptions) {
    // Inject enabled forbidden option into valid config
    const tampered = `${baseContent}\n${forbidden}=y\n`;
    const result = validateKernelConfig(tampered, SPEC_PATH);
    assert.equal(result.valid, false, `Expected failure when ${forbidden}=y`);
    assert.ok(
      result.violations.some((v) => v.includes(forbidden)),
      `Violation message should mention forbidden option ${forbidden}`,
    );
  }
});

test('kernel config validator fails closed when forbidden option is compiled as module (=m)', () => {
  const baseContent = readFileSync(X86_CONFIG_PATH, 'utf8');
  const tampered = `${baseContent}\nCONFIG_VIRTIO_NET=m\n`;
  const result = validateKernelConfig(tampered, SPEC_PATH);
  assert.equal(result.valid, false);
  assert.ok(result.violations.some((v) => v.includes('CONFIG_VIRTIO_NET')));
});

test('kernel config validator fails closed when required vsock single-channel transport is missing or disabled', () => {
  const baseContent = readFileSync(X86_CONFIG_PATH, 'utf8');
  const spec = JSON.parse(readFileSync(SPEC_PATH, 'utf8'));
  const requiredChannelOptions = spec.security_invariants.no_nic.required_kconfig;

  for (const required of requiredChannelOptions) {
    // Replace required option with disabled "=n"
    const regex = new RegExp(`^${required}=.*$`, 'm');
    const tampered = baseContent.replace(regex, `# ${required} is not set`);
    const result = validateKernelConfig(tampered, SPEC_PATH);
    assert.equal(
      result.valid,
      false,
      `Expected failure when required channel option ${required} is not set`,
    );
    assert.ok(
      result.violations.some((v) => v.includes(required)),
      `Violation message should mention missing required channel option ${required}`,
    );
  }
});

test('kernel config validator fails closed on empty or unparseable input', () => {
  const resultEmpty = validateKernelConfig('', SPEC_PATH);
  assert.equal(resultEmpty.valid, false);
  assert.ok(resultEmpty.violations.length > 0);

  const resultGarbage = validateKernelConfig('FOO BAR BAZ\nINVALID', SPEC_PATH);
  assert.equal(resultGarbage.valid, false);
  assert.ok(resultGarbage.violations.length > 0);
});
