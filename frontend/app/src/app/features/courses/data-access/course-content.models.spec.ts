import { spanishI18n } from '../../../core/i18n/i18n-testing';
import {
  CONTENT_FILE_ACCEPT,
  CONTENT_URL_MAX_LENGTH,
  CourseContent,
  MAX_CONTENT_FILE_BYTES,
  contentIconName,
  contentTypeLabel,
  extensionOf,
  externalHost,
  formatFileSize,
  mimeTypeFor,
  isPrivateRepository,
  repositoryName,
  validateContentFile,
  validateExternalUrl,
  validateGithubRepositoryUrl,
  validateGithubToken,
} from './course-content.models';

const es = spanishI18n();

function fileOfSize(name: string, size: number): File {
  // A sparse File: only its size matters for the checks.
  return new File([new Uint8Array(size)], name);
}

function content(overrides: Partial<CourseContent>): CourseContent {
  return {
    id: 'k1',
    courseCohortId: 'c1',
    courseSectionId: null,
    type: 'FILE',
    title: 'Material',
    externalUrl: null,
    fileName: 'a.pdf',
    contentType: 'application/pdf',
    size: 10,
    status: 'READY',
    createdDatetime: '2026-01-01T00:00:00Z',
    ...overrides,
  };
}

describe('course-content.models', () => {
  describe('extensionOf', () => {
    it('returns the lower-case extension after the last dot', () => {
      expect(extensionOf('Informe.PDF')).toBe('pdf');
      expect(extensionOf('mi.tp.final.docx')).toBe('docx');
    });

    it('returns an empty string without a usable extension', () => {
      expect(extensionOf('informe')).toBe('');
      expect(extensionOf('informe.')).toBe('');
    });
  });

  describe('mimeTypeFor', () => {
    it('maps each accepted extension to the MIME type the backend expects', () => {
      expect(mimeTypeFor('a.pdf')).toBe('application/pdf');
      expect(mimeTypeFor('a.csv')).toBe('text/csv');
      expect(mimeTypeFor('a.txt')).toBe('text/plain');
      expect(mimeTypeFor('guia.md')).toBe('text/markdown');
      expect(mimeTypeFor('guia.markdown')).toBe('text/markdown');
      expect(mimeTypeFor('a.docx')).toContain('wordprocessingml');
      expect(mimeTypeFor('a.xlsx')).toContain('spreadsheetml');
      expect(mimeTypeFor('a.pptx')).toContain('presentationml');
      expect(mimeTypeFor('a.png')).toBe('image/png');
      expect(mimeTypeFor('a.webp')).toBe('image/webp');
    });

    it('accepts both JPEG extensions, in any case', () => {
      expect(mimeTypeFor('foto.jpg')).toBe('image/jpeg');
      expect(mimeTypeFor('FOTO.JPEG')).toBe('image/jpeg');
    });

    it('returns null for anything else', () => {
      expect(mimeTypeFor('virus.exe')).toBeNull();
      expect(mimeTypeFor('clase.mp4')).toBeNull();
      expect(mimeTypeFor('informe.pdf.exe')).toBeNull();
      expect(mimeTypeFor('sin-extension')).toBeNull();
    });
  });

  describe('CONTENT_FILE_ACCEPT', () => {
    it('lists every accepted extension for the file picker', () => {
      expect(CONTENT_FILE_ACCEPT).toBe(
        '.pdf,.docx,.xlsx,.pptx,.csv,.txt,.md,.markdown,.png,.jpg,.jpeg,.webp',
      );
    });
  });

  describe('validateContentFile', () => {
    it('accepts a valid file', () => {
      expect(
        es.t(validateContentFile(fileOfSize('informe.pdf', 1000)), {
          maxMb: MAX_CONTENT_FILE_BYTES / (1024 * 1024),
        }),
      ).toBe('');
    });

    it('accepts a valid markdown file', () => {
      expect(validateContentFile(fileOfSize('guia.md', 100))).toBe('');
    });

    it('accepts a file of exactly 20 MB', () => {
      expect(
        es.t(validateContentFile(fileOfSize('justo.pdf', MAX_CONTENT_FILE_BYTES)), {
          maxMb: MAX_CONTENT_FILE_BYTES / (1024 * 1024),
        }),
      ).toBe('');
    });

    it('rejects a file one byte over 20 MB', () => {
      expect(
        es.t(validateContentFile(fileOfSize('grande.pdf', MAX_CONTENT_FILE_BYTES + 1)), {
          maxMb: MAX_CONTENT_FILE_BYTES / (1024 * 1024),
        }),
      ).toContain('20 MB');
    });

    it('rejects an empty file', () => {
      expect(
        es.t(validateContentFile(fileOfSize('vacio.pdf', 0)), {
          maxMb: MAX_CONTENT_FILE_BYTES / (1024 * 1024),
        }),
      ).toContain('vacío');
    });

    it('rejects a type that is not allowed', () => {
      expect(validateContentFile(fileOfSize('guia.exe', 10))).toBe(
        'courses.content.errors.fileType',
      );
      expect(
        es.t(validateContentFile(fileOfSize('virus.exe', 10)), {
          maxMb: MAX_CONTENT_FILE_BYTES / (1024 * 1024),
        }),
      ).toContain('no permitido');
    });
  });

  describe('validateExternalUrl', () => {
    it('accepts http and https addresses', () => {
      expect(
        es.t(validateExternalUrl('https://example.com/guia'), {
          maxLength: CONTENT_URL_MAX_LENGTH,
        }),
      ).toBe('');
      expect(
        es.t(validateExternalUrl('http://example.com'), { maxLength: CONTENT_URL_MAX_LENGTH }),
      ).toBe('');
      expect(
        es.t(validateExternalUrl('  https://youtu.be/abc123  '), {
          maxLength: CONTENT_URL_MAX_LENGTH,
        }),
      ).toBe('');
    });

    it('requires a value', () => {
      expect(es.t(validateExternalUrl(''), { maxLength: CONTENT_URL_MAX_LENGTH })).toContain(
        'obligatoria',
      );
      expect(es.t(validateExternalUrl('   '), { maxLength: CONTENT_URL_MAX_LENGTH })).toContain(
        'obligatoria',
      );
    });

    it('rejects any other scheme', () => {
      expect(
        es.t(validateExternalUrl('javascript:alert(1)'), { maxLength: CONTENT_URL_MAX_LENGTH }),
      ).toContain('http');
      expect(
        es.t(validateExternalUrl('ftp://example.com/a'), { maxLength: CONTENT_URL_MAX_LENGTH }),
      ).toContain('http');
      expect(
        es.t(validateExternalUrl('data:text/html,hola'), { maxLength: CONTENT_URL_MAX_LENGTH }),
      ).toContain('http');
    });

    it('rejects an address that is not valid', () => {
      expect(
        es.t(validateExternalUrl('example.com/guia'), { maxLength: CONTENT_URL_MAX_LENGTH }),
      ).toContain('no es válida');
      expect(
        es.t(validateExternalUrl('https://'), { maxLength: CONTENT_URL_MAX_LENGTH }),
      ).toContain('no es válida');
    });

    it('rejects spaces and embedded credentials', () => {
      expect(
        es.t(validateExternalUrl('https://example.com/con espacio'), {
          maxLength: CONTENT_URL_MAX_LENGTH,
        }),
      ).toContain('espacios');
      expect(
        es.t(validateExternalUrl('https://usuario:clave@example.com/'), {
          maxLength: CONTENT_URL_MAX_LENGTH,
        }),
      ).toContain('usuario');
    });

    it('rejects an address over the maximum length', () => {
      const prefix = 'https://example.com/';
      const longest = prefix + 'a'.repeat(CONTENT_URL_MAX_LENGTH - prefix.length);

      expect(es.t(validateExternalUrl(longest), { maxLength: CONTENT_URL_MAX_LENGTH })).toBe('');
      expect(
        es.t(validateExternalUrl(longest + 'a'), { maxLength: CONTENT_URL_MAX_LENGTH }),
      ).toContain(String(CONTENT_URL_MAX_LENGTH));
    });
  });

  describe('validateGithubRepositoryUrl', () => {
    const check = (raw: string): string =>
      es.t(validateGithubRepositoryUrl(raw), { maxLength: CONTENT_URL_MAX_LENGTH });

    it('accepts a repository, with or without a branch', () => {
      expect(check('https://github.com/utn/tp-final')).toBe('');
      expect(check('https://github.com/utn/tp-final/tree/develop')).toBe('');
      expect(check('  https://www.github.com/utn/tp-final.git  ')).toBe('');
    });

    it('rejects another host or an address without owner and repository', () => {
      expect(check('https://gitlab.com/utn/tp-final')).toContain('repositorio de GitHub');
      expect(check('https://github.com/utn')).toContain('repositorio de GitHub');
      expect(check('https://github.com/')).toContain('repositorio de GitHub');
    });

    it('applies the checks of any address first', () => {
      expect(check('')).toContain('obligatoria');
      expect(check('javascript:alert(1)')).toContain('http');
    });
  });

  describe('presentation helpers', () => {
    it('labels each content type', () => {
      expect(es.t(contentTypeLabel('FILE'))).toBe('Archivo');
      expect(es.t(contentTypeLabel('LINK'))).toBe('Enlace');
      expect(es.t(contentTypeLabel('VIDEO_EXTERNAL'))).toBe('Video');
      expect(es.t(contentTypeLabel('GITHUB_REPO'))).toBe('Repositorio de GitHub');
    });

    it('names a repository by its owner and name', () => {
      const repository = {
        owner: 'utn',
        name: 'tp-final',
        ref: 'main',
        commitSha: 'abc',
        description: null,
        treeTruncated: false,
      };
      expect(repositoryName(content({ type: 'GITHUB_REPO', repository }))).toBe('utn/tp-final');
      expect(repositoryName(content({ type: 'GITHUB_REPO', repository: null }))).toBeNull();
      expect(repositoryName(content({ type: 'LINK' }))).toBeNull();
    });

    it('tells a private repository by the visibility the backend returns', () => {
      const repository = {
        owner: 'utn',
        name: 'tp-final',
        ref: 'main',
        commitSha: 'abc',
        description: null,
        treeTruncated: false,
      };
      expect(
        isPrivateRepository(
          content({ type: 'GITHUB_REPO', repository: { ...repository, visibility: 'PRIVATE' } }),
        ),
      ).toBe(true);
      expect(isPrivateRepository(content({ type: 'GITHUB_REPO', repository }))).toBe(false);
      expect(isPrivateRepository(content({ type: 'LINK' }))).toBe(false);
    });

    it('accepts a blank token, a fine-grained or a classic one, and nothing else', () => {
      expect(validateGithubToken('  ')).toBe('');
      expect(validateGithubToken(` github_pat_${'a'.repeat(40)} `)).toBe('');
      expect(validateGithubToken(`ghp_${'A1b2'.repeat(9)}`)).toBe('');
      expect(validateGithubToken('mi-clave')).toBe('courses.content.errors.repositoryToken');
      expect(validateGithubToken('github_pat_corto')).toBe(
        'courses.content.errors.repositoryToken',
      );
    });

    it('picks an icon by type, with a PDF icon for PDF files', () => {
      expect(contentIconName(content({ type: 'VIDEO_EXTERNAL' }))).toBe('video');
      expect(contentIconName(content({ type: 'LINK' }))).toBe('link');
      expect(contentIconName(content({ type: 'GITHUB_REPO' }))).toBe('folder');
      expect(contentIconName(content({ contentType: 'application/pdf' }))).toBe('pdf');
      expect(contentIconName(content({ contentType: 'text/csv' }))).toBe('folder');
    });

    it('formats sizes in bytes, kilobytes and megabytes', () => {
      expect(formatFileSize(850)).toBe('850 B');
      expect(formatFileSize(12 * 1024 + 512)).toBe('12,5 KB');
      expect(formatFileSize(3.2 * 1024 * 1024)).toBe('3,2 MB');
    });

    it('shows the host of an address, or the raw value when it cannot be parsed', () => {
      expect(externalHost('https://youtu.be/abc123')).toBe('youtu.be');
      expect(externalHost('no-es-una-url')).toBe('no-es-una-url');
    });
  });
});
