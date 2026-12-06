import { describe, expect, it } from 'vitest';
import {
  ALLOWED_GIT_OPERATIONS,
  isAllowedGitRoute,
  REQUIRED_REPOSITORY_NAME,
  validateGitChannelRoute,
  validateGitSmartRoute,
} from './git-route-policy';

describe('git-route-policy', () => {
  const validSessionId = '01234567-89ab-4cde-8f01-23456789abcd';
  const otherSessionId = 'fedcba98-7654-4321-8f01-23456789abcd';

  describe('positive cases', () => {
    it('permits info/refs for git-upload-pack (GET)', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/info/refs?service=git-upload-pack`;
      const result = validateGitSmartRoute(route, { method: 'GET' });

      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value.sessionId).toBe(validSessionId);
        expect(result.value.operation).toBe('info/refs?service=git-upload-pack');
        expect(result.value.method).toBe('GET');
        expect(result.value.canonicalPath).toBe(route);
        expect(result.value.gatewayPath).toBe(`/${route}`);
      }
      expect(isAllowedGitRoute(route, { method: 'GET' })).toBe(true);
    });

    it('permits info/refs for git-receive-pack (GET)', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/info/refs?service=git-receive-pack`;
      const result = validateGitSmartRoute(route, { method: 'GET' });

      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value.sessionId).toBe(validSessionId);
        expect(result.value.operation).toBe('info/refs?service=git-receive-pack');
        expect(result.value.method).toBe('GET');
      }
    });

    it('permits git-upload-pack (POST) with matching content-type', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      const result = validateGitSmartRoute(route, {
        method: 'POST',
        contentType: 'application/x-git-upload-pack-request',
      });

      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value.operation).toBe('git-upload-pack');
        expect(result.value.method).toBe('POST');
        expect(result.value.expectedContentType).toBe('application/x-git-upload-pack-request');
      }
    });

    it('permits git-receive-pack (POST) with matching content-type', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-receive-pack`;
      const result = validateGitSmartRoute(route, {
        method: 'POST',
        contentType: 'application/x-git-receive-pack-request',
      });

      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value.operation).toBe('git-receive-pack');
        expect(result.value.method).toBe('POST');
        expect(result.value.expectedContentType).toBe('application/x-git-receive-pack-request');
      }
    });

    it('permits route with leading slash', () => {
      const route = `/assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      const result = validateGitSmartRoute(route, { method: 'POST' });
      expect(result.ok).toBe(true);
    });

    it('permits route with API prefix', () => {
      const route = `/api/practical-challenge/assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/info/refs?service=git-upload-pack`;
      const result = validateGitSmartRoute(route, { method: 'GET' });
      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value.sessionId).toBe(validSessionId);
        expect(result.value.canonicalPath).toBe(
          `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/info/refs?service=git-upload-pack`,
        );
      }
    });

    it('permits route as full HTTPS URL', () => {
      const url = `https://gateway.example.com/api/practical-challenge/assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-receive-pack`;
      const result = validateGitSmartRoute(url, { method: 'POST' });
      expect(result.ok).toBe(true);
    });

    it('permits decomposed channel route via validateGitChannelRoute', () => {
      const result = validateGitChannelRoute(validSessionId, 'info/refs?service=git-upload-pack', {
        method: 'GET',
      });
      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value.sessionId).toBe(validSessionId);
        expect(result.value.operation).toBe('info/refs?service=git-upload-pack');
      }
    });

    it('permits valid Content-Type with charset parameter', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      const result = validateGitSmartRoute(route, {
        method: 'POST',
        contentType: 'application/x-git-upload-pack-request; charset=utf-8',
      });
      expect(result.ok).toBe(true);
    });

    it('validates against expectedSessionId when matched', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      const result = validateGitSmartRoute(route, {
        expectedSessionId: validSessionId,
      });
      expect(result.ok).toBe(true);
    });

    it('exposes exactly the four operations in ALLOWED_GIT_OPERATIONS', () => {
      expect(ALLOWED_GIT_OPERATIONS).toEqual([
        'info/refs?service=git-upload-pack',
        'info/refs?service=git-receive-pack',
        'git-upload-pack',
        'git-receive-pack',
      ]);
    });
  });

  describe('negative cases: path traversal and directory escape', () => {
    it('rejects raw parent traversal (..)', () => {
      const route = `assessment/git/../evil/${REQUIRED_REPOSITORY_NAME}/info/refs?service=git-upload-pack`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('PATH_TRAVERSAL_DETECTED');
      }
    });

    it('rejects traversal after repository name', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/../evil/git-upload-pack`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('PATH_TRAVERSAL_DETECTED');
      }
    });

    it('rejects backslash directory traversal', () => {
      const route = `assessment\\git\\${validSessionId}\\repo.git\\git-upload-pack`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('PATH_TRAVERSAL_DETECTED');
      }
    });

    it('rejects multiple consecutive slashes (//)', () => {
      const route = `//evil.com/assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('PATH_TRAVERSAL_DETECTED');
      }
    });

    it('rejects mid-path double slashes', () => {
      const route = `assessment//git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('PATH_TRAVERSAL_DETECTED');
      }
    });
  });

  describe('negative cases: encoding tricks and obfuscation', () => {
    it('rejects percent-encoded dots (%2e%2e)', () => {
      const route = `assessment/git/%2e%2e/evil/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('ENCODING_ATTACK_DETECTED');
      }
    });

    it('rejects uppercase percent-encoded dots (%2E%2E)', () => {
      const route = `assessment/git/%2E%2E/evil/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('ENCODING_ATTACK_DETECTED');
      }
    });

    it('rejects percent-encoded slashes (%2f)', () => {
      const route = `assessment%2fgit%2f${validSessionId}%2frepo.git%2fgit-upload-pack`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('ENCODING_ATTACK_DETECTED');
      }
    });

    it('rejects percent-encoded backslashes (%5c)', () => {
      const route = `assessment%5cgit%5c${validSessionId}%5crepo.git%5cgit-upload-pack`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('ENCODING_ATTACK_DETECTED');
      }
    });

    it('rejects null byte in path (\\0)', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}\0/git-upload-pack`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('ENCODING_ATTACK_DETECTED');
      }
    });

    it('rejects percent-encoded null byte (%00)', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}%00/git-upload-pack`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('ENCODING_ATTACK_DETECTED');
      }
    });

    it('rejects double-encoded characters (%25...)', () => {
      const route = `assessment/git/%252e%252e/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('ENCODING_ATTACK_DETECTED');
      }
    });

    it('rejects URL fragments (#)', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/info/refs#evil`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('ENCODING_ATTACK_DETECTED');
      }
    });

    it('rejects embedded newlines and carriage returns', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-upload-pack\r\n`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('ENCODING_ATTACK_DETECTED');
      }
    });
  });

  describe('negative cases: session ID validation', () => {
    it('rejects non-UUID sessionId', () => {
      const route = `assessment/git/not-a-valid-uuid/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('INVALID_SESSION_ID');
      }
    });

    it('rejects uppercase UUID sessionId (enforces canonical lowercase)', () => {
      const uppercaseId = validSessionId.toUpperCase();
      const route = `assessment/git/${uppercaseId}/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('INVALID_SESSION_ID');
      }
    });

    it('rejects session ID mismatch when expectedSessionId is provided', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      const result = validateGitSmartRoute(route, { expectedSessionId: otherSessionId });
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('SESSION_ID_MISMATCH');
      }
    });
  });

  describe('negative cases: repository name enforcement', () => {
    it('rejects non-repo.git repository names', () => {
      const route = `assessment/git/${validSessionId}/other-repo.git/git-upload-pack`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('INVALID_REPOSITORY_NAME');
      }
    });

    it('rejects repo without .git suffix', () => {
      const route = `assessment/git/${validSessionId}/repo/git-upload-pack`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('INVALID_REPOSITORY_NAME');
      }
    });

    it('rejects repo.git with suffix extension', () => {
      const route = `assessment/git/${validSessionId}/repo.git.bundle/git-upload-pack`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('INVALID_REPOSITORY_NAME');
      }
    });
  });

  describe('negative cases: extra routes and disallowed git operations', () => {
    it('rejects HEAD route', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/HEAD`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('EXTRA_ROUTE_FORBIDDEN');
      }
    });

    it('rejects objects pack routes', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/objects/info/packs`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('EXTRA_ROUTE_FORBIDDEN');
      }
    });

    it('rejects git config access', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/config`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('EXTRA_ROUTE_FORBIDDEN');
      }
    });

    it('rejects missing operation (ends at repo.git)', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}`;
      const result = validateGitSmartRoute(route);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('EXTRA_ROUTE_FORBIDDEN');
      }
    });
  });

  describe('negative cases: HTTP method violations', () => {
    it('rejects POST to info/refs', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/info/refs?service=git-upload-pack`;
      const result = validateGitSmartRoute(route, { method: 'POST' });
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('METHOD_NOT_ALLOWED');
      }
    });

    it('rejects GET to git-upload-pack', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      const result = validateGitSmartRoute(route, { method: 'GET' });
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('METHOD_NOT_ALLOWED');
      }
    });

    it('rejects GET to git-receive-pack', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-receive-pack`;
      const result = validateGitSmartRoute(route, { method: 'GET' });
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('METHOD_NOT_ALLOWED');
      }
    });

    it('rejects arbitrary HTTP verbs (DELETE, PUT, PATCH)', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      expect(validateGitSmartRoute(route, { method: 'DELETE' }).ok).toBe(false);
      expect(validateGitSmartRoute(route, { method: 'PUT' }).ok).toBe(false);
      expect(validateGitSmartRoute(route, { method: 'PATCH' }).ok).toBe(false);
    });
  });

  describe('negative cases: query string tampering', () => {
    it('rejects info/refs without service query', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/info/refs`;
      const result = validateGitSmartRoute(route, { method: 'GET' });
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('UNEXPECTED_QUERY');
      }
    });

    it('rejects unapproved service in info/refs query', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/info/refs?service=git-init`;
      const result = validateGitSmartRoute(route, { method: 'GET' });
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('UNEXPECTED_QUERY');
      }
    });

    it('rejects extra query parameters appended to info/refs', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/info/refs?service=git-upload-pack&admin=true`;
      const result = validateGitSmartRoute(route, { method: 'GET' });
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('UNEXPECTED_QUERY');
      }
    });

    it('rejects duplicate service parameters (parameter pollution)', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/info/refs?service=git-upload-pack&service=git-receive-pack`;
      const result = validateGitSmartRoute(route, { method: 'GET' });
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('UNEXPECTED_QUERY');
      }
    });

    it('rejects query string on git-upload-pack', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-upload-pack?service=git-upload-pack`;
      const result = validateGitSmartRoute(route, { method: 'POST' });
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('UNEXPECTED_QUERY');
      }
    });

    it('rejects query string on git-receive-pack', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-receive-pack?evil=1`;
      const result = validateGitSmartRoute(route, { method: 'POST' });
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('UNEXPECTED_QUERY');
      }
    });
  });

  describe('negative cases: content-type enforcement', () => {
    it('rejects mismatched Content-Type for git-upload-pack', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      const result = validateGitSmartRoute(route, {
        method: 'POST',
        contentType: 'application/json',
      });
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('UNSUPPORTED_CONTENT_TYPE');
      }
    });

    it('rejects receive-pack Content-Type for git-upload-pack', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      const result = validateGitSmartRoute(route, {
        method: 'POST',
        contentType: 'application/x-git-receive-pack-request',
      });
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('UNSUPPORTED_CONTENT_TYPE');
      }
    });

    it('rejects body Content-Type on info/refs GET request', () => {
      const route = `assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/info/refs?service=git-upload-pack`;
      const result = validateGitSmartRoute(route, {
        method: 'GET',
        contentType: 'application/x-git-upload-pack-request',
      });
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('UNSUPPORTED_CONTENT_TYPE');
      }
    });
  });

  describe('negative cases: URL schemes, credentials, and empty inputs', () => {
    it('rejects non-HTTP schemes (ftp, file, ssh)', () => {
      const ftpUrl = `ftp://gateway.example.com/assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      expect(validateGitSmartRoute(ftpUrl).ok).toBe(false);

      const fileUrl = `file:///assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      expect(validateGitSmartRoute(fileUrl).ok).toBe(false);
    });

    it('rejects user credentials in URL', () => {
      const url = `https://user:password@gateway.example.com/assessment/git/${validSessionId}/${REQUIRED_REPOSITORY_NAME}/git-upload-pack`;
      const result = validateGitSmartRoute(url);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('CREDENTIALS_FORBIDDEN');
      }
    });

    it('rejects empty or whitespace-only route', () => {
      expect(validateGitSmartRoute('').ok).toBe(false);
      expect(validateGitSmartRoute('   ').ok).toBe(false);
    });
  });
});
