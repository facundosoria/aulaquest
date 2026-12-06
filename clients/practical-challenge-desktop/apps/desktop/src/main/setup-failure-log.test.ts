import { describe, expect, it } from 'vitest';
import { setupFailureFields } from './setup-failure-log';

describe('setup failure diagnostics', () => {
  it('keeps the step and reason while removing credentials, headers and URL queries', () => {
    const fields = setupFailureFields('repository', {
      reason: 'internal',
      failureClass: 'ENVIRONMENT_BROKEN',
      retry: 'no',
      detail:
        'clone failed https://example.org/repo?token=abc\nAuthorization: Bearer hidden\ntoken=secret',
    });
    expect(fields).toMatchObject({ step: 'repository', reason: 'internal' });
    expect(fields.detail).toContain('clone failed https://example.org/repo?');
    expect(fields.detail).not.toMatch(/abc|hidden|secret|Authorization/);
  });

  it('removes serialized headers as well', () => {
    const fields = setupFailureFields('repository', {
      reason: 'internal',
      failureClass: 'ENVIRONMENT_BROKEN',
      retry: 'no',
      detail: '{"headers":{"custom":"private"}}',
    });
    expect(fields.detail).not.toContain('private');
  });
});
