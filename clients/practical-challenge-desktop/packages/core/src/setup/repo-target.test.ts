import { describe, expect, it } from 'vitest';
import { backendOriginOf, isValidBranchName, validateRepoTarget } from './repo-target';

const PROD = { apiGatewayUrl: 'https://api.example.org', allowInsecureLoopback: false };
const DEV = { apiGatewayUrl: 'http://localhost:4010', allowInsecureLoopback: true };
const repo = (url: string, branch = 'attempt/1') => ({ url, branch });

describe('validateRepoTarget (P2)', () => {
  it('accepts a repository on the backend origin, whatever the path', () => {
    expect(validateRepoTarget(repo('https://api.example.org/git/s1/repo.git'), PROD)).toEqual({
      ok: true,
    });
    expect(validateRepoTarget(repo('https://api.example.org'), PROD)).toEqual({ ok: true });
  });

  it('compares scheme, host and port the way the URL does: case and default port do not matter', () => {
    expect(validateRepoTarget(repo('HTTPS://API.Example.ORG:443/r.git'), PROD)).toEqual({
      ok: true,
    });
    expect(
      validateRepoTarget(repo('https://api.example.org:8443/r.git'), {
        ...PROD,
        apiGatewayUrl: 'https://api.example.org:8443/api',
      }),
    ).toEqual({ ok: true });
  });

  it.each([
    ['another host', 'https://evil.example.org/r.git'],
    ['a sub domain', 'https://git.api.example.org/r.git'],
    ['another port', 'https://api.example.org:8443/r.git'],
    ['a look-alike host', 'https://api.example.org.evil.io/r.git'],
    ['github', 'https://github.com/org/repo.git'],
  ])('refuses %s', (_label, url) => {
    expect(validateRepoTarget(repo(url), PROD)).toEqual({ ok: false, issue: 'origin-mismatch' });
  });

  it('refuses userinfo, including the trick where the backend host is only the user part', () => {
    expect(validateRepoTarget(repo('https://user:pw@api.example.org/r.git'), PROD)).toEqual({
      ok: false,
      issue: 'credentials-in-url',
    });
    expect(validateRepoTarget(repo('https://api.example.org@evil.io/r.git'), PROD)).toEqual({
      ok: false,
      issue: 'credentials-in-url',
    });
  });

  it('refuses a query and a fragment', () => {
    for (const url of ['https://api.example.org/r.git?x=1', 'https://api.example.org/r.git#frag']) {
      expect(validateRepoTarget(repo(url), PROD)).toEqual({
        ok: false,
        issue: 'query-or-fragment',
      });
    }
  });

  it('refuses plain http unless the build is unpackaged and the backend is loopback', () => {
    expect(validateRepoTarget(repo('http://api.example.org/r.git'), PROD)).toEqual({
      ok: false,
      issue: 'scheme-not-allowed',
    });
    // The backend itself is http on a public host: not a loopback exception.
    expect(
      validateRepoTarget(repo('http://api.example.org/r.git'), {
        apiGatewayUrl: 'http://api.example.org',
        allowInsecureLoopback: true,
      }),
    ).toEqual({ ok: false, issue: 'scheme-not-allowed' });
    // Packaged: no exception even for a loopback backend.
    expect(
      validateRepoTarget(repo('http://localhost:4010/r.git'), {
        apiGatewayUrl: 'http://localhost:4010',
        allowInsecureLoopback: false,
      }),
    ).toEqual({ ok: false, issue: 'scheme-not-allowed' });
    expect(validateRepoTarget(repo('http://localhost:4010/git/r.git'), DEV)).toEqual({ ok: true });
  });

  it('refuses https to a backend that is http (the scheme must match too)', () => {
    expect(validateRepoTarget(repo('https://localhost:4010/r.git'), DEV)).toEqual({
      ok: false,
      issue: 'origin-mismatch',
    });
  });

  it.each([
    'not a url',
    'ftp://api.example.org/r.git',
    'git@api.example.org:r.git',
    '//api.example.org/r.git',
    'https://api.example.org/r .git',
    'https://api.example.org/r\\.git',
    'https://api.example.org/r\u0000.git',
    'https://:443/r.git',
    'https://api.example.org:0/r.git',
    'https://api.example.org:99999/r.git',
    '',
  ])('refuses an address it cannot read: %j', (url) => {
    expect(validateRepoTarget(repo(url), PROD)).toMatchObject({ ok: false });
  });

  it('refuses everything when the backend address itself is not usable', () => {
    expect(
      validateRepoTarget(repo('https://api.example.org/r.git'), {
        apiGatewayUrl: 'nonsense',
        allowInsecureLoopback: false,
      }),
    ).toEqual({ ok: false, issue: 'url-invalid' });
  });

  it('refuses an invalid branch after the address passed', () => {
    expect(validateRepoTarget(repo('https://api.example.org/r.git', '-x'), PROD)).toEqual({
      ok: false,
      issue: 'branch-invalid',
    });
  });
});

describe('isValidBranchName (git check-ref-format --branch, and no leading dash)', () => {
  it.each(['main', 'attempt/1', 'feature/x-y_z.1', 'a', 'release-1.2'])('accepts %j', (branch) => {
    expect(isValidBranchName(branch)).toBe(true);
  });

  it.each([
    '',
    '@',
    '-x',
    '--upload-pack=x',
    '/x',
    'x/',
    'x.',
    'x.lock',
    'a/b.lock',
    'a..b',
    'a//b',
    'a@{b',
    'a b',
    'a\tb',
    'a~1',
    'a^',
    'a:b',
    'a?',
    'a*',
    'a[b',
    'a\\b',
    '.hidden',
    'a/.hidden',
    'a\u007fb',
    'x'.repeat(256),
  ])('refuses %j', (branch) => {
    expect(isValidBranchName(branch)).toBe(false);
  });
});

describe('backendOriginOf', () => {
  it('is the origin as configured, with the default port spelled out', () => {
    const options = { viewedFromContainer: true, developmentException: false };
    expect(backendOriginOf('https://api.example.org/base/path', options)).toBe(
      'https://api.example.org:443',
    );
    expect(backendOriginOf('http://api.example.org:8080', options)).toBe(
      'http://api.example.org:8080',
    );
  });

  it('rewrites a loopback backend to host.docker.internal only for a container in a development build', () => {
    const url = 'http://localhost:4010';
    expect(backendOriginOf(url, { viewedFromContainer: true, developmentException: true })).toBe(
      'http://host.docker.internal:4010',
    );
    expect(backendOriginOf(url, { viewedFromContainer: false, developmentException: true })).toBe(
      'http://localhost:4010',
    );
    expect(backendOriginOf(url, { viewedFromContainer: true, developmentException: false })).toBe(
      'http://localhost:4010',
    );
  });

  it('is undefined for an address that is not a backend', () => {
    expect(
      backendOriginOf('nonsense', { viewedFromContainer: true, developmentException: true }),
    ).toBeUndefined();
  });
});

describe('branch command safety', () => {
  it.each(['$(id)', 'main;id', 'main`id`', 'main&x', 'r\u00e9f'])('rejects %s', (branch) => {
    expect(isValidBranchName(branch)).toBe(false);
  });
});

describe('repository path safety', () => {
  it.each(['/git/../admin', '/git/%2e%2e/admin', '/git/.%2E/admin', '/git/%2f..%2fadmin'])(
    'rejects traversal path %s',
    (path) => {
      expect(validateRepoTarget(repo(`https://api.example.org${path}`), PROD)).toEqual({
        ok: false,
        issue: 'url-invalid',
      });
    },
  );
});
