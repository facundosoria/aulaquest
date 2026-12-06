#!/usr/bin/env node
/**
 * Kernel Config Security Invariant Validator (Fail-Closed)
 *
 * Verifies that a Linux kernel .config file complies strictly with:
 * 1. NO-NIC policy (no Ethernet, virtio-net, tun/tap, wlan, ppp, usb-net drivers).
 * 2. dm-verity and block integrity support.
 * 3. Guest process sandboxing (Landlock, seccomp, namespaces, cgroups).
 * 4. Single-channel host-guest transport (vsock, unix domain sockets).
 *
 * Exits with status 0 on compliance, 1 on any violation.
 */

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));

export function parseKconfig(content) {
  const settings = new Map();
  const lines = content.split('\n');

  for (const line of lines) {
    const trimmed = line.trim();
    if (!trimmed) continue;

    // Matches "# CONFIG_FOO is not set"
    const notSetMatch = trimmed.match(/^#\s+(CONFIG_[A-Za-z0-9_]+)\s+is not set/);
    if (notSetMatch) {
      settings.set(notSetMatch[1], 'n');
      continue;
    }

    // Matches "CONFIG_FOO=y" or "CONFIG_FOO=m" or "CONFIG_FOO=123" or "CONFIG_FOO="val""
    const setMatch = trimmed.match(/^(CONFIG_[A-Za-z0-9_]+)=(.*)$/);
    if (setMatch) {
      settings.set(setMatch[1], setMatch[2]);
      continue;
    }
  }

  return settings;
}

export function validateKernelConfig(configContent, specPath = null) {
  const resolvedSpecPath = specPath || path.join(__dirname, 'kernel-spec.json');
  const spec = JSON.parse(fs.readFileSync(resolvedSpecPath, 'utf8'));
  const settings = parseKconfig(configContent);
  const violations = [];

  const { no_nic, rootfs_integrity, sandboxing_and_isolation } = spec.security_invariants;

  // 1. Verify forbidden no-NIC configurations
  for (const forbidden of no_nic.forbidden_kconfig) {
    const val = settings.get(forbidden);
    if (val && val !== 'n') {
      violations.push(
        `VIOLATION [NO-NIC]: Forbidden network option ${forbidden}=${val} is enabled! Must be disabled.`,
      );
    }
  }

  // 2. Verify required channel configurations
  for (const required of no_nic.required_kconfig) {
    const val = settings.get(required);
    if (!val || val === 'n') {
      violations.push(
        `VIOLATION [CHANNEL]: Required single-channel option ${required} is missing or disabled!`,
      );
    }
  }

  // 3. Verify dm-verity and rootfs integrity
  for (const required of rootfs_integrity.required_kconfig) {
    const val = settings.get(required);
    if (!val || val === 'n') {
      violations.push(
        `VIOLATION [INTEGRITY]: Required dm-verity/storage option ${required} is missing or disabled!`,
      );
    }
  }

  // 4. Verify process sandboxing and isolation
  for (const required of sandboxing_and_isolation.required_kconfig) {
    const val = settings.get(required);
    if (!val || val === 'n') {
      violations.push(
        `VIOLATION [SANDBOX]: Required sandboxing option ${required} is missing or disabled!`,
      );
    }
  }

  return {
    valid: violations.length === 0,
    violations,
  };
}

function main() {
  const targetConfig = process.argv[2] || path.join(__dirname, 'microvm-x86_64.config');
  if (!fs.existsSync(targetConfig)) {
    console.error(`[ERROR] Kernel config file not found: ${targetConfig}`);
    process.exit(1);
  }

  const content = fs.readFileSync(targetConfig, 'utf8');
  const result = validateKernelConfig(content);

  if (!result.valid) {
    console.error(
      `[FAIL-CLOSED] Kernel config validation failed with ${result.violations.length} violations:`,
    );
    for (const v of result.violations) {
      console.error(`  - ${v}`);
    }
    process.exit(1);
  }

  console.log(
    `[PASS] Kernel config ${path.basename(targetConfig)} satisfies all security invariants (no-NIC, dm-verity, sandboxing).`,
  );
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  main();
}
