import { describe, expect, it } from 'vitest';
import { parseListeningPorts } from './listener-table';

const HEADER =
  '  sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode';
const row = (index: number, local: string, state: string) =>
  `   ${String(index)}: ${local} 00000000:0000 ${state} 00000000:00000000 00:00000000 00000000  1000        0 12345 1 0000000000000000 100 0 0 10 0`;

describe('parseListeningPorts', () => {
  it('returns every routable listener, sorted and without repeats', () => {
    const table = [
      HEADER,
      row(0, '00000000:1F90', '0A'), // 0.0.0.0:8080
      row(1, '0200A8C0:0050', '0A'), // 192.168.0.2:80
      row(2, '00000000:1F90', '0A'), // repeated
    ].join('\n');
    expect(parseListeningPorts(table)).toEqual([80, 8080]);
  });

  it('ignores connections that are not listening', () => {
    expect(parseListeningPorts([HEADER, row(0, '00000000:1F90', '01')].join('\n'))).toEqual([]);
  });

  it('ignores listeners that only answer on loopback (the gateway cannot reach them)', () => {
    const table = [
      HEADER,
      row(0, '0100007F:1F91', '0A'), // 127.0.0.1:8081
      row(1, '00000000000000000000000001000000:1F92', '0A'), // ::1:8082
      row(2, '0000000000000000FFFF00000100007F:1F93', '0A'), // ::ffff:127.0.0.1:8083
    ].join('\n');
    expect(parseListeningPorts(table)).toEqual([]);
  });

  it('reads IPv6 wildcard listeners from the second table', () => {
    const table = [HEADER, row(0, '00000000000000000000000000000000:1F90', '0A')].join('\n');
    expect(parseListeningPorts(table)).toEqual([8080]);
  });

  it('never throws: a line it does not understand is skipped', () => {
    const table = [
      HEADER,
      'garbage',
      row(0, 'ZZZZ:1F90', '0A'),
      row(1, '00000000:1F90', '0A'),
    ].join('\n');
    expect(parseListeningPorts(table)).toEqual([8080]);
  });

  it('returns nothing for an empty or oversized output', () => {
    expect(parseListeningPorts('')).toEqual([]);
    expect(parseListeningPorts('x'.repeat(70_000))).toEqual([]);
  });
});
