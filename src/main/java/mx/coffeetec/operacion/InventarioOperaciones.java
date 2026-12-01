package mx.coffeetec.operacion;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import static mx.coffeetec.operacion.DatosOperacion.*;
import static mx.coffeetec.operacion.OperacionJdbc.*;

public final class InventarioOperaciones {
    private InventarioOperaciones() {}

    public static Map<String, Object> registrar(Connection c, long usuario, JsonNode datos) throws SQLException {
        campos(datos, "idInsumo", "tipo", "cantidad", "motivo");
        long insumo = identificador(datos, "idInsumo", true);
        String tipo = opcion(datos, "tipo", "entrada", "salida", "ajuste");
        BigDecimal cantidad = decimal(datos, "cantidad", 3, "ajuste".equals(tipo));
        String motivo = texto(datos, "motivo", 40, true);
        return movimiento(c, usuario, insumo, tipo, cantidad, motivo, null, false);
    }

    static void consumir(Connection c, long usuario, long venta, long pedido) throws SQLException {
        List<Map<String, Object>> insumos = filas(c,
                "SELECT r.id_insumo, SUM(r.cantidad_necesaria * d.cantidad) AS cantidad "
                + "FROM detalle_pedido d JOIN detalle_insumo_producto r USING (id_producto) "
                + "WHERE d.id_pedido = ? GROUP BY r.id_insumo ORDER BY r.id_insumo", pedido);
        for (Map<String, Object> insumo : insumos) {
            movimiento(c, usuario, id(insumo, "id_insumo"), "salida", (BigDecimal) insumo.get("cantidad"),
                    "Venta #" + venta, venta, false);
        }
    }

    static void reintegrar(Connection c, long usuario, long venta) throws SQLException {
        List<Map<String, Object>> insumos = filas(c,
                "SELECT id_insumo, SUM(cantidad) AS cantidad FROM movimiento_inventario "
                + "WHERE id_venta = ? AND tipo = 'salida' GROUP BY id_insumo ORDER BY id_insumo", venta);
        for (Map<String, Object> insumo : insumos) {
            movimiento(c, usuario, id(insumo, "id_insumo"), "entrada", (BigDecimal) insumo.get("cantidad"),
                    "Reintegro venta #" + venta, venta, true);
        }
    }

    private static Map<String, Object> movimiento(Connection c, long usuario, long insumo, String tipo,
            BigDecimal cantidad, String motivo, Long venta, boolean permiteInactivo) throws SQLException {
        Map<String, Object> fila = fila(c, "SELECT nombre, stock_actual, activo FROM insumo WHERE id_insumo = ? FOR UPDATE", insumo);
        if (fila == null) throw new OperacionError(404, "Insumo no encontrado");
        if (!permiteInactivo && !Boolean.TRUE.equals(fila.get("activo")))
            throw OperacionError.conflicto("Insumo inactivo: " + fila.get("nombre"));
        BigDecimal anterior = (BigDecimal) fila.get("stock_actual");
        BigDecimal nuevo;
        switch (tipo) {
            case "entrada": nuevo = anterior.add(cantidad); break;
            case "salida": nuevo = anterior.subtract(cantidad); break;
            default: nuevo = cantidad;
        }
        if (nuevo.signum() < 0) throw OperacionError.conflicto("Stock insuficiente de " + fila.get("nombre"));
        if (nuevo.compareTo(BigDecimal.TEN.pow(11)) >= 0)
            throw OperacionError.conflicto("El stock excede el máximo permitido");
        BigDecimal diferencia = nuevo.subtract(anterior).abs();
        if (diferencia.signum() == 0) throw OperacionError.conflicto("El stock ya coincide con el ajuste");
        cambiar(c, "UPDATE insumo SET stock_actual = ? WHERE id_insumo = ?", nuevo, insumo);
        long movimiento = insertarId(c, "INSERT INTO movimiento_inventario "
                + "(id_insumo, id_usuario, id_venta, tipo, cantidad, motivo, stock_anterior, stock_posterior) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id_movimiento",
                insumo, usuario, venta, tipo, diferencia, motivo, anterior, nuevo);
        return Map.of("idMovimiento", movimiento, "idInsumo", insumo, "stockAnterior", anterior, "stockPosterior", nuevo);
    }
}
