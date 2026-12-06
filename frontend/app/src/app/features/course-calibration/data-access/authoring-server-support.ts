/**
 * Parts of the calibration flow whose screens exist but whose backend does not yet
 * (`TPI/CALIBRACION/PENDIENTES-BACKEND-CALIBRACION.md`). While a flag is `false` the action shows
 * "Todavía no disponible" instead of calling an endpoint that is not in the contract. Turn a flag
 * on in the same PR that adds the client call for its endpoint.
 */
export const AUTHORING_SERVER_SUPPORT = {
  /** P1: `origin: MANUAL` in `POST rubric-authoring/confirmations` ("Armar a mano"). */
  manual: true,
  /** P2: `base_rubric_version_id` in the confirmation ("Desde una rúbrica que ya existe"). */
  nextVersion: true,
  /** P3: confirming only new test cases for a published rubric ("Casos de prueba nuevos"). */
  newCases: true,
} as const;

export type AuthoringServerFeature = keyof typeof AUTHORING_SERVER_SUPPORT;
