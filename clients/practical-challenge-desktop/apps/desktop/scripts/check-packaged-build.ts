import { readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import lock from '../packaging/images.lock.json';
import { loadContainerEnvironment } from '../src/main/runtime-flavour';
import { assertReleaseImageLock, releaseImageEvidence } from './release-image-lock';

if (process.env['TPI_RUNTIME'] !== 'container') {
  process.exit(0);
}

const packaged = process.argv.includes('--packaged');
const container = loadContainerEnvironment(
  process.env['TPI_ENV'] ?? '',
  'packaging/environments',
  (file) => readFileSync(file, 'utf8'),
);
if (container.demo && !packaged) process.exit(0);
assertReleaseImageLock(lock);
if (process.argv.includes('--bundle')) {
  const directory = 'out/main';
  const names = readdirSync(directory, { recursive: true }).filter(
    (name): name is string => typeof name === 'string' && name.endsWith('.js'),
  );
  const bundles = Object.fromEntries(
    names.map((name) => [name.replaceAll('\\', '/'), readFileSync(join(directory, name), 'utf8')]),
  );
  writeFileSync(
    join(directory, 'image-lock.evidence.json'),
    await releaseImageEvidence(lock, bundles),
  );
}
