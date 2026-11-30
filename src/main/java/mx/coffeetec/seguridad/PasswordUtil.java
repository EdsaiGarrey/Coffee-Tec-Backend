
package mx.coffeetec.seguridad;

import java.nio.charset.StandardCharsets;
import org.mindrot.jbcrypt.BCrypt;

public final class PasswordUtil {

    private static final int COSTO_BCRYPT = 12;
    private static final int MAX_BYTES = 72;

    private PasswordUtil() {
        // Evitar crear instancias.
    }

    // Generar un hash seguro para almacenar en PostgreSQL.
    public static String hashPassword(String contrasena) {

        if (contrasena == null || contrasena.length() < 12) {
            throw new IllegalArgumentException(
                "La contraseña debe tener al menos 12 caracteres."
            );
        }

        if (contrasena.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new IllegalArgumentException(
                "La contraseña supera el límite de 72 bytes de BCrypt."
            );
        }

        return BCrypt.hashpw(
            contrasena,
            BCrypt.gensalt(COSTO_BCRYPT)
        );
    }

    // Verificar una contraseña contra su hash almacenado.
    public static boolean verifyPassword(
            String contrasena,
            String hashAlmacenado) {

        if (contrasena == null || hashAlmacenado == null
                || hashAlmacenado.isBlank()) {
            return false;
        }

        if (contrasena.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            return false;
        }

        try {
            return BCrypt.checkpw(contrasena, hashAlmacenado);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
