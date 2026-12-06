// Shared-gateway development profile (issue #2739).
// Run: npx ng serve --proxy-config proxy.conf.gateway.cjs
// GATEWAY_URL optionally selects another HTTP(S) gateway origin.
// Only Courses content-creation upload.upload_url values from that gateway's
// /_s3/ prefix become relative. Signed paths and query strings remain unchanged.
// The /_s3 proxy restores the gateway Host and strips session authentication.
// External storage URLs keep requiring their own CORS configuration.
// No production code, shared service, CORS policy or TLS protection is changed.
const { createGatewayProxy } = require('./scripts/dev/gateway-upload-proxy.cjs');
const remote = require('./proxy.remote.json');

module.exports = createGatewayProxy(process.env.GATEWAY_URL || remote['/api'].target);
