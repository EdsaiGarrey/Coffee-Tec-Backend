package mx.coffeetec.operacion;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import static mx.coffeetec.operacion.OperacionJdbc.*;

public final class ReportesOperaciones {
    private static final ZoneId ZONA = ZoneId.of("America/Mexico_City");

    private ReportesOperaciones() {}

    public static Map<String, Object> ventas(Connection c, LocalDate desde, LocalDate hasta) throws SQLException {
        LocalDate hoy = LocalDate.now(ZONA);
        LocalDate fin = hasta == null ? hoy : hasta;
        LocalDate inicio = desde == null ? fin.minusDays(6) : desde;
        long dias = ChronoUnit.DAYS.between(inicio, fin);
        if (dias < 0 || dias >= 366 || fin.isAfter(hoy)) throw OperacionError.datos("Indica un periodo válido de hasta 366 días");

        var primera = inicio.atStartOfDay(ZONA).toOffsetDateTime();
        var siguiente = fin.plusDays(1).atStartOfDay(ZONA).toOffsetDateTime();
        var diasVenta = filas(c, "WITH ventas_dia AS (SELECT (fecha_hora AT TIME ZONE 'America/Mexico_City')::date AS dia, "
                + "SUM(total) AS importe, count(*) AS ventas "
                + "FROM venta WHERE estado = 'pagada' AND fecha_hora >= ? AND fecha_hora < ? GROUP BY 1) "
                + "SELECT (?::date + s.n)::text AS fecha, COALESCE(v.importe, 0) AS importe, COALESCE(v.ventas, 0) AS ventas "
                + "FROM generate_series(0, ?) AS s(n) LEFT JOIN ventas_dia v ON v.dia = ?::date + s.n ORDER BY s.n",
                primera, siguiente, inicio, (int) dias, inicio);
        var categorias = filas(c, "SELECT COALESCE(d.categoria_registrada, cat.nombre, 'Sin categoría') AS categoria, "
                + "SUM(d.subtotal) AS importe, SUM(d.cantidad) AS unidades "
                + "FROM venta v JOIN detalle_venta d USING (id_venta) "
                + "JOIN detalle_pedido dp USING (id_detalle_pedido) "
                + "LEFT JOIN producto p USING (id_producto) LEFT JOIN categoria cat USING (id_categoria) "
                + "WHERE v.estado = 'pagada' AND v.fecha_hora >= ? AND v.fecha_hora < ? "
                + "GROUP BY 1 ORDER BY 2 DESC, 1", primera, siguiente);
        var pagos = filas(c, "SELECT d.metodo, SUM(d.monto) AS importe FROM venta v JOIN pago p USING (id_venta) "
                + "JOIN detalle_pago d USING (id_pago) WHERE v.estado = 'pagada' AND p.estado = 'completado' "
                + "AND v.fecha_hora >= ? AND v.fecha_hora < ? GROUP BY 1 ORDER BY 1", primera, siguiente);
        return Map.of("desde", inicio.toString(), "hasta", fin.toString(), "zonaHoraria", ZONA.getId(),
                "dias", diasVenta, "categorias", categorias, "metodos", pagos);
    }
}
