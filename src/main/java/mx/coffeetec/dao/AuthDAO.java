
package mx.coffeetec.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import mx.coffeetec.conexion.ConexionDB;
import mx.coffeetec.seguridad.PasswordUtil;

public class AuthDAO {

    private static final String SQL_LOGIN =
        "SELECT u.id_usuario, " +
        "u.nombre_usuario, " +
        "u.correo, " +
        "u.contrasena_hash, " +
        "u.debe_cambiar_clave, " +
        "r.nombre AS rol " +
        "FROM public.usuario u " +
        "INNER JOIN public.rol r " +
        "ON u.id_rol = r.id_rol " +
        "WHERE LOWER(u.correo) = LOWER(?) " +
        "AND u.activo = TRUE " +
        "AND r.activo = TRUE " +
        "LIMIT 1";


    // Mantener compatibilidad con el login actual.
    public UsuarioAutenticado autenticar(
            String correo,
            String contrasena) throws SQLException {

        try (Connection conexion =
                ConexionDB.getConexion()) {

            return autenticar(
                conexion,
                correo,
                contrasena
            );
        }
    }

    // Autenticar utilizando una conexion compartida.
    // Esta version NO cierra la conexion recibida.
    public UsuarioAutenticado autenticar(
            Connection conexion,
            String correo,
            String contrasena) throws SQLException {

        if (conexion == null) {
            throw new IllegalArgumentException(
                "Se requiere una conexion JDBC"
            );
        }

        if (correo == null || correo.isBlank()
                || contrasena == null
                || contrasena.isEmpty()) {
            return null;
        }

        try (PreparedStatement ps =
                conexion.prepareStatement(SQL_LOGIN)) {

            ps.setString(1, correo.trim());

            try (ResultSet rs = ps.executeQuery()) {

                if (!rs.next()) {
                    return null;
                }

                String hash =
                        rs.getString("contrasena_hash");

                if (!PasswordUtil.verifyPassword(
                        contrasena, hash)) {
                    return null;
                }

                return new UsuarioAutenticado(
                    rs.getLong("id_usuario"),
                    rs.getString("nombre_usuario"),
                    rs.getString("correo"),
                    rs.getString("rol"),
                    rs.getBoolean("debe_cambiar_clave")
                );
            }
        }
    }


    public static class UsuarioAutenticado {

        private final long idUsuario;
        private final String nombreUsuario;
        private final String correo;
        private final String rol;
        private final boolean debeCambiarClave;

        public UsuarioAutenticado(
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
