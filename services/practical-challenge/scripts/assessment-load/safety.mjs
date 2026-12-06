import { createPrivateKey, createPublicKey } from 'node:crypto';

function onlyKeys(value, keys) {
  if (!value || typeof value !== 'object' || Array.isArray(value)
      || Object.keys(value).some(key => !keys.includes(key))) throw new Error('Unknown manifest field');
}
function integer(value, min, max) {
  if (!Number.isInteger(value) || value < min || value > max) throw new Error('Invalid numeric option');
}
export function safeOrigin(text, allowedOrigins = []) {
  const url = new URL(text);
  if (url.username || url.password || url.pathname !== '/' || url.search || url.hash
      || /server[_.-]?facu/i.test(url.hostname)
      || url.hostname === '192.0.2.20') throw new Error('Unsafe target');
  const local = ['127.0.0.1', '[::1]'].includes(url.hostname);
  if (!['http:', 'https:'].includes(url.protocol)
      || (!local && (url.protocol !== 'https:' || !allowedOrigins.includes(url.origin)))) {
    throw new Error('Target requires an explicitly approved isolated origin');
  }
  return url.origin;
}

export function prepare(manifest, env = process.env) {
  onlyKeys(manifest, ['version', 'isolation', 'base_url', 'run_id', 'seed', 'duration_minutes',
    'rate', 'sessions', 'ramp_step_seconds', 'bursts', 'content_bytes', 'readers', 'tabs']);
  if (manifest.version !== 1 || manifest.isolation !== 'local-isolated') throw new Error('Isolated fixture required');
  const baseUrl = safeOrigin(manifest.base_url, JSON.parse(env.ASSESSMENT_LOAD_ISOLATED_ORIGINS || '[]'));
  const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
  if (!uuidPattern.test(manifest.run_id)) throw new Error('Invalid run id');
  const config = { seed: manifest.seed, duration_ms: (manifest.duration_minutes ?? 120) * 60_000,
    rate: manifest.rate ?? 15, ramp_step_ms: (manifest.ramp_step_seconds ?? 60) * 1000,
    bursts: manifest.bursts ?? false, content_bytes: manifest.content_bytes ?? 512,
    readers: manifest.readers ?? 0, tabs: manifest.tabs ?? 1, run_id: manifest.run_id, base_url: baseUrl };
  integer(config.seed, 0, 0xffff_ffff);
  integer(config.duration_ms, 60_000, 7_200_000);
  integer(config.ramp_step_ms, 0, 600_000);
  integer(config.content_bytes, 0, 1000);
  if (![15, 30, 60].includes(config.rate) || ![0, 10, 20, 30].includes(config.readers)
      || ![1, 3].includes(config.tabs) || typeof config.bursts !== 'boolean') throw new Error('Unsupported scenario');
  if (!Array.isArray(manifest.sessions) || manifest.sessions.length < 1 || manifest.sessions.length > 150) {
    throw new Error('Expected 1 to 150 provisioned sessions');
  }
  const ids = new Set();
  const keys = new Set();
  const sessions = manifest.sessions.map(session => {
    onlyKeys(session, ['session_id', 'key_id', 'public_key_spki_base64', 'token_env', 'private_key_env']);
    if (!uuidPattern.test(session.session_id) || ids.has(session.session_id)
        || typeof session.key_id !== 'string' || !session.key_id || session.key_id.length > 200) {
      throw new Error('Invalid or repeated session');
    }
    ids.add(session.session_id);
    for (const ref of [session.token_env, session.private_key_env]) {
      if (typeof ref !== 'string' || !/^[A-Z][A-Z0-9_]{1,127}$/.test(ref) || !env[ref]) {
        throw new Error('Missing injected credential');
      }
    }
    const token = env[session.token_env];
    if (/\s/.test(token)) throw new Error('Invalid bearer credential');
    const privateKey = createPrivateKey(env[session.private_key_env]);
    const publicKey = createPublicKey(privateKey);
    const spki = publicKey.export({ type: 'spki', format: 'der' }).toString('base64');
    if (privateKey.asymmetricKeyType !== 'ed25519' || spki !== session.public_key_spki_base64 || keys.has(spki)) {
      throw new Error('Distinct matching Ed25519 keys required');
    }
    keys.add(spki);
    return { session_id: session.session_id, key_id: session.key_id, token, privateKey };
  });
  return { config, sessions };
}

// No identity, gateway, forwarding, cookie or arbitrary fixture-supplied headers.
export async function postBatch({ base_url }, session, body, signal) {
  return fetch(`${base_url}/api/practical-challenge/assessment/sessions/${session.session_id}/batches`, {
    method: 'POST', headers: { Authorization: `Bearer ${session.token}`, 'Content-Type': 'application/json' },
    body, redirect: 'error', signal,
  });
}
