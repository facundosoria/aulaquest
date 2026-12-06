/** Port the local mock server listens on when no preview asked for another one. */
export const DEFAULT_MOCK_PORT = 8001;

/**
 * Port of the local mock server. Two previews name it differently: the launch preview (WP4) reads
 * `MOCK_SERVER_PORT` and the practical authoring preview (WP3) reads `MOCK_AUTH_PORT`. Both names
 * are accepted so both recipes keep working once the branches meet, with `MOCK_SERVER_PORT` taking
 * precedence when the two are set. Anything that is not a number falls back to the default.
 * @param env environment to read, `process.env` by default
 * @returns the port to listen on
 */
export function resolveMockPort(env = process.env) {
  return Number(env.MOCK_SERVER_PORT ?? env.MOCK_AUTH_PORT) || DEFAULT_MOCK_PORT;
}
