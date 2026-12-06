import {
  attendanceExitPassPath,
  attendanceExitScannerPath,
  exitPassScanUrl,
  exitScannerPairingUrl,
  readScannedPass,
  readScannerFragment,
} from './attendance-exit.models';

describe('attendance exit models', () => {
  it('builds the pages inside the organization', () => {
    expect(attendanceExitPassPath('utn frc', 'class-1')).toBe(
      '/o/utn%20frc/attendance/exit/class-1',
    );
    expect(attendanceExitScannerPath('utn')).toBe('/o/utn/attendance/scanner');
  });

  it('puts the class and the secret in the fragment of the links', () => {
    expect(exitScannerPairingUrl('https://tpi.example', 'utn', 'class-1', 'code1')).toBe(
      'https://tpi.example/o/utn/attendance/scanner#c=class-1&k=code1',
    );
    expect(exitPassScanUrl('https://tpi.example', 'utn', 'class-1', 'pass1')).toBe(
      'https://tpi.example/o/utn/attendance/scanner#c=class-1&p=pass1',
    );
  });

  it('tells a pairing code from a pass in the fragment', () => {
    expect(readScannerFragment('#c=class-1&k=code1')).toEqual({
      kind: 'pairing',
      classId: 'class-1',
      code: 'code1',
    });
    expect(readScannerFragment('c=class-1&p=pass1')).toEqual({
      kind: 'pass',
      classId: 'class-1',
      pass: 'pass1',
    });
    expect(readScannerFragment('')).toBeNull();
    expect(readScannerFragment('#c=class-1')).toBeNull();
    expect(readScannerFragment('#p=pass1')).toBeNull();
  });

  it('reads a pass only from the link of a student pass', () => {
    expect(
      readScannedPass('https://tpi.example/o/utn/attendance/scanner#c=class-1&p=pass1'),
    ).toEqual({ classId: 'class-1', pass: 'pass1' });
    expect(
      readScannedPass('https://tpi.example/o/utn/attendance/scanner#c=class-1&k=code1'),
    ).toBeNull();
    expect(readScannedPass('https://tpi.example/o/utn/attendance/scan#c=class-1&t=abc')).toBeNull();
    expect(readScannedPass('not a link')).toBeNull();
  });
});
