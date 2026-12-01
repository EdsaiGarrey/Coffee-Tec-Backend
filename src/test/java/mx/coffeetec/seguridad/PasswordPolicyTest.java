package mx.coffeetec.seguridad;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PasswordPolicyTest {
    @Test void aceptaComplejidadYUnicode() {
        assertDoesNotThrow(() -> PasswordPolicy.validate("CafeSeguro42!"));
        assertDoesNotThrow(() -> PasswordPolicy.validate("ÑandúSeguro42!"));
        assertDoesNotThrow(() -> PasswordPolicy.validate("Aa1!" + "x".repeat(68)));
    }
    @Test void rechazaCadaRequisito() {
        for (String valor : new String[]{"Aa1!", "cafeseguro42!", "CAFESEGURO42!", "CafeSeguro!!", "CafeSeguro42", "Aa1!" + "é".repeat(35), ("CafeSeguro42!" + (char) 0)}) {
            assertThrows(PasswordPolicy.InvalidPassword.class, () -> PasswordPolicy.validate(valor), valor);
        }
    }
    @Test void mantieneAccesoConHashAnterior() {
        String anterior = "CoffeeTecSoloPruebas42";
        String hash = org.mindrot.jbcrypt.BCrypt.hashpw(anterior, org.mindrot.jbcrypt.BCrypt.gensalt(4));
        assertTrue(PasswordUtil.verifyPassword(anterior, hash));
        assertFalse(PasswordUtil.verifyPassword("incorrecta", hash));
        assertThrows(PasswordPolicy.InvalidPassword.class, () -> PasswordUtil.hashPassword(anterior));
    }
}
