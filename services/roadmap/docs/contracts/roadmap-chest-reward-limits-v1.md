# Límites del premio del cofre

Versión: 1.0 — 2026-11-20. Roadmap #493; Accounting #539 (COIN-07).

## Configuración docente

`reward_coins` admite enteros entre **1 y 100000**, inclusive. Un valor nulo,
cero, negativo o superior al máximo devuelve HTTP 400 mediante la validación
del request y no modifica la configuración guardada. Aplica también cuando
`enabled=false`: desactivar no permite guardar un premio inválido.

Se elige el máximo fijo permitido en la issue, sin agregar flags ni parámetros.
Coincide con el valor predeterminado de `app.coins.chest-reward.max-amount` de
Accounting. Si plataforma reduce ese límite, debe coordinarse el ajuste de
Roadmap; Accounting conserva la autoridad final sobre el crédito. Este cambio
no modifica configuraciones históricas ni recorta premios ya ganados.

## Liquidación e idempotencia

| Respuesta de Accounting | Resultado en Roadmap |
| --- | --- |
| 400 `ACCOUNTING_CHEST_REWARD_AMOUNT_TOO_LARGE` | Rechazo definitivo; premio `FAILED`, sin reintento automático. |
| 422 `ACCOUNTING_CHEST_REWARD_BALANCE_OVERFLOW` | Premio `PENDING`; el job existente vuelve a intentar con el mismo `attempt_id` y monto. |
| 200 `ALREADY_APPLIED` | Éxito; se conserva el recibo del crédito original. |

El desborde sigue pendiente porque gastar monedas puede liberar capacidad.
El saldo máximo de Accounting es 9.999.999.999,99. Roadmap no lee ni modifica
ese saldo para decidir el premio y no crea otro intento para reintentar.
Accounting verifica créditos ya aplicados antes de evaluar los límites: bajar
el máximo no invalida la respuesta idempotente de un premio acreditado.
Los nuevos errores no escriben movimientos ni consumen la clave del intento.

La clasificación HTTP existente ya implementa estas decisiones; se agregan
regresiones para impedir que estos errores se clasifiquen al revés.

## Comprobación

- Validación del DTO: mínimo, máximo, valores adyacentes, entero máximo y nulo.
- Controller: extremos válidos y rechazo sin alterar monto ni habilitación.
- Cliente Accounting: monto excesivo definitivo; desborde recuperable seguido
  por `APPLIED` o `ALREADY_APPLIED` con idéntico intento y monto.
- La integración real con Accounting queda pendiente hasta comprobar el
  despliegue de su cambio. Las respuestas simuladas no prueban ese despliegue.
