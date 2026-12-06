import { API_METHODS, type ApiDiscovery, type ApiEndpoint, type ApiParameter } from '../shared/api';

/**
 * Rutas a probar, en orden: springdoc (Spring Boot), `AddOpenApi` (.NET) y Swagger clásico. El
 * controller puede agregar al final una ruta que el componente declare en el futuro.
 */
export const OPENAPI_CANDIDATES: readonly string[] = [
  '/v3/api-docs',
  '/openapi/v1.json',
  '/swagger/v1/swagger.json',
];

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

const asString = (value: unknown): string | undefined =>
  typeof value === 'string' ? value : undefined;

/** Ejemplo de body tolerante: usa `example`, el del schema o arma uno mínimo por propiedades. */
function exampleFromValue(value: unknown): string | undefined {
  if (value === undefined) return undefined;
  try {
    return JSON.stringify(value, null, 2);
  } catch {
    return undefined;
  }
}

/** Un ejemplo siempre como texto plano (los escalares numéricos no llevan comillas). */
function exampleText(value: unknown): string | undefined {
  if (value === undefined) return undefined;
  if (typeof value === 'string') return value;
  const serialized = exampleFromValue(value);
  if (serialized !== undefined) return serialized;
  if (typeof value === 'number' || typeof value === 'boolean' || typeof value === 'bigint')
    return String(value);
  return undefined;
}

function placeholderFor(schema: unknown): unknown {
  if (!isRecord(schema)) return undefined;
  if (schema.example !== undefined) return schema.example;
  switch (schema.type) {
    case 'string':
      return schema.format === 'date-time' ? '2026-01-01T00:00:00Z' : 'string';
    case 'integer':
    case 'number':
      return 0;
    case 'boolean':
      return false;
    case 'array':
      return [];
    case 'object': {
      const properties = schema.properties;
      if (!isRecord(properties)) return {};
      const result: Record<string, unknown> = {};
      for (const [name, child] of Object.entries(properties)) result[name] = placeholderFor(child);
      return result;
    }
    default:
      return undefined;
  }
}

function bodyExampleOf(operation: Record<string, unknown>): string | undefined {
  const requestBody = operation.requestBody;
  if (!isRecord(requestBody)) return undefined;
  const content = requestBody.content;
  if (!isRecord(content)) return undefined;
  const media =
    content['application/json'] ??
    Object.entries(content).find(([key]) => key.includes('json'))?.[1];
  if (!isRecord(media)) return undefined;
  if (media.example !== undefined) return exampleFromValue(media.example);
  const built = placeholderFor(media.schema);
  return built === undefined ? undefined : exampleFromValue(built);
}

function parametersOf(raw: unknown): ApiParameter[] {
  if (!Array.isArray(raw)) return [];
  const result: ApiParameter[] = [];
  for (const item of raw) {
    if (!isRecord(item)) continue;
    const name = asString(item.name);
    const location = asString(item.in);
    if (name === undefined || location === undefined) continue;
    if (location !== 'path' && location !== 'query' && location !== 'header') continue;
    const schema = isRecord(item.schema) ? item.schema : undefined;
    // Sólo ejemplos declarados: un valor inventado (0, 'string') daría respuestas engañosas.
    const example = exampleText(item.example) ?? exampleText(schema?.example);
    result.push({
      name,
      in: location,
      required: item.required === true,
      ...(example === undefined ? {} : { example }),
    });
  }
  return result;
}

/**
 * Parsea un documento OpenAPI 3.x de forma tolerante. Devuelve `undefined` cuando no es un
 * documento aprovechable; jamás tira excepción, ignora todo lo que no entiende ($ref, callbacks,
 * security, etc.).
 */
export function parseOpenApiDocument(doc: unknown): ApiEndpoint[] | undefined {
  try {
    if (!isRecord(doc)) return undefined;
    const paths = doc.paths;
    if (!isRecord(paths)) return undefined;
    const endpoints: ApiEndpoint[] = [];
    for (const [path, rawItem] of Object.entries(paths)) {
      if (!isRecord(rawItem)) continue;
      const common = parametersOf(rawItem.parameters);
      for (const method of API_METHODS) {
        const operation = rawItem[method.toLowerCase()];
        if (!isRecord(operation)) continue;
        const tags = Array.isArray(operation.tags)
          ? operation.tags.filter((tag): tag is string => typeof tag === 'string')
          : [];
        const tag = tags[0] ?? path.split('/').filter(Boolean)[0] ?? 'general';
        const bodyExample = bodyExampleOf(operation);
        endpoints.push({
          method,
          path,
          summary: asString(operation.summary) ?? asString(operation.operationId) ?? '',
          tag,
          parameters: [...common, ...parametersOf(operation.parameters)],
          ...(bodyExample === undefined ? {} : { bodyExample }),
        });
      }
    }
    return endpoints;
  } catch {
    return undefined;
  }
}

/**
 * Prueba las rutas y devuelve el primer documento aprovechable. El orden es: primero las que el
 * componente declara (`declared`, su `api.openapi_path`), después las conocidas y por último las extra.
 * Una ruta repetida se prueba una sola vez. Sin rutas declaradas el orden es el de siempre.
 */
export async function discoverEndpoints(
  fetchDoc: (path: string) => Promise<string | undefined>,
  extraCandidates: readonly string[] = [],
  declared: readonly string[] = [],
): Promise<ApiDiscovery> {
  const order = [...new Set([...declared, ...OPENAPI_CANDIDATES, ...extraCandidates])];
  for (const path of order) {
    try {
      const text = await fetchDoc(path);
      if (text === undefined) continue;
      const endpoints = parseOpenApiDocument(JSON.parse(text) as unknown);
      if (endpoints !== undefined) return { kind: 'document', source: path, endpoints };
    } catch {
      /* Documento inválido o irrecuperable: se sigue con la siguiente ruta. */
    }
  }
  return { kind: 'none' };
}
