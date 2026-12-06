import { spanishI18n } from '../../../core/i18n/i18n-testing';
import {
  DEFAULT_SECTION_SETTINGS,
  DEFAULT_SECTION_SETTINGS_RESPONSE,
  SECTIONS_PAGE_SIZE,
  SectionPageResponse,
  toSectionPaginatedResponse,
  visibilityConfig,
} from './section.models';

const es = spanishI18n();

describe('section.models', () => {
  describe('toSectionPaginatedResponse', () => {
    it('maps a Spring page response into the standard PaginatedResponse', () => {
      const raw: SectionPageResponse = {
        content: [
          {
            id: 's1',
            courseCohortId: 'c1',
            title: 'Unidad 1',
            description: 'desc',
            orderIndex: 0,
            isVisible: true,
            isActive: true,
            activeActivityCount: 3,
            settings: DEFAULT_SECTION_SETTINGS_RESPONSE,
            createdAt: '2026-01-01T00:00:00Z',
            updatedAt: '2026-01-02T00:00:00Z',
          },
        ],
        page: 1,
        size: 50,
        totalElements: 60,
        totalPages: 2,
      };

      const result = toSectionPaginatedResponse(raw);

      expect(result.data).toEqual(raw.content);
      expect(result.pagination).toEqual({
        page: 1,
        pageSize: 50,
        totalItems: 60,
        totalPages: 2,
      });
      expect(result.success).toBe(true);
      expect(typeof result.timestamp).toBe('string');
    });

    it('returns safe defaults when the raw response is undefined', () => {
      const result = toSectionPaginatedResponse(undefined);

      expect(result.data).toEqual([]);
      expect(result.pagination).toEqual({
        page: 0,
        pageSize: SECTIONS_PAGE_SIZE,
        totalItems: 0,
        totalPages: 0,
      });
      expect(result.success).toBe(true);
    });

    it('supports MARKDOWN format in section content settings', () => {
      const settings = {
        ...DEFAULT_SECTION_SETTINGS,
        content: {
          format: 'MARKDOWN' as const,
          html: '# Markdown Title',
        },
      };
      expect(settings.content.format).toBe('MARKDOWN');
    });
  });

  describe('visibilityConfig', () => {
    it('describes a visible section (green, check, text label)', () => {
      const config = visibilityConfig(true);
      expect(es.t(config.label)).toBe('Visible');
      expect(config.tone).toBe('success');
      expect(config.icon).toBe('check');
      expect(es.t(config.ariaLabel)).toContain('visible');
    });

    it('describes a hidden section (neutral, lock, text label)', () => {
      const config = visibilityConfig(false);
      expect(es.t(config.label)).toBe('Oculta');
      expect(config.tone).toBe('neutral');
      expect(config.icon).toBe('lock');
      expect(es.t(config.ariaLabel)).toContain('oculta');
    });
  });
});
