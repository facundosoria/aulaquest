import { describe, expect, it } from 'vitest';

import type { NodeMaterial } from '../data-access/roadmap/roadmap.models';
import {
  MATERIAL_URL_EXPIRY_MARGIN_MS,
  embeddedViewerOf,
  isMaterialUrlExpired,
  isOpenableMaterialUrl,
  isSameOriginUrl,
  openableUrlOf,
  probeStorageFile,
} from './material-access';

describe('material-access', () => {
  const NOW = Date.parse('2026-06-01T12:00:00Z');

  describe('isMaterialUrlExpired', () => {
    it('is expired when the instant already passed', () => {
      expect(isMaterialUrlExpired('2026-06-01T11:59:59Z', NOW)).toBe(true);
    });

    it('is expired when it expires in less than the margin', () => {
      expect(isMaterialUrlExpired(new Date(NOW + 29_999).toISOString(), NOW)).toBe(true);
    });

    it('is still valid at exactly the margin and beyond', () => {
      const atMargin = new Date(NOW + MATERIAL_URL_EXPIRY_MARGIN_MS).toISOString();

      expect(isMaterialUrlExpired(atMargin, NOW)).toBe(false);
      expect(isMaterialUrlExpired('2026-06-01T13:00:00Z', NOW)).toBe(false);
    });

    it('honors a custom margin', () => {
      expect(isMaterialUrlExpired(new Date(NOW + 60_000).toISOString(), NOW, 120_000)).toBe(true);
    });

    it('does not treat a missing or unparsable expiry as expired', () => {
      expect(isMaterialUrlExpired(undefined, NOW)).toBe(false);
      expect(isMaterialUrlExpired('not a date', NOW)).toBe(false);
    });
  });

  describe('isOpenableMaterialUrl', () => {
    it('accepts absolute https and http URLs', () => {
      expect(isOpenableMaterialUrl('https://files.example/a?sig=1')).toBe(true);
      // The platform's object storage signs plain http over the tailnet, and a local front
      // rewrites it to its own http://localhost origin
      expect(
        isOpenableMaterialUrl(
          'http://nodo-2.red-privada.invalid:3900/course/a.pdf?X-Amz-Signature=1',
        ),
      ).toBe(true);
      expect(
        isOpenableMaterialUrl('http://localhost:4300/_s3/course/a.pdf?X-Amz-Signature=1'),
      ).toBe(true);
    });

    it('discards any other scheme, relative paths and empty values', () => {
      for (const url of [
        'ftp://files.example/a',
        'javascript:alert(1)',
        'JavaScript:alert(1)',
        'data:text/html,<p>x</p>',
        '/mock/materials/1',
        'not a url',
        '',
        undefined,
      ]) {
        expect(isOpenableMaterialUrl(url)).toBe(false);
      }
    });
  });

  describe('openableUrlOf', () => {
    const published: NodeMaterial = {
      contentId: 'c-1',
      status: 'published',
      accessUrl: 'https://files.example/a',
    };

    it('gives the URL of a published material', () => {
      expect(openableUrlOf(published)).toBe('https://files.example/a');
      expect(openableUrlOf({ ...published, accessUrl: 'http://files.example/a' })).toBe(
        'http://files.example/a',
      );
    });

    it('gives nothing for other statuses, bad schemes or no material', () => {
      expect(openableUrlOf({ ...published, status: 'draft' })).toBeUndefined();
      expect(openableUrlOf({ ...published, accessUrl: 'javascript:alert(1)' })).toBeUndefined();
      expect(openableUrlOf(undefined)).toBeUndefined();
    });
  });

  describe('embeddedViewerOf', () => {
    const APP = 'http://localhost:8000';
    const signed = (file: string, origin = APP): string =>
      `${origin}/_s3/course/${file}?X-Amz-Signature=abc`;

    it.each([
      ['guia.pdf', 'pdf'],
      ['Guia.PDF', 'pdf'],
      ['clase.mp4', 'video'],
      ['clase.webm', 'video'],
      ['diagrama.png', 'image'],
      ['foto.jpeg', 'image'],
    ])('shows %s from the app origin in the %s viewer', (file, viewer) => {
      expect(embeddedViewerOf(signed(file), APP)).toBe(viewer);
    });

    it('keeps the new tab for a URL on another origin, even a PDF', () => {
      expect(
        embeddedViewerOf(signed('guia.pdf', 'http://nodo-2.red-privada.invalid:3900'), APP),
      ).toBeUndefined();
    });

    it.each(['notas.txt', 'sin-extension'])('never frames %s', file => {
      expect(embeddedViewerOf(signed(file), APP)).toBeUndefined();
    });

    // The html viewer frames the sanitized text in a sandbox, never the file itself, so an
    // uploaded page cannot run with the app session.
    it.each(['pagina.html', 'apunte.pdf.html', 'viejo.HTM'])('shows %s as an HTML page', file => {
      expect(embeddedViewerOf(signed(file), APP)).toBe('html');
    });

    it('frames nothing that is not an openable URL', () => {
      expect(embeddedViewerOf('javascript:alert(1)', APP)).toBeUndefined();
      expect(embeddedViewerOf(undefined, APP)).toBeUndefined();
    });
  });

  describe('isSameOriginUrl', () => {
    const APP = 'http://localhost:8000';

    it('is true only for an openable URL on the app origin', () => {
      expect(isSameOriginUrl(`${APP}/_s3p/course/a.pdf?sig=1`, APP)).toBe(true);
      expect(isSameOriginUrl('https://uvs.frc.utn.edu.ar/a.pdf', APP)).toBe(false);
      expect(isSameOriginUrl('javascript:alert(1)', APP)).toBe(false);
      expect(isSameOriginUrl(undefined, APP)).toBe(false);
    });
  });

  describe('probeStorageFile', () => {
    const answer =
      (body: string, headers: Record<string, string>, status = 206) =>
      () =>
        Promise.resolve(new Response(body, { status, headers }));

    it('reads the MIME type and the name the storage sends', async () => {
      const info = await probeStorageFile(
        'https://s3/key',
        undefined,
        answer('# Hi', {
          'content-type': 'text/markdown; charset=utf-8',
          'content-disposition': 'attachment; filename="guide.md"',
        }),
      );
      expect(info).toEqual({ contentType: 'text/markdown', fileName: 'guide.md' });
    });

    it('recognizes a PDF served as a generic binary by its signature', async () => {
      const info = await probeStorageFile(
        'https://s3/key',
        undefined,
        answer('%PDF-', { 'content-type': 'application/octet-stream' }),
      );
      expect(info.contentType).toBe('application/pdf');
    });

    it('reads nothing when the storage refuses or fails', async () => {
      const empty = { contentType: null, fileName: null };
      expect(await probeStorageFile('https://s3/key', undefined, answer('', {}, 403))).toEqual(
        empty,
      );
      expect(
        await probeStorageFile('https://s3/key', undefined, () => Promise.reject(new Error('x'))),
      ).toEqual(empty);
    });
  });
});
