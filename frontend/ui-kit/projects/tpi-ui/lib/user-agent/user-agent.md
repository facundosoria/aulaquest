# parseUserAgent

Función pura que convierte un string de user-agent en navegador, sistema operativo y clase de dispositivo. No hace I/O, nunca lee `navigator` y nunca lanza errores.

```ts
import { parseUserAgent } from '@2026-p4-fe/ui';

parseUserAgent(navigator.userAgent);
// { browser: { name: 'Chrome', version: '124.0.6367.60' },
//   os: { name: 'Windows', version: '10' },
//   device: { type: 'desktop' } }
```

## API

`parseUserAgent(ua: string | null | undefined): ParsedUserAgent`

| Campo         | Tipo                                                      | Notas                                                                                   |
| ------------- | --------------------------------------------------------- | --------------------------------------------------------------------------------------- |
| `browser`     | `{ name: string; version: string }`                       | `Edge`, `Opera`, `Samsung Internet`, `Firefox`, `Internet Explorer`, `Chrome`, `Safari` |
| `os`          | `{ name: string; version: string }`                       | `Windows`, `Windows Phone`, `iOS`, `Android`, `macOS`, `Chrome OS`, `Linux`             |
| `device.type` | `'desktop' \| 'mobile' \| 'tablet' \| 'bot' \| 'unknown'` | Los bots tienen prioridad sobre cualquier otra clase.                                   |

Una entrada vacía, `null`, que no sea string o no reconocida produce nombres y versiones `''` y tipo de dispositivo `'unknown'`.

## Límites

- Heurístico por naturaleza: el string UA lo controla el usuario y los navegadores lo están congelando.
- Windows 11 reporta `NT 10.0`, por lo que se informa como Windows `10`.
- iPadOS 13+ en modo escritorio se identifica como macOS y no se puede distinguir.
- Edge, Opera y Samsung Internet se evalúan antes que Chrome porque también contienen `Chrome/`.

## Límites conocidos

- La detección de bots busca la subcadena `bot` sin límites de palabra, por lo que un UA que la contenga por casualidad se clasifica como `bot`.
- iPadOS 13+ se identifica como `Macintosh`, así que se detecta como macOS de escritorio y no como tablet.
- No uses estos resultados para decisiones de seguridad ni de control de acceso.
