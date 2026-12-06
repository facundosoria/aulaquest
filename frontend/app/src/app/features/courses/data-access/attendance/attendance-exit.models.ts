import { AttendanceClassStatus, AttendanceRosterStudent } from './attendance.models';

/** Seconds between two polls of the exit progress, the phones and the pass of the student. */
export const ATTENDANCE_EXIT_POLL_SECONDS = 4;

/** Exit pass the phone of the logged-in student shows as a QR. */
export interface AttendanceExitPass {
  classId: string;
  /** ISO date, `YYYY-MM-DD`. */
  classDate: string;
  label?: string | null;
  classStatus: AttendanceClassStatus;
  /** Value the scanning phone reads; it identifies the pass. */
  pass: string;
  /** Whether the student is present in the class. */
  registered: boolean;
}

/** How the exit of a class is going. */
export interface AttendanceExitProgress {
  /** Students who asked for their exit pass. */
  issued: number;
  /** Passes already scanned. */
  redeemed: number;
  /** Students with a pass nobody scanned yet. */
  pending: AttendanceRosterStudent[];
}

/** State of a phone enabled to scan exit passes. */
export type AttendanceExitScannerStatus = 'PENDING' | 'ENABLED' | 'EXPIRED' | 'REVOKED';

/** A phone of the class, as the professor sees it. */
export interface AttendanceExitScanner {
  id: string;
  /** Order of the phone in the class: "Celular 1", "Celular 2"... */
  number: number;
  status: AttendanceExitScannerStatus;
}

/** A phone waiting to be enabled, with the single-use code only the professor sees. */
export interface AttendanceExitScannerPairing {
  scanner: AttendanceExitScanner;
  pairingCode: string;
  expiresInSeconds: number;
}

/** The class an enabled phone scans for. */
export interface AttendanceExitScannerSession {
  classId: string;
  /** ISO date, `YYYY-MM-DD`. */
  classDate: string;
  label?: string | null;
  classStatus: AttendanceClassStatus;
  /** Order of this phone in the class. */
  number: number;
}

/** Student a scanned pass belongs to, with what the professor compares with the person. */
export interface AttendanceExitPassOwner {
  studentId: string;
  fullName?: string | null;
  studentNumber?: string | null;
  /** Temporary address of the profile photo; absent when the student has none. */
  avatarUrl?: string | null;
  /** Whether the student is present in the class. */
  registered: boolean;
}

/** Page where the student shows their exit pass: `/o/<slug>/attendance/exit/<classId>`. */
export function attendanceExitPassPath(slug: string, classId: string): string {
  return `/o/${encodeURIComponent(slug)}/attendance/exit/${encodeURIComponent(classId)}`;
}

/** Page of the phone that scans exit passes: `/o/<slug>/attendance/scanner`. */
export function attendanceExitScannerPath(slug: string): string {
  return `/o/${encodeURIComponent(slug)}/attendance/scanner`;
}

/**
 * Link of the code that enables a phone. Only the professor sees it, on their own screen. The
 * class and the code travel in the fragment, so they are neither logged nor sent in a request.
 */
export function exitScannerPairingUrl(
  origin: string,
  slug: string,
  classId: string,
  code: string,
): string {
  return `${origin}${attendanceExitScannerPath(slug)}#c=${encodeURIComponent(classId)}&k=${encodeURIComponent(code)}`;
}

/**
 * Link the QR of the student carries. It opens the scanner page, so a phone camera that reads it
 * outside the app lands on the same screen as the in-app reader.
 */
export function exitPassScanUrl(
  origin: string,
  slug: string,
  classId: string,
  pass: string,
): string {
  return `${origin}${attendanceExitScannerPath(slug)}#c=${encodeURIComponent(classId)}&p=${encodeURIComponent(pass)}`;
}

/** What the fragment of the scanner page carries: a code that enables the phone, or a pass. */
export type ScannerFragment =
  | { kind: 'pairing'; classId: string; code: string }
  | { kind: 'pass'; classId: string; pass: string };

/** Reads the fragment of the scanner page, or of a scanned link. */
export function readScannerFragment(hash: string): ScannerFragment | null {
  const params = new URLSearchParams(hash.startsWith('#') ? hash.slice(1) : hash);
  const classId = params.get('c');
  if (!classId) return null;
  const code = params.get('k');
  if (code) return { kind: 'pairing', classId, code };
  const pass = params.get('p');
  return pass ? { kind: 'pass', classId, pass } : null;
}

/**
 * Reads the pass from the text of a scanned QR: the link of a student pass. Anything else (a link
 * of another page, the code of a phone) is not a pass.
 */
export function readScannedPass(text: string): { classId: string; pass: string } | null {
  let url: URL;
  try {
    url = new URL(text);
  } catch {
    return null;
  }
  if (!url.pathname.endsWith('/attendance/scanner')) return null;
  const fragment = readScannerFragment(url.hash);
  return fragment?.kind === 'pass' ? { classId: fragment.classId, pass: fragment.pass } : null;
}
