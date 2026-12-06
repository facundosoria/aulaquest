// Help center preview: the structured manual (`/api/llm/v1/help/**`) is served by the mock server
// (`npm run mock:auth`, port 8001); everything else keeps the normal local proxy. The help entry
// goes first so it wins over the generic `/api/llm` one. Run the front with `npm run dev:help-mock`.
const base = require('./proxy.conf.cjs');

module.exports = {
  ...base,
  // Replaces the help entry of `proxy.conf.cjs` in place, so it keeps its place before `/api/llm`.
  '/api/llm/v1/help': { target: 'http://localhost:8001', secure: false, changeOrigin: true },
};
