/** One successful login. `country`/`city` are null until the IP could be located. */
export interface AccessHistoryEntry {
  loggedInAt: string;
  /**
   * Raw IP address sent by users-service.
   * @deprecated Hidden from frontend views for student privacy; scheduled for removal in users-service.
   */
  ipAddress?: string;
  userAgent: string | null;
  country: string | null;
  city: string | null;
}

/** Zero-based page of the caller's logins, newest first (users-service). */
export interface AccessHistoryPage {
  content: AccessHistoryEntry[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  /**
   * Days a login is kept before users-service purges it (users.login-history.retention). An older
   * users-service leaves it out, and then the screen simply does not state a retention.
   */
  retentionDays?: number;
}
