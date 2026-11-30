package mx.coffeetec.servlet.base;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.sql.SQLException;
import java.util.Locale;

import mx.coffeetec.dao.SesionDAO;

@WebFilter("/api/*")
public class PublicReadOnlyFilter implements Filter {

    private final SesionDAO sesionDAO = new SesionDAO();

    private boolean origenPermitido(String origen) {
        return "http://localhost:4200".equals(origen)
            || "https://coffee-tec-frontend.pages.dev".equals(origen);
    }

    private boolean catalogoPublico(String ruta, String metodo) {
        return "/api/productos".equals(ruta)
            && "GET".equals(metodo);
    }

    private boolean autenticacion(String ruta, String metodo) {
        return ("POST".equals(metodo)
                && ("/api/auth/login".equals(ruta)
                    || "/api/auth/logout".equals(ruta)
                    || "/api/auth/change-password".equals(ruta)))
            || ("GET".equals(metodo)
                && "/api/auth/me".equals(ruta));
    }

    private boolean productosProtegidos(String ruta, String metodo) {
        if ("POST".equals(metodo)) {
            return "/api/productos".equals(ruta);
        }

        return ruta.matches("/api/productos/[1-9][0-9]*")
            && ("PUT".equals(metodo)
                || "PATCH".equals(metodo)
                || "DELETE".equals(metodo));
    }

    private boolean registroAdmin(String ruta, String metodo) {
        return "/api/admin/usuarios".equals(ruta)
                && ("POST".equals(metodo) || "GET".equals(metodo));
    }

    private void error(
            HttpServletResponse resp,
            int codigo,
            String mensaje) throws IOException {

        resp.setStatus(codigo);
        resp.setContentType("application/json");
        resp.setCharacterEncoding("UTF-8");
        resp.setHeader("Cache-Control", "no-store");

        resp.getWriter().write(
            "{\"error\":\"" + mensaje + "\"}"
        );
    }

    @Override
    public void doFilter(
            ServletRequest request,
            ServletResponse response,
            FilterChain chain)
            throws IOException, ServletException {

        HttpServletRequest req = (HttpServletRequest) request;
        HttpServletResponse resp = (HttpServletResponse) response;

        String metodo = req.getMethod().toUpperCase(Locale.ROOT);

        String ruta = req.getServletPath()
            + (req.getPathInfo() == null ? "" : req.getPathInfo());

        String origen = req.getHeader("Origin");

        resp.addHeader("Vary", "Origin");

        if (origen != null && !origenPermitido(origen)) {
            error(resp, 403, "Origen no permitido");
            return;
        }

        if (origenPermitido(origen)) {
            resp.setHeader("Access-Control-Allow-Origin", origen);
        }

        if (ruta.startsWith("/api/auth/")) {
            resp.setHeader("Cache-Control", "no-store");
        }

        if ("OPTIONS".equals(metodo)) {
            String solicitado = req.getHeader(
                "Access-Control-Request-Method"
            );

            solicitado = solicitado == null
                ? ""
                : solicitado.toUpperCase(Locale.ROOT);

            resp.addHeader("Vary", "Access-Control-Request-Method");

            boolean permitido =
                catalogoPublico(ruta, solicitado)
                || autenticacion(ruta, solicitado)
                || productosProtegidos(ruta, solicitado)
                || registroAdmin(ruta, solicitado);

            if (!origenPermitido(origen) || !permitido) {
                error(resp, 403, "Solicitud no permitida");
                return;
            }

            resp.setHeader(
                "Access-Control-Allow-Methods", solicitado
            );

            resp.setHeader(
                "Access-Control-Allow-Headers",
                "Content-Type, Authorization"
            );

            resp.setStatus(204);
            return;
        }

        if (catalogoPublico(ruta, metodo)
                || autenticacion(ruta, metodo)) {
            chain.doFilter(request, response);
            return;
        }

        if (productosProtegidos(ruta, metodo) || registroAdmin(ruta, metodo)) {
            resp.setHeader("Cache-Control", "no-store");

            String autorizacion = req.getHeader("Authorization");

            if (autorizacion == null
                    || !autorizacion.startsWith("Bearer ")) {
                error(resp, 401, "Sesion requerida");
                return;
            }

            String token = autorizacion.substring(7).trim();

            if (!token.matches("[A-Za-z0-9_-]{43}")) {
                error(resp, 401, "Token invalido");
                return;
            }

            try {
                SesionDAO.UsuarioSesion usuario =
                    sesionDAO.validarSesion(token);

                if (usuario == null) {
                    error(resp, 401, "Sesion invalida o expirada");
                    return;
                }

                if (usuario.isDebeCambiarClave()) {
                    error(resp, 403, "Cambio de clave requerido");
                    return;
                }

                String rol = usuario.getRol();

                if (rol == null) {
                    error(resp, 403, "Acceso denegado");
                    return;
                }

                rol = rol.toLowerCase(Locale.ROOT).trim();

                boolean autorizado =
                    "administrador".equals(rol)
                    || "admin".equals(rol)
                    || "gerente".equals(rol);

                if (!autorizado) {
                    error(resp, 403, "Permisos insuficientes");
                    return;
                }

                if (registroAdmin(ruta, metodo)
                        && !("administrador".equals(rol)
                            || "admin".equals(rol))) {
                    error(resp, 403, "Permisos insuficientes");
                    return;
                }

                req.setAttribute("coffeetec.rol", rol);

                req.setAttribute(
                    "coffeetec.idUsuario",
                    usuario.getIdUsuario()
                );

                chain.doFilter(request, response);
                return;

            } catch (SQLException ex) {
                error(resp, 503, "Servicio no disponible");
                return;
            }
        }

        error(resp, 403, "Operacion no habilitada");
    }
}
