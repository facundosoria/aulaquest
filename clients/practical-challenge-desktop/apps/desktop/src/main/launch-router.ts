import {
  LAUNCH_SCHEME,
  VM_LAUNCH_SCHEME,
  isAuthoringLaunchUri,
  isReviewLaunchUri,
  parseAuthoringLaunchUri,
  parseReviewLaunchUri,
} from '@tpi/contracts';

/**
 * `tpi-assessment-vm://open`: abre la app y nada más. La página lo usa para abrir la app sin
 * código (la vinculación se hace escribiendo el código en la app) y para volver a abrirla con la
 * sesión guardada. No lleva datos: cualquier parámetro, ruta o fragmento lo descarta.
 */
const OPEN_LAUNCH_URI = new RegExp(`^(?:${LAUNCH_SCHEME}|${VM_LAUNCH_SCHEME})://open/?$`, 'i');

export interface LaunchHandlers {
  /** Cualquier link que no es de autoría ni de revisión: lo decide el parser estricto del pairing. */
  readonly pair: (uri: string) => void;
  /** Un link `tpi-assessment://author?code=<code>` válido: arranca el launch de autoría. */
  readonly author: (code: string) => void;
  /** Un link de autoría mal formado: no se canjea nada. */
  readonly invalidAuthor: () => void;
  /** Un link `tpi-assessment://review?code=<code>` válido: arranca el modo revisor. */
  readonly review: (code: string, ticket?: string) => void;
  /** Un link de revisión mal formado: no se canjea nada. */
  readonly invalidReview: () => void;
  /** El link `open`: solo trae la app al frente, sin tocar la sesión. */
  readonly open: () => void;
}

/**
 * Reparte un `tpi-assessment://` entre el flujo del alumno (`pair`), el del profesor (`author`) y
 * el del revisor (`review`) por su host. Nada del link se abre ni se ejecuta: solo se extrae el
 * código, con el mismo estilo de parser estricto que el `pair`.
 *
 * TODO: el gating por rol (ocultar la vista a alumnos / rutear según el rol del deep link) es
 * Etapa 2; hoy cualquiera que tenga un link `author` o `review` válido entra.
 */
export function routeLaunchUri(uri: string, handlers: LaunchHandlers): void {
  if (OPEN_LAUNCH_URI.test(uri)) {
    handlers.open();
    return;
  }
  if (isReviewLaunchUri(uri)) {
    const parsed = parseReviewLaunchUri(uri);
    if (parsed.ok) {
      handlers.review(parsed.value.code, parsed.value.ticket);
    } else {
      handlers.invalidReview();
    }
    return;
  }
  if (!isAuthoringLaunchUri(uri)) {
    handlers.pair(uri);
    return;
  }
  const parsed = parseAuthoringLaunchUri(uri);
  if (parsed.ok) {
    handlers.author(parsed.value.code);
  } else {
    handlers.invalidAuthor();
  }
}
