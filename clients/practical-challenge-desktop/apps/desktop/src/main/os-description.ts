/** The backend stores `os` in at most 100 characters (PR #77). */
const MAX_OS_LENGTH = 100;

/**
 * A short, human readable operating system label for the exchange (`os` of CON-205), from
 * `process.platform` and `os.release()`. It never contains the host name or the user name.
 */
export function describeOs(platform: string, release: string): string {
  const label = (() => {
    switch (platform) {
      case 'win32': {
        const build = Number(release.split('.')[2]);
        // Windows 11 reports the same 10.0 version as Windows 10; the build number tells them apart.
        const name = Number.isFinite(build) && build >= 22_000 ? 'Windows 11' : 'Windows 10';
        return Number.isFinite(build) ? `${name} (build ${build})` : name;
      }
      case 'darwin':
        return `macOS (Darwin ${release})`;
      case 'linux':
        return `Linux ${release}`;
      default:
        return `${platform} ${release}`;
    }
  })();
  return label.slice(0, MAX_OS_LENGTH);
}
