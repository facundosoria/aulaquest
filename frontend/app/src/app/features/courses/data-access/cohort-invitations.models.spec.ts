import {
  canResendInvitation,
  InvitationRosterEntry,
  InvitationSummary,
  invitationEntryName,
  INVITATION_STATUS_LABEL_KEYS,
  invitationSentLabel,
  statusCount,
  timeAgo,
} from './cohort-invitations.models';

function entry(overrides: Partial<InvitationRosterEntry> = {}): InvitationRosterEntry {
  return {
    id: 'roster-1',
    institutionalEmail: 'usuario25@example.com',
    ...overrides,
  };
}

describe('cohort-invitations.models', () => {
  describe('status labels', () => {
    it('labels FAILED and BOUNCED as not delivered until real bounces exist', () => {
      expect(INVITATION_STATUS_LABEL_KEYS.FAILED).toBe('cohort.invitations.status.notDelivered');
      expect(INVITATION_STATUS_LABEL_KEYS.BOUNCED).toBe('cohort.invitations.status.notDelivered');
    });
  });

  describe('timeAgo', () => {
    const now = Date.parse('2026-10-06T12:00:00Z');

    it('describes past instants in spanish', () => {
      expect(timeAgo('2026-10-06T11:55:00Z', now)).toContain('5');
      expect(timeAgo(new Date(now - 3 * 86_400_000).toISOString(), now)).toContain('3 días');
    });

    it('returns an empty string for missing or invalid values', () => {
      expect(timeAgo(null, now)).toBe('');
      expect(timeAgo('not-a-date', now)).toBe('');
    });
  });

  describe('invitationSentLabel', () => {
    const now = Date.parse('2026-10-06T12:00:00Z');

    it('shows the last send time for a delivered invitation', () => {
      const label = invitationSentLabel(
        entry({ invitationStatus: 'SENT', lastSentAt: '2026-10-06T09:00:00Z' }),
        now,
        'es-AR',
        '',
      );

      expect(label).toContain('3');
    });

    it('falls back to invitedAt when no delivery result arrived', () => {
      const label = invitationSentLabel(
        entry({ invitationStatus: 'SENT', invitedAt: '2026-10-06T11:30:00Z' }),
        now,
        'es-AR',
        '',
      );

      expect(label).toContain('30');
    });

    it('marks a queue older than 15 minutes as unconfirmed', () => {
      const label = invitationSentLabel(
        entry({ invitationStatus: 'QUEUED', invitedAt: '2026-10-06T11:00:00Z' }),
        now,
        'es-AR',
        'Sin confirmación de envío',
      );

      expect(label).toBe('Sin confirmación de envío');
    });

    it('still shows the wait of a fresh queue', () => {
      const label = invitationSentLabel(
        entry({ invitationStatus: 'QUEUED', invitedAt: '2026-10-06T11:55:00Z' }),
        now,
        'es-AR',
        'Sin confirmación de envío',
      );

      expect(label).not.toBe('Sin confirmación de envío');
      expect(label).toContain('5');
    });

    it('shows a dash when nothing was ever sent', () => {
      expect(invitationSentLabel(entry(), now, 'es-AR', 'Sin confirmación de envío')).toBe('—');
    });
  });

  describe('canResendInvitation', () => {
    it('accepts only the statuses the backend can invite again', () => {
      for (const status of ['SENT', 'FAILED', 'BOUNCED', 'QUEUED', 'LOCKED'] as const) {
        expect(canResendInvitation(entry({ invitationStatus: status }))).toBe(true);
      }
      for (const status of [
        'NOT_INVITED',
        'PENDING_SEND',
        'REGISTERED',
        'ENROLLED',
        'SKIPPED',
      ] as const) {
        expect(canResendInvitation(entry({ invitationStatus: status }))).toBe(false);
      }
    });
  });

  describe('invitationEntryName', () => {
    it('joins the names or falls back to a dash', () => {
      expect(invitationEntryName(entry({ firstName: 'Ana', lastName: 'Pérez' }))).toBe('Ana Pérez');
      expect(invitationEntryName(entry())).toBe('—');
    });
  });

  describe('statusCount', () => {
    it('reads the counter or defaults to zero', () => {
      const summary: InvitationSummary = {
        total: 3,
        counts: { SENT: 2 },
        expiredCount: 0,
        registrationAlertDays: 7,
        unfinishedAfterAlertDays: 1,
      };

      expect(statusCount(summary, 'SENT')).toBe(2);
      expect(statusCount(summary, 'FAILED')).toBe(0);
      expect(statusCount(undefined, 'SENT')).toBe(0);
    });
  });
});
