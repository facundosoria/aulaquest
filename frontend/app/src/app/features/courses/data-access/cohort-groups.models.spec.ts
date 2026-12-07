import {
  CohortParticipant,
  cohortParticipantName,
  isParticipantActive,
  participantBelongsToGroup,
} from './cohort-groups.models';

describe('cohort group model helpers', () => {
  const participant: CohortParticipant = {
    id: 'enrollment-1',
    userId: 'user-1',
    fullName: 'Ana Pérez',
    email: 'ana@example.com',
    status: 'ACTIVE',
    groups: [{ id: 'group-1', courseCohortId: 'cohort-1', name: 'el equipo del módulo' }],
  };

  it('uses the participant full name as its display label', () => {
    expect(cohortParticipantName(participant)).toBe('Ana Pérez');
  });

  it('uses nested user details from the cohort participants endpoint', () => {
    const participantWithUser: CohortParticipant = {
      id: 'enrollment-2',
      user: {
        firstNames: 'Cora',
        lastNames: 'River',
        email: 'cora@example.com',
      },
    };

    expect(cohortParticipantName(participantWithUser)).toBe('Cora River');
  });

  it('checks memberships using the groups collection', () => {
    expect(participantBelongsToGroup(participant, 'group-1')).toBe(true);
    expect(participantBelongsToGroup(participant, 'group-2')).toBe(false);
  });

  it('checks whether a participant is enrolled and active', () => {
    expect(isParticipantActive(participant)).toBe(true);
    expect(isParticipantActive({ ...participant, status: 'VALIDATED' })).toBe(true);
    expect(isParticipantActive({ ...participant, status: 'PENDING' })).toBe(false);
    expect(isParticipantActive({ ...participant, status: 'INACTIVE' })).toBe(false);
    expect(isParticipantActive({ ...participant, id: undefined })).toBe(false);
  });
});
