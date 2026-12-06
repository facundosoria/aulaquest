import {
  PortError,
  ROLE_LABEL_KEY,
  hasSessionLabel,
  sessionLabels,
  type ContainerEnginePort,
  type VolumeInfo,
} from '@tpi/core';

/** Names of the throwaway toolchain containers of a session, and the way back to the run. */
const RUN_ID = /^[A-Za-z0-9][A-Za-z0-9_.-]{0,63}$/;

/** `tpi.role` of the volume that keeps the npm cache of a session between its runs. */
export const NPM_CACHE_ROLE = 'npm-cache';

/** Name of the npm cache volume of a session (labelled `tpi.session`, so cleanup removes it). */
export function npmCacheVolumeName(sessionId: string): string {
  return `tpi-npm-${sessionId}`;
}

/** `tpi.role` of the volume that keeps the Maven repository of a session between its runs. */
export const MAVEN_CACHE_ROLE = 'maven-cache';

/**
 * Name of the Maven repository volume of a session (labelled `tpi.session`, so cleanup removes it).
 * Maven toolchains write the libraries there and the IDE reads them (read-only) for code completion.
 */
export function mavenCacheVolumeName(sessionId: string): string {
  return `tpi-m2-${sessionId}`;
}

/**
 * Where the Maven repository volume sits, both in a Maven toolchain (read-write) and in the IDE
 * (read-only). The IDE image has this directory, empty and owned by the student: the IDE mounts the
 * volume first, so Docker copies that ownership into it and the toolchain can write it as uid 1000
 * whatever the toolchain image holds.
 */
export const MAVEN_REPOSITORY_DIR = '/opt/tpi/maven-repository';

/**
 * True when `volume` is the plain Maven repository volume of `sessionId`: the session's label and
 * role, the `local` driver and no driver option (an option could make it a host directory or another
 * filesystem). Anyone with access to the engine can create a volume with our labels, so the shape is
 * what is checked, as for the backing volume of the workspace.
 */
export function isMavenCacheVolume(volume: VolumeInfo, sessionId: string): boolean {
  return (
    volume.name === mavenCacheVolumeName(sessionId) &&
    hasSessionLabel(volume.labels, sessionId) &&
    volume.labels[ROLE_LABEL_KEY] === MAVEN_CACHE_ROLE &&
    volume.driver === 'local' &&
    Object.keys(volume.options).length === 0
  );
}

/**
 * The Maven repository volume of the session, when it can be mounted. With `create`, the volume is
 * created first (a no-op when it exists); without it, a missing volume is simply not there. Any other
 * failure, or a volume of the wrong shape, also answers false: completion and the cache are a
 * convenience, so the caller goes on without the volume (as before it existed) instead of failing.
 */
export async function mavenCacheVolumeReady(
  engine: Pick<ContainerEnginePort, 'createVolume' | 'inspectVolume'>,
  sessionId: string,
  options: { readonly create: boolean },
): Promise<boolean> {
  const name = mavenCacheVolumeName(sessionId);
  try {
    if (options.create) {
      await engine.createVolume({
        name,
        labels: sessionLabels(sessionId, { [ROLE_LABEL_KEY]: MAVEN_CACHE_ROLE }),
      });
    }
    return isMavenCacheVolume(await engine.inspectVolume(name), sessionId);
  } catch (error) {
    if (error instanceof PortError) return false;
    throw error;
  }
}

/**
 * C# code completion: the IDE reads the .NET SDK and the NuGet packages of the session's C# toolchain
 * image, read-only, straight from that image (`ImageMount`). The whole image is mounted ONCE at
 * `CSHARP_TOOLCHAIN_DIR` (Docker 28.x refuses two mounts of one image, "mount already exists with
 * name", and a subpath needs a 28.1 CLI); the IDE image has `DOTNET_SDK_DIR` and `NUGET_PACKAGES_DIR`
 * as symlinks into it (each `*_IMAGE_DIR` is the folder in the toolchain image). The NuGet folder keeps
 * its path: a restore in the toolchain writes `/opt/tpi/nuget/...` into `obj/project.assets.json` and
 * the language server reads those paths as they are. The SDK is NOT on the student's PATH there
 * (`dotnet` stays the Runner shim): only the language server is pointed at it (images/ide/settings.json).
 */
export const CSHARP_TOOLCHAIN_DIR = '/opt/tpi/csharp-toolchain';
export const DOTNET_SDK_IMAGE_DIR = 'usr/share/dotnet';
export const DOTNET_SDK_DIR = '/opt/tpi/dotnet';
export const NUGET_PACKAGES_IMAGE_DIR = 'opt/tpi/nuget';
export const NUGET_PACKAGES_DIR = '/opt/tpi/nuget';

/** Name of the container of one run. */
export function toolchainContainerName(sessionId: string, runId: string): string {
  return `tpi-run-${sessionId}-${runId}`;
}

/**
 * The run behind a toolchain container name, or undefined when the name is not a toolchain
 * container of `sessionId` (the egress proxy names the container that made a denied connection).
 */
export function runIdOfToolchain(sessionId: string, containerName: string): string | undefined {
  const prefix = toolchainContainerName(sessionId, '');
  if (!containerName.startsWith(prefix)) return undefined;
  const runId = containerName.slice(prefix.length);
  return RUN_ID.test(runId) ? runId : undefined;
}
