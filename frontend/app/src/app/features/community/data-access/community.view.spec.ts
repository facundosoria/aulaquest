import {
  contentAction,
  contentStateKey,
  contentStateStandsOut,
  kindLabelKey,
  REPORT_REASONS,
  reasonLabelKey,
  reasonRequiresDescription,
  reasonTone,
  statusLabelKey,
  statusTone,
} from './community.view';
import type { ReportReason, ReportStatus, ReportTargetType } from './community.models';

describe('community.view', () => {
  describe('reasonTone', () => {
    it('gives every reason a distinct tone, so colour is never the only carrier', () => {
      const tones = (
        ['SPAM', 'OFFENSIVE', 'DUPLICATE', 'INAPPROPRIATE', 'OTHER'] as ReportReason[]
      ).map(reasonTone);

      expect(tones).toEqual(['gold', 'danger', 'secondary', 'danger', 'neutral']);
    });
  });

  describe('statusTone', () => {
    it('marks a pending report as waiting and a resolved one as done', () => {
      expect(statusTone('PENDING')).toBe('gold');
      expect(statusTone('RESOLVED')).toBe('success');
      expect(statusTone('DISMISSED')).toBe('neutral');
    });
  });

  describe('report form reasons', () => {
    it('lists every reason once, with OTHER last', () => {
      expect(REPORT_REASONS).toEqual(['SPAM', 'OFFENSIVE', 'DUPLICATE', 'INAPPROPRIATE', 'OTHER']);
    });

    it('asks for a description only when the reason is OTHER', () => {
      expect(REPORT_REASONS.filter(reasonRequiresDescription)).toEqual(['OTHER']);
    });
  });

  describe('label keys', () => {
    it('lowercases the wire value into the i18n key', () => {
      expect(reasonLabelKey('INAPPROPRIATE')).toBe('community.moderation.reason.inappropriate');
      expect(kindLabelKey('COMMENT')).toBe('community.moderation.kind.comment');
      expect(statusLabelKey('DISMISSED')).toBe('community.moderation.status.dismissed');
    });

    it('covers every value of each union', () => {
      const reasons: ReportReason[] = ['SPAM', 'OFFENSIVE', 'DUPLICATE', 'INAPPROPRIATE', 'OTHER'];
      const kinds: ReportTargetType[] = ['POST', 'ANSWER', 'COMMENT'];
      const statuses: ReportStatus[] = ['PENDING', 'RESOLVED', 'DISMISSED'];

      expect(reasons.map(reasonLabelKey)).toEqual([
        'community.moderation.reason.spam',
        'community.moderation.reason.offensive',
        'community.moderation.reason.duplicate',
        'community.moderation.reason.inappropriate',
        'community.moderation.reason.other',
      ]);
      expect(kinds.map(kindLabelKey)).toEqual([
        'community.moderation.kind.post',
        'community.moderation.kind.answer',
        'community.moderation.kind.comment',
      ]);
      expect(statuses.map(statusLabelKey)).toEqual([
        'community.moderation.status.pending',
        'community.moderation.status.resolved',
        'community.moderation.status.dismissed',
      ]);
    });
  });

  describe('contentAction', () => {
    it('follows the current state of the content, not the report status', () => {
      expect(contentAction(true)).toBe('restore');
      expect(contentAction(false)).toBe('hide');
      expect(contentAction(null)).toBeNull();
    });
  });

  describe('contentStateKey', () => {
    it('names a restored content apart from one that was never hidden', () => {
      expect(contentStateKey('RESOLVED', false)).toBe('community.moderation.contentState.restored');
      expect(contentStateKey('PENDING', false)).toBe('community.moderation.contentState.visible');
      expect(contentStateKey('RESOLVED', true)).toBe('community.moderation.contentState.hidden');
      expect(contentStateKey('DISMISSED', null)).toBe('community.moderation.contentState.gone');
    });
  });

  describe('contentStateStandsOut', () => {
    it('flags only the content that departs from what the tab implies', () => {
      expect(contentStateStandsOut('RESOLVED', false)).toBe(true);
      expect(contentStateStandsOut('RESOLVED', true)).toBe(false);
      expect(contentStateStandsOut('PENDING', true)).toBe(true);
      expect(contentStateStandsOut('PENDING', false)).toBe(false);
      expect(contentStateStandsOut('DISMISSED', null)).toBe(false);
    });
  });
});
