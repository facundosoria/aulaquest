import { languageDefinition, LanguageDefinition, validLanguageTestPath } from './language-registry';
export type AuthoringTemplate =
  'java' | 'public-test' | 'private-test' | 'readme' | 'refactoringPolicy';

/** Required hidden policy manifest of a refactoring challenge. */
export const REFACTORING_POLICY_PATH = 'tests/refactoring.yml';

/** Default manifest a new refactoring challenge starts with, as the backend parses it. */
export const REFACTORING_POLICY_TEMPLATE = `schema_version: 1
type: REFACTORING
behavior:
  require_all_regression_tests_pass: true
maintainability:
  require_improvement: true
  complexity:
    min_improvement_pct: 10
  style:
    max_regression_pct: 0
`;

export const AUTHORING_TEMPLATE_PATHS = authoringTemplatePaths(languageDefinition());

/** Reject absolute paths, traversal, unsupported Git names and platform-specific ambiguity. */
export function isValidAuthoringPath(path: string): boolean {
  return (
    path.length > 0 &&
    !/[\\<>:"|?*]/.test(path) &&
    [...path].every(character => character.charCodeAt(0) >= 32) &&
    path
      .split('/')
      .every(
        part =>
          !!part &&
          part !== '.' &&
          part !== '..' &&
          part.toLowerCase() !== '.git' &&
          !/[. ]$/.test(part) &&
          !/^(con|prn|aux|nul|com[1-9]|lpt[1-9])(\..*)?$/i.test(part),
      )
  );
}

/** Build a source template using the entered filename and Maven package path. */
export function buildAuthoringTemplate(
  template: AuthoringTemplate,
  path: string,
  language: LanguageDefinition = languageDefinition(),
): string | null {
  if (template === 'refactoringPolicy') {
    return path === REFACTORING_POLICY_PATH ? REFACTORING_POLICY_TEMPLATE : null;
  }
  if (!validLanguageTestPath(path, language)) return null;
  return language.authoringTemplate(template, path);
}

export function authoringTemplatePaths(
  language: LanguageDefinition,
): Record<AuthoringTemplate, string> {
  return {
    java: language.mainSource,
    'public-test': `${language.publicTests}/${language.testFile}`,
    'private-test': `${language.privateTests}/${language.privateTestFile ?? language.testFile}`,
    readme: 'README.md',
    refactoringPolicy: REFACTORING_POLICY_PATH,
  };
}
