import { CohortParticipant } from './cohort-participant.models';
import {
  cohortTeachingTeam,
  extractTutorsList,
  isTutorCurrentUser,
  mergeTutorEntries,
  participantToTutorEntry,
} from './cohort-tutors.util';

describe('cohort-tutors.util', () => {
  const currentUser = {
    id: 'user-1',
    email: 'usuario25@example.com',
    firstName: 'Ana',
    lastName: 'Gomez',
  };

  describe('isTutorCurrentUser', () => {
    it('returns false when currentUser is null or undefined', () => {
      expect(isTutorCurrentUser({ name: 'Ana Gomez' }, null)).toBe(false);
      expect(isTutorCurrentUser({ name: 'Ana Gomez' }, undefined)).toBe(false);
    });

    it('matches by ID', () => {
      expect(isTutorCurrentUser({ id: 'user-1', name: 'Other Name' }, currentUser)).toBe(true);
      expect(isTutorCurrentUser({ id: 'user-2', name: 'Other Name' }, currentUser)).toBe(false);
    });

    it('matches by institutional email ignoring case and spaces', () => {
      expect(isTutorCurrentUser({ email: ' usuario25@example.com ' }, currentUser)).toBe(true);
      expect(isTutorCurrentUser({ email: 'usuario64@example.com' }, currentUser)).toBe(false);
    });

    it('matches by full name ignoring case and spaces', () => {
      expect(isTutorCurrentUser({ name: 'Ana Gomez' }, currentUser)).toBe(true);
      expect(isTutorCurrentUser({ name: ' ana gomez ' }, currentUser)).toBe(true);
      expect(isTutorCurrentUser({ name: 'Juan Perez' }, currentUser)).toBe(false);
    });
  });

  describe('extractTutorsList', () => {
    it('returns empty array when professors setting is missing or empty', () => {
      expect(extractTutorsList(null, currentUser)).toEqual([]);
      expect(extractTutorsList({}, currentUser)).toEqual([]);
      expect(extractTutorsList({ professors: [] }, currentUser)).toEqual([]);
    });

    it('parses structured object professors and identifies current user', () => {
      const settings = {
        professors: [
          { id: 'user-1', name: 'Ana Gomez', role: 'Titular', email: 'usuario25@example.com' },
          { id: 'user-2', name: 'Carlos Diaz', role: 'Adjunto' },
        ],
      };

      const result = extractTutorsList(settings, currentUser);
      expect(result).toEqual([
        {
          id: 'user-1',
          name: 'Ana Gomez',
          email: 'usuario25@example.com',
          role: 'Titular',
          isCurrentUser: true,
        },
        {
          id: 'user-2',
          name: 'Carlos Diaz',
          email: undefined,
          role: 'Adjunto',
          isCurrentUser: false,
        },
      ]);
    });

    it('parses plain string professors', () => {
      const settings = {
        professors: ['Ana Gomez', 'Profesor X'],
      };

      const result = extractTutorsList(settings, currentUser);
      expect(result).toEqual([
        { id: 'Ana Gomez', name: 'Ana Gomez', isCurrentUser: true },
        { id: 'Profesor X', name: 'Profesor X', isCurrentUser: false },
      ]);
    });
  });

  describe('participantToTutorEntry', () => {
    const participant: CohortParticipant = {
      id: 'part-1',
      userId: 'prof-1',
      firstName: 'Carla',
      lastName: 'Ruiz',
      email: 'usuario65@example.com',
      role: 'PROFESSOR',
      status: 'ACTIVE',
    };

    it('uses the user id, the composed name and the email', () => {
      expect(participantToTutorEntry(participant)).toEqual({
        id: 'prof-1',
        name: 'Carla Ruiz',
        email: 'usuario65@example.com',
        role: 'PROFESSOR',
      });
    });

    it('prefers the full name and falls back to the email without a name', () => {
      expect(participantToTutorEntry({ ...participant, fullName: 'Dra. Carla Ruiz' }).name).toBe(
        'Dra. Carla Ruiz',
      );
      expect(
        participantToTutorEntry({ ...participant, firstName: undefined, lastName: undefined }).name,
      ).toBe('usuario65@example.com');
    });

    it('leaves out a blank email', () => {
      expect('email' in participantToTutorEntry({ ...participant, email: '' })).toBe(false);
    });
  });

  describe('mergeTutorEntries', () => {
    const saved = [{ id: 'prof-1', name: 'Prof. Original', role: 'Profesor' }];

    it('appends the professors assigned after the creation', () => {
      const merged = mergeTutorEntries(saved, {
        active: [{ id: 'prof-2', name: 'Prof. Nueva', role: 'PROFESSOR_READ_ONLY' }],
        withdrawn: [],
      });

      expect(merged.map(tutor => tutor.name)).toEqual(['Prof. Original', 'Prof. Nueva']);
    });

    it('lists a professor in both sources once, with the current data', () => {
      const merged = mergeTutorEntries(saved, {
        active: [{ id: 'prof-1', name: 'Prof. Original', role: 'PROFESSOR' }],
        withdrawn: [],
      });

      expect(merged).toEqual([{ id: 'prof-1', name: 'Prof. Original', role: 'PROFESSOR' }]);
    });

    it('matches by email ignoring case when an entry has no id', () => {
      const merged = mergeTutorEntries([{ name: 'Ana', email: 'usuario25@example.com' }], {
        active: [{ id: 'prof-3', name: 'Ana Gomez', email: 'usuario25@example.com' }],
        withdrawn: [],
      });

      expect(merged).toEqual([{ id: 'prof-3', name: 'Ana Gomez', email: 'usuario25@example.com' }]);
    });

    it('drops a saved professor that was withdrawn', () => {
      const merged = mergeTutorEntries(saved, {
        active: [],
        withdrawn: [{ id: 'prof-1', name: 'Prof. Original' }],
      });

      expect(merged).toEqual([]);
    });

    it('keeps the saved professors when there is no staff to compare', () => {
      expect(mergeTutorEntries(saved, { active: [], withdrawn: [] })).toEqual(saved);
      expect(mergeTutorEntries([], { active: [], withdrawn: [] })).toEqual([]);
    });
  });

  describe('cohortTeachingTeam', () => {
    it('completes the settings professors with the current staff', () => {
      const team = cohortTeachingTeam(
        { professors: [{ professorId: 'prof-1', name: 'Prof. Original' }] },
        { active: [{ id: 'prof-2', name: 'Prof. Nueva' }], withdrawn: [] },
      );

      expect(team.map(tutor => tutor.id)).toEqual(['prof-1', 'prof-2']);
      expect('isCurrentUser' in team[0]).toBe(false);
    });

    it('builds the team from the staff when the settings have none', () => {
      expect(
        cohortTeachingTeam(undefined, {
          active: [{ id: 'prof-2', name: 'Prof. Nueva' }],
          withdrawn: [],
        }),
      ).toEqual([{ id: 'prof-2', name: 'Prof. Nueva' }]);
    });
  });
});
