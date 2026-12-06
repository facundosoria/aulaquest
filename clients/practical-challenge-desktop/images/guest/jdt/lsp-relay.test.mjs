import test from 'node:test';
import assert from 'node:assert/strict';
import {
  isAllowedLspMethod,
  validateClientLspRequest,
  filterLspResponse,
  sanitizeMarkdown,
  encodeLspMessage,
  LspPolicyError,
} from './lsp-relay.mjs';

test('isAllowedLspMethod enforces strict allowlist from frozen contract', () => {
  // Allowed
  assert.equal(isAllowedLspMethod('initialize'), true);
  assert.equal(isAllowedLspMethod('textDocument/completion'), true);
  assert.equal(isAllowedLspMethod('textDocument/hover'), true);
  assert.equal(isAllowedLspMethod('textDocument/definition'), true);
  assert.equal(isAllowedLspMethod('textDocument/formatting'), true);
  assert.equal(isAllowedLspMethod('textDocument/publishDiagnostics'), true);
  assert.equal(isAllowedLspMethod('shutdown'), true);

  // Forbidden
  assert.equal(isAllowedLspMethod('workspace/executeCommand'), false);
  assert.equal(isAllowedLspMethod('terminal/create'), false);
  assert.equal(isAllowedLspMethod('window/showDocument'), false);
  assert.equal(isAllowedLspMethod('arbitrary/exec'), false);
});

test('validateClientLspRequest passes allowlisted methods and rejects unpermitted methods', () => {
  const validFrame = {
    jsonrpc: '2.0',
    id: 1,
    method: 'textDocument/completion',
    params: {
      textDocument: { uri: 'file:///workspace/src/App.java' },
      position: { line: 10, character: 5 },
    },
  };

  assert.equal(validateClientLspRequest(validFrame), validFrame);

  const invalidFrame = {
    jsonrpc: '2.0',
    id: 2,
    method: 'workspace/executeCommand',
    params: { command: 'shell.exec' },
  };

  assert.throws(
    () => validateClientLspRequest(invalidFrame),
    (err) => {
      assert(err instanceof LspPolicyError);
      assert.equal(err.code, 'FORBIDDEN_LSP_METHOD');
      return true;
    },
  );
});

test('sanitizeMarkdown cleans dangerous scripts, iframes, and javascript links', () => {
  const dirty = [
    '# Documentation',
    '<script>alert("xss")</script>',
    '<iframe src="http://evil.com"></iframe>',
    '[Click me](javascript:stealData())',
    '<div onclick="doBad()">Hover text</div>',
  ].join('\n');

  const clean = sanitizeMarkdown(dirty);
  assert(!clean.includes('<script>'));
  assert(!clean.includes('<iframe'));
  assert(!clean.includes('javascript:stealData()'));
  assert(!clean.includes('onclick='));
  assert(clean.includes('# Documentation'));
  assert(clean.includes('Hover text'));
});

test('filterLspResponse sanitizes hover responses', () => {
  const hoverResponse = {
    jsonrpc: '2.0',
    id: 1,
    result: {
      contents: {
        kind: 'markdown',
        value: 'Java doc: <script>evil()</script> **List**',
      },
    },
  };

  const filtered = filterLspResponse(hoverResponse);
  assert.equal(filtered.result.contents.value, 'Java doc:  **List**');
});

test('encodeLspMessage produces valid Content-Length framing', () => {
  const msg = { jsonrpc: '2.0', id: 1, result: null };
  const encoded = encodeLspMessage(msg);
  const expectedBody = JSON.stringify(msg);
  const expectedLength = Buffer.byteLength(expectedBody, 'utf8');

  assert.equal(encoded, `Content-Length: ${expectedLength}\r\n\r\n${expectedBody}`);
});
