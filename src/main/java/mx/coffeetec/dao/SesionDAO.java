
package mx.coffeetec.dao;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Base64;

import mx.coffeetec.conexion.ConexionDB;

public class SesionDAO {

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final String SQL_CREAR =
        "INSERT INTO public.sesion_auth " +
        "(id_usuario, token_hash, fecha_expiracion) " +
        "VALUES (?, ?, CURRENT_TIMESTAMP + INTERVAL '8 hours')";

    private static final String SQL_VALIDAR =
        "SELECT u.id_usuario, u.nombre_usuario, " +
        "u.correo, r.nombre AS rol, u.debe_cambiar_clave " +
        "FROM public.sesion_auth s " +
        "INNER JOIN public.usuario u " +
        "ON s.id_usuario = u.id_usuario " +
        "INNER JOIN public.rol r " +
        "ON u.id_rol = r.id_rol " +
        "WHERE s.token_hash = ? " +
        "AND s.fecha_expiracion > CURRENT_TIMESTAMP " +
        "AND s.fecha_revocacion IS NULL " +
        "AND u.activo = TRUE " +
        "AND r.activo = TRUE";

    private static final String SQL_CERRAR =
        "UPDATE public.sesion_auth " +
        "SET fecha_revocacion = CURRENT_TIMESTAMP " +
        "WHERE token_hash = ? " +
        "AND fecha_revocacion IS NULL";


    // Crear sesion utilizando una conexion propia.
    // Mantiene compatibilidad con el codigo existente.
    public String crearSesion(long idUsuario)
            throws SQLException {

        try (Connection conexion =
                ConexionDB.getConexion()) {

            return crearSesion(
                conexion,
                idUsuario
            );
        }
    }

    // Crear sesion utilizando una conexion compartida.
    // No cerrar ni confirmar la conexion recibida.
    public String crearSesion(
            Connection conexion,
            long idUsuario) throws SQLException {

        if (conexion == null) {
            throw new IllegalArgumentException(
                "Se requiere una conexion JDBC"
            );
        }

        // Generar un token aleatorio seguro.
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);

        String token = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);

        // Almacenar solamente el hash del token.
        String hash = hashToken(token);

        try (PreparedStatement ps =
                conexion.prepareStatement(SQL_CREAR)) {

            ps.setLong(1, idUsuario);
            ps.setString(2, hash);

            ps.executeUpdate();
        }

        // El servlet debera confirmar la transaccion
        // antes de entregar el token al cliente.
        return token;
    }


    public UsuarioSesion validarSesion(String token)
            throws SQLException {

        if (!tokenValido(token)) {
            return null;
        }

        String hash = hashToken(token);

        try (Connection conexion = ConexionDB.getConexion();
             PreparedStatement ps =
                     conexion.prepareStatement(SQL_VALIDAR)) {

            ps.setString(1, hash);

            try (ResultSet rs = ps.executeQuery()) {

                if (!rs.next()) {
                    return null;
                }

                return new UsuarioSesion(
                    rs.getLong("id_usuario"),
                    rs.getString("nombre_usuario"),
                    rs.getString("correo"),
                    rs.getString("rol"),
                    rs.getBoolean("debe_cambiar_clave")
                );
            }
        }
    }

    public void cerrarSesion(String token) throws SQLException {

        if (!tokenValido(token)) {
            return;
        }

        try (Connection conexion = ConexionDB.getConexion();
             PreparedStatement ps =
                     conexion.prepareStatement(SQL_CERRAR)) {

            ps.setString(1, hashToken(token));
            ps.executeUpdate();
        }
    }

    private static boolean tokenValido(String token) {
        return token != null
                && token.matches("[A-Za-z0-9_-]{43}");
    }

    private static String hashToken(String token) {

        try {
            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(
                token.getBytes(StandardCharsets.UTF_8)
            );

            char[] hex = "0123456789abcdef".toCharArray();
            char[] resultado = new char[hash.length * 2];

            for (int i = 0; i < hash.length; i++) {
                int valor = hash[i] & 0xff;
                resultado[i * 2] = hex[valor >>> 4];
                resultado[i * 2 + 1] = hex[valor & 0x0f];
            }

            return new String(resultado);

        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(
                "SHA-256 no disponible", e
            );
        }
    }

    public static class UsuarioSesion {

        private final long idUsuario;
        private final String nombreUsuario;
        private final String correo;
        private final String rol;
        private final boolean debeCambiarClave;

        public UsuarioSesion(
                long idUsuario,
                String nombreUsuario,
                String correo,
                String rol,
                boolean debeCambiarClave) {

            this.idUsuario = idUsuario;
            this.nombreUsuario = nombreUsuario;
            this.correo = correo;
            this.rol = rol;
            this.debeCambiarClave = debeCambiarClave;
        }

        public long getIdUsuario() {
            return idUsuario;
        }

        public String getNombreUsuario() {
            return nombreUsuario;
        }

        public String getCorreo() {
            return correo;
        }

        public String getRol() {
            return rol;
        }

        public boolean isDebeCambiarClave() {
            return debeCambiarClave;
        }
    }
}
