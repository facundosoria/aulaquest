import { describe, expect, it } from 'vitest';
import { REDACTED, redactFields, redactText } from './redact';

/** Small deterministic PRNG so the property-style cases are reproducible. */
function prng(seed: number): () => number {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

const ALNUM = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789';
const HEX = '0123456789abcdef';
const CODE_CHARS = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

function pick(random: () => number, alphabet: string, length: number): string {
  let out = '';
  for (let i = 0; i < length; i += 1) {
    out += alphabet[Math.floor(random() * alphabet.length)] ?? 'x';
  }
  return out;
}

/** A random-looking secret that mixes cases and digits like a real token. */
function secret(random: () => number, length: number, alphabet = ALNUM): string {
  // Guarantees the three classes so the shape is the one real tokens have.
  return `${pick(random, 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 1)}${pick(random, 'abcdefghijklmnopqrstuvwxyz', 1)}${pick(random, '0123456789', 1)}${pick(random, alphabet, length - 3)}`;
}

const NOISE = [
  'starting setup',
  'image pulled',
  'retrying in 5s',
  'docker 29.8.0 is running',
  'step=PULLING_IMAGES attempt=2',
  'C:\\Users\\student\\AppData\\Roaming\\TPI Assessment\\logs\\main.log',
];

function around(random: () => number, planted: string): string {
  const before = NOISE[Math.floor(random() * NOISE.length)] ?? '';
  const after = NOISE[Math.floor(random() * NOISE.length)] ?? '';
  return `${before} ${planted} ${after}`;
}

const RUNS = 200;

describe('redactText: secret shapes (property style)', () => {
  it('removes bearer tokens in any header spelling', () => {
    const random = prng(1);
    for (let i = 0; i < RUNS; i += 1) {
      const token = secret(random, 24 + Math.floor(random() * 80), `${ALNUM}._-~+/=`);
      for (const text of [
        `Authorization: Bearer ${token}`,
        `authorization=bearer ${token}`,
        `{"headers":{"Authorization":"Bearer ${token}"}}`,
        `Bearer ${token}`,
      ]) {
        const out = redactText(around(random, text));
        expect(out).not.toContain(token);
        expect(out).toContain(REDACTED);
      }
    }
  });

  it('removes Basic credentials', () => {
    const random = prng(2);
    for (let i = 0; i < RUNS; i += 1) {
      const credentials = secret(random, 16 + Math.floor(random() * 40), `${ALNUM}+/=`);
      const out = redactText(around(random, `Authorization: Basic ${credentials}`));
      expect(out).not.toContain(credentials);
    }
  });

  it('removes authorization and other token header values', () => {
    const random = prng(3);
    for (let i = 0; i < RUNS; i += 1) {
      const value = secret(random, 8 + Math.floor(random() * 60));
      for (const text of [
        `Authorization: Bearer ${value}`,
        `x-assessment-token=${value}`,
        `{"Authorization":"Bearer ${value}"}`,
        `X-Authoring-Token: ${value}`,
      ]) {
        const out = redactText(around(random, text));
        expect(out).not.toContain(value);
      }
    }
  });

  it('removes pairing codes XXXX-XXXX wherever they sit', () => {
    const random = prng(4);
    for (let i = 0; i < RUNS; i += 1) {
      const code = `${pick(random, CODE_CHARS, 4)}-${pick(random, CODE_CHARS, 4)}`;
      for (const text of [
        `pairing code ${code} accepted`,
        `tpi-assessment://pair?code=${code}`,
        `"code":"${code}"`,
        `(${code})`,
      ]) {
        const out = redactText(around(random, text));
        expect(out).not.toContain(code);
      }
    }
  });

  it('removes session tokens in key-value and JSON forms', () => {
    const random = prng(5);
    for (let i = 0; i < RUNS; i += 1) {
      const token = secret(random, 20 + Math.floor(random() * 60), `${ALNUM}-_.`);
      for (const text of [
        `sessionToken=${token}`,
        `session_token: ${token}`,
        `{"sessionToken":"${token}"}`,
        `{"accessToken": "${token}", "x": 1}`,
        `refresh-token=${token}`,
        `password=${token}`,
        `apiKey: ${token}`,
      ]) {
        const out = redactText(around(random, text));
        expect(out).not.toContain(token);
      }
    }
  });

  it('removes userinfo and query strings from URLs but keeps scheme, host and path', () => {
    const random = prng(6);
    for (let i = 0; i < RUNS; i += 1) {
      const user = pick(random, 'abcdefghij', 4 + Math.floor(random() * 4));
      const password = secret(random, 10 + Math.floor(random() * 30));
      const query = `${pick(random, 'abcdefgh', 4)}=${secret(random, 12)}`;
      const url = `https://${user}:${password}@api.example.test:8443/api/v1/ping?${query}#frag${i}`;
      const out = redactText(around(random, `GET ${url} -> 200`));
      expect(out).not.toContain(password);
      expect(out).not.toContain(query);
      expect(out).not.toContain(`frag${i}`);
      expect(out).toContain('api.example.test:8443/api/v1/ping');
      expect(out).toContain('200');
    }
  });

  it('removes session userinfo with no scheme', () => {
    const out = redactText('git clone session:abc123XYZ@git.example.test/repo.git');
    expect(out).not.toContain('abc123XYZ');
  });

  it('removes long hex secrets but keeps image digests', () => {
    const random = prng(7);
    for (let i = 0; i < RUNS; i += 1) {
      const hex = pick(random, HEX, 32 + Math.floor(random() * 48));
      const out = redactText(around(random, `device key ${hex}`));
      expect(out).not.toContain(hex);
    }
    const digest = `sha256:${'a1'.repeat(32)}`;
    expect(redactText(`pulled localhost:5000/tpi-ide@${digest}`)).toContain(digest);
  });

  it('removes long base64 and base64url secrets', () => {
    const random = prng(8);
    for (let i = 0; i < RUNS; i += 1) {
      const value = secret(random, 32 + Math.floor(random() * 64), `${ALNUM}+/_-`);
      const out = redactText(around(random, `blob ${value} done`));
      expect(out).not.toContain(value);
    }
  });

  it('removes JWT-shaped session tokens', () => {
    const random = prng(9);
    for (let i = 0; i < RUNS; i += 1) {
      const jwt = `eyJ${pick(random, ALNUM, 12)}.eyJ${pick(random, ALNUM, 20)}.${pick(random, ALNUM, 16)}`;
      expect(redactText(around(random, `token ${jwt}`))).not.toContain(jwt);
    }
  });
});

describe('redactText: behaviour', () => {
  it('leaves ordinary diagnostics readable', () => {
    for (const line of [
      'step=PULLING_IMAGES attempt=2 of 3',
      'docker 29.8.0 linux/amd64 context=desktop-linux',
      'C:\\Users\\student\\AppData\\Roaming\\TPI Assessment\\logs\\main.log',
      'apps/desktop/src/main/adapters/docker-engine-ide-provider.ts failed',
      'ENV_REPORTED appVersion=0.1.0-beta.1 os=windows-10',
      'masked hint 7K••-••XP',
    ]) {
      expect(redactText(line)).toBe(line);
    }
  });

  it('is idempotent', () => {
    const random = prng(10);
    for (let i = 0; i < RUNS; i += 1) {
      const text = around(
        random,
        `Bearer ${secret(random, 40)} https://u:${secret(random, 12)}@h.test/p?q=${secret(random, 9)} ${pick(random, CODE_CHARS, 4)}-${pick(random, CODE_CHARS, 4)}`,
      );
      const once = redactText(text);
      expect(redactText(once)).toBe(once);
    }
  });

  it('handles empty and very long input without throwing', () => {
    expect(redactText('')).toBe('');
    expect(() => redactText('a'.repeat(200_000))).not.toThrow();
    expect(() => redactText(`${'ab '.repeat(50_000)}Bearer x`)).not.toThrow();
  });
});

describe('the installation id (review F6)', () => {
  const ID = '2c0a09f7-3b1d-4e8a-8f6c-5d4e3f2a1b0c';

  it.each([`installId=${ID}`, `install-id: ${ID}`, `"install_id":"${ID}"`, `INSTALLID = ${ID}`])(
    'redacts the value after %s',
    (text) => {
      expect(redactText(text)).not.toContain(ID);
      expect(redactText(text)).toContain(REDACTED);
    },
  );

  it('redacts a structured field named installId whatever its value', () => {
    expect(redactFields({ installId: 'x' })).toEqual({ installId: REDACTED });
    expect(redactFields({ install_id: 'x' })).toEqual({ install_id: REDACTED });
  });

  it('does not touch a UUID that is not marked as an install id (session ids stay readable)', () => {
    expect(redactText(`session ${ID} started`)).toContain(ID);
  });
});

describe('attempt keys (review P2-2)', () => {
  // Format enforced by the IDE provider: ^[as]-[A-Za-z0-9][A-Za-z0-9_-]{0,63}$ (`s-<session id>` by default).
  const SESSION_KEY = 's-2c0a09f7-3b1d-4e8a-8f6c-5d4e3f2a1b0c';

  it.each(['a-1001', 'a-7788', 's-42', 'a-exam2026-grp_7', SESSION_KEY])(
    'redacts the key %s inside free text',
    (key) => {
      const out = redactText(`The workspace of attempt ${key} is still in use.`);
      expect(out).not.toContain(key);
      expect(out).toBe(`The workspace of attempt ${REDACTED} is still in use.`);
    },
  );

  it('redacts a key embedded in a workspace volume name', () => {
    const out = redactText('volume tpi-ws-a-1001.data is busy');
    expect(out).not.toContain('a-1001');
  });

  // The pattern is anchored: [as]- must start a token, and the tail needs a digit (real keys are numeric
  // ids or UUIDs), so ordinary hyphenated words are left alone. A key made only of letters is not caught
  // in free text; the field-name rule below and the fingerprint in PortError messages cover that case.
  it.each(['s-curve', 'a-priori', 'is-a-test', 'was-ready', 'data-a-b', 'a-1', 'class-s-0'])(
    'leaves the ordinary text %s alone',
    (text) => {
      expect(redactText(`see ${text} here`)).toBe(`see ${text} here`);
    },
  );

  it.each(['attemptKey', 'attempt_key', 'attempt-id', 'confirmationKey'])(
    'redacts the structured field %s whatever its value',
    (name) => {
      expect(redactFields({ [name]: 'a-1001' })).toEqual({ [name]: REDACTED });
    },
  );

  it('redacts a bare "attempt" field when it holds text, and keeps a retry counter', () => {
    expect(redactFields({ attempt: 'a-1001' })).toEqual({ attempt: REDACTED });
    expect(redactFields({ attempt: 2 })).toEqual({ attempt: 2 });
  });
});

describe('redactFields', () => {
  it('keeps primitives, redacts their text and drops nested objects', () => {
    const out = redactFields({
      step: 'PULLING_IMAGES',
      attempt: 2,
      ok: true,
      nothing: null,
      note: 'Bearer abcdefghijklmnop',
      nested: { sessionToken: 'xyz' },
      list: ['a', 'b'],
    });
    expect(out).toEqual({
      step: 'PULLING_IMAGES',
      attempt: 2,
      ok: true,
      nothing: null,
      note: `Bearer ${REDACTED}`,
      nested: '[object]',
      list: '[object]',
    });
  });

  it('redacts the value of any field whose name looks secret', () => {
    const out = redactFields({
      token: 'short',
      sessionToken: 'abc',
      Authorization: 'whatever',
      password: 'p',
      apiKey: 'k',
      deviceKey: 'dk',
      privateKey: 'pk',
      pairingCode: 'AAAA-BBBB',
      consentPayload: 'text',
      cookie: 'c',
      sessionId: 'a-session-id',
    });
    for (const [key, value] of Object.entries(out)) {
      if (key === 'sessionId') expect(value).toBe('a-session-id');
      else expect(value).toBe(REDACTED);
    }
  });

  it('truncates long values', () => {
    const out = redactFields({ note: 'x '.repeat(2000) });
    expect(String(out['note']).length).toBeLessThanOrEqual(520);
    expect(String(out['note']).endsWith('[truncated]')).toBe(true);
  });
});
