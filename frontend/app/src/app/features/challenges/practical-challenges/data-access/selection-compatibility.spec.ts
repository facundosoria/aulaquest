import { describe, expect, it } from 'vitest';

import {
  blockedFunctions,
  databaseTwin,
  stackBlockCode,
  stackCarriedDatabase,
  stackImpliedIds,
  stackUnsupportedForType,
  technologyBlockCode,
} from './selection-compatibility';
import { TechnologyOption, WebStackOption } from './technology-selection.models';

function option(id: string, overrides: Partial<TechnologyOption> = {}): TechnologyOption {
  return {
    id,
    name: id,
    language: null,
    kind: 'backend',
    available: true,
    reason: null,
    combinations: [],
    ...overrides,
  };
}

function stack(id: string, overrides: Partial<WebStackOption> = {}): WebStackOption {
  return {
    id,
    technologyId: 'java',
    technology: 'Java',
    framework: 'spring_boot',
    persistence: null,
    available: true,
    reasonCode: null,
    ...overrides,
  };
}

const JAVA = option('java', { language: 'JAVA', name: 'Java' });
const CSHARP = option('csharp', { language: 'CSHARP', name: 'C#' });
const ANGULAR = option('angular', {
  language: 'TYPESCRIPT',
  framework: 'angular',
  kind: 'frontend',
  name: 'Angular',
});
const H2 = option('h2', { language: 'JAVA', kind: 'persistence', name: 'H2' });
const OPTIONS = [JAVA, CSHARP, ANGULAR, H2];

const SPRING = stack('spring-boot');
const SPRING_H2 = stack('spring-boot-jpa-h2', { persistence: 'jpa_h2' });
const ASPNET = stack('aspnet-core', {
  technologyId: 'csharp',
  technology: 'C#',
  framework: 'aspnet_core',
});

function input(
  selection: readonly string[],
  chosenStack: WebStackOption | null = null,
  standaloneFrontends: readonly string[] = [],
  challengeType: string | null = null,
): {
  options: readonly TechnologyOption[];
  selection: readonly string[];
  chosenStack: WebStackOption | null;
  stacks: readonly WebStackOption[];
  standaloneFrontends: ReadonlySet<string>;
  challengeType: string | null;
} {
  return {
    options: OPTIONS,
    selection,
    chosenStack,
    stacks: [SPRING, SPRING_H2, ASPNET],
    standaloneFrontends: new Set(standaloneFrontends),
    challengeType,
  };
}

describe('selection compatibility', () => {
  describe('ids a stack adds to the pick', () => {
    it('adds its own technology when it carries no database', () => {
      expect(stackImpliedIds(SPRING, OPTIONS)).toEqual(['java']);
    });

    it('adds the in-process database it carries', () => {
      expect(stackImpliedIds(SPRING_H2, OPTIONS)).toEqual(['java', 'h2']);
    });

    it('adds the technology of a C# stack', () => {
      expect(stackImpliedIds(ASPNET, OPTIONS)).toEqual(['csharp']);
    });
  });

  describe('a stack against the current pick', () => {
    it('is offered while nothing is picked, so the stack can come first', () => {
      expect(stackBlockCode(SPRING, input([]))).toBeNull();
    });

    it('requires its technology once the pick names another one', () => {
      expect(stackBlockCode(SPRING, input(['csharp']))).toBe('TECHNOLOGY_REQUIRED');
      expect(stackBlockCode(ASPNET, input(['java']))).toBe('TECHNOLOGY_REQUIRED');
      expect(stackBlockCode(SPRING, input(['angular']))).toBe('TECHNOLOGY_REQUIRED');
    });

    it('stays offered next to a frontend of its own language', () => {
      expect(stackBlockCode(SPRING, input(['java', 'angular']))).toBeNull();
    });

    // The database row and the stack are bound: choosing a stack without the database unticks it.
    it('offers a stack without the database even when the pick carries one', () => {
      expect(stackBlockCode(SPRING, input(['java', 'h2']))).toBeNull();
      expect(stackBlockCode(SPRING_H2, input(['java', 'h2']))).toBeNull();
      expect(stackBlockCode(SPRING, input(['java', 'h2'], SPRING_H2))).toBeNull();
    });

    it('blocks the in-memory Spring stack for refactoring, even when it is already chosen', () => {
      expect(stackBlockCode(SPRING_H2, input(['java', 'h2'], null, [], 'REFACTORING'))).toBe(
        'CHALLENGE_TYPE_UNSUPPORTED',
      );
      expect(stackBlockCode(SPRING_H2, input(['java', 'h2'], SPRING_H2, [], 'REFACTORING'))).toBe(
        'CHALLENGE_TYPE_UNSUPPORTED',
      );
      expect(stackBlockCode(SPRING, input(['java'], null, [], 'REFACTORING'))).toBeNull();
    });
  });

  describe('a stack against the challenge type', () => {
    it('reads the types the backend publishes for the stack', () => {
      const published = stack('aspnet-core', {
        technologyId: 'csharp',
        unsupportedChallengeTypes: ['BUG_FIXING'],
      });
      expect(stackUnsupportedForType(published, 'BUG_FIXING')).toBe(true);
      expect(stackUnsupportedForType(published, 'bug_fixing')).toBe(true);
      expect(stackUnsupportedForType(published, 'REFACTORING')).toBe(false);
    });

    it('trusts an empty published list over the fixed rules', () => {
      const open = stack('aspnet-core', { technologyId: 'csharp', unsupportedChallengeTypes: [] });
      expect(stackUnsupportedForType(open, 'REFACTORING')).toBe(false);
    });

    it('falls back to the in-memory Spring rule on an old backend', () => {
      expect(stackUnsupportedForType(SPRING_H2, 'REFACTORING')).toBe(true);
      expect(stackUnsupportedForType(SPRING_H2, 'BUG_FIXING')).toBe(false);
      expect(stackUnsupportedForType(SPRING, 'REFACTORING')).toBe(false);
    });

    it('falls back to refusing the C# stacks for bug fixing and refactoring on an old backend', () => {
      expect(stackUnsupportedForType(ASPNET, 'BUG_FIXING')).toBe(true);
      expect(stackUnsupportedForType(ASPNET, 'REFACTORING')).toBe(true);
      expect(stackUnsupportedForType(ASPNET, 'ALGORITHMS')).toBe(false);
      expect(stackUnsupportedForType(ASPNET, null)).toBe(false);
    });
  });

  describe('a technology against the current pick', () => {
    it('keeps a technology that stands alone available while nothing else is picked', () => {
      expect(technologyBlockCode(CSHARP, input([]))).toBeNull();
    });

    it('refuses a technology that stands alone once another one is picked', () => {
      expect(technologyBlockCode(CSHARP, input(['java']))).toBe('STANDS_ALONE');
      expect(technologyBlockCode(CSHARP, input(['angular']))).toBe('STANDS_ALONE');
    });

    it('refuses every other technology once the one that stands alone is picked', () => {
      expect(technologyBlockCode(JAVA, input(['csharp']))).toBe('STANDS_ALONE');
      expect(technologyBlockCode(ANGULAR, input(['csharp']))).toBe('STANDS_ALONE');
      expect(technologyBlockCode(H2, input(['csharp']))).toBeNull();
    });

    it('lets the database row switch a stack without it to its twin with it', () => {
      expect(technologyBlockCode(H2, input(['java'], SPRING))).toBeNull();
      expect(technologyBlockCode(H2, input(['java'], SPRING_H2))).toBeNull();
    });

    it('refuses the database when the type refuses the twin that carries it', () => {
      expect(technologyBlockCode(H2, input(['java'], SPRING, [], 'REFACTORING'))).toBe(
        'CHALLENGE_TYPE_UNSUPPORTED',
      );
    });

    it('refuses the database of a stack the platform offers no twin with it for', () => {
      const alone = { ...input(['java'], SPRING), stacks: [SPRING] };
      expect(technologyBlockCode(H2, alone)).toBe('STACK_WITHOUT_DATABASE');
    });

    it('keeps the database available when no stack was chosen', () => {
      expect(technologyBlockCode(H2, input(['java']))).toBeNull();
    });

    it('never refuses what is already picked, so it can always be taken out', () => {
      expect(technologyBlockCode(JAVA, input(['java', 'csharp']))).toBeNull();
      expect(technologyBlockCode(H2, input(['java', 'h2'], SPRING))).toBeNull();
    });

    it('takes the frontend the catalog publishes for the language that stands alone', () => {
      // A deployment that pins frontends for C# offers them; the catalog is what says so.
      expect(technologyBlockCode(ANGULAR, input(['csharp'], null, ['ANGULAR']))).toBeNull();
      expect(technologyBlockCode(CSHARP, input(['angular'], null, ['ANGULAR']))).toBeNull();
    });

    it('keeps another backend away from the language that stands alone, frontend or not', () => {
      expect(technologyBlockCode(JAVA, input(['csharp'], null, ['ANGULAR']))).toBe('STANDS_ALONE');
      expect(technologyBlockCode(CSHARP, input(['java'], null, ['ANGULAR']))).toBe('STANDS_ALONE');
    });

    it('refuses a frontend the deployment does not publish for that language', () => {
      // C# publishes Angular only: the TypeScript frontend still contradicts it.
      expect(technologyBlockCode(ANGULAR, input(['csharp'], null, ['TYPESCRIPT']))).toBe(
        'STANDS_ALONE',
      );
      expect(technologyBlockCode(CSHARP, input(['angular'], null, ['TYPESCRIPT']))).toBe(
        'STANDS_ALONE',
      );
    });

    it('refuses the frontend while the deployment publishes none for that language', () => {
      expect(technologyBlockCode(ANGULAR, input(['csharp']))).toBe('STANDS_ALONE');
      expect(technologyBlockCode(CSHARP, input(['angular']))).toBe('STANDS_ALONE');
    });
  });
});
describe('a dual language next to the language that stands alone', () => {
  const JAVASCRIPT = option('javascript', { language: 'JAVASCRIPT', kind: 'dual' });
  const TYPESCRIPT = option('typescript', { language: 'TYPESCRIPT', kind: 'dual' });
  const WITH_DUALS = [JAVA, CSHARP, ANGULAR, JAVASCRIPT, TYPESCRIPT, H2];
  const ALL_KINDS = ['ANGULAR', 'TYPESCRIPT', 'JAVASCRIPT'];

  function dualInput(
    selection: readonly string[],
    standaloneFrontends: readonly string[],
  ): Parameters<typeof technologyBlockCode>[1] {
    return {
      options: WITH_DUALS,
      selection,
      chosenStack: null,
      standaloneFrontends: new Set(standaloneFrontends),
    };
  }

  const FRONTENDS: readonly [string, TechnologyOption][] = [
    ['angular', ANGULAR],
    ['typescript', TYPESCRIPT],
    ['javascript', JAVASCRIPT],
  ];

  it.each(FRONTENDS)('takes %s beside C# in both orders when its kind is published', (_, tech) => {
    const published = [tech.id.toUpperCase()];
    expect(technologyBlockCode(tech, dualInput(['csharp'], published))).toBeNull();
    expect(technologyBlockCode(CSHARP, dualInput([tech.id], published))).toBeNull();
  });

  it.each(FRONTENDS)(
    'refuses %s beside C# in both orders when its kind is not published',
    (_, tech) => {
      const others = ALL_KINDS.filter(kind => kind !== tech.id.toUpperCase());
      expect(technologyBlockCode(tech, dualInput(['csharp'], others))).toBe('STANDS_ALONE');
      expect(technologyBlockCode(CSHARP, dualInput([tech.id], others))).toBe('STANDS_ALONE');
    },
  );

  it('keeps another backend away from C# even when frontends are published', () => {
    expect(technologyBlockCode(JAVA, dualInput(['csharp', 'javascript'], ALL_KINDS))).toBe(
      'STANDS_ALONE',
    );
  });

  it('does not change Java next to JavaScript or TypeScript', () => {
    const none = dualInput(['java'], []);
    expect(technologyBlockCode(JAVASCRIPT, none)).toBeNull();
    expect(technologyBlockCode(TYPESCRIPT, none)).toBeNull();
    expect(technologyBlockCode(CSHARP, dualInput(['java', 'javascript'], ALL_KINDS))).toBe(
      'STANDS_ALONE',
    );
  });

  it('leaves only the frontend function free for a dual language next to C#', () => {
    expect(blockedFunctions(['csharp', 'javascript'], WITH_DUALS, 'javascript')).toEqual([
      'BACKEND',
    ]);
  });
});

describe('blockedFunctions', () => {
  it('leaves only the frontend when a backend language is already picked', () => {
    expect(blockedFunctions(['java', 'javascript'], OPTIONS, 'javascript')).toEqual(['BACKEND']);
  });

  it('leaves only the backend when a frontend is already picked', () => {
    expect(blockedFunctions(['angular', 'javascript'], OPTIONS, 'javascript')).toEqual([
      'FRONTEND',
    ]);
  });

  it('leaves no function free once both halves are picked', () => {
    expect(blockedFunctions(['java', 'angular', 'javascript'], OPTIONS, 'javascript')).toEqual([
      'BACKEND',
      'FRONTEND',
    ]);
  });

  it('never blocks the language on account of itself', () => {
    expect(blockedFunctions(['javascript'], OPTIONS, 'javascript')).toEqual([]);
    expect(blockedFunctions(['java'], OPTIONS, 'java')).toEqual([]);
  });
});

describe('stackCarriedDatabase', () => {
  it('names the database a stack ships, whatever the spelling of its persistence', () => {
    expect(stackCarriedDatabase(SPRING_H2)).toBe('h2');
    expect(stackCarriedDatabase(stack('x', { persistence: 'JPA-H2' }))).toBe('h2');
    expect(stackCarriedDatabase(stack('y', { persistence: 'efcore_sqlite' }))).toBe('sqlite');
  });

  it('names none for a stack with no database of its own, or no stack at all', () => {
    expect(stackCarriedDatabase(SPRING)).toBeNull();
    expect(stackCarriedDatabase(stack('z', { persistence: 'none' }))).toBeNull();
    expect(stackCarriedDatabase(null)).toBeNull();
  });
});

describe('databaseTwin', () => {
  const STACKS = [SPRING, SPRING_H2, ASPNET];

  it('pairs Spring Boot with Spring Boot JPA/H2 both ways', () => {
    expect(databaseTwin(SPRING, true, STACKS, 'BUG_FIXING')).toBe(SPRING_H2);
    expect(databaseTwin(SPRING_H2, false, STACKS, 'BUG_FIXING')).toBe(SPRING);
  });

  it('finds no twin the type refuses, nor one the platform does not offer', () => {
    expect(databaseTwin(SPRING, true, STACKS, 'REFACTORING')).toBeNull();
    expect(
      databaseTwin(SPRING, true, [SPRING, { ...SPRING_H2, available: false }], null),
    ).toBeNull();
  });

  it('never pairs stacks of another technology', () => {
    expect(databaseTwin(ASPNET, true, STACKS, null)).toBeNull();
  });
});
