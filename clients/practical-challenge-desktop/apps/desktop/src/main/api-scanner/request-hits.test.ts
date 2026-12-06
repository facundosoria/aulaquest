import { createRequire } from 'node:module';
import { beforeAll, describe, expect, it } from 'vitest';
import { createGrammarLoader, resolveGrammarAssets } from './grammar';
import { DEFAULT_SCAN_LIMITS, createRouteScanner } from './scanner';
import type { ScanResult } from './route-types';

// `routesFromHits` is private to the extractors, so it is exercised through the scanner with the
// shapes of handler that decide how a comparison is scoped (an `if` block vs its `else` branch).
const require = createRequire(import.meta.url);
const assets = resolveGrammarAssets((id) => require.resolve(id));
const scan = (files: Record<string, string>): Promise<ScanResult> =>
  createRouteScanner(createGrammarLoader(assets), DEFAULT_SCAN_LIMITS).scan(
    Object.entries(files).map(([path, content]) => ({ path, content })),
  );
const list = (result: ScanResult): string[] =>
  result.routes.map((route) => `${route.method} ${route.path}${route.partial ? ' (partial)' : ''}`);

beforeAll(async () => {
  await scan({ 'Warm.java': 'class Warm {}' });
});

describe('request comparisons grouped into routes', () => {
  it('Java: a path compared with startsWith becomes a partial wildcard route', async () => {
    const result = await scan({
      'Main.java': `
class Main {
  void run(HttpServer server) {
    server.createContext("/", ex -> {
      if (ex.getRequestURI().getPath().startsWith("/files/")) {
        serve(ex);
      }
    });
  }
}`,
    });
    expect(list(result)).toEqual(['ANY /files/* (partial)']);
  });

  it('Java: methods compared in an if do not leak into a path of another if', async () => {
    const result = await scan({
      'Main.java': `
class Main {
  void run(HttpServer server) {
    server.createContext("/", ex -> {
      String path = ex.getRequestURI().getPath();
      if (path.equals("/a")) {
        if ("GET".equals(ex.getRequestMethod())) { ok(ex); }
      }
      if (path.equals("/b")) {
        if ("POST".equals(ex.getRequestMethod())) { ok(ex); }
      }
    });
  }
}`,
    });
    const routes = list(result);
    expect(routes).toContain('GET /a');
    expect(routes).toContain('POST /b');
    expect(routes).not.toContain('POST /a');
    expect(routes).not.toContain('GET /b');
  });

  it('Java: the same method and path declared twice collapse into one route', async () => {
    const result = await scan({
      'Main.java': `
class Main {
  void run(HttpServer server) {
    server.createContext("/dup", ex -> {
      if ("GET".equals(ex.getRequestMethod())) { a(ex); }
      if ("GET".equals(ex.getRequestMethod())) { b(ex); }
    });
  }
}`,
    });
    expect(list(result)).toEqual(['GET /dup']);
  });
});
