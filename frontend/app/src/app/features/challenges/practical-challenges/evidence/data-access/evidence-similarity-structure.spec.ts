import { sharedRun, similarityTokens } from './evidence-similarity-structure';

describe('similarityTokens', () => {
  it('collapses names, texts and numbers and drops comments', () => {
    expect(similarityTokens('if (x) { return 1; } // note', 'a.js').join(' ')).toBe(
      'if ( id ) { return num ; }',
    );
  });

  it('uses the comment style of the file extension', () => {
    expect(similarityTokens('x = 1 # note', 'a.py').join(' ')).toBe('id = num');
    expect(similarityTokens('select 1 -- note', 'a.sql').join(' ')).toBe('select num');
  });

  it('keeps names, texts and numbers of markup and style sheets and drops HTML comments', () => {
    expect(similarityTokens('.card { color: red; }', 'a.css').join(' ')).toBe(
      '. card { color : red ; }',
    );
    expect(similarityTokens('<!-- note -->\n<p class="x">10</p>', 'a.html').join(' ')).toBe(
      '< p class = "x" > 10 < / p >',
    );
  });
});

describe('sharedRun', () => {
  it('shares only punctuation between two different lists of CSS variables', () => {
    const left = similarityTokens('--bg1:#17001f; --bg2:#06000d;', 'a.html');
    const right = similarityTokens('--ink: #eef2ff; --muted: #8b93ad;', 'b.html');
    expect(sharedRun(left, right)).toBe('; - -');
    expect(
      sharedRun(
        similarityTokens('--bg1:#17001f;', 'a.css'),
        similarityTokens('--ink: #eef2ff;', 'b.css'),
      ),
    ).toBe('- -');
  });

  it('finds the run two pieces of code share once names are collapsed', () => {
    expect(
      sharedRun(
        similarityTokens('for (Book b : books) { total += b.pages(); }', 'A.java'),
        similarityTokens('for (Item it : items) { sum += it.size(); }', 'B.java'),
      ),
    ).toBe('for ( id id : id ) { id + = id . id ( ) ; }');
  });

  it('is empty when nothing is shared and cut when the run is long', () => {
    expect(sharedRun(['a'], ['b'])).toBe('');
    const long = Array.from({ length: 40 }, () => ';');
    expect(sharedRun(long, long).endsWith('…')).toBe(true);
  });
});
