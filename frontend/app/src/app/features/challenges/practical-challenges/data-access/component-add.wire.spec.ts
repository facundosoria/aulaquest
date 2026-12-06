import { countHttpServices } from './component-add.models';
import {
  COMPOSITION_PATH,
  toHttpServicesLimit,
  toAddTechnologies,
  toCompositionRefs,
  toCompositionWarnings,
  toExistingComponents,
  toInitialPreviewRequest,
  toScaffoldOutcome,
  toScaffoldPreviewRequest,
  toWebStacks,
} from './component-add.wire';

const ZERO = '0'.repeat(40);
const MAIN = 'a'.repeat(40);

describe('component add wire', () => {
  it('offers only the available functions and keeps the backend reason of an unavailable technology', () => {
    const result = toAddTechnologies(
      {
        maxComponents: 4,
        capabilities: [
          { technologyId: 'angular', function: 'FRONTEND', available: true },
          {
            technologyId: 'angular',
            function: 'BACKEND',
            available: false,
            unavailableReason: 'x',
          },
          {
            technologyId: 'csharp',
            function: 'BACKEND',
            available: false,
            unavailableReason: 'no runtime',
          },
          { technologyId: 'csharp', function: 'HTTP_SERVICE', available: true },
        ],
      },
      new Map([['angular', 'Angular']]),
    );
    expect(result).toEqual([
      { id: 'angular', name: 'Angular', functions: ['FRONTEND'], available: true, reason: null },
      { id: 'csharp', name: 'csharp', functions: [], available: false, reason: 'no runtime' },
    ]);
  });

  it('reads the web stacks of the capability model and tolerates their absence', () => {
    const names = new Map([['java', 'Java']]);

    expect(toWebStacks({ maxComponents: 4, capabilities: [] }, names)).toEqual([]);
    expect(toWebStacks(undefined, names)).toEqual([]);
    expect(
      toWebStacks(
        {
          maxComponents: 4,
          capabilities: [],
          webStacks: [
            {
              stackId: 'java-spring-boot-h2',
              technologyId: 'java',
              framework: 'spring-boot',
              persistence: 'h2',
              mode: 'server',
              available: true,
            },
            {
              stackId: 'java-javalin-h2',
              technologyId: 'java',
              framework: 'javalin',
              persistence: 'h2',
              mode: 'server',
              available: false,
              unavailableReason: 'TEMPLATE_PIN_MISSING',
            },
            { stackId: '', technologyId: 'java', framework: 'none', available: true },
          ],
        },
        names,
      ),
    ).toEqual([
      {
        id: 'java-spring-boot-h2',
        technologyId: 'java',
        technology: 'Java',
        framework: 'spring-boot',
        persistence: 'h2',
        available: true,
        reasonCode: null,
      },
      {
        id: 'java-javalin-h2',
        technologyId: 'java',
        technology: 'Java',
        framework: 'javalin',
        persistence: 'h2',
        available: false,
        reasonCode: 'TEMPLATE_PIN_MISSING',
      },
    ]);
  });

  it('reads a readable name for a stack whose technology the catalog does not name yet', () => {
    const stacks = toWebStacks(
      {
        maxComponents: 4,
        capabilities: [],
        webStacks: [
          { stackId: 'node-express', technologyId: 'node', framework: 'express', available: true },
          {
            stackId: 'sql-query-h2',
            technologyId: 'sql-query',
            framework: 'none',
            available: true,
          },
        ],
      },
      new Map(),
    );

    expect(stacks[0]).toEqual({
      id: 'node-express',
      technologyId: 'node',
      technology: 'Node',
      framework: 'express',
      persistence: null,
      available: true,
      reasonCode: null,
    });
    expect(stacks[1]?.technology).toBe('Sql Query');
  });

  it('sends the zero sha for an absent branch and the observed sha otherwise', () => {
    expect(
      toCompositionRefs([
        { ref: 'refs/heads/main', sha: MAIN },
        { ref: 'refs/heads/tests', sha: null },
      ]),
    ).toEqual([
      { ref: 'refs/heads/main', sha: MAIN },
      { ref: 'refs/heads/tests', sha: ZERO },
    ]);
  });

  it('builds the preview body from the intent and every draft path', () => {
    const body = toScaffoldPreviewRequest(
      {
        technologyId: 'angular',
        function: 'FRONTEND',
        name: 'web-2',
        rootPath: 'components/web-2',
      },
      [{ ref: 'refs/heads/main', sha: MAIN }],
      [
        { path: COMPOSITION_PATH, content: '{}' },
        { path: 'src/Main.java', content: 'x' },
      ],
    );
    expect(body.intent).toEqual({
      technologyId: 'angular',
      function: 'FRONTEND',
      name: 'web-2',
      rootPath: 'components/web-2',
    });
    expect(body.draft).toEqual({
      compositionJson: '{}',
      paths: [COMPOSITION_PATH, 'src/Main.java'],
      files: [
        { path: COMPOSITION_PATH, content: '{}' },
        { path: 'src/Main.java', content: 'x' },
      ],
    });
    expect(body.expectedRefs).toEqual([{ ref: 'refs/heads/main', sha: MAIN }]);
  });

  it('sends the chosen stack and the example endpoints flag with the preview body', () => {
    const body = toScaffoldPreviewRequest(
      {
        technologyId: 'java',
        function: 'BACKEND',
        name: 'api',
        rootPath: 'api',
        stackId: 'java-spring-boot-h2',
        includeExamples: true,
      },
      [{ ref: 'refs/heads/main', sha: MAIN }],
      [{ path: COMPOSITION_PATH, content: '{}' }],
    );

    expect(body.stackId).toBe('java-spring-boot-h2');
    expect(body.includeExamples).toBe(true);
  });

  it('leaves both members out when no stack is chosen and no examples are asked', () => {
    const body = toScaffoldPreviewRequest(
      { technologyId: 'java', function: 'BACKEND', name: 'api', rootPath: 'api' },
      [{ ref: 'refs/heads/main', sha: MAIN }],
      [{ path: COMPOSITION_PATH, content: '{}' }],
    );

    expect('stackId' in body).toBe(false);
    expect('includeExamples' in body).toBe(false);
  });

  it('lists saved and unsaved components once', () => {
    const result = toExistingComponents(
      {
        status: 'PRESENT',
        components: [{ id: 'api', technologyId: 'java', function: 'BACKEND', root: 'api' }],
      },
      [
        { id: 'api', rootPath: 'api' },
        { id: 'web', rootPath: 'web' },
      ],
    );
    expect(result).toEqual([
      { id: 'api', rootPath: 'api' },
      { id: 'web', rootPath: 'web' },
    ]);
  });

  it('marks the saved components that are HTTP services, by mode or by stack', () => {
    const result = toExistingComponents(
      {
        status: 'PRESENT',
        components: [
          {
            id: 'api',
            technologyId: 'java',
            function: 'BACKEND',
            root: 'api',
            mode: 'HTTP_SERVICE',
          },
          { id: 'cli', technologyId: 'java', function: 'BACKEND', root: 'cli', mode: 'CONSOLE' },
          {
            id: 'svc',
            technologyId: 'csharp',
            function: 'BACKEND',
            root: 'svc',
            stackId: 'csharp-aspnet-core',
          },
          { id: 'web', technologyId: 'angular', function: 'FRONTEND', root: 'web' },
        ],
      },
      [{ id: 'extra', rootPath: 'extra', httpService: true }],
    );
    expect(result).toEqual([
      { id: 'api', rootPath: 'api', httpService: true },
      { id: 'cli', rootPath: 'cli' },
      { id: 'svc', rootPath: 'svc', httpService: true },
      { id: 'web', rootPath: 'web' },
      { id: 'extra', rootPath: 'extra', httpService: true },
    ]);
    expect(countHttpServices(result)).toBe(3);
  });

  it('reads the published HTTP services limit, and nothing when it is absent or not a count', () => {
    expect(toHttpServicesLimit({ maxComponents: 4, capabilities: [], maxHttpServices: 2 })).toBe(2);
    expect(toHttpServicesLimit({ maxComponents: 4, capabilities: [] })).toBeNull();
    expect(
      toHttpServicesLimit({ maxComponents: 4, capabilities: [], maxHttpServices: null }),
    ).toBeNull();
    expect(
      toHttpServicesLimit({ maxComponents: 4, capabilities: [], maxHttpServices: -1 }),
    ).toBeNull();
    expect(
      toHttpServicesLimit({ maxComponents: 4, capabilities: [], maxHttpServices: 1.5 }),
    ).toBeNull();
    expect(toHttpServicesLimit(undefined)).toBeNull();
  });

  it('reads a published limit of zero as zero: the deployment admits no HTTP service', () => {
    expect(toHttpServicesLimit({ maxComponents: 4, capabilities: [], maxHttpServices: 0 })).toBe(0);
  });

  it('accepts a proposal that only adds files', () => {
    const outcome = toScaffoldOutcome({
      status: 'PROPOSED',
      proposedFiles: [{ path: COMPOSITION_PATH, content: '{"a":1}' }],
      proposedDeletedPaths: [],
    });
    expect(outcome).toEqual({
      kind: 'proposed',
      files: [{ path: COMPOSITION_PATH, content: '{"a":1}' }],
      deletedPaths: [],
      warnings: [],
    });
  });

  it('keeps the warnings of a proposal with the component each one is about, never the message', () => {
    const outcome = toScaffoldOutcome({
      status: 'PROPOSED',
      proposedFiles: [{ path: 'web/package.json', content: '{}' }],
      warnings: [
        { code: 'COMPONENT_NOT_SELECTED', componentId: 'web', message: 'raw backend text' },
        { code: 'SOMETHING_NEW' },
      ],
    });
    expect(outcome).toEqual({
      kind: 'proposed',
      files: [{ path: 'web/package.json', content: '{}' }],
      deletedPaths: [],
      warnings: [
        { code: 'COMPONENT_NOT_SELECTED', componentId: 'web' },
        { code: 'SOMETHING_NEW', componentId: null },
      ],
    });
  });

  it('never turns an empty proposal into a success', () => {
    expect(toScaffoldOutcome({ status: 'PROPOSED', proposedFiles: [] }).kind).toBe('rejected');
    expect(
      toScaffoldOutcome({ status: 'PROPOSED', proposedFiles: [], proposedDeletedPaths: ['b'] })
        .kind,
    ).toBe('rejected');
  });

  it('carries the paths a proposal moves out of the draft next to the moved files', () => {
    const outcome = toScaffoldOutcome({
      status: 'PROPOSED',
      proposedFiles: [
        { path: 'components/api/src/Main.java', content: 'x' },
        { path: COMPOSITION_PATH, content: '{}' },
      ],
      proposedDeletedPaths: ['src/Main.java', 'tests/hidden/T.java'],
    });
    expect(outcome).toEqual({
      kind: 'proposed',
      files: [
        { path: 'components/api/src/Main.java', content: 'x' },
        { path: COMPOSITION_PATH, content: '{}' },
      ],
      deletedPaths: ['src/Main.java', 'tests/hidden/T.java'],
      warnings: [],
    });
  });

  it('sends the draft contents so a moved file keeps its unsaved edits', () => {
    const files = [
      { path: 'src/Main.java', content: 'edited' },
      { path: 'tests/hidden/T.java', content: 'private' },
    ];
    expect(toInitialPreviewRequest([], files).draft.files).toEqual(files);
    expect(
      toScaffoldPreviewRequest(
        { technologyId: 'angular', function: 'FRONTEND', name: 'web', rootPath: 'components/web' },
        [],
        files,
      ).draft.files,
    ).toEqual(files);
  });

  it('keeps the move diagnostics as codes the screen explains', () => {
    const outcome = toScaffoldOutcome({
      status: 'REJECTED',
      diagnostics: [
        { code: 'ROOT_MOVE_UNSAVED_FILES', repairable: true },
        { code: 'ROOT_PATH_CONFLICT', repairable: true },
      ],
    });
    expect(outcome).toEqual({
      kind: 'rejected',
      diagnostics: [],
      codes: ['ROOT_MOVE_UNSAVED_FILES', 'ROOT_PATH_CONFLICT'],
      repairable: true,
    });
  });

  it('splits rejections into field-level ones and others, and keeps the repairable flag', () => {
    const outcome = toScaffoldOutcome({
      status: 'REJECTED',
      diagnostics: [
        { code: 'COMPONENT_ID_CONFLICT', field: 'name', repairable: true },
        { code: 'BASELINE_STALE', repairable: true },
        { code: 'TEMPLATE_LAYOUT_INCOMPLETE', field: 'technologyId', repairable: false },
      ],
    });
    expect(outcome).toEqual({
      kind: 'rejected',
      diagnostics: [
        { code: 'COMPONENT_ID_CONFLICT', field: 'name' },
        { code: 'TEMPLATE_LAYOUT_INCOMPLETE', field: 'technology' },
      ],
      codes: ['BASELINE_STALE'],
      repairable: false,
    });
  });
  it('sends stack rejections to the notice, never to a field of the dialog', () => {
    const outcome = toScaffoldOutcome({
      status: 'REJECTED',
      diagnostics: [
        { code: 'STACK_UNAVAILABLE', field: 'stack_id', repairable: false },
        { code: 'STACK_MULTI_SERVICE_UNAVAILABLE', field: 'stack_id', repairable: true },
      ],
    });
    expect(outcome).toEqual({
      kind: 'rejected',
      diagnostics: [],
      codes: ['STACK_UNAVAILABLE', 'STACK_MULTI_SERVICE_UNAVAILABLE'],
      repairable: false,
    });
  });

  it('reads the publish warnings with the component each one is about, and none when absent', () => {
    expect(
      toCompositionWarnings({
        status: 'PRESENT',
        warnings: [
          { code: 'COMPONENT_NOT_SCORED', componentId: 'web', message: 'server text' },
          { code: 'COMPONENT_NOT_SCORED', componentId: 'api' },
        ],
      }),
    ).toEqual([
      { code: 'COMPONENT_NOT_SCORED', componentId: 'web' },
      { code: 'COMPONENT_NOT_SCORED', componentId: 'api' },
    ]);
    expect(toCompositionWarnings({ status: 'ABSENT' })).toEqual([]);
    expect(toCompositionWarnings(undefined)).toEqual([]);
  });

  it('builds the initial preview from the baseline refs and the draft, with no intent', () => {
    const body = toInitialPreviewRequest(
      [
        { ref: 'refs/heads/main', sha: MAIN },
        { ref: 'refs/heads/tests', sha: null },
      ],
      [
        { path: 'Main.java', content: 'class Main {}' },
        { path: COMPOSITION_PATH, content: '{"components":[]}' },
      ],
    );
    expect(body).toEqual({
      expectedRefs: [
        { ref: 'refs/heads/main', sha: MAIN },
        { ref: 'refs/heads/tests', sha: ZERO },
      ],
      draft: {
        compositionJson: '{"components":[]}',
        paths: ['Main.java', COMPOSITION_PATH],
        files: [
          { path: 'Main.java', content: 'class Main {}' },
          { path: COMPOSITION_PATH, content: '{"components":[]}' },
        ],
      },
    });
    expect('intent' in body).toBe(false);
  });

  it('omits the composition document when the draft holds none', () => {
    const body = toInitialPreviewRequest([], [{ path: 'Main.java', content: '' }]);
    expect(body.draft).toEqual({
      paths: ['Main.java'],
      files: [{ path: 'Main.java', content: '' }],
    });
  });

  it('reads an initial preview refusal as codes the screen explains, never as field errors', () => {
    const outcome = toScaffoldOutcome({
      status: 'REJECTED',
      diagnostics: [{ code: 'COMPOSITION_ABSENT_LEGACY', repairable: false }],
    });
    expect(outcome).toEqual({
      kind: 'rejected',
      diagnostics: [],
      codes: ['COMPOSITION_ABSENT_LEGACY'],
      repairable: false,
    });
  });

  describe('display name', () => {
    const intent = {
      technologyId: 'java',
      function: 'BACKEND' as const,
      name: 'api',
      rootPath: 'api',
    };
    const refs = [{ ref: 'refs/heads/main', sha: MAIN }];
    const files = [{ path: COMPOSITION_PATH, content: '{}' }];

    it('sends the trimmed display name inside the intent when it was written', () => {
      const body = toScaffoldPreviewRequest(
        { ...intent, displayName: '  API de alumnos ' },
        refs,
        files,
      );
      expect(body.intent).toEqual({ ...intent, displayName: 'API de alumnos' });
    });

    it('leaves the key out when it is absent, empty or blank, so the body is the one of today', () => {
      const without = toScaffoldPreviewRequest(intent, refs, files);
      for (const displayName of ['', '   ']) {
        const body = toScaffoldPreviewRequest({ ...intent, displayName }, refs, files);
        expect('displayName' in body.intent).toBe(false);
        expect(JSON.stringify(body)).toBe(JSON.stringify(without));
      }
      expect(JSON.stringify(without)).not.toContain('displayName');
    });

    it('reads the display name of a saved component and tolerates a backend without it', () => {
      const result = toExistingComponents(
        {
          status: 'PRESENT',
          components: [
            {
              id: 'api',
              technologyId: 'java',
              function: 'BACKEND',
              root: 'api',
              displayName: ' API ',
            },
            {
              id: 'web',
              technologyId: 'angular',
              function: 'FRONTEND',
              root: 'web',
              displayName: null,
            },
            { id: 'old', technologyId: 'java', function: 'BACKEND', root: 'old' },
          ],
        },
        [],
      );
      expect(result).toEqual([
        { id: 'api', rootPath: 'api', displayName: 'API' },
        { id: 'web', rootPath: 'web' },
        { id: 'old', rootPath: 'old' },
      ]);
    });

    it('maps a display_name rejection to the display name field', () => {
      const outcome = toScaffoldOutcome({
        status: 'REJECTED',
        diagnostics: [{ code: 'DISPLAY_NAME_INVALID', field: 'display_name', repairable: true }],
      });
      expect(outcome).toEqual({
        kind: 'rejected',
        diagnostics: [{ code: 'DISPLAY_NAME_INVALID', field: 'displayName' }],
        codes: [],
        repairable: true,
      });
    });
  });
});
