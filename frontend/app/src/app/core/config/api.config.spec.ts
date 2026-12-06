import { describe, expect, it } from 'vitest';

import { API } from './api.config';

describe('Organization Git integration API path', () => {
  it('points at the organization repository scope of Backoffice', () => {
    expect(API.adminOrganizationGitIntegration).toBe(
      '/api/backoffice/git-integrations/organization-repository',
    );
  });

  it('reads the git-link switch from the organization route of Users, not from the platform-wide one', () => {
    expect(API.myOrganizationGitLinkSettings).toBe('/api/users/me/organization/settings/git-link');
    expect(API.myOrganizationTrustedDevicesSettings).toBe(
      '/api/users/me/organization/settings/trusted-devices',
    );
    expect(Object.values(API)).not.toContain('/api/users/admin/settings/git-link');
  });

  it('keeps the legacy global repository path deleted', () => {
    expect(Object.values(API)).not.toContain('/api/backoffice/git-integrations/global-repository');
  });
});

describe('Git link API paths', () => {
  it.each(['GITHUB', 'BITBUCKET', 'GITLAB', 'github'])(
    'preserves the provider identifier %s',
    provider => {
      expect(API.gitLinkStart(provider)).toBe(`/api/users/me/git-links/${provider}/start`);
      expect(API.gitLinkCallback(provider)).toBe(`/api/users/me/git-links/${provider}/callback`);
      expect(API.gitLinkByProvider(provider)).toBe(`/api/users/me/git-links/${provider}`);
    },
  );

  it.each([
    { provider: 'GIT/HUB?mode=link#section', encoded: 'GIT%2FHUB%3Fmode%3Dlink%23section' },
    { provider: 'BITBUCKET%2Fother', encoded: 'BITBUCKET%252Fother' },
    { provider: 'GIT LAB', encoded: 'GIT%20LAB' },
  ])('encodes $provider as one path segment', ({ provider, encoded }) => {
    expect(API.gitLinkStart(provider)).toBe(`/api/users/me/git-links/${encoded}/start`);
    expect(API.gitLinkCallback(provider)).toBe(`/api/users/me/git-links/${encoded}/callback`);
    expect(API.gitLinkByProvider(provider)).toBe(`/api/users/me/git-links/${encoded}`);
  });
});

describe('Market chest API paths', () => {
  const courseId = 'COURSE 1';
  const encodedCourse = 'COURSE%201';
  const chestId = 42;

  it('builds professor chest endpoints with URL encoding', () => {
    expect(API.marketChests(courseId)).toBe(`/api/market/courses/${encodedCourse}/chests`);
    expect(API.marketChest(courseId, chestId)).toBe(
      `/api/market/courses/${encodedCourse}/chests/${chestId}`,
    );
    expect(API.marketChestPublish(courseId, chestId)).toBe(
      `/api/market/courses/${encodedCourse}/chests/${chestId}/publish`,
    );
    expect(API.marketChestDeactivate(courseId, chestId)).toBe(
      `/api/market/courses/${encodedCourse}/chests/${chestId}/deactivate`,
    );
  });

  it('builds student chest catalog and purchase endpoints with URL encoding', () => {
    expect(API.marketStudentChests(courseId)).toBe(
      `/api/market/courses/${encodedCourse}/catalog/chests`,
    );
    expect(API.marketStudentChest(courseId, chestId)).toBe(
      `/api/market/courses/${encodedCourse}/catalog/chests/${chestId}`,
    );
    expect(API.marketStudentChestPurchase(courseId, chestId)).toBe(
      `/api/market/courses/${encodedCourse}/catalog/chests/${chestId}/orders`,
    );
  });
});

describe('Market auction API paths', () => {
  it('reads one auction and its ranking under the auction of the course', () => {
    expect(API.marketAuctionDetail('c-1', 'a-1')).toBe(
      '/api/market/courses/c-1/auctions/a-1/detail',
    );
    expect(API.marketAuctionRanking('c-1', 'a-1')).toBe(
      '/api/market/courses/c-1/auctions/a-1/ranking',
    );
  });

  it('encodes the course and the auction as one path segment each', () => {
    expect(API.marketAuctionRanking('c/1', 'a 1')).toBe(
      '/api/market/courses/c%2F1/auctions/a%201/ranking',
    );
  });
});

describe('Help step image API path', () => {
  it('encodes the image id as a single segment', () => {
    expect(API.helpStepImage('a/b')).toBe('/api/llm/v1/help/step-images/a%2Fb/content');
  });
});
