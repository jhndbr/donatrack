package com.donatrack.frontend;

import com.donatrack.frontend.security.UserSession;
import com.donatrack.frontend.service.ApiClientService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class FrontendControllersTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private ApiClientService apiClientService;

    @Test
    @DisplayName("GET / debe renderizar la landing page principal")
    void testLandingPage() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(view().name("index"));
    }

    @Test
    @DisplayName("GET /comprobantes debe renderizar la página de comprobantes institucionales")
    void testComprobantesPage() throws Exception {
        mockMvc.perform(get("/comprobantes"))
                .andExpect(status().isOk())
                .andExpect(view().name("comprobantes"));
    }

    @Test
    @DisplayName("GET /comprobantes/donacion/{id} debe permitir acceso público sin sesión para ver fotos del comprobante")
    void testComprobantePublicoPorDonacionSinSesion() throws Exception {
        when(apiClientService.obtenerComprobanteEntregaPorDonacion(3L)).thenReturn(Map.of(
                "idDonacion", 3L,
                "nombreEntidad", "Comedor Armando",
                "fotosConfirmacionUrls", List.of("/api/v1/donaciones/imagenes/foto.jpg")
        ));

        mockMvc.perform(get("/comprobantes/donacion/3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idDonacion").value(3))
                .andExpect(jsonPath("$.fotosConfirmacionUrls[0]").value("/api/v1/donaciones/imagenes/foto.jpg"));
    }

    @Test
    @DisplayName("GET /privacidad debe renderizar los términos y políticas")
    void testPrivacidadPage() throws Exception {
        mockMvc.perform(get("/privacidad"))
                .andExpect(status().isOk())
                .andExpect(view().name("privacidad"));
    }

    @Test
    @DisplayName("GET /admin sin sesión debe redirigir a /login por seguridad")
    void testAdminUnauthenticatedRedirect() throws Exception {
        mockMvc.perform(get("/admin"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?unauthorized=true&redirect=/admin"));
    }

    @Test
    @DisplayName("GET /donante sin sesión debe redirigir a /login")
    void testDonanteUnauthenticatedRedirect() throws Exception {
        mockMvc.perform(get("/donante"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?unauthorized=true&redirect=/donante"));
    }

    @Test
    @DisplayName("GET /beneficiaria sin sesión debe redirigir a /login")
    void testBeneficiariaUnauthenticatedRedirect() throws Exception {
        mockMvc.perform(get("/beneficiaria"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?unauthorized=true&redirect=/beneficiaria"));
    }

    @Test
    @DisplayName("GET /admin con rol no autorizado (ROLE_DONANTE) debe redirigir con denied=true")
    void testAdminRoleMismatchRedirect() throws Exception {
        UserSession donanteSession = new UserSession("donante1", "Juan Donante", "juan@test.com", "ROLE_DONANTE");
        mockMvc.perform(get("/admin").sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, donanteSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?denied=true"));
    }

    @Test
    @DisplayName("GET /donante con sesión válida debe renderizar el portal del donante")
    void testDonanteDashboard() throws Exception {
        UserSession session = new UserSession("donante1", "Juan Donante", "juan@test.com", "ROLE_DONANTE");
        session.setDonanteId(1L);

        when(apiClientService.listarDonaciones(any())).thenReturn(List.of(
                Map.of("id", 1L, "estado", "EN_DEPOSITO", "bienes", List.of(), "categoria", "Alimentos")
        ));
        when(apiClientService.obtenerMetricasDonante(any())).thenReturn(
                Map.of("puntosTotales", 100, "misionesCompletadas", 2, "categoria", "ORO", "totalDonaciones", 5, "totalBienesDonados", 20)
        );
        when(apiClientService.listarInsigniasDonante(any())).thenReturn(List.of());

        mockMvc.perform(get("/donante").sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session))
                .andExpect(status().isOk())
                .andExpect(view().name("donante/dashboard"))
                .andExpect(model().attributeExists("donaciones"))
                .andExpect(model().attributeExists("metricas"));
    }

    @Test
    @DisplayName("GET /beneficiaria con sesión válida debe renderizar el portal de entidad beneficiaria")
    void testBeneficiariaDashboard() throws Exception {
        UserSession session = new UserSession("comedor1", "Comedor Esperanza", "comedor@test.com", "ROLE_BENEFICIARIA");
        session.setEntidadId(1L);

        when(apiClientService.listarEntidades()).thenReturn(List.of(
                Map.of("id", 1L, "nombre", "Comedor Los Bajitos")
        ));
        when(apiClientService.listarDonaciones(any())).thenReturn(List.of(
                Map.of("id", 1L, "subcategoria", "LACTEOS", "estado", "LISTA_PARA_ENTREGAR", "cantidad", 50.0, "unidadMedida", "LITROS")
        ));

        mockMvc.perform(get("/beneficiaria").sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session))
                .andExpect(status().isOk())
                .andExpect(view().name("beneficiaria/dashboard"))
                .andExpect(model().attributeExists("entidades"))
                .andExpect(model().attributeExists("donacionesAsignadas"));
    }

    @Test
    @DisplayName("GET /admin con sesión válida debe renderizar el panel administrativo")
    void testAdminDashboard() throws Exception {
        UserSession session = new UserSession("admin", "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");

        when(apiClientService.listarDonaciones(any())).thenReturn(List.of());
        when(apiClientService.listarCamiones()).thenReturn(List.of());
        when(apiClientService.listarEntidades()).thenReturn(List.of());
        when(apiClientService.listarDonantes()).thenReturn(List.of());

        mockMvc.perform(get("/admin").sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/dashboard"))
                .andExpect(model().attributeExists("totalDonaciones"))
                .andExpect(model().attributeExists("totalCamiones"));
    }

    @Test
    @DisplayName("GET /admin/rankings con sesión válida debe renderizar la vista de tabla de posiciones")
    void testAdminRankings() throws Exception {
        UserSession session = new UserSession("admin", "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");

        when(apiClientService.obtenerRankingMensual(any(), any())).thenReturn(List.of(
                Map.of("idDonante", 1L, "nombreDonante", "Juan Pérez", "puntosMes", 150, "misionesCompletadasMes", 4, "posicion", 1)
        ));

        mockMvc.perform(get("/admin/rankings").sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/rankings"))
                .andExpect(model().attributeExists("rankings"));
    }

    @Test
    @DisplayName("POST /login con credenciales inválidas debe fallar y redirigir con error")
    void testLoginInvalidCredentials() throws Exception {
        mockMvc.perform(post("/login")
                        .param("username", "admin")
                        .param("password", "clave_incorrecta"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?error=bad_credentials"));
    }

    @Test
    @DisplayName("POST /login con admin/admin123 debe autenticar y redirigir a /admin")
    void testLoginAdminSuccess() throws Exception {
        mockMvc.perform(post("/login")
                        .param("username", "admin")
                        .param("password", "admin123"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin"))
                .andExpect(result -> {
                    org.junit.jupiter.api.Assertions.assertNotNull(
                            result.getRequest().getSession().getAttribute(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY)
                    );
                });
    }

    @Test
    @DisplayName("GET /logout debe invalidar sesión y redirigir a /login")
    void testLogout() throws Exception {
        UserSession session = new UserSession("admin", "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");
        mockMvc.perform(get("/logout").sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    @DisplayName("GET /admin/donaciones/nueva con sesión admin debe renderizar formulario de depósito")
    void testAdminNuevaDonacionForm() throws Exception {
        UserSession session = new UserSession("admin", "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");

        when(apiClientService.listarDonantes()).thenReturn(List.of(
                Map.of("id", 1L, "nombreCompleto", "Juan Pérez", "emailPrincipal", "juan@test.com")
        ));

        mockMvc.perform(get("/admin/donaciones/nueva")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/nueva_donacion"))
                .andExpect(model().attributeExists("donantes"));
    }

    @Test
    @DisplayName("POST /admin/donaciones/nueva con múltiples ítems, categorías y fotos registra lote en depósito")
    void testAdminGuardarDonacionMultiplesItemsConCategoriaYFoto() throws Exception {
        UserSession session = new UserSession("admin", "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");

        when(apiClientService.crearDonacionSegmentada(eq(1L), any())).thenReturn(true);

        mockMvc.perform(post("/admin/donaciones/nueva")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session)
                        .param("donanteId", "1")
                        .param("descripcionGeneral", "Recepción turno mañana")
                        .param("nombreBien", "Arroz grano largo", "Camperas de abrigo")
                        .param("categoria", "Alimentos", "Vestimenta")
                        .param("subcategoria", "arroz", "camperas")
                        .param("cantidad", "25.0", "10.0")
                        .param("unidadMedida", "KG", "UNIDADES")
                        .param("esUsado", "false", "true")
                        .param("fechaVencimiento", "2027-06-30", "")
                        .param("fotoUrl", "https://ejemplo.com/arroz.jpg", "https://ejemplo.com/camperas.jpg"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("POST /beneficiaria/confirmar debe confirmar entrega y redirigir a /beneficiaria")
    void testBeneficiariaConfirmarRecepcionPost() throws Exception {
        UserSession session = new UserSession("comedor1", "Comedor Esperanza", "comedor@test.com", "ROLE_BENEFICIARIA");
        session.setEntidadId(1L);

        when(apiClientService.confirmarEntregaPorDonacion(eq(1L), any(), any(), any(), any(), any())).thenReturn(true);
        when(apiClientService.entregarDonacion(any(), any())).thenReturn(true);

        mockMvc.perform(post("/beneficiaria/confirmar")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session)
                        .param("donacionId", "1")
                        .param("fotoUrl", "https://img.test/foto.jpg")
                        .param("observaciones", "Recibido todo en orden"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/beneficiaria"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("POST /beneficiaria/necesidades debe registrar necesidad y redirigir a /beneficiaria")
    void testBeneficiariaRegistrarNecesidadPost() throws Exception {
        UserSession session = new UserSession("comedor1", "Comedor Esperanza", "comedor@test.com", "ROLE_BENEFICIARIA");
        session.setEntidadId(1L);

        when(apiClientService.crearNecesidad(any(), any())).thenReturn(true);

        mockMvc.perform(post("/beneficiaria/necesidades")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session)
                        .param("subcategoria", "leche")
                        .param("descripcion", "Leche para niños")
                        .param("tipo", "EXTRAORDINARIA")
                        .param("cantidadSolicitada", "50.0")
                        .param("unidadMedida", "litros"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/beneficiaria"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("POST /admin/donaciones/nueva debe registrar donación segmentada con descripcion y redirigir a /admin")
    void testAdminGuardarDonacionSegmentadaPost() throws Exception {
        UserSession session = new UserSession("admin", "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");

        when(apiClientService.crearDonacionSegmentada(any(), any())).thenReturn(true);

        mockMvc.perform(post("/admin/donaciones/nueva")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session)
                        .param("donanteId", "1")
                        .param("nombreBien", "Fideos guiseros")
                        .param("subcategoria", "fideos")
                        .param("cantidad", "40.0")
                        .param("unidadMedida", "kg")
                        .param("esUsado", "false"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin"));
    }

    @Test
    @DisplayName("POST /registro/donante debe invocar creación en ApiClient y redirigir a /login")
    void testRegistroDonantePublico() throws Exception {
        when(apiClientService.crearDonanteHumana(any())).thenReturn(Map.of("id", 10L, "nombre", "Carlos"));

        mockMvc.perform(post("/registro/donante")
                        .param("nombre", "Carlos")
                        .param("apellido", "Gómez")
                        .param("dni", "35123456")
                        .param("edad", "30")
                        .param("email", "carlos@test.com")
                        .param("direccion", "Av. Rivadavia 1234"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("POST /registro/entidad debe invocar creación en ApiClient y redirigir a /login")
    void testRegistroEntidadPublico() throws Exception {
        when(apiClientService.crearEntidad(any())).thenReturn(Map.of("id", 20L, "razonSocial", "Hogar Niños"));

        mockMvc.perform(post("/registro/entidad")
                        .param("razonSocial", "Hogar Niños")
                        .param("direccion", "Belgrano 500")
                        .param("telefono", "11-2345-6789")
                        .param("email", "hogar@test.com"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("GET /donante/donaciones/{id}/historial retorna el historial de estados de la donación")
    void testHistorialDonacionEndpoint() throws Exception {
        UserSession session = new UserSession("donante1", "Juan Donante", "juan@test.com", "ROLE_DONANTE");
        session.setDonanteId(1L);

        when(apiClientService.obtenerHistorialDonacion(1L)).thenReturn(List.of(
                Map.of("estadoNuevo", "EN_DEPOSITO", "motivo", "Ingreso", "usuario", "OPERADOR")
        ));

        mockMvc.perform(get("/donante/donaciones/1/historial")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].estadoNuevo").value("EN_DEPOSITO"));
    }

    @Test
    @DisplayName("POST /donante/insignias/{id}/visibilidad actualiza la visibilidad de la insignia (CU-52)")
    void testAlternarVisibilidadInsignia() throws Exception {
        UserSession session = new UserSession("donante1", "Juan Donante", "juan@test.com", "ROLE_DONANTE");
        session.setDonanteId(1L);

        when(apiClientService.alternarVisibilidadInsignia(10L, true)).thenReturn(true);

        mockMvc.perform(post("/donante/insignias/10/visibilidad")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session)
                        .param("visible", "true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/donante/incentivos"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("POST /beneficiaria/fallida registra incidencia de entrega no recibida (CU-44)")
    void testRegistrarEntregaFallida() throws Exception {
        UserSession session = new UserSession("comedor1", "Comedor Esperanza", "comedor@test.com", "ROLE_BENEFICIARIA");
        session.setEntidadId(1L);

        when(apiClientService.registrarEntregaFallida("ENT-01", "Camión no llegó", true)).thenReturn(true);

        mockMvc.perform(post("/beneficiaria/fallida")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session)
                        .param("idEntrega", "ENT-01")
                        .param("motivo", "Camión no llegó")
                        .param("replanificable", "true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/beneficiaria"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("POST /admin/donantes/{id}/baja aplica baja lógica a donante (CU-11)")
    void testBajaLogicaDonante() throws Exception {
        UserSession session = new UserSession("admin", "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");

        when(apiClientService.darDeBajaDonante(5L, "Solicitud formal")).thenReturn(true);

        mockMvc.perform(post("/admin/donantes/5/baja")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session)
                        .param("motivo", "Solicitud formal"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("POST /admin/entidades/{id}/baja aplica baja lógica a entidad (CU-25)")
    void testBajaLogicaEntidad() throws Exception {
        UserSession session = new UserSession("admin", "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");

        when(apiClientService.darDeBajaEntidad(8L, "Cierre de sede")).thenReturn(true);

        mockMvc.perform(post("/admin/entidades/8/baja")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session)
                        .param("motivo", "Cierre de sede"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("GET /api/v1/donaciones/imagenes/{archivo} sirve imagen proxy sin requerir autenticación")
    void testServirImagenDonacionProxy() throws Exception {
        byte[] dummyBytes = new byte[]{1, 2, 3, 4};
        when(apiClientService.obtenerImagenDonacion("prueba.png"))
                .thenReturn(org.springframework.http.ResponseEntity.ok()
                        .contentType(org.springframework.http.MediaType.IMAGE_PNG)
                        .body(dummyBytes));

        mockMvc.perform(get("/api/v1/donaciones/imagenes/prueba.png"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(content().bytes(dummyBytes));
    }

    @Test
    @DisplayName("GET /api/v1/donaciones/imagenes/{archivo} inexistente devuelve fallback SVG 200 OK")
    void testServirImagenDonacionFallbackSvg() throws Exception {
        when(apiClientService.obtenerImagenDonacion("inexistente.jpg"))
                .thenReturn(org.springframework.http.ResponseEntity.notFound().build());

        mockMvc.perform(get("/api/v1/donaciones/imagenes/inexistente.jpg"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("image/svg+xml")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("<svg")));
    }

    @Test
    @DisplayName("GET /uploads/{archivo} no requiere sesión y sirve recurso o fallback SVG")
    void testServirUploadsSinSesion() throws Exception {
        mockMvc.perform(get("/uploads/test_foto.jpg"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("image/")));
    }

    @Test
    @DisplayName("GET /images/placeholder-entrega.svg devuelve el vector SVG con status 200")
    void testPlaceholderEntregaDirecto() throws Exception {
        mockMvc.perform(get("/images/placeholder-entrega.svg"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("image/svg+xml")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("<svg")));
    }

    @Test
    @DisplayName("POST /admin/matchmaking/ejecutar dispara el batch de asignación de donaciones")
    void testEjecutarMatchmakingBatchAdmin() throws Exception {
        UserSession session = new UserSession("admin", "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");

        when(apiClientService.ejecutarMatchmakingBatch()).thenReturn(Map.of("donacionesAsignadas", 2));

        mockMvc.perform(post("/admin/matchmaking/ejecutar")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("GET /api/direcciones/validar retorna evaluación geográfica en JSON")
    void testValidarDireccionEndpoint() throws Exception {
        when(apiClientService.normalizarDireccion("Av. Corrientes 1234"))
                .thenReturn(Map.of(
                        "esValida", true,
                        "nomenclatura", "AV CORRIENTES 1234, CABA",
                        "latitud", -34.6037,
                        "longitud", -58.3816
                ));

        mockMvc.perform(get("/api/direcciones/validar").param("direccion", "Av. Corrientes 1234"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.esValida").value(true))
                .andExpect(jsonPath("$.nomenclatura").value("AV CORRIENTES 1234, CABA"))
                .andExpect(jsonPath("$.latitud").value(-34.6037));
    }

    @Test
    @DisplayName("POST /registro/donante con dirección inválida debe rechazar con mensaje de error")
    void testRegistroDonanteDireccionInvalida() throws Exception {
        when(apiClientService.normalizarDireccion("Calle Fantasma 9999"))
                .thenReturn(Map.of("esValida", false, "mensajeValidacion", "La dirección no existe"));

        mockMvc.perform(post("/registro/donante")
                        .param("nombre", "Juan")
                        .param("apellido", "Pérez")
                        .param("dni", "35123456")
                        .param("email", "juan@test.com")
                        .param("direccion", "Calle Fantasma 9999"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/registro"))
                .andExpect(flash().attributeExists("mensajeError"));
    }

    @Test
    @DisplayName("POST /registro/entidad con dirección inválida debe rechazar y solicitar dirección real")
    void testRegistroEntidadDireccionInvalida() throws Exception {
        when(apiClientService.normalizarDireccion("Calle Invalida Sin Altura"))
                .thenReturn(Map.of("esValida", false, "mensajeValidacion", "Falta número de puerta"));

        mockMvc.perform(post("/registro/entidad")
                        .param("razonSocial", "Comedor Solidario")
                        .param("direccion", "Calle Invalida Sin Altura")
                        .param("telefono", "11223344")
                        .param("email", "comedor@test.com"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/registro"))
                .andExpect(flash().attributeExists("mensajeError"));
    }

    @Test
    @DisplayName("GET /donante/notificaciones renderiza el centro de avisos del donante")
    void testDonanteNotificaciones() throws Exception {
        UserSession session = new UserSession("donante1", "Juan Donante", "juan@test.com", "ROLE_DONANTE");
        session.setDonanteId(1L);

        when(apiClientService.obtenerDonante(1L)).thenReturn(Map.of("id", 1L, "emailPrincipal", "juan@test.com"));
        when(apiClientService.listarNotificaciones("juan@test.com")).thenReturn(List.of(
                Map.of("id", 1, "canal", "EMAIL", "destinatario", "juan@test.com", "asunto", "Donación Asignada", "estado", "ENVIADO", "claveEvento", "notif-donante-asignacion-1")
        ));

        mockMvc.perform(get("/donante/notificaciones")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session))
                .andExpect(status().isOk())
                .andExpect(view().name("donante/notificaciones"))
                .andExpect(model().attributeExists("notificaciones", "emailDonante"));
    }

    @Test
    @DisplayName("GET /admin/notificaciones y POST /admin/notificaciones/test gestionan auditoría y envíos de prueba")
    void testAdminNotificaciones() throws Exception {
        UserSession session = new UserSession("admin", "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");

        when(apiClientService.obtenerEstadisticasNotificaciones()).thenReturn(Map.of(
                "totalRegistros", 5,
                "enviados", 5,
                "fallidos", 0,
                "duplicadosIgnorados", 5
        ));
        when(apiClientService.listarNotificaciones(null)).thenReturn(List.of(
                Map.of("id", 1, "canal", "EMAIL", "destinatario", "juan@test.com", "asunto", "Donación Asignada", "estado", "ENVIADO", "claveEvento", "notif-1")
        ));
        when(apiClientService.enviarNotificacionPrueba("EMAIL", "test@donatrack.org", "Asunto Test", "Mensaje Test")).thenReturn(true);

        mockMvc.perform(get("/admin/notificaciones")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/notificaciones"))
                .andExpect(model().attributeExists("estadisticas", "notificaciones"));

        mockMvc.perform(post("/admin/notificaciones/test")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session)
                        .param("canal", "EMAIL")
                        .param("destinatario", "test@donatrack.org")
                        .param("asunto", "Asunto Test")
                        .param("mensaje", "Mensaje Test"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/notificaciones"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("GET /donante/notificaciones solo consulta notificaciones del email del donante y nunca devuelve todas")
    void testDonanteNotificacionesAislado() throws Exception {
        UserSession donanteSession = new UserSession("donante_juan", "Juan Pérez", "juan.donante@example.com", "ROLE_DONANTE");
        donanteSession.setDonanteId(25L);

        when(apiClientService.obtenerDonante(25L)).thenReturn(Map.of(
                "id", 25L,
                "nombreCompleto", "Juan Pérez",
                "emailPrincipal", "juan.donante@example.com"
        ));
        when(apiClientService.listarNotificaciones("juan.donante@example.com")).thenReturn(List.of(
                Map.of("id", 101, "canal", "EMAIL", "destinatario", "juan.donante@example.com", "asunto", "Notif Juan", "estado", "ENVIADO")
        ));

        mockMvc.perform(get("/donante/notificaciones")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, donanteSession))
                .andExpect(status().isOk())
                .andExpect(view().name("donante/notificaciones"))
                .andExpect(model().attribute("emailDonante", "juan.donante@example.com"))
                .andExpect(model().attribute("notificaciones", org.hamcrest.Matchers.hasSize(1)));
    }

    @Test
    @DisplayName("POST /registro/juridica registra donante corporativo exitosamente")
    void testRegistroDonanteJuridica() throws Exception {
        when(apiClientService.crearDonanteJuridica(any())).thenReturn(Map.of("id", 88L, "razonSocial", "Empresa S.A."));

        mockMvc.perform(post("/registro/juridica")
                        .param("razonSocial", "Empresa S.A.")
                        .param("cuit", "30-99887766-5")
                        .param("tipo", "Empresa")
                        .param("rubro", "Alimentos")
                        .param("email", "rse@empresa.com")
                        .param("password", "empresa123")
                        .param("telefono", "11-4000-0000")
                        .param("direccion", "Av. San Juan 1000, CABA"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("POST /admin/donaciones/{id}/marcar-vencida invoca actualización y redirige a /admin")
    void testMarcarDonacionVencida() throws Exception {
        UserSession adminSession = new UserSession("admin", "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");
        when(apiClientService.actualizarEstadoDonacion(10L, "VENCIDA", "Caducidad")).thenReturn(true);

        mockMvc.perform(post("/admin/donaciones/10/marcar-vencida")
                        .param("motivo", "Caducidad")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, adminSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("POST /admin/camiones/{id}/baja da de baja unidad y redirige")
    void testDarDeBajaCamion() throws Exception {
        UserSession adminSession = new UserSession("admin", "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");
        when(apiClientService.darDeBajaCamion("CAM-01", "Falla de motor")).thenReturn(true);

        mockMvc.perform(post("/admin/camiones/CAM-01/baja")
                        .param("motivo", "Falla de motor")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, adminSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/camiones"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("GET /chofer con sesión ROLE_CHOFER muestra la hoja de ruta y paradas")
    void testPanelChofer() throws Exception {
        UserSession choferSession = new UserSession("chofer", "Chofer Flota", "chofer@donatrack.org", "ROLE_CHOFER");

        when(apiClientService.listarRutas()).thenReturn(List.of(
                Map.of("id", "RUTA-1", "patenteCamion", "AE789XY", "estado", "EN_CURSO")
        ));
        when(apiClientService.listarCamiones()).thenReturn(List.of(
                Map.of("id", "CAM-1", "patente", "AE789XY")
        ));
        when(apiClientService.listarEntregasPorRuta("RUTA-1")).thenReturn(List.of(
                Map.of("id", "ENT-1", "nombreEntidad", "Comedor Esperanza", "estado", "PENDIENTE", "idDonacion", 1L)
        ));

        mockMvc.perform(get("/chofer")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, choferSession))
                .andExpect(status().isOk())
                .andExpect(view().name("chofer/ruta"))
                .andExpect(model().attributeExists("rutas"))
                .andExpect(model().attributeExists("rutaActiva"));
    }

    @Test
    @DisplayName("POST /chofer/rutas/{id}/iniciar inicia recorrido logístico")
    void testIniciarRutaChofer() throws Exception {
        UserSession choferSession = new UserSession("chofer", "Chofer Flota", "chofer@donatrack.org", "ROLE_CHOFER");
        when(apiClientService.iniciarRuta("RUTA-1")).thenReturn(true);

        mockMvc.perform(post("/chofer/rutas/RUTA-1/iniciar")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, choferSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/chofer?rutaId=RUTA-1"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("POST /chofer/telemetria transmite coordenadas GPS")
    void testTelemetriaChofer() throws Exception {
        UserSession choferSession = new UserSession("chofer", "Chofer Flota", "chofer@donatrack.org", "ROLE_CHOFER");
        when(apiClientService.reportarTelemetria("CAM-01", "AE789XY", -34.6037, -58.3816, 50.0)).thenReturn(true);

        mockMvc.perform(post("/chofer/telemetria")
                        .param("idCamion", "CAM-01")
                        .param("patente", "AE789XY")
                        .param("latitud", "-34.6037")
                        .param("longitud", "-58.3816")
                        .param("velocidad", "50.0")
                        .param("rutaId", "RUTA-1")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, choferSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/chofer?rutaId=RUTA-1"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("Según enunciado, Donante no registra donaciones directamente: /registro, /donante/nueva-donacion y POST /donante/donar redirigen a /donante; /donante/tracking muestra el mapa en vivo")
    void testDonanteLogueadoNuevaDonacionYDonar() throws Exception {
        UserSession donanteSession = new UserSession("donante_juan", "Juan Pérez", "juan.donante@example.com", "ROLE_DONANTE");
        donanteSession.setDonanteId(1L);

        when(apiClientService.obtenerDonante(1L)).thenReturn(Map.of("id", 1L, "nombreCompleto", "Juan Pérez"));
        when(apiClientService.listarDonaciones(null, 1L)).thenReturn(List.of(
                Map.of("id", 10L, "subcategoria", "Arroz", "cantidad", 15, "unidadMedida", "KG", "estado", "EN_TRASLADO")
        ));
        when(apiClientService.obtenerFlotaEnVivo()).thenReturn(List.of(
                Map.of("patente", "AF123CD", "latitud", -34.6037, "longitud", -58.3816, "velocidadKmh", 35.0)
        ));

        mockMvc.perform(get("/registro")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, donanteSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/donante"));

        mockMvc.perform(get("/donante/nueva-donacion")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, donanteSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/donante"))
                .andExpect(flash().attributeExists("mensajeInfo"));

        mockMvc.perform(post("/donante/donar")
                        .param("categoria", "Alimentos")
                        .param("subcategoria", "Arroz")
                        .param("cantidad", "15")
                        .param("unidadMedida", "KG")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, donanteSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/donante"))
                .andExpect(flash().attributeExists("mensajeInfo"));

        mockMvc.perform(get("/donante/tracking")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, donanteSession))
                .andExpect(status().isOk())
                .andExpect(view().name("donante/tracking"))
                .andExpect(model().attributeExists("flotaEnVivo"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("donanteTrackingMap")));
    }

    @Test
    @DisplayName("POST /login bloquea Open Redirect hacia dominios externos y redirige al panel de rol")
    void testLoginBloqueaOpenRedirect() throws Exception {
        mockMvc.perform(post("/login")
                        .param("username", "admin")
                        .param("password", "admin123")
                        .param("redirect", "https://evil.com/phishing"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin"));
    }

    @Test
    @DisplayName("POST /beneficiaria/confirmar bloquea IDOR cuando la donación pertenece a otra entidad")
    void testBeneficiariaConfirmarBloqueaIdor() throws Exception {
        UserSession benefSession = new UserSession("comedor_esperanza", "Comedor Esperanza", "esperanza@comedor.org", "ROLE_BENEFICIARIA");
        benefSession.setEntidadId(1L);

        when(apiClientService.obtenerDonacion(99L)).thenReturn(Map.of(
                "id", 99L,
                "entidadAsignada", Map.of("id", 2L, "nombre", "Otra Entidad")
        ));

        mockMvc.perform(post("/beneficiaria/confirmar")
                        .param("donacionId", "99")
                        .param("comentario", "Intento IDOR")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, benefSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/beneficiaria"))
                .andExpect(flash().attributeExists("mensajeError"));
    }

    @Test
    @DisplayName("GET /donante/donaciones/{id}/historial bloquea IDOR con 403 cuando la donación pertenece a otro donante")
    void testDonanteHistorialBloqueaIdor() throws Exception {
        UserSession donanteSession = new UserSession("donante_juan", "Juan Pérez", "juan.donante@example.com", "ROLE_DONANTE");
        donanteSession.setDonanteId(1L);

        when(apiClientService.obtenerDonacion(50L)).thenReturn(Map.of(
                "id", 50L,
                "donante", Map.of("id", 99L, "nombreCompleto", "Otro Donante")
        ));

        mockMvc.perform(get("/donante/donaciones/50/historial")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, donanteSession))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /donante/donaciones?subcategoria=arroz filtra por subcategoría y expone subcategoriaSeleccionada en el modelo")
    void testDonanteDonacionesFiltroPorSubcategoria() throws Exception {
        UserSession donanteSession = new UserSession("donante_juan", "Juan Pérez", "juan.donante@example.com", "ROLE_DONANTE");
        donanteSession.setDonanteId(1L);

        when(apiClientService.listarDonantes()).thenReturn(List.of(Map.of("id", 1L, "nombreCompleto", "Juan Pérez")));
        when(apiClientService.obtenerDonante(1L)).thenReturn(Map.of("id", 1L, "nombreCompleto", "Juan Pérez"));
        Map<String, Object> donacionMock = new java.util.HashMap<>();
        donacionMock.put("id", 10L);
        donacionMock.put("estado", "EN_DEPOSITO");
        donacionMock.put("subcategoria", "arroz");
        donacionMock.put("cantidad", 10);
        donacionMock.put("unidadMedida", "kg");
        donacionMock.put("fechaRecepcion", "2026-10-15T10:00:00");
        when(apiClientService.listarDonacionesPaginadas(0, 8, null, 1L, "arroz")).thenReturn(Map.of(
                "content", List.of(donacionMock),
                "totalPages", 1,
                "totalElements", 1
        ));

        mockMvc.perform(get("/donante/donaciones")
                        .param("subcategoria", "arroz")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, donanteSession))
                .andExpect(status().isOk())
                .andExpect(view().name("donante/donaciones"))
                .andExpect(model().attribute("subcategoriaSeleccionada", "arroz"));
    }

    @Test
    @DisplayName("POST /admin/donantes/registrar registra donante humano o jurídico desde el panel admin")
    void testAdminRegistrarDonante() throws Exception {
        UserSession adminSession = new UserSession("admin", "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");
        when(apiClientService.crearDonanteHumana(any())).thenReturn(Map.of("id", 77L, "nombreCompleto", "Ana Gómez"));

        mockMvc.perform(post("/admin/donantes/registrar")
                        .param("tipoDonante", "HUMANA")
                        .param("nombre", "Ana")
                        .param("apellido", "Gómez")
                        .param("dni", "40111222")
                        .param("email", "ana@ejemplo.com")
                        .param("telefono", "11-5555-4444")
                        .param("direccion", "Av. Rivadavia 2000")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, adminSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/donaciones/nueva"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("POST /beneficiaria/necesidades/{id}/editar y /eliminar y POST /admin/camiones/{id}/actualizar funcionan correctamente")
    void testCrudNecesidadesYActualizarCamion() throws Exception {
        UserSession benefSession = new UserSession("comedor_esperanza", "Comedor Esperanza", "esperanza@comedor.org", "ROLE_BENEFICIARIA");
        benefSession.setEntidadId(1L);
        UserSession adminSession = new UserSession("admin", "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");

        when(apiClientService.actualizarNecesidad(any(), any())).thenReturn(true);
        when(apiClientService.eliminarNecesidad(10L)).thenReturn(true);
        when(apiClientService.actualizarCamion(any(), any())).thenReturn(true);

        mockMvc.perform(post("/beneficiaria/necesidades/10/editar")
                        .param("entidadId", "1")
                        .param("descripcion", "Leche en polvo")
                        .param("cantidadRequerida", "20")
                        .param("urgencia", "ALTA")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, benefSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/beneficiaria/necesidades"))
                .andExpect(flash().attributeExists("mensajeExito"));

        mockMvc.perform(post("/beneficiaria/necesidades/10/eliminar")
                        .param("entidadId", "1")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, benefSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/beneficiaria/necesidades"))
                .andExpect(flash().attributeExists("mensajeExito"));

        mockMvc.perform(post("/admin/camiones/CAM-01/actualizar")
                        .param("patente", "AE123BC")
                        .param("marca", "Mercedes-Benz")
                        .param("modelo", "Atego")
                        .param("capacidadMaxKg", "8000")
                        .param("capacidadMaxVolumenM3", "35")
                        .param("estado", "DISPONIBLE")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, adminSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/camiones"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("Flujo Chofer: Arribo en puerta, Fallida, Comprobante JSON y Finalizar ruta")
    void testFlujoCompletoChoferLlegadaYConfirmacion() throws Exception {
        UserSession choferSession = new UserSession("chofer1", "Carlos Chofer", "chofer@donatrack.org", "ROLE_CHOFER");

        when(apiClientService.registrarArriboSedePorDonacion(eq(100L), any())).thenReturn(true);
        when(apiClientService.registrarEntregaFallidaPorDonacion(eq(100L), any(), anyBoolean())).thenReturn(true);
        when(apiClientService.obtenerComprobanteEntregaPorDonacion(100L)).thenReturn(Map.of(
                "idDonacion", 100L,
                "estado", "ENTREGADA",
                "nombreEntidad", "Comedor San José",
                "patenteCamion", "AE789XY",
                "receptorNombre", "Laura Gómez"
        ));
        when(apiClientService.finalizarRuta("RUTA-1")).thenReturn(true);

        // 1. Arribo en puerta
        mockMvc.perform(post("/chofer/entregas/100/arribo")
                        .param("rutaId", "RUTA-1")
                        .param("observaciones", "En rampa de descarga")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, choferSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/chofer?rutaId=RUTA-1"))
                .andExpect(flash().attributeExists("mensajeExito"));

        // 2. Consulta de comprobante digital JSON
        mockMvc.perform(get("/chofer/comprobante/donacion/100")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, choferSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idDonacion").value(100))
                .andExpect(jsonPath("$.estado").value("ENTREGADA"))
                .andExpect(jsonPath("$.receptorNombre").value("Laura Gómez"));

        // 3. Incidencia / Falla
        mockMvc.perform(post("/chofer/entregas/100/fallida")
                        .param("rutaId", "RUTA-1")
                        .param("motivo", "Sede cerrada")
                        .param("etapaFalla", "EN_PUERTA_SEDE")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, choferSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/chofer?rutaId=RUTA-1"))
                .andExpect(flash().attributeExists("mensajeExito"));

        // 4. Finalizar ruta
        mockMvc.perform(post("/chofer/rutas/RUTA-1/finalizar")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, choferSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/chofer?rutaId=RUTA-1"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("Flujo Entidad Beneficiaria: Alerta En Puerta en Dashboard, Confirmar con fotos, Fallida y Comprobante JSON")
    void testFlujoCompletoBeneficiariaRecepcionYComprobante() throws Exception {
        UserSession benefSession = new UserSession("comedor_esperanza", "Comedor Esperanza", "esperanza@comedor.org", "ROLE_BENEFICIARIA");
        benefSession.setEntidadId(5L);

        when(apiClientService.listarEntidades()).thenReturn(List.of(
                Map.of("id", 5L, "razonSocial", "Comedor Esperanza")
        ));
        when(apiClientService.listarDonaciones(any())).thenReturn(List.of(
                Map.of("id", 200L, "subcategoria", "Fideos", "cantidad", 30, "unidadMedida", "KG", "estado", "EN_TRASLADO",
                        "entidadAsignada", Map.of("id", 5L))
        ));
        when(apiClientService.listarRutas()).thenReturn(List.of(
                Map.of("id", "RUTA-05", "paradas", List.of(
                        Map.of("idDonacion", 200L, "estadoParada", "EN_PUERTA_SEDE")
                ))
        ));

        when(apiClientService.confirmarEntregaPorDonacion(eq(200L), any(), any(), any(), any(), eq(5L))).thenReturn(true);
        when(apiClientService.registrarEntregaFallidaPorDonacion(eq(200L), any(), anyBoolean())).thenReturn(true);
        when(apiClientService.obtenerComprobanteEntregaPorDonacion(200L)).thenReturn(Map.of(
                "idDonacion", 200L,
                "estado", "ENTREGADA",
                "nombreEntidad", "Comedor Esperanza",
                "patenteCamion", "AE789XY",
                "receptorNombre", "Marta López"
        ));

        // 1. Dashboard con aviso destacado de donación EN_PUERTA_SEDE
        mockMvc.perform(get("/beneficiaria").sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, benefSession))
                .andExpect(status().isOk())
                .andExpect(view().name("beneficiaria/dashboard"))
                .andExpect(model().attributeExists("donacionesEnPuerta"))
                .andExpect(model().attributeExists("estadoParadaPorDonacion"));

        // 2. Confirmación formal con fotos por parte del comedor
        mockMvc.perform(post("/beneficiaria/confirmar")
                        .param("entidadId", "5")
                        .param("donacionId", "200")
                        .param("receptorNombre", "Marta López")
                        .param("receptorDni", "28333444")
                        .param("fotoUrl", "https://img.test/recibido.jpg")
                        .param("observaciones", "Insumos en excelente estado")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, benefSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/beneficiaria?entidadId=5"))
                .andExpect(flash().attributeExists("mensajeExito"));

        // 3. Consulta de comprobante digital JSON
        mockMvc.perform(get("/beneficiaria/comprobante/donacion/200")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, benefSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idDonacion").value(200))
                .andExpect(jsonPath("$.estado").value("ENTREGADA"))
                .andExpect(jsonPath("$.receptorNombre").value("Marta López"));

        // 4. Reporte de entrega fallida
        mockMvc.perform(post("/beneficiaria/fallida")
                        .param("entidadId", "5")
                        .param("donacionId", "200")
                        .param("motivo", "Mercadería vencida")
                        .param("replanificable", "true")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, benefSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/beneficiaria"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    void testConfirmarRecepcionFallaCuandoChoferNoEstaEnPuerta() throws Exception {
        UserSession benefSession = new UserSession("comedor_esperanza", "Comedor Esperanza", "esperanza@comedor.org", "ROLE_BENEFICIARIA");
        benefSession.setEntidadId(5L);

        when(apiClientService.listarEntidades()).thenReturn(List.of(
                Map.of("id", 5L, "razonSocial", "Comedor Esperanza")
        ));
        when(apiClientService.listarDonaciones(any())).thenReturn(List.of(
                Map.of("id", 201L, "subcategoria", "Leche", "cantidad", 10, "unidadMedida", "L", "estado", "EN_TRASLADO",
                        "entidadAsignada", Map.of("id", 5L))
        ));
        when(apiClientService.confirmarEntregaPorDonacion(eq(201L), any(), any(), any(), any(), eq(5L))).thenReturn(false);

        mockMvc.perform(post("/beneficiaria/confirmar")
                        .param("entidadId", "5")
                        .param("donacionId", "201")
                        .param("receptorNombre", "Marta López")
                        .param("receptorDni", "28333444")
                        .param("fotoUrl", "https://img.test/recibido.jpg")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, benefSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/beneficiaria?entidadId=5"))
                .andExpect(flash().attributeExists("mensajeError"));
    }

    @Test
    @DisplayName("Donante y Beneficiaria pueden elegir canal preferido de notificaciones (EMAIL, SMS, WHATSAPP)")
    void testSelectorCanalNotificacionesDonanteYBeneficiaria() throws Exception {
        UserSession donanteSession = new UserSession("juan", "Juan Pérez", "juan@test.com", "ROLE_DONANTE");
        donanteSession.setDonanteId(1L);
        when(apiClientService.actualizarContactoPreferidoDonante(1L, "WHATSAPP", "+5491155551234")).thenReturn(true);

        mockMvc.perform(post("/donante/notificaciones/canal-preferido")
                        .param("canal", "WHATSAPP")
                        .param("contacto", "+5491155551234")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, donanteSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/donante/notificaciones"))
                .andExpect(flash().attributeExists("mensajeExito"));

        // SMS sin teléfono debe ser rechazado con mensajeError
        mockMvc.perform(post("/donante/notificaciones/canal-preferido")
                        .param("canal", "SMS")
                        .param("contacto", "")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, donanteSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/donante/notificaciones"))
                .andExpect(flash().attributeExists("mensajeError"));

        UserSession benefSession = new UserSession("comedor", "Comedor Esperanza", "esperanza@comedor.org", "ROLE_BENEFICIARIA");
        benefSession.setEntidadId(5L);
        when(apiClientService.actualizarContactoPreferidoEntidad(5L, "SMS", "+5491144443333")).thenReturn(true);

        mockMvc.perform(post("/beneficiaria/notificaciones/canal-preferido")
                        .param("canal", "SMS")
                        .param("contacto", "+5491144443333")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, benefSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/beneficiaria/notificaciones"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("Admin puede registrar un chofer independiente, verlo en nómina, loguearlo y revocarlo")
    void testRegistroYRevocacionChoferIndependienteDesdeAdmin() throws Exception {
        UserSession adminSession = new UserSession("admin", "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");
        when(apiClientService.listarCamiones()).thenReturn(List.of(
                Map.of("id", "CAM-1", "patente", "AF123CD", "marcaModelo", "Mercedes-Benz Accelo",
                        "capacidadVolumenM3", 18.5, "alturaM", 3.2, "capacidadPesoKg", 3500.0,
                        "activo", true, "choferNombre", "Carlos Gómez", "choferUsuario", "chofer@donatrack.org")
        ));
        when(apiClientService.actualizarCamion(eq("CAM-1"), any())).thenReturn(true);

        // 1. Registrar chofer independiente y asignarlo a un camión existente
        mockMvc.perform(post("/admin/choferes")
                        .param("choferNombre", "Laura Conductora")
                        .param("choferUsuario", "laura.chofer@donatrack.org")
                        .param("choferPassword", "segura2026")
                        .param("camionId", "CAM-1")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, adminSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/camiones"))
                .andExpect(flash().attributeExists("mensajeExito"));

        // 2. Verificar que aparece en GET /admin/camiones con subnav activa
        mockMvc.perform(get("/admin/camiones")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, adminSession))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/camiones"))
                .andExpect(model().attributeExists("choferes"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("laura.chofer@donatrack.org")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("aria-current=\"page\"")));

        // 3. El nuevo chofer puede iniciar sesión y es redirigido a /chofer
        mockMvc.perform(post("/login")
                        .param("username", "laura.chofer@donatrack.org")
                        .param("password", "segura2026"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/chofer"));

        // 3.1 Admin puede asignar chofer en 1 clic a un camión existente
        mockMvc.perform(post("/admin/camiones/CAM-1/asignar-chofer")
                        .param("choferUsuario", "laura.chofer@donatrack.org")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, adminSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/camiones"))
                .andExpect(flash().attributeExists("mensajeExito"));

        // 3.2 Admin puede cambiar la contraseña del chofer y el chofer ingresa con la nueva clave
        mockMvc.perform(post("/admin/choferes/password")
                        .param("usuario", "laura.chofer@donatrack.org")
                        .param("nuevaPassword", "nuevaClave2026")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, adminSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/camiones"))
                .andExpect(flash().attributeExists("mensajeExito"))
                .andExpect(flash().attributeExists("credencialesCopia"));

        mockMvc.perform(post("/login")
                        .param("username", "laura.chofer@donatrack.org")
                        .param("password", "nuevaClave2026"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/chofer"));

        // 4. Revocar la cuenta de chofer creada
        mockMvc.perform(post("/admin/choferes/eliminar")
                        .param("usuario", "laura.chofer@donatrack.org")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, adminSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/camiones"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("GET /api/tracking/flota-en-vivo aplica visibilidad estricta por rol (Admin todos, Beneficiaria y Donante solo EN_CURSO propio)")
    void testApiTrackingFlotaEnVivo() throws Exception {
        // 1. Anónimo redirigido a login
        mockMvc.perform(get("/api/tracking/flota-en-vivo"))
                .andExpect(status().is3xxRedirection());

        List<Map<String, Object>> todaLaFlota = List.of(
                Map.of("idCamion", "CAM-1", "patente", "AF123CD", "choferNombre", "Carlos Gómez", "latitud", -34.6037, "longitud", -58.3816, "velocidadKmH", 32.0),
                Map.of("idCamion", "CAM-2", "patente", "AE789XY", "choferNombre", "Martín Rodríguez", "latitud", -34.5985, "longitud", -58.4201, "velocidadKmH", 0.0),
                Map.of("idCamion", "CAM-3", "patente", "AG456KL", "choferNombre", "Roberto Díaz", "latitud", -34.6396, "longitud", -58.3693, "velocidadKmH", 25.0)
        );
        when(apiClientService.obtenerFlotaEnVivo()).thenReturn(todaLaFlota);

        // Ruta 1: EN_CURSO hacia Entidad 1 llevando Donación 10 (de Donante 1) -> AF123CD
        // Ruta 2: PLANIFICADA (no iniciada) hacia Entidad 1 llevando Donación 12 (de Donante 1) -> AE789XY
        // Ruta 3: EN_CURSO hacia Entidad 2 llevando Donación 20 (de Donante 2) -> AG456KL
        when(apiClientService.listarRutas()).thenReturn(List.of(
                Map.of("id", "R-1", "estado", "EN_CURSO", "idCamion", "CAM-1", "patenteCamion", "AF123CD",
                        "paradas", List.of(Map.of("idDonacion", 10L, "idEntidadBeneficiaria", 1L, "estadoParada", "EN_TRASLADO", "completada", false))),
                Map.of("id", "R-2", "estado", "PLANIFICADA", "idCamion", "CAM-2", "patenteCamion", "AE789XY",
                        "paradas", List.of(Map.of("idDonacion", 12L, "idEntidadBeneficiaria", 1L, "estadoParada", "PENDIENTE", "completada", false))),
                Map.of("id", "R-3", "estado", "EN_CURSO", "idCamion", "CAM-3", "patenteCamion", "AG456KL",
                        "paradas", List.of(Map.of("idDonacion", 20L, "idEntidadBeneficiaria", 2L, "estadoParada", "EN_TRASLADO", "completada", false)))
        ));
        when(apiClientService.listarDonaciones(null)).thenReturn(List.of(
                Map.of("id", 10L, "estado", "EN_TRASLADO", "entidadAsignada", Map.of("id", 1L)),
                Map.of("id", 12L, "estado", "LISTA_PARA_ENTREGAR", "entidadAsignada", Map.of("id", 1L)),
                Map.of("id", 20L, "estado", "EN_TRASLADO", "entidadAsignada", Map.of("id", 2L))
        ));
        when(apiClientService.listarDonaciones(null, 1L)).thenReturn(List.of(
                Map.of("id", 10L, "estado", "EN_TRASLADO"),
                Map.of("id", 12L, "estado", "LISTA_PARA_ENTREGAR")
        ));
        when(apiClientService.listarDonaciones(null, 99L)).thenReturn(List.of(
                Map.of("id", 99L, "estado", "EN_DEPOSITO")
        ));

        // 2. ADMIN ve TODOS los camiones (3)
        UserSession adminSession = new UserSession("admin", "Admin", "admin@donatrack.org", "ROLE_ADMIN");
        mockMvc.perform(get("/api/tracking/flota-en-vivo")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, adminSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));

        // 3. BENEFICIARIA (entidad 1) ve SOLO AF123CD (ruta EN_CURSO hacia ella), ignora PLANIFICADA, otra entidad e intento IDOR (?entidadId=2)
        UserSession benefSession = new UserSession("comedor", "Comedor Esperanza", "esperanza@comedor.org", "ROLE_BENEFICIARIA");
        benefSession.setEntidadId(1L);
        mockMvc.perform(get("/api/tracking/flota-en-vivo")
                        .param("entidadId", "2")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, benefSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].patente").value("AF123CD"));

        // 4. DONANTE 1 ve SOLO AF123CD (lleva su donación 10 en ruta EN_CURSO)
        UserSession donanteSession = new UserSession("juan", "Juan Pérez", "juan.donante@example.com", "ROLE_DONANTE");
        donanteSession.setDonanteId(1L);
        mockMvc.perform(get("/api/tracking/flota-en-vivo")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, donanteSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].patente").value("AF123CD"));

        // 5. DONANTE 99 sin donaciones EN_TRASLADO ve lista vacía (0 camiones)
        UserSession donanteSinTraslado = new UserSession("otro", "Otro Donante", "otro@example.com", "ROLE_DONANTE");
        donanteSinTraslado.setDonanteId(99L);
        mockMvc.perform(get("/api/tracking/flota-en-vivo")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, donanteSinTraslado))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("SSO OIDC (/oauth2/login) y preferencias de notificaciones del donante (NINGUNO + prueba)")
    void testSsoYPreferenciasNotificacionDonante() throws Exception {
        // 1. /oauth2/login redirige al endpoint de autorización OIDC de Keycloak con state
        mockMvc.perform(get("/oauth2/login"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", org.hamcrest.Matchers.containsString("/realms/donatrack/protocol/openid-connect/auth")))
                .andExpect(header().string("Location", org.hamcrest.Matchers.containsString("state=")));

        // 2. Donante puede elegir modo 'Solo en el portal' (NINGUNO) sin teléfono obligatorio
        UserSession donanteSession = new UserSession("juan", "Juan Pérez", "juan.donante@example.com", "ROLE_DONANTE");
        donanteSession.setDonanteId(1L);
        when(apiClientService.actualizarContactoPreferidoDonante(1L, "NINGUNO", null)).thenReturn(true);

        mockMvc.perform(post("/donante/notificaciones/canal-preferido")
                        .param("canal", "NINGUNO")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, donanteSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/donante/notificaciones"))
                .andExpect(flash().attributeExists("mensajeExito"));

        // 3. Donante puede enviar una notificación de prueba a su canal configurado
        when(apiClientService.obtenerDonante(1L)).thenReturn(Map.of(
                "id", 1L,
                "emailPrincipal", "juan.donante@example.com",
                "medioContactoPredeterminado", Map.of("tipo", "EMAIL", "valor", "juan.donante@example.com")
        ));
        when(apiClientService.enviarNotificacionPrueba(eq("EMAIL"), eq("juan.donante@example.com"), anyString(), anyString()))
                .thenReturn(true);

        mockMvc.perform(post("/donante/notificaciones/probar")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, donanteSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/donante/notificaciones"))
                .andExpect(flash().attributeExists("mensajeExito"));

        // 4. Pantalla propia de onboarding SSO (/registro/completar-sso) permite completar alta como Donante sin DNI ni dirección, o como Entidad Beneficiaria
        var pendingProfile = new com.donatrack.frontend.security.AuthService.SsoProfile(
                "nuevo.google@gmail.com", "Lucía", "Gómez", "Lucía Gómez", "jwt-token-google"
        );
        mockMvc.perform(get("/registro/completar-sso")
                        .sessionAttr("donatrack_pending_sso_profile", pendingProfile))
                .andExpect(status().isOk())
                .andExpect(view().name("completar-sso"))
                .andExpect(model().attributeExists("ssoProfile"));

        when(apiClientService.crearDonanteHumana(any())).thenReturn(Map.of("id", 88L, "nombreCompleto", "Lucía Gómez"));
        mockMvc.perform(post("/registro/completar-sso")
                        .param("tipoPerfil", "DONANTE")
                        .param("nombre", "Lucía")
                        .param("apellido", "Gómez")
                        .param("medioPreferido", "EMAIL")
                        .sessionAttr("donatrack_pending_sso_profile", pendingProfile))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/donante"))
                .andExpect(flash().attributeExists("mensajeExito"));
    }

    @Test
    @DisplayName("POST /admin/donaciones/nueva con parámetro descripcion con comas no parte el ítem y valida vencimiento")
    @SuppressWarnings("unchecked")
    void testAdminNuevaDonacionParametrosAlineadosConBackend() throws Exception {
        UserSession session = new UserSession("admin", "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");

        when(apiClientService.crearDonacionSegmentadaConDetalle(eq(1L), any(), isNull()))
                .thenReturn(new ApiClientService.OperacionResult(true, "OK"));

        mockMvc.perform(post("/admin/donaciones/nueva")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session)
                        .param("donanteId", "1")
                        .param("descripcion", "Leche entera, larga vida 1L")
                        .param("subcategoria", "leche")
                        .param("cantidad", "24")
                        .param("unidadMedida", "litros")
                        .param("esUsado", "false")
                        .param("fechaVencimiento", "2028-01-15"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin"))
                .andExpect(flash().attributeExists("mensajeExito"));

        org.mockito.ArgumentCaptor<List<Map<String, Object>>> captor = org.mockito.ArgumentCaptor.forClass(List.class);
        org.mockito.Mockito.verify(apiClientService).crearDonacionSegmentadaConDetalle(eq(1L), captor.capture(), isNull());
        List<Map<String, Object>> bienesEnviados = captor.getValue();
        org.junit.jupiter.api.Assertions.assertEquals(1, bienesEnviados.size());
        Map<String, Object> bien = bienesEnviados.get(0);
        org.junit.jupiter.api.Assertions.assertEquals("Leche entera, larga vida 1L", bien.get("descripcion"));
        org.junit.jupiter.api.Assertions.assertEquals("Bienes Generales", bien.get("categoria"));
        org.junit.jupiter.api.Assertions.assertEquals("leche", bien.get("subcategoria"));
        org.junit.jupiter.api.Assertions.assertEquals(24.0, bien.get("cantidad"));
        org.junit.jupiter.api.Assertions.assertEquals("litros", bien.get("unidadMedida"));
        org.junit.jupiter.api.Assertions.assertEquals(false, bien.get("esUsado"));
        org.junit.jupiter.api.Assertions.assertEquals("2028-01-15", bien.get("fechaVencimiento"));
        org.junit.jupiter.api.Assertions.assertNull(bien.get("fotoUrl"));

        // Vencimiento en el pasado debe ser rechazado antes de invocar al backend
        mockMvc.perform(post("/admin/donaciones/nueva")
                        .sessionAttr(com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY, session)
                        .param("donanteId", "1")
                        .param("descripcion", "Yogur vencido")
                        .param("categoria", "Alimentos")
                        .param("subcategoria", "leche")
                        .param("cantidad", "5")
                        .param("unidadMedida", "litros")
                        .param("esUsado", "false")
                        .param("fechaVencimiento", "2020-01-01"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/donaciones/nueva"))
                .andExpect(flash().attributeExists("mensajeError"));
    }
}


