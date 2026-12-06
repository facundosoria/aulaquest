-- PER-02: item_audit es de solo insercion, para preservar la autoria y el historial.
-- DELETE y TRUNCATE ya los revoca V20261002154500 para todo el esquema; se repiten aca para que
-- la regla de esta tabla no dependa de esa revocacion general si algun dia se vuelve a otorgar.
-- El trigger prevent_mutation que citaba CONTRIBUTING.md nunca existio en ninguna migracion.
REVOKE UPDATE, DELETE, TRUNCATE ON teoricos.item_audit FROM "${app_user}";
