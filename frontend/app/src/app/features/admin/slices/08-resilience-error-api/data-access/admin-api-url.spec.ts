import { BACKOFFICE_API_PREFIX, isAdminApiRequest } from './admin-api-url';

describe('isAdminApiRequest', () => {
  it('uses the environment API base URL followed by the backoffice segment', () => {
    expect(BACKOFFICE_API_PREFIX).toBe('/api/backoffice/');
  });

  it('returns true for Backoffice endpoints including root and query strings', () => {
    expect(isAdminApiRequest('/api/backoffice')).toBe(true);
    expect(isAdminApiRequest('/api/backoffice/parameters')).toBe(true);
    expect(isAdminApiRequest('/api/backoffice/parameters/PAR-01?version=2')).toBe(true);
    expect(isAdminApiRequest('/api/backoffice?verbose=true')).toBe(true);
  });

  it('returns true for Backoffice reporting, audit and LLM endpoints', () => {
    expect(isAdminApiRequest('/api/backoffice/reports/health/freshness')).toBe(true);
    expect(isAdminApiRequest('/api/backoffice/audit?page=1&limit=50')).toBe(true);
    expect(isAdminApiRequest('/api/backoffice/llm/models')).toBe(true);
  });

  it('returns false for the legacy prefixes the Gateway no longer routes', () => {
    expect(isAdminApiRequest('/api/administration/parameters')).toBe(false);
    expect(isAdminApiRequest('/api/reports/dashboard')).toBe(false);
  });

  it('returns false for lookalike prefixes', () => {
    expect(isAdminApiRequest('/api/backoffices')).toBe(false);
    expect(isAdminApiRequest('/api/backoffices/parameters')).toBe(false);
    expect(isAdminApiRequest('/api/backoffice-legacy/parameters')).toBe(false);
  });

  it('returns false when the Backoffice path only appears later in the URL', () => {
    expect(isAdminApiRequest('/api/courses?next=/api/backoffice/parameters')).toBe(false);
    expect(isAdminApiRequest('/api/v1/proxy/api/backoffice/parameters')).toBe(false);
  });

  it('returns false for other teams endpoints', () => {
    expect(isAdminApiRequest('/api/v1/admin')).toBe(false);
    expect(isAdminApiRequest('/api/courses/institution')).toBe(false);
  });
});
