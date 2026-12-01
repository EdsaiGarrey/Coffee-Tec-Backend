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

@WebFilter(urlPatterns = {"/api/*", "/resources/jakartaee10"})
public class PublicReadOnlyFilter implements Filter {
    private final SesionDAO sesionDAO = new SesionDAO();

    private void error(HttpServletResponse resp, int codigo, String mensaje) throws IOException {
        resp.setStatus(codigo);
        resp.setContentType("application/json");
        resp.setCharacterEncoding("UTF-8");
        resp.setHeader("Cache-Control", "no-store");
        resp.getWriter().write("{\"error\":\"" + mensaje + "\"}");
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest req = (HttpServletRequest) request;
        HttpServletResponse resp = (HttpServletResponse) response;
        String metodo = req.getMethod().toUpperCase(Locale.ROOT);
        String ruta = req.getServletPath() + (req.getPathInfo() == null ? "" : req.getPathInfo());
        String origen = req.getHeader("Origin");
        resp.addHeader("Vary", "Origin");
        resp.setHeader("X-Content-Type-Options", "nosniff");
        if (origen != null && !ApiAccessPolicy.origen(origen)) {
            error(resp, 403, "Origen no permitido");
            return;
        }
        if (ApiAccessPolicy.origen(origen)) resp.setHeader("Access-Control-Allow-Origin", origen);
        if ("OPTIONS".equals(metodo)) {
            String solicitado = req.getHeader("Access-Control-Request-Method");
            solicitado = solicitado == null ? "" : solicitado.toUpperCase(Locale.ROOT);
            resp.addHeader("Vary", "Access-Control-Request-Method");
            resp.addHeader("Vary", "Access-Control-Request-Headers");
            if (!ApiAccessPolicy.origen(origen) || !ApiAccessPolicy.preflight(ruta, solicitado)) {
                error(resp, 403, "Solicitud no permitida");
                return;
            }
            resp.setHeader("Access-Control-Allow-Methods", solicitado);
            resp.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization, Idempotency-Key");
            resp.setHeader("Access-Control-Max-Age", "600");
            resp.setStatus(204);
            return;
        }
        if (ruta.startsWith("/api/auth/")) resp.setHeader("Cache-Control", "no-store");
        String autorizacion = req.getHeader("Authorization");
        if ((ApiAccessPolicy.publico(ruta, metodo) && (autorizacion == null || !ruta.startsWith("/api/")))
                || ApiAccessPolicy.auth(ruta, metodo)) {
            chain.doFilter(request, response);
            return;
        }
        if (!ApiAccessPolicy.habilitada(ruta, metodo)) {
            error(resp, 403, "Operacion no habilitada");
            return;
        }
        resp.setHeader("Cache-Control", "no-store");
        if (autorizacion == null || !autorizacion.startsWith("Bearer ")) {
            error(resp, 401, "Sesion requerida");
            return;
        }
        String token = autorizacion.substring(7).trim();
        if (!token.matches("[A-Za-z0-9_-]{43}")) {
            error(resp, 401, "Token invalido");
            return;
        }
        try {
            SesionDAO.UsuarioSesion usuario = sesionDAO.validarSesion(token);
            if (usuario == null) {
                error(resp, 401, "Sesion invalida o expirada");
                return;
            }
            if (usuario.isDebeCambiarClave()) {
                error(resp, 403, "Cambio de clave requerido");
                return;
            }
            String rol = usuario.getRol();
            if (rol == null || !ApiAccessPolicy.permiso(rol.trim().toLowerCase(Locale.ROOT), ruta, metodo)) {
                error(resp, 403, "Permisos insuficientes");
                return;
            }
            req.setAttribute("coffeetec.rol", rol.trim().toLowerCase(Locale.ROOT));
            req.setAttribute("coffeetec.idUsuario", usuario.getIdUsuario());
        } catch (SQLException ex) {
            error(resp, 503, "Servicio no disponible");
            return;
        }
        chain.doFilter(request, response);
    }
}
