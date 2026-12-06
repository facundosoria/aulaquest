#!/usr/bin/env node
import { createPrivateKey, createPublicKey, generateKeyPairSync, createHash } from 'node:crypto';
import { appendFile, mkdir, readFile, writeFile, access } from 'node:fs/promises';
import { createReadStream } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { makeManifest, signManifest } from './guest-image.mjs';

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '../../..');
async function hashFile(file) {
  const hash = createHash('sha256');
  let sizeBytes = 0;
  for await (const chunk of createReadStream(file)) {
    sizeBytes += chunk.length;
    hash.update(chunk);
  }
  return { sizeBytes, sha256: hash.digest('hex') };
}
/**
 * Identifier of the key that signs the manifest: `dev-only` unless a release key is given with
 * TPI_GUEST_KEY_ID and TPI_GUEST_SIGNING_KEY (base64 of the PEM). A packaged app refuses `dev-only`.
 */
const KEY_ID = process.env.TPI_GUEST_KEY_ID?.trim() || 'dev-only';

async function envKey() {
  if (process.env.TPI_GUEST_SIGNING_KEY) {
    return Buffer.from(process.env.TPI_GUEST_SIGNING_KEY, 'base64').toString('utf8');
  }
  const env = process.env.TPI_GUEST_DEV_SIGNING_KEY;
  if (env) return Buffer.from(env, 'base64').toString('utf8');
  const dotenv = join(ROOT, '.env');
  try {
    const text = await readFile(dotenv, 'utf8');
    const line = text.split(/\r?\n/).find((item) => item.startsWith('TPI_GUEST_DEV_SIGNING_KEY='));
    if (line) return Buffer.from(line.slice(line.indexOf('=') + 1), 'base64').toString('utf8');
  } catch {
    /* absent */
  }
  const { privateKey } = generateKeyPairSync('ed25519');
  const pem = privateKey.export({ type: 'pkcs8', format: 'pem' }).toString();
  await appendFile(dotenv, `TPI_GUEST_DEV_SIGNING_KEY=${Buffer.from(pem).toString('base64')}\n`, {
    mode: 0o600,
  });
  return pem;
}
/** The serial console of each guest: the PL011 of `virt`, the 8250 of `q35`. */
const CONSOLE = Object.freeze({ aarch64: 'ttyAMA0', x86_64: 'ttyS0' });
export async function signImage(arch, outDir) {
  if (!['aarch64', 'x86_64'].includes(arch)) throw new Error(`unsupported architecture: ${arch}`);
  const artifacts = [];
  for (const name of ['Image', 'rootfs.squashfs', 'app.squashfs']) {
    const file = join(outDir, name);
    await access(file);
    artifacts.push({ path: name, ...(await hashFile(file)) });
  }
  const manifest = makeManifest({
    arch,
    releaseVersion: process.env.TPI_RELEASE_VERSION?.trim() || '0.0.0-dev',
    artifacts,
    metadata: {
      kernelCmdline: `console=${CONSOLE[arch]} root=/dev/vda rootfstype=squashfs ro init=/init`,
      architecture: arch,
    },
  });
  const privateKey = createPrivateKey(await envKey());
  const signed = signManifest(manifest, privateKey, KEY_ID);
  if (KEY_ID === 'dev-only') {
    await mkdir(join(outDir, 'keys'), { recursive: true });
    await writeFile(
      join(outDir, 'keys/dev-public.pem'),
      createPublicKey(privateKey).export({ type: 'spki', format: 'pem' }),
    );
  }
  await writeFile(join(outDir, 'guest-manifest.json'), `${JSON.stringify(signed, null, 2)}\n`);
  return signed;
}
if (import.meta.url === pathToFileURL(process.argv[1]).href) {
  const [arch = 'aarch64', out = join(ROOT, 'out/guest/aarch64')] = process.argv.slice(2);
  signImage(arch, resolve(out))
    .then((s) => console.log(JSON.stringify({ ok: true, manifestHash: s.manifestHash }, null, 2)))
    .catch((e) => {
      console.error(`sign-image: ${e.message}`);
      process.exitCode = 1;
    });
}
