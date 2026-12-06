import { Routes } from '@angular/router';

/**
 * The page a student lands on after scanning the projected QR. It lives outside the cohort layout
 * and outside the authenticated shell: the scan must work before the student has a session, and
 * the page itself sends them to login and back.
 */
export const ATTENDANCE_SCAN_ROUTES: Routes = [
  {
    path: 'scan',
    loadComponent: () =>
      import('./pages/attendance/attendance-scan-page/attendance-scan-page.component').then(
        m => m.AttendanceScanPageComponent,
      ),
  },
  // Exit QR classes: the student shows their pass with their own session, and the phone the
  // professor enabled scans it. Both open from a phone camera, like the scan page.
  {
    path: 'exit/:classId',
    loadComponent: () =>
      import('./pages/attendance/attendance-exit-pass-page/attendance-exit-pass-page.component').then(
        m => m.AttendanceExitPassPageComponent,
      ),
  },
  {
    path: 'scanner',
    loadComponent: () =>
      import('./pages/attendance/attendance-exit-scanner-page/attendance-exit-scanner-page.component').then(
        m => m.AttendanceExitScannerPageComponent,
      ),
  },
];
