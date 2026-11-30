
package mx.coffeetec.seguridad;

import jakarta.servlet.http.HttpServletRequest;

public final class ClienteIpUtil {

    private ClienteIpUtil() {
        // Clase de utilidades.
    }

    public static String obtenerIp(
            HttpServletRequest req) {

        if (req == null) {
            throw new IllegalArgumentException(
                "La solicitud no puede ser nula"
            );
        }

        // IP de la conexion recibida por Java.
        String ip = req.getRemoteAddr();

        if (ip == null || ip.isBlank()) {
            throw new IllegalStateException(
                "No se pudo determinar la IP"
            );
        }

        // No confiar directamente en encabezados
        // X-Forwarded-For o CF-Connecting-IP.
        // Su interpretacion requiere validar
        // la configuracion de proxies.

        return ip.trim();
    }
}
