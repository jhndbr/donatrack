package com.donatrack.common;

import com.donatrack.common.dto.NotificacionRequestDto;
import com.donatrack.common.enums.CanalNotificacion;
import com.donatrack.common.enums.PeriodoNecesidad;
import com.donatrack.common.events.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CommonDtosContractTest {

    private ObjectMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
    }

    @Test
    void donanteRegistradoEventNuncaSerializaPasswordTemporal() throws Exception {
        DonanteRegistradoEvent ev = new DonanteRegistradoEvent(
                10L, "Ana", "ana@test.com", CanalNotificacion.WHATSAPP,
                "+5491112345678", "ana@test.com", "SecretoSuper123!", "WEB"
        );

        String json = mapper.writeValueAsString(ev);
        assertFalse(json.contains("SecretoSuper123!"), "passwordTemporal no debe serializarse en JSON");
        assertFalse(json.contains("passwordTemporal"), "La clave passwordTemporal no debe exponerse en JSON");

        DonanteRegistradoEvent deserialized = mapper.readValue(json, DonanteRegistradoEvent.class);
        assertEquals(10L, deserialized.getIdDonante());
        assertEquals(CanalNotificacion.WHATSAPP, deserialized.getCanalPreferido());
        assertNull(deserialized.getPasswordTemporal());
    }

    @Test
    void eventosIgnoranCamposDesconocidosParaEvolucionDeEsquema() throws Exception {
        String jsonConCampoExtra = """
                {
                  "idDonacion": 42,
                  "categoria": "Alimentos",
                  "subcategoria": "Leche",
                  "cantidad": 25.0,
                  "campoFuturoV2": "valor-nuevo"
                }
                """;
        DonacionAsignadaEvent ev = mapper.readValue(jsonConCampoExtra, DonacionAsignadaEvent.class);
        assertEquals(42L, ev.getIdDonacion());
        assertEquals("Leche", ev.getSubcategoria());
    }

    @Test
    void periodoNecesidadDeserializaViaJsonCreator() throws Exception {
        assertEquals(PeriodoNecesidad.DIARIA, mapper.readValue("\"diaria\"", PeriodoNecesidad.class));
        assertEquals(PeriodoNecesidad.QUINCENAL, mapper.readValue("\"Quincenal (Cada 15 días)\"", PeriodoNecesidad.class));
        assertEquals(PeriodoNecesidad.ANUAL, mapper.readValue("\"año\"", PeriodoNecesidad.class));
        assertThrows(IllegalArgumentException.class, () -> PeriodoNecesidad.fromString("desconocido"));
    }

    @Test
    void canalNotificacionDeserializaCorrectamente() throws Exception {
        assertEquals(CanalNotificacion.EMAIL, mapper.readValue("\"email\"", CanalNotificacion.class));
        assertEquals(CanalNotificacion.SMS, mapper.readValue("\"sms\"", CanalNotificacion.class));
        assertEquals(CanalNotificacion.WHATSAPP, mapper.readValue("\"whatsapp\"", CanalNotificacion.class));
    }

    @Test
    void notificacionRequestDtoRoundTrip() throws Exception {
        NotificacionRequestDto dto = new NotificacionRequestDto(
                "+5491100001111", CanalNotificacion.SMS, "Aviso", "Tu donación fue entregada"
        );
        String json = mapper.writeValueAsString(dto);
        NotificacionRequestDto restored = mapper.readValue(json, NotificacionRequestDto.class);
        assertEquals(dto.getDestinatario(), restored.getDestinatario());
        assertEquals(CanalNotificacion.SMS, restored.getCanal());
        assertEquals(dto.getAsunto(), restored.getAsunto());
    }

    @Test
    void rutaYCamionEnPuertaRoundTrip() throws Exception {
        RutaIniciadaEvent ruta = new RutaIniciadaEvent("R-1", "AB123CD", List.of(1L, 2L), List.of("a@b.com"), "http://localhost:8086/donante/tracking");
        RutaIniciadaEvent restoredRuta = mapper.readValue(mapper.writeValueAsString(ruta), RutaIniciadaEvent.class);
        assertEquals("R-1", restoredRuta.getIdRuta());
        assertEquals(2, restoredRuta.getIdsDonaciones().size());

        CamionEnPuertaEvent puerta = new CamionEnPuertaEvent();
        puerta.setIdEntrega("E-1");
        puerta.setIdDonacion(5L);
        CamionEnPuertaEvent restoredPuerta = mapper.readValue(mapper.writeValueAsString(puerta), CamionEnPuertaEvent.class);
        assertEquals("E-1", restoredPuerta.getIdEntrega());
        assertEquals(5L, restoredPuerta.getIdDonacion());
    }
}
