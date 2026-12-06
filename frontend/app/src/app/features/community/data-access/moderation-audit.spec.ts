import { describe, expect, it } from 'vitest';

import { englishI18n, portugueseI18n, spanishI18n } from '../../../core/i18n/i18n-testing';
import { snakeToCamel, transformKeys } from '../../../core/utils/case-converter.util';
import { MODERATION_AUDIT_ACTIONS } from './community.models';
import {
  moderationAuditActionLabel,
  moderationAuditActionTone,
  moderationAuditRoleLabel,
  toModerationAuditPage,
} from './moderation-audit';
import { MODERATION_AUDIT_BACKEND_PAGE } from './moderation-audit.fixtures';

/** The backend body after the case-converter interceptor, which is what `parse` receives. */
const wirePage = (): unknown => transformKeys(MODERATION_AUDIT_BACKEND_PAGE, snakeToCamel);

describe('moderation audit mapping', () => {
  it('offers exactly the action codes the backend records', () => {
    expect([...MODERATION_AUDIT_ACTIONS].sort()).toEqual(
      MODERATION_AUDIT_BACKEND_PAGE.items.map(item => item.action).sort(),
    );
  });

  it('maps the platform role and the delegation flag of a real backend page', () => {
    const page = toModerationAuditPage(wirePage());

    expect(page.total).toBe(12);
    expect(page.items).toHaveLength(12);
    expect(page.items[0]).toMatchObject({
      id: '0b4f6a8e-0000-4000-8000-000000000000',
      moderatorUserId: '5d1c7b52-3a8e-4c1f-9d2a-7f0e6b4c9a11',
      moderatorRole: 'PROFESSOR',
      isDelegated: false,
      action: 'EDIT_TAGS',
      targetType: 'POST',
      targetId: '9e2d4c6a-8b1f-4e3d-a5c7-1f2e3d4c5b6a',
      reason: 'Off-topic question',
      createdAt: '2026-10-25T14:30:00Z',
    });
    expect(page.items[1]).toMatchObject({ moderatorRole: 'STUDENT', isDelegated: true });
  });

  it('labels every action and role of a real backend page in Spanish and English', () => {
    const page = toModerationAuditPage(wirePage());
    for (const i18n of [spanishI18n(), englishI18n()]) {
      for (const item of page.items) {
        expect(moderationAuditActionLabel(i18n, item.action)).not.toContain('community.');
        expect(moderationAuditRoleLabel(i18n, item.moderatorRole)).not.toContain('community.');
      }
    }
    expect(moderationAuditActionLabel(spanishI18n(), 'CLOSE_POST')).toBe('Cerrar publicación');
    expect(moderationAuditActionLabel(englishI18n(), 'CLOSE_POST')).toBe('Close post');
    expect(moderationAuditRoleLabel(spanishI18n(), 'PROFESSOR')).toBe('Docente');
  });

  it('labels the dismissal of a report in every language, not as a humanized code', () => {
    expect(moderationAuditActionLabel(spanishI18n(), 'DISMISS_REPORT')).toBe('Rechazar reporte');
    expect(moderationAuditActionLabel(englishI18n(), 'DISMISS_REPORT')).toBe('Dismiss report');
    expect(moderationAuditActionLabel(portugueseI18n(), 'DISMISS_REPORT')).toBe(
      'Dispensar denúncia',
    );
  });

  it('gives the dismissal of a report the neutral tone, as it applies no sanction', () => {
    expect(moderationAuditActionTone('DISMISS_REPORT')).toBe('neutral');
    expect(moderationAuditActionTone('HIDE_CONTENT')).toBe('danger');
    expect(moderationAuditActionTone('RESTORE_CONTENT')).toBe('success');
  });

  it('maps the dismissal row of a real backend page with its target and delegation', () => {
    const page = toModerationAuditPage(wirePage());
    const dismissal = page.items.find(entry => entry.action === 'DISMISS_REPORT');

    expect(dismissal).toMatchObject({
      targetType: 'ANSWER',
      moderatorRole: 'STUDENT',
      isDelegated: true,
      reason: 'The answer follows the community rules',
    });
  });

  it('shows a readable label for an action or role the frontend does not know', () => {
    expect(moderationAuditActionLabel(englishI18n(), 'PIN_ANSWER')).toBe('Pin answer');
    expect(moderationAuditRoleLabel(englishI18n(), 'TEACHING_ASSISTANT')).toBe(
      'Teaching assistant',
    );
    expect(moderationAuditRoleLabel(spanishI18n(), null)).toBe('Desconocido');
    expect(moderationAuditRoleLabel(englishI18n(), '')).toBe('Unknown');
  });

  it('keeps an entry without action code and labels it as an unknown action', () => {
    const backendItem = MODERATION_AUDIT_BACKEND_PAGE.items[0];
    const page = toModerationAuditPage(
      transformKeys(
        { ...MODERATION_AUDIT_BACKEND_PAGE, items: [{ ...backendItem, action: null }] },
        snakeToCamel,
      ),
    );

    expect(page.items[0].action).toBe('');
    expect(moderationAuditActionLabel(spanishI18n(), page.items[0].action)).toBe(
      'Acción desconocida',
    );
    expect(moderationAuditActionLabel(englishI18n(), '')).toBe('Unknown action');
  });

  it('keeps the moderator name and the target the backend sends, and defaults them when absent', () => {
    const [bare] = toModerationAuditPage({ items: [{ id: 'a-1', targetType: 'POST' }] }).items;
    expect(bare).toMatchObject({
      moderatorDisplayName: null,
      targetPostId: null,
      targetExcerpt: null,
    });

    const [named] = toModerationAuditPage({
      items: [
        {
          id: 'a-2',
          targetType: 'ANSWER',
          moderatorDisplayName: 'Sofía Martínez',
          targetPostId: 'p-9',
          targetExcerpt: 'Una respuesta',
        },
      ],
    }).items;
    expect(named).toMatchObject({
      moderatorDisplayName: 'Sofía Martínez',
      targetPostId: 'p-9',
      targetExcerpt: 'Una respuesta',
    });
  });

  it('returns an empty page when the body is not an audit page', () => {
    expect(toModerationAuditPage(null)).toEqual({ items: [], page: 0, size: 0, total: 0 });
  });
});
