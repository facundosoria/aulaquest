import { describe, expect, it } from 'vitest';

import {
  ResourceWizardState,
  contentIssues,
  emptyResourceDraft,
  formatFileSize,
  importFormatOf,
  isContentValid,
  isValidLinkUrl,
  isYouTubeNoCookieEmbed,
  textPreviewHtml,
  withFinalStop,
  withoutFinalStop,
  youTubeEmbedUrl,
  type ResourceDraft,
} from './resource-wizard.state';

function draft(changes: Partial<ResourceDraft>): ResourceDraft {
  return { ...emptyResourceDraft(), title: 'Unidad 1', ...changes };
}

const file = new File(['x'], 'apunte.pdf', { type: 'application/pdf' });

describe('youTubeEmbedUrl', () => {
  it.each([
    ['https://www.youtube.com/watch?v=dQw4w9WgXcQ', 'dQw4w9WgXcQ'],
    ['https://youtu.be/dQw4w9WgXcQ', 'dQw4w9WgXcQ'],
    ['https://www.youtube.com/shorts/dQw4w9WgXcQ', 'dQw4w9WgXcQ'],
    ['https://www.youtube.com/embed/dQw4w9WgXcQ', 'dQw4w9WgXcQ'],
    ['youtube.com/watch?v=dQw4w9WgXcQ', 'dQw4w9WgXcQ'],
  ])('builds the no-cookie embed for %s', (raw, id) => {
    expect(youTubeEmbedUrl(raw)).toBe(`https://www.youtube-nocookie.com/embed/${id}`);
  });

  it('keeps the start time of the link', () => {
    expect(youTubeEmbedUrl('https://youtu.be/dQw4w9WgXcQ?t=90')).toBe(
      'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ?start=90',
    );
  });

  it('returns null for anything that is not a single YouTube video', () => {
    expect(youTubeEmbedUrl('https://www.youtube.com/')).toBeNull();
    expect(youTubeEmbedUrl('https://www.youtube.com/watch?v=corta')).toBeNull();
    expect(youTubeEmbedUrl('https://example.com/watch?v=dQw4w9WgXcQ')).toBeNull();
    expect(youTubeEmbedUrl('javascript:alert(1)')).toBeNull();
    expect(youTubeEmbedUrl('')).toBeNull();
  });
});

describe('isYouTubeNoCookieEmbed', () => {
  it('accepts only the no-cookie embed address of a video', () => {
    expect(isYouTubeNoCookieEmbed('https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ')).toBe(true);
    expect(
      isYouTubeNoCookieEmbed('https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ?start=9'),
    ).toBe(true);
  });

  it('rejects other hosts, other paths, plain http and null', () => {
    expect(isYouTubeNoCookieEmbed('https://www.youtube.com/embed/dQw4w9WgXcQ')).toBe(false);
    expect(isYouTubeNoCookieEmbed('https://youtube-nocookie.com.evil.test/embed/dQw4w9WgXcQ')).toBe(
      false,
    );
    expect(isYouTubeNoCookieEmbed('https://www.youtube-nocookie.com/watch?v=dQw4w9WgXcQ')).toBe(
      false,
    );
    expect(isYouTubeNoCookieEmbed('http://www.youtube-nocookie.com/embed/dQw4w9WgXcQ')).toBe(false);
    expect(isYouTubeNoCookieEmbed(null)).toBe(false);
  });
});

describe('isValidLinkUrl', () => {
  it('accepts http and https addresses', () => {
    expect(isValidLinkUrl('https://docs.oracle.com/javase/tutorial/')).toBe(true);
    expect(isValidLinkUrl('http://example.com')).toBe(true);
  });

  it('rejects empty text, other schemes and text that is not an address', () => {
    expect(isValidLinkUrl('')).toBe(false);
    expect(isValidLinkUrl('javascript:alert(1)')).toBe(false);
    expect(isValidLinkUrl('ftp://example.com/archivo')).toBe(false);
    expect(isValidLinkUrl('no es un link')).toBe(false);
  });
});

describe('contentIssues by kind', () => {
  it('asks for the kind and the title first', () => {
    expect(contentIssues(emptyResourceDraft())).toEqual([
      { field: 'kind', reason: 'missing' },
      { field: 'title', reason: 'missing' },
    ]);
  });

  it('needs a file for the file kind', () => {
    expect(contentIssues(draft({ kind: 'file' }))).toEqual([{ field: 'file', reason: 'missing' }]);
    expect(isContentValid(draft({ kind: 'file', file }))).toBe(true);
  });

  it('takes a file already in Courses as complete when an edit keeps it', () => {
    const kept = draft({ kind: 'file', title: 'Guía de lectura' });

    expect(contentIssues(kept, true)).toEqual([]);
    expect(contentIssues(kept)).toEqual([{ field: 'file', reason: 'missing' }]);
  });

  it('still checks a new file that replaces the one the edit keeps', () => {
    const tooBig = new File(['x'], 'guia.exe', { type: 'application/x-msdownload' });

    expect(
      contentIssues(draft({ kind: 'file', title: 'Guía de lectura', file: tooBig }), true),
    ).toEqual([{ field: 'file', reason: 'invalid' }]);
  });

  it('separates an empty link from an invalid one', () => {
    expect(contentIssues(draft({ kind: 'link' }))).toEqual([{ field: 'link', reason: 'missing' }]);
    expect(contentIssues(draft({ kind: 'link', linkUrl: 'nope' }))).toEqual([
      { field: 'link', reason: 'invalid' },
    ]);
    expect(isContentValid(draft({ kind: 'link', linkUrl: 'https://example.com' }))).toBe(true);
  });

  it('separates an empty video from a link that is not a YouTube video', () => {
    expect(contentIssues(draft({ kind: 'video' }))).toEqual([
      { field: 'video', reason: 'missing' },
    ]);
    expect(
      contentIssues(draft({ kind: 'video', videoUrl: 'https://www.youtube.com/@canal' })),
    ).toEqual([{ field: 'video', reason: 'invalid' }]);
    expect(isContentValid(draft({ kind: 'video', videoUrl: 'https://youtu.be/dQw4w9WgXcQ' }))).toBe(
      true,
    );
  });

  it('checks the buffer of the chosen text format only', () => {
    expect(
      contentIssues(draft({ kind: 'text', textFormat: 'markdown', html: '<p>x</p>' })),
    ).toEqual([{ field: 'text', reason: 'missing' }]);
    expect(isContentValid(draft({ kind: 'text', textFormat: 'html', html: '<p>x</p>' }))).toBe(
      true,
    );
  });

  it('requires a non-blank title', () => {
    expect(contentIssues(draft({ kind: 'file', file, title: '   ' }))).toEqual([
      { field: 'title', reason: 'missing' },
    ]);
  });

  it('checks the title length the roadmap accepts, 2 to 80 characters after trimming', () => {
    const titleIssue = (title: string): unknown =>
      contentIssues(draft({ kind: 'file', file, title })).find(issue => issue.field === 'title');
    expect(titleIssue('a')).toEqual({ field: 'title', reason: 'length' });
    expect(titleIssue('  a  ')).toEqual({ field: 'title', reason: 'length' });
    expect(titleIssue('ab')).toBeUndefined();
    expect(titleIssue('a'.repeat(80))).toBeUndefined();
    expect(titleIssue('a'.repeat(81))).toEqual({ field: 'title', reason: 'length' });
  });

  it('checks the description is at most 2000 characters', () => {
    expect(contentIssues(draft({ kind: 'file', file, description: 'x'.repeat(2000) }))).toEqual([]);
    expect(contentIssues(draft({ kind: 'file', file, description: 'x'.repeat(2001) }))).toEqual([
      { field: 'description', reason: 'length' },
    ]);
  });

  it('checks the address of a link and of a video is at most 2000 characters', () => {
    const longUrl = `https://example.com/${'a'.repeat(2000)}`;
    expect(contentIssues(draft({ kind: 'link', linkUrl: longUrl }))).toEqual([
      { field: 'link', reason: 'length' },
    ]);
    const longVideo = `https://www.youtube.com/watch?v=dQw4w9WgXcQ&x=${'a'.repeat(2000)}`;
    expect(contentIssues(draft({ kind: 'video', videoUrl: longVideo }))).toEqual([
      { field: 'video', reason: 'length' },
    ]);
  });

  it('strips the final full stops of a roadmap message, and ends a sentence with one', () => {
    expect(withoutFinalStop('El nombre tiene que tener entre 2 y 80 caracteres.')).toBe(
      'El nombre tiene que tener entre 2 y 80 caracteres',
    );
    expect(withoutFinalStop('Falla. ')).toBe('Falla');
    expect(withFinalStop('El nombre tiene que tener entre 2 y 80 caracteres..')).toBe(
      'El nombre tiene que tener entre 2 y 80 caracteres.',
    );
    expect(withFinalStop('Falla')).toBe('Falla.');
  });
});

describe('ResourceWizardState', () => {
  it('clears the roadmap refusal of a field when the teacher changes that field', () => {
    const state = new ResourceWizardState();
    state.patch({ title: 'a' });
    state.serverError.set({ field: 'title', message: 'El nombre tiene que tener entre 2 y 80.' });

    state.patch({ kind: 'link' });
    expect(state.serverError()).not.toBeNull();

    state.patch({ title: 'ab' });
    expect(state.serverError()).toBeNull();
  });

  it('does not advance from a one-letter title and reports it as a length problem', () => {
    const state = new ResourceWizardState();
    state.patch({ kind: 'link', title: 'a', linkUrl: 'https://example.com/guia' });
    expect(state.stepValid(1)).toBe(false);
    expect(state.issues()).toEqual([{ field: 'title', reason: 'length' }]);
  });

  it('keeps what was written when the kind changes', () => {
    const state = new ResourceWizardState();
    state.pickKind('link');
    state.patch({ linkUrl: 'https://example.com/guia' });
    state.pickKind('video');
    state.patch({ videoUrl: 'https://youtu.be/dQw4w9WgXcQ' });
    state.pickKind('file');
    state.patch({ file });
    state.pickKind('link');

    expect(state.draft().kind).toBe('link');
    expect(state.draft().linkUrl).toBe('https://example.com/guia');
    expect(state.draft().videoUrl).toBe('https://youtu.be/dQw4w9WgXcQ');
    expect(state.draft().file).toBe(file);
    expect(state.leftoverKinds()).toEqual(['file', 'video']);
  });

  it('does not advance from the content step while it is invalid, and shows the errors', () => {
    const state = new ResourceWizardState();
    expect(state.goTo(2)).toBe(false);
    expect(state.step()).toBe(1);
    expect(state.contentErrorsShown()).toBe(true);
    expect(state.reached()).toBe(1);
  });

  it('advances when the content is valid and can go back', () => {
    const state = new ResourceWizardState();
    state.pickKind('link');
    state.patch({ title: 'Guía', linkUrl: 'https://example.com' });
    expect(state.next()).toBe(true);
    expect(state.step()).toBe(2);
    expect(state.reached()).toBe(2);
    state.back();
    expect(state.step()).toBe(1);
  });

  it('asks before replacing text that is already written in that format', () => {
    const state = new ResourceWizardState();
    state.patch({ markdown: '# Mío' });
    expect(state.replaceText('markdown', '# Del archivo', 'import')).toBe('confirm');
    expect(state.draft().markdown).toBe('# Mío');
    state.pendingReplace()?.apply();
    expect(state.draft().markdown).toBe('# Del archivo');
    expect(state.pendingReplace()).toBeNull();
  });

  it('replaces an empty buffer without asking and converts Markdown to HTML', () => {
    const state = new ResourceWizardState();
    state.patch({ markdown: '# Hola\n\n**negrita**' });
    expect(state.convertToHtml()).toBe('applied');
    expect(state.draft().html).toContain('<h1');
    expect(state.draft().html).toContain('<strong>negrita</strong>');
  });
});

describe('text helpers', () => {
  it('removes scripts from the preview of a text resource', () => {
    const html = textPreviewHtml('<p>ok</p><script>alert(1)</script>', 'html');
    expect(html).toContain('ok');
    expect(html).not.toContain('<script');
  });

  it('reads the format from the file extension', () => {
    expect(importFormatOf('clase.md')).toBe('markdown');
    expect(importFormatOf('clase.MARKDOWN')).toBe('markdown');
    expect(importFormatOf('pagina.html')).toBe('html');
    expect(importFormatOf('pagina.htm')).toBe('html');
    expect(importFormatOf('apunte.pdf')).toBeNull();
  });

  it('formats sizes with a decimal comma', () => {
    expect(formatFileSize(860160)).toBe('840 KB');
    expect(formatFileSize(1572864)).toBe('1,5 MB');
  });

  it('says the bytes of a file under a kilobyte, not «0 KB»', () => {
    expect(formatFileSize(512)).toBe('512 B');
    expect(formatFileSize(300)).toBe('300 B');
    expect(formatFileSize(1024)).toBe('1 KB');
  });
});
