import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { skipErrorToast } from '../../../../core/http/http-context-tokens';

import {
  AttendanceExitPass,
  AttendanceExitPassOwner,
  AttendanceExitProgress,
  AttendanceExitScanner,
  AttendanceExitScannerPairing,
  AttendanceExitScannerSession,
} from './attendance-exit.models';

/**
 * Skips the global toast, like the rest of the attendance module: each exit screen says the failure
 * itself (a toast of the page, the state of the pass or of the scanner). A new context per request:
 * the interceptor writes to it.
 */
function quiet(): HttpContext {
  return skipErrorToast();
}

/** Data-access boundary of the exit QR classes. */
@Injectable({ providedIn: 'root' })
export class AttendanceExitService {
  private readonly http = inject(HttpGenericService);

  /** Student: creates their pass, or returns the one they have. */
  issuePass(classId: string): Observable<AttendanceExitPass> {
    return this.http.post<AttendanceExitPass, Record<string, never>>(
      `${this.classUrl(classId)}/exit-pass`,
      {},
      { context: quiet() },
    );
  }

  /** Student: the pass they already have, to follow whether it was scanned. */
  currentPass(classId: string): Observable<AttendanceExitPass> {
    return this.http.get<AttendanceExitPass>(`${this.classUrl(classId)}/exit-pass`, {
      context: quiet(),
    });
  }

  /** Professor: students with a pass, how many already left and who is still inside. */
  progress(classId: string): Observable<AttendanceExitProgress> {
    return this.http.get<AttendanceExitProgress>(`${this.classUrl(classId)}/exit-passes`, {
      context: quiet(),
    });
  }

  /** Professor: phones of the class with their state. */
  scanners(classId: string): Observable<AttendanceExitScanner[]> {
    return this.http.get<AttendanceExitScanner[]>(`${this.classUrl(classId)}/exit-scanners`, {
      context: quiet(),
    });
  }

  /** Professor: a single-use code that enables one more phone. */
  enableScanner(classId: string): Observable<AttendanceExitScannerPairing> {
    return this.http.post<AttendanceExitScannerPairing, Record<string, never>>(
      `${this.classUrl(classId)}/exit-scanners`,
      {},
      { context: quiet() },
    );
  }

  /** Professor: removes a phone. */
  revokeScanner(classId: string, scannerId: string): Observable<void> {
    return this.http.delete<void>(
      `${this.classUrl(classId)}/exit-scanners/${encodeURIComponent(scannerId)}`,
      { context: quiet() },
    );
  }

  /** Phone: enables itself with the code the professor showed; the server sets its cookie. */
  pairScanner(classId: string, code: string): Observable<AttendanceExitScannerSession> {
    return this.http.post<AttendanceExitScannerSession, { classId: string; code: string }>(
      '/course/public/attendance/exit-scanner-pairings',
      { classId, code },
      { context: quiet() },
    );
  }

  /** Phone: the class it scans for; fails with SCANNER_NOT_ENABLED when it is not enabled. */
  currentScanner(): Observable<AttendanceExitScannerSession> {
    return this.http.get<AttendanceExitScannerSession>('/course/public/attendance/exit-scanner', {
      context: quiet(),
    });
  }

  /** Phone: who owns a scanned pass. It registers nothing. */
  passOwner(pass: string): Observable<AttendanceExitPassOwner> {
    return this.http.get<AttendanceExitPassOwner>(this.passUrl(pass), { context: quiet() });
  }

  /** Phone: sets the owner of a scanned pass present. Scanning it again changes nothing. */
  redeem(pass: string): Observable<AttendanceExitPassOwner> {
    return this.http.post<AttendanceExitPassOwner, Record<string, never>>(
      `${this.passUrl(pass)}/redemption`,
      {},
      { context: quiet() },
    );
  }

  private classUrl(classId: string): string {
    return `/course/attendance/classes/${encodeURIComponent(classId)}`;
  }

  private passUrl(pass: string): string {
    return `/course/public/attendance/exit-scanner/passes/${encodeURIComponent(pass)}`;
  }
}
