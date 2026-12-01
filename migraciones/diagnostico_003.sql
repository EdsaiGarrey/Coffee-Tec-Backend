-- Solo lectura. Ejecutar en la base usada por Render, sin compartir credenciales.
BEGIN READ ONLY;
SELECT current_database() AS base, current_user AS rol, current_schema() AS esquema, current_setting('search_path') AS search_path;
WITH requeridas(tabla) AS (VALUES ('turno_caja'), ('operacion_idempotente'), ('cancelacion_pedido'), ('sesion_auth'), ('usuario_backup'))
SELECT tabla, to_regclass('public.' || tabla) IS NOT NULL AS existe FROM requeridas;
WITH requeridas(tabla,columna) AS (VALUES
 ('pedido','id_turno'), ('venta','id_turno'), ('venta','efectivo_recibido'),
 ('detalle_venta','categoria_registrada'), ('movimiento_caja','id_turno'),
 ('movimiento_inventario','id_venta'), ('movimiento_inventario','stock_anterior'),
 ('movimiento_inventario','stock_posterior'))
SELECT r.tabla,r.columna,c.column_name IS NOT NULL AS existe,c.data_type
FROM requeridas r LEFT JOIN information_schema.columns c
ON c.table_schema='public' AND c.table_name=r.tabla AND c.column_name=r.columna
ORDER BY r.tabla,r.columna;
SELECT id_caja, id_usuario_apertura, fecha_apertura FROM public.caja
WHERE estado='abierta' AND (id_usuario_apertura IS NULL OR fecha_apertura IS NULL);
SELECT id_usuario_apertura, count(*) AS cajas_abiertas FROM public.caja
WHERE estado='abierta' GROUP BY id_usuario_apertura HAVING count(*) > 1;

-- Verificar como el rol de la aplicación, no solamente como dueño de la BD.
WITH requeridas(tabla) AS (VALUES ('turno_caja'), ('operacion_idempotente'),
 ('cancelacion_pedido'), ('pedido'), ('venta'), ('detalle_venta'),
 ('movimiento_caja'), ('movimiento_inventario'), ('sesion_auth'),
 ('auth_intentos'), ('auth_intentos_ip'))
SELECT tabla, to_regclass('public.' || tabla) IS NOT NULL AS existe,
       has_table_privilege(current_user, to_regclass('public.' || tabla), 'SELECT') AS puede_leer,
       has_table_privilege(current_user, to_regclass('public.' || tabla), 'INSERT') AS puede_insertar,
       has_table_privilege(current_user, to_regclass('public.' || tabla), 'UPDATE') AS puede_actualizar
FROM requeridas ORDER BY tabla;

SELECT has_schema_privilege(current_user, 'public', 'USAGE') AS acceso_esquema;
SELECT schemaname, indexname, indexdef FROM pg_indexes
WHERE schemaname='public' AND indexname IN ('uq_turno_caja_abierto','uq_turno_usuario_abierto');
SELECT tgname, tgenabled FROM pg_trigger
WHERE tgrelid=to_regclass('public.usuario_backup')
  AND tgname='trg_omitir_credencial_respaldo';

ROLLBACK;
