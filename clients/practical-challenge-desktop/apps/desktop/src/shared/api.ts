/**
 * Tipos de la pestaña "API", compartidos por el controller (main), el preload confiable del shell y
 * el renderer. El renderer sólo describe un request en términos relativos (método, ruta, query,
 * headers y body): jamás envía host, puerto, esquema, contenedor ni red. El destino permitido lo
 * deriva main de la asociación activa.
 */

export const API_METHODS = ['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS'] as const;
export type ApiMethod = (typeof API_METHODS)[number];

/**
 * Estado de la API del alumno. `no-server`: su programa todavía no escucha en ningún puerto;
 * `waiting-backend`: el stack declara el puerto y todavía no responde; `connecting`: hay un
 * listener y falta que la ruta lo alcance; `ready`: responde.
 */
export type ApiReadiness =
  'idle' | 'no-server' | 'waiting-backend' | 'connecting' | 'ready' | 'error';

/** Lenguaje de un componente, para el ejemplo mínimo y la etiqueta que ve el alumno. */
export type ApiLanguage = 'java' | 'csharp' | 'node';

/** Qué es un destino: un backend (se le pega) o un front (se muestra, sin API propia). */
export type ApiTargetRole = 'backend' | 'frontend';

/**
 * Un componente del desafío tal como lo ve el alumno. `id` es el alias del componente; `name` es el nombre
 * legible (el del contrato o, si no llegó, el id). El renderer nunca recibe host ni contenedor: sólo esto.
 */
export interface ApiTarget {
  readonly id: string;
  readonly name: string;
  readonly role: ApiTargetRole;
  readonly language?: ApiLanguage;
  readonly framework?: string;
  /** Estado de ese componente; un front queda siempre en `idle`. */
  readonly state: ApiReadiness;
  /** Un front no es destino: se muestra deshabilitado con el motivo. */
  readonly selectable: boolean;
  readonly disabledReason?: 'no-api';
  /** Puerto declarado por el stack, si lo hay (sólo para mostrarlo). */
  readonly port?: number;
}

/** Un puerto en el que escucha el programa del alumno. `id` es opaco: es lo único que se devuelve. */
export interface ApiListenerChoice {
  readonly id: string;
  readonly port: number;
}

/** Un par nombre/value para query strings y headers; nunca sale del origen del alumno. */
export interface ApiPair {
  readonly name: string;
  readonly value: string;
}

export interface ApiParameter {
  readonly name: string;
  readonly in: 'path' | 'query' | 'header';
  readonly required: boolean;
  readonly example?: string;
}

/** De dónde sale un endpoint: del código del alumno, de su API publicada (OpenAPI) o de ambos. */
export type ApiEndpointSource = 'code' | 'openapi' | 'both';

/** Dónde declara el alumno un endpoint: archivo (relativo al proyecto) y línea. */
export interface ApiEndpointLocation {
  readonly file: string;
  readonly line: number;
}

/** Una operación de un documento OpenAPI 3.x, del código del alumno, o de los dos fusionados. */
export interface ApiEndpoint {
  readonly method: ApiMethod;
  readonly path: string;
  readonly summary: string;
  readonly tag: string;
  readonly parameters: readonly ApiParameter[];
  readonly bodyExample?: string;
  /** Ausente equivale a `openapi`: es lo que produce el parser del documento. */
  readonly source?: ApiEndpointSource;
  readonly location?: ApiEndpointLocation;
  /** El código no compara el método HTTP: acepta cualquiera y `method` es sólo el sugerido. */
  readonly anyMethod?: boolean;
  /** Está en el código pero no en el OpenAPI de un backend que corre: hay que reiniciarlo. */
  readonly needsRestart?: boolean;
  /** Alguna parte de la ruta no se pudo resolver del código (`/students/*`). */
  readonly partial?: boolean;
  /** Componente al que pertenece (alias). Con un solo backend se omite. */
  readonly component?: string;
}

/**
 * Resultado del discovery: el documento OpenAPI (fusionado con el código si lo hay), sólo el código
 * del alumno, o ninguno (la UI pasa a modo manual). `skipped`: archivos que el escáner no pudo leer.
 */
export type ApiDiscovery =
  | {
      readonly kind: 'document';
      readonly source: string;
      readonly endpoints: readonly ApiEndpoint[];
      readonly skipped?: number;
    }
  | {
      readonly kind: 'code';
      readonly endpoints: readonly ApiEndpoint[];
      readonly skipped?: number;
    }
  | { readonly kind: 'none' };

/** Lo único que el renderer puede enviar. Se valida de nuevo, estrictamente, en main. */
export interface ApiRequest {
  /** Alias del componente al que va; ausente significa el destino elegido. Main lo valida. */
  readonly target?: string;
  readonly method: ApiMethod;
  /** Ruta relativa que empieza con `/`; jamás una URL absoluta ni un esquema. */
  readonly path: string;
  readonly query: readonly ApiPair[];
  readonly headers: readonly ApiPair[];
  /** Texto JSON; puede estar vacío. La política lo limita a 1 MiB. */
  readonly body: string;
}

/** Lo que produjo un request, como datos (nunca tira excepción a través de IPC). */
export interface ApiResponse {
  readonly ok: boolean;
  readonly status: number;
  readonly statusText: string;
  readonly elapsedMs: number;
  readonly headers: readonly ApiPair[];
  readonly body: string;
  readonly truncated: boolean;
  /** Código de falla de política o transporte; ausente cuando se recibió una respuesta HTTP. */
  readonly error?: string;
}

export interface ApiStatus {
  /** Estado del destino elegido (o `idle` si todavía no hay uno). */
  readonly state: ApiReadiness;
  /** El desafío tiene al menos un backend con API (Java, C# o Node): se ofrece la pestaña. */
  readonly available: boolean;
  /** Todos los componentes del desafío, en el orden de la composición. */
  readonly targets: readonly ApiTarget[];
  /** Alias del destino elegido; ausente si hay varios backends y el alumno todavía no eligió. */
  readonly selected?: string;
  /** Varios listeners del destino elegido y ninguno elegido: no se conecta hasta que el alumno elija uno. */
  readonly choices?: readonly ApiListenerChoice[];
  /** Clave opaca del intento: el renderer guarda sus colecciones bajo ella y nunca ve el id real. */
  readonly scope?: string;
}

/** El estado completo que renderiza la pestaña, empujado desde main al shell. */
export interface ApiState {
  readonly status: ApiStatus;
  readonly discovery: ApiDiscovery;
}

/** La superficie estrecha que el shell confiable expone a main para los canales api. */
export interface ApiShellHandlers {
  status(): Promise<ApiStatus>;
  endpoints(): Promise<ApiDiscovery>;
  /** `request` es entrada IPC no confiable; el controller la valida con la política. */
  send(request: unknown): Promise<ApiResponse>;
  cancel(): Promise<void>;
  /** `id` es entrada IPC no confiable: sólo vale si es uno de los listeners ofrecidos. */
  choose(id: unknown): Promise<void>;
  /** `id` es entrada IPC no confiable: sólo vale si es un backend del desafío. */
  select(id: unknown): Promise<void>;
}

/** Canales IPC nuevos y estrechos de la pestaña API, con la validación de sender del shell. */
export const API_CHANNELS = {
  status: 'api:status',
  endpoints: 'api:endpoints',
  send: 'api:send',
  cancel: 'api:cancel',
  choose: 'api:choose',
  select: 'api:select',
  state: 'api:state',
} as const;

/** Valores por defecto cuando no hay controller (sabor web o antes de asociar una sesión). */
export const idleApiStatus = (): ApiStatus => ({ state: 'idle', available: false, targets: [] });
export const noDocumentDiscovery = (): ApiDiscovery => ({ kind: 'none' });
export const refusedApiResponse = (error: string): ApiResponse => ({
  ok: false,
  status: 0,
  statusText: '',
  elapsedMs: 0,
  headers: [],
  body: '',
  truncated: false,
  error,
});
