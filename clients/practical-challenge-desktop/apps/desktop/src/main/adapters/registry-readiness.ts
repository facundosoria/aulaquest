/** Docker Hub returns 401 for an unauthenticated but reachable registry API. */
export async function dockerRegistryReachable(request: typeof fetch = fetch): Promise<boolean> {
  try {
    const response = await request('https://registry-1.docker.io/v2/', {
      signal: AbortSignal.timeout(5_000),
    });
    return response.ok || response.status === 401;
  } catch {
    return false;
  }
}
