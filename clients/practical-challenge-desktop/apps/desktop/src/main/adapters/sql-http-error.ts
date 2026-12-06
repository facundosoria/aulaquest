/** Una llamada SQL a Practical que no salió: el estado HTTP (0 si no hubo respuesta) y el `Retry-After`, si vino. */
export class SqlAttemptHttpError extends Error {
  constructor(
    readonly status: number,
    readonly retryAfterSeconds?: number,
  ) {
    super(status === 0 ? 'SQL service unavailable' : `SQL service returned HTTP ${String(status)}`);
  }
}
