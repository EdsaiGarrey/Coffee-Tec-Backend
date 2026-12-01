-- Ejecutar una vez con la aplicación antigua detenida o en ventana de mantenimiento.
-- Ejecutar con psql -v ON_ERROR_STOP=1. Una incompatibilidad revierte la migración.
BEGIN;
SET LOCAL lock_timeout = '10s';

CREATE TABLE public.turno_caja (
    id_turno bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    id_caja bigint NOT NULL REFERENCES public.caja(id_caja),
    id_usuario_apertura bigint NOT NULL REFERENCES public.usuario(id_usuario),
    id_usuario_cierre bigint REFERENCES public.usuario(id_usuario),
    fecha_apertura timestamptz NOT NULL DEFAULT clock_timestamp(),
    fecha_cierre timestamptz,
    saldo_inicial numeric(14,2) NOT NULL CHECK (saldo_inicial >= 0),
    saldo_esperado numeric(14,2),
    saldo_contado numeric(14,2) CHECK (saldo_contado >= 0),
    CHECK (fecha_cierre IS NULL OR fecha_cierre >= fecha_apertura),
    UNIQUE (id_turno, id_caja)
);

-- Una caja física por turno abierto y un turno abierto por operador.
CREATE UNIQUE INDEX uq_turno_caja_abierto ON public.turno_caja (id_caja) WHERE fecha_cierre IS NULL;
CREATE UNIQUE INDEX uq_turno_usuario_abierto ON public.turno_caja (id_usuario_apertura) WHERE fecha_cierre IS NULL;
CREATE INDEX ix_turno_usuario_historial ON public.turno_caja (id_usuario_apertura, id_turno DESC);

ALTER TABLE public.pedido ADD COLUMN id_turno bigint REFERENCES public.turno_caja(id_turno);
ALTER TABLE public.venta ADD COLUMN id_turno bigint REFERENCES public.turno_caja(id_turno),
    ADD COLUMN efectivo_recibido numeric(14,2) CHECK (efectivo_recibido >= 0);
ALTER TABLE public.detalle_venta ADD COLUMN categoria_registrada varchar(40);
ALTER TABLE public.movimiento_caja ADD COLUMN id_turno bigint;
ALTER TABLE public.movimiento_caja ADD CONSTRAINT fk_movimiento_caja_turno
    FOREIGN KEY (id_turno, id_caja) REFERENCES public.turno_caja(id_turno, id_caja);
ALTER TABLE public.movimiento_inventario ADD COLUMN id_venta bigint REFERENCES public.venta(id_venta),
    ADD COLUMN stock_anterior numeric(14,3), ADD COLUMN stock_posterior numeric(14,3);

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM public.caja WHERE estado = 'abierta'
            AND (id_usuario_apertura IS NULL OR fecha_apertura IS NULL)) THEN
        RAISE EXCEPTION 'Hay cajas abiertas sin operador o fecha de apertura. Reconcilie antes de migrar.';
    END IF;
    IF EXISTS (SELECT 1 FROM public.caja WHERE estado = 'abierta'
            GROUP BY id_usuario_apertura HAVING count(*) > 1) THEN
        RAISE EXCEPTION 'Hay operadores con varias cajas abiertas. Reconcilie antes de migrar.';
    END IF;
END;
$$;

-- La tabla anterior guardaba solamente la última apertura de cada caja.
INSERT INTO public.turno_caja (id_caja, id_usuario_apertura, id_usuario_cierre,
    fecha_apertura, fecha_cierre, saldo_inicial, saldo_contado)
SELECT id_caja, id_usuario_apertura, CASE WHEN estado = 'cerrada' THEN id_usuario_cierre END,
    fecha_apertura, CASE WHEN estado = 'cerrada' THEN fecha_cierre END, saldo_inicial,
    CASE WHEN estado = 'cerrada' THEN saldo_final END
FROM public.caja
WHERE id_usuario_apertura IS NOT NULL AND fecha_apertura IS NOT NULL
    AND (estado = 'abierta' OR fecha_cierre IS NOT NULL);

UPDATE public.movimiento_caja m SET id_turno = t.id_turno
FROM public.turno_caja t
WHERE t.id_caja = m.id_caja AND m.fecha_hora >= t.fecha_apertura
    AND (t.fecha_cierre IS NULL OR m.fecha_hora <= t.fecha_cierre);

CREATE INDEX ix_movimiento_caja_turno ON public.movimiento_caja (id_turno, id_movimiento_caja);
CREATE INDEX ix_pedido_usuario ON public.pedido (id_usuario, id_pedido DESC);
CREATE INDEX ix_venta_usuario ON public.venta (id_usuario, id_venta DESC);
CREATE INDEX ix_venta_fecha ON public.venta (fecha_hora) WHERE estado = 'pagada';
CREATE INDEX ix_ventas_por_turno ON public.venta (id_turno) WHERE id_turno IS NOT NULL;
CREATE INDEX ix_pedidos_por_turno ON public.pedido (id_turno) WHERE id_turno IS NOT NULL;
CREATE INDEX ix_detalle_pedido_pedido ON public.detalle_pedido (id_pedido);
CREATE INDEX ix_detalle_venta_venta ON public.detalle_venta (id_venta);
CREATE INDEX ix_detalle_pago_pago ON public.detalle_pago (id_pago);
CREATE INDEX ix_inventario_venta ON public.movimiento_inventario (id_venta) WHERE id_venta IS NOT NULL;

CREATE TABLE public.cancelacion_pedido (
    id_pedido bigint PRIMARY KEY REFERENCES public.pedido(id_pedido),
    id_usuario bigint NOT NULL REFERENCES public.usuario(id_usuario),
    fecha_hora timestamptz NOT NULL DEFAULT clock_timestamp(),
    motivo varchar(200) NOT NULL,
    referencia_devolucion varchar(40),
    inventario_reintegrado boolean NOT NULL
);

CREATE TABLE public.operacion_idempotente (
    id_usuario bigint NOT NULL REFERENCES public.usuario(id_usuario),
    clave uuid NOT NULL,
    operacion text NOT NULL,
    hash_cuerpo char(64) NOT NULL,
    respuesta jsonb,
    fecha_hora timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (id_usuario, clave)
);

-- Los nuevos respaldos de cuentas conservan la auditoría sin copiar el hash.
CREATE FUNCTION public.fn_omitir_credencial_respaldo() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    NEW.datos := NEW.datos - 'contrasena_hash';
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_omitir_credencial_respaldo
BEFORE INSERT ON public.usuario_backup
FOR EACH ROW EXECUTE FUNCTION public.fn_omitir_credencial_respaldo();

COMMIT;
