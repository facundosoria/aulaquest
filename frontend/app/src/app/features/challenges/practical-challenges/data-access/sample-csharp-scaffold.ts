import { languageDefinition } from './language-registry';
import { WorkspaceFileDto } from './practical-challenges.models';

/** Content of a project file the C# registry already scaffolds, so a sample never copies its build setup. */
export function csharpScaffoldedFile(path: string): string {
  const file = languageDefinition('CSHARP').scaffolding.find(entry => entry.path === path);
  if (!file) throw new Error(`The C# scaffolding has no ${path}`);
  return file.content;
}

/**
 * Exercise files of the C# base template that every sample replaces or removes. Everything else in the draft
 * (`global.json`, `NuGet.Config`, the `packages.lock.json` files, `.gitignore`, `.vscode/`) is kept: the backend
 * requires those files for a C# template to be complete, and dropping them makes the save fail.
 */
export const CSHARP_BASE_EXERCISE_PATHS: readonly string[] = [
  'README.md',
  'src/Exercise/Exercise.csproj',
  'src/Exercise/Solution.cs',
  'visible/VisibleTests.csproj',
  'visible/AdditionTests.cs',
  'tests/hidden/HiddenTests.csproj',
  'tests/hidden/AdditionTests.cs',
  'tests/grading.yml',
  'tests/reference/Solution.cs',
];

/**
 * Replaces the exercise of a C# draft with a sample and keeps the rest of the repository, so the SDK pin, the NuGet
 * configuration and the lock files the C# layout requires survive the load.
 *
 * @param draft files of the draft the sample is loaded into
 * @param sample files of the sample
 * @param ownPaths files of the sample's own exercise a draft may hold from an earlier load of another sample
 * @returns the whole new draft
 */
export function replaceCsharpFiles(
  draft: readonly WorkspaceFileDto[],
  sample: readonly WorkspaceFileDto[],
  ownPaths: readonly string[],
): readonly WorkspaceFileDto[] {
  const replaced = new Set<string>([
    ...CSHARP_BASE_EXERCISE_PATHS,
    ...ownPaths,
    ...sample.map(file => file.path),
  ]);
  return [...draft.filter(file => !replaced.has(file.path)), ...sample];
}
