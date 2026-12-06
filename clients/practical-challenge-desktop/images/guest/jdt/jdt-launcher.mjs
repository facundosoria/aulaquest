import { resolveStackJre } from './jre-resolver.mjs';
import { buildJdtLaunchMetadata } from './jdt-config.mjs';
import { validateClientLspRequest, filterLspResponse } from './lsp-relay.mjs';

/**
 * High-level coordinator for Eclipse JDT Language Server in the microVM guest.
 * Enforces dynamic JRE resolution from the session stack rather than fixed guest OS Java.
 */

export class JdtLauncherError extends Error {
  /**
   * @param {string} code
   * @param {string} message
   * @param {object} [details]
   */
  constructor(code, message, details = {}) {
    super(message);
    this.name = 'JdtLauncherError';
    this.code = code;
    this.details = details;
  }
}

/**
 * Prepares the complete launch configuration for JDT LS by resolving the JDK
 * from the session stack toolchain image.
 *
 * @param {object} options
 * @param {string} options.toolchainRoot Path to stack toolchain rootfs
 * @param {string} [options.customJavaHome] Optional explicit JAVA_HOME inside toolchain
 * @param {string} options.jdtInstallDir Path to JDT LS installation
 * @param {string} options.workspaceDir Student attempt workspace
 * @param {string} [options.dataDir] JDT LS data cache dir
 * @param {string} [options.targetOs] 'linux' | 'mac' | 'win'
 * @param {{ minHeapMb?: number, maxHeapMb?: number }} [options.heap]
 * @returns {object} Launch specification with command, JVM args, and JRE metadata
 */
export function prepareJdtServerLaunch(options) {
  if (!options.toolchainRoot) {
    throw new JdtLauncherError(
      'TOOLCHAIN_ROOT_REQUIRED',
      'toolchainRoot is required to resolve stack JRE',
    );
  }

  // 1. Resolve JDK from the stack
  const stackJre = resolveStackJre({
    toolchainRoot: options.toolchainRoot,
    customJavaHome: options.customJavaHome,
  });

  // 2. Build launch metadata and JVM flags
  const metadata = buildJdtLaunchMetadata({
    stackJre,
    jdtInstallDir: options.jdtInstallDir,
    workspaceDir: options.workspaceDir,
    dataDir: options.dataDir,
    targetOs: options.targetOs || (process.platform === 'darwin' ? 'mac' : 'linux'),
    heap: options.heap,
  });

  return {
    ...metadata,
    ready: true,
  };
}

/**
 * Creates an LSP message processor that validates client requests against the
 * restricted allowlist and sanitizes server responses.
 */
export function createLspFilterProcessor() {
  return {
    processIncomingRequest(requestFrame) {
      return validateClientLspRequest(requestFrame);
    },
    processOutgoingResponse(responseFrame) {
      return filterLspResponse(responseFrame);
    },
  };
}
