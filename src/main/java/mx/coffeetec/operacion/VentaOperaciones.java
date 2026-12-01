package mx.coffeetec.operacion;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import static mx.coffeetec.operacion.DatosOperacion.*;
import static mx.coffeetec.operacion.OperacionJdbc.*;

public final class VentaOperaciones {
    private static final BigDecimal LIMITE_TOTAL = BigDecimal.TEN.pow(12);
    private static final Map<String, String> SIGUIENTE_ESTADO = Map.of(
            "pendiente", "en_preparacion", "en_preparacion", "listo", "listo", "entregado");
    private static final String PEDIDO = "SELECT p.id_pedido AS \"idPedido\", p.folio, p.estado, "
            + "p.id_turno AS \"idTurno\", p.id_cliente AS \"idCliente\", cl.nombre AS cliente, "
            + "p.tipo_servicio AS \"tipoServicio\", p.fecha_hora AS \"fechaHora\", p.notas, "
            + "COALESCE(e.nombre, u.nombre_usuario) AS responsable, "
            + "COALESCE((SELECT SUM(d.subtotal) FROM detalle_pedido d WHERE d.id_pedido = p.id_pedido), 0) AS total, "
            + "v.id_venta AS \"idVenta\", v.estado AS \"estadoVenta\", (v.id_turno IS NOT NULL) AS reversible "
            + "FROM pedido p LEFT JOIN cliente cl USING (id_cliente) "
            + "LEFT JOIN empleado e USING (id_empleado) LEFT JOIN usuario u USING (id_usuario) "
            + "LEFT JOIN venta v USING (id_pedido) ";
    private static final String VENTA = "SELECT v.id_venta AS \"idVenta\", p.id_pedido AS \"idPedido\", "
            + "p.folio, v.estado, v.total, v.descuento, v.impuesto, v.fecha_hora AS \"fechaHora\", "
            + "v.id_turno AS \"idTurno\", p.tipo_servicio AS \"tipoServicio\", cl.nombre AS cliente, "
            + "t.id_caja AS \"idCaja\", ca.nombre AS caja, "
            + "COALESCE(e.nombre, u.nombre_usuario) AS responsable, "
            + "pago.id_pago AS \"idPago\", pago.estado AS \"estadoPago\", pago.referencia, "
            + "v.efectivo_recibido AS \"efectivoRecibido\", v.efectivo_recibido - v.total AS cambio "
            + "FROM venta v JOIN pedido p USING (id_pedido) LEFT JOIN cliente cl USING (id_cliente) "
            + "LEFT JOIN usuario u ON u.id_usuario = v.id_usuario "
            + "LEFT JOIN empleado e ON e.id_empleado = u.id_empleado "
            + "LEFT JOIN turno_caja t ON v.id_turno = t.id_turno "
            + "LEFT JOIN caja ca ON ca.id_caja = t.id_caja LEFT JOIN pago USING (id_venta) ";

    private VentaOperaciones() {}

    public static List<Map<String, Object>> pedidos(Connection c, long usuario, boolean supervisor,
            Long antes, Long turno) throws SQLException {
        return filas(c, PEDIDO + "WHERE (? OR p.id_usuario = ?) AND p.id_pedido <= ? "
                + "AND (?::bigint IS NULL OR p.id_turno = ?) ORDER BY p.id_pedido DESC LIMIT 50",
                supervisor, usuario, antes == null ? Long.MAX_VALUE : antes - 1, turno, turno);
    }

    public static List<Map<String, Object>> ventas(Connection c, long usuario, boolean supervisor,
            Long antes, Long turno) throws SQLException {
        return filas(c, VENTA + "WHERE (? OR v.id_usuario = ?) AND v.id_venta <= ? "
                + "AND (?::bigint IS NULL OR v.id_turno = ?) ORDER BY v.id_venta DESC LIMIT 50",
                supervisor, usuario, antes == null ? Long.MAX_VALUE : antes - 1, turno, turno);
    }

    public static List<Map<String, Object>> clientes(Connection c) throws SQLException {
        return filas(c, "SELECT id_cliente AS \"idCliente\", nombre, activo FROM cliente ORDER BY nombre, id_cliente");
    }

    public static Map<String, Object> consultarPedido(Connection c, long pedido, long usuario, boolean supervisor)
            throws SQLException {
        Map<String, Object> registro = fila(c, PEDIDO + "WHERE p.id_pedido = ? AND (? OR p.id_usuario = ?)",
                pedido, supervisor, usuario);
        if (registro == null) throw new OperacionError(404, "Pedido no encontrado");
        registro.put("partidas", partidas(c, pedido));
        registro.put("cancelacion", fila(c, "SELECT motivo, fecha_hora AS \"fechaHora\", "
                + "inventario_reintegrado AS \"inventarioReintegrado\" FROM cancelacion_pedido WHERE id_pedido = ?", pedido));
        return registro;
    }

    public static Map<String, Object> comprobante(Connection c, long venta, long usuario, boolean supervisor)
            throws SQLException {
        Map<String, Object> registro = fila(c, VENTA + "WHERE v.id_venta = ? AND (? OR v.id_usuario = ?)",
                venta, supervisor, usuario);
        if (registro == null) throw new OperacionError(404, "Venta no encontrada");
        registro.put("partidas", filas(c, "SELECT id_detalle_venta AS \"idPartida\", nombre_producto AS nombre, "
                + "cantidad, precio_unitario AS \"precioUnitario\", subtotal FROM detalle_venta "
                + "WHERE id_venta = ? ORDER BY id_detalle_venta", venta));
        registro.put("pagos", filas(c, "SELECT id_detalle_pago AS \"idDetallePago\", metodo, monto, referencia "
                + "FROM detalle_pago WHERE id_pago = ? ORDER BY id_detalle_pago", registro.get("idPago")));
        registro.put("cancelacion", fila(c, "SELECT motivo, fecha_hora AS \"fechaHora\", "
                + "referencia_devolucion AS \"referenciaDevolucion\", inventario_reintegrado AS \"inventarioReintegrado\" "
                + "FROM cancelacion_pedido WHERE id_pedido = ?", id(registro, "idPedido")));
        return registro;
    }

    public static Map<String, Object> crearPedido(Connection c, long usuario, JsonNode datos) throws SQLException {
        campos(datos, "idCliente", "tipoServicio", "notas", "partidas");
        Map<String, Object> turno = CajaOperaciones.propio(c, usuario, true);
        long pedido = insertarPedido(c, usuario, turno, datos);
        return consultarPedido(c, pedido, usuario, false);
    }

    public static Map<String, Object> ventaDirecta(Connection c, long usuario, JsonNode datos) throws SQLException {
        campos(datos, "idCliente", "tipoServicio", "notas", "partidas", "pago");
        Map<String, Object> turno = CajaOperaciones.exigirPropio(c, usuario);
        long pedido = insertarPedido(c, usuario, turno, datos);
        return cobrar(c, pedido, turno, usuario, datos.get("pago"));
    }

    public static Map<String, Object> cobrarPedido(Connection c, long pedido, long usuario, boolean supervisor,
            JsonNode pago) throws SQLException {
        Map<String, Object> registro = bloquearPedido(c, pedido, usuario, supervisor);
        if (!Set.of("pendiente", "en_preparacion", "listo").contains(registro.get("estado")))
            throw OperacionError.conflicto("El pedido ya no admite cobro");
        if (fila(c, "SELECT id_venta FROM venta WHERE id_pedido = ?", pedido) != null)
            throw OperacionError.conflicto("Ya existe una venta para este pedido");
        Map<String, Object> turno = CajaOperaciones.exigirPropio(c, usuario);
        return cobrar(c, pedido, turno, usuario, pago);
    }

    public static Map<String, Object> editarPedido(Connection c, long pedido, long usuario, boolean supervisor,
            JsonNode datos) throws SQLException {
        campos(datos, "idCliente", "tipoServicio", "notas");
        Map<String, Object> registro = bloquearPedido(c, pedido, usuario, supervisor);
        if (!"pendiente".equals(registro.get("estado"))
                || fila(c, "SELECT id_venta FROM venta WHERE id_pedido = ?", pedido) != null)
            throw OperacionError.conflicto("Solo se puede editar un pedido pendiente sin venta");
        Long cliente = clienteActivo(c, datos);
        cambiar(c, "UPDATE pedido SET id_cliente = ?, tipo_servicio = ?, notas = ? WHERE id_pedido = ?",
                cliente, servicio(datos), texto(datos, "notas", 500, false), pedido);
        return consultarPedido(c, pedido, usuario, supervisor);
    }

    public static Map<String, Object> estadoPedido(Connection c, long pedido, long usuario, boolean supervisor,
            JsonNode datos) throws SQLException {
        campos(datos, "estado");
        String nuevo = opcion(datos, "estado", "en_preparacion", "listo", "entregado");
        Map<String, Object> registro = bloquearPedido(c, pedido, usuario, supervisor);
        if (!nuevo.equals(SIGUIENTE_ESTADO.get(registro.get("estado"))))
            throw OperacionError.conflicto("El cambio de estado no corresponde a la etapa del pedido");
        if ("entregado".equals(nuevo) && fila(c,
                "SELECT id_venta FROM venta WHERE id_pedido = ? AND estado = 'pagada'", pedido) == null)
            throw OperacionError.conflicto("El pedido debe estar pagado para marcarlo como entregado");
        cambiar(c, "UPDATE pedido SET estado = ? WHERE id_pedido = ?", nuevo, pedido);
        return consultarPedido(c, pedido, usuario, supervisor);
    }

    public static Map<String, Object> cancelar(Connection c, long pedido, long usuario, JsonNode datos)
            throws SQLException {
        campos(datos, "motivo", "reintegrarInventario", "referenciaDevolucion");
        String motivo = texto(datos, "motivo", 200, true);
        String referencia = texto(datos, "referenciaDevolucion", 40, false);
        boolean reintegrar = verdadero(datos, "reintegrarInventario");
        Map<String, Object> registro = bloquearPedido(c, pedido, usuario, true);
        if ("cancelado".equals(registro.get("estado"))) throw OperacionError.conflicto("El pedido ya está cancelado");
        Map<String, Object> venta = fila(c, "SELECT id_venta, estado, id_turno, total FROM venta WHERE id_pedido = ? FOR UPDATE", pedido);
        if (venta != null) {
            if (!"pagada".equals(venta.get("estado")) || venta.get("id_turno") == null)
                throw OperacionError.conflicto("La venta requiere conciliación histórica antes de revertirse");
            devolver(c, pedido, usuario, id(venta, "id_venta"), (BigDecimal) venta.get("total"), reintegrar, referencia);
        }
        cambiar(c, "INSERT INTO cancelacion_pedido "
                + "(id_pedido, id_usuario, motivo, inventario_reintegrado, referencia_devolucion) VALUES (?, ?, ?, ?, ?)",
                pedido, usuario, motivo, venta != null && reintegrar, venta == null ? null : referencia);
        cambiar(c, "UPDATE pedido SET estado = 'cancelado' WHERE id_pedido = ?", pedido);
        return consultarPedido(c, pedido, usuario, true);
    }

    private static void devolver(Connection c, long pedido, long usuario, long venta, BigDecimal total,
            boolean reintegrar, String referencia) throws SQLException {
        Map<String, Object> turno = CajaOperaciones.exigirPropio(c, usuario);
        var pagoOriginal = fila(c, "SELECT id_pago, monto_total FROM pago WHERE id_venta = ? AND estado = 'completado' FOR UPDATE", venta);
        if (pagoOriginal == null || total.compareTo((BigDecimal) pagoOriginal.get("monto_total")) != 0)
            throw OperacionError.conflicto("El pago original requiere conciliación");
        List<Map<String, Object>> pagos = filas(c, "SELECT id_detalle_pago, metodo, monto FROM detalle_pago "
                + "WHERE id_pago = ? ORDER BY id_detalle_pago", id(pagoOriginal, "id_pago"));
        BigDecimal registrado = pagos.stream().map(p -> (BigDecimal) p.get("monto")).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.compareTo(registrado) != 0) throw OperacionError.conflicto("El desglose original del pago requiere conciliación");
        if (pagos.stream().anyMatch(p -> !"efectivo".equals(p.get("metodo"))) && referencia == null)
            throw OperacionError.datos("Ingresa la referencia de la devolución realizada en el medio de pago");
        BigDecimal efectivo = pagos.stream().filter(p -> "efectivo".equals(p.get("metodo")))
                .map(p -> (BigDecimal) p.get("monto")).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (efectivo.signum() > 0) CajaOperaciones.verificarEfectivo(c, turno, efectivo);
        if (reintegrar) {
            Map<Long, Integer> cantidades = cantidadesGuardadas(partidas(c, pedido));
            for (Map.Entry<Long, Integer> item : cantidades.entrySet()) {
                cambiar(c, "UPDATE producto SET stock = stock + ? WHERE id_producto = ?", item.getValue(), item.getKey());
            }
            InventarioOperaciones.reintegrar(c, usuario, venta);
        }
        for (Map<String, Object> pago : pagos) {
            CajaOperaciones.movimiento(c, turno, usuario, id(pago, "id_detalle_pago"),
                    "egreso", "Devolución venta #" + venta, (BigDecimal) pago.get("monto"));
        }
        cambiar(c, "UPDATE pago SET estado = 'reembolsada' WHERE id_venta = ?", venta);
        cambiar(c, "UPDATE venta SET estado = 'reembolsada' WHERE id_venta = ?", venta);
    }

    private static long insertarPedido(Connection c, long usuario, Map<String, Object> turno, JsonNode datos)
            throws SQLException {
        Long cliente = clienteActivo(c, datos);
        String servicio = servicio(datos);
        String notas = texto(datos, "notas", 500, false);
        JsonNode partidas = datos.get("partidas");
        if (partidas == null || !partidas.isArray() || partidas.isEmpty() || partidas.size() > 100)
            throw OperacionError.datos("Se requieren entre 1 y 100 productos");
        Map<Long, Integer> cantidades = new TreeMap<>();
        for (JsonNode partida : partidas) {
            campos(partida, "idProducto", "cantidad");
            long producto = identificador(partida, "idProducto", true);
            if (cantidades.putIfAbsent(producto, cantidad(partida)) != null)
                throw OperacionError.datos("Agrupa las cantidades del mismo producto");
        }
        Map<Long, Map<String, Object>> productos = productosBloqueados(c, cantidades);
        BigDecimal total = cantidades.entrySet().stream().map(item ->
                ((BigDecimal) productos.get(item.getKey()).get("precio")).multiply(BigDecimal.valueOf(item.getValue())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        verificarTotal(total);
        String folio = "P-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(java.util.Locale.ROOT);
        long pedido = insertarId(c, "INSERT INTO pedido (folio, id_cliente, id_empleado, id_usuario, id_turno, tipo_servicio, notas) "
                + "SELECT ?, ?, id_empleado, id_usuario, ?, ?, ? FROM usuario WHERE id_usuario = ? RETURNING id_pedido",
                folio, cliente, turno == null ? null : id(turno, "idTurno"), servicio, notas, usuario);
        for (Map.Entry<Long, Integer> item : cantidades.entrySet()) {
            cambiar(c, "INSERT INTO detalle_pedido (id_pedido, id_producto, cantidad, precio_unitario) VALUES (?, ?, ?, ?)",
                    pedido, item.getKey(), item.getValue(), productos.get(item.getKey()).get("precio"));
        }
        return pedido;
    }

    private static Map<String, Object> cobrar(Connection c, long pedido, Map<String, Object> turno, long usuario,
            JsonNode datos) throws SQLException {
        campos(datos, "metodo", "totalConfirmado", "efectivoRecibido", "referencia");
        String metodo = opcion(datos, "metodo", "efectivo", "tarjeta", "transferencia", "otro");
        List<Map<String, Object>> pedidos = partidas(c, pedido);
        if (pedidos.isEmpty()) throw OperacionError.conflicto("El pedido está vacío");
        Map<Long, Integer> cantidades = cantidadesGuardadas(pedidos);
        Map<Long, Map<String, Object>> productos = productosBloqueados(c, cantidades);
        BigDecimal total = pedidos.stream().map(x -> (BigDecimal) x.get("subtotal")).reduce(BigDecimal.ZERO, BigDecimal::add);
        verificarTotal(total);
        if (total.compareTo(decimal(datos, "totalConfirmado", 2, true)) != 0)
            throw OperacionError.conflicto("El total cambió. Actualiza el pedido o revisa los precios vigentes");
        boolean efectivo = "efectivo".equals(metodo);
        BigDecimal recibido = efectivo ? decimal(datos, "efectivoRecibido", 2, true) : null;
        if (efectivo && recibido.compareTo(total) < 0) throw OperacionError.datos("El efectivo recibido es insuficiente");
        String referencia = texto(datos, "referencia", 40, !efectivo && total.signum() > 0);
        if (efectivo && total.signum() > 0) CajaOperaciones.verificarIngreso(c, turno, total);
        long venta = insertarId(c, "INSERT INTO venta (id_pedido, id_usuario, id_turno, estado, total, efectivo_recibido) "
                + "VALUES (?, ?, ?, 'pagada', ?, ?) RETURNING id_venta", pedido, usuario, id(turno, "idTurno"), total, recibido);
        for (Map<String, Object> partida : pedidos) {
            Map<String, Object> producto = productos.get(id(partida, "idProducto"));
            cambiar(c, "INSERT INTO detalle_venta (id_venta, id_detalle_pedido, nombre_producto, cantidad, "
                    + "precio_unitario, categoria_registrada) VALUES (?, ?, ?, ?, ?, ?)", venta, id(partida, "idPartida"),
                    producto.get("nombre"), partida.get("cantidad"), partida.get("precioUnitario"), producto.get("categoria"));
        }
        for (Map.Entry<Long, Integer> item : cantidades.entrySet()) {
            cambiar(c, "UPDATE producto SET stock = stock - ? WHERE id_producto = ?", item.getValue(), item.getKey());
        }
        InventarioOperaciones.consumir(c, usuario, venta, pedido);
        long pago = insertarId(c, "INSERT INTO pago (id_venta, monto_total, estado, referencia) VALUES (?, ?, 'completado', ?) "
                + "RETURNING id_pago", venta, total, referencia);
        if (total.signum() > 0) {
            long detalle = insertarId(c, "INSERT INTO detalle_pago (id_pago, metodo, monto, referencia) VALUES (?, ?, ?, ?) "
                    + "RETURNING id_detalle_pago", pago, metodo, total, referencia);
            CajaOperaciones.movimiento(c, turno, usuario, detalle, "ingreso", "Venta #" + venta, total);
        }
        return comprobante(c, venta, usuario, false);
    }

    private static void verificarTotal(BigDecimal total) {
        if (total.signum() < 0 || total.compareTo(LIMITE_TOTAL) >= 0)
            throw OperacionError.datos("El total excede el importe permitido");
    }

    private static String servicio(JsonNode datos) {
        return opcion(datos, "tipoServicio", "en_mesa", "para_llevar", "entrega");
    }

    private static Long clienteActivo(Connection c, JsonNode datos) throws SQLException {
        Long cliente = identificador(datos, "idCliente", false);
        if (cliente != null && fila(c, "SELECT id_cliente FROM cliente WHERE id_cliente = ? AND activo FOR SHARE", cliente) == null)
            throw OperacionError.datos("Selecciona un cliente activo");
        return cliente;
    }

    private static Map<String, Object> bloquearPedido(Connection c, long pedido, long usuario, boolean supervisor)
            throws SQLException {
        Map<String, Object> registro = fila(c, "SELECT estado FROM pedido WHERE id_pedido = ? AND (? OR id_usuario = ?) FOR UPDATE",
                pedido, supervisor, usuario);
        if (registro == null) throw new OperacionError(404, "Pedido no encontrado");
        return registro;
    }

    private static List<Map<String, Object>> partidas(Connection c, long pedido) throws SQLException {
        return filas(c, "SELECT d.id_detalle_pedido AS \"idPartida\", p.id_producto AS \"idProducto\", p.nombre, "
                + "d.cantidad, d.precio_unitario AS \"precioUnitario\", d.subtotal FROM detalle_pedido d "
                + "JOIN producto p USING (id_producto) WHERE d.id_pedido = ? ORDER BY d.id_detalle_pedido", pedido);
    }

    private static Map<Long, Integer> cantidadesGuardadas(List<Map<String, Object>> partidas) {
        Map<Long, Integer> cantidades = new TreeMap<>();
        for (Map<String, Object> item : partidas) {
            cantidades.merge(id(item, "idProducto"), (Integer) item.get("cantidad"), Math::addExact);
        }
        return cantidades;
    }

    private static Map<Long, Map<String, Object>> productosBloqueados(Connection c, Map<Long, Integer> cantidades)
            throws SQLException {
        Map<Long, Map<String, Object>> productos = new TreeMap<>();
        for (Map.Entry<Long, Integer> item : cantidades.entrySet()) {
            Map<String, Object> producto = fila(c, "SELECT p.nombre, p.stock, p.precio, c.nombre AS categoria "
                    + "FROM producto p JOIN categoria c USING (id_categoria) "
                    + "WHERE p.id_producto = ? AND p.activo AND c.activo FOR UPDATE OF p FOR SHARE OF c", item.getKey());
            if (producto == null) throw OperacionError.conflicto("Un producto del pedido ya no está disponible");
            if (id(producto, "stock") < item.getValue())
                throw OperacionError.conflicto("Stock insuficiente de " + producto.get("nombre"));
            productos.put(item.getKey(), producto);
        }
        return productos;
    }
}
