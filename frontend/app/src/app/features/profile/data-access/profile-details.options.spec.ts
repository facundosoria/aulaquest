import { englishI18n, spanishI18n } from '../../../core/i18n/i18n-testing';
import {
  PROFILE_TIME_ZONES,
  countryLabel,
  gmtOffset,
  timeZoneLabel,
  timeZoneOptions,
} from './profile-details.options';

/** A winter day in the southern hemisphere and a summer one in the northern. */
const JULY = new Date('2026-07-01T12:00:00Z');
const JANUARY = new Date('2026-01-15T12:00:00Z');

describe('profile time zones', () => {
  describe('gmtOffset', () => {
    it('reads a fixed offset as GMT-03:00', () => {
      expect(gmtOffset('America/Argentina/Cordoba', JULY)).toBe('GMT-03:00');
    });

    it('follows daylight saving time: Madrid is +01:00 in winter and +02:00 in summer', () => {
      expect(gmtOffset('Europe/Madrid', JANUARY)).toBe('GMT+01:00');
      expect(gmtOffset('Europe/Madrid', JULY)).toBe('GMT+02:00');
    });

    it('writes a zero offset as GMT+00:00 instead of a bare GMT', () => {
      expect(gmtOffset('UTC', JULY)).toBe('GMT+00:00');
    });

    it('answers null for a zone the browser does not know', () => {
      expect(gmtOffset('Mars/Olympus_Mons', JULY)).toBeNull();
    });

    it('answers an offset for every offered zone, so no option loses its GMT prefix', () => {
      // A runtime without `longOffset` support would return null for all of them: this fails
      // there, instead of the list silently losing its offsets.
      for (const zone of PROFILE_TIME_ZONES) {
        expect(gmtOffset(zone, JULY)).toMatch(/^GMT[+-]\d{2}:\d{2}$/);
        expect(gmtOffset(zone, JANUARY)).toMatch(/^GMT[+-]\d{2}:\d{2}$/);
      }
    });
  });

  describe('countryLabel', () => {
    it('names an ISO country in the locale', () => {
      expect(countryLabel('AR')).toBe('Argentina');
      expect(countryLabel('BR', 'es-AR')).toBe('Brasil');
      expect(countryLabel('BR', 'en-US')).toBe('Brazil');
    });

    it('shows a code that is not an ISO one as it is, instead of a blank or "Unknown region"', () => {
      expect(countryLabel('zz')).toBe('zz');
      expect(countryLabel('ar')).toBe('ar');
      expect(countryLabel('ZZ')).toBe('ZZ');
      expect(countryLabel('')).toBe('');
      expect(countryLabel('not-a-code')).toBe('not-a-code');
    });
  });

  describe('timeZoneLabel', () => {
    it('puts the GMT offset first and only the country after it', () => {
      expect(timeZoneLabel('America/Argentina/Cordoba', spanishI18n(), JULY)).toBe(
        'GMT-03:00 · Argentina',
      );
      expect(timeZoneLabel('America/Santiago', spanishI18n(), JULY)).toBe('GMT-04:00 · Chile');
      expect(timeZoneLabel('Europe/Madrid', spanishI18n(), JANUARY)).toBe('GMT+01:00 · España');
    });

    it('names the country in the language of the page', () => {
      expect(timeZoneLabel('America/Sao_Paulo', spanishI18n(), JULY)).toBe('GMT-03:00 · Brasil');
      expect(timeZoneLabel('America/Sao_Paulo', englishI18n(), JULY)).toBe('GMT-03:00 · Brazil');
    });

    it('names the countries added after the first list, in both languages', () => {
      expect(timeZoneLabel('America/Guayaquil', spanishI18n(), JULY)).toBe('GMT-05:00 · Ecuador');
      expect(timeZoneLabel('America/Costa_Rica', spanishI18n(), JULY)).toBe(
        'GMT-06:00 · Costa Rica',
      );
      expect(timeZoneLabel('Europe/Berlin', spanishI18n(), JULY)).toBe('GMT+02:00 · Alemania');
      expect(timeZoneLabel('Europe/Berlin', englishI18n(), JULY)).toBe('GMT+02:00 · Germany');
      expect(timeZoneLabel('Asia/Kolkata', englishI18n(), JULY)).toBe('GMT+05:30 · India');
      expect(timeZoneLabel('Asia/Tokyo', spanishI18n(), JULY)).toBe('GMT+09:00 · Japón');
      expect(timeZoneLabel('Pacific/Auckland', englishI18n(), JULY)).toBe(
        'GMT+12:00 · New Zealand',
      );
    });

    it('qualifies a country only where it has more than one entry', () => {
      expect(timeZoneLabel('America/New_York', spanishI18n(), JULY)).toBe(
        'GMT-04:00 · EE. UU. (este)',
      );
      expect(timeZoneLabel('America/Los_Angeles', englishI18n(), JULY)).toBe(
        'GMT-07:00 · United States (West)',
      );
      expect(timeZoneLabel('America/Toronto', spanishI18n(), JULY)).toBe(
        'GMT-04:00 · Canadá (este)',
      );
      expect(timeZoneLabel('America/Vancouver', englishI18n(), JULY)).toBe(
        'GMT-07:00 · Canada (West)',
      );
      expect(timeZoneLabel('Australia/Sydney', englishI18n(), JULY)).toBe(
        'GMT+10:00 · Australia (East)',
      );
    });

    it('tells the Canary Islands apart from mainland Spain, one hour behind', () => {
      expect(timeZoneLabel('Atlantic/Canary', spanishI18n(), JANUARY)).toBe(
        'GMT+00:00 · España (Canarias)',
      );
      expect(timeZoneLabel('Atlantic/Canary', englishI18n(), JULY)).toBe(
        'GMT+01:00 · Spain (Canary Islands)',
      );
    });

    it('reads any Argentine zone as Argentina, not as its IANA id', () => {
      expect(timeZoneLabel('America/Argentina/Salta', spanishI18n(), JULY)).toBe(
        'GMT-03:00 · Argentina',
      );
      expect(timeZoneLabel('America/Argentina/Buenos_Aires', englishI18n(), JULY)).toBe(
        'GMT-03:00 · Argentina',
      );
      expect(timeZoneLabel('America/Buenos_Aires', spanishI18n(), JULY)).toBe(
        'GMT-03:00 · Argentina',
      );
    });

    it('reads an old name or link of an offered zone as that country', () => {
      expect(timeZoneLabel('US/Eastern', spanishI18n(), JULY)).toBe('GMT-04:00 · EE. UU. (este)');
      expect(timeZoneLabel('US/Pacific', englishI18n(), JULY)).toBe(
        'GMT-07:00 · United States (West)',
      );
      expect(timeZoneLabel('Asia/Calcutta', englishI18n(), JULY)).toBe('GMT+05:30 · India');
      expect(timeZoneLabel('Japan', spanishI18n(), JULY)).toBe('GMT+09:00 · Japón');
      expect(timeZoneLabel('Australia/ACT', englishI18n(), JULY)).toBe(
        'GMT+10:00 · Australia (East)',
      );
    });

    it('does not take a zone for an offered one just because it shares its offset', () => {
      // Jamaica keeps Peru's time all year, but it is another country.
      expect(timeZoneLabel('America/Jamaica', spanishI18n(), JULY)).toBe('GMT-05:00 · Jamaica');
    });

    it('reads a zone that is not offered as its city, never as a region/city path', () => {
      const label = timeZoneLabel('Asia/Tehran', spanishI18n(), JULY);

      expect(label).toBe('GMT+03:30 · Tehran');
      expect(label).not.toContain('/');
      expect(timeZoneLabel('America/Port_of_Spain', spanishI18n(), JULY)).toBe(
        'GMT-04:00 · Port of Spain',
      );
    });

    it('shows only the city when the browser does not know the zone', () => {
      expect(timeZoneLabel('Mars/Olympus_Mons', spanishI18n(), JULY)).toBe('Olympus Mons');
    });
  });

  describe('timeZoneOptions', () => {
    it('offers the list, in order, and nothing else', () => {
      const options = timeZoneOptions(null, spanishI18n());

      expect(options.map(option => option.value)).toEqual([...PROFILE_TIME_ZONES]);
      expect(options.length).toBe(34);
      expect(options[0]?.label).toMatch(/^GMT-03:00 · Argentina$/);
    });

    it('lists no zone twice', () => {
      expect(new Set(PROFILE_TIME_ZONES).size).toBe(PROFILE_TIME_ZONES.length);
    });

    it('never shows an IANA path: every option is a GMT offset and a country', () => {
      for (const option of timeZoneOptions(null, spanishI18n())) {
        expect(option.label).toMatch(/^GMT[+-]\d{2}:\d{2} · [^/]+$/);
      }
      for (const option of timeZoneOptions(null, englishI18n())) {
        expect(option.label).toMatch(/^GMT[+-]\d{2}:\d{2} · [^/]+$/);
      }
    });

    it('does not repeat a stored zone that is already offered', () => {
      const options = timeZoneOptions('America/Lima', spanishI18n());

      expect(options.filter(option => option.value === 'America/Lima').length).toBe(1);
      expect(options.length).toBe(PROFILE_TIME_ZONES.length);
    });

    it('keeps a stored zone that is not offered, last, so it never shows blank', () => {
      const options = timeZoneOptions('Asia/Tehran', spanishI18n());

      expect(options.length).toBe(PROFILE_TIME_ZONES.length + 1);
      expect(options.at(-1)?.value).toBe('Asia/Tehran');
      expect(options.at(-1)?.label).toMatch(/Tehran$/);
    });

    it('lets any saved link of an offered zone stand in for it instead of adding an extra', () => {
      const options = timeZoneOptions('Asia/Calcutta', englishI18n());

      expect(options.length).toBe(PROFILE_TIME_ZONES.length);
      expect(options.filter(option => option.label.endsWith('India')).length).toBe(1);
      expect(options.some(option => option.value === 'Asia/Calcutta')).toBe(true);
      expect(options.some(option => option.value === 'Asia/Kolkata')).toBe(false);
    });

    it('lists a zone with no offered equivalent last, out of the regional order', () => {
      const options = timeZoneOptions('America/Jamaica', spanishI18n());

      expect(options.length).toBe(PROFILE_TIME_ZONES.length + 1);
      expect(options.at(-1)?.value).toBe('America/Jamaica');
      expect(options.at(-1)?.label).toBe(`GMT-05:00 · Jamaica`);
    });

    it('lets a stored Argentine zone stand in for Argentina instead of repeating it', () => {
      const options = timeZoneOptions('America/Argentina/Buenos_Aires', spanishI18n());

      expect(options.length).toBe(PROFILE_TIME_ZONES.length);
      expect(options[0]?.value).toBe('America/Argentina/Buenos_Aires');
      expect(options[0]?.label).toMatch(/^GMT-03:00 · Argentina$/);
      expect(options.filter(option => option.label.endsWith('Argentina')).length).toBe(1);
      expect(options.some(option => option.value === 'America/Argentina/Cordoba')).toBe(false);
    });
  });
});
