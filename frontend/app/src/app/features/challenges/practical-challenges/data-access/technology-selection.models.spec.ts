import {
  disabledReasonOf,
  isStandaloneLanguage,
  parseSelectionResolution,
  parseTechnologyOptions,
  technologyKindOf,
  toChallengeComposition,
  unavailableReasonOf,
} from './technology-selection.models';

describe('technologyKindOf', () => {
  it('reads the capability from the execution roles, never from the id', () => {
    expect(technologyKindOf(['BACKEND'], ['CODE'])).toBe('backend');
    expect(technologyKindOf(['FRONTEND'], ['FRONTEND'])).toBe('frontend');
    expect(technologyKindOf(['BOTH'], ['CODE', 'FRONTEND'])).toBe('dual');
    expect(technologyKindOf(['BACKEND'], ['SQL_QUERY'])).toBe('neutral');
    expect(technologyKindOf([], [])).toBe('neutral');
  });
});

describe('parseTechnologyOptions', () => {
  const java = {
    id: 'java',
    displayName: 'Java',
    executionRoles: ['BACKEND'],
    capabilities: ['CODE'],
    available: true,
    challengeTypes: [
      {
        challengeType: 'BUG_FIXING',
        frontendKind: 'none',
        available: false,
        availabilityReason: 'No template',
      },
    ],
  };

  it('keeps unavailable entries, frameworks and per-type availability', () => {
    const options = parseTechnologyOptions([
      java,
      {
        id: 'angular',
        displayName: 'Angular',
        executionRoles: ['FRONTEND'],
        available: false,
        availabilityReason: 'Not wired',
      },
    ]);
    expect(options.map(option => [option.id, option.kind, option.available])).toEqual([
      ['java', 'backend', true],
      ['angular', 'frontend', false],
    ]);
    expect(options[0]?.combinations).toEqual([
      {
        challengeType: 'BUG_FIXING',
        frontendKind: 'none',
        persistenceKind: 'none',
        available: false,
        reason: 'No template',
      },
    ]);
    expect(options[1]?.reason).toBe('Not wired');
  });

  it('tells a standalone language from a framework or a persistence, as the backend does', () => {
    const [javaOption, angular, h2] = parseTechnologyOptions([
      { ...java, language: 'JAVA', framework: null },
      {
        id: 'angular',
        executionRoles: ['FRONTEND'],
        available: true,
        language: 'TYPESCRIPT',
        framework: 'angular',
      },
      { id: 'h2', capabilities: ['PERSISTENCE'], available: true, language: 'JAVA' },
    ]);
    expect(angular?.framework).toBe('angular');
    expect([javaOption, angular, h2].map(option => option && isStandaloneLanguage(option))).toEqual(
      [true, false, false],
    );
  });

  it('labels an entry without a display name by its id and rejects an entry without availability', () => {
    expect(parseTechnologyOptions([{ id: 'x', available: true }])[0]?.name).toBe('x');
    expect(() => parseTechnologyOptions([{ id: 'x' }])).toThrow();
  });
});

describe('persistence (H2)', () => {
  const h2 = {
    id: 'h2',
    displayName: 'H2',
    executionRoles: ['BACKEND'],
    capabilities: ['PERSISTENCE', 'H2'],
    available: false,
    availabilityReason: 'H2 persistence needs a verified Java plus H2 base template',
    language: null,
    challengeTypes: [],
  };

  it('is its own kind, never a language, and stays unavailable as the backend publishes it', () => {
    const [option] = parseTechnologyOptions([h2]);
    expect(option?.kind).toBe('persistence');
    expect(option?.language).toBeNull();
    expect(option?.available).toBe(false);
    expect(option ? disabledReasonOf(option, undefined) : null).toContain('verified Java plus H2');
  });

  it('reads the persistence of a combination and of a resolved answer', () => {
    const [java] = parseTechnologyOptions([
      {
        id: 'java',
        available: true,
        executionRoles: ['BACKEND'],
        challengeTypes: [
          { challengeType: 'A', frontendKind: 'none', persistenceKind: 'h2', available: false },
        ],
      },
    ]);
    expect(java?.combinations[0]?.persistenceKind).toBe('h2');
    const answer = parseSelectionResolution({
      selection: ['java', 'h2'],
      status: 'RESOLVED',
      persistenceKind: 'H2',
    });
    expect(answer.persistenceKind).toBe('H2');
    expect(
      parseSelectionResolution({ selection: ['java'], status: 'RESOLVED' }).persistenceKind,
    ).toBeNull();
  });
});

describe('disabledReasonOf', () => {
  const option = parseTechnologyOptions([
    {
      id: 'java',
      available: true,
      executionRoles: ['BACKEND'],
      challengeTypes: [
        {
          challengeType: 'A',
          frontendKind: 'none',
          persistenceKind: 'none',
          available: false,
          availabilityReason: 'Off',
        },
        { challengeType: 'A', frontendKind: 'angular', available: true },
        {
          challengeType: 'B',
          frontendKind: 'none',
          persistenceKind: 'none',
          available: false,
          availabilityReason: 'Off B',
        },
      ],
    },
  ])[0];

  it('is selectable when any pair of the type is accepted', () => {
    expect(disabledReasonOf(option, 'A')).toBeNull();
  });

  it('explains a type whose pairs are all refused, and a type the language does not offer', () => {
    expect(disabledReasonOf(option, 'B')).toBe('Off B');
    expect(disabledReasonOf(option, 'C')).toBe('');
  });
});

describe('unavailableReasonOf', () => {
  const sql = parseTechnologyOptions([
    {
      id: 'sql',
      available: true,
      capabilities: ['SQL_QUERY'],
      challengeTypes: [
        { challengeType: 'ALGORITHMS', frontendKind: 'none', available: false },
        { challengeType: 'SQL_QUERY', frontendKind: 'none', available: true },
      ],
    },
  ])[0];

  it('does not block a technology that some type accepts, whatever the current type', () => {
    expect(unavailableReasonOf(sql)).toBeNull();
  });

  it('blocks a technology that is unavailable', () => {
    const off = parseTechnologyOptions([{ id: 'x', available: false }])[0];
    expect(unavailableReasonOf(off)).toBe('');
  });
});

describe('parseSelectionResolution', () => {
  it('reads a resolved answer with its components', () => {
    const answer = parseSelectionResolution({
      catalogVersion: 1,
      selection: ['java', 'angular'],
      status: 'RESOLVED',
      language: 'JAVA',
      frontendKind: 'ANGULAR',
      compositionVersion: 1,
      components: [
        { technology: 'java', role: 'BACKEND', runtime: 'java' },
        { technology: 'angular', role: 'FRONTEND', runtime: 'node' },
      ],
    });
    expect(answer.status).toBe('RESOLVED');
    expect(answer.frontendKind).toBe('ANGULAR');
    expect(answer.components.map(component => component.role)).toEqual(['BACKEND', 'FRONTEND']);
    expect(answer.executionFunction).toBeNull();
  });

  it('reads a clarification and an unsupported answer', () => {
    const asked = parseSelectionResolution({
      selection: ['javascript'],
      status: 'NEEDS_CLARIFICATION',
      questions: [
        {
          id: 'execution_function',
          technologies: ['javascript'],
          options: ['BACKEND', 'FRONTEND'],
          reason: 'r',
        },
      ],
    });
    expect(asked.questions[0]?.options).toEqual(['BACKEND', 'FRONTEND']);
    const refused = parseSelectionResolution({
      selection: ['csharp', 'java'],
      status: 'UNSUPPORTED',
      unsupportedReason: 'csharp_standalone_only',
      message: 'C# is standalone only',
    });
    expect(refused.unsupportedReason).toBe('csharp_standalone_only');
  });

  it('rejects an answer with an unknown status', () => {
    expect(() => parseSelectionResolution({ selection: [], status: 'MAYBE' })).toThrow();
    expect(() => parseSelectionResolution(null)).toThrow();
  });
});

describe('toChallengeComposition', () => {
  const answer = parseSelectionResolution({
    selection: ['java', 'angular'],
    status: 'RESOLVED',
    compositionVersion: 3,
    persistenceKind: 'H2',
  });

  it('sends the resolved composition and the chosen stack together', () => {
    expect(toChallengeComposition(answer, 'java-spring-boot-h2')).toEqual({
      technologies: ['java', 'angular'],
      compositionVersion: 3,
      executionFunction: null,
      persistenceKind: 'H2',
      stackId: 'java-spring-boot-h2',
    });
  });

  it('leaves stack_id out when no stack was chosen', () => {
    const composition = toChallengeComposition(answer, null);

    expect(composition.stackId).toBeUndefined();
    expect(Object.keys(composition)).not.toContain('stackId');
  });
});
