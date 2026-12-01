package mx.coffeetec.operacion;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static mx.coffeetec.operacion.DatosOperacion.*;
import static mx.coffeetec.operacion.OperacionJdbc.*;

public final class CajaOperaciones {
    private static final String TURNO = "SELECT t.id_turno AS \"idTurno\", t.id_caja AS \"idCaja\", "
            + "ca.nombre AS caja, t.id_usuario_apertura AS \"idUsuarioApertura\", "
            + "COALESCE(e.nombre, u.nombre_usuario) AS responsable, "
            + "t.fecha_apertura AS \"fechaApertura\", t.fecha_cierre AS \"fechaCierre\", "
            + "t.saldo_inicial AS \"saldoInicial\", t.saldo_esperado AS \"saldoEsperado\", "
            + "t.saldo_contado AS \"saldoContado\" "
            + "FROM turno_caja t JOIN caja ca USING (id_caja) "
            + "JOIN usuario u ON u.id_usuario = t.id_usuario_apertura "
            + "LEFT JOIN empleado e ON e.id_empleado = u.id_empleado ";

    private CajaOperaciones() {}

    public static List<Map<String, Object>> cajas(Connection c) throws SQLException {
        return filas(c, "SELECT id_caja AS \"idCaja\", nombre, estado FROM caja ORDER BY nombre");
    }

    public static Map<String, Object> crearCaja(Connection c, JsonNode datos) throws SQLException {
        campos(datos, "nombre");
        long caja = insertarId(c, "INSERT INTO caja (nombre) VALUES (?) RETURNING id_caja",
                texto(datos, "nombre", 40, true));
        return fila(c, "SELECT id_caja AS \"idCaja\", nombre, estado FROM caja WHERE id_caja = ?", caja);
    }

    public static List<Map<String, Object>> turnos(Connection c, long usuario, boolean supervisor, Long antes, boolean abiertos)
            throws SQLException {
        return filas(c, TURNO + "WHERE (? OR t.id_usuario_apertura = ?) "
                + "AND t.id_turno <= ? AND (NOT ? OR t.fecha_cierre IS NULL) ORDER BY t.id_turno DESC LIMIT 50",
                supervisor, usuario, antes == null ? Long.MAX_VALUE : antes - 1, abiertos);
    }

    public static Map<String, Object> consultar(Connection c, long turno, long usuario, boolean supervisor)
            throws SQLException {
        Map<String, Object> registro = exigirTurno(fila(c, TURNO + "WHERE t.id_turno = ?", turno), usuario, supervisor);
        List<Map<String, Object>> movimientos = filas(c,
                "SELECT m.id_movimiento_caja AS \"idMovimientoCaja\", m.fecha_hora AS \"fechaHora\", "
                + "m.tipo, m.concepto, m.monto, COALESCE(d.metodo, 'efectivo') AS metodo "
                + "FROM movimiento_caja m LEFT JOIN detalle_pago d USING (id_detalle_pago) "
                + "WHERE m.id_turno = ? ORDER BY m.id_movimiento_caja DESC", turno);
        Map<String, BigDecimal> porMetodo = new LinkedHashMap<>();
        for (String metodo : List.of("efectivo", "tarjeta", "transferencia", "otro")) {
            porMetodo.put(metodo, BigDecimal.ZERO);
        }
        for (Map<String, Object> mov : movimientos) {
            BigDecimal importe = (BigDecimal) mov.get("monto");
            porMetodo.merge((String) mov.get("metodo"), "ingreso".equals(mov.get("tipo")) ? importe : importe.negate(),
                    BigDecimal::add);
        }
        BigDecimal esperado = (BigDecimal) registro.get("saldoEsperado");
        if (esperado == null) {
            esperado = ((BigDecimal) registro.get("saldoInicial")).add(porMetodo.get("efectivo"));
            registro.put("saldoEsperado", esperado);
        }
        if (registro.get("saldoContado") != null) {
            registro.put("diferencia", ((BigDecimal) registro.get("saldoContado")).subtract(esperado));
        }
        registro.put("porMetodo", porMetodo);
        registro.put("movimientos", movimientos);
        return registro;
    }

    public static Map<String, Object> abrir(Connection c, long usuario, JsonNode datos) throws SQLException {
        campos(datos, "idCaja", "saldoInicial");
        long caja = identificador(datos, "idCaja", true);
        BigDecimal inicial = decimal(datos, "saldoInicial", 2, true);
        Map<String, Object> fisica = fila(c, "SELECT estado FROM caja WHERE id_caja = ? FOR UPDATE", caja);
        if (fisica == null) throw new OperacionError(404, "Caja no encontrada");
        if (!"cerrada".equals(fisica.get("estado"))) throw OperacionError.conflicto("La caja ya está abierta");
        if (propio(c, usuario, false) != null) throw OperacionError.conflicto("Ya tienes un turno abierto");
        long turno = insertarId(c, "INSERT INTO turno_caja (id_caja, id_usuario_apertura, saldo_inicial) "
                + "VALUES (?, ?, ?) RETURNING id_turno", caja, usuario, inicial);
        cambiar(c, "UPDATE caja ca SET estado = 'abierta', fecha_apertura = t.fecha_apertura, "
                + "fecha_cierre = NULL, saldo_inicial = t.saldo_inicial, saldo_final = NULL, "
                + "id_usuario_apertura = t.id_usuario_apertura, id_usuario_cierre = NULL "
                + "FROM turno_caja t WHERE ca.id_caja = t.id_caja AND t.id_turno = ?", turno);
        return consultar(c, turno, usuario, false);
    }

    public static Map<String, Object> cerrar(Connection c, long turno, long usuario, boolean supervisor, JsonNode datos)
            throws SQLException {
        campos(datos, "saldoContado");
        BigDecimal contado = decimal(datos, "saldoContado", 2, true);
        Map<String, Object> abierto = bloquearTurno(c, turno, usuario, supervisor);
        BigDecimal esperado = saldo(c, abierto);
        cambiar(c, "UPDATE turno_caja SET fecha_cierre = clock_timestamp(), id_usuario_cierre = ?, "
                + "saldo_esperado = ?, saldo_contado = ? WHERE id_turno = ?", usuario, esperado, contado, turno);
        cambiar(c, "UPDATE caja ca SET estado = 'cerrada', fecha_cierre = t.fecha_cierre, "
                + "id_usuario_cierre = t.id_usuario_cierre, saldo_final = t.saldo_contado "
                + "FROM turno_caja t WHERE ca.id_caja = t.id_caja AND t.id_turno = ?", turno);
        return consultar(c, turno, usuario, supervisor);
    }

    public static Map<String, Object> movimientoManual(Connection c, long turno, long usuario, JsonNode datos)
            throws SQLException {
        campos(datos, "tipo", "concepto", "monto");
        String tipo = opcion(datos, "tipo", "ingreso", "egreso");
        String concepto = texto(datos, "concepto", 40, true);
        BigDecimal monto = decimal(datos, "monto", 2, false);
        Map<String, Object> abierto = bloquearTurno(c, turno, usuario, true);
        if ("egreso".equals(tipo)) verificarEfectivo(c, abierto, monto);
        else verificarIngreso(c, abierto, monto);
        movimiento(c, abierto, usuario, null, tipo, concepto, monto);
        return consultar(c, turno, usuario, true);
    }

    static Map<String, Object> propio(Connection c, long usuario, boolean bloquear) throws SQLException {
        return fila(c, "SELECT id_turno AS \"idTurno\", id_caja AS \"idCaja\", saldo_inicial AS \"saldoInicial\" "
                + "FROM turno_caja WHERE id_usuario_apertura = ? AND fecha_cierre IS NULL"
                + (bloquear ? " FOR UPDATE" : ""), usuario);
    }

    static Map<String, Object> exigirPropio(Connection c, long usuario) throws SQLException {
        Map<String, Object> turno = propio(c, usuario, true);
        if (turno == null) throw OperacionError.conflicto("Abre tu turno de caja antes de cobrar o devolver");
        return turno;
    }

    private static Map<String, Object> exigirTurno(Map<String, Object> turno, long usuario, boolean supervisor) {
        if (turno == null || (!supervisor && id(turno, "idUsuarioApertura") != usuario))
            throw new OperacionError(404, "Turno no encontrado");
        return turno;
    }

    private static Map<String, Object> bloquearTurno(Connection c, long turno, long usuario, boolean supervisor)
            throws SQLException {
        Map<String, Object> registro = exigirTurno(fila(c, TURNO + "WHERE t.id_turno = ? FOR UPDATE OF t", turno),
                usuario, supervisor);
        if (registro.get("fechaCierre") != null) throw OperacionError.conflicto("El turno ya está cerrado");
        return registro;
    }

    private static BigDecimal saldo(Connection c, Map<String, Object> turno) throws SQLException {
        Map<String, Object> neto = fila(c,
                "SELECT COALESCE(SUM(CASE m.tipo WHEN 'ingreso' THEN m.monto ELSE -m.monto END), 0) AS neto "
                + "FROM movimiento_caja m LEFT JOIN detalle_pago d USING (id_detalle_pago) "
                + "WHERE m.id_turno = ? AND COALESCE(d.metodo, 'efectivo') = 'efectivo'", id(turno, "idTurno"));
        return ((BigDecimal) turno.get("saldoInicial")).add((BigDecimal) neto.get("neto"));
    }

    static void verificarEfectivo(Connection c, Map<String, Object> turno, BigDecimal monto) throws SQLException {
        if (saldo(c, turno).compareTo(monto) < 0) throw OperacionError.conflicto("Efectivo insuficiente en el turno");
    }

    static void verificarIngreso(Connection c, Map<String, Object> turno, BigDecimal monto) throws SQLException {
        if (saldo(c, turno).add(monto).compareTo(BigDecimal.TEN.pow(12)) >= 0)
            throw OperacionError.conflicto("El efectivo supera el máximo permitido. Realiza el corte de caja");
    }

    static void movimiento(Connection c, Map<String, Object> turno, long usuario, Long detalle,
            String tipo, String concepto, BigDecimal monto) throws SQLException {
        cambiar(c, "INSERT INTO movimiento_caja (id_caja, id_turno, id_usuario, id_detalle_pago, tipo, concepto, monto) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)", id(turno, "idCaja"), id(turno, "idTurno"),
                usuario, detalle, tipo, concepto, monto);
    }
}
