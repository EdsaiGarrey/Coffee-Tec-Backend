package mx.coffeetec.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;

import mx.coffeetec.conexion.ConexionDB;
import mx.coffeetec.seguridad.PasswordUtil;

public final class RegistroUsuarioDAO {

    public long registrar(
            String nombre,
            String usuario,
            String correo,
            String contrasena,
            String rol) throws SQLException {

        if (nombre == null || usuario == null
                || correo == null || rol == null) {
            throw new IllegalArgumentException("Faltan datos");
        }

        nombre = nombre.trim();
        usuario = usuario.trim();
        correo = correo.trim().toLowerCase(Locale.ROOT);
        rol = rol.trim().toLowerCase(Locale.ROOT);

        if (nombre.isEmpty() || nombre.length() > 40
                || !usuario.matches("[A-Za-z0-9._-]{3,40}")
                || correo.length() > 40
                || !correo.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")
                || (!rol.equals("gerente") && !rol.equals("empleado"))) {
            throw new IllegalArgumentException("Datos invalidos");
        }

        String hash = PasswordUtil.hashPassword(contrasena);

        try (Connection con = ConexionDB.getConexion()) {
            con.setAutoCommit(false);

            try {
                short idRol;

                String sqlRol =
                    "SELECT id_rol FROM public.rol " +
                    "WHERE nombre = ? AND activo = TRUE";

                try (PreparedStatement ps =
                        con.prepareStatement(sqlRol)) {
                    ps.setString(1, rol);

                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw new IllegalArgumentException(
                                "Rol no disponible"
                            );
                        }
                        idRol = rs.getShort(1);
                    }
                }

                String sqlEmpleado =
                    "INSERT INTO public.empleado (nombre, puesto) " +
                    "VALUES (?, ?) RETURNING id_empleado";

                long idEmpleado;

                try (PreparedStatement ps =
                        con.prepareStatement(sqlEmpleado)) {
                    ps.setString(1, nombre);
                    ps.setString(
                        2, rol.equals("gerente") ? "Gerente" : "Empleado"
                    );

                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw new SQLException(
                                "No se registro el empleado"
                            );
                        }
                        idEmpleado = rs.getLong(1);
                    }
                }

                String sqlUsuario =
                    "INSERT INTO public.usuario " +
                    "(id_empleado, id_rol, nombre_usuario, " +
                    "correo, contrasena_hash, activo, debe_cambiar_clave) " +
                    "VALUES (?, ?, ?, ?, ?, TRUE, TRUE) " +
                    "RETURNING id_usuario";

                long idUsuario;

                try (PreparedStatement ps =
                        con.prepareStatement(sqlUsuario)) {
                    ps.setLong(1, idEmpleado);
                    ps.setShort(2, idRol);
                    ps.setString(3, usuario);
                    ps.setString(4, correo);
                    ps.setString(5, hash);

                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw new SQLException(
                                "No se registro el usuario"
                            );
                        }
                        idUsuario = rs.getLong(1);
                    }
                }

                con.commit();
                return idUsuario;

            } catch (SQLException | RuntimeException ex) {
                try {
                    con.rollback();
                } catch (SQLException rollbackEx) {
                    ex.addSuppressed(rollbackEx);
                }
                throw ex;
            }
        }
    }
}