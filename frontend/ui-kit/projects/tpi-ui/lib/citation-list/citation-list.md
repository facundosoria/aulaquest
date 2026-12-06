# generic-citation-list

Componente estándar para desplegar fuentes y citas bibliográficas/documentales que respaldan respuestas de agentes de IA, contenido teórico o auditorías. Soporta modos de presentación en popover flotante, acordeón integrado y chips interactivos.

## Cuándo usarlo

- Respuestas del tutor de IA en canales de chat o foros comunitarios.
- Desglose de referencias bibliográficas, diapositivas y repositorios de código.

## API

| Input       | Tipo                                     | Default                 | Descripción                           |
| ----------- | ---------------------------------------- | ----------------------- | ------------------------------------- |
| `citations` | `readonly GenericCitation[]` (requerido) | —                       | Lista de citas / fuentes consultadas. |
| `label`     | `string`                                 | `'Fuentes consultadas'` | Etiqueta del botón disparador.        |
| `mode`      | `'popover' \| 'accordion' \| 'chips'`    | `'popover'`             | Modo de visualización.                |

| Output          | Tipo              | Descripción                               |
| --------------- | ----------------- | ----------------------------------------- |
| `citationClick` | `GenericCitation` | Emite la cita seleccionada al hacer clic. |

### Modelo `GenericCitation`

```typescript
export interface GenericCitation {
  readonly id: string;
  readonly title: string;
  readonly excerpt?: string;
  readonly url?: string;
  readonly documentType?: 'pdf' | 'repo' | 'slide' | 'web' | 'text';
  readonly pageNumber?: number;
}
```

## Uso

```html
<generic-citation-list [citations]="sources" mode="popover" (citationClick)="openSource($event)" />

<generic-citation-list [citations]="sources" mode="chips" />
```
