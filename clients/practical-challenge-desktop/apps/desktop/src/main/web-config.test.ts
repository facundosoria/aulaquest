import { describe, expect, it } from 'vitest';
import { formatAccessLine, resolveWebConfig } from './web-config';

describe('resolveWebConfig', () => {
  it('is undefined unless TPI_UI is exactly web', () => {
    expect(resolveWebConfig({})).toBeUndefined();
    expect(resolveWebConfig({ TPI_UI: '' })).toBeUndefined();
    expect(resolveWebConfig({ TPI_UI: 'WEB' })).toBeUndefined();
    expect(resolveWebConfig({ TPI_UI: 'desktop' })).toBeUndefined();
  });

  it('refuses TPI_UI=web: the native window is the only supported mode', () => {
    expect(() => resolveWebConfig({ TPI_UI: 'web' })).toThrow(
      /browser mode is no longer supported/,
    );
    expect(() => resolveWebConfig({ TPI_UI: 'web', TPI_WEB_PORT: '3000' })).toThrow(
      /docs\/container-mode\.md/,
    );
  });
});

describe('formatAccessLine', () => {
  it('prints the link with the public port and the token', () => {
    expect(formatAccessLine(18080, 'abc123')).toBe(
      'Abrí este enlace en tu navegador para continuar: http://127.0.0.1:18080/?t=abc123',
    );
  });
});
