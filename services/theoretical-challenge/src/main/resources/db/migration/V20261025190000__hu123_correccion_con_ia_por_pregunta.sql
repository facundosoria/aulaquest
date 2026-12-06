-- V20261025190000: HU123 - "Corregir con IA" por pregunta abierta.
--
-- Hasta ahora HU91 pedia la sugerencia de correccion de una respuesta abierta solo si su pregunta venia del
-- generador de Tema 07 (D3), y un interruptor global (D18) habilitaba las cargadas a mano. Pasa a ser una decision
-- del profesor sobre cada pregunta: la marca vive en la version, junto con el enunciado y la clave, porque el
-- contenido compuesto la copia con ellos (HU50) y el barrido lee la de la version que vio el alumno.
--
-- La marca no entra en la clasificacion de una edicion (HU48): prender o apagar la sugerencia no cambia ninguna nota.

ALTER TABLE teoricos.item_versions
    ADD COLUMN ai_correction BOOLEAN NOT NULL DEFAULT FALSE;

-- Se conserva exactamente lo que pasaba hasta hoy: se pedia la sugerencia de las abiertas cuyo origen del generador
-- estaba completo (pedido, posicion y cohorte del pedido). Ese origen se lee del item del banco si el item es una copia
-- de contenido (HU50, source_item_id) y, si no, del item mismo, columna por columna, igual que ManualCorrectionRepository.
-- No se filtra la baja logica: es una lectura historica y el contenido compuesto sigue usando la version.
-- Las cargadas a mano quedan en FALSE: con D18 apagado nunca se les pidio sugerencia.
UPDATE teoricos.item_versions v
SET ai_correction = TRUE
FROM teoricos.items i
    LEFT JOIN teoricos.items bank ON bank.id = i.source_item_id
WHERE i.id = v.item_id
  AND v.type = 'OPEN_ANSWER'
  AND COALESCE(bank.origin_source, i.origin_source) = 'GENERATOR'
  AND COALESCE(bank.origin_generation_request_id, i.origin_generation_request_id) IS NOT NULL
  AND COALESCE(bank.origin_position, i.origin_position) IS NOT NULL
  AND COALESCE(bank.origin_course_cohort_id, i.origin_course_cohort_id) IS NOT NULL;

COMMENT ON COLUMN teoricos.item_versions.ai_correction IS
    'HU123: si se pide la sugerencia de correccion con IA de las respuestas a esta pregunta abierta; FALSE en los demas tipos.';
