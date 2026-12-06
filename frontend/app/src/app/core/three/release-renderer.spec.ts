import type { WebGLRenderer } from 'three';
import { describe, expect, it, vi } from 'vitest';

import { releaseRenderer } from './release-renderer';

function renderer(): { forceContextLoss: () => void; dispose: () => void } {
  return { forceContextLoss: vi.fn(), dispose: vi.fn() };
}

describe('releaseRenderer', () => {
  it('loses the context before releasing the renderer', () => {
    const fake = renderer();
    const order: string[] = [];
    vi.mocked(fake.forceContextLoss).mockImplementation(() => order.push('lost'));
    vi.mocked(fake.dispose).mockImplementation(() => order.push('disposed'));

    releaseRenderer(fake as unknown as WebGLRenderer);

    expect(order).toEqual(['lost', 'disposed']);
  });

  it('still releases the renderer when the context was already lost', () => {
    const fake = renderer();
    vi.mocked(fake.forceContextLoss).mockImplementation(() => {
      throw new Error('context already lost');
    });

    expect(() => releaseRenderer(fake as unknown as WebGLRenderer)).not.toThrow();
    expect(fake.dispose).toHaveBeenCalledOnce();
  });

  it('ignores a missing renderer', () => {
    expect(() => releaseRenderer(null)).not.toThrow();
    expect(() => releaseRenderer(undefined)).not.toThrow();
  });
});
