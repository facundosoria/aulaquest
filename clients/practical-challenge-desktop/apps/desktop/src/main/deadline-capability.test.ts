import { describe, expect, it } from 'vitest';
import { err, ok } from '@tpi/contracts';
import { deadlineUploadCapability, DEADLINE_UPLOAD_IDE_LABEL } from './deadline-capability';
import { parseImageLock, type ImageLock } from './image-lock';

const d = (char: string): string => `sha256:${char.repeat(64)}`;

function lock(labels?: Record<string, string>): ImageLock {
  const parsed = parseImageLock({
    schema: 1,
    lockId: '2026-11-02.1',
    source: { commit: 'a'.repeat(40), run: 'run' },
    images: {
      ide: {
        repository: 'ghcr.io/org/tpi-ide',
        digest: d('1'),
        platforms: ['linux/amd64'],
        ...(labels === undefined ? {} : { labels }),
      },
      editorGateway: {
        repository: 'ghcr.io/org/tpi-editor-gateway',
        digest: d('2'),
        platforms: ['linux/amd64'],
      },
      egressProxy: {
        repository: 'ghcr.io/org/tpi-egress-proxy',
        digest: d('3'),
        platforms: ['linux/amd64'],
      },
    },
  });
  if (!parsed.ok) throw new Error(`the fixture lockfile must be valid: ${parsed.error.join('; ')}`);
  return parsed.value;
}

const unsupportedLocalImage = (): Promise<string | undefined> => Promise.resolve('<no value>');

describe('deadlineUploadCapability', () => {
  it('advertises the capability of a locked image that records it', async () => {
    const inspected: string[] = [];
    const supported = await deadlineUploadCapability({
      runtime: 'docker',
      imageSource: 'lock',
      lock: ok(lock({ [DEADLINE_UPLOAD_IDE_LABEL]: '1' })),
      localImageLabel: (key) => {
        inspected.push(key);
        return Promise.resolve(undefined);
      },
    });
    expect(supported).toBe(true);
    // The pinned image is not on the host before the setup pulls it: the lock answers.
    expect(inspected).toEqual([]);
  });

  it('does not advertise a locked image without the label, or with another value', async () => {
    const capability = (labels?: Record<string, string>): Promise<boolean> =>
      deadlineUploadCapability({
        runtime: 'docker',
        imageSource: 'lock',
        lock: ok(lock(labels)),
        localImageLabel: unsupportedLocalImage,
      });
    expect(await capability()).toBe(false);
    expect(await capability({ 'tpi.ide.telemetry-agent': '2' })).toBe(false);
    expect(await capability({ [DEADLINE_UPLOAD_IDE_LABEL]: '0' })).toBe(false);
  });

  it('does not advertise an invalid lock', async () => {
    const supported = await deadlineUploadCapability({
      runtime: 'docker',
      imageSource: 'lock',
      lock: err(['ide.digest must be sha256:<64 lowercase hex> (an image is pinned by digest)']),
      localImageLabel: unsupportedLocalImage,
    });
    expect(supported).toBe(false);
  });

  it('advertises the local image of a demo build only when it carries the label', async () => {
    const capability = (label: string | undefined): Promise<boolean> =>
      deadlineUploadCapability({
        runtime: 'docker',
        imageSource: 'local-present',
        lock: ok(lock()),
        localImageLabel: () => Promise.resolve(label),
      });
    expect(await capability('1')).toBe(true);
    expect(await capability('<no value>')).toBe(false);
    expect(await capability(undefined)).toBe(false);
  });

  it('advertises a development build, which builds the image from this checkout', async () => {
    const supported = await deadlineUploadCapability({
      runtime: 'docker',
      imageSource: 'local-build',
      lock: ok(lock()),
      localImageLabel: unsupportedLocalImage,
    });
    expect(supported).toBe(true);
  });

  it('never advertises from a microVM build', async () => {
    const supported = await deadlineUploadCapability({
      runtime: 'vm',
      imageSource: 'lock',
      lock: ok(lock({ [DEADLINE_UPLOAD_IDE_LABEL]: '1' })),
      localImageLabel: () => Promise.resolve('1'),
    });
    expect(supported).toBe(false);
  });
});
