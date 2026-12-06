/** One authenticated session owned by the signed-in user. */
export interface ActiveSession {
  id: string;
  device: string;
  browser: string;
  ipAddress: string | null;
  country: string | null;
  city: string | null;
  startedAt: string;
  lastUsedAt: string;
  current: boolean;
}
