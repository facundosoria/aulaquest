import test from 'node:test';
import assert from 'node:assert/strict';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { mkdirSync, writeFileSync, rmSync } from 'node:fs';
import {
  findEquinoxLauncherJar,
  resolveOsgiConfigDir,
  buildJdtLaunchMetadata,
  JdtConfigError,
} from './jdt-config.mjs';
import { prepareJdtServerLaunch } from './jdt-launcher.mjs';

test('findEquinoxLauncherJar discovers launcher jar and throws when absent', () => {
  const pluginsDir = join(tmpdir(), `tpi-plugins-${Date.now()}`);
  mkdirSync(pluginsDir, { recursive: true });

  try {
    assert.throws(
      () => findEquinoxLauncherJar(pluginsDir),
      (err) => err instanceof JdtConfigError && err.code === 'LAUNCHER_JAR_NOT_FOUND',
    );

    const jarPath = join(pluginsDir, 'org.eclipse.equinox.launcher_1.6.400.v20210924-0641.jar');
    writeFileSync(jarPath, 'mock jar content');

    const found = findEquinoxLauncherJar(pluginsDir);
    assert.equal(found, jarPath);
  } finally {
    rmSync(pluginsDir, { recursive: true, force: true });
  }
});

test('resolveOsgiConfigDir maps platform correctly', () => {
  const root = '/opt/jdt-ls';
  assert.equal(resolveOsgiConfigDir(root, 'linux'), '/opt/jdt-ls/config_linux');
  assert.equal(resolveOsgiConfigDir(root, 'mac'), '/opt/jdt-ls/config_mac');
  assert.equal(resolveOsgiConfigDir(root, 'win'), '/opt/jdt-ls/config_win');
});

test('buildJdtLaunchMetadata constructs valid launch command with stack JRE and Java 21 compliance', () => {
  const testRoot = join(tmpdir(), `tpi-jdt-test-${Date.now()}`);
  const jdtInstall = join(testRoot, 'jdt');
  const plugins = join(jdtInstall, 'plugins');
  const workspace = join(testRoot, 'workspace');

  mkdirSync(plugins, { recursive: true });
  mkdirSync(workspace, { recursive: true });

  const launcherJar = join(plugins, 'org.eclipse.equinox.launcher_1.6.400.jar');
  writeFileSync(launcherJar, 'mock');

  try {
    const stackJre = {
      javaBin: '/toolchains/maven/opt/java/openjdk/bin/java',
      javaHome: '/toolchains/maven/opt/java/openjdk',
      majorVersion: 21,
      fullVersion: '21.0.2',
      implementor: 'Eclipse Adoptium',
      suppliedBy: 'stack',
    };

    const metadata = buildJdtLaunchMetadata({
      stackJre,
      jdtInstallDir: jdtInstall,
      workspaceDir: workspace,
      targetOs: 'linux',
      heap: { minHeapMb: 256, maxHeapMb: 1024 },
    });

    assert.equal(metadata.javaExecutable, stackJre.javaBin);
    assert.equal(metadata.javaVersion, 21);
    assert.equal(metadata.jreSuppliedBy, 'stack');
    assert.equal(metadata.launcherJar, launcherJar);
    assert.equal(metadata.workspaceDir, workspace);

    // Validate JVM arguments
    assert(metadata.jvmArgs.includes('-Xms256m'));
    assert(metadata.jvmArgs.includes('-Xmx1024m'));
    assert(metadata.jvmArgs.includes('--add-modules=ALL-SYSTEM'));
    assert(metadata.jvmArgs.includes('-Declipse.application=org.eclipse.jdt.ls.core.id1'));
    assert(metadata.jvmArgs.includes('-Dorg.eclipse.jdt.core.compiler.compliance=21'));
    assert(metadata.jvmArgs.includes('-jar'));
    assert(metadata.jvmArgs.includes(launcherJar));

    // Full command first element must be stack java binary
    assert.equal(metadata.fullCommand[0], stackJre.javaBin);
  } finally {
    rmSync(testRoot, { recursive: true, force: true });
  }
});

test('prepareJdtServerLaunch integrates stack JRE resolution and metadata generation', () => {
  const testRoot = join(tmpdir(), `tpi-prepare-test-${Date.now()}`);
  const toolchainRoot = join(testRoot, 'toolchain');
  const openJdkDir = join(toolchainRoot, 'opt/java/openjdk');
  const jdtInstall = join(testRoot, 'jdt');
  const plugins = join(jdtInstall, 'plugins');
  const workspace = join(testRoot, 'workspace');

  mkdirSync(join(openJdkDir, 'bin'), { recursive: true });
  mkdirSync(plugins, { recursive: true });
  mkdirSync(workspace, { recursive: true });

  writeFileSync(join(openJdkDir, 'bin/java'), '#!/bin/sh\nexit 0\n', { mode: 0o755 });
  writeFileSync(
    join(openJdkDir, 'release'),
    'JAVA_VERSION="21.0.2"\nIMPLEMENTOR="Temurin"\n',
    'utf8',
  );
  writeFileSync(join(plugins, 'org.eclipse.equinox.launcher_1.6.0.jar'), 'jar');

  try {
    const launchSpec = prepareJdtServerLaunch({
      toolchainRoot,
      jdtInstallDir: jdtInstall,
      workspaceDir: workspace,
      targetOs: 'linux',
    });

    assert.equal(launchSpec.ready, true);
    assert.equal(launchSpec.javaVersion, 21);
    assert.equal(launchSpec.jreSuppliedBy, 'stack');
    assert(launchSpec.javaExecutable.includes('opt/java/openjdk/bin/java'));
  } finally {
    rmSync(testRoot, { recursive: true, force: true });
  }
});
