import { parseLaunchUri, parseReviewLaunchUri } from '@tpi/contracts';
import { describe, expect, it, vi } from 'vitest';
import {
  PAIRING_CODE_ENV,
  PROTOCOL_SCHEME,
  REVIEW_CODE_ENV,
  findLaunchUri,
  protocolSchemeFor,
  registerProtocolClient,
  takeLaunchUriFromEnv,
} from './protocol';

describe('takeLaunchUriFromEnv', () => {
  it('turns TPI_PAIRING_CODE into the same pairing link the browser would open', () => {
    const env: Record<string, string | undefined> = { [PAIRING_CODE_ENV]: '7KQ2-M9XP' };
    const uri = takeLaunchUriFromEnv(env);
    expect(uri).toBe('tpi-assessment://pair?code=7KQ2-M9XP');
    expect(parseLaunchUri(uri ?? '')).toEqual({ ok: true, value: { code: '7KQ2-M9XP' } });
  });

  it('removes the code from the environment so child processes never inherit it', () => {
    const env: Record<string, string | undefined> = {
      [PAIRING_CODE_ENV]: '7KQ2-M9XP',
      PATH: '/bin',
    };
    takeLaunchUriFromEnv(env);
    expect(env).toEqual({ PATH: '/bin' });
  });

  it('trims the whitespace a copied command may carry', () => {
    expect(takeLaunchUriFromEnv({ [PAIRING_CODE_ENV]: '  7KQ2-M9XP\r\n' })).toBe(
      'tpi-assessment://pair?code=7KQ2-M9XP',
    );
  });

  it.each([[{}], [{ [PAIRING_CODE_ENV]: '' }], [{ [PAIRING_CODE_ENV]: '   ' }]])(
    'returns undefined when no code is given (%j)',
    (env: Record<string, string | undefined>) => {
      expect(takeLaunchUriFromEnv(env)).toBeUndefined();
    },
  );

  it.each([
    '7kq2-m9xp',
    '7KQ2M9XP',
    'OOOO-1111',
    '7KQ2-M9XP&x=1',
    'x?code=7KQ2-M9XP',
    'A'.repeat(10_000),
  ])('hands an invalid code %j to the strict parser, which rejects it', (code) => {
    const uri = takeLaunchUriFromEnv({ [PAIRING_CODE_ENV]: code });
    expect(uri).toBeDefined();
    expect(parseLaunchUri(uri ?? '').ok).toBe(false);
  });

  it('can never turn the code into a professor (author) link', () => {
    const uri = takeLaunchUriFromEnv({ [PAIRING_CODE_ENV]: '//author?code=DEVP-ST22' });
    expect(uri?.startsWith('tpi-assessment://pair?code=')).toBe(true);
  });

  it('turns TPI_REVIEW_CODE into the review link the browser would open', () => {
    const env: Record<string, string | undefined> = { [REVIEW_CODE_ENV]: '7KQ2-M9XP' };
    const uri = takeLaunchUriFromEnv(env);
    expect(uri).toBe('tpi-assessment://review?code=7KQ2-M9XP');
    expect(parseReviewLaunchUri(uri ?? '')).toEqual({ ok: true, value: { code: '7KQ2-M9XP' } });
    expect(env).toEqual({});
  });

  it('never lets a review code fall into the pairing flow', () => {
    const uri = takeLaunchUriFromEnv({ [REVIEW_CODE_ENV]: '7KQ2M9XP' });
    expect(uri?.startsWith('tpi-assessment://review?code=')).toBe(true);
    expect(parseLaunchUri(uri ?? '').ok).toBe(false);
  });

  it('prefers the review code when both variables are present', () => {
    const env: Record<string, string | undefined> = {
      [REVIEW_CODE_ENV]: '7KQ2-M9XP',
      [PAIRING_CODE_ENV]: 'ABCD-EFGH',
    };
    expect(takeLaunchUriFromEnv(env)).toBe('tpi-assessment://review?code=7KQ2-M9XP');
    expect(env).toEqual({});
  });

  it('never builds a review link for the microVM app', () => {
    const env: Record<string, string | undefined> = { [REVIEW_CODE_ENV]: '7KQ2-M9XP' };
    expect(takeLaunchUriFromEnv(env, 'tpi-assessment-vm')).toBeUndefined();
    expect(env).toEqual({});
  });
});

describe('findLaunchUri', () => {
  it('finds the link among the arguments of the second instance', () => {
    expect(
      findLaunchUri([
        'C:\\app\\electron.exe',
        'C:\\app',
        '--some-flag',
        'tpi-assessment://pair?code=7KQ2-M9XP',
      ]),
    ).toBe('tpi-assessment://pair?code=7KQ2-M9XP');
  });

  it('is case insensitive on the scheme, like the OS', () => {
    expect(findLaunchUri(['TPI-ASSESSMENT://pair?code=7KQ2-M9XP'])).toBeDefined();
  });

  it.each([[[]], [['electron.exe', '--inspect=9229']], [['https://tpi-assessment:evil']]])(
    'returns undefined for %j',
    (argv) => {
      expect(findLaunchUri(argv)).toBeUndefined();
    },
  );

  it('only selects a candidate: validation belongs to the strict parser', () => {
    expect(findLaunchUri(['tpi-assessment://pair/../../x'])).toBe('tpi-assessment://pair/../../x');
  });
});

describe('registerProtocolClient', () => {
  it('registers the scheme of the contract', () => {
    expect(PROTOCOL_SCHEME).toBe('tpi-assessment');
  });

  it('registers a packaged app by scheme alone', () => {
    const app = { setAsDefaultProtocolClient: vi.fn(() => true) };
    expect(
      registerProtocolClient(app, { isPackaged: true, execPath: 'x.exe', appPath: 'C:\\app' }),
    ).toBe(true);
    expect(app.setAsDefaultProtocolClient).toHaveBeenCalledWith('tpi-assessment');
  });

  it('registers the development executable with the app path, so the OS starts the app', () => {
    const app = { setAsDefaultProtocolClient: vi.fn(() => true) };
    registerProtocolClient(app, {
      isPackaged: false,
      execPath: 'C:\\node_modules\\electron.exe',
      appPath: 'C:\\repo\\apps\\desktop',
    });
    expect(app.setAsDefaultProtocolClient).toHaveBeenCalledWith(
      'tpi-assessment',
      'C:\\node_modules\\electron.exe',
      ['C:\\repo\\apps\\desktop'],
    );
  });

  it('forwards a custom user data dir so the OS-launched instance reaches the running one', () => {
    const app = { setAsDefaultProtocolClient: vi.fn(() => true) };
    registerProtocolClient(app, {
      isPackaged: false,
      execPath: 'electron.exe',
      appPath: 'C:/repo/apps/desktop',
      extraArgs: ['--user-data-dir=C:/tmp/data'],
    });
    expect(app.setAsDefaultProtocolClient).toHaveBeenCalledWith('tpi-assessment', 'electron.exe', [
      'C:/repo/apps/desktop',
      '--user-data-dir=C:/tmp/data',
    ]);
  });

  it('ignores extra switches for a packaged app', () => {
    const app = { setAsDefaultProtocolClient: vi.fn(() => true) };
    registerProtocolClient(app, {
      isPackaged: true,
      execPath: 'x',
      appPath: 'y',
      extraArgs: ['--user-data-dir=z'],
    });
    expect(app.setAsDefaultProtocolClient).toHaveBeenCalledWith('tpi-assessment');
  });

  it('reports a registration the OS refused', () => {
    const app = { setAsDefaultProtocolClient: () => false };
    expect(registerProtocolClient(app, { isPackaged: true, execPath: '', appPath: '' })).toBe(
      false,
    );
  });
});

describe('the microVM app scheme', () => {
  it('is chosen by the runtime baked into the build', () => {
    expect(protocolSchemeFor('docker')).toBe('tpi-assessment');
    expect(protocolSchemeFor('vm')).toBe('tpi-assessment-vm');
  });

  it('only picks the links of its own scheme from the command line', () => {
    const argv = ['electron', 'tpi-assessment://pair?code=7KQ2-M9XP'];
    expect(findLaunchUri(argv, 'tpi-assessment-vm')).toBeUndefined();
    expect(
      findLaunchUri(['electron', 'tpi-assessment-vm://pair?code=7KQ2-M9XP'], 'tpi-assessment-vm'),
    ).toBe('tpi-assessment-vm://pair?code=7KQ2-M9XP');
    expect(findLaunchUri(['electron', 'tpi-assessment-vm://pair?code=7KQ2-M9XP'])).toBeUndefined();
  });

  it('registers its own scheme with the OS', () => {
    const setAsDefaultProtocolClient = vi.fn(() => true);
    registerProtocolClient(
      { setAsDefaultProtocolClient },
      { isPackaged: true, execPath: '/x', appPath: '/y', scheme: 'tpi-assessment-vm' },
    );
    expect(setAsDefaultProtocolClient).toHaveBeenCalledWith('tpi-assessment-vm');
  });
});
