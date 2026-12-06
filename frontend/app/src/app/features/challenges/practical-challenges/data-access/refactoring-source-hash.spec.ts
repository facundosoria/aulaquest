import { afterEach, describe, expect, it, vi } from 'vitest';

import { languageDefinition } from './language-registry';
import { WorkspaceFileDto } from './practical-challenges.models';
import { refactoringSourceHash } from './refactoring-source-hash';

const java = languageDefinition('JAVA');
const javascript = languageDefinition('JAVASCRIPT');

const file = (path: string, content = 'class A {}'): WorkspaceFileDto => ({ path, content });

/** SHA-256 of `src/A.java\0class A {}\0`, the same bytes the backend hashes. */
const ONE_FILE_HASH = '10d7402fd96541974431f52107fe68ad34f85d2b311220aca706817c4dd3f85c';
const EMPTY_HASH = 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855';

describe('refactoringSourceHash', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('hashes the sorted paths and contents separated by NUL', async () => {
    expect(await refactoringSourceHash([file('src/A.java')], java)).toBe(ONE_FILE_HASH);
    expect(await refactoringSourceHash([], java)).toBe(EMPTY_HASH);
  });

  it('does not depend on the order the files arrive in', async () => {
    const first = await refactoringSourceHash(
      [file('src/B.java', 'class B {}'), file('src/A.java')],
      java,
    );
    const second = await refactoringSourceHash(
      [file('src/A.java'), file('src/B.java', 'class B {}')],
      java,
    );

    expect(first).toBe(second);
  });

  it('leaves the canonical statement and readme out', async () => {
    expect(
      await refactoringSourceHash(
        [file('README.md', '# Challenge'), file('consigna.md', '# Statement'), file('src/A.java')],
        java,
      ),
    ).toBe(ONE_FILE_HASH);
    expect(
      await refactoringSourceHash(
        [
          file('docs/README.md', '# Challenge'),
          file('consigna.md', '# Statement'),
          file('src/A.java'),
        ],
        java,
      ),
    ).toBe(ONE_FILE_HASH);
  });

  it('keeps a documentation file whose name differs in case, as the backend does', async () => {
    expect(
      await refactoringSourceHash([file('Readme.md', '# Challenge'), file('src/A.java')], java),
    ).toBe('ec7ec2963a870ad47268b1ba1c364b9cb0963d21f94fb992707d89956929e6a5');
    expect(
      await refactoringSourceHash([file('CONSIGNA.md', '# Statement'), file('src/A.java')], java),
    ).toBe('feaec9d43566bed729d2fefdfd1651f67300532a3c7a73d04b8fec391bcdb267');
    expect(
      await refactoringSourceHash(
        [file('docs/readme.md', '# Challenge'), file('src/A.java')],
        java,
      ),
    ).toBe('c00d7579ecd76a21b9fda4f328bbbabdf03fc30ddcbc666742090a1a27d5628f');
  });

  it('leaves the language test trees and test names out', async () => {
    expect(
      await refactoringSourceHash(
        [
          file('src/A.java'),
          file('tests/hidden/A.java'),
          file('src/test/java/A.java'),
          file('src/main/java/app/tests/Helper.java'),
          file('src/main/java/FooTest.java'),
          file('tests/src/test/java/ar/edu/utn/hidden/A.java'),
        ],
        java,
      ),
    ).toBe(ONE_FILE_HASH);
    expect(
      await refactoringSourceHash(
        [
          file('src/index.js', 'export const solve = () => 0;\n'),
          file('visible/index.test.js'),
          file('tests/hidden/index.spec.js'),
        ],
        javascript,
      ),
    ).toBe('b62c0386927da385e6893c146419c9d97fb6ba253cab0a4ff9085ac5a1421496');
  });

  it('matches the backend when a test name differs in case', async () => {
    const lower = await refactoringSourceHash([file('src/index.test.js')], javascript);
    const upper = await refactoringSourceHash([file('src/index.TEST.JS')], javascript);

    expect(upper).not.toBe(lower);
  });

  it('uses the JavaScript fallback when Web Crypto is unavailable', async () => {
    vi.stubGlobal('crypto', {});

    expect(await refactoringSourceHash([file('src/A.java')], java)).toBe(ONE_FILE_HASH);
  });

  it('hashes the path exactly as it arrives', async () => {
    expect(await refactoringSourceHash([file('src\\A.java')], java)).toBe(
      '244ac66bfa44826ae81436e4d5658841e8df5cbc9338f58fc017041461c259cd',
    );
  });
});
