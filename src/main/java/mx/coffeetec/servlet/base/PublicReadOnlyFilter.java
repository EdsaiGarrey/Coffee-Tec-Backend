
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

@WebFilter("/api/*")
public class PublicReadOnlyFilter implements Filter {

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

        String ruta = req.getServletPath();
        String metodo = req.getMethod();
        String origen = req.getHeader("Origin");

        boolean productos =
                "/api/productos".equals(ruta);

        boolean lectura =
                "GET".equalsIgnoreCase(metodo);

        boolean preflight =
                "OPTIONS".equalsIgnoreCase(metodo);

        
boolean origenPermitido =
        "http://localhost:4200".equals(origen)
        || "https://coffee-tec-frontend.pages.dev".equals(origen);

        // Mantener separadas las respuestas
        // para distintos origenes.
        resp.addHeader("Vary", "Origin");

        // Permitir acceso desde nuestro Angular local.
        if (productos && origenPermitido) {

            
            resp.setHeader(
                 "Access-Control-Allow-Origin",
                 origen
            );

            resp.setHeader(
                "Access-Control-Allow-Methods",
                "GET, OPTIONS"
            );

            resp.setHeader(
                "Access-Control-Allow-Headers",
                "Content-Type, Authorization"
            );
        }

        // Responder a la verificacion CORS del navegador.
        if (productos && preflight) {

            String metodoSolicitado =
                    req.getHeader(
                        "Access-Control-Request-Method"
                    );

            if (origenPermitido &&
                "GET".equalsIgnoreCase(metodoSolicitado)) {

                resp.setStatus(
                    HttpServletResponse.SC_NO_CONTENT
                );

                return;
            }

            resp.sendError(
                HttpServletResponse.SC_FORBIDDEN
            );

            return;
        }

        // Mantener publica solamente
        // la consulta de productos.
        if (productos && lectura) {

            chain.doFilter(request, response);
            return;
        }

        // Bloquear las operaciones administrativas.
        resp.sendError(
            HttpServletResponse.SC_FORBIDDEN,
            "Acceso administrativo no habilitado"
        );
    }
}
