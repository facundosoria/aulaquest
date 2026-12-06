import { canViewCohortDashboard } from './cohort-dashboard-access';
import { CohortMembershipResponse } from './cohort-detail.models';

const membership = (
  role: CohortMembershipResponse['role'],
  canWrite: boolean,
): CohortMembershipResponse => ({ courseCohortId: 'cohort-1', role, canRead: true, canWrite });

describe('canViewCohortDashboard', () => {
  it('canViewCohortDashboard_adminWithoutMembership_isTrue', () => {
    // GIVEN / WHEN / THEN
    expect(canViewCohortDashboard(null, 'ADMIN')).toBe(true);
  });

  it('canViewCohortDashboard_platformGestor_isTrue', () => {
    // GIVEN / WHEN / THEN
    expect(canViewCohortDashboard(undefined, 'GESTOR')).toBe(true);
  });

  it('canViewCohortDashboard_platformRoleInLowerCase_isTrue', () => {
    // GIVEN / WHEN / THEN
    expect(canViewCohortDashboard(null, 'admin')).toBe(true);
  });

  it('canViewCohortDashboard_cohortManagerWithWrite_isTrue', () => {
    // GIVEN / WHEN / THEN
    expect(canViewCohortDashboard(membership('GESTOR', true), 'PROFESSOR')).toBe(true);
  });

  it('canViewCohortDashboard_professorWithWrite_isTrue', () => {
    // GIVEN / WHEN / THEN
    expect(canViewCohortDashboard(membership('PROFESSOR', true), 'PROFESSOR')).toBe(true);
  });

  it('canViewCohortDashboard_professorWithoutWrite_isFalse', () => {
    // GIVEN: Courses refuses a summary to whoever cannot write in the cohort
    expect(canViewCohortDashboard(membership('PROFESSOR', false), 'PROFESSOR')).toBe(false);
  });

  it('canViewCohortDashboard_readOnlyProfessor_isFalse', () => {
    // GIVEN / WHEN / THEN
    expect(canViewCohortDashboard(membership('PROFESSOR_READ_ONLY', false), 'PROFESSOR')).toBe(
      false,
    );
  });

  it('canViewCohortDashboard_student_isFalse', () => {
    // GIVEN / WHEN / THEN
    expect(canViewCohortDashboard(membership('STUDENT', true), 'STUDENT')).toBe(false);
  });

  it('canViewCohortDashboard_noMembershipAndNoPlatformRole_isFalse', () => {
    // GIVEN / WHEN / THEN
    expect(canViewCohortDashboard(null, 'PROFESSOR')).toBe(false);
    expect(canViewCohortDashboard(null, null)).toBe(false);
  });
});
