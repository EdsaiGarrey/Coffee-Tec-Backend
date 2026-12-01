package mx.coffeetec.servlet.base;

import java.util.Set;
import mx.coffeetec.operacion.RutaOperacion;

/** Politica de rutas y permisos. No confundir CORS con autorizacion. */
final class ApiAccessPolicy {
    private static final Set<String> ORIGENES = Set.of(
        "http://localhost:4200", "https://coffee-tec-frontend.pages.dev");
    private static final Set<String> MODULOS = Set.of(
        "productos", "categorias", "clientes", "empleados", "roles", "proveedores",
        "insumos", "pedidos", "ventas", "pagos", "cajas", "detalles-pedido",
        "detalles-venta", "detalles-pago", "detalle-insumo-producto",
        "movimientos-caja", "movimientos-inventario");
    private static final Set<String> EMPLEADO_LECTURA = Set.of("productos", "categorias");
    private static final String OPERACION = "/api/operacion";
    private static final Set<String> ADMIN_ESCRITURA = Set.of(
        "productos", "categorias", "clientes", "empleados", "proveedores", "insumos",
        "detalle-insumo-producto");
    private static final Set<String> GERENTE_ESCRITURA = Set.of(
        "productos", "proveedores", "insumos", "detalle-insumo-producto");
    private static final Set<String> METODOS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE");

    static boolean origen(String origen) { return origen != null && ORIGENES.contains(origen); }
    static boolean admin(String rol) { return "admin".equals(rol) || "administrador".equals(rol); }
    static boolean publico(String ruta, String metodo) {
        return "GET".equals(metodo) && (("/api/productos".equals(ruta) || "/api/productos/".equals(ruta)) || "/resources/jakartaee10".equals(ruta));
    }
    static boolean auth(String ruta, String metodo) {
        return ("GET".equals(metodo) && "/api/auth/me".equals(ruta))
            || ("POST".equals(metodo) && Set.of("/api/auth/login", "/api/auth/logout", "/api/auth/change-password").contains(ruta));
    }
    static String modulo(String ruta) {
        String[] p = ruta.split("/", -1);
        return p.length >= 3 && "api".equals(p[1]) ? p[2] : "";
    }
    static boolean crud(String ruta, String metodo) {
        String mod = modulo(ruta);
        if (!MODULOS.contains(mod)) return false;
        String base = "/api/" + mod;
        String patron = base + "/[1-9][0-9]*" + ("detalle-insumo-producto".equals(mod) ? "/[1-9][0-9]*" : "");
        boolean lista = ruta.equals(base) || ruta.equals(base + "/");
        boolean detalle = ruta.matches(patron);
        if ("GET".equals(metodo)) return lista || detalle;
        if ("POST".equals(metodo)) return lista;
        return Set.of("PUT", "PATCH", "DELETE").contains(metodo) && detalle;
    }
    private static RutaOperacion operacion(String ruta, String metodo) {
        return ruta.startsWith(OPERACION + "/") ? RutaOperacion.resolver(ruta.substring(OPERACION.length()), metodo) : null;
    }

    private static boolean usuarios(String ruta, String metodo) {
        return ("/api/admin/usuarios".equals(ruta) && Set.of("GET", "POST").contains(metodo))
                || ("POST".equals(metodo) && ruta.matches("/api/admin/usuarios/[1-9][0-9]*/(perfil|clave)"));
    }

    static boolean habilitada(String ruta, String metodo) {
        return publico(ruta, metodo) || auth(ruta, metodo) || crud(ruta, metodo)
            || usuarios(ruta, metodo) || operacion(ruta, metodo) != null
            || ("/api/prueba-conexion".equals(ruta) && "GET".equals(metodo));
    }
    // El preflight no concede acceso. Permite que el navegador vea 401/403 de la solicitud real,
    // tambien para /api/usuarios y escrituras deliberadamente denegadas.
    static boolean preflight(String ruta, String metodo) {
        return METODOS.contains(metodo) && (ruta.startsWith("/api/") || "/resources/jakartaee10".equals(ruta));
    }
    static boolean permiso(String rol, String ruta, String metodo) {
        if (!habilitada(ruta, metodo)) return false;
        if (usuarios(ruta, metodo) || "/api/prueba-conexion".equals(ruta)) return admin(rol);
        RutaOperacion operacion = operacion(ruta, metodo);
        if (operacion != null) return operacion.autorizada(rol);
        if (!crud(ruta, metodo)) return false;
        String mod = modulo(ruta);
        if ("GET".equals(metodo)) {
            if (admin(rol)) return true;
            if ("gerente".equals(rol)) return !"roles".equals(mod);
            return "empleado".equals(rol) && EMPLEADO_LECTURA.contains(mod);
        }
        if ("empleado".equals(rol)) return "POST".equals(metodo) && "clientes".equals(mod);
        if (admin(rol)) return ADMIN_ESCRITURA.contains(mod);
        return "gerente".equals(rol) && GERENTE_ESCRITURA.contains(mod);
    }
}
