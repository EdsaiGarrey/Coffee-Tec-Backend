package mx.coffeetec.seguridad;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** Política para credenciales nuevas; no se aplica a la verificación de hashes existentes. */
public final class PasswordPolicy {
    private PasswordPolicy() {}
    private static final Pattern UPPER = Pattern.compile("\\p{Lu}");
    private static final Pattern LOWER = Pattern.compile("\\p{Ll}");
    private static final Pattern NUMBER = Pattern.compile("\\p{Nd}");
    private static final Pattern SPECIAL = Pattern.compile("[\\p{P}\\p{S}]");
    private static final Pattern INVALID = Pattern.compile("[\\p{Cc}\\p{Cs}]");

    public static final class InvalidPassword extends IllegalArgumentException {
        public InvalidPassword(String message) { super(message); }
    }

    public static void validate(String value) {
        if (value == null || value.codePointCount(0, value.length()) < 12)
            throw new InvalidPassword("Usa al menos 12 caracteres.");
        if (INVALID.matcher(value).find())
            throw new InvalidPassword("La contraseña no admite caracteres de control ni Unicode inválido.");
        if (value.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new InvalidPassword("La contraseña no debe superar 72 bytes UTF-8.");
        if (!UPPER.matcher(value).find()) throw new InvalidPassword("Agrega una letra mayúscula.");
        if (!LOWER.matcher(value).find()) throw new InvalidPassword("Agrega una letra minúscula.");
        if (!NUMBER.matcher(value).find()) throw new InvalidPassword("Agrega un número.");
        if (!SPECIAL.matcher(value).find()) throw new InvalidPassword("Agrega un carácter especial.");
    }
}
