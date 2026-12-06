import { WorkspaceFileDto } from './practical-challenges.models';

/**
 * Merges two `.gitignore` texts: every line of the current one stays in its order and the lines of the sample that
 * it does not hold yet (compared trimmed) are appended. Nothing is ever removed.
 *
 * @param current text of the draft's `.gitignore`
 * @param sample text the sample wants to add
 * @returns the merged text, keeping the line endings of the current one
 */
export function mergeGitignore(current: string, sample: string): string {
  const eol = current.includes('\r\n') ? '\r\n' : '\n';
  const split = (text: string): string[] => text.split(/\r?\n/);
  const currentLines = split(current);
  if (currentLines[currentLines.length - 1] === '') currentLines.pop();
  const known = new Set(currentLines.map(line => line.trim()));
  const added: string[] = [];
  for (const line of split(sample)) {
    const key = line.trim();
    if (key === '' || known.has(key)) continue;
    known.add(key);
    added.push(line.trimEnd());
  }
  if (added.length === 0) return current;
  return [...currentLines, ...added].join(eol) + eol;
}

/**
 * Applies {@link mergeGitignore} to every `.gitignore` of a sample that the draft also holds, so loading a sample
 * never drops the ignore rules of another stack of the project (such as `node_modules/` next to Java).
 *
 * @param draft current editor files
 * @param sample files the sample brings
 * @returns the sample files, with their `.gitignore` files merged into the draft's
 */
export function mergeSampleGitignores(
  draft: readonly WorkspaceFileDto[],
  sample: readonly WorkspaceFileDto[],
): WorkspaceFileDto[] {
  return sample.map(file => {
    if (!isGitignore(file.path)) return file;
    const current = draft.find(item => item.path === file.path);
    return current ? { ...file, content: mergeGitignore(current.content, file.content) } : file;
  });
}

function isGitignore(path: string): boolean {
  return path === '.gitignore' || path.endsWith('/.gitignore');
}
