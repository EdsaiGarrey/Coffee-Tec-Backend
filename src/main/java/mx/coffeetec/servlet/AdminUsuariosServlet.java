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
import java.util.LinkedHashMap;
import java.util.Map;

import mx.coffeetec.conexion.ConexionDB;
import mx.coffeetec.dao.RegistroUsuarioDAO;
import mx.coffeetec.dao.AdminCuentasDAO;
import mx.coffeetec.operacion.DatosOperacion;
import mx.coffeetec.operacion.OperacionError;

@WebServlet("/api/admin/usuarios/*")
public class AdminUsuariosServlet extends HttpServlet {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_BYTES = 8192;

    private final RegistroUsuarioDAO dao =
            new RegistroUsuarioDAO();

    private final AdminCuentasDAO cuentas = new AdminCuentasDAO();

    // Listado accesible exclusivamente a un administrador autenticado.
    // El filtro valida la sesion y el rol antes de entrar aqui.
    @Override
    protected void doGet(
            HttpServletRequest req,
            HttpServletResponse resp) throws IOException {

        preparar(resp);
        Object rol = req.getAttribute("coffeetec.rol");
        Object id = req.getAttribute("coffeetec.idUsuario");
        if (id == null || !("administrador".equals(rol) || "admin".equals(rol))) {
            error(resp, 403, "Permisos insuficientes");
            return;
        }

        String sql =
            "SELECT u.id_usuario, COALESCE(e.nombre, u.nombre_usuario) AS nombre, " +
            "u.nombre_usuario, u.correo, r.nombre AS rol, " +
            "u.debe_cambiar_clave, u.activo, u.fecha_creacion " +
            "FROM public.usuario u " +
            "JOIN public.rol r ON r.id_rol = u.id_rol " +
            "LEFT JOIN public.empleado e ON e.id_empleado = u.id_empleado " +
            "ORDER BY u.id_usuario DESC LIMIT 1000";

        var listado = JSON.createArrayNode();
        try (Connection con = ConexionDB.getConexion();
             PreparedStatement ps = con.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                var fila = JSON.createObjectNode();
                fila.put("idUsuario", rs.getLong("id_usuario"));
                fila.put("nombre", rs.getString("nombre"));
                fila.put("usuario", rs.getString("nombre_usuario"));
                fila.put("correo", rs.getString("correo"));
                fila.put("rol", rs.getString("rol"));
                fila.put("debeCambiarClave", rs.getBoolean("debe_cambiar_clave"));
                fila.put("activo", rs.getBoolean("activo"));
                fila.put("fecha", rs.getTimestamp("fecha_creacion").toInstant().toString());
                listado.add(fila);
            }
            resp.setStatus(200);
            JSON.writeValue(resp.getWriter(), listado);
        } catch (SQLException ex) {
            getServletContext().log("Fallo al consultar usuarios. SQLState: " + ex.getSQLState());
            error(resp, 503, "Servicio no disponible");
        }
    }

    @Override
    protected void doPost(
            HttpServletRequest req,
            HttpServletResponse resp) throws IOException {

        preparar(resp);

        Object rolSesion = req.getAttribute("coffeetec.rol");
        Object idSesion = req.getAttribute("coffeetec.idUsuario");

        if (idSesion == null
                || !("administrador".equals(rolSesion)
                    || "admin".equals(rolSesion))) {
            error(resp, 403, "Permisos insuficientes");
            return;
        }

        String tipo = req.getContentType();

        if (tipo == null
                || !tipo.split(";", 2)[0].trim()
                    .equalsIgnoreCase("application/json")) {
            error(resp, 415, "Se requiere application/json");
            return;
        }

        byte[] cuerpo = req.getInputStream()
                .readNBytes(MAX_BYTES + 1);

        if (cuerpo.length > MAX_BYTES) {
            error(resp, 413, "Solicitud demasiado grande");
            return;
        }

        try {
            JsonNode datos = JSON.readTree(cuerpo);

            if (req.getPathInfo() != null) {
                mantener(req.getPathInfo(), datos, resp);
                return;
            }

            if (datos == null || !datos.isObject()
                    || datos.size() != 5) {
                error(resp, 400, "Datos invalidos");
                return;
            }

            String nombre = texto(datos, "nombre");
            String usuario = texto(datos, "usuario");
            String correo = texto(datos, "correo");
            String contrasena = texto(datos, "contrasena");
            String rol = texto(datos, "rol");

            long id = dao.registrar(
                nombre, usuario, correo, contrasena, rol
            );

            Map<String, Object> respuesta =
                    new LinkedHashMap<>();

            respuesta.put("idUsuario", id);
            respuesta.put("nombre", nombre.trim());
            respuesta.put("usuario", usuario.trim());
            respuesta.put("correo", correo.trim());
            respuesta.put("rol", rol.trim());
            respuesta.put("debeCambiarClave", true);

            resp.setStatus(201);
            JSON.writeValue(resp.getWriter(), respuesta);

        } catch (OperacionError ex) {
            error(resp, ex.estado(), ex.getMessage());
        } catch (mx.coffeetec.seguridad.PasswordPolicy.InvalidPassword ex) {
            error(resp, 400, ex.getMessage());
        } catch (IllegalArgumentException ex) {
            error(resp, 400, "Verifica los datos de la cuenta");

        } catch (SQLException ex) {
            if ("23505".equals(ex.getSQLState())) {
                error(resp, 409, "Usuario o correo ya registrado");
            } else {
                getServletContext().log(
                    "Fallo al registrar usuario. SQLState: "
                    + ex.getSQLState()
                );
                error(resp, 503, "Servicio no disponible");
            }

        } catch (IOException ex) {
            error(resp, 400, "JSON invalido");
        }
    }

    private void mantener(String path, JsonNode datos, HttpServletResponse resp) throws IOException, SQLException {
        String[] partes = path.split("/");
        if (partes.length != 3) throw OperacionError.datos("Ruta de cuenta inválida");
        long id = Long.parseLong(partes[1]);
        if ("perfil".equals(partes[2])) {
            DatosOperacion.campos(datos, "nombre", "usuario", "correo", "rol", "activo");
            if (datos.get("activo") == null || !datos.get("activo").isBoolean())
                throw OperacionError.datos("Indica el estado de la cuenta");
            cuentas.editar(id, DatosOperacion.texto(datos, "nombre", 40, true),
                    DatosOperacion.texto(datos, "usuario", 40, true), DatosOperacion.texto(datos, "correo", 40, true),
                    DatosOperacion.opcion(datos, "rol", "gerente", "empleado"), datos.get("activo").booleanValue());
        } else {
            DatosOperacion.campos(datos, "contrasena");
            cuentas.restablecer(id, texto(datos, "contrasena"));
        }
        resp.setStatus(200);
        JSON.writeValue(resp.getWriter(), Map.of("idUsuario", id, "sesionesRevocadas", true));
    }

    private String texto(JsonNode datos, String campo) {
        JsonNode valor = datos.get(campo);

        if (valor == null || !valor.isTextual()) {
            throw new IllegalArgumentException("Campo invalido");
        }

        return valor.asText();
    }

    private void preparar(HttpServletResponse resp) {
        resp.setContentType("application/json");
        resp.setCharacterEncoding("UTF-8");
        resp.setHeader("Cache-Control", "no-store");
        resp.setHeader("X-Content-Type-Options", "nosniff");
    }

    private void error(
            HttpServletResponse resp,
            int estado,
            String mensaje) throws IOException {

        resp.setStatus(estado);
        JSON.writeValue(
            resp.getWriter(),
            Map.of("error", mensaje)
        );
    }
}
