package com.donatrack.frontend.controller;

import com.donatrack.frontend.security.AuthInterceptor;
import com.donatrack.frontend.security.AuthService;
import com.donatrack.frontend.security.KeycloakAdminService;
import com.donatrack.frontend.security.UserSession;
import com.donatrack.frontend.service.ApiClientService;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Controller
public class HomeController {

    private static final String OAUTH_STATE_SESSION_KEY = "donatrack_oauth_state";
    private static final String PENDING_SSO_PROFILE_KEY = "donatrack_pending_sso_profile";

    private final ApiClientService apiClient;
    private final AuthService authService;
    private final KeycloakAdminService keycloakAdminService;

    public HomeController(ApiClientService apiClient, AuthService authService) {
        this(apiClient, authService, null);
    }

    @Autowired
    public HomeController(ApiClientService apiClient,
                          AuthService authService,
                          @Autowired(required = false) KeycloakAdminService keycloakAdminService) {
        this.apiClient = apiClient;
        this.authService = authService;
        this.keycloakAdminService = keycloakAdminService;
    }

    @GetMapping("/")
    public String index(Model model, HttpSession session) {
        List<Map<String, Object>> donaciones = apiClient.listarDonaciones(null);
        List<Map<String, Object>> entregadas = donaciones.stream()
                .filter(d -> "ENTREGADA".equals(d.get("estado")))
                .toList();

        double totalKilos = donaciones.stream()
                .filter(d -> d.get("cantidad") instanceof Number)
                .mapToDouble(d -> ((Number) d.get("cantidad")).doubleValue())
                .sum();

        List<Map<String, Object>> publicasMapa = apiClient.listarDonacionesPublicasMapa();

        List<Map<String, Object>> destacadas = donaciones.stream()
                .filter(this::esDeUltimoMes)
                .limit(6)
                .toList();

        model.addAttribute("totalDonaciones", donaciones.size());
        model.addAttribute("totalEntregadas", entregadas.size());
        model.addAttribute("totalKilos", totalKilos);
        model.addAttribute("donacionesDestacadas", destacadas);
        model.addAttribute("donacionesEntregadas", entregadas);
        model.addAttribute("donacionesPublicasMapa", publicasMapa);
        model.addAttribute("userSession", session.getAttribute(AuthInterceptor.SESSION_USER_KEY));

        return "index";
    }

    private boolean esDeUltimoMes(Map<String, Object> d) {
        if (d == null) return false;
        Object rawDate = d.get("fechaRegistro");
        if (rawDate == null) rawDate = d.get("fechaCreacion");
        if (rawDate == null) rawDate = d.get("fechaRecepcion");
        if (rawDate == null) return true;
        String str = rawDate.toString().trim();
        if (str.length() >= 10) {
            try {
                java.time.LocalDate fecha = java.time.LocalDate.parse(str.substring(0, 10));
                return !fecha.isBefore(java.time.LocalDate.now().minusDays(30));
            } catch (Exception ignored) {
                return true;
            }
        }
        return true;
    }

    @GetMapping("/comprobantes")
    @SuppressWarnings("unchecked")
    public String comprobantes(Model model, HttpSession session) {
        List<Map<String, Object>> entregadasRaw = apiClient.listarDonaciones("ENTREGADA");
        List<Map<String, Object>> entregasLogistica = apiClient.listarEntregas();

        java.util.Map<Long, String> fotoPorDonacion = new java.util.HashMap<>();
        if (entregasLogistica != null) {
            for (Map<String, Object> entLog : entregasLogistica) {
                if (entLog.get("idDonacion") instanceof Number donNum && entLog.get("fotosConfirmacionUrls") instanceof List<?> fotos && !fotos.isEmpty()) {
                    Object primera = fotos.get(0);
                    if (primera != null && !primera.toString().isBlank()) {
                        fotoPorDonacion.put(donNum.longValue(), primera.toString().trim());
                    }
                }
            }
        }

        List<Map<String, Object>> entregadas = new java.util.ArrayList<>();
        if (entregadasRaw != null) {
            for (Map<String, Object> orig : entregadasRaw) {
                Map<String, Object> d = new java.util.HashMap<>(orig);
                Long donId = (d.get("id") instanceof Number n) ? n.longValue() : null;
                String fotoLogistica = (donId != null) ? fotoPorDonacion.get(donId) : null;

                // Determinar foto válida para la tarjeta y el comprobante público
                String fotoResuelta = null;
                if (fotoLogistica != null && esUrlImagenValida(fotoLogistica)) {
                    fotoResuelta = fotoLogistica;
                }
                if (d.get("bienes") instanceof List<?> bienesList && !bienesList.isEmpty()) {
                    List<Map<String, Object>> bienesCopia = new java.util.ArrayList<>();
                    for (Object bObj : bienesList) {
                        if (bObj instanceof Map<?, ?> bMap) {
                            Map<String, Object> bCopia = new java.util.HashMap<>((Map<String, Object>) bMap);
                            String bFoto = bCopia.get("fotoUrl") != null ? bCopia.get("fotoUrl").toString() : null;
                            if (bFoto != null && !esUrlImagenValida(bFoto)) {
                                bCopia.put("fotoUrl", fotoResuelta);
                            } else if (fotoResuelta == null && bFoto != null && esUrlImagenValida(bFoto)) {
                                fotoResuelta = bFoto;
                            } else if (bFoto == null && fotoResuelta != null) {
                                bCopia.put("fotoUrl", fotoResuelta);
                            }
                            bienesCopia.add(bCopia);
                        }
                    }
                    d.put("bienes", bienesCopia);
                }
                if (fotoResuelta != null) {
                    d.put("fotoUrl", fotoResuelta);
                } else if (d.get("fotoUrl") != null && !esUrlImagenValida(d.get("fotoUrl").toString())) {
                    d.put("fotoUrl", "/images/placeholder-entrega.svg");
                }
                entregadas.add(d);
            }
        }

        model.addAttribute("entregadas", entregadas);
        model.addAttribute("userSession", session.getAttribute(AuthInterceptor.SESSION_USER_KEY));
        return "comprobantes";
    }

    private boolean esUrlImagenValida(String url) {
        if (url == null || url.isBlank()) return false;
        String lower = url.trim().toLowerCase();
        return !lower.contains("/notificaciones") && !lower.endsWith("/comprobantes") && !lower.contains("/login");
    }

    @GetMapping("/comprobantes/donacion/{idDonacion}")
    @ResponseBody
    public Map<String, Object> obtenerComprobantePublicoPorDonacion(@org.springframework.web.bind.annotation.PathVariable("idDonacion") Long idDonacion) {
        return apiClient.obtenerComprobanteEntregaPorDonacion(idDonacion);
    }

    @GetMapping("/privacidad")
    public String privacidad(Model model, HttpSession session) {
        model.addAttribute("userSession", session.getAttribute(AuthInterceptor.SESSION_USER_KEY));
        return "privacidad";
    }

    @GetMapping("/login")
    public String loginForm(@RequestParam(value = "error", required = false) String error,
                            @RequestParam(value = "unauthorized", required = false) Boolean unauthorized,
                            @RequestParam(value = "denied", required = false) Boolean denied,
                            @RequestParam(value = "logout", required = false) String logoutFlag,
                            @RequestParam(value = "redirect", required = false) String redirect,
                            Model model,
                            HttpSession session) {
        // Si ya está logueado, redirigir a su panel correspondiente
        UserSession current = (UserSession) session.getAttribute(AuthInterceptor.SESSION_USER_KEY);
        if (current != null) {
            if (current.isAdmin()) return "redirect:/admin";
            if (current.isChofer()) return "redirect:/chofer";
            if (current.isDonante()) return "redirect:/donante";
            if (current.isBeneficiaria()) return "redirect:/beneficiaria";
        }

        if (error != null) {
            model.addAttribute("errorMensaje", "Credenciales incorrectas. Verifique su usuario o correo y contraseña.");
        } else if (Boolean.TRUE.equals(unauthorized)) {
            model.addAttribute("errorMensaje", "Debe iniciar sesión para acceder a este panel.");
        } else if (Boolean.TRUE.equals(denied)) {
            model.addAttribute("errorMensaje", "No posee permisos suficientes para acceder a la sección solicitada.");
        } else if ("sso".equalsIgnoreCase(logoutFlag)) {
            model.addAttribute("mensajeInfo", "Cerraste tu sesión en DonaTrack y en SSO correctamente. Podés elegir otra cuenta al volver a ingresar.");
        }

        model.addAttribute("redirect", redirect);
        return "login";
    }

    @PostMapping("/login")
    public String procesarLogin(@RequestParam("username") String username,
                                @RequestParam("password") String password,
                                @RequestParam(value = "redirect", required = false) String redirect,
                                jakarta.servlet.http.HttpServletRequest request,
                                HttpSession session,
                                RedirectAttributes redirectAttrs) {
        Optional<UserSession> userSessionOpt = authService.autenticar(username, password);

        if (userSessionOpt.isEmpty()) {
            redirectAttrs.addAttribute("error", "bad_credentials");
            if (redirect != null && !redirect.isBlank()) {
                redirectAttrs.addAttribute("redirect", redirect);
            }
            return "redirect:/login";
        }

        // Rotar ID de sesión al autenticarse para prevenir Session Fixation
        try {
            request.changeSessionId();
        } catch (Exception ignored) {
        }
        UserSession userSession = userSessionOpt.get();
        session.setAttribute(AuthInterceptor.SESSION_USER_KEY, userSession);

        if (redirect != null && !redirect.isBlank() && redirect.startsWith("/") && !redirect.startsWith("//") && !redirect.equals("/login")) {
            return "redirect:" + redirect;
        }

        // Redirección inteligente según el rol del usuario
        if (userSession.isAdmin()) {
            return "redirect:/admin";
        } else if (userSession.isChofer()) {
            return "redirect:/chofer";
        } else if (userSession.isDonante()) {
            return "redirect:/donante";
        } else {
            return "redirect:/beneficiaria";
        }
    }

    @GetMapping("/oauth2/login")
    public String iniciarLoginSso(@RequestParam(value = "idp", required = false) String idp,
                                  HttpSession session,
                                  RedirectAttributes redirectAttrs) {
        if (keycloakAdminService == null) {
            redirectAttrs.addFlashAttribute("errorMensaje", "El servicio SSO (Keycloak) no está configurado.");
            return "redirect:/login";
        }
        if ("google".equalsIgnoreCase(idp) && !keycloakAdminService.estaGoogleIdpHabilitado()) {
            redirectAttrs.addFlashAttribute("mensajeInfo",
                    "Google SSO aún no tiene credenciales configuradas en Keycloak. Cargá GOOGLE_CLIENT_ID y GOOGLE_CLIENT_SECRET en .env (ver .env.example) o iniciá sesión con Keycloak SSO / correo y contraseña.");
            return "redirect:/login";
        }
        String state = java.util.UUID.randomUUID().toString();
        session.setAttribute(OAUTH_STATE_SESSION_KEY, state);
        String authUrl = keycloakAdminService.construirUrlLoginOidc(state, idp);
        return "redirect:" + authUrl;
    }

    @GetMapping("/oauth2/callback")
    public String procesarCallbackSso(@RequestParam(value = "code", required = false) String code,
                                      @RequestParam(value = "state", required = false) String state,
                                      @RequestParam(value = "error", required = false) String error,
                                      @RequestParam(value = "error_description", required = false) String errorDescription,
                                      HttpSession session,
                                      RedirectAttributes redirectAttrs) {
        if (error != null && !error.isBlank()) {
            String detalle = (errorDescription != null && !errorDescription.isBlank()) ? errorDescription : error;
            redirectAttrs.addFlashAttribute("errorMensaje", "No se pudo completar el inicio de sesión SSO: " + detalle);
            return "redirect:/login";
        }

        String expectedState = (String) session.getAttribute(OAUTH_STATE_SESSION_KEY);
        session.removeAttribute(OAUTH_STATE_SESSION_KEY);
        if (expectedState == null || state == null || !expectedState.equals(state)) {
            redirectAttrs.addFlashAttribute("errorMensaje", "Sesión de autenticación SSO inválida o expirada. Intentá nuevamente.");
            return "redirect:/login";
        }

        if (keycloakAdminService == null || code == null || code.isBlank()) {
            redirectAttrs.addFlashAttribute("errorMensaje", "No se recibió el código de autorización OIDC desde Keycloak.");
            return "redirect:/login";
        }

        Map<String, Object> tokens = keycloakAdminService.intercambiarCodigoPorTokens(code);
        if (tokens == null || tokens.get("access_token") == null) {
            redirectAttrs.addFlashAttribute("errorMensaje", "No se pudo obtener el token de acceso desde Keycloak. Verificá que Keycloak esté operativo.");
            return "redirect:/login";
        }

        String accessToken = String.valueOf(tokens.get("access_token"));
        String idToken = tokens.get("id_token") != null ? String.valueOf(tokens.get("id_token")) : null;

        // 1. Si el usuario ya existe en DonaTrack (Admin, Chofer, Entidad o Donante), ingresar directo
        Optional<UserSession> sessionOpt = authService.resolverSesionExistenteDesdeOidc(accessToken, idToken);
        if (sessionOpt.isPresent()) {
            UserSession userSession = sessionOpt.get();
            if (idToken != null && !idToken.isBlank()) {
                userSession.setIdToken(idToken);
            }
            session.setAttribute(AuthInterceptor.SESSION_USER_KEY, userSession);
            redirectAttrs.addFlashAttribute("mensajeExito", "¡Bienvenido/a " + userSession.getNombreCompleto() + "! Sesión iniciada mediante SSO.");

            if (userSession.isAdmin()) return "redirect:/admin";
            if (userSession.isChofer()) return "redirect:/chofer";
            if (userSession.isDonante()) return "redirect:/donante";
            return "redirect:/beneficiaria";
        }

        // 2. Usuario nuevo vía Google / Keycloak SSO -> pantalla propia de onboarding de DonaTrack
        Optional<AuthService.SsoProfile> profileOpt = authService.extraerPerfilOidc(accessToken, idToken);
        if (profileOpt.isEmpty()) {
            redirectAttrs.addFlashAttribute("errorMensaje", "No se pudo leer tu correo electrónico desde la cuenta SSO.");
            return "redirect:/login";
        }

        session.setAttribute(PENDING_SSO_PROFILE_KEY, profileOpt.get());
        return "redirect:/registro/completar-sso";
    }

    @GetMapping("/registro/completar-sso")
    public String completarRegistroSsoForm(Model model, HttpSession session, RedirectAttributes redirectAttrs) {
        AuthService.SsoProfile pending = (AuthService.SsoProfile) session.getAttribute(PENDING_SSO_PROFILE_KEY);
        if (pending == null) {
            redirectAttrs.addFlashAttribute("mensajeInfo", "Iniciá sesión con Google o Keycloak para completar tu perfil.");
            return "redirect:/login";
        }
        model.addAttribute("ssoProfile", pending);
        return "completar-sso";
    }

    @PostMapping("/registro/completar-sso")
    public String completarRegistroSso(@RequestParam("tipoPerfil") String tipoPerfil,
                                       @RequestParam(value = "nombre", required = false) String nombre,
                                       @RequestParam(value = "apellido", required = false) String apellido,
                                       @RequestParam(value = "dni", required = false) String dni,
                                       @RequestParam(value = "edad", required = false) Integer edad,
                                       @RequestParam(value = "genero", defaultValue = "No especificado") String genero,
                                       @RequestParam(value = "razonSocial", required = false) String razonSocial,
                                       @RequestParam(value = "cuit", required = false) String cuit,
                                       @RequestParam(value = "tipoOrganizacion", defaultValue = "Empresa") String tipoOrganizacion,
                                       @RequestParam(value = "rubro", defaultValue = "General") String rubro,
                                       @RequestParam(value = "representante", required = false) String representante,
                                       @RequestParam(value = "emailsAdicionales", required = false) String emailsAdicionales,
                                       @RequestParam(value = "telefono", required = false) String telefono,
                                       @RequestParam(value = "medioPreferido", defaultValue = "EMAIL") String medioPreferido,
                                       @RequestParam(value = "direccion", required = false) String direccion,
                                       HttpSession session,
                                       RedirectAttributes redirectAttrs) {

        AuthService.SsoProfile pending = (AuthService.SsoProfile) session.getAttribute(PENDING_SSO_PROFILE_KEY);
        if (pending == null) {
            redirectAttrs.addFlashAttribute("errorMensaje", "Tu sesión de registro SSO expiró. Volvé a iniciar con Google.");
            return "redirect:/login";
        }

        String email = pending.email();
        String canalPref = (medioPreferido != null && !medioPreferido.isBlank()) ? medioPreferido.trim().toUpperCase() : "EMAIL";
        String dirTrim = (direccion != null) ? direccion.trim() : "";

        if ("ENTIDAD".equalsIgnoreCase(tipoPerfil)) {
            if (razonSocial == null || razonSocial.isBlank() || dirTrim.isBlank()) {
                redirectAttrs.addFlashAttribute("mensajeError", "Para una Entidad Beneficiaria el nombre y la dirección de sede son obligatorios (necesarios para entregas).");
                return "redirect:/registro/completar-sso";
            }
            Map<String, Object> norm = apiClient.normalizarDireccion(dirTrim);
            if (norm != null && Boolean.FALSE.equals(norm.get("esValida"))) {
                redirectAttrs.addFlashAttribute("mensajeError", "Dirección de sede inválida: " + norm.get("mensajeValidacion"));
                return "redirect:/registro/completar-sso";
            }
            if (norm != null && norm.get("nomenclatura") != null) {
                dirTrim = String.valueOf(norm.get("nomenclatura"));
            }

            java.util.List<String> emailsRep = new java.util.ArrayList<>();
            emailsRep.add(email);
            if (emailsAdicionales != null && !emailsAdicionales.isBlank()) {
                for (String extra : emailsAdicionales.split("[,;\\s]+")) {
                    if (extra.contains("@") && !emailsRep.contains(extra.trim().toLowerCase())) {
                        emailsRep.add(extra.trim().toLowerCase());
                    }
                }
            }
            String contactoPref = ("SMS".equals(canalPref) || "WHATSAPP".equals(canalPref)) && telefono != null && !telefono.isBlank()
                    ? telefono.trim() : email;

            Map<String, Object> body = Map.of(
                    "razonSocial", razonSocial.trim(),
                    "direccion", dirTrim,
                    "telefono", telefono != null ? telefono.trim() : "",
                    "emailsRepresentantes", emailsRep,
                    "canalNotificacionPreferido", canalPref,
                    "contactoPreferido", contactoPref
            );
            Map<String, Object> creada = apiClient.crearEntidad(body);
            if (creada == null) {
                redirectAttrs.addFlashAttribute("mensajeError", "No se pudo registrar la entidad beneficiaria. Verificá los datos.");
                return "redirect:/registro/completar-sso";
            }
            authService.asignarRolKeycloakPorEmail(email, "ROLE_BENEFICIARIA");
            Long entId = creada.get("id") instanceof Number n ? n.longValue() : 1L;
            UserSession us = new UserSession(email, razonSocial.trim(), email, "ROLE_BENEFICIARIA");
            us.setEntidadId(entId);
            us.setAccessToken(pending.accessToken());
            us.setIdToken(pending.idToken());
            session.removeAttribute(PENDING_SSO_PROFILE_KEY);
            session.setAttribute(AuthInterceptor.SESSION_USER_KEY, us);
            redirectAttrs.addFlashAttribute("mensajeExito", "¡Cuenta de Entidad Beneficiaria activada con Google SSO!");
            return "redirect:/beneficiaria";
        }

        // Validación opcional de dirección si el donante la ingresó
        if (!dirTrim.isBlank()) {
            Map<String, Object> norm = apiClient.normalizarDireccion(dirTrim);
            if (norm != null && Boolean.FALSE.equals(norm.get("esValida"))) {
                redirectAttrs.addFlashAttribute("mensajeError", "Dirección inválida: " + norm.get("mensajeValidacion"));
                return "redirect:/registro/completar-sso";
            }
            if (norm != null && norm.get("nomenclatura") != null) {
                dirTrim = String.valueOf(norm.get("nomenclatura"));
            }
        }

        java.util.List<Map<String, Object>> mediosContacto = construirMediosContactoDonante(email, telefono, canalPref);

        if ("JURIDICA".equalsIgnoreCase(tipoPerfil)) {
            if (razonSocial == null || razonSocial.isBlank() || cuit == null || cuit.isBlank()) {
                redirectAttrs.addFlashAttribute("mensajeError", "Para una Persona Jurídica la razón social y el CUIT son obligatorios.");
                return "redirect:/registro/completar-sso";
            }
            Map<String, Object> body = new java.util.HashMap<>();
            body.put("razonSocial", razonSocial.trim());
            body.put("cuit", cuit.trim());
            body.put("tipo", tipoOrganizacion);
            body.put("rubro", rubro);
            body.put("direccion", dirTrim);
            body.put("mediosContacto", mediosContacto);
            String repFinal = (representante != null && !representante.isBlank()) ? representante.trim() : pending.nombreCompleto();
            body.put("representantes", List.of(repFinal));

            Map<String, Object> creado = apiClient.crearDonanteJuridica(body);
            if (creado == null) {
                redirectAttrs.addFlashAttribute("mensajeError", "No se pudo registrar la organización. Verificá que el CUIT o email no estén repetidos.");
                return "redirect:/registro/completar-sso";
            }
            authService.asignarRolKeycloakPorEmail(email, "ROLE_DONANTE");
            Long donId = creado.get("id") instanceof Number n ? n.longValue() : null;
            UserSession us = new UserSession(email, razonSocial.trim(), email, "ROLE_DONANTE");
            if (donId != null) us.setDonanteId(donId);
            us.setAccessToken(pending.accessToken());
            us.setIdToken(pending.idToken());
            session.removeAttribute(PENDING_SSO_PROFILE_KEY);
            session.setAttribute(AuthInterceptor.SESSION_USER_KEY, us);
            redirectAttrs.addFlashAttribute("mensajeExito", "¡Cuenta de Organización Donante activada con Google SSO!");
            return "redirect:/donante";
        }

        // Perfil DONANTE particular (Persona Humana) — DNI y dirección opcionales
        String nomFinal = (nombre != null && !nombre.isBlank()) ? nombre.trim() : pending.nombre();
        String apeFinal = (apellido != null && !apellido.isBlank()) ? apellido.trim() : pending.apellido();
        String dniFinal = (dni != null && !dni.isBlank()) ? dni.trim() : ("SSO-" + Math.abs(email.hashCode()));
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("nombre", nomFinal);
        body.put("apellido", apeFinal);
        body.put("nroDocumento", dniFinal);
        if (edad != null) body.put("edad", edad);
        body.put("genero", (genero != null && !genero.isBlank()) ? genero.trim() : "No especificado");
        body.put("direccion", dirTrim);
        body.put("mediosContacto", mediosContacto);

        Map<String, Object> creado = apiClient.crearDonanteHumana(body);
        if (creado == null) {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo completar el registro como donante. Verificá si el DNI o email ya existen.");
            return "redirect:/registro/completar-sso";
        }
        authService.asignarRolKeycloakPorEmail(email, "ROLE_DONANTE");
        Long donId = creado.get("id") instanceof Number n ? n.longValue() : null;
        UserSession us = new UserSession(email, (nomFinal + " " + apeFinal).trim(), email, "ROLE_DONANTE");
        if (donId != null) us.setDonanteId(donId);
        us.setAccessToken(pending.accessToken());
        us.setIdToken(pending.idToken());
        session.removeAttribute(PENDING_SSO_PROFILE_KEY);
        session.setAttribute(AuthInterceptor.SESSION_USER_KEY, us);
        redirectAttrs.addFlashAttribute("mensajeExito", "¡Bienvenido/a " + us.getNombreCompleto() + "! Tu cuenta de Donante quedó vinculada con Google.");
        return "redirect:/donante";
    }

    private java.util.List<Map<String, Object>> construirMediosContactoDonante(String email, String telefono, String canalPref) {
        boolean tieneTelefono = telefono != null && !telefono.trim().isEmpty();
        boolean prefNinguno = "NINGUNO".equalsIgnoreCase(canalPref);
        boolean prefTelefono = tieneTelefono && ("WHATSAPP".equalsIgnoreCase(canalPref) || "SMS".equalsIgnoreCase(canalPref) || "TELEFONO".equalsIgnoreCase(canalPref));
        java.util.List<Map<String, Object>> mediosContacto = new java.util.ArrayList<>();
        mediosContacto.add(Map.of("tipo", "EMAIL", "valor", email, "esPredeterminado", !prefTelefono && !prefNinguno));
        if (tieneTelefono) {
            String tipoCanal = "WHATSAPP".equalsIgnoreCase(canalPref) ? "WHATSAPP" : "SMS";
            mediosContacto.add(Map.of("tipo", tipoCanal, "valor", telefono.trim(), "esPredeterminado", prefTelefono));
        }
        if (prefNinguno) {
            mediosContacto.add(Map.of("tipo", "NINGUNO", "valor", email, "esPredeterminado", true));
        }
        return mediosContacto;
    }

    @GetMapping("/logout")
    public String logout(HttpSession session, RedirectAttributes redirectAttrs) {
        String idToken = null;
        if (session != null) {
            UserSession current = (UserSession) session.getAttribute(AuthInterceptor.SESSION_USER_KEY);
            if (current != null && current.getIdToken() != null && !current.getIdToken().isBlank()) {
                idToken = current.getIdToken();
            }
            session.invalidate();
        }
        // Si la sesión se inició vía OIDC (Keycloak / Google SSO), cerrar también la sesión SSO en Keycloak
        if (idToken != null && keycloakAdminService != null) {
            return "redirect:" + keycloakAdminService.construirUrlLogoutOidc(idToken);
        }
        redirectAttrs.addFlashAttribute("mensajeInfo", "Ha cerrado sesión correctamente.");
        return "redirect:/login";
    }

    @GetMapping("/registro")
    public String registroForm(Model model, HttpSession session) {
        UserSession current = (UserSession) session.getAttribute(AuthInterceptor.SESSION_USER_KEY);
        if (current != null) {
            if (current.isDonante()) return "redirect:/donante";
            if (current.isAdmin()) return "redirect:/admin/donaciones/nueva";
            if (current.isBeneficiaria()) return "redirect:/beneficiaria";
            if (current.isChofer()) return "redirect:/chofer";
        }
        model.addAttribute("userSession", current);
        return "registro";
    }

    /**
     * Endpoint AJAX para validación en tiempo real de direcciones argentinas (Georef AR).
     */
    @GetMapping("/api/direcciones/validar")
    @ResponseBody
    public Map<String, Object> validarDireccion(@RequestParam(value = "direccion", required = false) String direccion) {
        if (direccion == null || direccion.trim().isBlank()) {
            return Map.of("esValida", false, "mensajeValidacion", "Ingrese una dirección para validar.");
        }
        return apiClient.normalizarDireccion(direccion.trim());
    }

    @PostMapping("/registro/donante")
    public String registrarDonante(@RequestParam("nombre") String nombre,
                                   @RequestParam("apellido") String apellido,
                                   @RequestParam(value = "dni", required = false) String dni,
                                   @RequestParam(value = "edad", defaultValue = "25") Integer edad,
                                   @RequestParam(value = "genero", defaultValue = "No especificado") String genero,
                                   @RequestParam("email") String email,
                                   @RequestParam(value = "password", defaultValue = "donante123") String password,
                                   @RequestParam(value = "telefono", required = false) String telefono,
                                   @RequestParam(value = "medioPreferido", defaultValue = "EMAIL") String medioPreferido,
                                   @RequestParam(value = "direccion", required = false) String direccion,
                                   RedirectAttributes redirectAttrs) {

        String dirFinal = (direccion != null && !direccion.isBlank()) ? direccion.trim() : "";
        if (!dirFinal.isBlank()) {
            Map<String, Object> norm = apiClient.normalizarDireccion(dirFinal);
            if (norm != null && Boolean.FALSE.equals(norm.get("esValida"))) {
                redirectAttrs.addFlashAttribute("mensajeError", "Dirección no válida: " + norm.get("mensajeValidacion"));
                return "redirect:/registro";
            }
            if (norm != null && norm.get("nomenclatura") != null) {
                dirFinal = (String) norm.get("nomenclatura");
            }
        }

        String canalPref = (medioPreferido != null && !medioPreferido.isBlank()) ? medioPreferido.trim().toUpperCase() : "EMAIL";
        java.util.List<Map<String, Object>> mediosContacto = construirMediosContactoDonante(email, telefono, canalPref);
        String dniFinal = (dni != null && !dni.isBlank()) ? dni.trim() : ("REG-" + Math.abs(email.trim().toLowerCase().hashCode()));

        Map<String, Object> body = Map.of(
                "nombre", nombre,
                "apellido", apellido,
                "nroDocumento", dniFinal,
                "edad", edad,
                "genero", (genero != null && !genero.isBlank()) ? genero.trim() : "No especificado",
                "direccion", dirFinal,
                "mediosContacto", mediosContacto
        );

        Map<String, Object> nuevoDonante = apiClient.crearDonanteHumana(body);
        if (nuevoDonante != null) {
            String nombreCompleto = (nombre != null ? nombre.trim() : "") + " " + (apellido != null ? apellido.trim() : "");
            authService.registrarCredencial(email, password, nombreCompleto.trim(), "ROLE_DONANTE");
            if (dni != null && !dni.isBlank()) {
                authService.registrarCredencial(dni, password);
            }
            if (nombre != null && apellido != null) {
                authService.registrarCredencial((nombre.trim() + " " + apellido.trim()), password);
            }
            redirectAttrs.addFlashAttribute("mensajeExito", "¡Registro exitoso como Donante! Tu usuario fue sincronizado con Keycloak. Inicia sesión con tu correo (" + email + ").");
            return "redirect:/login";
        }
        redirectAttrs.addFlashAttribute("mensajeError", "No se pudo completar el registro. Es posible que el correo o DNI ya se encuentre registrado.");
        return "redirect:/registro";
    }

    @PostMapping("/registro/juridica")
    public String registrarDonanteJuridico(@RequestParam("razonSocial") String razonSocial,
                                          @RequestParam("cuit") String cuit,
                                          @RequestParam(value = "tipo", defaultValue = "Empresa") String tipo,
                                          @RequestParam(value = "rubro", defaultValue = "General") String rubro,
                                          @RequestParam("email") String email,
                                          @RequestParam(value = "password", defaultValue = "empresa123") String password,
                                          @RequestParam(value = "telefono", required = false) String telefono,
                                          @RequestParam(value = "medioPreferido", defaultValue = "EMAIL") String medioPreferido,
                                          @RequestParam(value = "representante", required = false) String representante,
                                          @RequestParam(value = "direccion", required = false) String direccion,
                                          RedirectAttributes redirectAttrs) {

        String dirFinal = (direccion != null && !direccion.isBlank()) ? direccion.trim() : "";
        if (!dirFinal.isBlank()) {
            Map<String, Object> norm = apiClient.normalizarDireccion(dirFinal);
            if (norm != null && Boolean.FALSE.equals(norm.get("esValida"))) {
                redirectAttrs.addFlashAttribute("mensajeError", "Dirección no válida: " + norm.get("mensajeValidacion"));
                return "redirect:/registro";
            }
            if (norm != null && norm.get("nomenclatura") != null) {
                dirFinal = (String) norm.get("nomenclatura");
            }
        }

        String canalPref = (medioPreferido != null && !medioPreferido.isBlank()) ? medioPreferido.trim().toUpperCase() : "EMAIL";
        java.util.List<Map<String, Object>> mediosContacto = construirMediosContactoDonante(email, telefono, canalPref);

        Map<String, Object> body = new java.util.HashMap<>();
        body.put("razonSocial", razonSocial);
        body.put("cuit", cuit);
        body.put("tipo", tipo);
        body.put("rubro", rubro);
        body.put("direccion", dirFinal);
        body.put("mediosContacto", mediosContacto);
        if (representante != null && !representante.trim().isEmpty()) {
            java.util.List<String> reps = java.util.Arrays.stream(representante.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isBlank())
                    .toList();
            body.put("representantes", reps);
        }

        Map<String, Object> nuevoDonante = apiClient.crearDonanteJuridica(body);
        if (nuevoDonante != null) {
            authService.registrarCredencial(email, password, razonSocial, "ROLE_DONANTE");
            if (cuit != null && !cuit.isBlank()) {
                authService.registrarCredencial(cuit, password);
            }
            if (razonSocial != null && !razonSocial.isBlank()) {
                authService.registrarCredencial(razonSocial, password);
            }
            redirectAttrs.addFlashAttribute("mensajeExito", "¡Registro exitoso como Empresa/Institución donante! Tu cuenta fue sincronizada con Keycloak. Inicia sesión con tu correo (" + email + ") o CUIT.");
            return "redirect:/login";
        }
        redirectAttrs.addFlashAttribute("mensajeError", "No se pudo completar el registro. Verifique que el CUIT sea válido y no esté ya registrado.");
        return "redirect:/registro";
    }

    @PostMapping("/registro/entidad")
    public String registrarEntidad(@RequestParam("razonSocial") String razonSocial,
                                   @RequestParam("direccion") String direccion,
                                   @RequestParam("telefono") String telefono,
                                   @RequestParam("email") String email,
                                   @RequestParam(value = "emailsAdicionales", required = false) String emailsAdicionales,
                                   @RequestParam(value = "medioPreferido", defaultValue = "EMAIL") String medioPreferido,
                                   @RequestParam(value = "password", defaultValue = "comedor123") String password,
                                   RedirectAttributes redirectAttrs) {

        if (direccion == null || direccion.trim().isBlank()) {
            redirectAttrs.addFlashAttribute("mensajeError", "La dirección de la sede o comedor es obligatoria para la logística de entregas.");
            return "redirect:/registro";
        }

        String dirTrim = direccion.trim();
        Map<String, Object> norm = apiClient.normalizarDireccion(dirTrim);
        if (norm != null && Boolean.FALSE.equals(norm.get("esValida"))) {
            redirectAttrs.addFlashAttribute("mensajeError", "Dirección de la entidad inválida: " + norm.get("mensajeValidacion"));
            return "redirect:/registro";
        }
        if (norm != null && norm.get("nomenclatura") != null) {
            dirTrim = (String) norm.get("nomenclatura");
        }

        java.util.List<String> emailsRep = new java.util.ArrayList<>();
        emailsRep.add(email.trim().toLowerCase());
        if (emailsAdicionales != null && !emailsAdicionales.isBlank()) {
            for (String extra : emailsAdicionales.split("[,;\\s]+")) {
                if (extra.contains("@") && !emailsRep.contains(extra.trim().toLowerCase())) {
                    emailsRep.add(extra.trim().toLowerCase());
                }
            }
        }

        String canalPref = medioPreferido != null ? medioPreferido.trim().toUpperCase() : "EMAIL";
        String contactoPref = "EMAIL".equals(canalPref) ? email : telefono;
        Map<String, Object> body = Map.of(
                "razonSocial", razonSocial,
                "direccion", dirTrim,
                "telefono", telefono,
                "emailsRepresentantes", emailsRep,
                "canalNotificacionPreferido", canalPref,
                "contactoPreferido", contactoPref != null ? contactoPref : email
        );

        Map<String, Object> nuevaEntidad = apiClient.crearEntidad(body);
        if (nuevaEntidad != null) {
            authService.registrarCredencial(email, password, razonSocial, "ROLE_BENEFICIARIA");
            if (razonSocial != null && !razonSocial.isBlank()) {
                authService.registrarCredencial(razonSocial, password);
            }
            redirectAttrs.addFlashAttribute("mensajeExito", "¡Registro exitoso para " + razonSocial + "! Tu cuenta fue sincronizada con Keycloak. Inicia sesión con el email (" + email + ") y la contraseña elegida.");
            return "redirect:/login";
        }
        redirectAttrs.addFlashAttribute("mensajeError", "No se pudo registrar la entidad beneficiaria. Es posible que el correo ya esté registrado.");
        return "redirect:/registro";
    }
}
