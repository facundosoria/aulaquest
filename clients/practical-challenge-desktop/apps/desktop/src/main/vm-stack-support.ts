import type { Stack } from '@tpi/contracts';

/** The guest has execution dispatchers only for these two families. */
export const VM_TOOLCHAIN_FAMILIES = ['maven', 'node'] as const;

export type VmStackUnsupportedReason =
  | 'vm-sql-unsupported'
  | 'vm-dotnet-unsupported'
  | 'vm-toolchain-unsupported'
  | 'vm-preview-unsupported'
  | 'vm-service-unsupported'
  | 'vm-stack-empty';

/** Run before resolving the guest image or creating any session resources. */
export function unsupportedVmStackReason(
  stack: Stack,
  exerciseKind?: 'WORKSPACE' | 'SQL',
): VmStackUnsupportedReason | undefined {
  if (exerciseKind === 'SQL') return 'vm-sql-unsupported';
  if (stack.toolchains.length === 0) return 'vm-stack-empty';

  for (const toolchain of stack.toolchains) {
    // V2 names the executor explicitly. V1's alias is the executor selected by the guest.
    const family = toolchain.runnerProfile ?? toolchain.alias.toLowerCase();
    if (family === 'dotnet') return 'vm-dotnet-unsupported';
    if (!(VM_TOOLCHAIN_FAMILIES as readonly string[]).includes(family))
      return 'vm-toolchain-unsupported';
  }

  if (
    stack.toolchains.some(
      (toolchain) =>
        toolchain.component?.function === 'FRONTEND' ||
        toolchain.component?.mode === 'BROWSER_DEV_SERVER' ||
        toolchain.previewPath !== undefined,
    ) ||
    stack.ports.length > 0
  )
    return 'vm-preview-unsupported';

  if (
    stack.services.length > 0 ||
    stack.toolchains.some(
      (toolchain) =>
        toolchain.component?.mode === 'HTTP_SERVICE' || (toolchain.dependsOn?.length ?? 0) > 0,
    )
  )
    return 'vm-service-unsupported';
  return undefined;
}
