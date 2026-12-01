package mx.coffeetec.operacion;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mx.coffeetec.conexion.ConexionDB;

/** Consultas JDBC parametrizadas sobre la conexión que posee la unidad de trabajo. */
public final class OperacionJdbc {
    private OperacionJdbc() {}

    @FunctionalInterface
    public interface Trabajo<T> {
        T ejecutar(Connection conexion) throws SQLException;
    }

    public static <T> T transaccion(boolean soloLectura, Trabajo<T> trabajo) throws SQLException {
        try (Connection conexion = ConexionDB.getConexion()) {
            if (soloLectura) {
                conexion.setReadOnly(true);
                conexion.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            }
            conexion.setAutoCommit(false);
            try {
                T resultado = trabajo.ejecutar(conexion);
                conexion.commit();
                return resultado;
            } catch (SQLException | RuntimeException error) {
                try {
                    conexion.rollback();
                } catch (SQLException fallo) {
                    error.addSuppressed(fallo);
                }
                throw error;
            }
        }
    }

    public static List<Map<String, Object>> filas(Connection c, String sql, Object... valores)
            throws SQLException {
        try (PreparedStatement ps = preparar(c, sql, valores); ResultSet rs = ps.executeQuery()) {
            ResultSetMetaData meta = rs.getMetaData();
            List<Map<String, Object>> resultado = new ArrayList<>();
            while (rs.next()) {
                Map<String, Object> fila = new LinkedHashMap<>();
                for (int i = 1; i <= meta.getColumnCount(); i++) {
                    Object valor = rs.getObject(i);
                    if (valor instanceof Timestamp) valor = ((Timestamp) valor).toInstant().toString();
                    if (valor instanceof java.sql.Date) valor = valor.toString();
                    fila.put(meta.getColumnLabel(i), valor);
                }
                resultado.add(fila);
            }
            return resultado;
        }
    }

    public static Map<String, Object> fila(Connection c, String sql, Object... valores) throws SQLException {
        List<Map<String, Object>> resultado = filas(c, sql, valores);
        return resultado.isEmpty() ? null : resultado.get(0);
    }

    public static int cambiar(Connection c, String sql, Object... valores) throws SQLException {
        try (PreparedStatement ps = preparar(c, sql, valores)) {
            return ps.executeUpdate();
        }
    }

    public static long insertarId(Connection c, String sql, Object... valores) throws SQLException {
        try (PreparedStatement ps = preparar(c, sql, valores); ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) throw new SQLException("Falta el identificador del registro insertado");
            return rs.getLong(1);
        }
    }

    static long id(Map<String, Object> fila, String campo) {
        return ((Number) fila.get(campo)).longValue();
    }

    private static PreparedStatement preparar(Connection c, String sql, Object[] valores) throws SQLException {
        PreparedStatement ps = c.prepareStatement(sql);
        try {
            for (int i = 0; i < valores.length; i++) ps.setObject(i + 1, valores[i]);
            return ps;
        } catch (SQLException e) {
            try {
                ps.close();
            } catch (SQLException fallo) {
                e.addSuppressed(fallo);
            }
            throw e;
        }
    }
}
