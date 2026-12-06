import {
  commandForPlatform,
  hasShortCommandForPlatform,
  normalizeTeacherGitAuthorization,
  TeacherGitAuthorization,
  TeacherGitAuthorizationSummary,
  TeacherGitExpirationSelection,
} from './teacher-git-authorization.models';

describe('commandForPlatform', () => {
  const base: TeacherGitAuthorization = {
    bootstrapCode: 'opaque',
    cloneUrl: 'server',
    exchangeUrl: 'server',
    expiresAt: '2026-01-01T00:00:00Z',
    command: 'full powershell',
    bashCommand: 'full bash',
    shortCommand: 'irm short',
    shortBashCommand: 'curl short',
  };

  it('uses short commands when available', () => {
    expect(commandForPlatform(base, 'windows')).toBe('irm short');
    expect(commandForPlatform(base, 'bash')).toBe('curl short');
  });

  it('falls back to six-field commands when shorts are absent or blank', () => {
    const legacy = { ...base, shortCommand: ' ', shortBashCommand: null };
    expect(commandForPlatform(legacy, 'windows')).toBe('full powershell');
    expect(commandForPlatform(legacy, 'bash')).toBe('full bash');
  });

  it('supports the legacy six-field payload, where the short keys do not exist at all', () => {
    const sixFields: TeacherGitAuthorization = {
      bootstrapCode: 'opaque',
      cloneUrl: 'server',
      exchangeUrl: 'server',
      expiresAt: '2026-01-01T00:00:00Z',
      command: 'full powershell',
      bashCommand: 'full bash',
    };
    expect(commandForPlatform(sixFields, 'windows')).toBe('full powershell');
    expect(commandForPlatform(sixFields, 'bash')).toBe('full bash');
    expect(commandForPlatform(sixFields, 'windows', false)).toBe('full powershell');
  });

  it('treats null and blank shorts as absent', () => {
    const nulls = { ...base, shortCommand: null, shortBashCommand: null };
    expect(commandForPlatform(nulls, 'windows')).toBe('full powershell');
    expect(commandForPlatform(nulls, 'bash')).toBe('full bash');

    const blanks = { ...base, shortCommand: '\n\t ', shortBashCommand: '' };
    expect(commandForPlatform(blanks, 'windows')).toBe('full powershell');
    expect(commandForPlatform(blanks, 'bash')).toBe('full bash');
  });

  it('can explicitly select the full command', () => {
    expect(commandForPlatform(base, 'windows', false)).toBe('full powershell');
    expect(commandForPlatform(base, 'bash', false)).toBe('full bash');
  });

  it('still returns the short command when the full script is missing', () => {
    const shortsOnly = { ...base, command: null, bashCommand: '   ' };
    expect(commandForPlatform(shortsOnly, 'windows')).toBe('irm short');
    expect(commandForPlatform(shortsOnly, 'bash')).toBe('curl short');
    expect(commandForPlatform(shortsOnly, 'windows', false)).toBe('irm short');
    expect(commandForPlatform(shortsOnly, 'bash', false)).toBe('curl short');
  });

  it('returns the server command verbatim, without trimming it', () => {
    const padded = { ...base, shortCommand: '  irm short  ' };
    expect(commandForPlatform(padded, 'windows')).toBe('  irm short  ');
  });

  it('never crosses platforms', () => {
    const bashOnly = { ...base, command: null, shortCommand: null };
    expect(commandForPlatform(bashOnly, 'windows')).toBeNull();
    expect(commandForPlatform(bashOnly, 'bash')).toBe('curl short');

    const windowsOnly = { ...base, bashCommand: null, shortBashCommand: undefined };
    expect(commandForPlatform(windowsOnly, 'bash')).toBeNull();
    expect(commandForPlatform(windowsOnly, 'windows')).toBe('irm short');
  });

  it('returns null when the server published no usable command', () => {
    const empty: TeacherGitAuthorization = {
      bootstrapCode: 'opaque',
      cloneUrl: 'server',
      exchangeUrl: 'server',
      expiresAt: '2026-01-01T00:00:00Z',
      command: null,
      bashCommand: null,
    };
    expect(commandForPlatform(empty, 'windows')).toBeNull();
    expect(commandForPlatform(empty, 'bash')).toBeNull();
    expect(commandForPlatform(empty, 'windows', false)).toBeNull();
    expect(commandForPlatform(empty, 'bash', false)).toBeNull();
  });
});

describe('TeacherGitAuthorizationSummary', () => {
  it('accepts nullable usage and revocation timestamps', () => {
    const usable: TeacherGitAuthorizationSummary = {
      authorizationId: 'a1',
      deviceLabel: 'Notebook',
      createdAt: '2026-01-01T00:00:00Z',
      lastUsedAt: null,
      expiresAt: '2026-01-02T00:00:00Z',
      revokedAt: null,
    };
    const revoked: TeacherGitAuthorizationSummary = {
      ...usable,
      lastUsedAt: '2026-01-01T12:00:00Z',
      revokedAt: '2026-01-01T13:00:00Z',
    };

    expect(usable.lastUsedAt).toBeNull();
    expect(revoked.revokedAt).toBe('2026-01-01T13:00:00Z');
  });

  it('accepts a null expiry for a credential that never expires', () => {
    const never: TeacherGitAuthorizationSummary = {
      authorizationId: 'a1',
      deviceLabel: 'Notebook',
      createdAt: '2026-01-01T00:00:00Z',
      lastUsedAt: null,
      expiresAt: null,
      revokedAt: null,
    };

    expect(never.expiresAt).toBeNull();
  });
});

describe('TeacherGitExpirationSelection', () => {
  it('models the three strict contract variants', () => {
    const days: TeacherGitExpirationSelection = { mode: 'DAYS', days: 180 };
    const date: TeacherGitExpirationSelection = {
      mode: 'DATE',
      expiresOn: '2026-12-20',
      timeZone: 'America/Argentina/Buenos_Aires',
    };
    const never: TeacherGitExpirationSelection = { mode: 'NEVER' };

    expect(days).toEqual({ mode: 'DAYS', days: 180 });
    expect(date.mode === 'DATE' && date.expiresOn).toBe('2026-12-20');
    expect(never).toEqual({ mode: 'NEVER' });
  });
});

describe('hasShortCommandForPlatform', () => {
  const base: TeacherGitAuthorization = {
    bootstrapCode: 'opaque',
    cloneUrl: 'server',
    exchangeUrl: 'server',
    expiresAt: '2026-01-01T00:00:00Z',
    command: 'full powershell',
    bashCommand: 'full bash',
    shortCommand: 'irm short',
    shortBashCommand: 'curl short',
  };

  it('reports the short command only when the server published text for that platform', () => {
    expect(hasShortCommandForPlatform(base, 'windows')).toBe(true);
    expect(hasShortCommandForPlatform(base, 'bash')).toBe(true);

    const legacy = { ...base, shortCommand: undefined, shortBashCommand: null };
    expect(hasShortCommandForPlatform(legacy, 'windows')).toBe(false);
    expect(hasShortCommandForPlatform(legacy, 'bash')).toBe(false);

    expect(hasShortCommandForPlatform({ ...base, shortCommand: '  ' }, 'windows')).toBe(false);
  });
});

describe('normalizeTeacherGitAuthorization', () => {
  it('reads the snake_case wire payload and keeps the server folder fields', () => {
    const authorization = normalizeTeacherGitAuthorization({
      bootstrap_code: 'boot',
      clone_url: 'https://host.test/derived-name.git',
      exchange_url: 'https://api.test/exchange',
      expires_at: '2026-01-01T00:00:00Z',
      command: 'full powershell',
      bash_command: 'full bash',
      short_command: 'short powershell',
      short_bash_command: 'short bash',
      folder_slug: 'server-folder',
      folder_name: 'Server Folder',
    });

    expect(authorization).toEqual({
      bootstrapCode: 'boot',
      cloneUrl: 'https://host.test/derived-name.git',
      exchangeUrl: 'https://api.test/exchange',
      expiresAt: '2026-01-01T00:00:00Z',
      command: 'full powershell',
      bashCommand: 'full bash',
      shortCommand: 'short powershell',
      shortBashCommand: 'short bash',
      folderSlug: 'server-folder',
      folderName: 'Server Folder',
    });
    expect(commandForPlatform(authorization, 'windows')).toBe('short powershell');
    expect(commandForPlatform(authorization, 'bash')).toBe('short bash');
  });

  it('reads an already camelCase payload without changing its values', () => {
    const authorization = normalizeTeacherGitAuthorization({
      bootstrapCode: 'boot',
      cloneUrl: 'https://host.test/derived-name.git',
      exchangeUrl: 'https://api.test/exchange',
      expiresAt: '2026-01-01T00:00:00Z',
      command: 'full powershell',
      bashCommand: 'full bash',
      shortCommand: 'short powershell',
      shortBashCommand: 'short bash',
      folderSlug: 'server-folder',
      folderName: 'Server Folder',
    });

    expect(authorization.shortCommand).toBe('short powershell');
    expect(authorization.shortBashCommand).toBe('short bash');
    expect(authorization.folderSlug).toBe('server-folder');
    expect(authorization.folderName).toBe('Server Folder');
  });

  it('accepts mixed key styles and keeps explicit null/blank commands', () => {
    const authorization = normalizeTeacherGitAuthorization({
      bootstrap_code: 'boot',
      cloneUrl: 'server',
      exchange_url: 'exchange',
      expiresAt: '2026-01-01T00:00:00Z',
      command: null,
      bashCommand: '   ',
      short_command: null,
      shortBashCommand: undefined,
      folder_slug: null,
    });

    expect(authorization.command).toBeNull();
    expect(authorization.bashCommand).toBe('   ');
    expect(authorization.shortCommand).toBeNull();
    expect(authorization.shortBashCommand).toBeUndefined();
    expect(authorization.folderSlug).toBeNull();
    expect(authorization.folderName).toBeUndefined();
  });
});
