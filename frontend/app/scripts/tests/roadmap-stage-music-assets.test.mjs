import assert from 'node:assert/strict';
import { readFile, readdir } from 'node:fs/promises';
import { test } from 'node:test';

const directory = new URL('../../src/assets/music/stages/', import.meta.url);
const stages = [
  'harbor',
  'archipelago',
  'meadow',
  'desert',
  'snow',
  'japan',
  'pirate',
  'lava',
  'cemetery',
  'cyberpunk',
  'space',
  'zombie',
];

test('the twelve roadmap scenarios have exactly one shipped Opus asset each', async () => {
  const files = (await readdir(directory)).filter(name => name.endsWith('.opus')).sort();
  assert.deepEqual(files, stages.map(stage => stage + '.opus').sort());
});

for (const stage of stages) {
  test(
    stage + ' is a nonempty Ogg/Opus stream rather than a renamed or missing audio file',
    async () => {
      const bytes = await readFile(new URL(stage + '.opus', directory));
      assert.ok(bytes.length > 1024);
      assert.equal(bytes.subarray(0, 4).toString('ascii'), 'OggS');
      assert.ok(bytes.subarray(0, 256).includes(Buffer.from('OpusHead')));
    },
  );
}
