/**
 * A scripted `RepositoryProvisioner` for the unit tests of the setup: it answers what the test says,
 * records every call, and implements none of the port's obligations (the shared contract suite and
 * the fixture adapter cover those). Not part of the production build.
 */
import type { PinnedImage } from '@tpi/contracts';
import type {
  ProvisionOptions,
  ProvisionOutcome,
  ProvisionRequest,
  RepositoryProvisioner,
} from '../ports/repository-provisioner';

export type ProvisionBehavior =
  | ProvisionOutcome
  | ((
      request: ProvisionRequest,
      options: ProvisionOptions,
    ) => ProvisionOutcome | Promise<ProvisionOutcome>);

export interface ScriptedProvisioner extends RepositoryProvisioner {
  /** Behaviors are consumed in order; the last one repeats. Without a script: `provisioned`. */
  script(...behaviors: ProvisionBehavior[]): ScriptedProvisioner;
  readonly requests: ProvisionRequest[];
  readonly options: ProvisionOptions[];
}

export function createScriptedProvisioner(
  kind = 'scripted',
  images: readonly PinnedImage[] = [],
): ScriptedProvisioner {
  let queue: ProvisionBehavior[] = [];
  const requests: ProvisionRequest[] = [];
  const options: ProvisionOptions[] = [];
  const provisioner: ScriptedProvisioner = {
    kind,
    requests,
    options,
    requiredImages: () => images,
    script(...behaviors) {
      queue = behaviors;
      return provisioner;
    },
    async provision(request, call) {
      requests.push(request);
      options.push(call);
      const behavior = queue.length > 1 ? queue.shift() : queue[0];
      if (behavior === undefined) return { kind: 'provisioned' };
      return typeof behavior === 'function' ? behavior(request, call) : behavior;
    },
  };
  return provisioner;
}
