import { createHash } from 'node:crypto';
import { describe, expect, it } from 'vitest';
import lock from '../../packaging/images.lock.json';
import { assertReleaseImageLock, releaseImageEvidence } from '../../scripts/release-image-lock';

const code = JSON.stringify(lock);
const evidence = (raw: unknown = lock, source = code): Promise<string> =>
  releaseImageEvidence(raw, { 'index.js': source });

describe('release image lock build gate', () => {
  it('records the exact committed registry references and hashes the emitted bundle', async () => {
    const output = await evidence();
    expect(JSON.parse(output)).toMatchObject({
      schema: 1,
      verification: 'static-bundle',
      lockId: lock.lockId,
      source: lock.source,
      bundles: { 'index.js': `sha256:${createHash('sha256').update(code).digest('hex')}` },
    });
    for (const entry of Object.values(lock.images)) {
      expect(output).toContain(`${entry.repository}@${entry.digest}`);
    }
  });

  it('fails before bundling a malformed, stub or zero-digest lock', async () => {
    for (const raw of [
      {},
      { ...lock, lockId: 'stub-unpublished' },
      {
        ...lock,
        images: { ...lock.images, ide: { ...lock.images.ide, digest: `sha256:${'0'.repeat(64)}` } },
      },
    ]) {
      expect(() => {
        assertReleaseImageLock(raw);
      }).toThrow(/image lock/i);
      await expect(evidence(raw)).rejects.toThrow(/image lock/i);
    }
  });

  it('rejects an output missing any locked repository or digest instead of issuing evidence', async () => {
    for (const entry of Object.values(lock.images)) {
      for (const value of [entry.repository, entry.digest]) {
        await expect(evidence(lock, code.replace(value, 'stale'))).rejects.toThrow(/bundle/i);
      }
    }
  });

  it('rejects output without an entry chunk', async () => {
    await expect(releaseImageEvidence(lock, {})).rejects.toThrow(/bundle/i);
  });

  describe('runtime-specific behavior', () => {
    it('enforces release image lock when runtime is container', () => {
      const stubLock = { ...lock, lockId: 'stub-unpublished' };
      expect(() => {
        assertReleaseImageLock(stubLock, 'container');
      }).toThrow(/image lock/i);
    });

    it('does not require Docker image digests when runtime is vm', async () => {
      const stubLock = { ...lock, lockId: 'stub-unpublished' };
      expect(() => {
        assertReleaseImageLock(stubLock, 'vm');
      }).not.toThrow();

      const output = await releaseImageEvidence(
        stubLock,
        { 'index.js': 'console.log("vm");' },
        'vm',
      );
      expect(JSON.parse(output)).toMatchObject({
        schema: 1,
        verification: 'static-bundle',
        runtime: 'vm',
      });
    });
  });
});
