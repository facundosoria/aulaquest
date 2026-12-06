import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import { beforeAll, describe, expect, it } from 'vitest';
import { createGrammarLoader, resolveGrammarAssets } from './grammar';
import { DEFAULT_SCAN_LIMITS, createRouteScanner, isScannable } from './scanner';
import type { ScanResult } from './route-types';

const require = createRequire(import.meta.url);
const assets = resolveGrammarAssets((id) => require.resolve(id));
const scanner = createRouteScanner(createGrammarLoader(assets));

const scan = (files: Record<string, string>, limits = DEFAULT_SCAN_LIMITS): Promise<ScanResult> =>
  createRouteScanner(createGrammarLoader(assets), limits).scan(
    Object.entries(files).map(([path, content]) => ({ path, content })),
  );

const list = (result: ScanResult): string[] =>
  result.routes.map((route) => `${route.method} ${route.path}`);

const fixture = (relative: string): string =>
  readFileSync(
    fileURLToPath(new URL(`./fixtures/templates/${relative}.fixture`, import.meta.url)),
    'utf8',
  );

beforeAll(async () => {
  // Calienta el parser una vez: la primera carga del WASM es la parte lenta.
  await scanner.scan([{ path: 'Warm.java', content: 'class Warm {}' }]);
});

describe('Java: HttpServer del JDK', () => {
  it('lambda handler that compares the method with equals', async () => {
    const result = await scan({
      'src/Main.java': `
public class Main {
  public static void main(String[] args) throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress(8080), 0);
    server.createContext("/ping", exchange -> {
      if ("GET".equals(exchange.getRequestMethod())) {
        respond(exchange, "pong");
      }
    });
    server.start();
  }
}`,
    });
    expect(list(result)).toEqual(['GET /ping']);
    expect(result.routes[0]).toMatchObject({ file: 'src/Main.java', line: 5, partial: false });
  });

  it('anonymous class with equalsIgnoreCase on the method', async () => {
    const result = await scan({
      'src/Main.java': `
class Main {
  void run(HttpServer server) {
    server.createContext("/students", new HttpHandler() {
      public void handle(HttpExchange ex) {
        if (ex.getRequestMethod().equalsIgnoreCase("post")) { }
      }
    });
  }
}`,
    });
    expect(list(result)).toEqual(['POST /students']);
  });

  it('a class that implements HttpHandler, with no method comparison, accepts any method', async () => {
    const result = await scan({
      'src/Main.java': `
class Main {
  void run(HttpServer server) { server.createContext("/health", new HealthHandler()); }
}
class HealthHandler implements HttpHandler {
  public void handle(HttpExchange ex) { ex.sendResponseHeaders(200, 0); }
}`,
    });
    expect(list(result)).toEqual(['ANY /health']);
  });

  it('method reference handler with a switch on the method', async () => {
    const result = await scan({
      'src/Main.java': `
class Main {
  void run(HttpServer server) { server.createContext("/items", this::items); }
  void items(HttpExchange ex) {
    switch (ex.getRequestMethod()) {
      case "GET": list(ex); break;
      case "DELETE": remove(ex); break;
      default: ex.sendResponseHeaders(405, -1);
    }
  }
}`,
    });
    expect(list(result)).toEqual(['GET /items', 'DELETE /items']);
  });

  it('subroutes compared on the request path, each with the methods of its own branch', async () => {
    const result = await scan({
      'src/Main.java': `
class Main {
  void run(HttpServer server) {
    server.createContext("/api", ex -> {
      String path = ex.getRequestURI().getPath();
      String method = ex.getRequestMethod();
      if (path.equals("/api/a") && method.equals("GET")) {
      } else if (path.startsWith("/api/b/")) {
        if (method.equals("POST")) { }
      }
    });
  }
}`,
    });
    expect(list(result)).toEqual(['GET /api/a', 'POST /api/b/*']);
    expect(result.routes[1]?.partial).toBe(true);
  });

  it('resolves constants of the same file and concatenations of literals', async () => {
    const result = await scan({
      'src/Main.java': `
class Main {
  static final String BASE = "/api";
  static final String STUDENTS = BASE + "/students";
  void run(HttpServer server, String prefix) {
    server.createContext(STUDENTS, ex -> { });
    server.createContext("/v" + "1/ping", ex -> { });
    server.createContext(prefix + "/x", ex -> { });
  }
}`,
    });
    expect(list(result)).toEqual(['ANY /api/students', 'ANY /v1/ping', 'ANY /*/x']);
    expect(result.routes.map((route) => route.partial)).toEqual([false, false, true]);
  });

  it('skips a file that does not parse, records it, and keeps the others', async () => {
    const result = await scan({
      'src/Broken.java': 'class Broken { void m( { server.createContext("/x", ex -> {',
      'src/Fine.java': 'class Fine { void m(HttpServer s) { s.createContext("/ok", ex -> { }); } }',
    });
    expect(list(result)).toEqual(['ANY /ok']);
    expect(result.skipped).toEqual([{ file: 'src/Broken.java', reason: 'parse-error' }]);
  });
});

describe('Java: Spring', () => {
  it('class prefix, arrays of paths, request mapping verbs and a mapping without path', async () => {
    const result = await scan({
      'src/C.java': `
@RestController
@RequestMapping("/api")
class C {
  @GetMapping({"/a", "/b"}) String a() { return ""; }
  @PostMapping("/c") void c() { }
  @RequestMapping(value = "/d", method = RequestMethod.PUT) void d() { }
  @RequestMapping("/e") void e() { }
  @DeleteMapping void f() { }
}`,
    });
    expect(list(result)).toEqual([
      'GET /api/a',
      'GET /api/b',
      'POST /api/c',
      'PUT /api/d',
      'ANY /api/e',
      'DELETE /api',
    ]);
  });

  it('several class prefixes multiply with the method paths', async () => {
    const result = await scan({
      'src/C.java': `
@RequestMapping({"/v1", "/v2"})
class C { @GetMapping("/x") void x() { } }`,
    });
    expect(list(result)).toEqual(['GET /v1/x', 'GET /v2/x']);
  });

  it('keeps a constant as the path and marks an unknown one as partial', async () => {
    const result = await scan({
      'src/C.java': `
class C {
  static final String ROOT = "/root";
  @GetMapping(ROOT + "/one") void one() { }
  @GetMapping(Other.PATH) void two() { }
}`,
    });
    expect(list(result)).toEqual(['GET /root/one', 'GET /*']);
    expect(result.routes.map((route) => route.partial)).toEqual([false, true]);
  });
});

describe('C#: HttpListener', () => {
  it('prefix as the base plus a switch on the path with the method of each branch', async () => {
    const result = await scan({
      'Program.cs': `
using System.Net;
var listener = new HttpListener();
listener.Prefixes.Add("http://+:8080/api/");
listener.Start();
while (true) {
  var ctx = listener.GetContext();
  var req = ctx.Request;
  switch (req.Url.AbsolutePath) {
    case "/api/ping":
      if (req.HttpMethod == "GET") { }
      break;
    case "/api/echo":
      if (req.HttpMethod.Equals("POST")) { }
      break;
  }
}`,
    });
    expect(list(result)).toEqual(['GET /api/ping', 'POST /api/echo']);
  });

  it('only a prefix: the base path, any method', async () => {
    const result = await scan({
      'Program.cs': `
var listener = new HttpListener();
listener.Prefixes.Add("http://localhost:5000/");
var other = new HttpListener();
other.Prefixes.Add("http://+:8080/api/");`,
    });
    expect(list(result)).toEqual(['ANY /', 'ANY /api']);
  });

  it('comparisons with == and Equals on RawUrl, and StartsWith as a partial route', async () => {
    const result = await scan({
      'Server.cs': `
class Server {
  void Handle(HttpListenerContext ctx) {
    var req = ctx.Request;
    var url = req.RawUrl;
    if (url == "/students" && req.HttpMethod == "GET") { }
    else if (url.StartsWith("/students/") && req.HttpMethod == "DELETE") { }
  }
  void Start() { var l = new HttpListener(); l.Prefixes.Add("http://+:8080/"); }
}`,
    });
    expect(list(result)).toEqual(['GET /students', 'DELETE /students/*']);
  });
});

describe('C#: minimal API', () => {
  it('MapGet and friends, MapGroup chained and in a variable, nested groups, MapMethods', async () => {
    const result = await scan({
      'Program.cs': `
var app = WebApplication.CreateBuilder(args).Build();
app.MapGet("/ping", () => "pong");
app.MapGroup("/api").MapPost("/students", () => 1).WithName("create");
var students = app.MapGroup("/students").WithTags("s");
students.MapGet("/", () => 1);
students.MapGet("/{id}", (int id) => id);
students.MapDelete("/{id}", (int id) => 1);
var v1 = app.MapGroup("/v1");
var inner = v1.MapGroup("/inner");
inner.MapPut("/z", () => 1);
app.MapMethods("/multi", new[] { "GET", "POST" }, () => 1);
app.Run();`,
    });
    expect(list(result)).toEqual([
      'GET /ping',
      'POST /api/students',
      'GET /students',
      'GET /students/{id}',
      'DELETE /students/{id}',
      'PUT /v1/inner/z',
      'GET /multi',
      'POST /multi',
    ]);
  });

  it('Map*Endpoints extension methods in another file take the prefix of their call site', async () => {
    const result = await scan({
      'Program.cs': `
var app = WebApplication.CreateBuilder(args).Build();
app.MapStudentEndpoints();
app.MapGroup("/api").MapHealth();
app.Run();`,
      'Students/Endpoints.cs': `
public static class Endpoints {
  public static IEndpointRouteBuilder MapStudentEndpoints(this IEndpointRouteBuilder app) {
    app.MapGet("/students", () => 1);
    return app;
  }
  public static RouteGroupBuilder MapHealth(this RouteGroupBuilder g) {
    g.MapGet("/health", () => 1);
    return g;
  }
  public static void MapUnused(this IEndpointRouteBuilder app) { app.MapGet("/unused", () => 1); }
}`,
    });
    expect(list(result)).toEqual(['GET /students', 'GET /api/health', 'GET /unused']);
  });

  it('resolves const strings and interpolations, and marks the rest as partial', async () => {
    const result = await scan({
      'Program.cs': `
const string Base = "/api";
var app = WebApplication.CreateBuilder(args).Build();
app.MapGet($"{Base}/e", () => 1);
app.MapGet(Base + "/f", () => 1);
app.MapGet(prefix + "/g", () => 1);`,
    });
    expect(list(result)).toEqual(['GET /api/e', 'GET /api/f', 'GET /*/g']);
    expect(result.routes.map((route) => route.partial)).toEqual([false, false, true]);
  });
});

describe('C#: ASP.NET controllers', () => {
  it('[controller] token, verbs with templates, an absolute template and a bare Route', async () => {
    const result = await scan({
      'Controllers/StudentsController.cs': `
[ApiController]
[Route("api/[controller]")]
public class StudentsController : ControllerBase {
  [HttpGet] public IActionResult All() => Ok();
  [HttpGet("{id}")] public IActionResult One(int id) => Ok();
  [HttpPost] public IActionResult Create() => Ok();
  [HttpDelete("/absolute/{id}")] public IActionResult Del(int id) => Ok();
  [Route("any")] public IActionResult Any() => Ok();
}`,
    });
    expect(list(result)).toEqual([
      'GET /api/Students',
      'GET /api/Students/{id}',
      'POST /api/Students',
      'DELETE /absolute/{id}',
      'ANY /api/Students/any',
    ]);
  });
});

describe('Real code of the web templates (pinned commits)', () => {
  it.each(['spring-boot', 'spring-boot-jpa-h2'])('%s serves GET /students', async (stack) => {
    const path = 'src/main/java/ar/edu/utn/student/StudentController.java';
    const result = await scan({ [path]: fixture(`${stack}/${path}`) });
    expect(list(result)).toEqual(['GET /students']);
    expect(result.routes[0]?.line).toBe(19);
  });

  it.each(['aspnet-core', 'aspnet-core-efcore-sqlite'])(
    '%s: the endpoints come through the extension methods called from Program.cs',
    async (stack) => {
      const names = [
        'src/Exercise/Program.cs',
        'src/Exercise/Health/HealthEndpoints.cs',
        'src/Exercise/Students/StudentEndpoints.cs',
      ];
      const result = await scan(
        Object.fromEntries(names.map((name) => [name, fixture(`${stack}/${name}`)])),
      );
      expect(list(result)).toEqual(['GET /health', 'GET /students', 'POST /students']);
      expect(result.skipped).toEqual([]);
    },
  );
});

describe('scope and limits', () => {
  it('ignores tests, build output, the front and node_modules', async () => {
    const route = 'class A { void m(HttpServer s) { s.createContext("/x", ex -> { }); } }';
    const result = await scan({
      'src/main/A.java': route,
      'src/test/java/ATest.java': route,
      'tests/reference/B.java': route,
      'visible/C.java': route,
      'target/classes/D.java': route,
      'frontend/E.java': route,
      'bin/F.cs': 'app.MapGet("/y", () => 1);',
      'obj/G.cs': 'app.MapGet("/y", () => 1);',
      'notes.txt': route,
    });
    expect(result.routes.map((r) => r.file)).toEqual(['src/main/A.java']);
    expect(isScannable('src/main/A.java')).toBe(true);
    expect(isScannable('node_modules/x/A.java')).toBe(false);
  });

  it('skips and records a file over the size limit and the files over the count limit', async () => {
    const source = 'class A { void m(HttpServer s) { s.createContext("/x", ex -> { }); } }';
    const result = await scan(
      { 'a/A.java': source, 'b/B.java': source, 'c/Big.java': `${source}${' '.repeat(2000)}` },
      { ...DEFAULT_SCAN_LIMITS, maxFileBytes: 1000, maxFiles: 1 },
    );
    expect(result.routes.map((r) => r.file)).toEqual(['a/A.java']);
    expect(result.skipped).toEqual([
      { file: 'b/B.java', reason: 'limit' },
      { file: 'c/Big.java', reason: 'too-large' },
    ]);
  });

  it('stops when the time budget is over and says which files were left', async () => {
    const source = 'class A { void m(HttpServer s) { s.createContext("/x", ex -> { }); } }';
    let now = 0;
    const timed = createRouteScanner(
      createGrammarLoader(assets),
      { ...DEFAULT_SCAN_LIMITS, budgetMs: 10 },
      () => {
        now += 20;
        return now;
      },
    );
    const result = await timed.scan([{ path: 'A.java', content: source }]);
    expect(result.routes).toEqual([]);
    expect(result.skipped).toEqual([{ file: 'A.java', reason: 'limit' }]);
  });

  it('never throws on code it does not understand', async () => {
    const result = await scan({
      'A.java': 'class A { void m() { server.createContext(); server.createContext(1, 2, 3); } }',
      'B.cs': 'app.MapGet(); app.MapGroup(); x.MapGet(1, 2);',
    });
    expect(result.skipped).toEqual([]);
    expect(Array.isArray(result.routes)).toBe(true);
  });
});
