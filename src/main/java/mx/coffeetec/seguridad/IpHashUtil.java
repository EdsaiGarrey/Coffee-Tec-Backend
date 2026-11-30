
package mx.coffeetec.seguridad;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class IpHashUtil {

    private IpHashUtil() {
        // Clase de utilidades.
    }

    // Generar identificador HMAC-SHA256 de una IP.
    public static String generarClave(String ip) {

        if (ip == null || ip.isBlank()) {
            throw new IllegalArgumentException(
                "La direccion IP no puede estar vacia"
            );
        }

        // Reutilizar el secreto de autenticacion.
        String secreto = System.getenv(
            "COFFEETEC_AUTH_LIMIT_SECRET"
        );

        if (secreto == null || secreto.length() < 32) {
            throw new IllegalStateException(
                "Falta configurar COFFEETEC_AUTH_LIMIT_SECRET"
            );
        }

        // Normalizar la direccion IP.
        String normalizada = ip.trim()
                .toLowerCase(Locale.ROOT);

        // Separar identificadores de IP y cuenta.
        String mensaje = "ip:" + normalizada;

        try {

            Mac mac = Mac.getInstance("HmacSHA256");

            SecretKeySpec llave = new SecretKeySpec(
                secreto.getBytes(StandardCharsets.UTF_8),
                "HmacSHA256"
            );

            mac.init(llave);

            byte[] resultado = mac.doFinal(
                mensaje.getBytes(StandardCharsets.UTF_8)
            );

            // Convertir a hexadecimal.
            // Compatible con Java 11.
            char[] digitos =
                "0123456789abcdef".toCharArray();

            char[] hexadecimal =
                new char[resultado.length * 2];

            for (int i = 0; i < resultado.length; i++) {

                int valor = resultado[i] & 0xff;

                hexadecimal[i * 2] =
                    digitos[valor >>> 4];

                hexadecimal[i * 2 + 1] =
                    digitos[valor & 0x0f];
            }

            return new String(hexadecimal);

        } catch (GeneralSecurityException ex) {

            throw new IllegalStateException(
                "No se pudo generar el HMAC de IP",
                ex
            );
        }
    }
}
