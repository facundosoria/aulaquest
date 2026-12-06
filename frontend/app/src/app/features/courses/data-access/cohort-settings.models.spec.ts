import { CohortSettings, cohortDisplayName, readCohortSettings } from './cohort-settings.models';

const EMPTY_SETTINGS: CohortSettings = {
  classDays: [],
  displayName: '',
  description: '',
  shortDescription: '',
  longDescription: '',
  generalLinks: [],
  color: '',
  modality: '',
  startTime: '',
  endTime: '',
  classroom: '',
  enrollmentStartDate: '',
  enrollmentDeadline: '',
  maxStudents: null,
  tags: [],
  visibility: 'PRIVATE',
  invitationLinkTtlHours: null,
  registrationAlertDays: null,
  gitOrganization: '',
};

describe('cohort settings helpers', () => {
  it('reads the configurable values from the settings', () => {
    expect(
      readCohortSettings({
        displayName: 'Comisión 1',
        description: 'Martes',
        color: '#3A86FF',
        modality: 'HYBRID',
        startTime: '18:30',
        endTime: '22:30',
        classroom: 'Aula 304',
        enrollmentStartDate: '2026-03-01',
        enrollmentDeadline: '2026-03-15',
        maxStudents: 40,
        tags: ['utn', 'p4'],
        visibility: 'PUBLIC',
        invitationLinkTtlHours: 168,
        registrationAlertDays: 7,
        gitOrganization: 'utn-frc-piv-2026',
      }),
    ).toEqual({
      displayName: 'Comisión 1',
      description: 'Martes',
      shortDescription: 'Martes',
      longDescription: '',
      generalLinks: [],
      color: '#3A86FF',
      modality: 'HYBRID',
      classDays: [],
      startTime: '18:30',
      endTime: '22:30',
      classroom: 'Aula 304',
      enrollmentStartDate: '2026-03-01',
      enrollmentDeadline: '2026-03-15',
      maxStudents: 40,
      tags: ['utn', 'p4'],
      visibility: 'PUBLIC',
      invitationLinkTtlHours: 168,
      registrationAlertDays: 7,
      gitOrganization: 'utn-frc-piv-2026',
    });
  });

  it('never fills an empty long description with the short one', () => {
    const settings = readCohortSettings({ description: 'Corta', shortDescription: 'Corta' });

    expect(settings.shortDescription).toBe('Corta');
    expect(settings.longDescription).toBe('');
  });

  it('reads the legacy description as the short one only when no new key exists', () => {
    const settings = readCohortSettings({ description: 'Larga vieja', longDescription: 'Larga' });

    expect(settings.shortDescription).toBe('');
    expect(settings.longDescription).toBe('Larga');
  });

  it('reads the camelCase keys the case converter delivers and comma-separated tags', () => {
    expect(
      readCohortSettings({
        displayName: 'Comisión Noche',
        description: 'Cursada intensiva',
        color: '#FF5733',
        modality: 'VIRTUAL',
        startTime: '19:00',
        endTime: '23:00',
        classroom: 'Meet',
        enrollmentStartDate: '2026-03-01',
        enrollmentDeadline: '2026-03-20',
        maxStudents: 50,
        tags: 'utn, noche, virtual',
        visibility: 'PUBLIC',
        invitationLinkTtlHours: 72,
        registrationAlertDays: 3,
        gitOrganization: 'utn-noche',
      }),
    ).toEqual({
      displayName: 'Comisión Noche',
      description: 'Cursada intensiva',
      shortDescription: 'Cursada intensiva',
      longDescription: '',
      generalLinks: [],
      color: '#FF5733',
      modality: 'VIRTUAL',
      classDays: [],
      startTime: '19:00',
      endTime: '23:00',
      classroom: 'Meet',
      enrollmentStartDate: '2026-03-01',
      enrollmentDeadline: '2026-03-20',
      maxStudents: 50,
      tags: ['utn', 'noche', 'virtual'],
      visibility: 'PUBLIC',
      invitationLinkTtlHours: 72,
      registrationAlertDays: 3,
      gitOrganization: 'utn-noche',
    });
  });

  it('reads the class days in week order and ignores what is not a day of the week', () => {
    expect(
      readCohortSettings({ classDays: ['thursday', 'MONDAY', ' friday ', 'FUNDAY', 7] }).classDays,
    ).toEqual(['MONDAY', 'THURSDAY', 'FRIDAY']);
    expect(readCohortSettings({ classDays: 'MONDAY' }).classDays).toEqual([]);
    expect(readCohortSettings({}).classDays).toEqual([]);
  });

  it('ignores missing, unknown and malformed values', () => {
    expect(
      readCohortSettings({ displayName: 42, modality: 'ONLINE', maxStudents: '40', other: 1 }),
    ).toEqual(EMPTY_SETTINGS);
    expect(readCohortSettings({ maxStudents: 0 })).toEqual(EMPTY_SETTINGS);
    expect(readCohortSettings(null)).toEqual(EMPTY_SETTINGS);
    expect(readCohortSettings(undefined)).toEqual(EMPTY_SETTINGS);
  });

  it('ignores malformed invitation rules so the backend default applies', () => {
    expect(
      readCohortSettings({ invitationLinkTtlHours: '168', registrationAlertDays: 7.5 }),
    ).toEqual(EMPTY_SETTINGS);
  });

  it('keeps reading the legacy Git organization for the creation and cloning flows', () => {
    expect(readCohortSettings({ gitOrganization: 'utn-frc-piv' }).gitOrganization).toBe(
      'utn-frc-piv',
    );
    expect(readCohortSettings({ githubOrganization: 'utn-frc-piv' }).gitOrganization).toBe(
      'utn-frc-piv',
    );
  });

  it('ignores snake_case keys: the case converter already delivers the settings in camelCase', () => {
    expect(
      readCohortSettings({ display_name: 'Comisión', max_students: 40, git_organization: 'utn' }),
    ).toEqual(EMPTY_SETTINGS);
  });

  it('shows the display name when configured and the course base name otherwise', () => {
    expect(
      cohortDisplayName({
        courseBaseName: 'Programación IV',
        settings: { displayName: 'Comisión 1' },
      }),
    ).toBe('Comisión 1');
    expect(cohortDisplayName({ courseBaseName: 'Programación IV', settings: {} })).toBe(
      'Programación IV',
    );
    expect(cohortDisplayName({ courseBaseName: 'Programación IV' })).toBe('Programación IV');
  });
});
