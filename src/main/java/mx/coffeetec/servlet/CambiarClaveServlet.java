package mx.coffeetec.servlet;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import mx.coffeetec.conexion.ConexionDB;
import mx.coffeetec.dao.SesionDAO;
import mx.coffeetec.seguridad.PasswordUtil;

@WebServlet("/api/auth/change-password")
public class CambiarClaveServlet extends HttpServlet {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_BYTES = 8192;
    private final SesionDAO sesiones = new SesionDAO();

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp)
            throws IOException {
        resp.setContentType("application/json");
        resp.setCharacterEncoding("UTF-8");
        resp.setHeader("Cache-Control", "no-store");
        resp.setHeader("X-Content-Type-Options", "nosniff");

        String authorization = req.getHeader("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            error(resp, 401, "Sesion requerida");
            return;
        }
        String token = authorization.substring(7).trim();
        if (!token.matches("[A-Za-z0-9_-]{43}")) {
            error(resp, 401, "Sesion no valida");
            return;
        }
        String tipo = req.getContentType();
        if (tipo == null || !tipo.split(";", 2)[0].trim()
                .equalsIgnoreCase("application/json")) {
            error(resp, 415, "Se requiere application/json");
            return;
        }
        byte[] cuerpo = req.getInputStream().readNBytes(MAX_BYTES + 1);
        if (cuerpo.length > MAX_BYTES) {
            error(resp, 413, "Solicitud demasiado grande");
            return;
        }

        JsonNode datos;
        try {
            datos = JSON.readTree(cuerpo);
        } catch (IOException ex) {
            error(resp, 400, "JSON invalido");
            return;
        }
        if (datos == null || !datos.isObject() || datos.size() != 2
                || !datos.path("contrasenaActual").isTextual()
                || !datos.path("contrasenaNueva").isTextual()) {
            error(resp, 400, "Datos invalidos");
            return;
        }
        String actual = datos.path("contrasenaActual").asText();
        String nueva = datos.path("contrasenaNueva").asText();
        if (actual.isEmpty() || actual.equals(nueva)) {
            error(resp, 400, "La nueva contrasena debe ser diferente");
            return;
        }
        String nuevoHash;
        try {
            nuevoHash = PasswordUtil.hashPassword(nueva);
        } catch (IllegalArgumentException ex) {
            error(resp, 400, "La nueva contrasena debe tener 12 a 72 bytes");
            return;
        }

        try {
            SesionDAO.UsuarioSesion usuario = sesiones.validarSesion(token);
            if (usuario == null) {
                error(resp, 401, "Sesion no valida o expirada");
                return;
            }
            try (Connection con = ConexionDB.getConexion()) {
                con.setAutoCommit(false);
                try {
                    String hashActual;
                    try (PreparedStatement ps = con.prepareStatement(
                            "SELECT contrasena_hash FROM public.usuario " +
                            "WHERE id_usuario = ? AND activo = TRUE FOR UPDATE")) {
                        ps.setLong(1, usuario.getIdUsuario());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) {
                                con.rollback();
                                error(resp, 401, "Sesion no valida");
                                return;
                            }
                            hashActual = rs.getString(1);
                        }
                    }
                    if (!PasswordUtil.verifyPassword(actual, hashActual)) {
                        con.rollback();
                        error(resp, 400, "Contrasena actual incorrecta");
                        return;
                    }
                    try (PreparedStatement ps = con.prepareStatement(
                            "UPDATE public.usuario SET contrasena_hash = ?, " +
                            "debe_cambiar_clave = FALSE WHERE id_usuario = ?")) {
                        ps.setString(1, nuevoHash);
                        ps.setLong(2, usuario.getIdUsuario());
                        ps.executeUpdate();
                    }
                    // Invalida todas las sesiones previas tras el cambio.
                    try (PreparedStatement ps = con.prepareStatement(
                            "UPDATE public.sesion_auth SET fecha_revocacion = CURRENT_TIMESTAMP " +
                            "WHERE id_usuario = ? AND fecha_revocacion IS NULL")) {
                        ps.setLong(1, usuario.getIdUsuario());
                        ps.executeUpdate();
                    }
                    con.commit();
                    resp.setStatus(204);
                } catch (SQLException | RuntimeException ex) {
                    try { con.rollback(); }
                    catch (SQLException rollbackEx) { ex.addSuppressed(rollbackEx); }
                    throw ex;
                }
            }
        } catch (SQLException | RuntimeException ex) {
            getServletContext().log("Fallo al cambiar clave: " + ex.getClass().getSimpleName());
            error(resp, 503, "Servicio no disponible");
        }
    }

    private void error(HttpServletResponse resp, int codigo, String mensaje)
            throws IOException {
        resp.setStatus(codigo);
        JSON.writeValue(resp.getWriter(), java.util.Map.of("error", mensaje));
    }
}
