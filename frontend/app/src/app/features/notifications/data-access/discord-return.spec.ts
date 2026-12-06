import { extractStateFromAuthorizeUrl, parseDiscordReturn } from './discord-return';

describe('parseDiscordReturn', () => {
  it('reads state and guild_id from a Discord redirect URL', () => {
    expect(
      parseDiscordReturn('https://app.example/cb?state=abc&guild_id=123456789012345678'),
    ).toEqual({
      state: 'abc',
      guild_id: '123456789012345678',
      code: null,
    });
  });

  it('reads state and code from an identify redirect', () => {
    expect(parseDiscordReturn('https://app.example/cb?state=s1&code=def')).toEqual({
      state: 's1',
      guild_id: null,
      code: 'def',
    });
  });

  it('treats a bare snowflake as the guild and keeps the issued state', () => {
    expect(parseDiscordReturn('123456789012345678', 'issued')).toEqual({
      state: 'issued',
      guild_id: '123456789012345678',
      code: null,
    });
  });

  it('reads a query string without a host', () => {
    expect(parseDiscordReturn('state=s&guild_id=1&code=c')).toEqual({
      state: 's',
      guild_id: '1',
      code: 'c',
    });
  });

  it('extracts the state from the authorize URL the backend issued', () => {
    expect(
      extractStateFromAuthorizeUrl('https://discord.com/oauth2/authorize?client_id=1&state=xyz'),
    ).toBe('xyz');
  });
});
