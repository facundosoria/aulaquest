// Professor demo profile: every `/api` call goes to the mock server, started with
// `npm run mock:professor` (`--professor`), so the professor screens show demo data
// without any backend. Run the front with `npm run dev:professor-mock` and sign in at
// /o/tup/login as usuario3@example.com / profesor123 (2FA 000000).
module.exports = {
  '/api': { target: 'http://localhost:8001', secure: false, changeOrigin: true },
};
