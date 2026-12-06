const { gunzipSync, inflateSync, brotliDecompressSync } = require('node:zlib');

/** Keep the signed path/query byte-for-byte; only replace the configured gateway origin. */
function localUploadUrl(value, gatewayOrigin) {
  if (typeof value !== 'string') return value;
  try {
    const parsed = new URL(value);
    if (parsed.origin !== gatewayOrigin || parsed.username || parsed.password || parsed.hash) {
      return value;
    }
    const path = value.replace(/^https?:\/\/[^/]+/i, '');
    return path.startsWith('/_s3/') ? path : value;
  } catch {
    return value;
  }
}

/** Only the actual Courses wire field is changed, leaving every other response field intact. */
function rewriteUpload(body, origin) {
  if (!body || typeof body !== 'object' || !body.upload) return body;
  const upload = body.upload;
  const local = localUploadUrl(upload.upload_url, origin);
  if (local === upload.upload_url) return body;
  return { ...body, upload: { ...upload, upload_url: local } };
}

function decodedBody(buffer, encoding) {
  switch (encoding) {
    case 'gzip':
      return gunzipSync(buffer);
    case 'deflate':
      return inflateSync(buffer);
    case 'br':
      return brotliDecompressSync(buffer);
    default:
      return buffer;
  }
}

/** Development-only Vite/Angular proxy; never imported by the application bundle. */
function createGatewayProxy(target) {
  const gateway = new URL(target);
  if (
    !['http:', 'https:'].includes(gateway.protocol) ||
    gateway.username ||
    gateway.password ||
    gateway.pathname !== '/' ||
    gateway.search ||
    gateway.hash
  ) {
    throw new Error('GATEWAY_URL must be an HTTP(S) origin without credentials or a path.');
  }
  const common = {
    target: gateway.origin,
    changeOrigin: true,
    secure: true,
    cookieDomainRewrite: { '*': '' },
  };
  return {
    // Only content creation needs response rewriting; other API streams stay untouched.
    '^/api/course/course-cohorts/[^/]+/contents(?:\\?|$)': {
      ...common,
      selfHandleResponse: true,
      configure(proxy) {
        proxy.on('proxyRes', (upstream, req, res) => {
          const headers = { ...upstream.headers };
          if (headers['set-cookie']) {
            headers['set-cookie'] = headers['set-cookie'].map(cookie =>
              cookie.replace(/;\s*domain=[^;]+/gi, ''),
            );
          }
          const status = upstream.statusCode || 502;
          if (
            req.method !== 'POST' ||
            status < 200 ||
            status >= 300 ||
            !String(headers['content-type']).includes('application/json')
          ) {
            res.writeHead(status, headers);
            upstream.pipe(res);
            return;
          }
          const chunks = [];
          upstream.on('data', chunk => chunks.push(chunk));
          upstream.on('error', () => res.destroy());
          upstream.on('end', () => {
            let buffer = Buffer.concat(chunks);
            try {
              const original = JSON.parse(
                decodedBody(buffer, headers['content-encoding']).toString('utf8'),
              );
              const rewritten = rewriteUpload(original, gateway.origin);
              if (rewritten !== original) {
                buffer = Buffer.from(JSON.stringify(rewritten));
                delete headers['content-encoding'];
                delete headers.etag;
                delete headers['content-md5'];
              }
            } catch {
              // Preserve malformed/unknown responses instead of inventing an API response.
            }
            delete headers['transfer-encoding'];
            headers['content-length'] = String(buffer.length);
            res.writeHead(status, headers);
            res.end(buffer);
          });
        });
      },
    },
    '^/_s3(?:/|$)': {
      ...common,
      configure(proxy) {
        proxy.on('proxyReq', request => {
          // Storage has its own presigned authentication, independent from the session.
          request.removeHeader('cookie');
          request.removeHeader('authorization');
        });
      },
    },
    '^/api(?:/|$)': { ...common, ws: true },
  };
}

module.exports = { createGatewayProxy, localUploadUrl, rewriteUpload };
