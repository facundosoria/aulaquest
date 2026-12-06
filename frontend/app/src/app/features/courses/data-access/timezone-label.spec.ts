import { timezoneLabel } from './timezone-label';

describe('timezoneLabel', () => {
  it('names the zone by place and region, with its current offset', () => {
    expect(timezoneLabel('America/Argentina/Buenos_Aires')).toBe('Buenos Aires, Argentina (GMT-3)');
    expect(timezoneLabel('Europe/Madrid')).toMatch(/^Madrid, Europe \(GMT\+[12]\)$/);
  });

  it('names a zone without a region by its only part', () => {
    expect(timezoneLabel('UTC')).toMatch(/^UTC/);
  });

  it('leaves the offset out for a zone the browser does not know', () => {
    expect(timezoneLabel('No/Such_Zone')).toBe('Such Zone, No');
  });
});
