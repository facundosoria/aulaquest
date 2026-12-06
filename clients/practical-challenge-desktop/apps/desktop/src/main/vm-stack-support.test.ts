import { describe, expect, it } from 'vitest';
import type { Stack } from '@tpi/contracts';
import { loadExampleStack } from './example-stack';
import { unsupportedVmStackReason, VM_TOOLCHAIN_FAMILIES } from './vm-stack-support';

const java = (): Stack => loadExampleStack('maven');
const node = (): Stack => loadExampleStack('node');
const firstToolchain = (stack: Stack): Stack['toolchains'][number] => {
  const first = stack.toolchains[0];
  if (first === undefined) throw new Error('the fixture needs a toolchain');
  return first;
};

describe('VM challenge support before provisioning', () => {
  it('accepts only the Maven and Node execution families', () => {
    expect(VM_TOOLCHAIN_FAMILIES).toEqual(['maven', 'node']);
    expect(unsupportedVmStackReason(java())).toBeUndefined();
    expect(unsupportedVmStackReason({ ...node(), ports: [] })).toBeUndefined();
    expect(
      unsupportedVmStackReason({
        ...java(),
        toolchains: [...java().toolchains, ...node().toolchains],
      }),
    ).toBeUndefined();
  });

  it('rejects .NET even when Java is also present', () => {
    const dotnet = { ...firstToolchain(java()), alias: 'dotnet' };
    expect(unsupportedVmStackReason({ ...java(), toolchains: [dotnet] })).toBe(
      'vm-dotnet-unsupported',
    );
    expect(
      unsupportedVmStackReason({ ...java(), toolchains: [...java().toolchains, dotnet] }),
    ).toBe('vm-dotnet-unsupported');
  });

  it('rejects SQL from the pairing even if its stack looks like Java', () => {
    expect(unsupportedVmStackReason(java(), 'SQL')).toBe('vm-sql-unsupported');
  });

  it('rejects a frontend that needs preview and a legacy port mapping', () => {
    const frontend = {
      ...firstToolchain(node()),
      component: { function: 'FRONTEND', mode: 'BROWSER_DEV_SERVER' } as const,
    };
    expect(unsupportedVmStackReason({ ...node(), toolchains: [frontend], ports: [] })).toBe(
      'vm-preview-unsupported',
    );
    expect(unsupportedVmStackReason(node())).toBe('vm-preview-unsupported');
  });

  it('rejects services even with a supported toolchain', () => {
    const service = {
      alias: 'db',
      image: firstToolchain(java()).image,
      env: {},
      ports: [],
      limits: { cpus: 1, memoryMb: 512 },
    };
    expect(unsupportedVmStackReason({ ...java(), services: [service] })).toBe(
      'vm-service-unsupported',
    );
  });

  it('fails closed for unknown and empty stacks', () => {
    expect(unsupportedVmStackReason({ ...java(), toolchains: [] })).toBe('vm-stack-empty');
    const unknown = { ...firstToolchain(java()), alias: 'python' };
    expect(unsupportedVmStackReason({ ...java(), toolchains: [unknown] })).toBe(
      'vm-toolchain-unsupported',
    );
  });
});
