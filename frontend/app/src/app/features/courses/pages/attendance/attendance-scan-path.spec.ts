import { attendanceScanPath, attendanceScanSlug } from './attendance-scan-path';

describe('attendance-scan-path', () => {
  describe('attendanceScanPath', () => {
    it('constructs correct path with standard slug', () => {
      expect(attendanceScanPath('programacion-4')).toBe('/o/programacion-4/attendance/scan');
    });

    it('encodes special URI characters in slug safely', () => {
      expect(attendanceScanPath('prog iv/2026')).toBe('/o/prog%20iv%2F2026/attendance/scan');
    });
  });

  describe('attendanceScanSlug', () => {
    it('prioritizes routeSlug when both routeSlug and sessionSlug are provided', () => {
      expect(attendanceScanSlug('route-org', 'session-org')).toBe('route-org');
    });

    it('falls back to sessionSlug when routeSlug is null', () => {
      expect(attendanceScanSlug(null, 'session-org')).toBe('session-org');
    });

    it('returns null when both are null', () => {
      expect(attendanceScanSlug(null, null)).toBeNull();
    });
  });
});
