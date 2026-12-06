-- Las filas RULE_CHANGE eran el congelado de desbloqueos al cambiar una regla (HU-13 CA4 anterior).
-- Ya no se escriben ni dan acceso, y las que quedaban impedían anunciar NODE_UNLOCKED cuando el
-- alumno cumplía de verdad la regla nueva. Las filas PROGRESS y XP no se tocan.
DELETE FROM node_unlock WHERE origin = 'RULE_CHANGE';
