import { createHash } from 'node:crypto';
import { parseImageLock } from '../src/main/image-lock';
import { assertPackagedBuildReady } from '../src/main/packaged-readiness';
import { selectRepositoryProvisioner } from '../src/main/repository-provider';
import { createPlatformImageSources } from '../src/main/adapters/image-sources';

export function assertReleaseImageLock(
  rawLock: unknown,
  runtime = process.env['TPI_RUNTIME'],
): void {
  if (runtime === 'vm') return;
  assertPackagedBuildReady({
    packaged: true,
    lock: parseImageLock(rawLock),
    provisioner: selectRepositoryProvisioner({ packaged: true, fixtureDir: '' }),
  });
}

/** Static build evidence, not a registry publication or a Docker runtime attestation. */
export async function releaseImageEvidence(
  rawLock: unknown,
  bundles: Readonly<Record<string, string>>,
  runtime = process.env['TPI_RUNTIME'],
): Promise<string> {
  if (runtime === 'vm') {
    return `${JSON.stringify(
      {
        schema: 1,
        verification: 'static-bundle',
        runtime: 'vm',
        bundles: Object.fromEntries(
          Object.entries(bundles).map(([name, source]) => [
            name,
            `sha256:${createHash('sha256').update(source).digest('hex')}`,
          ]),
        ),
      },
      null,
      2,
    )}\n`;
  }
  assertReleaseImageLock(rawLock, runtime);
  const lock = parseImageLock(rawLock);
  if (!lock.ok) throw new Error('Invalid image lock');
  if (bundles['index.js'] === undefined) throw new Error('Missing main entry bundle');
  const code = Object.values(bundles).join('\n');
  const sources = createPlatformImageSources({
    packaged: true,
    lock,
    dev: () => {
      throw new Error('Release evidence must never build local images');
    },
  });
  const images: Record<string, string> = {};
  for (const key of ['ide', 'editorGateway', 'egressProxy'] as const) {
    const entry = lock.value.images[key];
    if (!code.includes(entry.repository) || !code.includes(entry.digest)) {
      throw new Error(`Main bundle does not contain the locked ${key} repository and digest`);
    }
    images[key] = (await sources[key].resolve()).reference;
  }
  return `${JSON.stringify(
    {
      schema: 1,
      verification: 'static-bundle',
      lockId: lock.value.lockId,
      source: lock.value.source,
      images,
      bundles: Object.fromEntries(
        Object.entries(bundles).map(([name, source]) => [
          name,
          `sha256:${createHash('sha256').update(source).digest('hex')}`,
        ]),
      ),
    },
    null,
    2,
  )}\n`;
}
