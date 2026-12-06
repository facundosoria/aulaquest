import type { PinnedImage, Stack } from '@tpi/contracts';
import { PortError } from '../errors';
import type { ImageSourcePort, PlatformImageSources, ResolvedImage } from '../ports/image-source';
import type {
  ImageFailure,
  ImageProvisionerPort,
  ImageRole,
  ImageToEnsure,
} from './image-provisioner';
import {
  DOCKER_PERMISSION_FAILURE,
  type SetupStepPort,
  type StepFailure,
  type StepOutcome,
} from './types';
import { m } from '../messages/index';

/**
 * `PULLING_IMAGES` (DSK-005, DSK-016; design `environment-setup`, sections 4 and 5): resolves the
 * platform images (IDE, editor gateway, egress proxy) through their sources and makes them, together
 * with every image of the stack, present and verified by digest. The Runner's lazy pull stays as a
 * backup for an image that disappears mid-session.
 */

export interface ImagesStepDeps {
  readonly provisioner: ImageProvisionerPort;
  readonly sources: PlatformImageSources;
  /**
   * Development only (`TPI_DEV_STACK_SUBSTITUTE=example`; the configuration refuses it in a packaged
   * build, and the assembly never passes it there): the stack to run INSTEAD of the delivered one when
   * an image of the delivered stack does not exist. Never used for a digest mismatch or an unreachable
   * registry: those are real problems, not placeholders.
   */
  readonly substituteStack?: () => Stack;
  /**
   * Images the repository provisioner runs (`RepositoryProvisioner.requiredImages()`, precondition
   * P3): ensured and verified together with the others, so the provisioner finds them present. Their
   * absence is a broken environment, never the teacher's configuration.
   */
  readonly extraImages?: () => readonly PinnedImage[];
  /** A line for the developer log; never shown to the student. */
  readonly onWarning?: (message: string) => void;
}

const SUBSTITUTION_NOTICE = (): string => m('setupImagesStep.modo-desarrollo-no-existe-una');

const isStackRole = (role: ImageRole | undefined): boolean =>
  role === 'toolchain' || role === 'service' || role === 'sql-runner';

/** Only a runnable stack belongs to the development substitute; a runner image is not a toolchain. */
const isSubstitutableRole = (role: ImageRole | undefined): boolean =>
  role === 'toolchain' || role === 'service';

/** The failure of a resolved set of images, as the sequence understands it (design section 8). */
function stepFailureOf(failure: ImageFailure): StepFailure {
  const stackImage = isStackRole(failure.role);
  switch (failure.reason) {
    case 'network':
      return { reason: 'network', failureClass: 'CHECK_CONNECTION', retry: 'yes' };
    case 'pull-timeout':
      return { reason: 'pull-timeout', failureClass: 'RETRY_LATER', retry: 'yes' };
    case 'registry-unavailable':
      return {
        reason: 'registry-unavailable',
        failureClass: 'RETRY_LATER',
        retry: 'yes',
        ...(failure.retryAfterSec === undefined ? {} : { retryAfterSec: failure.retryAfterSec }),
      };
    case 'image-not-found':
      // The teacher's stack names an image that does not exist, or the app's own image is missing.
      return stackImage
        ? { reason: 'image-not-found', failureClass: 'CHALLENGE_CONFIG', retry: 'no' }
        : { reason: 'environment-missing', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' };
    case 'digest-mismatch':
      return {
        reason: 'digest-mismatch',
        failureClass: stackImage ? 'CHALLENGE_CONFIG' : 'ENVIRONMENT_BROKEN',
        retry: 'no',
      };
    case 'disk-full':
      return {
        reason: 'disk-full',
        failureClass: 'FREE_DISK',
        retry: 'no',
        ...(failure.disk === undefined ? {} : { disk: failure.disk }),
      };
    case 'daemon-unavailable':
      return { reason: 'daemon-unavailable', failureClass: 'START_DOCKER', retry: 'no' };
    case 'docker-permission':
      return DOCKER_PERMISSION_FAILURE;
    case 'cancelled':
      return { reason: 'cancelled', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' };
    case 'internal':
      return { reason: 'internal', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' };
  }
}

const failed = (failure: StepFailure): StepOutcome => ({ kind: 'failed', failure });

export function createImagesStep(deps: ImagesStepDeps): SetupStepPort {
  const warn = (message: string): void => {
    try {
      deps.onWarning?.(message);
    } catch {
      // Logging is best effort.
    }
  };

  /** A source that cannot offer its image: what the student can do about it depends on why. */
  function resolveFailure(error: unknown): StepFailure {
    if (error instanceof PortError) {
      // The message of a development source tells the developer what to run; it is for the log only.
      warn(`A platform image could not be resolved (${error.code}): ${error.message}`);
      if (error.code === 'unavailable') {
        return { reason: 'daemon-unavailable', failureClass: 'START_DOCKER', retry: 'no' };
      }
      if (error.code === 'permission') return DOCKER_PERMISSION_FAILURE;
      return { reason: 'environment-missing', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' };
    }
    warn(
      `A platform image could not be resolved (${error instanceof Error ? error.name : 'error'}).`,
    );
    return { reason: 'internal', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' };
  }

  const stackImages = (stack: Stack): ImageToEnsure[] => [
    ...stack.toolchains.map((t): ImageToEnsure => ({
      reference: t.image,
      role: 'toolchain',
      origin: 'registry',
    })),
    ...(stack.runnerImages ?? []).map((runner): ImageToEnsure => ({
      reference: runner.image,
      role: 'sql-runner',
      origin: 'registry',
    })),
    ...stack.services.map((s): ImageToEnsure => ({
      reference: s.image,
      role: 'service',
      origin: 'registry',
    })),
  ];

  const platformImage = (role: ImageRole, resolved: ResolvedImage): ImageToEnsure => ({
    reference: resolved.reference,
    role,
    origin: resolved.origin,
    ...(resolved.sizeBytes === undefined ? {} : { sizeBytes: resolved.sizeBytes }),
  });

  return {
    async run(context, { signal, onDetail }) {
      // Nothing is counted yet: a development build may spend minutes building before it can say how
      // many images there are. `total: 0` means "checking".
      onDetail({ kind: 'images', done: 0, total: 0 });
      const sources: readonly ImageSourcePort[] = [
        deps.sources.ide,
        deps.sources.editorGateway,
        deps.sources.egressProxy,
      ];
      // A development build can run for minutes: cancelling stops it instead of waiting for it.
      signal.onAbort(() => {
        for (const source of sources) {
          try {
            source.cancel?.();
          } catch {
            // The abort must reach every source whatever one of them does.
          }
        }
      });
      const aborted = new Promise<'aborted'>((resolve) => {
        signal.onAbort(() => {
          resolve('aborted');
        });
      });

      const resolving = Promise.all(sources.map((source) => source.resolve()));
      const resolved = await Promise.race([resolving, aborted]).catch((error: unknown) => error);
      if (resolved === 'aborted') {
        // The abandoned resolve may still reject later: that must not surface as an unhandled one.
        resolving.catch(() => undefined);
        return failed({ reason: 'cancelled', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' });
      }
      if (!Array.isArray(resolved)) return failed(resolveFailure(resolved));
      const [ide, editorGateway, egressProxy] = resolved as ResolvedImage[];
      if (ide === undefined || editorGateway === undefined || egressProxy === undefined) {
        return failed({ reason: 'internal', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' });
      }
      const platform: ImageToEnsure[] = [
        platformImage('ide', ide),
        platformImage('editor-gateway', editorGateway),
        platformImage('egress-proxy', egressProxy),
      ];

      const ensure = (images: readonly ImageToEnsure[]) =>
        deps.provisioner.ensure(images, {
          signal,
          onProgress: ({ done, total, current }) => {
            onDetail({
              kind: 'images',
              done,
              total,
              ...(current === undefined ? {} : { current }),
            });
          },
        });

      const helpers: ImageToEnsure[] = (deps.extraImages?.() ?? []).map((image): ImageToEnsure => ({
        reference: `${image.repository}@${image.digest}`,
        role: 'repository-provisioner',
        origin: 'registry',
      }));
      platform.push(...helpers);

      const first = await ensure([...platform, ...stackImages(context.stack)]);
      if (first.kind === 'ensured') return { kind: 'done', images: first.images };

      // Only an image that does not EXIST is a placeholder; a mismatch or an unreachable registry is real.
      const substitute = deps.substituteStack;
      if (
        substitute !== undefined &&
        first.failure.reason === 'image-not-found' &&
        isSubstitutableRole(first.failure.role)
      ) {
        const example = substitute();
        const same =
          JSON.stringify(stackImages(example)) === JSON.stringify(stackImages(context.stack));
        // The delivered stack IS the example one: running it again would fail the same way.
        if (same) return failed(stepFailureOf(first.failure));
        const second = await ensure([...platform, ...stackImages(example)]);
        if (second.kind === 'ensured') {
          return {
            kind: 'done',
            images: second.images,
            stack: example,
            notice: SUBSTITUTION_NOTICE,
          };
        }
        return failed(stepFailureOf(second.failure));
      }
      return failed(stepFailureOf(first.failure));
    },
  };
}
