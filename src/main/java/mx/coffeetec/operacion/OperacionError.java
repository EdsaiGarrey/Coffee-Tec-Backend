package mx.coffeetec.operacion;

public final class OperacionError extends RuntimeException {
    private final int estado;

    public OperacionError(int estado, String mensaje) {
        super(mensaje);
        this.estado = estado;
    }

    public int estado() {
        return estado;
    }

    public static OperacionError datos(String mensaje) {
        return new OperacionError(400, mensaje);
    }

    public static OperacionError conflicto(String mensaje) {
        return new OperacionError(409, mensaje);
    }
}
