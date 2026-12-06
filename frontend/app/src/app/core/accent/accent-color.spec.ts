import { contrastOn, hexToHsv, hsvToHex, normalizeHex } from './accent-color';

describe('accent-color', () => {
  it('normalizes hex values', () => {
    expect(normalizeHex('0284C7')).toBe('#0284c7');
    expect(normalizeHex('#FFF')).toBe('#ffffff');
    expect(normalizeHex('zzz')).toBeNull();
    expect(normalizeHex('12345')).toBeNull();
    expect(normalizeHex(null)).toBeNull();
  });

  it('picks a readable text colour', () => {
    expect(contrastOn('#1d4ed8')).toBe('#ffffff');
    expect(contrastOn('#25b988')).toBe('#0f172a'); // mid green: white would read 2.6:1
    expect(contrastOn('#f59e0b')).toBe('#0f172a');
  });

  it('round-trips hex through HSV', () => {
    for (const hex of ['#0284c7', '#8f1f7c', '#10b981', '#ef4444', '#ffffff', '#000000']) {
      expect(hsvToHex(hexToHsv(hex))).toBe(hex);
    }
  });
});
