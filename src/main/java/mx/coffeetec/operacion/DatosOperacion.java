package mx.coffeetec.operacion;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Set;

public final class DatosOperacion {
    private DatosOperacion() {}

    public static void campos(JsonNode objeto, String... permitidos) {
        if (objeto == null || !objeto.isObject()) throw OperacionError.datos("Se requiere un objeto JSON");
        Set<String> nombres = Set.of(permitidos);
        objeto.fieldNames().forEachRemaining(nombre -> {
            if (!nombres.contains(nombre)) throw OperacionError.datos("Campo no permitido: " + nombre);
        });
    }

    public static String texto(JsonNode objeto, String campo, int maximo, boolean requerido) {
        JsonNode valor = objeto.get(campo);
        if (valor == null || valor.isNull()) {
            if (!requerido) return null;
            throw OperacionError.datos("Completa el campo " + campo);
        }
        if (!valor.isTextual()) throw OperacionError.datos("Se requiere texto en " + campo);
        String texto = valor.textValue().strip();
        if (texto.length() > maximo || texto.indexOf(0) >= 0) throw OperacionError.datos("Valor inválido en " + campo);
        if (texto.isEmpty() && requerido) throw OperacionError.datos("Completa el campo " + campo);
        return texto.isEmpty() ? null : texto;
    }

    public static String opcion(JsonNode objeto, String campo, String... opciones) {
        String valor = texto(objeto, campo, 24, true);
        if (!Set.of(opciones).contains(valor)) throw OperacionError.datos("Opción inválida en " + campo);
        return valor;
    }

    static Long identificador(JsonNode objeto, String campo, boolean requerido) {
        JsonNode valor = objeto.get(campo);
        if (!requerido && (valor == null || valor.isNull())) return null;
        if (valor == null || !valor.isIntegralNumber() || !valor.canConvertToLong() || valor.longValue() < 1)
            throw OperacionError.datos("Identificador inválido en " + campo);
        return valor.longValue();
    }

    static int cantidad(JsonNode objeto) {
        JsonNode valor = objeto.get("cantidad");
        if (valor == null || !valor.isIntegralNumber() || !valor.canConvertToInt()
                || valor.intValue() < 1 || valor.intValue() > 1000)
            throw OperacionError.datos("Cada cantidad debe ser un entero de 1 a 1000");
        return valor.intValue();
    }

    static BigDecimal decimal(JsonNode objeto, String campo, int escala, boolean admiteCero) {
        JsonNode valor = objeto.get(campo);
        if (valor == null || !valor.isNumber()) throw OperacionError.datos("Se requiere un número en " + campo);
        BigDecimal cantidad = valor.decimalValue();
        if (cantidad.signum() < 0 || (!admiteCero && cantidad.signum() == 0)
                || cantidad.compareTo(BigDecimal.TEN.pow(14 - escala)) >= 0
                || cantidad.stripTrailingZeros().scale() > escala)
            throw OperacionError.datos("Importe o cantidad fuera de rango en " + campo);
        return cantidad.setScale(escala, RoundingMode.UNNECESSARY);
    }

    static boolean verdadero(JsonNode objeto, String campo) {
        JsonNode valor = objeto.get(campo);
        if (valor != null && !valor.isBoolean()) throw OperacionError.datos("Se requiere un booleano en " + campo);
        return valor != null && valor.booleanValue();
    }
}
