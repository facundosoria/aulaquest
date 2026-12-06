import type { IdeRuntime, IdeRuntimeOptions } from './runtime';
import { createContainerRuntime } from './composition/container';
import { bakedExecutionRuntime, type ExecutionRuntime } from './runtime-flavour';

/** The selected composition is fixed by the build; VM wiring is loaded separately. */
export type RuntimeAdapterFactory = (options: IdeRuntimeOptions) => IdeRuntime;

export function selectRuntimeAdapters(
  runtime: ExecutionRuntime = bakedExecutionRuntime(),
  options: IdeRuntimeOptions,
  vmFactory?: RuntimeAdapterFactory,
): IdeRuntime {
  if (runtime === 'vm') {
    if (vmFactory === undefined) throw new Error('VM composition is unavailable in this build.');
    return vmFactory(options);
  }
  return createContainerRuntime(options);
}
