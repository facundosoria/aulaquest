import monaco from './monaco-setup';

describe('Monaco setup', () => {
  it('registers Java as a supported editor language', () => {
    expect(monaco.languages.getLanguages().some(language => language.id === 'java')).toBe(true);
  });
  it('registers JavaScript for source and test highlighting', () => {
    expect(monaco.languages.getLanguages().some(language => language.id === 'javascript')).toBe(
      true,
    );
  });
  it('registers C#, so the language registry monacoId colors C# sources and tests', () => {
    expect(monaco.languages.getLanguages().some(language => language.id === 'csharp')).toBe(true);
  });
  it('registers HTML and CSS, so a pasted page is colored as code and not as plain text', () => {
    const ids = monaco.languages.getLanguages().map(language => language.id);
    expect(ids).toContain('html');
    expect(ids).toContain('css');
  });

  it('registers frontend authoring languages', () => {
    const ids = monaco.languages.getLanguages().map(language => language.id);
    expect(ids).toContain('typescript');
    expect(ids).toContain('scss');
    expect(ids).toContain('markdown');
    expect(ids).toContain('yaml');
    expect(ids).toContain('xml');
  });
});
