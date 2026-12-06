import { CohortRole, isCohortAuthoringAvailable, MembershipRole } from './course-cohort.models';

describe('cohort role contract', () => {
  // The courses service keeps its institutional roles in Spanish, so these
  // literals are the wire format and not a naming choice. The English
  // `CohortRole` handles are only an ergonomic layer on top of them. If the
  // service ever changes a role name, the mismatch shows up here instead of
  // silently making every role comparison in the feature evaluate to false.
  it('pins the wire values of the English role handles', () => {
    expect(CohortRole.Manager).toBe('GESTOR');
    expect(CohortRole.Professor).toBe('PROFESSOR');
    expect(CohortRole.ReadOnlyProfessor).toBe('PROFESSOR_READ_ONLY');
  });

  it('names the handles in English, leaving no Spanish identifier to read', () => {
    // The identifiers are English even though the values they carry are the
    // Spanish wire literals, so feature code reads in English throughout.
    expect(Object.keys(CohortRole)).toEqual(['Manager', 'Professor', 'ReadOnlyProfessor']);
    expect(Object.keys(MembershipRole)).toEqual([
      'Manager',
      'Professor',
      'ReadOnlyProfessor',
      'Student',
    ]);
  });

  it('exposes the membership roles as the professor roles plus the student role', () => {
    expect(MembershipRole.Manager).toBe(CohortRole.Manager);
    expect(MembershipRole.Professor).toBe(CohortRole.Professor);
    expect(MembershipRole.ReadOnlyProfessor).toBe(CohortRole.ReadOnlyProfessor);
    expect(MembershipRole.Student).toBe('STUDENT');
  });
});

describe('cohort authoring gate', () => {
  it('requires both flags to be explicitly true', () => {
    expect(isCohortAuthoringAvailable({ aiEnabled: true, authoringEnabled: true })).toBe(true);
    expect(isCohortAuthoringAvailable({ aiEnabled: false, authoringEnabled: true })).toBe(false);
    expect(isCohortAuthoringAvailable({ aiEnabled: true, authoringEnabled: false })).toBe(false);
    expect(isCohortAuthoringAvailable({ aiEnabled: true })).toBe(false);
    expect(isCohortAuthoringAvailable({ authoringEnabled: true })).toBe(false);
    expect(isCohortAuthoringAvailable({ aiEnabled: null, authoringEnabled: true })).toBe(false);
    expect(isCohortAuthoringAvailable({ aiEnabled: true, authoringEnabled: null })).toBe(false);
    expect(isCohortAuthoringAvailable({})).toBe(false);
    expect(isCohortAuthoringAvailable(null)).toBe(false);
    expect(isCohortAuthoringAvailable(undefined)).toBe(false);
  });
});
