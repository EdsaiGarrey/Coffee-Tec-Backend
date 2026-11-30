
package mx.coffeetec.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import mx.coffeetec.seguridad.IpHashUtil;

public class AuthIntentosIpDAO {

    // Limite provisional por IP.
    private static final int MAX_INTENTOS = 20;

    // Consultar si una IP tiene bloqueo vigente.
    private static final String SQL_BLOQUEADO =
        "SELECT COALESCE(" +
        "bloqueado_hasta > clock_timestamp(), FALSE) " +
        "AS bloqueada " +
        "FROM public.auth_intentos_ip " +
        "WHERE clave_hash = ?";

    // Registrar un intento de forma atomica.
    private static final String SQL_FALLO =
        "INSERT INTO public.auth_intentos_ip " +
        "(clave_hash, intentos, ventana_inicio, " +
        "bloqueado_hasta, fecha_actualizacion) " +
        "VALUES (?, 1, clock_timestamp(), NULL, " +
        "clock_timestamp()) " +

        "ON CONFLICT (clave_hash) DO UPDATE SET " +

        "intentos = CASE " +
        "WHEN auth_intentos_ip.bloqueado_hasta > " +
        "clock_timestamp() " +
        "THEN auth_intentos_ip.intentos " +
        "WHEN auth_intentos_ip.ventana_inicio <= " +
        "clock_timestamp() - INTERVAL '15 minutes' " +
        "THEN 1 " +
        "ELSE LEAST(auth_intentos_ip.intentos + 1, ?) " +
        "END, " +

        "ventana_inicio = CASE " +
        "WHEN auth_intentos_ip.bloqueado_hasta > " +
        "clock_timestamp() " +
        "THEN auth_intentos_ip.ventana_inicio " +
        "WHEN auth_intentos_ip.ventana_inicio <= " +
        "clock_timestamp() - INTERVAL '15 minutes' " +
        "THEN clock_timestamp() " +
        "ELSE auth_intentos_ip.ventana_inicio " +
        "END, " +

        "bloqueado_hasta = CASE " +
        "WHEN auth_intentos_ip.bloqueado_hasta > " +
        "clock_timestamp() " +
        "THEN auth_intentos_ip.bloqueado_hasta " +
        "WHEN auth_intentos_ip.ventana_inicio <= " +
        "clock_timestamp() - INTERVAL '15 minutes' " +
        "THEN NULL " +
        "WHEN auth_intentos_ip.intentos + 1 >= ? " +
        "THEN clock_timestamp() + INTERVAL '15 minutes' " +
        "ELSE NULL " +
        "END, " +

        "fecha_actualizacion = clock_timestamp() " +

        "RETURNING " +
        "(bloqueado_hasta > clock_timestamp()) " +
        "AS bloqueada";

    // Comprobar bloqueo usando una conexion compartida.
    public boolean estaBloqueada(
            Connection conexion,
            String ip) throws SQLException {

        validarConexion(conexion);

        String clave = IpHashUtil.generarClave(ip);

        try (PreparedStatement ps =
                conexion.prepareStatement(SQL_BLOQUEADO)) {

            ps.setString(1, clave);

            try (ResultSet rs = ps.executeQuery()) {
                return rs.next()
                        && rs.getBoolean("bloqueada");
            }
        }
    }

    // Registrar fallo usando la misma transaccion.
    // Devuelve true si queda bloqueada.
    public boolean registrarFallo(
            Connection conexion,
            String ip) throws SQLException {

        validarConexion(conexion);

        if (conexion.getAutoCommit()) {
            throw new SQLException(
                "Se requiere una transaccion activa"
            );
        }

        String clave = IpHashUtil.generarClave(ip);

        try (PreparedStatement ps =
                conexion.prepareStatement(SQL_FALLO)) {

            ps.setString(1, clave);
            ps.setInt(2, MAX_INTENTOS);
            ps.setInt(3, MAX_INTENTOS);

            try (ResultSet rs = ps.executeQuery()) {

                if (!rs.next()) {
                    throw new SQLException(
                        "No se pudo registrar el intento por IP"
                    );
                }

                return rs.getBoolean("bloqueada");
            }
        }
    }

    // Validar conexion sin cerrarla.
    private void validarConexion(Connection conexion) {

        if (conexion == null) {
            throw new IllegalArgumentException(
                "Se requiere una conexion JDBC"
            );
        }
    }
}
