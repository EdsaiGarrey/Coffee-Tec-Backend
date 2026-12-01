# Coffee Tec Backend

Java, Jakarta Servlet, PostgreSQL, HikariCP y Tomcat 10.1. La rama de integración parte de feat/tomcat-render. El WAR conserva el contexto CoffeeTecBackend.

## Compilación y ejecución

    mvn clean verify

Copia target/CoffeeTecBackend-1.0-SNAPSHOT.war a webapps/CoffeeTecBackend.war de Tomcat o construye la imagen del Dockerfile. El contenedor escucha en el puerto 8080.

Configura COFFEETEC_DB_URL (JDBC de PostgreSQL), COFFEETEC_DB_USER, COFFEETEC_DB_PASSWORD, COFFEETEC_AES_KEY y COFFEETEC_AUTH_LIMIT_SECRET. Conserva los secretos de AES-GCM y autenticación existentes al actualizar. La API de desarrollo es http://localhost:8080/CoffeeTecBackend/api. El frontend local debe servirse desde http://localhost:4200.

## Esquema

Para una base nueva, aplica cafeteria_completo.sql y las migraciones 001, 002 y 003 en ese orden. Para una base existente, respalda, verifica el esquema y aplica únicamente las migraciones pendientes. La migración 003 se ejecuta una vez y detiene toda la transacción ante cajas históricas abiertas sin titular o fecha, o con más de una caja por operador.

    psql -v ON_ERROR_STOP=1 -d coffee_testing -f cafeteria_completo.sql
    psql -v ON_ERROR_STOP=1 -d coffee_testing -f migraciones/001_preparar_columnas_aes.sql
    psql -v ON_ERROR_STOP=1 -d coffee_testing -f migraciones/002_autenticacion.sql
    psql -v ON_ERROR_STOP=1 -d coffee_testing -f migraciones/003_operacion_transaccional.sql

## Contrato operativo

Los POST de /api/operacion requieren sesión, Content-Type application/json y el encabezado Idempotency-Key con un UUID. La misma clave y el mismo cuerpo reproducen el resultado original del operador. Usa una clave nueva para una operación distinta. El servidor toma el operador de sesión y compara el importe confirmado con los precios del pedido o los vigentes del catálogo.

El pedido puede registrarse sin caja y sus existencias se descuentan al cobrar. El cierre concilia efectivo contado y esperado. El gerente o administrador puede registrar una devolución con su turno abierto. Marca reintegrar inventario cuando los productos o insumos sean físicamente recuperables. Para tarjeta y transferencias se registra la referencia del medio externo. El catálogo, los pedidos, el estado de la caja y el comprobante leen PostgreSQL.

## Pruebas aisladas

Carga tests/fixture.sql solo en una base local exclusiva llamada coffee_testing. La fixture crea cuatro cuentas de prueba y requiere la extensión pgcrypto. Ejecuta la API local en el puerto 8080 con esa base y luego ejecuta:

    python3 tests/integracion.py

El script usa psql en el PATH, localhost, el usuario coffeetec y el puerto 55432 de PostgreSQL. COFFEE_TEST_PGPORT y COFFEE_TEST_PGUSER permiten ajustarlos. Para repetir el conjunto de pruebas usa una nueva base de pruebas con la fixture recién cargada.
