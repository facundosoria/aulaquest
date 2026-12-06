import { describe, expect, it } from 'vitest';

import { editorGatewayDevImage, egressProxyDevImage } from './integration-dev-images';

describe('integration dev image sources', () => {
  it('exposes a resolver for the egress proxy and for the editor gateway', () => {
    expect(typeof egressProxyDevImage.resolve).toBe('function');
    expect(typeof editorGatewayDevImage.resolve).toBe('function');
  });
});
