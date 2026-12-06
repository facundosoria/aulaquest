/** Query values Discord puts on the redirect after bot install or identify. */
export interface DiscordReturnParams {
  readonly state: string | null;
  readonly guild_id: string | null;
  readonly code: string | null;
}

const SNOWFLAKE = /^\d{17,20}$/;

/**
 * Reads `state`, `guild_id` and `code` from a pasted Discord redirect URL, a query string,
 * or a bare guild snowflake. A snowflake uses `fallbackState` when the authorize URL already
 * gave us the issued state.
 */
export function parseDiscordReturn(
  raw: string,
  fallbackState: string | null = null,
): DiscordReturnParams {
  const trimmed = raw.trim();
  if (trimmed.length === 0) {
    return { state: fallbackState, guild_id: null, code: null };
  }
  if (SNOWFLAKE.test(trimmed)) {
    return { state: fallbackState, guild_id: trimmed, code: null };
  }
  const params = queryParamsOf(trimmed);
  return {
    state: params.get('state') ?? fallbackState,
    guild_id: params.get('guild_id'),
    code: params.get('code'),
  };
}

/** State query param of the authorize / invite URL the backend just issued. */
export function extractStateFromAuthorizeUrl(authorizeUrl: string): string | null {
  try {
    return new URL(authorizeUrl).searchParams.get('state');
  } catch {
    return null;
  }
}

function queryParamsOf(raw: string): URLSearchParams {
  try {
    return new URL(raw).searchParams;
  } catch {
    const query = raw.startsWith('?') ? raw.slice(1) : raw;
    return new URLSearchParams(query);
  }
}
