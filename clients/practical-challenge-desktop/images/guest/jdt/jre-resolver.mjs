import { existsSync, readFileSync, readdirSync, statSync } from 'node:fs';
import { join, resolve } from 'node:path';

/**
 * Resolves the Java Runtime Environment (JRE/JDK) supplied dynamically by the session stack
 * toolchain image (e.g. maven:3.9-eclipse-temurin-21), rather than relying on a fixed guest
 * base image Java version.
 *
 * Implements Stage 1 architecture specification (PLAN-EJECUCION-MICROVM.md §4.0, §7 and line 183):
 * "La versión de Java la fija el stack (el de ejemplo usa maven:3.9-eclipse-temurin-21), no la imagen:
 * JDT LS debe resolver el proyecto con el JDK de la imagen del stack".
 */

export class JreResolutionError extends Error {
  /**
   * @param {string} code
   * @param {string} message
   * @param {object} [details]
   */
  constructor(code, message, details = {}) {
    super(message);
    this.name = 'JreResolutionError';
    this.code = code;
    this.details = details;
  }
}

/** Minimum Java major version required by Eclipse JDT Language Server */
export const MINIMUM_JDT_JAVA_VERSION = 17;

/**
 * Standard relative candidate directories where JDK installations reside inside OCI stack images.
 */
const STACK_JDK_CANDIDATE_PATHS = [
  'opt/java/openjdk', // Eclipse Temurin / Adoptium standard
  'usr/lib/jvm/default-jvm',
  'usr/local/openjdk-21',
  'usr/local/openjdk-17',
  'usr/lib/jvm/java-21-openjdk',
  'usr/lib/jvm/java-17-openjdk',
  'usr/lib/jvm/temurin-21-jdk',
  'usr/lib/jvm/temurin-17-jdk',
];

/**
 * Parses a standard JDK `release` file.
 *
 * @param {string} releaseFilePath
 * @returns {{ javaVersion?: string, majorVersion?: number, implementor?: string, osArch?: string }}
 */
export function parseJdkReleaseFile(releaseFilePath) {
  if (!existsSync(releaseFilePath)) {
    return {};
  }

  const content = readFileSync(releaseFilePath, 'utf8');
  const metadata = {};

  for (const line of content.split('\n')) {
    const trimmed = line.trim();
    if (!trimmed || trimmed.startsWith('#')) continue;

    const eqIdx = trimmed.indexOf('=');
    if (eqIdx === -1) continue;

    const key = trimmed.slice(0, eqIdx).trim();
    let val = trimmed.slice(eqIdx + 1).trim();

    if (val.startsWith('"') && val.endsWith('"')) {
      val = val.slice(1, -1);
    }

    if (key === 'JAVA_VERSION') {
      metadata.javaVersion = val;
      const majorMatch = /^(\d+)/.exec(val);
      if (majorMatch) {
        metadata.majorVersion = parseInt(majorMatch[1], 10);
      }
    } else if (key === 'IMPLEMENTOR') {
      metadata.implementor = val;
    } else if (key === 'OS_ARCH') {
      metadata.osArch = val;
    }
  }

  return metadata;
}

/**
 * Inspects a JDK directory and verifies that it contains a valid java executable.
 *
 * @param {string} jdkHome
 * @returns {{ javaHome: string, javaBin: string, majorVersion: number, fullVersion: string, implementor: string } | null}
 */
export function inspectJdkDirectory(jdkHome) {
  const javaBin = join(jdkHome, 'bin', 'java');
  if (!existsSync(javaBin)) {
    return null;
  }

  const releasePath = join(jdkHome, 'release');
  const releaseInfo = parseJdkReleaseFile(releasePath);

  let majorVersion = releaseInfo.majorVersion;
  let fullVersion = releaseInfo.javaVersion;
  const implementor = releaseInfo.implementor || 'Unknown Vendor';

  // If release file is missing, try heuristics from directory name or default
  if (!majorVersion) {
    const versionMatch = /(?:java|temurin|openjdk)[-_]?(\d+)/i.exec(jdkHome);
    if (versionMatch) {
      majorVersion = parseInt(versionMatch[1], 10);
      fullVersion = `${majorVersion}.0.0`;
    }
  }

  if (!majorVersion) {
    return null;
  }

  return {
    javaHome: jdkHome,
    javaBin,
    majorVersion,
    fullVersion: fullVersion || `${majorVersion}.0.0`,
    implementor,
  };
}

/**
 * Resolves the JDK provided by the stack image.
 *
 * @param {object} params
 * @param {string} params.toolchainRoot Root directory of the extracted/mounted stack toolchain image
 * @param {string} [params.customJavaHome] Optional explicit JAVA_HOME inside the toolchain
 * @param {Record<string, string>} [params.toolchainEnv] Environment variables from stack toolchain
 * @returns {{
 *   javaHome: string,
 *   javaBin: string,
 *   majorVersion: number,
 *   fullVersion: string,
 *   implementor: string,
 *   suppliedBy: 'stack'
 * }}
 */
export function resolveStackJre(params) {
  const root = resolve(params.toolchainRoot);

  if (!existsSync(root)) {
    throw new JreResolutionError(
      'TOOLCHAIN_ROOT_NOT_FOUND',
      `Stack toolchain root directory "${root}" does not exist`,
      { root },
    );
  }

  // 1. Check customJavaHome or JAVA_HOME in toolchainEnv
  const envJavaHome = params.customJavaHome || params.toolchainEnv?.JAVA_HOME;
  if (envJavaHome) {
    const resolvedPath = envJavaHome.startsWith('/')
      ? join(root, envJavaHome.replace(/^\//, ''))
      : join(root, envJavaHome);

    const inspected = inspectJdkDirectory(resolvedPath);
    if (inspected) {
      return validateAndWrapJre(inspected, root);
    }
  }

  // 2. Check standard candidate paths inside stack image
  for (const candidate of STACK_JDK_CANDIDATE_PATHS) {
    const candidatePath = join(root, candidate);
    const inspected = inspectJdkDirectory(candidatePath);
    if (inspected) {
      return validateAndWrapJre(inspected, root);
    }
  }

  // 3. Search under usr/lib/jvm/ or opt/java/ for any valid JDK
  for (const parentDir of ['usr/lib/jvm', 'opt/java', 'opt']) {
    const fullParent = join(root, parentDir);
    if (existsSync(fullParent)) {
      try {
        const entries = readdirSync(fullParent);
        for (const entry of entries) {
          const subDir = join(fullParent, entry);
          if (statSync(subDir).isDirectory()) {
            const inspected = inspectJdkDirectory(subDir);
            if (inspected) {
              return validateAndWrapJre(inspected, root);
            }
          }
        }
      } catch {
        // continue
      }
    }
  }

  throw new JreResolutionError(
    'NO_STACK_JRE_FOUND',
    `Could not locate a valid Java Runtime Environment in the session stack image at "${root}". Stack must supply a compatible JDK (Java 17+)`,
    { root },
  );
}

/**
 * Validates that the detected JRE satisfies minimum version constraints for JDT LS.
 */
function validateAndWrapJre(jre, root) {
  if (jre.majorVersion < MINIMUM_JDT_JAVA_VERSION) {
    throw new JreResolutionError(
      'INCOMPATIBLE_JRE_VERSION',
      `Stack supplied Java version ${jre.majorVersion} (${jre.fullVersion}), but Eclipse JDT LS requires Java >= ${MINIMUM_JDT_JAVA_VERSION}`,
      { majorVersion: jre.majorVersion, requiredVersion: MINIMUM_JDT_JAVA_VERSION, root },
    );
  }

  return {
    ...jre,
    suppliedBy: 'stack',
  };
}
