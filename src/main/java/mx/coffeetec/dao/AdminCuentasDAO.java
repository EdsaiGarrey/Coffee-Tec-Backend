package mx.coffeetec.dao;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Map;
import mx.coffeetec.operacion.OperacionError;
import mx.coffeetec.seguridad.PasswordUtil;

import static mx.coffeetec.operacion.OperacionJdbc.*;

public final class AdminCuentasDAO {
    public void editar(long id, String nombre, String usuario, String correo, String rol, boolean activo)
            throws SQLException {
        String correoNormalizado = correo.toLowerCase(Locale.ROOT);
        if (!usuario.matches("[A-Za-z0-9._-]{3,40}") || !correoNormalizado.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"))
            throw OperacionError.datos("Nombre de usuario o correo inválido");
        transaccion(false, c -> {
            Map<String, Object> cuenta = editable(c, id);
            if (!activo && fila(c, "SELECT id_turno FROM turno_caja WHERE id_usuario_apertura = ? AND fecha_cierre IS NULL", id) != null)
                throw OperacionError.conflicto("Cierra el turno de caja antes de desactivar la cuenta");
            Map<String, Object> nuevoRol = fila(c, "SELECT id_rol FROM rol WHERE nombre = ? AND activo", rol);
            if (nuevoRol == null) throw OperacionError.datos("Rol inactivo");
            cambiar(c, "UPDATE usuario SET nombre_usuario = ?, correo = ?, id_rol = ?, activo = ? WHERE id_usuario = ?",
                    usuario, correoNormalizado, nuevoRol.get("id_rol"), activo, id);
            if (cuenta.get("id_empleado") != null) {
                cambiar(c, "UPDATE empleado SET nombre = ? WHERE id_empleado = ?", nombre, cuenta.get("id_empleado"));
            }
            revocar(c, id);
            return null;
        });
    }

    public void restablecer(long id, String contrasena) throws SQLException {
        String hash = PasswordUtil.hashPassword(contrasena);
        transaccion(false, c -> {
            editable(c, id);
            cambiar(c, "UPDATE usuario SET contrasena_hash = ?, debe_cambiar_clave = TRUE WHERE id_usuario = ?", hash, id);
            revocar(c, id);
            return null;
        });
    }

    private Map<String, Object> editable(Connection c, long id) throws SQLException {
        Map<String, Object> cuenta = fila(c, "SELECT u.id_empleado, r.nombre FROM usuario u JOIN rol r USING (id_rol) "
                + "WHERE u.id_usuario = ? FOR UPDATE OF u", id);
        if (cuenta == null) throw new OperacionError(404, "Usuario no encontrado");
        if (!java.util.Set.of("gerente", "empleado").contains(cuenta.get("nombre")))
            throw new OperacionError(403, "Esta cuenta requiere administración directa del sistema");
        return cuenta;
    }

    private void revocar(Connection c, long id) throws SQLException {
        cambiar(c, "UPDATE sesion_auth SET fecha_revocacion = clock_timestamp() "
                + "WHERE id_usuario = ? AND fecha_revocacion IS NULL", id);
    }
}
