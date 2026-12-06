-- V42__sys06_institutional_domains_array.sql
-- Evoluciona SYS-06 (institutional_domain) a tipo JSON con un array de dominios institucionales autorizados.
-- Permite registrar múltiples dominios (ej. ["institucion.edu", "frc.utn.edu.ar", "gmail.com"]).

UPDATE administration.system_setting
SET value_type = 'JSON',
    value = '["institucion.edu"]'
WHERE setting_key = 'SYS-06';
