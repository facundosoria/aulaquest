// Isolated P01 preview: all API requests stay on the local mock server.
//
// Two env names configure the mock port here and in mock-server/server.mjs, so both preview recipes
// keep working after the branches meet: MOCK_SERVER_PORT (this launch preview, preferred when both
// are set) and MOCK_AUTH_PORT (the practical authoring preview). Default: 8001.
//
// Same normalisation as mock-server/mock-port.mjs, kept in line by the proxy tests in
// mock-server/mock-port.spec.mjs: an empty or non-numeric value falls back to the default instead of
// producing `http://localhost:` or `http://localhost:abc`.
const rawPort = process.env.MOCK_SERVER_PORT ?? process.env.MOCK_AUTH_PORT;
const port = Number(rawPort) || 8001;
module.exports = {
  '/api': {
    target: `http://localhost:${port}`,
    secure: false,
    changeOrigin: true,
  },
};
