import type { Result } from '@tpi/contracts';
import type { ImageLock } from './image-lock';

/**
 * The label an IDE image carries when it can save, lock and seal the workspace at the academic
 * cutoff (`images/ide/Dockerfile`). The app reads it from the image it will run; `1` is the
 * supported contract.
 */
export const DEADLINE_UPLOAD_IDE_LABEL = 'tpi.ide.deadline-upload';
const SUPPORTED_LABEL_VALUE = '1';

/** Where a build takes its IDE image from; see `FlavourPolicy['imageSource']`. */
export type IdeImageOrigin = 'local-build' | 'local-present' | 'lock';

export interface DeadlineCapabilityDeps {
  /** Only a container runtime can seal a workspace: a microVM build never advertises the feature. */
  readonly runtime: 'docker' | 'vm';
  readonly imageSource: IdeImageOrigin;
  /** The image lockfile compiled into this build. */
  readonly lock: Result<ImageLock, readonly string[]>;
  /** One label of the local `tpi-ide:dev` image; undefined when the image is not on the host. */
  readonly localImageLabel: (key: string) => Promise<string | undefined>;
}

/**
 * Whether this build may advertise `supports_deadline_upload` when pairing (the server persists it
 * for the session) and run the deadline submission. The capability belongs to the IDE image, never
 * to a launch parameter:
 *
 * - `lock` (packaged and container builds) pulls the image pinned by the lockfile, which is not on
 *   the host until the setup pulls it, so the lock records the labels of the published image;
 * - `local-build` (development) builds the image from this checkout, whose IDE `Dockerfile` labels
 *   it, and rebuilds it before the first start of every run;
 * - `local-present` (container demo) runs an image that is already on the host, so it answers for
 *   itself.
 */
export async function deadlineUploadCapability(deps: DeadlineCapabilityDeps): Promise<boolean> {
  if (deps.runtime !== 'docker') return false;
  if (deps.imageSource === 'lock') {
    if (!deps.lock.ok) return false;
    return deps.lock.value.images.ide.labels?.[DEADLINE_UPLOAD_IDE_LABEL] === SUPPORTED_LABEL_VALUE;
  }
  if (deps.imageSource === 'local-build') return true;
  return (await deps.localImageLabel(DEADLINE_UPLOAD_IDE_LABEL)) === SUPPORTED_LABEL_VALUE;
}
