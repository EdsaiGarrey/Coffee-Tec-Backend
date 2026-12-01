"""Escenarios HTTP contra un Tomcat local conectado a la base aislada coffee_testing."""
from concurrent.futures import ThreadPoolExecutor
from decimal import Decimal
from http.client import HTTPConnection
import hashlib
import json
import os
import subprocess
import uuid

HOST, PORT = "localhost", 8080
ORIGIN = "http://localhost:4200"
CONTEXT = "/CoffeeTecBackend"
PASSWORD = "CoffeeTecSoloPruebas42"
PG_PORT = os.getenv("COFFEE_TEST_PGPORT", "55432")
PG_USER = os.getenv("COFFEE_TEST_PGUSER", "coffeetec")


def call(method, path, token=None, body=None, key=None, headers=None):
    connection = HTTPConnection(HOST, PORT, timeout=30)
    request_headers = {"Origin": ORIGIN, **(headers or {})}
    if token:
        request_headers["Authorization"] = f"Bearer {token}"
    if body is not None:
        request_headers["Content-Type"] = "application/json"
    if method == "POST":
        request_headers["Idempotency-Key"] = key or str(uuid.uuid4())
    try:
        connection.request(method, CONTEXT + "/api" + path,
                           body=None if body is None else json.dumps(body), headers=request_headers)
        response = connection.getresponse()
        data = response.read()
        return response.status, json.loads(data, parse_float=Decimal) if data else None, dict(response.getheaders())
    finally:
        connection.close()


def expect(status, result):
    got, data, _ = result
    assert got == status, f"Se esperaba HTTP {status} y se recibió {got}: {data}"
    return data


def sql(query):
    return subprocess.check_output(
        ["psql", "-XAtq", "-v", "ON_ERROR_STOP=1", "-h", "127.0.0.1", "-p", PG_PORT,
         "-U", PG_USER, "-d", "coffee_testing", "-c", query],
        text=True).strip()


def label(title):
    print("OK", title, flush=True)


def login(role):
    return expect(200, call("POST", "/auth/login", body={
        "correo": f"rol{role}@coffee.test", "contrasena": PASSWORD,
    }))["token"]


def sale(product=1, quantity=1, total=48.50, method="efectivo"):
    payment = {"metodo": method, "totalConfirmado": total}
    payment.update({"efectivoRecibido": 100} if method == "efectivo" else {"referencia": "QA-REF-1"})
    return {"idCliente": 1, "tipoServicio": "para_llevar",
            "partidas": [{"idProducto": product, "cantidad": quantity}], "pago": payment}


assert sql("SELECT current_database()") == "coffee_testing"
assert sql("SELECT count(*) FROM usuario WHERE correo LIKE '%@coffee.test'") == "4", "Carga la fixture aislada"
op = "/operacion"
preflight = call("OPTIONS", op + "/ventas", headers={
    "Access-Control-Request-Method": "POST",
    "Access-Control-Request-Headers": "authorization,content-type,idempotency-key",
})
expect(204, preflight)
assert preflight[2]["Access-Control-Allow-Origin"] == ORIGIN
assert "Idempotency-Key" in preflight[2]["Access-Control-Allow-Headers"]
expect(204, call("OPTIONS", op + "/ventas", headers={
    "Origin": "https://coffee-tec-frontend.pages.dev", "Access-Control-Request-Method": "POST"}))
expect(403, call("OPTIONS", op + "/ventas", headers={
    "Origin": "https://example.invalid", "Access-Control-Request-Method": "POST"}))
expect(200, call("GET", "/productos"))
expect(401, call("GET", op + "/ventas"))
label("CORS permitido y denegado, catálogo público y sesión requerida")

admin, ger, emp, segundo = [login(i) for i in range(1, 5)]
for token, role in [(admin, "administrador"), (ger, "gerente"), (emp, "empleado")]:
    assert expect(200, call("GET", "/auth/me", token))["rol"] == role
expect(403, call("GET", "/admin/usuarios", emp))
for token in (admin, ger, emp):
    expect(403, call("GET", "/usuarios", token))
    expect(403, call("POST", "/ventas", token, {}))
expect(403, call("GET", "/ventas", emp))
expect(403, call("GET", op + "/reportes/ventas", emp))
expect(403, call("POST", op + "/cajas", ger, {"nombre": "Privilegio"}))
assert "hash" not in json.dumps(expect(200, call("GET", "/admin/usuarios", admin))).lower()
label("Tres roles, restricción financiera, reportes y cuentas sin credenciales")

categoria = expect(201, call("POST", "/categorias", admin, {"nombre": "Pruebas CRUD", "tipo": "General"}))["idCategoria"]
proveedor = expect(201, call("POST", "/proveedores", ger, {"nombre": "Proveedor aislado", "direccion": "QA"}))["idProveedor"]
insumo = expect(201, call("POST", "/insumos", ger, {"nombre": "Insumo aislado", "unidadMedida": "g", "idProveedor": proveedor}))["idInsumo"]
producto = {"idCategoria": categoria, "nombre": "Producto aislado", "precio": 33.75, "stock": 2, "activo": False}
prod_id = expect(201, call("POST", "/productos", ger, producto))["idProducto"]
assert all(row["idProducto"] != prod_id for row in expect(200, call("GET", "/productos")))
assert expect(200, call("GET", f"/productos/{prod_id}", emp))["stock"] == 2
expect(200, call("PUT", f"/productos/{prod_id}", ger, {**producto, "stock": 3, "stockEsperado": 2}))
expect(409, call("PATCH", f"/productos/{prod_id}", ger, {"stock": 99, "stockEsperado": 2}))
assert expect(200, call("PATCH", f"/productos/{prod_id}", ger, {"stock": 4, "stockEsperado": 3}))["stock"] == 4
expect(201, call("POST", "/detalle-insumo-producto", ger, {"idProducto": prod_id, "idInsumo": insumo, "cantidadNecesaria": 1.5}))
ruta_receta = f"/detalle-insumo-producto/{prod_id}/{insumo}"
expect(200, call("PUT", ruta_receta, ger, {"cantidadNecesaria": 1.75}))
assert expect(200, call("GET", ruta_receta, ger))["cantidadNecesaria"] == Decimal("1.75")
expect(200, call("DELETE", ruta_receta, ger))
expect(200, call("DELETE", f"/insumos/{insumo}", ger))
expect(200, call("DELETE", f"/proveedores/{proveedor}", ger))
expect(200, call("DELETE", f"/productos/{prod_id}", ger))
expect(200, call("DELETE", f"/categorias/{categoria}", admin))
label("CRUD de catálogo y receta compuesta, filtrado público y stock obsoleto rechazado")

expect(409, call("POST", op + "/ventas", emp, sale()))
expect(201, call("POST", "/clientes", emp, {"nombre": "Visita QA", "telefono": "9510000000", "activo": True}))
assert "telefono" not in json.dumps(expect(200, call("GET", op + "/clientes", emp)))
assert sql("SELECT telefono <> '9510000000' FROM cliente WHERE nombre = 'Visita QA'") == "t"
label("Venta sin turno, alta de cliente y validación de AES-GCM")

turno = expect(201, call("POST", op + "/turnos", emp, {"idCaja": 1, "saldoInicial": 200}))["idTurno"]
expect(409, call("POST", op + "/turnos", segundo, {"idCaja": 1, "saldoInicial": 200}))
expect(409, call("POST", op + "/turnos", emp, {"idCaja": 2, "saldoInicial": 200}))
expect(404, call("GET", op + f"/turnos/{turno}", segundo))
turno_ger = expect(201, call("POST", op + "/turnos", ger, {"idCaja": 2, "saldoInicial": 100}))["idTurno"]
assert len(expect(200, call("GET", op + "/turnos", ger))) == 2
label("Apertura y exclusión de turnos por caja/operador, alcance de supervisor")

expect(400, call("POST", op + "/ventas", emp, {**sale(), "idUsuario": 1}))
expect(400, call("POST", op + "/ventas", emp, sale(quantity=0)))
expect(409, call("POST", op + "/ventas", emp, sale(total=0.01)))
expect(409, call("POST", op + "/ventas", emp, sale(quantity=101, total=4898.50)))
expect(400, call("POST", op + "/ventas", emp, {**sale(), "pago": {
    "metodo": "tarjeta", "totalConfirmado": 48.50}}))
expect(400, call("POST", op + "/ventas", emp, sale(), key="invalida"))
label("Cantidad, stock, importe, referencia, usuario y clave de idempotencia validados")

clave = str(uuid.uuid4())
with ThreadPoolExecutor() as pool:
    duplicados = list(pool.map(lambda _: call("POST", op + "/ventas", emp, sale(), clave), range(2)))
recibos = [expect(201, entrada) for entrada in duplicados]
venta = recibos[0]["idVenta"]
assert recibos[1]["idVenta"] == venta and recibos[0]["cambio"] == Decimal("51.50")
expect(409, call("POST", op + "/ventas", emp, sale(total=0.02), clave))
assert sql(f"SELECT count(*) FROM pago WHERE id_venta={venta}") == "1"
assert sql(f"SELECT count(*) FROM detalle_venta WHERE id_venta={venta}") == "1"
assert sql(f"SELECT count(*) FROM movimiento_inventario WHERE id_venta={venta}") == "2"
assert sql("SELECT stock FROM producto WHERE id_producto=1") == "99"
expect(404, call("GET", op + f"/ventas/{venta}", segundo))
expect(200, call("GET", op + f"/ventas/{venta}", ger))
assert len(expect(200, call("GET", op + f"/ventas?idTurno={turno}", emp))) == 1
label("Cobro simultáneo idempotente, comprobante, persistencia y alcance por turno")

with ThreadPoolExecutor() as pool:
    resultados = list(pool.map(lambda token: call("POST", op + "/ventas", token, sale(product=3, total=29)),
                              [ger, emp]))
assert sorted(r[0] for r in resultados) == [201, 409]
assert sql("SELECT stock FROM producto WHERE id_producto=3") == "0"
label("Dos cajas concurrentes y una sola unidad vendida")

orden = expect(201, call("POST", op + "/pedidos", emp, {"tipoServicio": "en_mesa",
                                                      "partidas": [{"idProducto": 2, "cantidad": 1}]}))
pid = orden["idPedido"]
expect(404, call("GET", op + f"/pedidos/{pid}", segundo))
expect(200, call("POST", op + f"/pedidos/{pid}/edicion", emp, {"idCliente": 1, "tipoServicio": "para_llevar"}))
for estado in ["en_preparacion", "listo"]:
    assert expect(200, call("POST", op + f"/pedidos/{pid}/estado", emp, {"estado": estado}))["estado"] == estado
expect(409, call("POST", op + f"/pedidos/{pid}/estado", emp, {"estado": "entregado"}))
venta_tarjeta = expect(201, call("POST", op + f"/pedidos/{pid}/cobro", emp, {
    "metodo": "tarjeta", "totalConfirmado": 32, "referencia": "QA-TARJETA",
}))
expect(409, call("POST", op + f"/pedidos/{pid}/cobro", emp, {
    "metodo": "efectivo", "totalConfirmado": 32, "efectivoRecibido": 32,
}))
expect(200, call("POST", op + f"/pedidos/{pid}/estado", emp, {"estado": "entregado"}))
label("Pedido, edición, transiciones, cobro con tarjeta y entrega")

expect(403, call("POST", op + f"/pedidos/{pid}/cancelacion", emp, {"motivo": "QA"}))
expect(400, call("POST", op + f"/pedidos/{pid}/cancelacion", ger, {"motivo": "QA", "reintegrarInventario": True}))
cancelacion = {"motivo": "QA devolución", "reintegrarInventario": True, "referenciaDevolucion": "QA-REEMBOLSO"}
key_reembolso = str(uuid.uuid4())
for _ in range(2):
    assert expect(200, call("POST", op + f"/pedidos/{pid}/cancelacion", ger, cancelacion, key_reembolso))["estado"] == "cancelado"
assert sql("SELECT stock FROM producto WHERE id_producto=2") == "25"
assert sql(f"SELECT count(*) FROM movimiento_inventario WHERE id_venta={venta_tarjeta['idVenta']} AND tipo='entrada'") == "1"
label("Cancelación autorizada y devolución externa con reversión única de inventario")

expect(201, call("POST", op + "/inventario/movimientos", admin,
                 {"idInsumo": 2, "tipo": "ajuste", "cantidad": 0, "motivo": "QA rollback"}))
antes = sql("SELECT (SELECT count(*) FROM pedido), (SELECT count(*) FROM venta),"
            "(SELECT count(*) FROM pago), (SELECT count(*) FROM movimiento_caja),"
            "(SELECT count(*) FROM detalle_pedido), (SELECT count(*) FROM detalle_venta),"
            "(SELECT count(*) FROM detalle_pago), (SELECT count(*) FROM movimiento_inventario),"
            "(SELECT count(*) FROM operacion_idempotente),"
            "(SELECT stock FROM producto WHERE id_producto=1), (SELECT stock_actual FROM insumo WHERE id_insumo=1)")
expect(409, call("POST", op + "/ventas", emp, sale()))
despues = sql("SELECT (SELECT count(*) FROM pedido), (SELECT count(*) FROM venta),"
              "(SELECT count(*) FROM pago), (SELECT count(*) FROM movimiento_caja),"
              "(SELECT count(*) FROM detalle_pedido), (SELECT count(*) FROM detalle_venta),"
              "(SELECT count(*) FROM detalle_pago), (SELECT count(*) FROM movimiento_inventario),"
              "(SELECT count(*) FROM operacion_idempotente),"
              "(SELECT stock FROM producto WHERE id_producto=1), (SELECT stock_actual FROM insumo WHERE id_insumo=1)")
assert antes == despues
expect(403, call("POST", op + "/inventario/movimientos", emp,
                 {"idInsumo": 2, "tipo": "entrada", "cantidad": 10, "motivo": "QA permiso"}))
expect(201, call("POST", op + "/inventario/movimientos", ger,
                 {"idInsumo": 2, "tipo": "entrada", "cantidad": 200, "motivo": "QA entrada"}))
label("Fallo tardío de insumo y rollback completo de registros y existencias")

expect(403, call("POST", op + f"/turnos/{turno}/movimientos", emp, {"tipo": "ingreso", "monto": 20, "concepto": "QA"}))
expect(201, call("POST", op + f"/turnos/{turno}/movimientos", ger, {"tipo": "egreso", "monto": 10, "concepto": "QA egreso"}))
expect(409, call("POST", op + f"/turnos/{turno}/movimientos", ger, {"tipo": "egreso", "monto": 9999, "concepto": "QA límite"}))
caja = expect(200, call("GET", op + f"/turnos/{turno}", emp))
cierre = expect(200, call("POST", op + f"/turnos/{turno}/cierre", emp, {"saldoContado": 215}))
assert cierre["diferencia"] == 215 - caja["saldoEsperado"]
expect(409, call("POST", op + f"/turnos/{turno}/cierre", emp, {"saldoContado": 215}))
assert expect(200, call("GET", op + f"/turnos/{turno}", ger))["saldoContado"] == 215
assert len(expect(200, call("GET", op + "/reportes/ventas", admin))["dias"]) == 7
expect(400, call("GET", op + "/reportes/ventas?desde=2020-01-01", ger))
assert expect(200, call("GET", op + f"/turnos/{turno_ger}", ger))["porMetodo"]["tarjeta"] == Decimal("-32.00")
label("Corte, diferencia, movimientos por método e informes de ventas reales")

expect(403, call("POST", "/admin/usuarios/1/clave", admin, {"contrasena": "NoCambiarQA0000!"}))
expect(200, call("POST", "/admin/usuarios/4/clave", admin, {"contrasena": "RestablecidaQA0000!"}))
expect(401, call("GET", "/auth/me", segundo))
token_temporal = expect(200, call("POST", "/auth/login", body={
    "correo": "rol4@coffee.test", "contrasena": "RestablecidaQA0000!",
}))["token"]
expect(403, call("GET", op + "/pedidos", token_temporal))
expect(204, call("POST", "/auth/change-password", token_temporal, {
    "contrasenaActual": "RestablecidaQA0000!", "contrasenaNueva": "RenovadaQA000000!",
}))
expect(401, call("GET", "/auth/me", token_temporal))
assert sql("SELECT count(*) FROM usuario_backup WHERE datos ? 'contrasena_hash'") == "0"
digest = hashlib.sha256(emp.encode()).hexdigest()
assert len(digest) == 64
sql("UPDATE sesion_auth SET fecha_expiracion=clock_timestamp()-interval '1 hour' WHERE token_hash='" + digest + "'")
expect(401, call("GET", op + "/pedidos", emp))
label("BCrypt, credenciales temporales, revocación, expiración y respaldo redaccionado")
