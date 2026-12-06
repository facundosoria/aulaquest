import { describe, expect, it, vi } from 'vitest';
import { dockerRegistryReachable } from './registry-readiness';
describe('integration registry availability', () => {
  it('skips an offline registry and service errors, but accepts its authentication challenge', async () => {
    const offline = vi.fn<typeof fetch>().mockRejectedValue(new Error('offline'));
    expect(await dockerRegistryReachable(offline)).toBe(false);
    const broken = vi.fn<typeof fetch>().mockResolvedValue(new Response('', { status: 503 }));
    expect(await dockerRegistryReachable(broken)).toBe(false);
    const reachable = vi.fn<typeof fetch>().mockResolvedValue(new Response('', { status: 401 }));
    expect(await dockerRegistryReachable(reachable)).toBe(true);
    expect(reachable.mock.calls[0]?.[0]).toBe('https://registry-1.docker.io/v2/');
    expect(reachable.mock.calls[0]?.[1]?.signal).toBeInstanceOf(AbortSignal);
  });
});
