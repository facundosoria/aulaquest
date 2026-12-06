import { parsePinnedImage, type Toolchain } from '@tpi/contracts';

/**
 * Which build tool a toolchain runs, to pick the output extractors of a run (test summary, build
 * observer). Unknown tools have no language-specific extractors.
 */
export type ToolchainFamily = 'maven' | 'node' | 'dotnet' | 'unknown';

/**
 * The `runnerProfile` a v2 component declares; otherwise the alias `node`, `maven` or `dotnet`, or the
 * official image of the tool (`node`, `maven`, `mcr.microsoft.com/dotnet/sdk`) whatever the alias.
 * A v2 component is named after itself (`api`), so its profile is what says which tool it runs.
 */
export function toolchainFamily(
  toolchain: Pick<Toolchain, 'alias' | 'image'> & Pick<Partial<Toolchain>, 'runnerProfile'>,
): ToolchainFamily {
  if (toolchain.runnerProfile !== undefined) return toolchain.runnerProfile;
  const alias = toolchain.alias.toLowerCase();
  if (alias === 'dotnet' || alias === 'node' || alias === 'maven') return alias;
  const image = parsePinnedImage(toolchain.image);
  if (!image.ok) return 'unknown';
  if (image.value.repository === 'node') return 'node';
  if (image.value.repository === 'maven') return 'maven';
  if (/^mcr\.microsoft\.com\/dotnet\/sdk(?::[^/]+)?$/.test(image.value.repository)) return 'dotnet';
  return 'unknown';
}
