package com.donatrack.frontend.security;

import com.donatrack.frontend.service.ApiClientService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private final ApiClientService apiClient;
    private final RestTemplate restTemplate;
    private final KeycloakAdminService keycloakAdminService;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    private final Map<String, String> credencialesRegistradas = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, String> rolesRegistrados = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, String> nombresRegistrados = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.nio.file.Path credencialesFilePath = java.nio.file.Paths.get("data", "credenciales-locales.properties");

    @Value("${donatrack.keycloak.url:http://localhost:8081}")
    private String keycloakUrl;

    @Value("${donatrack.keycloak.realm:donatrack}")
    private String realm;

    @Value("${donatrack.keycloak.client-id:donatrack-client}")
    private String clientId;

    public AuthService(ApiClientService apiClient, RestTemplate restTemplate) {
        this(apiClient, restTemplate, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AuthService(ApiClientService apiClient,
                       RestTemplate restTemplate,
                       @org.springframework.beans.factory.annotation.Autowired(required = false) KeycloakAdminService keycloakAdminService) {
        this.apiClient = apiClient;
        this.restTemplate = restTemplate;
        this.keycloakAdminService = keycloakAdminService;
        putDefaultCredencial("admin@donatrack.org", "admin123");
        putDefaultCredencial("admin", "admin123");
        putDefaultCredencial("juan.donante@example.com", "donante123");
        putDefaultCredencial("donante_juan", "donante123");
        putDefaultCredencial("donante", "donante123");
        putDefaultCredencial("35123456", "donante123");
        putDefaultCredencial("rse@molinos.com.ar", "empresa123");
        putDefaultCredencial("30-11223344-9", "empresa123");
        putDefaultCredencial("empresa_demo", "empresa123");
        putDefaultCredencial("empresa", "empresa123");
        putDefaultCredencial("esperanza@comedor.org", "comedor123");
        putDefaultCredencial("comedor_esperanza", "comedor123");
        putDefaultCredencial("comedor", "comedor123");
        putDefaultCredencial("entidad", "comedor123");
        putDefaultCredencial("contacto@comedor.los.chicos.felices.org", "comedor123");
        putDefaultCredencial("chofer@donatrack.org", "chofer123");
        putDefaultCredencial("chofer", "chofer123");
        putDefaultCredencial("chofer.ae789xy@donatrack.org", "chofer123");
        rolesRegistrados.put("chofer@donatrack.org", "ROLE_CHOFER");
        rolesRegistrados.put("chofer", "ROLE_CHOFER");
        rolesRegistrados.put("chofer.ae789xy@donatrack.org", "ROLE_CHOFER");
        nombresRegistrados.put("chofer@donatrack.org", "Carlos Gómez (Chofer)");
        nombresRegistrados.put("chofer", "Carlos Gómez (Chofer)");
        nombresRegistrados.put("chofer.ae789xy@donatrack.org", "Martín Rodríguez (Chofer)");
        cargarCredencialesLocales();
    }

    private void putDefaultCredencial(String user, String rawPassword) {
        if (user != null && rawPassword != null) {
            String key = user.trim().toLowerCase();
            this.credencialesRegistradas.put(key, passwordEncoder.encode(rawPassword));
        }
    }

    public void registrarCredencial(String email, String password) {
        registrarCredencial(email, password, null, null);
    }

    public void registrarCredencial(String email, String password, String nombreCompleto, String realmRole) {
        if (email != null && password != null && !password.isBlank()) {
            String key = email.trim().toLowerCase();
            String hashed = passwordEncoder.encode(password);
            credencialesRegistradas.put(key, hashed);
            if (realmRole != null && !realmRole.isBlank()) {
                rolesRegistrados.put(key, realmRole.trim());
            }
            if (nombreCompleto != null && !nombreCompleto.isBlank()) {
                nombresRegistrados.put(key, nombreCompleto.trim());
            }
            guardarCredencialesLocales();

            // Sincronizar con Keycloak Admin API cuando el identificador es un correo o se especificó un rol
            if (keycloakAdminService != null && (key.contains("@") || (realmRole != null && !realmRole.isBlank()))) {
                String[] partes = separarNombreApellido(nombreCompleto, key);
                String emailKc = key.contains("@") ? key : key + "@donatrack.org";
                keycloakAdminService.sincronizarUsuario(key, emailKc, partes[0], partes[1], password, realmRole);
            }
            log.info("Credencial registrada y persistida en AuthService para usuario: {}", key);
        }
    }

    public void registrarChofer(String username, String password, String nombreCompleto) {
        if (username != null && !username.isBlank() && password != null && !password.isBlank()) {
            String key = username.trim().toLowerCase();
            credencialesRegistradas.put(key, passwordEncoder.encode(password));
            rolesRegistrados.put(key, "ROLE_CHOFER");
            if (nombreCompleto != null && !nombreCompleto.isBlank()) {
                nombresRegistrados.put(key, nombreCompleto.trim());
            }
            guardarCredencialesLocales();
            if (keycloakAdminService != null) {
                String[] partes = separarNombreApellido(nombreCompleto, key);
                String emailKc = key.contains("@") ? key : key + "@donatrack.org";
                keycloakAdminService.sincronizarUsuario(key, emailKc, partes[0], partes[1], password, "ROLE_CHOFER");
            }
            log.info("Cuenta ROLE_CHOFER registrada y persistida para usuario: {} ({})", key, nombreCompleto);
        }
    }

    private String[] separarNombreApellido(String nombreCompleto, String fallback) {
        if (nombreCompleto == null || nombreCompleto.isBlank()) {
            String base = fallback.contains("@") ? fallback.substring(0, fallback.indexOf('@')) : fallback;
            return new String[]{ base, "DonaTrack" };
        }
        String[] tokens = nombreCompleto.trim().split("\\s+", 2);
        return tokens.length > 1 ? tokens : new String[]{ tokens[0], "DonaTrack" };
    }

    public boolean existeChofer(String username) {
        if (username == null || username.isBlank()) {
            return false;
        }
        String key = username.trim().toLowerCase();
        return "ROLE_CHOFER".equals(rolesRegistrados.get(key)) && credencialesRegistradas.containsKey(key);
    }

    public List<Map<String, String>> listarChoferes() {
        return rolesRegistrados.entrySet().stream()
                .filter(e -> "ROLE_CHOFER".equals(e.getValue()))
                .filter(e -> !"chofer".equals(e.getKey())) // evitar duplicar alias corto de chofer@donatrack.org
                .sorted(Map.Entry.comparingByKey())
                .map(e -> {
                    String usuario = e.getKey();
                    String nombre = nombresRegistrados.getOrDefault(usuario, "Chofer Flota");
                    boolean esDemo = "chofer@donatrack.org".equals(usuario) || "chofer.ae789xy@donatrack.org".equals(usuario);
                    return Map.of(
                            "usuario", usuario,
                            "nombre", nombre,
                            "esDemo", String.valueOf(esDemo)
                    );
                })
                .toList();
    }

    public boolean eliminarChofer(String username) {
        if (username == null || username.isBlank()) {
            return false;
        }
        String key = username.trim().toLowerCase();
        if ("chofer".equals(key) || "chofer@donatrack.org".equals(key)) {
            return false; // proteger cuenta demo base
        }
        if (!"ROLE_CHOFER".equals(rolesRegistrados.get(key))) {
            return false;
        }
        rolesRegistrados.remove(key);
        credencialesRegistradas.remove(key);
        nombresRegistrados.remove(key);
        guardarCredencialesLocales();
        if (keycloakAdminService != null) {
            keycloakAdminService.eliminarUsuario(key);
        }
        log.info("Cuenta ROLE_CHOFER eliminada para usuario: {}", key);
        return true;
    }

    public boolean verificarPassword(String rawPassword, String storedHashOrPlain) {
        if (rawPassword == null || storedHashOrPlain == null) {
            return false;
        }
        if (storedHashOrPlain.startsWith("$2a$") || storedHashOrPlain.startsWith("$2b$") || storedHashOrPlain.startsWith("$2y$")) {
            return passwordEncoder.matches(rawPassword, storedHashOrPlain);
        }
        return rawPassword.equals(storedHashOrPlain);
    }

    private synchronized void cargarCredencialesLocales() {
        try {
            if (java.nio.file.Files.exists(credencialesFilePath)) {
                java.util.Properties props = new java.util.Properties();
                try (java.io.InputStream in = java.nio.file.Files.newInputStream(credencialesFilePath)) {
                    props.load(in);
                }
                boolean needsRewrite = false;
                for (String name : props.stringPropertyNames()) {
                    String val = props.getProperty(name);
                    String key = name.trim().toLowerCase();
                    if (val == null) continue;
                    if (key.startsWith("role.")) {
                        rolesRegistrados.put(key.substring(5), val.trim());
                    } else if (key.startsWith("name.")) {
                        nombresRegistrados.put(key.substring(5), val.trim());
                    } else {
                        if (val.startsWith("$2a$") || val.startsWith("$2b$") || val.startsWith("$2y$")) {
                            credencialesRegistradas.put(key, val);
                        } else {
                            String hashed = passwordEncoder.encode(val);
                            credencialesRegistradas.put(key, hashed);
                            needsRewrite = true;
                        }
                    }
                }
                if (needsRewrite) {
                    guardarCredencialesLocales();
                }
            }
        } catch (Exception e) {
            log.debug("No se pudieron cargar credenciales locales desde {}: {}", credencialesFilePath, e.getMessage());
        }
    }

    private synchronized void guardarCredencialesLocales() {
        try {
            if (credencialesFilePath.getParent() != null) {
                java.nio.file.Files.createDirectories(credencialesFilePath.getParent());
            }
            java.util.Properties props = new java.util.Properties();
            props.putAll(credencialesRegistradas);
            rolesRegistrados.forEach((k, v) -> props.put("role." + k, v));
            nombresRegistrados.forEach((k, v) -> props.put("name." + k, v));
            try (java.io.OutputStream out = java.nio.file.Files.newOutputStream(credencialesFilePath)) {
                props.store(out, "Credenciales locales registradas en DonaTrack frontend-service");
            }
        } catch (Exception e) {
            log.debug("No se pudieron guardar credenciales locales en {}: {}", credencialesFilePath, e.getMessage());
        }
    }

    /**
     * Valida credenciales contra Keycloak (OIDC Direct Access Grant) y/o fallback local.
     * Retorna Optional<UserSession> con la sesion armada y el token JWT si es exitoso.
     */
    public Optional<UserSession> autenticar(String username, String password) {
        if (username == null || password == null || username.isBlank() || password.isBlank()) {
            return Optional.empty();
        }

        String userClean = username.trim().toLowerCase();

        // Intentar autenticación directa contra Keycloak OIDC
        String tokenKeycloak = obtenerTokenKeycloak(userClean, password);
        if (tokenKeycloak != null) {
            log.info("Token OIDC obtenido exitosamente de Keycloak para usuario: {}", userClean);
            UserSession session = armarSesionDesdeUsuario(userClean, tokenKeycloak);
            session.setAccessToken(tokenKeycloak);
            return Optional.of(session);
        }

        // Fallback o autenticación local asistida
        return autenticarLocalmente(userClean, password);
    }

    private String obtenerTokenKeycloak(String username, String password) {
        try {
            String tokenUrl = keycloakUrl + "/realms/" + realm + "/protocol/openid-connect/token";
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

            MultiValueMap<String, String> formData = new LinkedMultiValueMap<>();
            formData.add("client_id", clientId);
            formData.add("grant_type", "password");
            formData.add("username", username);
            formData.add("password", password);

            HttpEntity<MultiValueMap<String, String>> request = new HttpEntity<>(formData, headers);
            @SuppressWarnings("unchecked")
            Map<String, Object> response = restTemplate.postForObject(tokenUrl, request, Map.class);

            if (response != null && response.containsKey("access_token")) {
                return (String) response.get("access_token");
            }
        } catch (Exception e) {
            log.debug("Keycloak no disponible o credenciales no reconocidas en OIDC ({}): {}", username, e.getMessage());
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> extraerClaimsDeJwt(String jwt) {
        if (jwt == null || jwt.isBlank()) {
            return java.util.Collections.emptyMap();
        }
        try {
            String[] parts = jwt.split("\\.");
            if (parts.length < 2) return java.util.Collections.emptyMap();
            byte[] decoded = java.util.Base64.getUrlDecoder().decode(parts[1]);
            com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
            return om.readValue(decoded, Map.class);
        } catch (Exception e) {
            log.warn("No se pudieron decodificar claims del JWT de Keycloak: {}", e.getMessage());
            return java.util.Collections.emptyMap();
        }
    }

    public record SsoProfile(
            String email,
            String nombre,
            String apellido,
            String nombreCompleto,
            String accessToken,
            String idToken
    ) implements java.io.Serializable {
        public SsoProfile(String email, String nombre, String apellido, String nombreCompleto, String accessToken) {
            this(email, nombre, apellido, nombreCompleto, accessToken, null);
        }
    }

    public void asignarRolKeycloakPorEmail(String email, String realmRole) {
        if (keycloakAdminService != null && email != null && !email.isBlank() && realmRole != null && !realmRole.isBlank()) {
            keycloakAdminService.asignarRolPorEmail(email.trim().toLowerCase(), realmRole.trim());
        }
    }

    /**
     * Extrae email, nombre y apellido desde los tokens OIDC emitidos por Keycloak/Google.
     */
    public Optional<SsoProfile> extraerPerfilOidc(String accessToken, String idToken) {
        if (accessToken == null || accessToken.isBlank()) {
            return Optional.empty();
        }
        Map<String, Object> claims = extraerClaimsDeJwt(accessToken);
        if (claims.isEmpty() && idToken != null) {
            claims = extraerClaimsDeJwt(idToken);
        }
        Map<String, Object> idClaims = (idToken != null && !idToken.isBlank())
                ? extraerClaimsDeJwt(idToken)
                : java.util.Collections.emptyMap();

        String email = firstNonBlank(
                claims.get("email"), idClaims.get("email"),
                claims.get("preferred_username"), idClaims.get("preferred_username")
        );
        if (email == null || email.isBlank()) {
            return Optional.empty();
        }
        String emailNorm = email.trim().toLowerCase();
        String given = firstNonBlank(claims.get("given_name"), idClaims.get("given_name"));
        String family = firstNonBlank(claims.get("family_name"), idClaims.get("family_name"));
        String full = firstNonBlank(claims.get("name"), idClaims.get("name"));

        if (given == null || family == null) {
            String[] partes = separarNombreApellido(full, emailNorm);
            if (given == null) given = partes[0];
            if (family == null) family = partes[1];
        }
        if (full == null || full.isBlank()) {
            full = (given + " " + family).trim();
        }
        return Optional.of(new SsoProfile(emailNorm, given, family, full, accessToken, idToken));
    }

    /**
     * Resuelve una sesión existente para un usuario autenticado vía OIDC (Keycloak / Google).
     * Si el usuario aún no está registrado ni como Admin/Chofer ni como Entidad ni como Donante
     * en donaciones-service, retorna Optional.empty() para mostrar la pantalla propia de
     * onboarding de DonaTrack (/registro/completar-sso) donde podrá elegir su tipo de cuenta.
     */
    public Optional<UserSession> resolverSesionExistenteDesdeOidc(String accessToken, String idToken) {
        Optional<SsoProfile> profileOpt = extraerPerfilOidc(accessToken, idToken);
        if (profileOpt.isEmpty()) {
            return Optional.empty();
        }
        SsoProfile p = profileOpt.get();
        String emailNorm = p.email();
        String nombreCompleto = p.nombreCompleto();

        java.util.Set<String> jwtRoles = extraerRolesDeJwt(accessToken);
        if (jwtRoles.contains("ROLE_ADMIN") || jwtRoles.contains("ADMIN")) {
            UserSession s = new UserSession(emailNorm, nombreCompleto, emailNorm, "ROLE_ADMIN");
            s.setAccessToken(accessToken);
            return Optional.of(s);
        }
        if (jwtRoles.contains("ROLE_CHOFER") || jwtRoles.contains("CHOFER")) {
            UserSession s = new UserSession(emailNorm, nombreCompleto, emailNorm, "ROLE_CHOFER");
            s.setAccessToken(accessToken);
            return Optional.of(s);
        }

        List<Map<String, Object>> entidades = apiClient.listarEntidades();
        Optional<Map<String, Object>> entOpt = entidades.stream()
                .filter(e -> coincideEmailOId(e, emailNorm))
                .findFirst();
        if (entOpt.isPresent()) {
            Map<String, Object> ent = entOpt.get();
            Long id = ent.get("id") instanceof Number n ? n.longValue() : 1L;
            String nombre = ent.get("razonSocial") != null ? ent.get("razonSocial").toString() : nombreCompleto;
            UserSession s = new UserSession(emailNorm, nombre, emailNorm, "ROLE_BENEFICIARIA");
            s.setEntidadId(id);
            s.setAccessToken(accessToken);
            return Optional.of(s);
        }

        List<Map<String, Object>> donantes = apiClient.listarDonantes();
        Optional<Map<String, Object>> donOpt = donantes.stream()
                .filter(d -> coincideEmailDonante(d, emailNorm))
                .findFirst();
        if (donOpt.isPresent()) {
            Map<String, Object> d = donOpt.get();
            Long donanteId = d.get("id") instanceof Number n ? n.longValue() : null;
            String nombreFinal = d.get("nombreCompleto") != null ? d.get("nombreCompleto").toString() : nombreCompleto;
            UserSession s = new UserSession(emailNorm, nombreFinal, emailNorm, "ROLE_DONANTE");
            if (donanteId != null) {
                s.setDonanteId(donanteId);
            }
            s.setAccessToken(accessToken);
            return Optional.of(s);
        }

        return Optional.empty();
    }

    /**
     * Completa el inicio de sesión tras un OIDC Authorization Code Flow (fallback directo).
     */
    public Optional<UserSession> autenticarDesdeOidcTokens(String accessToken, String idToken) {
        Optional<UserSession> existente = resolverSesionExistenteDesdeOidc(accessToken, idToken);
        if (existente.isPresent()) {
            return existente;
        }
        Optional<SsoProfile> profileOpt = extraerPerfilOidc(accessToken, idToken);
        if (profileOpt.isEmpty()) {
            return Optional.empty();
        }
        SsoProfile p = profileOpt.get();
        String dniSso = "SSO-" + Math.abs(p.email().hashCode());
        Map<String, Object> nuevoBody = Map.of(
                "nombre", p.nombre(),
                "apellido", p.apellido(),
                "nroDocumento", dniSso,
                "edad", 25,
                "genero", "No especificado",
                "direccion", "",
                "mediosContacto", List.of(Map.of("tipo", "EMAIL", "valor", p.email(), "esPredeterminado", true))
        );
        Map<String, Object> creado = apiClient.crearDonanteHumana(nuevoBody);
        Long donanteId = (creado != null && creado.get("id") instanceof Number n) ? n.longValue() : null;
        asignarRolKeycloakPorEmail(p.email(), "ROLE_DONANTE");

        UserSession s = new UserSession(p.email(), p.nombreCompleto(), p.email(), "ROLE_DONANTE");
        if (donanteId != null) {
            s.setDonanteId(donanteId);
        }
        s.setAccessToken(accessToken);
        return Optional.of(s);
    }

    private String firstNonBlank(Object... vals) {
        if (vals == null) return null;
        for (Object v : vals) {
            if (v != null && !v.toString().isBlank()) {
                return v.toString().trim();
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private java.util.Set<String> extraerRolesDeJwt(String jwt) {
        java.util.Set<String> roles = new java.util.HashSet<>();
        if (jwt == null || jwt.isBlank()) {
            return roles;
        }
        try {
            String[] parts = jwt.split("\\.");
            if (parts.length < 2) return roles;
            byte[] decoded = java.util.Base64.getUrlDecoder().decode(parts[1]);
            com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
            Map<String, Object> claims = om.readValue(decoded, Map.class);
            Object realmAccess = claims.get("realm_access");
            if (realmAccess instanceof Map<?, ?> ra && ra.get("roles") instanceof java.util.Collection<?> col) {
                for (Object r : col) {
                    if (r != null) roles.add(r.toString().toUpperCase());
                }
            }
        } catch (Exception e) {
            log.warn("No se pudieron extraer roles del JWT de Keycloak: {}", e.getMessage());
        }
        return roles;
    }

    private UserSession armarSesionDesdeUsuario(String userClean, String tokenKeycloak) {
        java.util.Set<String> jwtRoles = extraerRolesDeJwt(tokenKeycloak);
        if (jwtRoles.contains("ROLE_ADMIN") || jwtRoles.contains("ADMIN")) {
            return new UserSession(userClean, "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");
        }
        if (jwtRoles.contains("ROLE_CHOFER") || jwtRoles.contains("CHOFER")) {
            return new UserSession(userClean, "Chofer Flota", userClean, "ROLE_CHOFER");
        }
        if (jwtRoles.contains("ROLE_BENEFICIARIA") || jwtRoles.contains("BENEFICIARIA")) {
            List<Map<String, Object>> entidades = apiClient.listarEntidades();
            Optional<Map<String, Object>> entOpt = entidades.stream()
                    .filter(e -> coincideEmailOId(e, userClean))
                    .findFirst();
            if (entOpt.isPresent()) {
                Map<String, Object> ent = entOpt.get();
                Long id = ent.get("id") instanceof Number ? ((Number) ent.get("id")).longValue() : 1L;
                String nombre = ent.get("razonSocial") != null ? ent.get("razonSocial").toString() : "Entidad Beneficiaria";
                UserSession s = new UserSession(userClean, nombre, userClean, "ROLE_BENEFICIARIA");
                s.setEntidadId(id);
                return s;
            }
            Long entId = obtenerOCrearEntidadDemo(entidades);
            UserSession s = new UserSession(userClean, "Comedor Esperanza", "esperanza@comedor.org", "ROLE_BENEFICIARIA");
            s.setEntidadId(entId);
            return s;
        }

        // Buscar si es entidad
        List<Map<String, Object>> entidades = apiClient.listarEntidades();
        Optional<Map<String, Object>> entOpt = entidades.stream()
                .filter(e -> coincideEmailOId(e, userClean))
                .findFirst();
        if (entOpt.isPresent()) {
            Map<String, Object> ent = entOpt.get();
            Long id = ent.get("id") instanceof Number ? ((Number) ent.get("id")).longValue() : 1L;
            String nombre = ent.get("razonSocial") != null ? ent.get("razonSocial").toString() : "Entidad Beneficiaria";
            UserSession s = new UserSession(userClean, nombre, userClean, "ROLE_BENEFICIARIA");
            s.setEntidadId(id);
            return s;
        }

        // Buscar si es donante
        List<Map<String, Object>> donantes = apiClient.listarDonantes();
        Optional<Map<String, Object>> donOpt = donantes.stream()
                .filter(d -> coincideEmailDonante(d, userClean))
                .findFirst();
        if (donOpt.isPresent()) {
            Map<String, Object> d = donOpt.get();
            Long id = d.get("id") instanceof Number ? ((Number) d.get("id")).longValue() : 1L;
            String nombre = (d.get("nombreCompleto") != null) ? d.get("nombreCompleto").toString()
                    : ((d.get("nombre") != null ? d.get("nombre") : "Donante") + " " + (d.get("apellido") != null ? d.get("apellido") : ""));
            String email = d.get("emailPrincipal") != null ? d.get("emailPrincipal").toString() : userClean;
            UserSession s = new UserSession(userClean, nombre.trim(), email, "ROLE_DONANTE");
            s.setDonanteId(id);
            return s;
        }

        if (userClean.contains("juan") || userClean.contains("perez")) {
            Long juanId = obtenerOCrearDonanteDemo(donantes);
            UserSession s = new UserSession(userClean, "Juan Pérez", "juan.donante@example.com", "ROLE_DONANTE");
            s.setDonanteId(juanId);
            return s;
        }

        // Donante por defecto
        Long defId = !donantes.isEmpty() && donantes.get(0).get("id") instanceof Number num ? num.longValue() : 1L;
        UserSession s = new UserSession(userClean, "Donante " + userClean, userClean, "ROLE_DONANTE");
        s.setDonanteId(defId);
        return s;
    }

    private Optional<UserSession> autenticarLocalmente(String userClean, String password) {
        // 1. Verificación de Administrador
        if (("admin".equals(userClean) || "admin@donatrack.org".equals(userClean))) {
            String stored = credencialesRegistradas.get(userClean);
            if (verificarPassword(password, stored != null ? stored : credencialesRegistradas.get("admin"))) {
                UserSession adminSession = new UserSession("admin", "Administrador Central", "admin@donatrack.org", "ROLE_ADMIN");
                log.info("Autenticación exitosa como ROLE_ADMIN para usuario: {}", userClean);
                return Optional.of(adminSession);
            } else {
                log.warn("Intento de login fallido para admin: contraseña incorrecta");
                return Optional.empty();
            }
        }

        // 1.1 Verificación de Chofer (cuentas demo y choferes creados desde Admin al registrar camiones)
        if ("chofer".equals(userClean) || "chofer@donatrack.org".equals(userClean)
                || "ROLE_CHOFER".equals(rolesRegistrados.get(userClean))) {
            String stored = credencialesRegistradas.get(userClean);
            if (verificarPassword(password, stored != null ? stored : credencialesRegistradas.get("chofer"))) {
                String nombreChofer = nombresRegistrados.getOrDefault(userClean, "Chofer Flota");
                String emailChofer = userClean.contains("@") ? userClean : "chofer@donatrack.org";
                UserSession choferSession = new UserSession(userClean, nombreChofer, emailChofer, "ROLE_CHOFER");
                log.info("Autenticación exitosa como ROLE_CHOFER para usuario: {}", userClean);
                return Optional.of(choferSession);
            } else {
                log.warn("Intento de login fallido para chofer {}: contraseña incorrecta", userClean);
                return Optional.empty();
            }
        }

        // 2. Verificación de Entidad Beneficiaria (clave configurada o defaults)
        List<Map<String, Object>> entidades = apiClient.listarEntidades();
        Optional<Map<String, Object>> entidadEncontrada = entidades.stream()
                .filter(e -> coincideEmailOId(e, userClean))
                .findFirst();

        if (entidadEncontrada.isPresent()) {
            if (validarPasswordEntidad(entidadEncontrada.get(), userClean, password)) {
                Map<String, Object> ent = entidadEncontrada.get();
                Long id = ent.get("id") instanceof Number ? ((Number) ent.get("id")).longValue() : 1L;
                String nombre = ent.get("razonSocial") != null ? ent.get("razonSocial").toString() : "Entidad Beneficiaria";

                UserSession session = new UserSession(userClean, nombre, userClean, "ROLE_BENEFICIARIA");
                session.setEntidadId(id);
                log.info("Autenticación exitosa como ROLE_BENEFICIARIA: {}", nombre);
                return Optional.of(session);
            } else {
                log.warn("Contraseña incorrecta para entidad beneficiaria: {}", userClean);
                return Optional.empty();
            }
        }

        // 3. Verificación de Donante (clave configurada o defaults)
        List<Map<String, Object>> donantes = apiClient.listarDonantes();
        Optional<Map<String, Object>> donanteEncontrado = donantes.stream()
                .filter(d -> coincideEmailDonante(d, userClean))
                .findFirst();

        if (donanteEncontrado.isPresent()) {
            if (validarPasswordDonante(donanteEncontrado.get(), userClean, password)) {
                Map<String, Object> d = donanteEncontrado.get();
                Long id = d.get("id") instanceof Number ? ((Number) d.get("id")).longValue() : 1L;
                String nombre = (d.get("nombreCompleto") != null) ? d.get("nombreCompleto").toString()
                        : (d.get("razonSocial") != null ? d.get("razonSocial").toString()
                        : ((d.get("nombre") != null ? d.get("nombre") : "Donante") + " " + (d.get("apellido") != null ? d.get("apellido") : "")));
                String email = d.get("emailPrincipal") != null ? d.get("emailPrincipal").toString() : userClean;

                UserSession session = new UserSession(userClean, nombre.trim(), email, "ROLE_DONANTE");
                session.setDonanteId(id);
                log.info("Autenticación exitosa como ROLE_DONANTE: {}", nombre);
                return Optional.of(session);
            } else {
                log.warn("Contraseña incorrecta para donante: {}", userClean);
                return Optional.empty();
            }
        }

        // 4. Soporte para usuario demo de donante especificado en la documentación del TP
        if ("juan.donante@example.com".equals(userClean) || "donante_juan".equals(userClean) || "donante".equals(userClean) || "35123456".equals(userClean)) {
            if ("donante123".equals(password) || "admin123".equals(password)) {
                Long juanId = obtenerOCrearDonanteDemo(donantes);
                UserSession session = new UserSession(userClean, "Juan Pérez", "juan.donante@example.com", "ROLE_DONANTE");
                session.setDonanteId(juanId);
                return Optional.of(session);
            }
        }

        // Soporte para usuario demo corporativo
        if ("rse@molinos.com.ar".equals(userClean) || "30-11223344-9".equals(userClean) || "empresa_demo".equals(userClean) || "empresa".equals(userClean)) {
            if ("donante123".equals(password) || "admin123".equals(password) || "empresa123".equals(password)) {
                Long molinosId = obtenerOCrearEmpresaDemo(donantes);
                UserSession session = new UserSession(userClean, "Molinos Río de la Plata S.A.", "rse@molinos.com.ar", "ROLE_DONANTE");
                session.setDonanteId(molinosId);
                return Optional.of(session);
            }
        }

        if ("esperanza@comedor.org".equals(userClean) || "comedor_esperanza".equals(userClean) || "comedor".equals(userClean) || "entidad".equals(userClean) || "contacto@comedor.los.chicos.felices.org".equals(userClean)) {
            if ("comedor123".equals(password)) {
                Long entId = obtenerOCrearEntidadDemo(entidades);
                String emailSession = "contacto@comedor.los.chicos.felices.org".equalsIgnoreCase(userClean)
                        ? "contacto@comedor.los.chicos.felices.org"
                        : "esperanza@comedor.org";
                String nombreSession = "contacto@comedor.los.chicos.felices.org".equalsIgnoreCase(userClean)
                        ? "Comedor Los Chicos Felices"
                        : "Comedor Esperanza";
                UserSession session = new UserSession(userClean, nombreSession, emailSession, "ROLE_BENEFICIARIA");
                session.setEntidadId(entId);
                return Optional.of(session);
            }
        }

        log.warn("Usuario no encontrado en el sistema: {}", userClean);
        return Optional.empty();
    }

    private Long obtenerOCrearDonanteDemo(List<Map<String, Object>> donantes) {
        if (donantes != null) {
            Optional<Map<String, Object>> juanOpt = donantes.stream()
                    .filter(d -> coincideEmailDonante(d, "juan.donante@example.com") ||
                            coincideEmailDonante(d, "35123456") ||
                            (d.get("nombreCompleto") != null && d.get("nombreCompleto").toString().toLowerCase().contains("perez")))
                    .findFirst();
            if (juanOpt.isPresent() && juanOpt.get().get("id") instanceof Number num) {
                return num.longValue();
            }
        }

        Map<String, Object> existente = apiClient.buscarDonantePorEmail("juan.donante@example.com");
        if (existente == null) {
            existente = apiClient.buscarDonantePorDocumento("35123456");
        }
        if (existente != null && existente.get("id") instanceof Number num) {
            return num.longValue();
        }

        try {
            Map<String, Object> nuevo = apiClient.crearDonanteHumana(Map.of(
                    "nombre", "Juan",
                    "apellido", "Pérez",
                    "nroDocumento", "35123456",
                    "edad", 28,
                    "genero", "Masculino",
                    "direccion", "Av. Medrano 951, CABA",
                    "mediosContacto", List.of(
                            Map.of("tipo", "EMAIL", "valor", "juan.donante@example.com", "esPredeterminado", true)
                    )
            ));
            if (nuevo != null && nuevo.get("id") instanceof Number num) {
                return num.longValue();
            }
        } catch (Exception e) {
            log.error("Error auto-creando donante demo: {}", e.getMessage());
            Map<String, Object> reintento = apiClient.buscarDonantePorEmail("juan.donante@example.com");
            if (reintento != null && reintento.get("id") instanceof Number num) {
                return num.longValue();
            }
        }

        if (donantes != null && !donantes.isEmpty() && donantes.get(0).get("id") instanceof Number num) {
            return num.longValue();
        }
        return 1L;
    }

    private Long obtenerOCrearEmpresaDemo(List<Map<String, Object>> donantes) {
        if (donantes != null) {
            Optional<Map<String, Object>> molOpt = donantes.stream()
                    .filter(d -> coincideEmailDonante(d, "rse@molinos.com.ar") ||
                            coincideEmailDonante(d, "30-11223344-9") ||
                            (d.get("razonSocial") != null && d.get("razonSocial").toString().toLowerCase().contains("molinos")))
                    .findFirst();
            if (molOpt.isPresent() && molOpt.get().get("id") instanceof Number num) {
                return num.longValue();
            }
        }

        Map<String, Object> existente = apiClient.buscarDonantePorEmail("rse@molinos.com.ar");
        if (existente != null && existente.get("id") instanceof Number num) {
            return num.longValue();
        }

        try {
            Map<String, Object> nueva = apiClient.crearDonanteJuridica(Map.of(
                    "razonSocial", "Molinos Río de la Plata S.A.",
                    "cuit", "30-11223344-9",
                    "tipo", "Empresa",
                    "rubro", "Alimentos",
                    "direccion", "Av. Paseo Colón 746, CABA",
                    "mediosContacto", List.of(
                            Map.of("tipo", "EMAIL", "valor", "rse@molinos.com.ar", "esPredeterminado", true)
                    )
            ));
            if (nueva != null && nueva.get("id") instanceof Number num) {
                return num.longValue();
            }
        } catch (Exception e) {
            log.error("Error auto-creando empresa demo: {}", e.getMessage());
            Map<String, Object> reintento = apiClient.buscarDonantePorEmail("rse@molinos.com.ar");
            if (reintento != null && reintento.get("id") instanceof Number num) {
                return num.longValue();
            }
        }

        if (donantes != null && !donantes.isEmpty() && donantes.get(0).get("id") instanceof Number num) {
            return num.longValue();
        }
        return 1L;
    }

    private Long obtenerOCrearEntidadDemo(List<Map<String, Object>> entidades) {
        if (entidades != null) {
            Optional<Map<String, Object>> entOpt = entidades.stream()
                    .filter(e -> coincideEmailOId(e, "esperanza@comedor.org") ||
                            (e.get("razonSocial") != null && e.get("razonSocial").toString().toLowerCase().contains("esperanza")))
                    .findFirst();
            if (entOpt.isPresent() && entOpt.get().get("id") instanceof Number num) {
                return num.longValue();
            }
        }

        Map<String, Object> existente = apiClient.buscarEntidadPorEmail("esperanza@comedor.org");
        if (existente != null && existente.get("id") instanceof Number num) {
            return num.longValue();
        }

        try {
            Map<String, Object> nueva = apiClient.crearEntidad(Map.of(
                    "razonSocial", "Comedor Comunitario Esperanza",
                    "direccion", "Av. Corrientes 4500, CABA",
                    "telefono", "11-4444-5555",
                    "emailsRepresentantes", List.of("esperanza@comedor.org")
            ));
            if (nueva != null && nueva.get("id") instanceof Number num) {
                return num.longValue();
            }
        } catch (Exception e) {
            log.error("Error auto-creando entidad demo: {}", e.getMessage());
            Map<String, Object> reintento = apiClient.buscarEntidadPorEmail("esperanza@comedor.org");
            if (reintento != null && reintento.get("id") instanceof Number num) {
                return num.longValue();
            }
        }

        if (entidades != null && !entidades.isEmpty() && entidades.get(0).get("id") instanceof Number num) {
            return num.longValue();
        }
        return 1L;
    }

    @SuppressWarnings("unchecked")
    private boolean coincideEmailOId(Map<String, Object> entidad, String userClean) {
        if (entidad.get("id") != null && entidad.get("id").toString().equals(userClean)) {
            return true;
        }
        if (entidad.get("emailsRepresentantes") instanceof List) {
            List<String> emails = (List<String>) entidad.get("emailsRepresentantes");
            return emails.stream().anyMatch(em -> em != null && em.toLowerCase().contains(userClean));
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private boolean coincideEmailDonante(Map<String, Object> donante, String userClean) {
        if (donante.get("id") != null && donante.get("id").toString().equals(userClean)) {
            return true;
        }
        if (donante.get("emailPrincipal") != null && donante.get("emailPrincipal").toString().equalsIgnoreCase(userClean)) {
            return true;
        }
        if (donante.get("email") != null && donante.get("email").toString().equalsIgnoreCase(userClean)) {
            return true;
        }
        if (donante.get("nroDocumento") != null && donante.get("nroDocumento").toString().equals(userClean)) {
            return true;
        }
        if (donante.get("cuit") != null && donante.get("cuit").toString().equalsIgnoreCase(userClean)) {
            return true;
        }
        if (donante.get("razonSocial") != null && donante.get("razonSocial").toString().toLowerCase().contains(userClean)) {
            return true;
        }
        if (donante.get("nombreCompleto") != null && donante.get("nombreCompleto").toString().toLowerCase().contains(userClean)) {
            return true;
        }
        if (donante.get("apellido") != null && donante.get("apellido").toString().toLowerCase().contains(userClean)) {
            return true;
        }
        if (donante.get("mediosContacto") instanceof List) {
            List<Map<String, Object>> medios = (List<Map<String, Object>>) donante.get("mediosContacto");
            return medios.stream().anyMatch(m -> m.get("valor") != null && m.get("valor").toString().equalsIgnoreCase(userClean));
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private boolean validarPasswordEntidad(Map<String, Object> entidad, String userClean, String password) {
        boolean tieneCredencial = false;
        if (credencialesRegistradas.containsKey(userClean)) {
            tieneCredencial = true;
            if (verificarPassword(password, credencialesRegistradas.get(userClean))) {
                return true;
            }
        }
        if (entidad.get("emailsRepresentantes") instanceof List) {
            List<String> emails = (List<String>) entidad.get("emailsRepresentantes");
            for (String em : emails) {
                if (em != null) {
                    String emLow = em.trim().toLowerCase();
                    if (credencialesRegistradas.containsKey(emLow)) {
                        tieneCredencial = true;
                        if (verificarPassword(password, credencialesRegistradas.get(emLow))) {
                            return true;
                        }
                    }
                }
            }
        }
        if (entidad.get("razonSocial") != null) {
            String rzLow = entidad.get("razonSocial").toString().trim().toLowerCase();
            if (credencialesRegistradas.containsKey(rzLow)) {
                tieneCredencial = true;
                if (verificarPassword(password, credencialesRegistradas.get(rzLow))) {
                    return true;
                }
            }
        }
        if (!tieneCredencial) {
            return "comedor123".equals(password);
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private boolean validarPasswordDonante(Map<String, Object> donante, String userClean, String password) {
        boolean tieneCredencial = false;
        java.util.List<String> clavesCandidatas = new java.util.ArrayList<>();
        clavesCandidatas.add(userClean);
        if (donante.get("emailPrincipal") != null) clavesCandidatas.add(donante.get("emailPrincipal").toString().trim().toLowerCase());
        if (donante.get("email") != null) clavesCandidatas.add(donante.get("email").toString().trim().toLowerCase());
        if (donante.get("nroDocumento") != null) clavesCandidatas.add(donante.get("nroDocumento").toString().trim().toLowerCase());
        if (donante.get("cuit") != null) clavesCandidatas.add(donante.get("cuit").toString().trim().toLowerCase());
        if (donante.get("razonSocial") != null) clavesCandidatas.add(donante.get("razonSocial").toString().trim().toLowerCase());
        if (donante.get("nombreCompleto") != null) clavesCandidatas.add(donante.get("nombreCompleto").toString().trim().toLowerCase());
        if (donante.get("mediosContacto") instanceof List) {
            List<Map<String, Object>> medios = (List<Map<String, Object>>) donante.get("mediosContacto");
            for (Map<String, Object> m : medios) {
                if (m.get("valor") != null) {
                    clavesCandidatas.add(m.get("valor").toString().trim().toLowerCase());
                }
            }
        }

        for (String k : clavesCandidatas) {
            if (credencialesRegistradas.containsKey(k)) {
                tieneCredencial = true;
                if (verificarPassword(password, credencialesRegistradas.get(k))) {
                    return true;
                }
            }
        }

        // Compatibilidad dual para la empresa demo Molinos (documentada con empresa123 y donante123)
        if (clavesCandidatas.contains("rse@molinos.com.ar") || clavesCandidatas.contains("30-11223344-9")) {
            if ("empresa123".equals(password) || "donante123".equals(password)) {
                return true;
            }
        }

        // Si el donante fue precargado por semilla o importación CSV sin contraseña personalizada registrada aún
        if (!tieneCredencial) {
            if (donante.get("nroDocumento") != null && donante.get("nroDocumento").toString().equals(password)) {
                return true;
            }
            if (donante.get("cuit") != null && donante.get("cuit").toString().equalsIgnoreCase(password)) {
                return true;
            }
            return "donante123".equals(password) || "empresa123".equals(password);
        }
        return false;
    }
}
