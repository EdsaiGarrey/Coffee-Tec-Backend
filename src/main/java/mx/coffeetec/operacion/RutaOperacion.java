package mx.coffeetec.operacion;

import java.util.regex.Pattern;

/** Contrato que comparten el filtro de autorización y el servlet. */
public enum RutaOperacion {
    CLIENTES("GET", "/clientes", 200, Acceso.OPERADORES),
    CAJAS("GET", "/cajas", 200, Acceso.OPERADORES),
    CAJA_NUEVA("POST", "/cajas", 201, Acceso.ADMIN),
    TURNOS("GET", "/turnos", 200, Acceso.OPERADORES),
    TURNO("GET", "/turnos/([1-9][0-9]*)", 200, Acceso.OPERADORES),
    ABRIR("POST", "/turnos", 201, Acceso.OPERADORES),
    CERRAR("POST", "/turnos/([1-9][0-9]*)/cierre", 200, Acceso.OPERADORES),
    MOVIMIENTO_CAJA("POST", "/turnos/([1-9][0-9]*)/movimientos", 201, Acceso.SUPERVISORES),
    PEDIDOS("GET", "/pedidos", 200, Acceso.OPERADORES),
    PEDIDO("GET", "/pedidos/([1-9][0-9]*)", 200, Acceso.OPERADORES),
    PEDIDO_NUEVO("POST", "/pedidos", 201, Acceso.OPERADORES),
    EDITAR("POST", "/pedidos/([1-9][0-9]*)/edicion", 200, Acceso.OPERADORES),
    ESTADO("POST", "/pedidos/([1-9][0-9]*)/estado", 200, Acceso.OPERADORES),
    COBRAR("POST", "/pedidos/([1-9][0-9]*)/cobro", 201, Acceso.OPERADORES),
    CANCELAR("POST", "/pedidos/([1-9][0-9]*)/cancelacion", 200, Acceso.SUPERVISORES),
    VENTAS("GET", "/ventas", 200, Acceso.OPERADORES),
    COMPROBANTE("GET", "/ventas/([1-9][0-9]*)", 200, Acceso.OPERADORES),
    VENTA_DIRECTA("POST", "/ventas", 201, Acceso.OPERADORES),
    INVENTARIO("POST", "/inventario/movimientos", 201, Acceso.SUPERVISORES),
    REPORTE("GET", "/reportes/ventas", 200, Acceso.SUPERVISORES);

    private enum Acceso { ADMIN, SUPERVISORES, OPERADORES }

    private final String metodo;
    private final Pattern ruta;
    private final int estado;
    private final Acceso permisos;

    RutaOperacion(String metodo, String ruta, int estado, Acceso permisos) {
        this.metodo = metodo;
        this.ruta = Pattern.compile(ruta);
        this.estado = estado;
        this.permisos = permisos;
    }

    public static RutaOperacion resolver(String ruta, String metodo) {
        if (ruta == null) return null;
        for (RutaOperacion opcion : values()) {
            if (opcion.metodo.equals(metodo) && opcion.ruta.matcher(ruta).matches()) return opcion;
        }
        return null;
    }

    public boolean autorizada(String rol) {
        return "admin".equals(rol) || "administrador".equals(rol)
                || (permisos != Acceso.ADMIN && "gerente".equals(rol))
                || (permisos == Acceso.OPERADORES && "empleado".equals(rol));
    }

    public long id(String path) {
        var coincidencia = ruta.matcher(path);
        if (!coincidencia.matches() || coincidencia.groupCount() == 0) return 0;
        try {
            return Long.parseLong(coincidencia.group(1));
        } catch (NumberFormatException ex) {
            throw OperacionError.datos("Identificador de ruta inválido");
        }
    }

    public int estado() {
        return estado;
    }
}
