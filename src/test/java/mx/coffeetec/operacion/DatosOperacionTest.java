package mx.coffeetec.operacion;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DatosOperacionTest {
    private final ObjectMapper json = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    @Test
    void conservaCentavosSinRedondear() throws Exception {
        assertEquals(new BigDecimal("32.10"), DatosOperacion.decimal(json.readTree("{\"monto\":32.10}"), "monto", 2, false));
        var fraccion = json.readTree("{\"monto\":0.001}");
        assertThrows(OperacionError.class, () -> DatosOperacion.decimal(fraccion, "monto", 2, false));
    }

    @Test
    void rechazaCantidadesFueraDeRango() throws Exception {
        for (String valor : new String[] {"0", "-1", "1.5", "1001", "\"2\""}) {
            var datos = json.readTree("{\"cantidad\":" + valor + "}");
            assertThrows(OperacionError.class, () -> DatosOperacion.cantidad(datos), valor);
        }
        assertEquals(1000, DatosOperacion.cantidad(json.readTree("{\"cantidad\":1000}")));
    }

    @Test
    void permiteAjustarAInventarioVacio() throws Exception {
        var datos = json.readTree("{\"cantidad\":0}");
        assertEquals(new BigDecimal("0.000"), DatosOperacion.decimal(datos, "cantidad", 3, true));
        assertThrows(OperacionError.class, () -> DatosOperacion.decimal(datos, "cantidad", 3, false));
    }

    @Test
    void rechazaIdentidadYPrecioExternosEnUnaPartida() throws Exception {
        var partida = json.readTree("{\"idProducto\":2,\"cantidad\":3,\"precioUnitario\":0}");
        assertThrows(OperacionError.class, () -> DatosOperacion.campos(partida, "idProducto", "cantidad"));
    }
}
