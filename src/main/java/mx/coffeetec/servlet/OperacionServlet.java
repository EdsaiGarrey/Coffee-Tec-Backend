package mx.coffeetec.servlet;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import mx.coffeetec.operacion.CajaOperaciones;
import mx.coffeetec.operacion.InventarioOperaciones;
import mx.coffeetec.operacion.OperacionError;
import mx.coffeetec.operacion.ReportesOperaciones;
import mx.coffeetec.operacion.RutaOperacion;
import mx.coffeetec.operacion.VentaOperaciones;

import static mx.coffeetec.operacion.OperacionJdbc.*;

@WebServlet("/api/operacion/*")
public class OperacionServlet extends HttpServlet {
    private static final int MAX_BODY = 65536;
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    @Override
    protected void service(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        resp.setContentType("application/json");
        resp.setCharacterEncoding("UTF-8");
        String path = req.getPathInfo();
        RutaOperacion ruta = RutaOperacion.resolver(path, req.getMethod());
        Object idSesion = req.getAttribute("coffeetec.idUsuario");
        String rol = (String) req.getAttribute("coffeetec.rol");
        if (ruta == null || !(idSesion instanceof Number) || !ruta.autorizada(rol)) {
            error(resp, 403, "Permisos insuficientes");
            return;
        }
        long usuario = ((Number) idSesion).longValue();
        boolean supervisor = !"empleado".equals(rol);
        try {
            long id = ruta.id(path);
            Object resultado;
            if ("GET".equals(req.getMethod())) {
                resultado = transaccion(true, c -> lectura(c, ruta, id, usuario, supervisor, req));
            } else {
                UUID clave = clave(req);
                JsonNode datos = cuerpo(req);
                String hash = hash(datos);
                resultado = transaccion(false, c -> {
                    if (fila(c, "SELECT u.id_usuario FROM usuario u JOIN rol r USING (id_rol) "
                            + "WHERE u.id_usuario = ? AND u.activo AND NOT u.debe_cambiar_clave "
                            + "AND r.activo AND r.nombre = ? FOR SHARE OF u, r", usuario, rol) == null)
                        throw new OperacionError(401, "La sesión ya no está autorizada");
                    return idempotente(c, usuario, clave, path, hash, () -> escritura(c, ruta, id, usuario, supervisor, datos));
                });
            }
            resp.setStatus(ruta.estado());
            JSON.writeValue(resp.getWriter(), resultado);
        } catch (OperacionError e) {
            error(resp, e.estado(), e.getMessage());
        } catch (SQLException e) {
            String estado = e.getSQLState();
            if ("23505".equals(estado) || "23503".equals(estado)) {
                error(resp, 409, "La operación entra en conflicto con un registro existente");
            } else if (estado != null && (estado.startsWith("22") || estado.startsWith("23"))) {
                error(resp, 400, "Los datos exceden los límites de la operación");
            } else if ("40001".equals(estado) || "40P01".equals(estado) || "55P03".equals(estado)) {
                error(resp, 409, "La operación coincidió con otro cambio. Vuelve a intentarla");
            } else {
                getServletContext().log("Fallo operativo en " + ruta + ". SQLState: " + estado);
                if ("42P01".equals(estado) || "42703".equals(estado) || "42883".equals(estado)) {
                    error(resp, 503, "El esquema de datos no está disponible o actualizado. Contacta al administrador.");
                } else {
                    error(resp, 503, "No fue posible completar la operación. Intenta más tarde.");
                }
            }
        }
    }

    private Object lectura(Connection c, RutaOperacion ruta, long id, long usuario, boolean supervisor,
            HttpServletRequest req) throws SQLException {
        switch (ruta) {
            case CLIENTES: return VentaOperaciones.clientes(c);
            case CAJAS: return CajaOperaciones.cajas(c);
            case TURNOS: return CajaOperaciones.turnos(c, usuario,
                    supervisor && !"true".equals(req.getParameter("propios")), filtro(req, "antes"),
                    "true".equals(req.getParameter("abiertos")));
            case TURNO: return CajaOperaciones.consultar(c, id, usuario, supervisor);
            case PEDIDOS: return VentaOperaciones.pedidos(c, usuario, supervisor, filtro(req, "antes"), filtro(req, "idTurno"));
            case PEDIDO: return VentaOperaciones.consultarPedido(c, id, usuario, supervisor);
            case VENTAS: return VentaOperaciones.ventas(c, usuario, supervisor, filtro(req, "antes"), filtro(req, "idTurno"));
            case COMPROBANTE: return VentaOperaciones.comprobante(c, id, usuario, supervisor);
            case REPORTE: return ReportesOperaciones.ventas(c, fecha(req, "desde"), fecha(req, "hasta"));
            default: throw new IllegalStateException("Ruta operativa de lectura sin implementación");
        }
    }

    private Object escritura(Connection c, RutaOperacion ruta, long id, long usuario, boolean supervisor,
            JsonNode datos) throws SQLException {
        switch (ruta) {
            case CAJA_NUEVA: return CajaOperaciones.crearCaja(c, datos);
            case ABRIR: return CajaOperaciones.abrir(c, usuario, datos);
            case CERRAR: return CajaOperaciones.cerrar(c, id, usuario, supervisor, datos);
            case MOVIMIENTO_CAJA: return CajaOperaciones.movimientoManual(c, id, usuario, datos);
            case PEDIDO_NUEVO: return VentaOperaciones.crearPedido(c, usuario, datos);
            case EDITAR: return VentaOperaciones.editarPedido(c, id, usuario, supervisor, datos);
            case ESTADO: return VentaOperaciones.estadoPedido(c, id, usuario, supervisor, datos);
            case COBRAR: return VentaOperaciones.cobrarPedido(c, id, usuario, supervisor, datos);
            case CANCELAR: return VentaOperaciones.cancelar(c, id, usuario, datos);
            case VENTA_DIRECTA: return VentaOperaciones.ventaDirecta(c, usuario, datos);
            case INVENTARIO: return InventarioOperaciones.registrar(c, usuario, datos);
            default: throw new IllegalStateException("Ruta operativa de escritura sin implementación");
        }
    }

    @FunctionalInterface
    private interface Escritura {
        Object ejecutar() throws SQLException;
    }

    private Object idempotente(Connection c, long usuario, UUID clave, String ruta, String hash, Escritura accion)
            throws SQLException {
        int creado = cambiar(c, "INSERT INTO operacion_idempotente (id_usuario, clave, operacion, hash_cuerpo) "
                + "VALUES (?, ?, ?, ?) ON CONFLICT (id_usuario, clave) DO NOTHING", usuario, clave, ruta, hash);
        try {
            if (creado == 0) {
                var anterior = fila(c, "SELECT operacion, hash_cuerpo, respuesta::text AS respuesta "
                        + "FROM operacion_idempotente WHERE id_usuario = ? AND clave = ?", usuario, clave);
                if (anterior == null || !ruta.equals(anterior.get("operacion")) || !hash.equals(anterior.get("hash_cuerpo")))
                    throw OperacionError.conflicto("La clave de reintento ya está asociada a otra solicitud");
                return JSON.readTree((String) anterior.get("respuesta"));
            }
            Object resultado = accion.ejecutar();
            cambiar(c, "UPDATE operacion_idempotente SET respuesta = ?::jsonb WHERE id_usuario = ? AND clave = ?",
                    JSON.writeValueAsString(resultado), usuario, clave);
            return resultado;
        } catch (IOException e) {
            throw new SQLException("La respuesta no se pudo serializar", e);
        }
    }

    private static JsonNode cuerpo(HttpServletRequest req) throws IOException {
        String tipo = req.getContentType();
        if (tipo == null || !tipo.split(";", 2)[0].trim().equalsIgnoreCase("application/json"))
            throw new OperacionError(415, "Se requiere application/json");
        byte[] contenido = req.getInputStream().readNBytes(MAX_BODY + 1);
        if (contenido.length > MAX_BODY) throw new OperacionError(413, "Solicitud demasiado grande");
        try {
            JsonNode datos = JSON.readTree(contenido);
            if (datos == null || !datos.isObject()) throw OperacionError.datos("Se requiere un objeto JSON");
            return datos;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw OperacionError.datos("JSON inválido");
        }
    }

    private static UUID clave(HttpServletRequest req) {
        String clave = req.getHeader("Idempotency-Key");
        if (clave == null || !clave.matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
            throw OperacionError.datos("Envía Idempotency-Key como UUID para registrar la operación");
        return UUID.fromString(clave);
    }

    private static String hash(JsonNode datos) throws IOException {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(JSON.writeValueAsBytes(datos));
            StringBuilder clave = new StringBuilder(64);
            for (byte octeto : bytes) clave.append(String.format(Locale.ROOT, "%02x", Byte.toUnsignedInt(octeto)));
            return clave.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }

    private static Long filtro(HttpServletRequest req, String nombre) {
        String valor = req.getParameter(nombre);
        if (valor == null) return null;
        try {
            long id = Long.parseLong(valor);
            if (id > 0) return id;
        } catch (NumberFormatException e) {
            // Los filtros inválidos reciben el mismo error.
        }
        throw OperacionError.datos("Identificador inválido en " + nombre);
    }

    private static LocalDate fecha(HttpServletRequest req, String nombre) {
        String valor = req.getParameter(nombre);
        if (valor == null) return null;
        try {
            if (valor.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                LocalDate fecha = LocalDate.parse(valor);
                if (fecha.getYear() >= 1900) return fecha;
            }
        } catch (DateTimeParseException e) {
            // El formato requiere una fecha de calendario válida.
        }
        throw OperacionError.datos("Fecha inválida en " + nombre);
    }

    private void error(HttpServletResponse resp, int estado, String mensaje) throws IOException {
        resp.setStatus(estado);
        JSON.writeValue(resp.getWriter(), Map.of("error", mensaje));
    }
}
