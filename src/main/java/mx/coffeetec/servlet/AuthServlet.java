
package mx.coffeetec.servlet;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;

import mx.coffeetec.conexion.ConexionDB;
import mx.coffeetec.dao.AuthDAO;
import mx.coffeetec.dao.AuthIntentosDAO;
import mx.coffeetec.dao.SesionDAO;

@WebServlet("/api/auth/*")
public class AuthServlet extends HttpServlet {

    private static final ObjectMapper JSON =
            new ObjectMapper();

    private static final int MAX_JSON_BYTES = 8192;

    private final AuthIntentosDAO intentosDAO =
            new AuthIntentosDAO();

    private final AuthDAO authDAO =
            new AuthDAO();

    private final SesionDAO sesionDAO =
            new SesionDAO();

    // =========================================
    // PETICIONES POST
    // =========================================

    @Override
    protected void doPost(
            HttpServletRequest req,
            HttpServletResponse resp) throws IOException {

        prepararRespuesta(resp);

        String ruta = req.getPathInfo();

        if ("/login".equals(ruta)) {
            iniciarSesion(req, resp);
            return;
        }

        if ("/logout".equals(ruta)) {
            cerrarSesion(req, resp);
            return;
        }

        error(resp, 404, "Ruta no encontrada");
    }

    // =========================================
    // PETICIONES GET
    // =========================================

    @Override
    protected void doGet(
            HttpServletRequest req,
            HttpServletResponse resp) throws IOException {

        prepararRespuesta(resp);

        if ("/me".equals(req.getPathInfo())) {
            verificarSesion(req, resp);
            return;
        }

        error(resp, 404, "Ruta no encontrada");
    }

    // =========================================
    // INICIAR SESION
    // =========================================

    private void iniciarSesion(
            HttpServletRequest req,
            HttpServletResponse resp) throws IOException {

        // 1. Validar Content-Type.
        String tipoContenido = req.getContentType();

        if (tipoContenido == null ||
                !tipoContenido.split(";", 2)[0]
                        .trim()
                        .equalsIgnoreCase("application/json")) {

            error(resp, 415,
                    "Se requiere application/json");
            return;
        }

        // 2. Limitar el tamano de la solicitud.
        byte[] cuerpo = req.getInputStream()
                .readNBytes(MAX_JSON_BYTES + 1);

        if (cuerpo.length > MAX_JSON_BYTES) {

            error(resp, 413,
                    "Solicitud demasiado grande");
            return;
        }

        // 3. Leer el JSON.
        JsonNode datos;

        try {
            datos = JSON.readTree(cuerpo);

        } catch (IOException ex) {

            error(resp, 400, "JSON invalido");
            return;
        }

        // 4. Validar los campos.
        if (datos == null
                || !datos.isObject()
                || !datos.path("correo").isTextual()
                || !datos.path("contrasena").isTextual()) {

            error(resp, 400,
                    "Correo y contrasena requeridos");
            return;
        }

        String correo =
                datos.path("correo").asText().trim();

        String contrasena =
                datos.path("contrasena").asText();

        if (correo.isEmpty()
                || correo.length() > 254
                || contrasena.isEmpty()
                || contrasena.length() > 200) {

            error(resp, 401,
                    "Credenciales incorrectas");
            return;
        }

        // =========================================
        // TRANSACCION SEGURA POSTGRESQL
        // =========================================

        try (Connection conexion =
                ConexionDB.getConexion()) {

            // Comenzar la transaccion.
            conexion.setAutoCommit(false);

            try {

                // 5. Bloquear la fila de intentos.
                intentosDAO.bloquearCuenta(
                        conexion,
                        correo
                );

                // 6. Revisar si existe un bloqueo.
                boolean bloqueado =
                        intentosDAO.estaBloqueado(
                                conexion,
                                correo
                        );

                if (bloqueado) {

                    conexion.commit();

                    error(resp, 429,
                            "Demasiados intentos. Intenta mas tarde");
                    return;
                }

                // 7. Verificar las credenciales.
                AuthDAO.UsuarioAutenticado usuario =
                        authDAO.autenticar(
                                conexion,
                                correo,
                                contrasena
                        );

                // =================================
                // CONTRASENA INCORRECTA
                // =================================

                if (usuario == null) {

                    // Registrar un intento fallido.
                    intentosDAO.registrarFallo(
                            conexion,
                            correo
                    );

                    // Guardar el intento en PostgreSQL.
                    conexion.commit();

                    error(resp, 401,
                            "Credenciales incorrectas");
                    return;
                }

                // =================================
                // CONTRASENA CORRECTA
                // =================================

                // 8. Reiniciar el contador.
                intentosDAO.limpiarIntentos(
                        conexion,
                        correo
                );

                // 9. Crear la sesion.
                String token =
                        sesionDAO.crearSesion(
                                conexion,
                                usuario.getIdUsuario()
                        );

                // 10. Confirmar los cambios.
                conexion.commit();

                // =================================
                // RESPUESTA DEL LOGIN
                // =================================

                ObjectNode respuesta =
                        JSON.createObjectNode();

                respuesta.put(
                        "token",
                        token
                );

                respuesta.put(
                        "idUsuario",
                        usuario.getIdUsuario()
                );

                respuesta.put(
                        "nombreUsuario",
                        usuario.getNombreUsuario()
                );

                respuesta.put(
                        "correo",
                        usuario.getCorreo()
                );

                respuesta.put(
                        "rol",
                        usuario.getRol()
                );

                respuesta.put(
                        "debeCambiarClave",
                        usuario.isDebeCambiarClave()
                );

                // Responder solo despues de COMMIT.
                responderJson(
                        resp,
                        200,
                        respuesta
                );

            } catch (SQLException | RuntimeException ex) {

                // Revertir operaciones pendientes.
                try {
                    conexion.rollback();

                } catch (SQLException rollbackEx) {
                    ex.addSuppressed(rollbackEx);
                }

                throw ex;
            }

        } catch (IllegalStateException ex) {

            System.err.println(
                    "[COFFEE TEC AUTH] Error de configuracion: "
                    + ex.getClass().getSimpleName()
            );

            error(resp, 503,
                    "Servicio no disponible");

        } catch (SQLException ex) {

            System.err.println(
                    "[COFFEE TEC AUTH] Error PostgreSQL. SQLState: "
                    + ex.getSQLState()
            );

            error(resp, 503,
                    "Servicio no disponible");

        } catch (RuntimeException ex) {

            System.err.println(
                    "[COFFEE TEC AUTH] Error interno: "
                    + ex.getClass().getSimpleName()
            );

            error(resp, 503,
                    "Servicio no disponible");
        }
    }

    // =========================================
    // VERIFICAR SESION
    // GET /api/auth/me
    // =========================================

    private void verificarSesion(
            HttpServletRequest req,
            HttpServletResponse resp) throws IOException {

        String token = obtenerToken(req);

        if (token == null) {

            error(resp, 401,
                    "Sesion no autorizada");
            return;
        }

        try {

            SesionDAO.UsuarioSesion usuario =
                    sesionDAO.validarSesion(token);

            if (usuario == null) {

                error(resp, 401,
                        "Sesion no valida o expirada");
                return;
            }

            ObjectNode respuesta =
                    JSON.createObjectNode();

            respuesta.put(
                    "idUsuario",
                    usuario.getIdUsuario()
            );

            respuesta.put(
                    "nombreUsuario",
                    usuario.getNombreUsuario()
            );

            respuesta.put(
                    "correo",
                    usuario.getCorreo()
            );

            respuesta.put(
                    "rol",
                    usuario.getRol()
            );

            respuesta.put(
                    "debeCambiarClave",
                    usuario.isDebeCambiarClave()
            );

            responderJson(resp, 200, respuesta);

        } catch (SQLException ex) {

            Throwable causa = ex.getCause();

            getServletContext().log(
                "DIAG_COFFEETEC_AUTH_ME SQLSTATE="
                + ex.getSQLState()
                + " TIPO="
                + ex.getClass().getSimpleName()
                + " CAUSA="
                + (causa == null
                    ? "ninguna"
                    : causa.getClass().getSimpleName())
            );

            error(resp, 503,
                    "Servicio no disponible");
        }
    }

    // =========================================
    // CERRAR SESION
    // POST /api/auth/logout
    // =========================================

    private void cerrarSesion(
            HttpServletRequest req,
            HttpServletResponse resp) throws IOException {

        String token = obtenerToken(req);

        if (token == null) {

            error(resp, 401,
                    "Sesion no autorizada");
            return;
        }

        try {

            sesionDAO.cerrarSesion(token);

            resp.setStatus(
                    HttpServletResponse.SC_NO_CONTENT
            );

        } catch (SQLException ex) {

            error(resp, 503,
                    "Servicio no disponible");
        }
    }

    // =========================================
    // EXTRAER TOKEN BEARER
    // =========================================

    private String obtenerToken(
            HttpServletRequest req) {

        String autorizacion =
                req.getHeader("Authorization");

        if (autorizacion == null
                || !autorizacion.startsWith("Bearer ")) {

            return null;
        }

        String token =
                autorizacion.substring(7).trim();

        if (!token.matches("[A-Za-z0-9_-]{43}")) {

            return null;
        }

        return token;
    }

    // =========================================
    // PREPARAR RESPUESTA HTTP
    // =========================================

    private void prepararRespuesta(
            HttpServletResponse resp) {

        resp.setCharacterEncoding("UTF-8");

        resp.setContentType(
                "application/json"
        );

        resp.setHeader(
                "Cache-Control",
                "no-store"
        );

        resp.setHeader(
                "X-Content-Type-Options",
                "nosniff"
        );
    }

    // =========================================
    // RESPONDER JSON
    // =========================================

    private void responderJson(
            HttpServletResponse resp,
            int estado,
            JsonNode datos) throws IOException {

        resp.setStatus(estado);

        JSON.writeValue(
                resp.getWriter(),
                datos
        );
    }

    // =========================================
    // RESPONDER ERRORES
    // =========================================

    private void error(
            HttpServletResponse resp,
            int estado,
            String mensaje) throws IOException {

        ObjectNode datos =
                JSON.createObjectNode();

        datos.put(
                "error",
                mensaje
        );

        responderJson(
                resp,
                estado,
                datos
        );
    }
}
