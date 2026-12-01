package mx.coffeetec.servlet.base;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ApiAccessPolicyTest {
    @Test
    void empleadoOperaSoloMedianteComandos() {
        assertTrue(ApiAccessPolicy.permiso("empleado", "/api/operacion/ventas", "POST"));
        assertTrue(ApiAccessPolicy.permiso("empleado", "/api/operacion/turnos/3/cierre", "POST"));
        assertFalse(ApiAccessPolicy.permiso("empleado", "/api/ventas", "GET"));
        assertFalse(ApiAccessPolicy.permiso("empleado", "/api/operacion/pedidos/3/cancelacion", "POST"));
        assertTrue(ApiAccessPolicy.permiso("empleado", "/api/clientes", "POST"));
        assertFalse(ApiAccessPolicy.permiso("empleado", "/api/clientes", "GET"));
    }

    @Test
    void gerenteSupervisaSinAdministrarCuentas() {
        assertTrue(ApiAccessPolicy.permiso("gerente", "/api/operacion/pedidos/3/cancelacion", "POST"));
        assertTrue(ApiAccessPolicy.permiso("gerente", "/api/operacion/inventario/movimientos", "POST"));
        assertFalse(ApiAccessPolicy.permiso("gerente", "/api/operacion/cajas", "POST"));
        assertFalse(ApiAccessPolicy.permiso("gerente", "/api/admin/usuarios/3/clave", "POST"));
    }

    @Test
    void administradorNoTieneCrudFinancieroDirecto() {
        assertTrue(ApiAccessPolicy.permiso("administrador", "/api/admin/usuarios/3/perfil", "POST"));
        assertTrue(ApiAccessPolicy.permiso("administrador", "/api/operacion/cajas", "POST"));
        assertFalse(ApiAccessPolicy.permiso("administrador", "/api/pagos/2", "DELETE"));
        assertFalse(ApiAccessPolicy.permiso("administrador", "/api/usuarios", "GET"));
        assertFalse(ApiAccessPolicy.permiso("administrador", "/api/operacion/ventas/2", "PATCH"));
    }
}
