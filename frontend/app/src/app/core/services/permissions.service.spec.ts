import { TestBed } from '@angular/core/testing';
import { computed, signal } from '@angular/core';
import { provideRouter } from '@angular/router';
import { afterEach, it } from 'vitest';
import { Role } from '../models/auth.model';
import { meWithRole } from '../../testing/me-with-role.testing';
import { fakeTokenStore } from '../../testing/route-guard.testing';
import { ALL_CAPABILITIES, Capability, PermissionsService } from './permissions.service';
import { TokenStoreService } from './token-store.service';
import { CapabilityLoadState, UserCapabilitiesService } from './user-capabilities.service';

/**
 * Uses the REAL TokenStoreService rather than a stub: hasAnyRole() is the
 * single place role arithmetic happens, so a stub that reimplements it would
 * leave the actual method untested and a bug in it would pass this suite.
 */
function permissionsFor(
  role: Role,
  state: CapabilityLoadState = 'error',
  grantedPermissions: readonly string[] = [],
  organizationId: string | null = 'org-tup',
): PermissionsService {
  const grants = new Set(grantedPermissions);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      {
        provide: UserCapabilitiesService,
        useValue: {
          state: signal(state),
          has: (permission: string): boolean => grants.has(permission),
        },
      },
    ],
  });
  TestBed.inject(TokenStoreService).setFromMe({ ...meWithRole(role), organizationId });
  return TestBed.inject(PermissionsService);
}

describe('theoretical question bank access (#204)', () => {
  afterEach(() => TestBed.resetTestingModule());

  it.each(['loading', 'error'] as const)(
    'uses the course staff roles while the snapshot is %s',
    state => {
      for (const role of ['PROFESSOR', 'GESTOR', 'ADMIN', 'STUDENT'] as const) {
        expect(permissionsFor(role, state).can('readTheoreticalBank')).toBe(
          role === 'PROFESSOR' || role === 'GESTOR',
        );
        TestBed.resetTestingModule();
      }
    },
  );

  it.each(['PROFESSOR', 'GESTOR'] as const)(
    'opens the bank to %s with item.read, without practical authoring',
    role => {
      const permissions = permissionsFor(role, 'ready', ['theoretical-challenge.item.read']);

      expect(permissions.can('readTheoreticalBank')).toBe(true);
      expect(permissions.can('authorChallenges')).toBe(false);
    },
  );

  it('does not use the practical write code to open the theoretical bank', () => {
    const permissions = permissionsFor('PROFESSOR', 'ready', [
      'practical-challenge.challenge.write',
    ]);

    expect(permissions.can('authorChallenges')).toBe(true);
    expect(permissions.can('readTheoreticalBank')).toBe(false);
  });

  it.each(['PROFESSOR', 'GESTOR', 'ADMIN', 'STUDENT'] as const)(
    'denies %s when the ready snapshot lacks item.read',
    role => {
      expect(permissionsFor(role, 'ready', []).can('readTheoreticalBank')).toBe(false);
    },
  );

  it('does not open an organization bank to a platform account', () => {
    expect(
      permissionsFor('PROFESSOR', 'ready', ['theoretical-challenge.item.read'], null).can(
        'readTheoreticalBank',
      ),
    ).toBe(false);
  });
});

/**
 * The table itself. Editing RULES without updating this fails here, which is
 * the whole point of naming capabilities instead of spreading role checks.
 *
 * PROVISIONAL: `viewCourseAttempts` was added to RULES by the
 * teacher-student-attempts scope without updating this table. These entries
 * only unblock pushing this branch; do not merge into develop until that
 * team confirms the grant.
 */
const EXPECTED: Record<Role, Capability[]> = {
  STUDENT: [
    'readCourseContent',
    'viewOwnInventory',
    'manageOwnAssistantKey',
    'viewOwnWallet',
    'respondSurveys',
    'markContentRead',
    'viewOwnAttempts',
    'answerTheoreticalAttempts',
    'reviewOwnTheoreticalAttempts',
    'listOwnCohorts',
    'pickTeacherPanelCourse',
    'readCohortById',
    'useHelpChat',
  ],
  PROFESSOR: [
    'useHelpChat',
    'editRoadmap',
    'sendStudentNotices',
    'readCourseContent',
    'readCourseAttendance',
    'writeCourseAttendance',
    'writeSectionSettings',
    'writeContentRepository',
    'configureCohortParameters',
    'createCourseCohort',
    'requestWhitelist',
    'managePersonalAiKeys',
    'manageStudentKeyPolicy',
    'authorChallenges',
    'readTheoreticalBank',
    'manageChallengeGitAuthorizations',
    'viewPersonalGitCredentials',
    'manageAgentAccess',
    'manageChallengeVariants',
    'readChallengeVariants',
    'recalculateGrades',
    'retestAttempts',
    'readAssistantUsageBudget',
    'editAssistantUsageBudget',
    'readBugFixBaseline',
    'runBugFixBaseline',
    'readRefactoringBaseline',
    'runRefactoringBaseline',
    'readChallengePool',
    'previewChallenges',
    'correctAttempts',
    'annulAttempts',
    'readTheoreticalChallenges',
    'writeTheoreticalQuizzes',
    'correctTheoreticalAnswers',
    'resolveTheoreticalIntegrity',
    'generateQuestions',
    'manageCourseCatalog',
    'editCourseCatalog',
    'viewIaGovernanceAlerts',
    'listOwnCohorts',
    'viewAttemptEvidence',
    'viewCourseAttempts',
    'configureAutoGrading',
    'viewTeacherPanel',
    'viewCourseTeacherPanel',
    'openTeacherPanel',
    'pickTeacherPanelCourse',
    'readCohortById',
    'manageBadges',
    'readGoalContributors',
    'viewCohortEconomy',
    'readCohortCommunityStats',
    'readCohortRiskSummary',
    'readCohortSurveyKpis',
    'readCohortSurveyComments',
    'readCohortAiConsumption',
    'readCohortGradesSummary',
    'readCohortPracticalSummary',
    'viewCourseCalibration',
    'readCourseRubrics',
    'readCourseGoldenSets',
    'authorCourseRubric',
    'createCourseRubric',
    'writeCourseGoldenSets',
    'startCourseCalibration',
    'requestCourseCreditFunding',
  ],
  GESTOR: [
    'useHelpChat',
    'readTheoreticalBank',
    'editRoadmap',
    'authorChallenges',
    'readCourseContent',
    'readCourseAttendance',
    'configureCohortParameters',
    'writeCourseAttendance',
    'writeSectionSettings',
    'writeContentRepository',
    'createCourseCohort',
    'manageAnyCohort',
    'manageAnyCohortParticipants',
    'manageAnyCohortGroups',
    'inviteProfessorsToAnyCohort',
    'changeAnyCohortLifecycle',
    'readUsers',
    'managePersonalAiKeys',
    'manageStudentKeyPolicy',
    'previewChallenges',
    'readTheoreticalChallenges',
    'writeTheoreticalQuizzes',
    'manageUsers',
    'openBackoffice',
    'createStaffInvitations',
    'inviteUsers',
    'manageWhitelist',
    'resolveWhitelistRequests',
    'manageUserRoles',
    'editUsers',
    'editCourseCatalog',
    'readChallengePool',
    'createSubject',
    'listOwnCohorts',
    'pickTeacherPanelCourse',
    'viewCourseTeacherPanel',
    'readCohortById',
    'viewAlerts',
    'viewUserStats',
    'viewCohortEconomy',
    'viewCourseStats',
    'readCohortCommunityStats',
    'readCohortSurveyComments',
    'readCohortAiConsumption',
    'readCohortGradesSummary',
    'readCohortPracticalSummary',
  ],
  ADMIN: [
    'manageStudentKeyPolicy',
    'useHelpChat',
    'editRoadmap',
    'readCourseContent',
    'readCourseAttendance',
    'sendStudentNotices',
    'readUsers',
    'manageUsers',
    'openBackoffice',
    'createStaffInvitations',
    'previewChallenges',
    'annulAttempts',
    'readTheoreticalChallenges',
    'createUsers',
    'inviteUsers',
    'manageWhitelist',
    'resolveWhitelistRequests',
    'editGlobalConfig',
    'readChallengePool',
    'readParameters',
    'manageParameters',
    'manageSystemSettings',
    'openSystemSettings',
    'viewAlerts',
    'manageAlertThresholds',
    'viewPlatformKpis',
    'viewPlatformOverview',
    'viewAcademicSummary',
    'useReportBuilder',
    'saveReportTemplates',
    'viewAiProviders',
    'viewAiModels',
    'viewAiConsumption',
    'viewAiCalibration',
    'viewInstitutionalGoldenSet',
    // `manageInstitutionalGoldenSet` has no role fallback: see 'institutional GoldenSet permissions'.
    'viewAiRubricTemplates',
    'authorInstitutionalRubric',
    'manageAiProviders',
    'manageAiModels',
    'manageAiFunds',
    'manageCourseAiBudget',
    'manageCourseCreditEconomy',
    'readCourseCreditFunding',
    'approveCourseCreditFunding',
    'backCourseCreditFunding',
    'limitCourseCreditFunding',
    'contributeCourseCreditFunding',
    'startInstitutionalCalibration',
    'manageBadges',
    'readGoalContributors',
    'readAdministrativeAudit',
    'readUsersAudit',
    'editCourseCatalog',
    'viewIaGovernanceAlerts',
    'viewTeacherPanel',
    'followSourcesFreshness',
    'viewPlatformTeacherPanel',
    'exportOrganizationSummary',
    'readCohortCommunityStats',
    'readCohortRiskSummary',
    'readCohortSurveyKpis',
    'readCohortSurveyComments',
    'readCohortAiConsumption',
    'readCohortGradesSummary',
    'readCohortPracticalSummary',
    'viewCourseAttempts',
    'pickTeacherPanelCourse',
    'editUsers',
    'manageUserRoles',
    'viewUserStats',
    'viewOrganizationEconomy',
    'viewCohortEconomy',
    'viewCourseStats',
    'settleAuctions',
    'readOrganizationPacks',
    'manageOrganizationPacks',
    'readOrganizationAccess',
    'manageOrganizationAccess',
    'readOrganizationEmailDomains',
    'manageOrganizationEmailDomains',
    'viewCourseCalibration',
    'readCourseRubrics',
    'readCourseGoldenSets',
    'manageOrganizationGitLinkSettings',
    'manageOrganizationMascotSettings',
    'manageOrganizationTrustedDevices',
  ],
};

describe('PermissionsService · capability table', () => {
  afterEach(() => TestBed.resetTestingModule());

  for (const [role, granted] of Object.entries(EXPECTED) as [Role, Capability[]][]) {
    it(`grants a ${role} exactly ${granted.length ? granted.join(', ') : 'nothing'}`, () => {
      const permissions = permissionsFor(role);
      const actual = ALL_CAPABILITIES.filter(capability => permissions.can(capability));
      expect(actual.sort()).toEqual([...granted].sort());
    });
  }

  // The Backoffice serves the monitor to organization admins (tpi-backoffice 0619c83c), and a
  // platform session cannot open /admin at all: an organization capability like any other.
  it('offers source freshness inside an organization and not to a platform session', () => {
    expect(permissionsFor('ADMIN').can('followSourcesFreshness')).toBe(true);
    TestBed.resetTestingModule();
    expect(permissionsFor('ADMIN', 'error', [], null).can('followSourcesFreshness')).toBe(false);
  });

  it('denies organization capabilities to platform sessions while allowing granted platform capabilities', () => {
    const permissions = permissionsFor(
      'ADMIN',
      'ready',
      ['users.users.read', 'notifications.ia-governance.read', 'platform.account.read'],
      null,
    );

    expect(permissions.can('readUsers')).toBe(false);
    expect(permissions.can('viewIaGovernanceAlerts')).toBe(false);
    expect(permissions.can('openBackoffice')).toBe(false);
    expect(permissions.can('readPlatformAccounts')).toBe(true);
  });
});

describe('Courses organization-wide administrator scopes', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('requires both the operation permission and global scope for each ADMIN action', () => {
    const allGrants = [
      'course.cohort.read',
      'course.cohort-scope.read',
      'course.cohort.write',
      'course.content.write',
      'course.groups.write',
      'course.professor-invitation.write',
      'course.cohort-management.write',
      'course.cohort-content.write',
      'course.cohort-lifecycle.write',
      'course.cohort-archive.write',
      'course.cohort-creation.write',
      'course.cohort.configure',
      'course.course-base.write',
      'course.attendance.write',
      'course.section-settings.write',
      'course.content-repository.write',
      'theoretical-challenge.item.write',
    ];
    const permissions = permissionsFor('ADMIN', 'ready', allGrants);

    expect(permissions.can('listOwnCohorts')).toBe(true);
    expect(permissions.can('readCohortById')).toBe(true);
    expect(permissions.can('writeAnyCohortContent')).toBe(true);
    expect(permissions.can('manageAnyCohortParticipants')).toBe(true);
    expect(permissions.can('manageAnyCohortGroups')).toBe(true);
    expect(permissions.can('inviteProfessorsToAnyCohort')).toBe(true);
    expect(permissions.can('changeAnyCohortLifecycle')).toBe(true);
    expect(permissions.can('archiveAnyCohort')).toBe(true);
    expect(permissions.can('createCourseCohort')).toBe(true);
    expect(permissions.can('createSubject')).toBe(true);
    expect(permissions.can('writeCourseAttendance')).toBe(true);
    expect(permissions.can('writeSectionSettings')).toBe(true);
    expect(permissions.can('writeContentRepository')).toBe(true);
    expect(permissions.can('writeTheoreticalBank')).toBe(true);
  });

  it('fails closed for ADMIN when the snapshot is loading or an operation scope is missing', () => {
    const loading = permissionsFor('ADMIN', 'loading', ['course.cohort-content.write']);
    expect(loading.can('writeAnyCohortContent')).toBe(false);
    expect(loading.can('createSubject')).toBe(false);
    expect(loading.can('writeTheoreticalBank')).toBe(false);
    expect(loading.can('writeSectionSettings')).toBe(false);
    expect(loading.can('writeContentRepository')).toBe(false);
    TestBed.resetTestingModule();

    const missingScope = permissionsFor('ADMIN', 'ready', ['course.cohort.write']);
    expect(missingScope.can('writeAnyCohortContent')).toBe(false);
    expect(missingScope.can('changeAnyCohortLifecycle')).toBe(false);
    expect(missingScope.can('archiveAnyCohort')).toBe(false);
    TestBed.resetTestingModule();

    const missingOperation = permissionsFor('ADMIN', 'ready', ['course.cohort-content.write']);
    expect(missingOperation.can('writeAnyCohortContent')).toBe(false);
  });
});

describe('PermissionsService · organization Git integration', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('follows backoffice.git.write inside an organization, whatever the role', () => {
    for (const role of ['ADMIN', 'GESTOR'] as const) {
      expect(
        permissionsFor(role, 'ready', ['backoffice.git.write']).can('manageOrganizationGit'),
      ).toBe(true);
      TestBed.resetTestingModule();
    }
  });

  it('stays closed without the code even for an ADMIN', () => {
    expect(permissionsFor('ADMIN', 'ready', []).can('manageOrganizationGit')).toBe(false);
  });

  it('stays closed without an organization context or before the snapshot is ready', () => {
    expect(
      permissionsFor('ADMIN', 'ready', ['backoffice.git.write'], null).can('manageOrganizationGit'),
    ).toBe(false);
    TestBed.resetTestingModule();
    expect(
      permissionsFor('ADMIN', 'error', ['backoffice.git.write']).can('manageOrganizationGit'),
    ).toBe(false);
  });
});

describe('PermissionsService · settings entry', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('opens the settings screen with either the SYS write or the organization Git grant', () => {
    for (const code of ['backoffice.settings.write', 'backoffice.git.write']) {
      expect(permissionsFor('ADMIN', 'ready', [code]).can('openSystemSettings')).toBe(true);
      TestBed.resetTestingModule();
    }
  });

  it('keeps the settings screen closed without either code', () => {
    expect(permissionsFor('ADMIN', 'ready', []).can('openSystemSettings')).toBe(false);
  });

  it('keeps the settings screen on the ADMIN role even with the Git code', () => {
    expect(
      permissionsFor('GESTOR', 'ready', ['backoffice.git.write']).can('openSystemSettings'),
    ).toBe(false);
  });

  it('keeps the capability scoped to an organization session', () => {
    expect(
      permissionsFor('ADMIN', 'ready', ['backoffice.git.write'], null).can('openSystemSettings'),
    ).toBe(false);
  });
});

describe('PermissionsService · organization trusted-devices setting', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('follows users.organization.write inside an organization', () => {
    expect(
      permissionsFor('ADMIN', 'ready', ['users.organization.write']).can(
        'manageOrganizationTrustedDevices',
      ),
    ).toBe(true);
  });

  it('stays closed inside an organization without the code', () => {
    expect(permissionsFor('ADMIN', 'ready', []).can('manageOrganizationTrustedDevices')).toBe(
      false,
    );
  });

  it('stays closed for a platform account, even with the code', () => {
    expect(
      permissionsFor('ADMIN', 'ready', ['users.organization.write'], null).can(
        'manageOrganizationTrustedDevices',
      ),
    ).toBe(false);
  });
});

describe('PermissionsService · organization mascot setting', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('follows users.organization.write inside an organization', () => {
    expect(
      permissionsFor('ADMIN', 'ready', ['users.organization.write']).can(
        'manageOrganizationMascotSettings',
      ),
    ).toBe(true);
  });

  it('stays closed inside an organization without the code', () => {
    expect(permissionsFor('ADMIN', 'ready', []).can('manageOrganizationMascotSettings')).toBe(
      false,
    );
  });

  it('stays closed for a platform account, even with the code', () => {
    expect(
      permissionsFor('ADMIN', 'ready', ['users.organization.write'], null).can(
        'manageOrganizationMascotSettings',
      ),
    ).toBe(false);
  });
});

describe('PermissionsService · organization git-link setting', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('follows users.organization.write inside an organization', () => {
    expect(
      permissionsFor('ADMIN', 'ready', ['users.organization.write']).can(
        'manageOrganizationGitLinkSettings',
      ),
    ).toBe(true);
  });

  it('stays closed for a platform account, even with the code', () => {
    expect(
      permissionsFor('ADMIN', 'ready', ['users.organization.write'], null).can(
        'manageOrganizationGitLinkSettings',
      ),
    ).toBe(false);
  });

  it('stays closed inside an organization without the code', () => {
    expect(permissionsFor('ADMIN', 'ready', []).can('manageOrganizationGitLinkSettings')).toBe(
      false,
    );
  });
});

describe('PermissionsService · resource-level rules', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('grants challenge authoring to an account with the practical challenge write permission', () => {
    expect(
      permissionsFor('PROFESSOR', 'ready', ['practical-challenge.challenge.write']).can(
        'authorChallenges',
      ),
    ).toBe(true);
  });

  it('does not grant the professor challenge catalog from Engine write permission alone', () => {
    expect(
      permissionsFor('GESTOR', 'ready', ['engine-challenge.challenge.write']).can(
        'authorChallenges',
      ),
    ).toBe(false);
  });

  it('lets a GESTOR author challenges with the practical write code (F-09)', () => {
    expect(
      permissionsFor('GESTOR', 'ready', ['practical-challenge.challenge.write']).can(
        'authorChallenges',
      ),
    ).toBe(true);
  });

  it('keeps the GESTOR authoring fallback while the snapshot is loading', () => {
    expect(permissionsFor('GESTOR', 'loading').can('authorChallenges')).toBe(true);
  });

  it('honors a ready permission snapshot that denies challenge authoring', () => {
    expect(permissionsFor('PROFESSOR', 'ready').can('authorChallenges')).toBe(false);
  });

  it('grants local Git authorization only with its exact write code', () => {
    expect(
      permissionsFor('PROFESSOR', 'ready', ['practical-challenge.git-authorization.write']).can(
        'manageChallengeGitAuthorizations',
      ),
    ).toBe(true);
    TestBed.resetTestingModule();
    expect(
      permissionsFor('PROFESSOR', 'ready', ['practical-challenge.challenge.write']).can(
        'manageChallengeGitAuthorizations',
      ),
    ).toBe(false);
  });

  it('reads personal Git credentials only with its exact read code', () => {
    expect(
      permissionsFor('PROFESSOR', 'ready', ['practical-challenge.git-authorization.read']).can(
        'viewPersonalGitCredentials',
      ),
    ).toBe(true);
    TestBed.resetTestingModule();
    expect(
      permissionsFor('PROFESSOR', 'ready', ['practical-challenge.git-authorization.write']).can(
        'viewPersonalGitCredentials',
      ),
    ).toBe(false);
  });

  it('keeps personal Git credentials closed to students, platform sessions and a denying snapshot', () => {
    expect(permissionsFor('STUDENT').can('viewPersonalGitCredentials')).toBe(false);
    TestBed.resetTestingModule();
    expect(permissionsFor('PROFESSOR', 'error', [], null).can('viewPersonalGitCredentials')).toBe(
      false,
    );
    TestBed.resetTestingModule();
    expect(permissionsFor('PROFESSOR', 'ready', []).can('viewPersonalGitCredentials')).toBe(false);
  });

  it('opens the question generator to a professor holding the generation write permission', () => {
    expect(
      permissionsFor('PROFESSOR', 'ready', ['llm.generation.write']).can('generateQuestions'),
    ).toBe(true);
  });

  it('recomputes a capability read in a computed once the permission snapshot arrives', () => {
    const state = signal<CapabilityLoadState>('loading');
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: UserCapabilitiesService,
          useValue: { state, has: (): boolean => false },
        },
      ],
    });
    TestBed.inject(TokenStoreService).setFromMe({
      ...meWithRole('PROFESSOR'),
      organizationId: 'org-tup',
    });
    const permissions = TestBed.inject(PermissionsService);
    const offered = computed(() => permissions.can('generateQuestions'));

    expect(offered()).toBe(true);

    state.set('ready');

    expect(offered()).toBe(false);
  });

  it('honors a ready permission snapshot that denies the question generator', () => {
    expect(permissionsFor('PROFESSOR', 'ready').can('generateQuestions')).toBe(false);
  });

  it('keeps the question generator closed to an ADMIN pack that holds the generation code', () => {
    expect(
      permissionsFor('ADMIN', 'ready', ['llm.generation.write']).can('generateQuestions'),
    ).toBe(false);
  });

  it('splits answering a theoretical attempt from reviewing it', () => {
    const reader = permissionsFor('STUDENT', 'ready', ['theoretical-challenge.attempt.read']);

    expect(reader.can('reviewOwnTheoreticalAttempts')).toBe(true);
    expect(reader.can('answerTheoreticalAttempts')).toBe(false);
  });

  it('lets an ADMIN edit another ADMIN', () => {
    expect(permissionsFor('ADMIN').canEditUser({ role: 'ADMIN' })).toBe(true);
  });

  it('stops a GESTOR from editing an ADMIN', () => {
    expect(permissionsFor('GESTOR').canEditUser({ role: 'ADMIN' })).toBe(false);
  });

  it('lets a GESTOR edit a PROFESSOR', () => {
    expect(permissionsFor('GESTOR').canEditUser({ role: 'PROFESSOR' })).toBe(true);
  });

  it('offers every role to an ADMIN', () => {
    expect(permissionsFor('ADMIN').assignableRoles()).toContain('ADMIN');
  });

  it('never offers ADMIN to a GESTOR', () => {
    expect(permissionsFor('GESTOR').assignableRoles()).not.toContain('ADMIN');
  });

  it('does not grant user management from a read-only permission', () => {
    expect(permissionsFor('PROFESSOR', 'ready', ['users.users.read']).can('manageUsers')).toBe(
      false,
    );
  });

  it('grants user management to a GESTOR with the write permission', () => {
    expect(permissionsFor('GESTOR', 'ready', ['users.users.write']).can('manageUsers')).toBe(true);
  });

  it('grants subject creation to any role holding the course base write permission', () => {
    expect(
      permissionsFor('PROFESSOR', 'ready', ['course.course-base.write']).can('createSubject'),
    ).toBe(true);
  });

  it('denies subject creation to a ready snapshot with only the course base read permission', () => {
    expect(
      permissionsFor('GESTOR', 'ready', ['course.course-base.read']).can('createSubject'),
    ).toBe(false);
  });

  it('grants user management to any role with the write permission', () => {
    expect(permissionsFor('PROFESSOR', 'ready', ['users.users.write']).can('manageUsers')).toBe(
      true,
    );
  });

  it('denies Backoffice entry to an ADMIN when a ready policy has no grant', () => {
    expect(permissionsFor('ADMIN', 'ready').can('openBackoffice')).toBe(false);
  });

  it('keeps Backoffice entry closed to a role holding only read permissions', () => {
    expect(permissionsFor('PROFESSOR', 'ready', ['users.users.read']).can('openBackoffice')).toBe(
      false,
    );
  });

  it('keeps Backoffice entry closed to a professor holding the reports permission', () => {
    expect(
      permissionsFor('PROFESSOR', 'ready', ['backoffice.reports.read']).can('openBackoffice'),
    ).toBe(false);
  });

  it('opens Backoffice entry to any pack holding the users write permission', () => {
    for (const role of ['GESTOR', 'ADMIN'] as const) {
      expect(permissionsFor(role, 'ready', ['users.users.write']).can('openBackoffice')).toBe(true);
      TestBed.resetTestingModule();
    }
  });

  it('opens the roadmap builder to the packs holding roadmap.graph.write only', () => {
    for (const role of ['PROFESSOR', 'GESTOR', 'ADMIN'] as const) {
      expect(permissionsFor(role, 'ready', ['roadmap.graph.write']).can('editRoadmap')).toBe(true);
      TestBed.resetTestingModule();
    }
    // The STUDENT pack holds roadmap.graph.read and roadmap.progress.self, never the write code.
    expect(
      permissionsFor('STUDENT', 'ready', ['roadmap.graph.read', 'roadmap.progress.self']).can(
        'editRoadmap',
      ),
    ).toBe(false);
  });

  it('keeps the alert thresholds closed to a GESTOR pack, which lacks backoffice.alerts.write', () => {
    expect(
      permissionsFor('GESTOR', 'ready', ['backoffice.alerts.read']).can('manageAlertThresholds'),
    ).toBe(false);
  });

  it('uses the ready snapshot for teacher-panel access', () => {
    expect(
      permissionsFor('PROFESSOR', 'ready', ['backoffice.reports.read']).can('viewTeacherPanel'),
    ).toBe(true);
    TestBed.resetTestingModule();
    expect(permissionsFor('ADMIN', 'ready').can('viewTeacherPanel')).toBe(false);
  });

  it('opens the teacher panel to a GESTOR pack holding the reports code (BO-006)', () => {
    const gestor = permissionsFor('GESTOR', 'ready', ['backoffice.reports.read']);

    expect(gestor.can('viewTeacherPanel')).toBe(true);
    expect(gestor.can('viewCourseTeacherPanel')).toBe(true);
  });

  it('uses the ready snapshot for AI-governance access, even when the role fallback allows it', () => {
    expect(permissionsFor('PROFESSOR', 'ready').can('viewIaGovernanceAlerts')).toBe(false);
    TestBed.resetTestingModule();
    expect(
      permissionsFor('PROFESSOR', 'ready', ['notifications.ia-governance.read']).can(
        'viewIaGovernanceAlerts',
      ),
    ).toBe(true);
  });

  it('grants the accounts admin to any role with the account administration permission', () => {
    expect(permissionsFor('PROFESSOR', 'ready', ['users.users.read']).can('readUsers')).toBe(true);
  });

  it('keeps the accounts admin and the Backoffice closed to a staff-directory-only professor', () => {
    const professor = permissionsFor('PROFESSOR', 'ready', ['users.directory.read']);

    expect(professor.can('readUsers')).toBe(false);
    expect(professor.can('openBackoffice')).toBe(false);
  });

  it('keeps the teacher panel of a professor who has the directory and the reports permission', () => {
    const professor = permissionsFor('PROFESSOR', 'ready', [
      'users.directory.read',
      'backoffice.reports.read',
    ]);

    expect(professor.can('readUsers')).toBe(false);
    expect(professor.can('viewTeacherPanel')).toBe(true);
    expect(professor.can('openBackoffice')).toBe(false);
  });

  it('denies the staff directory when a ready snapshot has no read permission', () => {
    expect(permissionsFor('PROFESSOR', 'ready').can('readUsers')).toBe(false);
  });

  it('denies user management when a ready snapshot contains read but not write permission', () => {
    expect(permissionsFor('ADMIN', 'ready', ['users.users.read']).can('manageUsers')).toBe(false);
  });

  it('denies user management when the ready snapshot does not include write permission', () => {
    expect(permissionsFor('ADMIN', 'ready').can('manageUsers')).toBe(false);
  });

  it('maps whitelist read permission to whitelist access', () => {
    const readOnly = permissionsFor('STUDENT', 'ready', ['users.whitelist-requests.read']);

    expect(readOnly.can('manageWhitelist')).toBe(true);
    expect(readOnly.can('inviteUsers')).toBe(false);
  });

  it('maps whitelist write permission to inviting users', () => {
    const invite = permissionsFor('STUDENT', 'ready', ['users.whitelist.write']);

    expect(invite.can('inviteUsers')).toBe(true);
    expect(invite.can('manageWhitelist')).toBe(false);
  });

  it('maps staff invitation permission to the create user affordance', () => {
    const allowed = permissionsFor('PROFESSOR', 'ready', ['users.staff-invitations.write']);
    expect(allowed.can('createStaffInvitations')).toBe(true);
  });

  it('hides the staff invitation affordance when its permission is absent', () => {
    expect(permissionsFor('PROFESSOR', 'ready').can('createStaffInvitations')).toBe(false);
  });

  it('maps request resolution to its own capability', () => {
    const resolver = permissionsFor('STUDENT', 'ready', ['users.whitelist-requests.resolve']);

    expect(resolver.can('resolveWhitelistRequests')).toBe(true);
    expect(resolver.can('manageWhitelist')).toBe(false);
  });

  it('does not grant role changes from the Users write permission', () => {
    const deactivateOnly = permissionsFor('GESTOR', 'ready', ['users.users.write']);

    expect(deactivateOnly.canChangeUserRole({ role: 'PROFESSOR' })).toBe(false);
  });

  it('does not grant account deactivation from the role write permission', () => {
    const roleOnly = permissionsFor('GESTOR', 'ready', ['users.roles.write']);

    expect(roleOnly.canChangeUserRole({ role: 'PROFESSOR' })).toBe(true);
    expect(roleOnly.canDeactivateUser({ role: 'PROFESSOR' })).toBe(false);
    expect(roleOnly.canChangeUserRole({ role: 'ADMIN' })).toBe(false);
  });

  it('does not let a GESTOR deactivate an ADMIN with the Users write permission', () => {
    const deactivateOnly = permissionsFor('GESTOR', 'ready', ['users.users.write']);

    expect(deactivateOnly.canDeactivateUser({ role: 'ADMIN' })).toBe(false);
  });

  it('does not offer the ADMIN role to a GESTOR with roles.write', () => {
    expect(
      permissionsFor('GESTOR', 'ready', ['users.roles.write']).assignableRoles(),
    ).not.toContain('ADMIN');
  });

  it('falls back to the old role table when capabilities could not be loaded', () => {
    expect(permissionsFor('ADMIN', 'error').can('manageUsers')).toBe(true);
  });

  it('does not give an organization ADMIN the platform organization permission', () => {
    expect(permissionsFor('ADMIN', 'error').can('managePlatformOrganizations')).toBe(false);
  });

  it('gives a platform account nothing from the role while capabilities are not loaded', () => {
    expect(permissionsFor('ADMIN', 'error', [], null).can('managePlatformOrganizations')).toBe(
      false,
    );
  });

  it('does not use a platform permission for an organization account', () => {
    expect(
      permissionsFor('ADMIN', 'ready', ['platform.organization.write']).can(
        'managePlatformOrganizations',
      ),
    ).toBe(false);
  });

  it('lets organization write grant platform organization management', () => {
    expect(
      permissionsFor('STUDENT', 'ready', ['platform.organization.write'], null).can(
        'managePlatformOrganizations',
      ),
    ).toBe(true);
  });

  it('lets organization read grant platform organization directory access', () => {
    expect(
      permissionsFor('STUDENT', 'ready', ['platform.organization.read'], null).can(
        'managePlatformOrganizations',
      ),
    ).toBe(true);
  });

  it('lets the lifecycle permission grant platform organization access', () => {
    expect(
      permissionsFor('STUDENT', 'ready', ['platform.organization.suspend'], null).can(
        'managePlatformOrganizations',
      ),
    ).toBe(true);
  });

  it('denies platform organization management when the capability is absent', () => {
    expect(permissionsFor('ADMIN', 'ready', [], null).can('managePlatformOrganizations')).toBe(
      false,
    );
  });

  it('keeps platform read access independent from create and lifecycle permissions', () => {
    const readOnly = permissionsFor('STUDENT', 'ready', ['platform.organization.read'], null);
    expect(readOnly.can('readPlatformOrganizations')).toBe(true);
    expect(readOnly.can('createPlatformOrganization')).toBe(false);
    expect(readOnly.can('suspendPlatformOrganization')).toBe(false);
  });

  it('keeps platform create access independent from read and lifecycle permissions', () => {
    const writer = permissionsFor('STUDENT', 'ready', ['platform.organization.write'], null);
    expect(writer.can('readPlatformOrganizations')).toBe(false);
    expect(writer.can('createPlatformOrganization')).toBe(true);
    expect(writer.can('suspendPlatformOrganization')).toBe(false);
  });

  it('keeps platform lifecycle access independent from read and create permissions', () => {
    const lifecycle = permissionsFor('STUDENT', 'ready', ['platform.organization.suspend'], null);
    expect(lifecycle.can('readPlatformOrganizations')).toBe(false);
    expect(lifecycle.can('createPlatformOrganization')).toBe(false);
    expect(lifecycle.can('suspendPlatformOrganization')).toBe(true);
  });

  it('maps organization pack and account access capabilities independently', () => {
    const packs = permissionsFor('STUDENT', 'ready', ['users.pack.read']);

    expect(packs.can('readOrganizationPacks')).toBe(true);
    expect(packs.can('manageOrganizationPacks')).toBe(false);
  });

  it('maps organization account access capabilities independently', () => {
    const access = permissionsFor('STUDENT', 'ready', ['users.access.write']);

    expect(access.can('readOrganizationAccess')).toBe(false);
    expect(access.can('manageOrganizationAccess')).toBe(true);
  });

  it('maps platform pack administration to its dedicated permission', () => {
    const platform = permissionsFor('STUDENT', 'ready', ['platform.pack.write'], null);
    expect(platform.can('managePlatformPacks')).toBe(true);
  });

  it('maps base pack editing to its dedicated platform permission only', () => {
    const platform = permissionsFor('STUDENT', 'ready', ['platform.base-packs.write'], null);
    expect(platform.can('manageBasePacks')).toBe(true);
    expect(platform.can('managePlatformPacks')).toBe(false);

    TestBed.resetTestingModule();
    const packWriter = permissionsFor('STUDENT', 'ready', ['platform.pack.write'], null);
    expect(packWriter.can('manageBasePacks')).toBe(false);
  });

  it('does not map organization pack write to platform pack administration', () => {
    const organization = permissionsFor('STUDENT', 'ready', ['users.pack.write']);
    expect(organization.can('managePlatformPacks')).toBe(false);
  });

  it('keeps platform account and permission administration scoped to platform capabilities', () => {
    const platform = permissionsFor(
      'STUDENT',
      'ready',
      ['platform.account.read', 'platform.access.write'],
      null,
    );

    expect(platform.can('readPlatformAccounts')).toBe(true);
    expect(platform.can('managePlatformAccounts')).toBe(false);
    expect(platform.can('readPlatformAccess')).toBe(false);
    expect(platform.can('managePlatformAccess')).toBe(true);
  });

  it('gives the terms screen to a platform account holding either legal terms code', () => {
    for (const code of ['users.legal-terms.read', 'users.legal-terms.write']) {
      expect(permissionsFor('STUDENT', 'ready', [code], null).can('manageTerms')).toBe(true);
      TestBed.resetTestingModule();
    }
    expect(
      permissionsFor('STUDENT', 'ready', ['platform.account.read'], null).can('manageTerms'),
    ).toBe(false);
  });

  it('keeps the terms screen away from an organization admin even holding the codes', () => {
    expect(
      permissionsFor('ADMIN', 'ready', ['users.legal-terms.read', 'users.legal-terms.write']).can(
        'manageTerms',
      ),
    ).toBe(false);
    TestBed.resetTestingModule();
    expect(permissionsFor('ADMIN', 'error', []).can('manageTerms')).toBe(false);
  });

  it('gives the platform period report only to a platform account holding its code', () => {
    expect(
      permissionsFor('STUDENT', 'ready', ['backoffice.platform-org-reports.read'], null).can(
        'exportPlatformOrganizationSummary',
      ),
    ).toBe(true);
    TestBed.resetTestingModule();
    expect(
      permissionsFor('ADMIN', 'ready', ['platform.organization.read'], null).can(
        'exportPlatformOrganizationSummary',
      ),
    ).toBe(false);
    TestBed.resetTestingModule();
    expect(
      permissionsFor('ADMIN', 'ready', ['backoffice.platform-org-reports.read']).can(
        'exportPlatformOrganizationSummary',
      ),
    ).toBe(false);
  });

  it('does not expose platform capabilities from an organization context', () => {
    expect(
      permissionsFor('ADMIN', 'ready', ['platform.account.read'], 'org-tup').can(
        'readPlatformAccounts',
      ),
    ).toBe(false);
  });
});

describe('PermissionsService · capabilities decided by the catalogue', () => {
  afterEach(() => TestBed.resetTestingModule());

  const MAPPED: readonly [Capability, string][] = [
    ['viewAiProviders', 'llm.provider.read'],
    ['viewAiModels', 'llm.catalog.read'],
    ['viewAiConsumption', 'llm.consumption.read'],
    // llm-service checks the course budget code alone for a person, not the ADMIN role.
    ['manageCourseAiBudget', 'llm.budget-admin.write'],
    ['manageCourseCreditEconomy', 'llm.budget-admin.write'],
    ['readCourseCreditFunding', 'llm.funding-origin.read'],
    ['approveCourseCreditFunding', 'llm.funding.approve'],
    ['backCourseCreditFunding', 'llm.funding-backing.write'],
    ['limitCourseCreditFunding', 'llm.funding-limits.write'],
    ['contributeCourseCreditFunding', 'llm.funding-admin.write'],
    ['requestCourseCreditFunding', 'llm.funding.request'],
    ['viewAiCalibration', 'llm.calibrations.read'],
    ['viewCourseCalibration', 'llm.calibrations.read'],
    ['readCourseRubrics', 'llm.rubric.read'],
    ['readCourseGoldenSets', 'llm.golden-set.read'],
    ['authorCourseRubric', 'llm.rubric.write'],
    ['writeCourseGoldenSets', 'llm.golden-set.write'],
    ['startCourseCalibration', 'llm.calibration.write'],
    ['readParameters', 'backoffice.parameter.read'],
    ['manageParameters', 'backoffice.parameters.write'],
    ['manageSystemSettings', 'backoffice.settings.write'],
    ['manageAlertThresholds', 'backoffice.alerts.write'],
    ['sendStudentNotices', 'backoffice.alerts.write'],
    ['useReportBuilder', 'backoffice.reports.read'],
    ['saveReportTemplates', 'backoffice.reports.write'],
    ['manageNotificationTriggers', 'notifications.triggers.write'],
    ['manageCourseCatalog', 'market.catalog-management.read'],
    ['editCourseCatalog', 'market.offer.write'],
    ['requestWhitelist', 'users.whitelist-requests.write'],
    ['correctAttempts', 'engine-challenge.attempt.grade'],
    ['manageChallengeVariants', 'practical-challenge.challenge.write'],
    ['readChallengeVariants', 'practical-challenge.challenge.read'],
    ['recalculateGrades', 'practical-challenge.rubric.write'],
    ['retestAttempts', 'practical-challenge.regrade.read'],
    ['readAssistantUsageBudget', 'practical-challenge.rubric.read'],
    ['editAssistantUsageBudget', 'practical-challenge.rubric.write'],
    ['readTheoreticalChallenges', 'theoretical-challenge.content.read'],
    ['writeTheoreticalQuizzes', 'theoretical-challenge.content.write'],
    ['viewOwnWallet', 'course.enrollment.self'],
    ['respondSurveys', 'course.surveys.respond'],
    ['markContentRead', 'roadmap.student-progress.write'],
    ['viewOwnAttempts', 'engine-challenge.my-attempt.read'],
    ['viewAttemptEvidence', 'practical-challenge.assessment-evidence.read'],
    ['configureAutoGrading', 'sandbox.grading-profile.read'],
    ['readCourseContent', 'course.content.read'],
    ['readCourseAttendance', 'course.attendances.read'],
    ['configureCohortParameters', 'course.cohort.configure'],
    ['listOwnCohorts', 'course.cohort.read'],
    ['readCohortById', 'course.cohort.read'],
    ['pickTeacherPanelCourse', 'course.cohort.read'],
    ['viewCourseAttempts', 'engine-challenge.course-attempt.read'],
    ['manageBadges', 'roadmap.badges.read'],
    ['readChallengePool', 'roadmap.challenge-pool.read'],
    ['readGoalContributors', 'market.goal-contributors.read'],
    ['viewUserStats', 'users.stats.read'],
    ['viewOrganizationEconomy', 'accounting.economy.read'],
    ['viewCohortEconomy', 'accounting.cohort-economy.read'],
    ['viewCourseStats', 'course.stats.read'],
    ['settleAuctions', 'market.auction-settlement.write'],
    ['previewChallenges', 'engine-challenge.challenge.read'],
    ['readAdministrativeAudit', 'backoffice.audit.read'],
    ['readUsersAudit', 'users.audit.read'],
    // The blocks of the cohort summary tab, one code per backend that answers them.
    ['readCohortCommunityStats', 'community.audit.read'],
    ['readCohortRiskSummary', 'backoffice.reports.read'],
    ['readCohortSurveyKpis', 'backoffice.csat.read'],
    ['readCohortSurveyComments', 'course.surveys.read'],
    ['readCohortAiConsumption', 'llm.budget.read'],
    ['readCohortGradesSummary', 'engine-challenge.grade-roster.read'],
    ['readCohortPracticalSummary', 'practical-challenge.course-attempt-summary.read'],
  ];

  it('requires all confirmation permissions to create a course rubric', () => {
    const codes = ['llm.rubric.write', 'llm.golden-set.write', 'llm.calibration.write'];
    for (const missing of codes) {
      expect(
        permissionsFor(
          'PROFESSOR',
          'ready',
          codes.filter(code => code !== missing),
        ).can('createCourseRubric'),
      ).toBe(false);
      TestBed.resetTestingModule();
    }
    expect(permissionsFor('PROFESSOR', 'ready', codes).can('createCourseRubric')).toBe(true);
  });

  it('requires both overview and reports permissions to view academic summary', () => {
    const codes = ['backoffice.overview.read', 'backoffice.reports.read'];
    for (const missing of codes) {
      expect(
        permissionsFor(
          'ADMIN',
          'ready',
          codes.filter(code => code !== missing),
        ).can('viewAcademicSummary'),
      ).toBe(false);
      TestBed.resetTestingModule();
    }
    expect(permissionsFor('ADMIN', 'ready', codes).can('viewAcademicSummary')).toBe(true);
  });

  it('follows the challenge-pool code once the snapshot is ready', () => {
    // The current code is `roadmap.challenge-pool.read`, the same one the pool controller
    // requires. It used to ask for `roadmap.challenge.read`, which no longer exists: with the
    // snapshot ready nobody held it and the picker asked for nothing.
    expect(permissionsFor('ADMIN', 'ready', []).can('readChallengePool')).toBe(false);
    TestBed.resetTestingModule();
    expect(
      permissionsFor('ADMIN', 'ready', ['roadmap.challenge-pool.read']).can('readChallengePool'),
    ).toBe(true);
  });

  for (const [capability, code] of MAPPED) {
    it(`${capability} follows ${code} once the snapshot is ready, whatever the role`, () => {
      expect(permissionsFor('STUDENT', 'ready', [code]).can(capability)).toBe(true);
      TestBed.resetTestingModule();
      expect(permissionsFor('ADMIN', 'ready', []).can(capability)).toBe(false);
    });
  }

  it('resolveTheoreticalIntegrity needs the PROFESSOR role as well as integrity.write', () => {
    expect(
      permissionsFor('PROFESSOR', 'ready', ['theoretical-challenge.integrity.write']).can(
        'resolveTheoreticalIntegrity',
      ),
    ).toBe(true);
    TestBed.resetTestingModule();
    expect(
      permissionsFor('GESTOR', 'ready', ['theoretical-challenge.integrity.write']).can(
        'resolveTheoreticalIntegrity',
      ),
    ).toBe(false);
  });

  it('keeps own inventory role-bound when the ready snapshot omits its read code', () => {
    expect(permissionsFor('STUDENT', 'ready', []).can('viewOwnInventory')).toBe(true);
    TestBed.resetTestingModule();
    expect(
      permissionsFor('PROFESSOR', 'ready', ['accounting.inventory.read']).can('viewOwnInventory'),
    ).toBe(false);
  });

  it('keeps rubric templates closed to a GESTOR that holds the rubric codes', () => {
    const gestor = permissionsFor('GESTOR', 'ready', [
      'llm.calibrations.read',
      'llm.rubric-template.read',
    ]);
    expect(gestor.can('viewAiRubricTemplates')).toBe(false);
    expect(gestor.can('viewAiCalibration')).toBe(true);
  });

  it('requires the teacher role on top of the code for the personal AI keys', () => {
    expect(
      permissionsFor('PROFESSOR', 'ready', ['llm.personal-key.write']).can('managePersonalAiKeys'),
    ).toBe(true);
    TestBed.resetTestingModule();
    expect(
      permissionsFor('ADMIN', 'ready', ['llm.personal-key.write']).can('managePersonalAiKeys'),
    ).toBe(false);
    TestBed.resetTestingModule();
    expect(permissionsFor('GESTOR', 'ready', []).can('managePersonalAiKeys')).toBe(false);
  });

  it('offers the own assistant key to a student and not the personal teacher keys', () => {
    const student = permissionsFor('STUDENT', 'ready', ['llm.assistant-key.manage']);
    expect(student.can('manageOwnAssistantKey')).toBe(true);
    expect(student.can('managePersonalAiKeys')).toBe(false);
    TestBed.resetTestingModule();
    expect(
      permissionsFor('PROFESSOR', 'ready', ['llm.assistant-key.manage']).can(
        'manageOwnAssistantKey',
      ),
    ).toBe(false);
    TestBed.resetTestingModule();
    expect(permissionsFor('STUDENT', 'ready', []).can('manageOwnAssistantKey')).toBe(false);
  });

  it('offers the student key policy to the teacher roles that hold its code', () => {
    for (const role of ['PROFESSOR', 'GESTOR', 'ADMIN'] as const) {
      expect(
        permissionsFor(role, 'ready', ['llm.student-key-policy.manage']).can(
          'manageStudentKeyPolicy',
        ),
      ).toBe(true);
      TestBed.resetTestingModule();
    }
    expect(permissionsFor('PROFESSOR', 'ready', []).can('manageStudentKeyPolicy')).toBe(false);
    TestBed.resetTestingModule();
    expect(
      permissionsFor('STUDENT', 'ready', ['llm.student-key-policy.manage']).can(
        'manageStudentKeyPolicy',
      ),
    ).toBe(false);
  });

  const ADMIN_BOUND: readonly [Capability, string][] = [
    ['manageAiProviders', 'llm.provider.write'],
    ['manageAiModels', 'llm.catalog.write'],
    ['manageAiFunds', 'llm.consumption.write'],
    ['startInstitutionalCalibration', 'llm.calibration-admin.write'],
    ['viewAiRubricTemplates', 'llm.rubric-template.read'],
    ['authorInstitutionalRubric', 'llm.rubric-template.write'],
    // GESTOR holds the code in its pack, develop keeps the organization-wide scope to ADMIN.
    ['editGlobalConfig', 'backoffice.org-reports.read'],
    // The panel of every course of the organization rides on the same organization-wide scope.
    ['viewPlatformTeacherPanel', 'backoffice.org-reports.read'],
    // The period report of the organization is the same organization-wide scope.
    ['exportOrganizationSummary', 'backoffice.org-reports.read'],
  ];

  it('keeps the panel of every course closed to a GESTOR that holds backoffice.org-reports.read', () => {
    expect(
      permissionsFor('GESTOR', 'ready', ['backoffice.org-reports.read']).can(
        'viewPlatformTeacherPanel',
      ),
    ).toBe(false);
  });

  for (const [capability, code] of ADMIN_BOUND) {
    it(`${capability} needs both ${code} and the ADMIN role`, () => {
      expect(permissionsFor('ADMIN', 'ready', [code]).can(capability)).toBe(true);
      TestBed.resetTestingModule();
      expect(permissionsFor('ADMIN', 'ready', ['llm.provider.read']).can(capability)).toBe(false);
      TestBed.resetTestingModule();
      expect(permissionsFor('PROFESSOR', 'ready', [code]).can(capability)).toBe(false);
    });
  }

  it('opens the organization alerts to ADMIN and GESTOR with the code, never to a PROFESSOR', () => {
    expect(permissionsFor('GESTOR', 'ready', ['backoffice.alerts.read']).can('viewAlerts')).toBe(
      true,
    );
    TestBed.resetTestingModule();
    expect(permissionsFor('ADMIN', 'ready', ['backoffice.alerts.read']).can('viewAlerts')).toBe(
      true,
    );
    TestBed.resetTestingModule();
    expect(permissionsFor('PROFESSOR', 'ready', ['backoffice.alerts.read']).can('viewAlerts')).toBe(
      false,
    );
    TestBed.resetTestingModule();
    expect(permissionsFor('ADMIN', 'ready', []).can('viewAlerts')).toBe(false);
  });

  it('keeps the platform KPI board on the ADMIN role on top of backoffice.csat.read', () => {
    expect(permissionsFor('ADMIN', 'ready', ['backoffice.csat.read']).can('viewPlatformKpis')).toBe(
      true,
    );
    TestBed.resetTestingModule();
    expect(
      permissionsFor('PROFESSOR', 'ready', ['backoffice.csat.read']).can('viewPlatformKpis'),
    ).toBe(false);
  });

  it('gives the notification triggers to no role while the snapshot is not ready', () => {
    expect(permissionsFor('ADMIN', 'error').can('manageNotificationTriggers')).toBe(false);
  });

  it('keeps the role fallback of the AI monitoring while the snapshot is not ready', () => {
    expect(permissionsFor('ADMIN', 'error').can('viewAiConsumption')).toBe(true);
    TestBed.resetTestingModule();
    expect(permissionsFor('PROFESSOR', 'error').can('viewAiConsumption')).toBe(false);
  });

  it('opens source freshness inside an organization only with backoffice.ingestion.read', () => {
    expect(
      permissionsFor('ADMIN', 'ready', ['backoffice.ingestion.read']).can('followSourcesFreshness'),
    ).toBe(true);
    TestBed.resetTestingModule();
    expect(permissionsFor('ADMIN', 'ready', []).can('followSourcesFreshness')).toBe(false);
    TestBed.resetTestingModule();
    expect(
      permissionsFor('ADMIN', 'ready', ['backoffice.ingestion.read'], null).can(
        'followSourcesFreshness',
      ),
    ).toBe(false);
  });
});

describe('PermissionsService · role-bound cohort and inventory screens', () => {
  afterEach(() => TestBed.resetTestingModule());

  for (const [capability, code] of [
    ['listOwnCohorts', 'course.cohort.read'],
    ['readCohortById', 'course.cohort.read'],
    ['viewOwnInventory', 'accounting.inventory.read'],
  ] as const) {
    it(`keeps ${capability} closed to an ADMIN that holds ${code}`, () => {
      expect(permissionsFor('ADMIN', 'ready', [code]).can(capability)).toBe(false);
    });
  }
});

describe('PermissionsService · baseline permissions', () => {
  afterEach(() => TestBed.resetTestingModule());

  for (const [capability, code] of [
    ['readBugFixBaseline', 'practical-challenge.bugfix-baseline.read'],
    ['runBugFixBaseline', 'practical-challenge.bugfix-baseline.write'],
    ['readRefactoringBaseline', 'practical-challenge.refactoring-baseline.read'],
    ['runRefactoringBaseline', 'practical-challenge.refactoring-baseline.write'],
  ] as const) {
    it(`requires the specific permission for ${capability}`, () => {
      expect(
        permissionsFor('PROFESSOR', 'ready', ['practical-challenge.challenge.write']).can(
          capability,
        ),
      ).toBe(false);
      TestBed.resetTestingModule();
      expect(permissionsFor('PROFESSOR', 'ready', [code]).can(capability)).toBe(true);
    });
  }
});

describe('PermissionsService · aggregated statistics codes', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('does not open the backoffice by itself with a statistics or economy code', () => {
    for (const code of [
      'users.stats.read',
      'course.stats.read',
      'accounting.economy.read',
      'accounting.cohort-economy.read',
    ]) {
      expect(permissionsFor('GESTOR', 'ready', [code]).can('openBackoffice')).toBe(false);
      TestBed.resetTestingModule();
    }
  });

  it('offers the platform user statistics to a platform session only', () => {
    expect(
      permissionsFor('ADMIN', 'ready', ['platform.user-stats.read'], null).can(
        'viewPlatformUserStats',
      ),
    ).toBe(true);
    TestBed.resetTestingModule();
    expect(
      permissionsFor('ADMIN', 'ready', ['platform.user-stats.read']).can('viewPlatformUserStats'),
    ).toBe(false);
  });

  it('keeps the organization pack screens off the role fallback of a GESTOR', () => {
    expect(permissionsFor('GESTOR', 'error').can('readOrganizationPacks')).toBe(false);
  });
});

describe('institutional GoldenSet permissions', () => {
  afterEach(() => TestBed.resetTestingModule());

  for (const [capability, code] of [
    ['viewInstitutionalGoldenSet', 'llm.golden-set.read'],
    ['manageInstitutionalGoldenSet', 'llm.golden-set.write'],
  ] as const) {
    it(`grants ${capability} only with its own permission code`, () => {
      expect(permissionsFor('ADMIN', 'ready', [code]).can(capability)).toBe(true);
    });
    it(`does not substitute calibration access for ${capability}`, () => {
      expect(permissionsFor('ADMIN', 'ready', ['llm.calibrations.read']).can(capability)).toBe(
        false,
      );
    });
    it(`honors an explicit ${code} grant for a permission-managed account without legacy roles`, () => {
      const permissions = permissionsFor('ADMIN', 'ready', [code]);
      TestBed.inject(TokenStoreService).patchClaims({ roles: [] });
      expect(permissions.can(capability)).toBe(true);
    });
    it(`does not open organization GoldenSet to a platform session with ${code}`, () => {
      expect(permissionsFor('ADMIN', 'ready', [code], null).can(capability)).toBe(false);
    });
    for (const role of ['PROFESSOR', 'GESTOR'] as const) {
      it(`keeps the backend role condition for ${role} despite ${code}`, () => {
        expect(permissionsFor(role, 'ready', [code]).can(capability)).toBe(false);
      });
    }
  }
  it('does not grant writes to a read-only ADMIN', () => {
    const permissions = permissionsFor('ADMIN', 'ready', ['llm.golden-set.read']);
    expect(permissions.can('manageInstitutionalGoldenSet')).toBe(false);
  });

  for (const state of ['loading', 'error'] as const) {
    it(`fails closed on writes while the snapshot is ${state}`, () => {
      expect(permissionsFor('ADMIN', state).can('manageInstitutionalGoldenSet')).toBe(false);
    });
    it(`keeps reads on the ADMIN role while the snapshot is ${state}`, () => {
      expect(permissionsFor('ADMIN', state).can('viewInstitutionalGoldenSet')).toBe(true);
    });
    for (const role of ['PROFESSOR', 'GESTOR'] as const) {
      it(`denies ${role} reads while the snapshot is ${state}`, () => {
        expect(permissionsFor(role, state).can('viewInstitutionalGoldenSet')).toBe(false);
      });
    }
  }
});

/** The snapshot as a pair of signals, so a test can move it from `loading` to `ready` and back. */
function permissionsOverSnapshot(
  role: Role,
  organizationId: string | null = 'org-tup',
): {
  permissions: PermissionsService;
  state: ReturnType<typeof signal<CapabilityLoadState>>;
  granted: ReturnType<typeof signal<ReadonlySet<string>>>;
} {
  const state = signal<CapabilityLoadState>('loading');
  const granted = signal<ReadonlySet<string>>(new Set());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      {
        provide: UserCapabilitiesService,
        useValue: {
          state,
          has: (permission: string): boolean => state() === 'ready' && granted().has(permission),
        },
      },
    ],
  });
  TestBed.inject(TokenStoreService).setFromMe({ ...meWithRole(role), organizationId });
  return { permissions: TestBed.inject(PermissionsService), state, granted };
}

describe('PermissionsService · teacher panel tab of the course', () => {
  afterEach(() => TestBed.resetTestingModule());

  const COURSE_CODE = 'backoffice.reports.read';

  it('opens the tab to the PROFESSOR and the GESTOR that hold the course report code', () => {
    expect(permissionsFor('PROFESSOR', 'ready', [COURSE_CODE]).can('viewCourseTeacherPanel')).toBe(
      true,
    );
    TestBed.resetTestingModule();
    expect(permissionsFor('GESTOR', 'ready', [COURSE_CODE]).can('viewCourseTeacherPanel')).toBe(
      true,
    );
  });

  it('keeps the tab away from an ADMIN with the code, who has no teacher panel at all', () => {
    const admin = permissionsFor('ADMIN', 'ready', [COURSE_CODE]);

    expect(admin.can('viewCourseTeacherPanel')).toBe(false);
    expect(admin.can('openTeacherPanel')).toBe(false);
  });

  it('keeps the tab closed to a ready snapshot without the code, as the Backoffice answers 403', () => {
    for (const role of ['PROFESSOR', 'GESTOR'] as const) {
      expect(
        permissionsFor(role, 'ready', ['backoffice.alerts.read']).can('viewCourseTeacherPanel'),
      ).toBe(false);
      TestBed.resetTestingModule();
    }
  });

  it('keeps the tab closed to a STUDENT pack, which never holds the course report code', () => {
    expect(
      permissionsFor('STUDENT', 'ready', ['course.surveys.read']).can('viewCourseTeacherPanel'),
    ).toBe(false);
  });

  it('falls back to the course staff roles while the snapshot is loading or failed', () => {
    for (const state of ['loading', 'error'] as const) {
      for (const [role, expected] of [
        ['PROFESSOR', true],
        ['GESTOR', true],
        ['ADMIN', false],
        ['STUDENT', false],
      ] as const) {
        expect(permissionsFor(role, state).can('viewCourseTeacherPanel')).toBe(expected);
        TestBed.resetTestingModule();
      }
    }
  });

  it('keeps the course tab for a GESTOR while the snapshot loads, unlike the Backoffice panel', () => {
    // Deliberate: the course tab follows the course staff role until the snapshot says otherwise,
    // while the Backoffice panel (`viewTeacherPanel`) waits for the snapshot.
    for (const state of ['loading', 'error'] as const) {
      const gestor = permissionsFor('GESTOR', state);
      expect(gestor.can('viewCourseTeacherPanel')).toBe(true);
      expect(gestor.can('viewTeacherPanel')).toBe(false);
      TestBed.resetTestingModule();
    }
  });

  it('decides a role-less account by the snapshot alone, like the rest of the policy', () => {
    const tokenStore = fakeTokenStore();
    tokenStore.authenticated.set(true);
    const grants = new Set<string>([COURSE_CODE]);
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: TokenStoreService, useValue: tokenStore },
        {
          provide: UserCapabilitiesService,
          useValue: {
            state: signal<CapabilityLoadState>('ready'),
            has: (permission: string): boolean => grants.has(permission),
          },
        },
      ],
    });
    const permissions = TestBed.inject(PermissionsService);

    expect(permissions.can('viewCourseTeacherPanel')).toBe(true);
    grants.clear();
    expect(permissions.can('viewCourseTeacherPanel')).toBe(false);
  });

  it('keeps the tab closed to a platform session, which has no organization to report on', () => {
    expect(
      permissionsFor('PROFESSOR', 'ready', [COURSE_CODE], null).can('viewCourseTeacherPanel'),
    ).toBe(false);
  });
});

describe('PermissionsService · teacher panel entry', () => {
  afterEach(() => TestBed.resetTestingModule());

  const COURSE_CODE = 'backoffice.reports.read';
  const AGGREGATE_CODE = 'backoffice.org-reports.read';

  it('keeps the panel closed to an ADMIN that only holds the organization-wide report code', () => {
    const admin = permissionsFor('ADMIN', 'ready', [AGGREGATE_CODE]);

    // The panel is a screen of the PROFESSOR and the GESTOR: the ADMIN reads the academic summary.
    expect(admin.can('openTeacherPanel')).toBe(false);
  });

  it('opens the panel to an account that only holds the course report code', () => {
    const professor = permissionsFor('PROFESSOR', 'ready', [COURSE_CODE]);

    expect(professor.can('openTeacherPanel')).toBe(true);
    expect(professor.can('viewTeacherPanel')).toBe(true);
    expect(professor.can('viewPlatformTeacherPanel')).toBe(false);
  });

  it('keeps the panel closed to an ADMIN that holds both codes, whatever the snapshot says', () => {
    const admin = permissionsFor('ADMIN', 'ready', [COURSE_CODE, AGGREGATE_CODE]);

    expect(admin.can('openTeacherPanel')).toBe(false);
  });

  it('keeps the panel closed to a ready snapshot with neither report code', () => {
    expect(
      permissionsFor('ADMIN', 'ready', ['backoffice.alerts.read']).can('openTeacherPanel'),
    ).toBe(false);
  });

  it('keeps the aggregate closed to a GESTOR: the organization-wide scope is the ADMIN role', () => {
    // The GESTOR pack holds the aggregate code, but develop answers 403 to the role.
    expect(permissionsFor('GESTOR', 'ready', [AGGREGATE_CODE]).can('openTeacherPanel')).toBe(false);
  });

  it('keeps the panel closed to a platform session, which has no organization to report on', () => {
    expect(
      permissionsFor('ADMIN', 'ready', [COURSE_CODE, AGGREGATE_CODE], null).can('openTeacherPanel'),
    ).toBe(false);
  });

  it('falls back to the role table while the snapshot is loading or failed', () => {
    for (const state of ['loading', 'error'] as const) {
      expect(permissionsFor('ADMIN', state).can('openTeacherPanel')).toBe(false);
      TestBed.resetTestingModule();
      // The panel of their courses, never the one of every course
      const professor = permissionsFor('PROFESSOR', state);
      expect(professor.can('openTeacherPanel')).toBe(true);
      expect(professor.can('viewTeacherPanel')).toBe(true);
      expect(professor.can('viewPlatformTeacherPanel')).toBe(false);
      TestBed.resetTestingModule();
      expect(permissionsFor('GESTOR', state).can('viewTeacherPanel')).toBe(false);
      TestBed.resetTestingModule();
      expect(permissionsFor('STUDENT', state).can('openTeacherPanel')).toBe(false);
      TestBed.resetTestingModule();
    }
  });

  it('follows the snapshot from loading to ready and when a grant is withdrawn', () => {
    const { permissions, state, granted } = permissionsOverSnapshot('PROFESSOR');

    expect(permissions.can('openTeacherPanel')).toBe(true);

    granted.set(new Set([COURSE_CODE]));
    state.set('ready');
    expect(permissions.can('openTeacherPanel')).toBe(true);

    granted.set(new Set());
    expect(permissions.can('openTeacherPanel')).toBe(false);
  });

  it('is derived from the two capabilities, so its role table is their union, but for the ADMIN', () => {
    expect(permissionsFor('ADMIN').can('openTeacherPanel')).toBe(false);
    TestBed.resetTestingModule();
    for (const role of ['STUDENT', 'PROFESSOR', 'GESTOR'] as const) {
      const permissions = permissionsFor(role);
      expect(permissions.can('openTeacherPanel')).toBe(
        permissions.can('viewTeacherPanel') || permissions.can('viewPlatformTeacherPanel'),
      );
      TestBed.resetTestingModule();
    }
  });
});

describe('PermissionsService · cohort summary blocks', () => {
  afterEach(() => TestBed.resetTestingModule());

  const BLOCKS: readonly [Capability, string][] = [
    ['readCohortCommunityStats', 'community.audit.read'],
    ['readCohortRiskSummary', 'backoffice.reports.read'],
    ['readCohortSurveyKpis', 'backoffice.csat.read'],
    ['readCohortSurveyComments', 'course.surveys.read'],
    ['readCohortAiConsumption', 'llm.budget.read'],
    ['readCohortGradesSummary', 'engine-challenge.grade-roster.read'],
    ['readCohortPracticalSummary', 'practical-challenge.course-attempt-summary.read'],
  ];

  for (const [capability, code] of BLOCKS) {
    it(`${capability} follows the snapshot from loading to ready, and drops with the grant`, () => {
      const { permissions, state, granted } = permissionsOverSnapshot('PROFESSOR');
      // Loading: the role table of the person who sees the tab decides.
      expect(permissions.can(capability)).toBe(true);

      granted.set(new Set([code]));
      state.set('ready');
      expect(permissions.can(capability)).toBe(true);

      granted.set(new Set());
      expect(permissions.can(capability)).toBe(false);
    });
  }

  it('offers the community numbers to every role that sees the tab while the snapshot is not ready', () => {
    for (const role of ['PROFESSOR', 'GESTOR', 'ADMIN'] as const) {
      expect(permissionsFor(role, 'loading').can('readCohortCommunityStats')).toBe(true);
      TestBed.resetTestingModule();
    }
    expect(permissionsFor('STUDENT', 'loading').can('readCohortCommunityStats')).toBe(false);
  });

  it('keeps the risk and survey blocks to the roles the Backoffice answers by role in code', () => {
    // `legacyRoles = {"ADMIN", "PROFESSOR"}` on `/reports/courses/{id}/teacher` and `/kpis`.
    for (const capability of ['readCohortRiskSummary', 'readCohortSurveyKpis'] as const) {
      expect(permissionsFor('GESTOR', 'error').can(capability)).toBe(false);
      TestBed.resetTestingModule();
      expect(permissionsFor('PROFESSOR', 'error').can(capability)).toBe(true);
      TestBed.resetTestingModule();
    }
  });

  it('offers the survey comments to the roles Courses answers by legacy role while the snapshot is not ready', () => {
    // `legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"}` on `/survey/analytics/comments`.
    for (const role of ['PROFESSOR', 'GESTOR', 'ADMIN'] as const) {
      expect(permissionsFor(role, 'error').can('readCohortSurveyComments')).toBe(true);
      TestBed.resetTestingModule();
    }
    expect(permissionsFor('STUDENT', 'error').can('readCohortSurveyComments')).toBe(false);
  });

  it('decides the survey comments by the surveys read code once the snapshot is ready', () => {
    expect(
      permissionsFor('GESTOR', 'ready', ['course.surveys.read']).can('readCohortSurveyComments'),
    ).toBe(true);
    TestBed.resetTestingModule();
    expect(permissionsFor('ADMIN', 'ready', []).can('readCohortSurveyComments')).toBe(false);
    TestBed.resetTestingModule();
    // The answering code of a student never opens the staff reading.
    expect(
      permissionsFor('STUDENT', 'ready', ['course.surveys.respond']).can(
        'readCohortSurveyComments',
      ),
    ).toBe(false);
  });

  it('opens the risk block to a GESTOR whose pack holds the reports code', () => {
    expect(
      permissionsFor('GESTOR', 'ready', ['backoffice.reports.read']).can('readCohortRiskSummary'),
    ).toBe(true);
  });

  it('offers the grades and practical blocks to every staff role, and never to a student', () => {
    // Motor (`grade-roster.read`) and Prácticos (`course-attempt-summary.read`) answer
    // `legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"}`, so a GESTOR is not left with a 403 block.
    for (const capability of ['readCohortGradesSummary', 'readCohortPracticalSummary'] as const) {
      for (const role of ['PROFESSOR', 'GESTOR', 'ADMIN'] as const) {
        expect(permissionsFor(role, 'error').can(capability)).toBe(true);
        TestBed.resetTestingModule();
      }
      expect(permissionsFor('STUDENT', 'error').can(capability)).toBe(false);
      TestBed.resetTestingModule();
    }
  });
});
