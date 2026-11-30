
package mx.coffeetec.dao;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import mx.coffeetec.conexion.ConexionDB;

public class AuthIntentosDAO {

    // Maximo de intentos fallidos.
    private static final int MAX_INTENTOS = 5;

    // Consultar si la cuenta esta bloqueada.
    private static final String SQL_BLOQUEADO =
        "SELECT bloqueado_hasta > CURRENT_TIMESTAMP " +
        "AS bloqueado " +
        "FROM public.auth_intentos " +
        "WHERE clave_hash = ?";

    // Registrar fallos de manera atomica.
    private static final String SQL_FALLO =
        "INSERT INTO public.auth_intentos " +
        "(clave_hash, intentos, ventana_inicio, " +
        "bloqueado_hasta, fecha_actualizacion) " +
        "VALUES (?, 1, CURRENT_TIMESTAMP, NULL, " +
        "CURRENT_TIMESTAMP) " +
        "ON CONFLICT (clave_hash) DO UPDATE SET " +

        "intentos = CASE " +
        "WHEN auth_intentos.bloqueado_hasta > " +
        "CURRENT_TIMESTAMP THEN auth_intentos.intentos " +
        "WHEN auth_intentos.ventana_inicio <= " +
        "CURRENT_TIMESTAMP - INTERVAL '15 minutes' " +
        "THEN 1 " +
        "ELSE auth_intentos.intentos + 1 END, " +

        "ventana_inicio = CASE " +
        "WHEN auth_intentos.bloqueado_hasta > " +
        "CURRENT_TIMESTAMP " +
        "THEN auth_intentos.ventana_inicio " +
        "WHEN auth_intentos.ventana_inicio <= " +
        "CURRENT_TIMESTAMP - INTERVAL '15 minutes' " +
        "THEN CURRENT_TIMESTAMP " +
        "ELSE auth_intentos.ventana_inicio END, " +

        "bloqueado_hasta = CASE " +
        "WHEN auth_intentos.bloqueado_hasta > " +
        "CURRENT_TIMESTAMP " +
        "THEN auth_intentos.bloqueado_hasta " +
        "WHEN auth_intentos.ventana_inicio <= " +
        "CURRENT_TIMESTAMP - INTERVAL '15 minutes' " +
        "THEN NULL " +
        "WHEN auth_intentos.intentos + 1 >= ? " +
        "THEN CURRENT_TIMESTAMP + INTERVAL '15 minutes' " +
        "ELSE NULL END, " +

        "fecha_actualizacion = CURRENT_TIMESTAMP";

    private static final String SQL_LIMPIAR =
        "DELETE FROM public.auth_intentos " +
        "WHERE clave_hash = ?";

    // Verificar si un correo tiene bloqueo vigente.
    public boolean estaBloqueado(String correo)
            throws SQLException {

        String clave = generarClave(correo);

        try (Connection conexion = ConexionDB.getConexion();
             PreparedStatement ps =
                     conexion.prepareStatement(SQL_BLOQUEADO)) {

            ps.setString(1, clave);

            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getBoolean("bloqueado");
            }
        }
    }

    // Consultar bloqueo usando una conexion compartida.
    // No cerrar la conexion recibida.
    public boolean estaBloqueado(
            Connection conexion,
            String correo) throws SQLException {

        if (conexion == null) {
            throw new IllegalArgumentException(
                "Se requiere una conexion JDBC"
            );
        }

        String clave = generarClave(correo);

        try (PreparedStatement ps =
                conexion.prepareStatement(SQL_BLOQUEADO)) {

            ps.setString(1, clave);

            try (ResultSet rs = ps.executeQuery()) {

                return rs.next()
                        && rs.getBoolean("bloqueado");
            }
        }
    }



    // Registrar un intento fallido.
    public void registrarFallo(String correo)
            throws SQLException {

        String clave = generarClave(correo);

        try (Connection conexion = ConexionDB.getConexion();
             PreparedStatement ps =
                     conexion.prepareStatement(SQL_FALLO)) {

            ps.setString(1, clave);
            ps.setInt(2, MAX_INTENTOS);
            ps.executeUpdate();
        }
    }

    // Registrar un fallo usando una conexion compartida.
    public void registrarFallo(
            Connection conexion,
            String correo) throws SQLException {

        if (conexion == null) {
            throw new IllegalArgumentException(
                "Se requiere una conexion JDBC"
            );
        }

        if (conexion.getAutoCommit()) {
            throw new SQLException(
                "Se requiere una transaccion activa"
            );
        }

        String clave = generarClave(correo);

        try (PreparedStatement ps =
                conexion.prepareStatement(SQL_FALLO)) {

            ps.setString(1, clave);
            ps.setInt(2, MAX_INTENTOS);
            ps.executeUpdate();
        }
    }

    // Borrar contador tras autenticacion exitosa.
    public void limpiarIntentos(String correo)
            throws SQLException {

        String clave = generarClave(correo);

        try (Connection conexion = ConexionDB.getConexion();
             PreparedStatement ps =
                     conexion.prepareStatement(SQL_LIMPIAR)) {

            ps.setString(1, clave);
            ps.executeUpdate();
        }
    }

    // Limpiar intentos usando una conexion compartida.
    // No cerrar la conexion recibida.

public void limpiarIntentos(
        Connection conexion,
        String correo) throws SQLException {

    if (conexion == null) {
        throw new IllegalArgumentException(
                "Se requiere una conexion JDBC"
        );
    }

    if (conexion.getAutoCommit()) {
        throw new SQLException(
                "Se requiere una transaccion activa"
        );
    }

    String clave = generarClave(correo);

    String sql =
            "UPDATE public.auth_intentos SET " +
            "intentos = 0, " +
            "ventana_inicio = CURRENT_TIMESTAMP, " +
            "bloqueado_hasta = NULL, " +
            "fecha_actualizacion = CURRENT_TIMESTAMP " +
            "WHERE clave_hash = ?";

    try (PreparedStatement ps =
            conexion.prepareStatement(sql)) {

        ps.setString(1, clave);
        ps.executeUpdate();
    }
}


    // Bloquear una cuenta durante una transaccion.
    // La conexion debe tener autoCommit en false.
    public void bloquearCuenta(
            Connection conexion,
            String correo) throws SQLException {

        if (conexion.getAutoCommit()) {
            throw new SQLException(
                "Se requiere una transaccion activa"
            );
        }

        String clave = generarClave(correo);

        // Asegurar que exista el registro.

String sqlInsertar =
    "INSERT INTO public.auth_intentos " +
    "(clave_hash, intentos, ventana_inicio, " +
    "bloqueado_hasta, fecha_actualizacion) " +
    "VALUES (?, 0, CURRENT_TIMESTAMP, NULL, " +
    "CURRENT_TIMESTAMP) " +
    "ON CONFLICT (clave_hash) DO NOTHING";


        try (PreparedStatement ps =
                conexion.prepareStatement(sqlInsertar)) {

            ps.setString(1, clave);
            ps.executeUpdate();
        }

        // Bloquear la fila hasta COMMIT o ROLLBACK.
        String sqlBloquear =
            "SELECT clave_hash " +
            "FROM public.auth_intentos " +
            "WHERE clave_hash = ? " +
            "FOR UPDATE";

        try (PreparedStatement ps =
                conexion.prepareStatement(sqlBloquear)) {

            ps.setString(1, clave);

            try (ResultSet rs = ps.executeQuery()) {

                if (!rs.next()) {
                    throw new SQLException(
                        "No se pudo bloquear la cuenta"
                    );
                }
            }
        }
    }


    // Crear identificador HMAC sin almacenar el correo.
    private String generarClave(String correo) {

        if (correo == null || correo.isBlank()) {
            throw new IllegalArgumentException(
                "El correo no puede estar vacio"
            );
        }

        String secreto = System.getenv(
                "COFFEETEC_AUTH_LIMIT_SECRET"
        );

        if (secreto == null || secreto.length() < 32) {
            throw new IllegalStateException(
                "Falta configurar COFFEETEC_AUTH_LIMIT_SECRET"
            );
        }

        try {
            Mac mac = Mac.getInstance("HmacSHA256");

            mac.init(new SecretKeySpec(
                secreto.getBytes(StandardCharsets.UTF_8),
                "HmacSHA256"
            ));

            String normalizado = correo.trim()
                    .toLowerCase(Locale.ROOT);

            byte[] resultado = mac.doFinal(
                ("cuenta:" + normalizado)
                    .getBytes(StandardCharsets.UTF_8)
            );

            StringBuilder hex = new StringBuilder();

            for (byte b : resultado) {
                hex.append(String.format("%02x", b & 0xff));
            }

            return hex.toString();

        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(
                "No se pudo generar la clave HMAC", ex
            );
        }
    }
}
