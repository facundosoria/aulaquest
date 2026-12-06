import test from 'node:test';
import assert from 'node:assert/strict';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { mkdirSync, writeFileSync, rmSync } from 'node:fs';
import {
  parseJdkReleaseFile,
  inspectJdkDirectory,
  resolveStackJre,
  JreResolutionError,
} from './jre-resolver.mjs';

test('parseJdkReleaseFile extracts version, major version and implementor', () => {
  const tmpDir = join(tmpdir(), `tpi-release-test-${Date.now()}`);
  mkdirSync(tmpDir, { recursive: true });
  const releaseFile = join(tmpDir, 'release');

  try {
    writeFileSync(
      releaseFile,
      [
        'IMPLEMENTOR="Eclipse Adoptium"',
        'JAVA_VERSION="21.0.2"',
        'OS_ARCH="aarch64"',
        'OS_NAME="Linux"',
      ].join('\n'),
      'utf8',
    );

    const parsed = parseJdkReleaseFile(releaseFile);
    assert.equal(parsed.majorVersion, 21);
    assert.equal(parsed.javaVersion, '21.0.2');
    assert.equal(parsed.implementor, 'Eclipse Adoptium');
    assert.equal(parsed.osArch, 'aarch64');
  } finally {
    rmSync(tmpDir, { recursive: true, force: true });
  }
});

test('inspectJdkDirectory validates presence of java executable and release metadata', () => {
  const jdkDir = join(tmpdir(), `tpi-jdk-mock-${Date.now()}`);
  const binDir = join(jdkDir, 'bin');
  mkdirSync(binDir, { recursive: true });

  try {
    // Missing java binary -> null
    assert.equal(inspectJdkDirectory(jdkDir), null);

    // Create mock java binary
    writeFileSync(join(binDir, 'java'), '#!/bin/sh\nexit 0\n', { mode: 0o755 });
    writeFileSync(
      join(jdkDir, 'release'),
      'JAVA_VERSION="21.0.1"\nIMPLEMENTOR="Temurin"\n',
      'utf8',
    );

    const info = inspectJdkDirectory(jdkDir);
    assert(info !== null);
    assert.equal(info.majorVersion, 21);
    assert.equal(info.fullVersion, '21.0.1');
    assert.equal(info.implementor, 'Temurin');
  } finally {
    rmSync(jdkDir, { recursive: true, force: true });
  }
});

test('resolveStackJre finds Temurin 21 in standard opt/java/openjdk stack directory', () => {
  const toolchainRoot = join(tmpdir(), `tpi-toolchain-root-${Date.now()}`);
  const openJdkDir = join(toolchainRoot, 'opt/java/openjdk');
  mkdirSync(join(openJdkDir, 'bin'), { recursive: true });

  try {
    writeFileSync(join(openJdkDir, 'bin/java'), '#!/bin/sh\nexit 0\n', { mode: 0o755 });
    writeFileSync(
      join(openJdkDir, 'release'),
      'JAVA_VERSION="21.0.2"\nIMPLEMENTOR="Eclipse Adoptium"\n',
      'utf8',
    );

    const resolved = resolveStackJre({ toolchainRoot });
    assert.equal(resolved.majorVersion, 21);
    assert.equal(resolved.fullVersion, '21.0.2');
    assert.equal(resolved.implementor, 'Eclipse Adoptium');
    assert.equal(resolved.suppliedBy, 'stack');
    assert(resolved.javaBin.endsWith('/opt/java/openjdk/bin/java'));
  } finally {
    rmSync(toolchainRoot, { recursive: true, force: true });
  }
});

test('resolveStackJre rejects stack JRE with version < 17 as incompatible with JDT LS', () => {
  const toolchainRoot = join(tmpdir(), `tpi-toolchain-old-${Date.now()}`);
  const openJdkDir = join(toolchainRoot, 'opt/java/openjdk');
  mkdirSync(join(openJdkDir, 'bin'), { recursive: true });

  try {
    writeFileSync(join(openJdkDir, 'bin/java'), '#!/bin/sh\nexit 0\n', { mode: 0o755 });
    writeFileSync(
      join(openJdkDir, 'release'),
      'JAVA_VERSION="11.0.18"\nIMPLEMENTOR="Temurin"\n',
      'utf8',
    );

    assert.throws(
      () => resolveStackJre({ toolchainRoot }),
      (err) => {
        assert(err instanceof JreResolutionError);
        assert.equal(err.code, 'INCOMPATIBLE_JRE_VERSION');
        assert.match(err.message, /requires Java >= 17/);
        return true;
      },
    );
  } finally {
    rmSync(toolchainRoot, { recursive: true, force: true });
  }
});

test('resolveStackJre throws NO_STACK_JRE_FOUND if stack contains no Java installation', () => {
  const toolchainRoot = join(tmpdir(), `tpi-toolchain-empty-${Date.now()}`);
  mkdirSync(toolchainRoot, { recursive: true });

  try {
    assert.throws(
      () => resolveStackJre({ toolchainRoot }),
      (err) => {
        assert(err instanceof JreResolutionError);
        assert.equal(err.code, 'NO_STACK_JRE_FOUND');
        return true;
      },
    );
  } finally {
    rmSync(toolchainRoot, { recursive: true, force: true });
  }
});
