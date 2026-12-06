import { mkdtemp, writeFile, readFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import { verifySignedManifest } from './guest-image.mjs';
import { signImage } from './sign-image.mjs';

let roots = [];
afterEach(async () => {
  await Promise.all(roots.splice(0).map((root) => rm(root, { recursive: true, force: true })));
});
describe('guest image signing', () => {
  it('signs artifacts and detects tampering', async () => {
    const root = await mkdtemp(join(tmpdir(), 'tpi-sign-'));
    roots.push(root);
    await writeFile(join(root, 'Image'), 'kernel');
    await writeFile(join(root, 'rootfs.squashfs'), 'root');
    await writeFile(join(root, 'app.squashfs'), 'app');
    const signed = await signImage('aarch64', root);
    const pub = await readFile(join(root, 'keys/dev-public.pem'));
    expect(verifySignedManifest(signed, pub)).toBe(true);
    signed.manifest.artifacts[0].sha256 = '0'.repeat(64);
    expect(verifySignedManifest(signed, pub)).toBe(false);
  });
  it('points the kernel at the serial console of each machine', async () => {
    const root = await mkdtemp(join(tmpdir(), 'tpi-sign-'));
    roots.push(root);
    for (const name of ['Image', 'rootfs.squashfs', 'app.squashfs'])
      await writeFile(join(root, name), name);
    const cmdline = async (arch) => (await signImage(arch, root)).manifest.metadata.kernelCmdline;
    expect(await cmdline('aarch64')).toMatch(/^console=ttyAMA0 /);
    expect(await cmdline('x86_64')).toMatch(/^console=ttyS0 /);
  });
});
