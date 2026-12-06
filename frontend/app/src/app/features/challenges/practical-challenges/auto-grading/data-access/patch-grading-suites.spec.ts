import { readGradingSuites } from './cards/grading-yaml-to-cards';
import { TestCard } from './cards/test-card.model';
import { compileSuitesYaml } from './compile/compile-grading-yaml';
import { FORM_CANONICAL_V1_YAML } from './compile/form-canonical-v1.golden';
import { GradingYamlParseError, patchGradingSuites } from './grading-yaml.util';

const CARD: TestCard = {
  uid: 'uid-1',
  typeId: 'class',
  name: 'Todo',
  id: 'all',
  idEdited: true,
  points: 100,
  scoring: 'proportional',
  visibility: 'tests',
  className: 'a.B',
  methods: [],
  collapsed: false,
};

const SUITES = compileSuitesYaml([CARD]);

describe('patchGradingSuites', () => {
  it('compilesTheSuitesBlockLikeTheWholeFile', () => {
    expect(SUITES).toBe(
      'suites:\n  - id: all\n    name: "Todo"\n    points: 100\n    scoring: proportional\n' +
        '    select:\n      classes:\n        - a.B\n',
    );
    expect(compileSuitesYaml([])).toBe('suites: []\n');
  });

  it('replacesOnlyTheSuitesAndKeepsTheRestByteForByte', () => {
    const text =
      '# Challenge 3\nschemaVersion: 1 # v1\nprofile: java21-junit\nimage: custom@sha256:1\n' +
      'suites:\n  - id: old\n    scoring: all_or_nothing\n# limits below\nlimits:\n  timeoutSec: 020\n';

    expect(patchGradingSuites(text, SUITES)).toBe(
      '# Challenge 3\nschemaVersion: 1 # v1\nprofile: java21-junit\nimage: custom@sha256:1\n' +
        SUITES +
        '# limits below\nlimits:\n  timeoutSec: 020\n',
    );
  });

  it('replacesAFlowSuitesValue', () => {
    expect(patchGradingSuites('schemaVersion: 1\nsuites: []\nprofile: p\n', SUITES)).toBe(
      `schemaVersion: 1\n${SUITES}profile: p\n`,
    );
  });

  it('appendsTheSuitesWhenTheFileHasNone', () => {
    expect(patchGradingSuites('schemaVersion: 1\nprofile: p', SUITES)).toBe(
      `schemaVersion: 1\nprofile: p\n${SUITES}`,
    );
  });

  it('keepsWindowsLineEndings', () => {
    expect(patchGradingSuites('a: 1\r\nsuites: []\r\nb: 2\r\n', 'suites: []\n')).toBe(
      'a: 1\r\nsuites: []\r\nb: 2\r\n',
    );
    expect(patchGradingSuites('a: 1\r\nsuites: []\r\n', SUITES)).toBe(
      `a: 1\r\n${SUITES.replace(/\n/g, '\r\n')}`,
    );
  });

  it('roundTripsTheGolden', () => {
    const cards = readGradingSuites(FORM_CANONICAL_V1_YAML).cards.map((loaded, index) => ({
      ...loaded,
      uid: `uid-${index}`,
    }));

    expect(patchGradingSuites(FORM_CANONICAL_V1_YAML, compileSuitesYaml(cards))).toBe(
      FORM_CANONICAL_V1_YAML,
    );
  });

  it('throwsOnInvalidYaml', () => {
    expect(() => patchGradingSuites('suites: [\n', SUITES)).toThrow(GradingYamlParseError);
  });
});
