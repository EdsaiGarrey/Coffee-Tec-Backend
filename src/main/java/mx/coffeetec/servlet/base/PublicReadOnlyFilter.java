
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
import java.util.Locale;

@WebFilter("/api/*")
public class PublicReadOnlyFilter implements Filter {

    private boolean origenPermitido(String origen) {
        return "http://localhost:4200".equals(origen)
                || "https://coffee-tec-frontend.pages.dev"
                        .equals(origen);
    }

    private boolean rutaPermitida(
            String ruta, String metodo) {

        // Catalogo publico: solo lectura.
        if ("/api/productos".equals(ruta)
                && "GET".equals(metodo)) {
            return true;
        }

        // Autenticacion.
        if ("/api/auth/login".equals(ruta)
                && "POST".equals(metodo)) {
            return true;
        }

        if ("/api/auth/me".equals(ruta)
                && "GET".equals(metodo)) {
            return true;
        }

        if ("/api/auth/logout".equals(ruta)
                && "POST".equals(metodo)) {
            return true;
        }

        return false;
    }

    @Override
    public void doFilter(
            ServletRequest request,
            ServletResponse response,
            FilterChain chain)
            throws IOException, ServletException {

        HttpServletRequest req =
                (HttpServletRequest) request;

        HttpServletResponse resp =
                (HttpServletResponse) response;

        String metodo = req.getMethod()
                .toUpperCase(Locale.ROOT);

        String ruta = req.getServletPath()
                + (req.getPathInfo() == null
                        ? "" : req.getPathInfo());

        String origen = req.getHeader("Origin");

        resp.addHeader("Vary", "Origin");

        // Rechazar origenes no autorizados.
        // Las herramientas como Postman pueden no enviar Origin.
        if (origen != null && !origenPermitido(origen)) {
            resp.sendError(403, "Origen no permitido");
            return;
        }

        if (origenPermitido(origen)) {
            resp.setHeader(
                    "Access-Control-Allow-Origin",
                    origen
            );
        }

        // No almacenar respuestas de autenticacion.
        if (ruta.startsWith("/api/auth/")) {
            resp.setHeader("Cache-Control", "no-store");
        }

        // Solicitudes preflight CORS.
        if ("OPTIONS".equals(metodo)) {

            String solicitado = req.getHeader(
                    "Access-Control-Request-Method"
            );

            String metodoSolicitado = solicitado == null
                    ? ""
                    : solicitado.toUpperCase(Locale.ROOT);

            if (origenPermitido(origen)
                    && rutaPermitida(
                            ruta, metodoSolicitado)) {

                resp.setHeader(
                        "Access-Control-Allow-Methods",
                        metodoSolicitado
                );

                resp.setHeader(
                        "Access-Control-Allow-Headers",
                        "Content-Type, Authorization"
                );

                resp.setStatus(204);
                return;
            }

            resp.sendError(403, "Solicitud no permitida");
            return;
        }

        // Permitir solo las rutas indicadas.
        if (rutaPermitida(ruta, metodo)) {
            chain.doFilter(request, response);
            return;
        }

        // Mantener bloqueadas las operaciones administrativas.
        resp.sendError(
                HttpServletResponse.SC_FORBIDDEN,
                "Acceso administrativo no habilitado"
        );
    }
}
