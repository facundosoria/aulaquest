# A11yPreferencesService

Guarda las preferencias de accesibilidad del usuario (texto amigable para dislexia, modo de visión de color, movimiento, escala de texto y densidad), las aplica a `<html>` y las persiste. Sin HTTP, seguro en renderizado del lado del servidor y con almacenamiento bloqueado.

```ts
import { A11yPreferencesService } from '@2026-p4-fe/ui';

private readonly a11y = inject(A11yPreferencesService);

this.a11y.update({ dyslexia: true, fontScale: 1.25 });
this.a11y.preferences(); // signal con las preferencias actuales
this.a11y.reducedMotion(); // ajuste del usuario o prefers-reduced-motion del sistema
this.a11y.reset();
```

El servicio es `providedIn: 'root'`; no hacen falta providers.

## Preferencias

| Clave       | Valores                                   | Default     | Aplicado a `<html>`                                               |
| ----------- | ----------------------------------------- | ----------- | ----------------------------------------------------------------- |
| `dyslexia`  | `boolean`                                 | `false`     | `data-a11y-dyslexia="true"`                                       |
| `vision`    | `'default' \| 'colorblind'`               | `'default'` | `data-vision="colorblind"` (la paleta existente, ver `vision.md`) |
| `motion`    | `'system' \| 'reduce'`                    | `'system'`  | `data-a11y-motion="reduce"`                                       |
| `fontScale` | número de `0.85` a `2`                    | `1`         | propiedad personalizada `--tpi-font-scale`                        |
| `density`   | `'compact' \| 'default' \| 'comfortable'` | `'default'` | `data-a11y-density="compact"` o `"comfortable"`                   |

Un valor en su default quita su atributo, así el kit se ve igual hasta que el usuario cambie algo. `motion: 'system'` sigue respetando el `prefers-reduced-motion` del sistema operativo; `'reduce'` lo fuerza. Los valores inválidos se ignoran y `fontScale` se acota al rango.

## Qué hace `kit.css` con ellas

- `--tpi-font-scale` escala el texto base y los tamaños en `rem`. Los tamaños fijos en `px` conservan su valor.
- `data-a11y-dyslexia` define los tokens `--tpi-dyslexia-font`, `--tpi-dyslexia-letter-spacing`, `--tpi-dyslexia-word-spacing` y `--tpi-dyslexia-line-height` en el texto del cuerpo y los controles de formulario. Sobrescribí los tokens para cambiar la pila de fuentes; el kit no carga ninguna web font.
- `data-a11y-motion="reduce"` aplica la misma regla que `prefers-reduced-motion: reduce` (el spinner sigue girando).
- `data-a11y-density` es solo un gancho: el kit todavía no cambia estilos con él, así que las apps pueden apuntarlo desde su propio CSS.

## Almacenamiento

Las preferencias se guardan como JSON bajo la clave `generic-ui-a11y`. El almacenamiento viene del token de inyección `A11Y_PREFERENCES_STORAGE`, que por defecto es `localStorage` protegido contra almacenamiento bloqueado o inexistente. Proveé otro `A11yPreferencesStorage` (`getItem`, `setItem`, `removeItem`) o `null` para cambiarlo o desactivarlo. Un almacenamiento que lance errores nunca rompe las preferencias: se siguen aplicando durante la sesión.

```ts
providers: [{ provide: A11Y_PREFERENCES_STORAGE, useValue: sessionStorage }];
```
