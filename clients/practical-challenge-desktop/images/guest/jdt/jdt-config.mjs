import { existsSync, readdirSync } from 'node:fs';
import { join, resolve } from 'node:path';

/**
 * Generates launch metadata and JVM arguments for Eclipse JDT Language Server
 * using the stack-supplied JRE.
 */

export class JdtConfigError extends Error {
  /**
   * @param {string} code
   * @param {string} message
   * @param {object} [details]
   */
  constructor(code, message, details = {}) {
    super(message);
    this.name = 'JdtConfigError';
    this.code = code;
    this.details = details;
  }
}

/**
 * Finds the Equinox launcher jar in JDT LS plugins directory.
 *
 * @param {string} pluginsDir
 * @returns {string} Absolute path to launcher jar
 */
export function findEquinoxLauncherJar(pluginsDir) {
  if (!existsSync(pluginsDir)) {
    throw new JdtConfigError(
      'PLUGINS_DIR_NOT_FOUND',
      `JDT LS plugins directory "${pluginsDir}" does not exist`,
    );
  }

  const entries = readdirSync(pluginsDir);
  const launcherJar = entries.find(
    (e) => e.startsWith('org.eclipse.equinox.launcher_') && e.endsWith('.jar'),
  );

  if (!launcherJar) {
    throw new JdtConfigError(
      'LAUNCHER_JAR_NOT_FOUND',
      `Could not locate org.eclipse.equinox.launcher_*.jar in "${pluginsDir}"`,
    );
  }

  return join(pluginsDir, launcherJar);
}

/**
 * Resolves the OSGi configuration folder based on target operating system.
 *
 * @param {string} jdtInstallDir
 * @param {'linux' | 'mac' | 'win'} [os]
 * @returns {string}
 */
export function resolveOsgiConfigDir(jdtInstallDir, os = 'linux') {
  const osFolderMap = {
    linux: 'config_linux',
    mac: 'config_mac',
    darwin: 'config_mac',
    win: 'config_win',
    win32: 'config_win',
  };

  const targetFolder = osFolderMap[os] || 'config_linux';
  return join(jdtInstallDir, targetFolder);
}

/**
 * Builds complete JDT LS launch command, JVM flags, and execution metadata.
 *
 * @param {object} params
 * @param {object} params.stackJre Result from resolveStackJre()
 * @param {string} params.jdtInstallDir Path to Eclipse JDT LS distribution
 * @param {string} params.workspaceDir Attempt project workspace directory (e.g. /workspace)
 * @param {string} [params.dataDir] Path to JDT LS persistent data/cache directory
 * @param {string} [params.targetOs] 'linux' | 'mac' | 'win'
 * @param {{ minHeapMb?: number, maxHeapMb?: number }} [params.heap]
 * @param {Record<string, string>} [params.extraSystemProperties]
 */
export function buildJdtLaunchMetadata(params) {
  if (!params.stackJre || !params.stackJre.javaBin) {
    throw new JdtConfigError(
      'MISSING_STACK_JRE',
      'A valid stackJre object is required to build launch metadata',
    );
  }

  const jdtRoot = resolve(params.jdtInstallDir);
  const workspaceDir = resolve(params.workspaceDir);
  const dataDir = params.dataDir ? resolve(params.dataDir) : join(workspaceDir, '.jdt-workspace');

  const pluginsDir = join(jdtRoot, 'plugins');
  const launcherJar = findEquinoxLauncherJar(pluginsDir);
  const configDir = resolveOsgiConfigDir(jdtRoot, params.targetOs || 'linux');

  const minHeap = params.heap?.minHeapMb ?? 128;
  const maxHeap = params.heap?.maxHeapMb ?? 1024;

  const jvmArgs = [
    `-Xms${minHeap}m`,
    `-Xmx${maxHeap}m`,
    '-noverify',
    '-Declipse.application=org.eclipse.jdt.ls.core.id1',
    '-Dosgi.bundles.defaultStartLevel=4',
    '-Declipse.product=org.eclipse.jdt.ls.core.product',
    '-Dlog.level=ALL',
    // JVM modularity opens for Java 17+
    '--add-modules=ALL-SYSTEM',
    '--add-opens',
    'java.base/java.util=ALL-UNNAMED',
    '--add-opens',
    'java.base/java.lang=ALL-UNNAMED',
    // Target compliance matching the stack JDK version
    `-Dorg.eclipse.jdt.core.compiler.compliance=${params.stackJre.majorVersion}`,
    `-Dorg.eclipse.jdt.core.compiler.source=${params.stackJre.majorVersion}`,
    `-Dorg.eclipse.jdt.core.compiler.codegen.targetPlatform=${params.stackJre.majorVersion}`,
    // OSGi launcher and config
    '-jar',
    launcherJar,
    '-configuration',
    configDir,
    '-data',
    dataDir,
  ];

  if (params.extraSystemProperties) {
    for (const [k, v] of Object.entries(params.extraSystemProperties)) {
      jvmArgs.push(`-D${k}=${v}`);
    }
  }

  const fullCommand = [params.stackJre.javaBin, ...jvmArgs];

  return {
    javaExecutable: params.stackJre.javaBin,
    javaHome: params.stackJre.javaHome,
    javaVersion: params.stackJre.majorVersion,
    fullJavaVersion: params.stackJre.fullVersion,
    jreSuppliedBy: 'stack',
    launcherJar,
    configDir,
    workspaceDir,
    dataDir,
    jvmArgs,
    fullCommand,
    env: {
      JAVA_HOME: params.stackJre.javaHome,
      PATH: `${join(params.stackJre.javaHome, 'bin')}:/usr/local/bin:/usr/bin:/bin`,
      WORKSPACE_DIR: workspaceDir,
    },
    lspCapabilities: {
      completion: true,
      hover: true,
      definition: true,
      formatting: true,
      diagnostics: true,
    },
  };
}
