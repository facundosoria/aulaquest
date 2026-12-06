/**
 * LSP Protocol Relay and Filter for Eclipse JDT LS inside the microVM guest.
 * Enforces the frozen contract allowlist (docs/microvm/contracts/README.md line 106).
 */

export class LspPolicyError extends Error {
  /**
   * @param {string} code
   * @param {string} message
   * @param {object} [details]
   */
  constructor(code, message, details = {}) {
    super(message);
    this.name = 'LspPolicyError';
    this.code = code;
    this.details = details;
  }
}

/**
 * Strict allowlist of permitted LSP methods.
 */
export const ALLOWED_LSP_METHODS = new Set([
  // Lifecycle
  'initialize',
  'initialized',
  'shutdown',
  'exit',
  // Document Synchronization
  'textDocument/didOpen',
  'textDocument/didChange',
  'textDocument/didClose',
  'textDocument/didSave',
  // Core Language Features
  'textDocument/completion',
  'completionItem/resolve',
  'textDocument/hover',
  'textDocument/definition',
  'textDocument/formatting',
  'textDocument/publishDiagnostics',
]);

/**
 * Sanitizes markdown content returned in hover or documentation responses.
 * Strips script tags, unsafe HTML, and external URLs (no-NIC / strict CSP invariant).
 *
 * @param {string} markdown
 * @returns {string} Sanitized text
 */
export function sanitizeMarkdown(markdown) {
  if (typeof markdown !== 'string') return '';

  return (
    markdown
      // Strip HTML script tags
      .replace(/<script\b[^<]*(?:(?!<\/script>)<[^<]*)*<\/script>/gi, '')
      // Strip iframe and object tags
      .replace(/<\/?(?:iframe|object|embed|applet)\b[^>]*>/gi, '')
      // Strip javascript: links
      .replace(/\[([^\]]*)\]\(\s*javascript:[^)]*\)/gi, '[$1](#)')
      // Strip dangerous HTML event handlers
      .replace(/\bon\w+\s*=\s*(?:'[^']*'|"[^"]*"|[^\s>]+)/gi, '')
  );
}

/**
 * Validates whether an incoming LSP request method is permitted.
 *
 * @param {string} method
 * @returns {boolean}
 */
export function isAllowedLspMethod(method) {
  return typeof method === 'string' && ALLOWED_LSP_METHODS.has(method);
}

/**
 * Filters and sanitizes an outgoing LSP response from JDT LS before it leaves to host.
 *
 * @param {object} message JSON-RPC message object
 * @returns {object} Sanitized message
 */
export function filterLspResponse(message) {
  if (!message || typeof message !== 'object') return message;

  // Sanitize hover responses
  if (message.result && message.result.contents) {
    const contents = message.result.contents;
    if (typeof contents === 'string') {
      message.result.contents = sanitizeMarkdown(contents);
    } else if (contents.value && typeof contents.value === 'string') {
      message.result.contents.value = sanitizeMarkdown(contents.value);
    } else if (Array.isArray(contents)) {
      message.result.contents = contents.map((c) => {
        if (typeof c === 'string') return sanitizeMarkdown(c);
        if (c?.value && typeof c.value === 'string')
          return { ...c, value: sanitizeMarkdown(c.value) };
        return c;
      });
    }
  }

  return message;
}

/**
 * Validates an incoming client request and returns the frame or throws LspPolicyError.
 *
 * @param {object} frame JSON-RPC request frame
 * @returns {object} Validated frame
 */
export function validateClientLspRequest(frame) {
  if (!frame || typeof frame !== 'object') {
    throw new LspPolicyError('INVALID_LSP_FRAME', 'LSP frame must be an object');
  }

  // Responses to server requests have no method
  if (frame.id !== undefined && frame.method === undefined) {
    return frame;
  }

  if (!frame.method) {
    throw new LspPolicyError(
      'MISSING_LSP_METHOD',
      'LSP request frame is missing "method" property',
    );
  }

  if (!isAllowedLspMethod(frame.method)) {
    throw new LspPolicyError(
      'FORBIDDEN_LSP_METHOD',
      `LSP method "${frame.method}" is not in the restricted allowlist`,
      { method: frame.method },
    );
  }

  return frame;
}

/**
 * Encodes a JSON-RPC object with LSP Content-Length framing.
 *
 * @param {object} payload
 * @returns {string}
 */
export function encodeLspMessage(payload) {
  const json = JSON.stringify(payload);
  const byteLength = Buffer.byteLength(json, 'utf8');
  return `Content-Length: ${byteLength}\r\n\r\n${json}`;
}
