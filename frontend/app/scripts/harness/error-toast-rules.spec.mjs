import assert from 'node:assert/strict';
import test from 'node:test';

import { findDoubleErrors } from './error-toast-rules.mjs';

const ROOT = process.cwd();

/** A service with the given members and a page that calls `method` with `call` handling it. */
function scenario({ service, page, template = '' }) {
  const files = new Map([
    [
      'src/app/things.service.ts',
      `import { HttpGenericService, skipErrorToast } from './core/http';
export class ThingsService {
  private readonly http = inject(HttpGenericService);
${service}
}`,
    ],
    [
      'src/app/things.page.ts',
      `@Component({ selector: 'app-things', templateUrl: './things.page.html' })
export class ThingsPage {
  private readonly things = inject(ThingsService);
  readonly error = signal('');
  readonly saving = signal(false);
${page}
}`,
    ],
  ]);
  return findDoubleErrors(
    files,
    path => (path.endsWith('things.page.html') ? template : undefined),
    ROOT,
  );
}

const save = `  save(): Observable<void> {
    return this.http.post<void>('/things', {});
  }`;

test('flags a loud request whose caller shows its failure', () => {
  const findings = scenario({
    service: save,
    page: `  run(): void {
    this.things.save().subscribe({ error: () => this.error.set('No se pudo guardar') });
  }`,
  });
  assert.equal(findings.length, 1);
  assert.equal(findings[0].target, 'ThingsService.save');
  assert.equal(findings[0].kind, 'error shown by the caller');
});

test('flags a loud request whose caller absorbs its failure', () => {
  const findings = scenario({
    service: save,
    page: `  run(): void {
    this.things.save().pipe(catchError(() => of(null))).subscribe();
  }`,
  });
  assert.equal(findings.length, 1);
  assert.equal(findings[0].kind, 'error absorbed by the caller');
});

test('leaves a handler that only resets state: the toast is the one notice', () => {
  const findings = scenario({
    service: save,
    page: `  run(): void {
    this.things.save().subscribe({ error: () => this.saving.set(false) });
  }`,
  });
  assert.deepEqual(findings, []);
});

test('accepts a request that skips the toast, directly or through a helper', () => {
  const direct = `  save(): Observable<void> {
    return this.http.post<void>('/things', {}, { context: skipErrorToast() });
  }`;
  const viaHelper = `  private ownErrors(): HttpContext {
    return new HttpContext().set(SKIP_ERROR_TOAST, true);
  }
  save(): Observable<void> {
    return this.http.post<void>('/things', {}, { context: this.ownErrors() });
  }`;
  const page = `  run(): void {
    this.things.save().subscribe({ error: () => this.error.set('No se pudo guardar') });
  }`;
  assert.deepEqual(scenario({ service: direct, page }), []);
  assert.deepEqual(scenario({ service: viaHelper, page }), []);
});

test('lets a method with options leave the choice to its caller', () => {
  const service = `  save(options?: RequestOptions): Observable<void> {
    return this.http.post<void>('/things', {}, options);
  }`;
  const quietCaller = `  run(): void {
    this.things.save({ context: skipErrorToast() }).subscribe({ error: () => this.error.set('x') });
  }`;
  const loudCaller = `  run(): void {
    this.things.save().subscribe({ error: () => this.error.set('x') });
  }`;
  assert.deepEqual(scenario({ service, page: quietCaller }), []);
  assert.equal(scenario({ service, page: loudCaller }).length, 1);
});

/** Runs the rules over the given files, with `templates` by path. */
function run(files, templates = {}) {
  return findDoubleErrors(new Map(Object.entries(files)), path => templates[path], ROOT);
}

const shows = `.subscribe({ error: () => this.error.set('No se pudo') })`;

test('counts a bare true only in the position of the quiet parameter', () => {
  const service = `  create(item: unknown, ownError?: boolean): Observable<void> {
    return ownError
      ? this.http.post<void>('/things', item, { context: skipErrorToast() })
      : this.http.post<void>('/things', item);
  }
  save(payload: unknown, options?: RequestOptions): Observable<void> {
    return this.http.post<void>('/things', payload, options);
  }`;
  assert.deepEqual(
    scenario({ service, page: `  run(): void { this.things.create({}, true)${shows}; }` }),
    [],
  );
  const unrelated = scenario({
    service,
    page: `  run(): void { this.things.save({ publish: true })${shows}; }`,
  });
  assert.equal(unrelated.length, 1);
  assert.equal(unrelated[0].target, 'ThingsService.save');
});

test('reads a context set to a variable as the caller deciding, not as quiet', () => {
  const service = `  save(options: { quiet?: boolean } = {}): Observable<void> {
    return this.http.post<void>('/things', {}, {
      context: new HttpContext().set(SKIP_ERROR_TOAST, options.quiet ?? false),
    });
  }`;
  assert.equal(
    scenario({ service, page: `  run(): void { this.things.save()${shows}; }` }).length,
    1,
  );
  assert.deepEqual(
    scenario({ service, page: `  run(): void { this.things.save({ quiet: true })${shows}; }` }),
    [],
  );
});

test('tells apart two classes of the same name by the import of the caller', () => {
  const loud = `export class ThingsService {
  private readonly http = inject(HttpGenericService);
  save(): Observable<void> { return this.http.post<void>('/things', {}); }
}`;
  const quiet = `export class ThingsService {
  private readonly http = inject(HttpGenericService);
  save(): Observable<void> {
    return this.http.post<void>('/things', {}, { context: skipErrorToast() });
  }
}`;
  const page = from => `import { ThingsService } from '${from}';
export class ThingsPage {
  private readonly things = inject(ThingsService);
  readonly error = signal('');
  run(): void { this.things.save()${shows}; }
}`;
  const files = page_ => ({
    'src/app/loud/things.service.ts': loud,
    'src/app/quiet/things.service.ts': quiet,
    'src/app/things.page.ts': page_,
  });
  assert.equal(run(files(page('./loud/things.service'))).length, 1);
  assert.deepEqual(run(files(page('./quiet/things.service'))), []);
});

test('follows inject(X).method(), stores and HttpClient', () => {
  const service = `export class ThingsService {
  private readonly http = inject(HttpGenericService);
  listResource(): HttpResourceRef<string[] | undefined> {
    return this.http.resource<string[]>(() => '/things');
  }
  save(): Observable<void> { return this.http.postResponse<void>('/things', {}); }
}`;
  const field = run(
    {
      'src/app/things.service.ts': service,
      'src/app/things.page.ts': `@Component({ templateUrl: './things.page.html' })
export class ThingsPage {
  readonly list = inject(ThingsService).listResource();
}`,
    },
    { 'src/app/things.page.html': '@if (list.error()) { <app-error-state /> }' },
  );
  assert.equal(field.length, 1);
  assert.equal(field[0].kind, 'resource error shown');

  const store = run({
    'src/app/things.service.ts': service,
    'src/app/things.store.ts': `export const ThingsStore = signalStore(
  withMethods((store, things = inject(ThingsService)) => ({
    save(): void {
      things.save().subscribe({ error: () => patchState(store, { error: 'No se pudo' }) });
    },
  })),
);`,
  });
  assert.equal(store.length, 1);
  assert.equal(store[0].caller, 'ThingsStore');

  const client = run({
    'src/app/things.page.ts': `export class ThingsPage {
  private readonly http = inject(HttpClient);
  readonly error = signal('');
  run(): void { this.http.get('/things')${shows}; }
}`,
  });
  assert.equal(client.length, 1);
  assert.equal(client[0].target, 'HttpClient.get');
});

test('reads a quiet local only in the function that declares it', () => {
  const service = `  save(options?: RequestOptions): Observable<void> {
    return this.http.post<void>('/things', {}, options);
  }`;
  const findings = scenario({
    service,
    page: `  quietRun(): void {
    const options = { context: skipErrorToast() };
    this.things.save(options)${shows};
  }
  loudRun(): void {
    const options = {};
    this.things.save(options)${shows};
  }`,
  });
  assert.equal(findings.length, 1);
  assert.equal(findings[0].caller, 'ThingsPage');
  assert.ok(findings[0].line > 8, 'the second call, in loudRun');
});

test('flags a call its caller silences while its handler tells nothing', () => {
  const service = `  save(options?: RequestOptions): Observable<void> {
    return this.http.post<void>('/things', {}, options);
  }`;
  const silent = scenario({
    service,
    page: `  run(): void {
    this.things.save({ context: skipErrorToast() }).subscribe({ error: () => this.saving.set(false) });
  }`,
  });
  assert.equal(silent.length, 1);
  assert.equal(silent[0].kind, 'quiet, but the handler does not tell the failure');
  assert.deepEqual(
    scenario({
      service,
      page: `  run(): void { this.things.save({ context: skipErrorToast() })${shows}; }`,
    }),
    [],
  );
});

test('reads a handler that delegates the message, and a typed of() as absorbing', () => {
  const delegated = scenario({
    service: save,
    page: `  run(): void {
    this.things.save().subscribe({ error: () => this.fail() });
  }
  private fail(): void {
    this.error.set('No se pudo guardar');
  }`,
  });
  assert.equal(delegated.length, 1);
  assert.equal(delegated[0].kind, 'error shown by the caller');
  const absorbed = scenario({
    service: save,
    page: `  run(): void {
    this.things.save().pipe(catchError(() => of<null>(null))).subscribe();
  }`,
  });
  assert.equal(absorbed.length, 1);
  assert.equal(absorbed[0].kind, 'error absorbed by the caller');
});

test('checks every caller of a method that silences its own request', () => {
  const service = `  save(): Observable<void> {
    return this.http.post<void>('/things', {}, { context: skipErrorToast() });
  }`;
  assert.deepEqual(
    scenario({ service, page: `  run(): void { this.things.save()${shows}; }` }),
    [],
  );
  const silent = scenario({
    service,
    page: `  run(): void {
    this.things.save().subscribe({ error: () => this.saving.set(false) });
  }`,
  });
  assert.equal(silent.length, 1);
  assert.equal(silent[0].kind, 'quiet, but the handler does not tell the failure');
  // A method that absorbs its own failure hands its callers none.
  const absorbed = `  load(): Observable<string> {
    return this.http
      .get<string>('/things', { context: skipErrorToast() })
      .pipe(catchError(() => of('default')));
  }`;
  assert.deepEqual(
    scenario({ service: absorbed, page: `  run(): void { this.things.load().subscribe(); }` }),
    [],
  );
});

test('reads a quiet option under a condition with its default', () => {
  const page = method => `  run(): void { this.things.${method}()${shows}; }`;
  const loudByDefault = `  remove(options: { quiet?: boolean } = {}): Observable<void> {
    return this.http.delete<void>('/things', options.quiet ? { context: skipErrorToast() } : undefined);
  }`;
  const quietByDefault = `  list(options: { quiet?: boolean } = {}): Observable<string[]> {
    return this.http.get<string[]>('/things', options.quiet !== false ? { context: skipErrorToast() } : undefined);
  }`;
  assert.equal(scenario({ service: loudByDefault, page: page('remove') }).length, 1);
  assert.deepEqual(
    scenario({
      service: loudByDefault,
      page: `  run(): void { this.things.remove({ quiet: true })${shows}; }`,
    }),
    [],
  );
  assert.deepEqual(scenario({ service: quietByDefault, page: page('list') }), []);
});

test('follows a call to a method of the same class', () => {
  const findings = run({
    'src/app/things.page.ts': `export class ThingsPage {
  private readonly http = inject(HttpGenericService);
  readonly error = signal('');
  private load(): Observable<string[]> { return this.http.get<string[]>('/things'); }
  run(): void { this.load()${shows}; }
}`,
  });
  assert.equal(findings.length, 1);
  assert.equal(findings[0].target, 'ThingsPage.load');
});

test('flags a resource whose error the template shows', () => {
  const service = `  listResource(): HttpResourceRef<string[] | undefined> {
    return this.http.resource<string[]>(() => '/things');
  }`;
  const page = `  readonly list = this.things.listResource();`;
  const findings = scenario({
    service,
    page,
    template: '@if (list.error()) { <app-error-state /> }',
  });
  assert.equal(findings.length, 1);
  assert.equal(findings[0].kind, 'resource error shown');
});
