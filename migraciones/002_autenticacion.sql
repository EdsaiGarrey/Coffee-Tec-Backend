-- Instala el esquema que ya utiliza la autenticación de Coffee Tec.
-- En instalaciones existentes conserva sesiones e intentos.
BEGIN;

CREATE TABLE IF NOT EXISTS public.sesion_auth (
    id_usuario bigint NOT NULL REFERENCES public.usuario(id_usuario) ON DELETE CASCADE,
    token_hash varchar(64) PRIMARY KEY,
    fecha_expiracion timestamptz NOT NULL,
    fecha_revocacion timestamptz
);
CREATE INDEX IF NOT EXISTS ix_sesion_auth_usuario ON public.sesion_auth (id_usuario);

CREATE TABLE IF NOT EXISTS public.auth_intentos (
    clave_hash varchar(64) PRIMARY KEY,
    intentos integer NOT NULL DEFAULT 0,
    ventana_inicio timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    bloqueado_hasta timestamptz,
    fecha_actualizacion timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS public.auth_intentos_ip (
    clave_hash varchar(64) PRIMARY KEY,
    intentos integer NOT NULL DEFAULT 0,
    ventana_inicio timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    bloqueado_hasta timestamptz,
    fecha_actualizacion timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMIT;
