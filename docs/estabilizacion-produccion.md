# Estabilización de producción

## Diagnóstico
Los endpoints operativos consultan tablas y columnas de 003_operacion_transaccional.sql; el Dockerfile compila el WAR pero no aplica DDL. HTTP 503 con SQLState 42P01/42703 puede confirmar la incompatibilidad, no prueba por sí solo cuál es la base afectada. Ejecutar migraciones/diagnostico_003.sql en la base usada por Render. Buscar "Fallo operativo" en los logs. No compartir tokens, contraseñas ni cadenas de conexión.

## Migración
1. Confirmar que la base y rol coinciden con la configuración del servicio y comprobar 001/002. No volver a ejecutar cafeteria_completo.sql.
2. Hacer respaldo completo (pg_dump -Fc), comprobar pg_restore --list y ensayar restauración en otra base, nunca en la original.
3. Ensayar 003 en esa copia con psql -X -v ON_ERROR_STOP=1 -f migraciones/003_operacion_transaccional.sql. Comparar conteos e integridad de registros. La migración contiene BEGIN/COMMIT y no es repetible. Si ya existe parte del esquema o hay cajas abiertas incompatibles, detenerse y conciliar, no eliminar tablas.
4. En ventana aprobada, suspender escrituras y aplicar únicamente migraciones ausentes con rol autorizado. Repetir diagnóstico y verificar permisos del rol de la aplicación sobre las nuevas tablas y secuencias. No conceder permisos generales a PUBLIC.
5. Verificar despliegue backend y luego frontend. Probar lecturas con los tres roles y operaciones de escritura exclusivamente en una copia aislada.
6. Si falla SQL, conservar logs/SQLState y revisar antes de reintentar. No restaurar sobre producción sin autorización.

## Contraseñas
Las claves nuevas cuentan puntos de código Unicode, requieren Lu/Ll/Nd y puntuación o símbolo, no permiten controles ni Unicode inválido, y admiten hasta 72 bytes UTF-8. Se aplica al cambio, alta y restablecimiento; el login de contraseñas antiguas no cambia. El cliente y servidor validan de forma independiente.
