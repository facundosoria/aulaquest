import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { ComponentAddStore } from './component-add.store';
import { provideFakeLanguageCatalog } from './language-catalog-testing';
import { challengeEndpoint } from './practical-challenges.service';

const CAPABILITIES = '/api/practical-challenge/technology-catalog/composition-capabilities';
const ID = '42';
const CHALLENGE = `/api${challengeEndpoint(ID)}`;
const ZERO = '0'.repeat(40);

describe('ComponentAddStore', () => {
  let store: ComponentAddStore;
  let http: HttpTestingController;

  async function settle(): Promise<void> {
    TestBed.tick();
    await Promise.resolve();
    TestBed.tick();
  }

  async function open(status: string, compositionVersion?: number | null): Promise<void> {
    store.open(ID, compositionVersion);
    await settle();
    http.expectOne(CAPABILITIES).flush({ max_components: 4, capabilities: [] });
    http.expectOne(`${CHALLENGE}/composition`).flush({ status });
    await settle();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideFakeLanguageCatalog([], { options: [] }),
      ],
    });
    store = TestBed.inject(ComponentAddStore);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('keeps a challenge row without a composition version blocked as legacy', async () => {
    await open('ABSENT', null);
    expect(store.block()).toBe('legacy');
    expect(store.needsInitial()).toBe(false);
  });

  it('lets a new draft with a composition version ask for its first composition', async () => {
    await open('ABSENT', 1);
    expect(store.block()).toBeNull();
    expect(store.needsInitial()).toBe(true);
  });

  it('needs no initial composition once the file exists', async () => {
    await open('PRESENT', 1);
    expect(store.block()).toBeNull();
    expect(store.needsInitial()).toBe(false);
  });

  it('reads the composition status again when asked, so a saved composition stops asking for a first one', async () => {
    await open('ABSENT', 1);
    expect(store.needsInitial()).toBe(true);

    store.refreshStatus();
    await settle();
    http.expectOne(`${CHALLENGE}/composition`).flush({ status: 'PRESENT' });
    await settle();

    expect(store.needsInitial()).toBe(false);
  });

  it('asks nothing more when the status is refreshed before the first read answered', async () => {
    store.open(ID, 1);
    store.refreshStatus();
    await settle();

    http.expectOne(CAPABILITIES).flush({ max_components: 4, capabilities: [] });
    http.expectOne(`${CHALLENGE}/composition`).flush({ status: 'ABSENT' });
    await settle();
    expect(store.needsInitial()).toBe(true);
  });

  it('posts the initial preview to its own endpoint with snake_case refs and no intent', async () => {
    await open('ABSENT', 1);
    let answer: unknown;
    store
      .initialPreview(
        [
          { ref: 'refs/heads/main', sha: 'a'.repeat(40) },
          { ref: 'refs/heads/tests', sha: null },
        ],
        [{ path: 'Main.java', content: 'class Main {}' }],
      )
      .subscribe(value => (answer = value));
    const request = http.expectOne(`${CHALLENGE}/composition/initial-preview`);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      expected_refs: [
        { ref: 'refs/heads/main', sha: 'a'.repeat(40) },
        { ref: 'refs/heads/tests', sha: ZERO },
      ],
      draft: { paths: ['Main.java'], files: [{ path: 'Main.java', content: 'class Main {}' }] },
    });
    request.flush({
      status: 'PROPOSED',
      proposed_files: [{ path: '.tpi/composition.json', content: '{}' }],
    });
    expect(answer).toEqual({
      status: 'PROPOSED',
      proposedFiles: [{ path: '.tpi/composition.json', content: '{}' }],
    });
  });

  it('reads the web stacks of the capability model for the stack choice', async () => {
    store.open(ID, 1);
    await settle();
    http.expectOne(CAPABILITIES).flush({
      max_components: 4,
      capabilities: [],
      web_stacks: [
        {
          stack_id: 'java-spring-boot-h2',
          technology_id: 'java',
          framework: 'spring-boot',
          persistence: 'jpa_h2',
          available: true,
        },
        {
          stack_id: 'java-javalin-h2',
          technology_id: 'java',
          framework: 'javalin',
          persistence: 'jpa_h2',
          available: false,
          unavailable_reason: 'TEMPLATE_PIN_MISSING',
        },
      ],
    });
    http.expectOne(`${CHALLENGE}/composition`).flush({ status: 'PRESENT' });
    await settle();

    expect(store.stackOptions()).toEqual([
      {
        id: 'java-spring-boot-h2',
        technologyId: 'java',
        technology: 'Java',
        framework: 'spring-boot',
        persistence: 'jpa_h2',
        available: true,
        reasonCode: null,
      },
      {
        id: 'java-javalin-h2',
        technologyId: 'java',
        technology: 'Java',
        framework: 'javalin',
        persistence: 'jpa_h2',
        available: false,
        reasonCode: 'TEMPLATE_PIN_MISSING',
      },
    ]);
  });

  it('reads the stack catalog for a dialog that opens, even before a challenge is known', async () => {
    store.openStacks();
    await settle();
    http.expectOne(CAPABILITIES).flush({
      max_components: 4,
      capabilities: [],
      web_stacks: [{ stack_id: 'java-spring-boot-h2', technology_id: 'java', available: true }],
    });
    await settle();

    expect(store.stackOptions().map(stack => stack.id)).toEqual(['java-spring-boot-h2']);
  });

  it('reads the publish warnings of the composition with the component each one is about', async () => {
    store.open(ID, 1);
    await settle();
    http.expectOne(CAPABILITIES).flush({ max_components: 4, capabilities: [] });
    http.expectOne(`${CHALLENGE}/composition`).flush({
      status: 'PRESENT',
      warnings: [{ code: 'COMPONENT_NOT_SCORED', component_id: 'web', message: 'server text' }],
    });
    await settle();

    expect(store.warnings()).toEqual([{ code: 'COMPONENT_NOT_SCORED', componentId: 'web' }]);
  });

  it('posts the chosen stack and the example endpoints in snake_case', async () => {
    await open('PRESENT', 1);
    store
      .preview(
        {
          technologyId: 'java',
          function: 'BACKEND',
          name: 'api',
          rootPath: 'api',
          stackId: 'java-spring-boot-h2',
          includeExamples: true,
        },
        [{ ref: 'refs/heads/main', sha: 'a'.repeat(40) }],
        [{ path: 'Main.java', content: 'class Main {}' }],
      )
      .subscribe();
    const request = http.expectOne(`${CHALLENGE}/composition/scaffold-preview`);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      expected_refs: [{ ref: 'refs/heads/main', sha: 'a'.repeat(40) }],
      intent: { technology_id: 'java', function: 'BACKEND', name: 'api', root_path: 'api' },
      draft: { paths: ['Main.java'], files: [{ path: 'Main.java', content: 'class Main {}' }] },
      stack_id: 'java-spring-boot-h2',
      include_examples: true,
    });
    request.flush({ status: 'REJECTED', diagnostics: [] });
  });

  it('leaves the preview body it sent before when no stack and no examples are asked', async () => {
    await open('PRESENT', 1);
    store
      .preview({ technologyId: 'java', function: 'BACKEND', name: 'api', rootPath: 'api' }, [], [])
      .subscribe();
    const request = http.expectOne(`${CHALLENGE}/composition/scaffold-preview`);
    const body = request.request.body as Record<string, unknown>;
    expect(body).toEqual({
      expected_refs: [],
      intent: { technology_id: 'java', function: 'BACKEND', name: 'api', root_path: 'api' },
      draft: { paths: [], files: [] },
    });
    expect('stack_id' in body).toBe(false);
    expect('include_examples' in body).toBe(false);
    request.flush({ status: 'REJECTED', diagnostics: [] });
  });

  it('restoreAdded puts back the pending list of the snapshot', async () => {
    await open('PRESENT', 1);
    const before = store.addedComponents();
    store.markAdded({ id: 'web', rootPath: 'web' });
    store.markAdded({ id: 'worker', rootPath: 'worker' });
    expect(store.addedComponents().map(item => item.id)).toEqual(['web', 'worker']);

    store.restoreAdded(before);
    expect(store.addedComponents()).toEqual([]);

    store.restoreAdded([{ id: 'web', rootPath: 'web' }]);
    expect(store.existing().map(item => item.id)).toContain('web');
    expect(store.addedComponents()).toEqual([{ id: 'web', rootPath: 'web' }]);
  });

  it('publishes the component and HTTP service limits and counts the HTTP services, pending ones included', async () => {
    store.open(ID, 1);
    await settle();
    http
      .expectOne(CAPABILITIES)
      .flush({ max_components: 4, max_http_services: 2, capabilities: [] });
    http.expectOne(`${CHALLENGE}/composition`).flush({
      status: 'PRESENT',
      components: [
        {
          id: 'api',
          technology_id: 'java',
          function: 'BACKEND',
          root: 'api',
          mode: 'HTTP_SERVICE',
          stack_id: 'java-spring-boot',
        },
        { id: 'web', technology_id: 'angular', function: 'FRONTEND', root: 'web' },
      ],
    });
    await settle();

    expect(store.maxComponents()).toBe(4);
    expect(store.maxHttpServices()).toBe(2);
    expect(store.httpServiceCount()).toBe(1);

    store.markAdded({ id: 'svc', rootPath: 'svc', httpService: true });
    expect(store.httpServiceCount()).toBe(2);
  });

  it('knows no HTTP services limit while the backend does not publish one', async () => {
    await open('PRESENT', 1);

    expect(store.maxHttpServices()).toBeNull();
    expect(store.httpServiceCount()).toBe(0);
  });
});
