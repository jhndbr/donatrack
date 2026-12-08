package com.donatrack.frontend.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Integración completa con Keycloak (Admin REST API + OIDC Authorization Code Flow / Google SSO).
 * - Sincroniza las altas, cambios de contraseña y bajas de usuarios con el realm 'donatrack'
 *   para que persistan en keycloak_db y aparezcan en la consola de Keycloak.
 * - Gestiona el flujo OIDC estándar (con soporte para Social Login con Google vía kc_idp_hint=google).
 */
@Service
public class KeycloakAdminService {

    private static final Logger log = LoggerFactory.getLogger(KeycloakAdminService.class);

    private final RestTemplate restTemplate;

    @Value("${donatrack.keycloak.url:http://localhost:8081}")
    private String keycloakUrl;

    @Value("${donatrack.keycloak.public-url:http://localhost:8081}")
    private String keycloakPublicUrl;

    @Value("${donatrack.keycloak.realm:donatrack}")
    private String realm;

    @Value("${donatrack.keycloak.client-id:donatrack-client}")
    private String clientId;

    @Value("${donatrack.keycloak.admin-user:admin}")
    private String adminUser;

    @Value("${donatrack.keycloak.admin-password:admin}")
    private String adminPassword;

    @Value("${donatrack.frontend.public-url:http://localhost:8086}")
    private String frontendPublicUrl;

    public KeycloakAdminService(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }

    /**
     * Crea o actualiza un usuario en el realm de Keycloak y le asigna su rol de realm.
     * Si Keycloak no está disponible (ej. tests unitarios o arranque parcial), falla de forma
     * silenciosa sin bloquear el flujo principal.
     */
    public boolean sincronizarUsuario(String username,
                                      String email,
                                      String firstName,
                                      String lastName,
                                      String rawPassword,
                                      String realmRole) {
        if (username == null || username.isBlank() || rawPassword == null || rawPassword.isBlank()) {
            return false;
        }
        String token = obtenerAdminToken();
        if (token == null) {
            return false;
        }

        String userNorm = username.trim().toLowerCase(Locale.ROOT);
        String emailNorm = (email != null && !email.isBlank())
                ? email.trim().toLowerCase(Locale.ROOT)
                : (userNorm.contains("@") ? userNorm : userNorm + "@donatrack.org");

        try {
            String userId = buscarUserIdEnKeycloak(token, userNorm, emailNorm);
            HttpHeaders headers = crearHeadersAdmin(token);

            if (userId == null) {
                Map<String, Object> payload = new HashMap<>();
                payload.put("username", userNorm);
                payload.put("email", emailNorm);
                payload.put("firstName", (firstName != null && !firstName.isBlank()) ? firstName.trim() : userNorm);
                payload.put("lastName", (lastName != null && !lastName.isBlank()) ? lastName.trim() : "DonaTrack");
                payload.put("enabled", true);
                payload.put("emailVerified", true);
                payload.put("credentials", List.of(Map.of(
                        "type", "password",
                        "value", rawPassword,
                        "temporary", false
                )));

                ResponseEntity<Void> res = restTemplate.exchange(
                        keycloakUrl + "/admin/realms/" + realm + "/users",
                        HttpMethod.POST,
                        new HttpEntity<>(payload, headers),
                        Void.class
                );

                URI location = res.getHeaders().getLocation();
                if (location != null) {
                    String path = location.getPath();
                    userId = path.substring(path.lastIndexOf('/') + 1);
                } else {
                    userId = buscarUserIdEnKeycloak(token, userNorm, emailNorm);
                }
                log.info("Usuario '{}' sincronizado (alta) en Keycloak realm '{}' con id={}", userNorm, realm, userId);
            } else {
                // Actualizar contraseña en Keycloak para mantener coherencia
                Map<String, Object> cred = Map.of(
                        "type", "password",
                        "value", rawPassword,
                        "temporary", false
                );
                restTemplate.exchange(
                        keycloakUrl + "/admin/realms/" + realm + "/users/" + userId + "/reset-password",
                        HttpMethod.PUT,
                        new HttpEntity<>(cred, headers),
                        Void.class
                );
                log.info("Contraseña actualizada en Keycloak para usuario '{}' (id={})", userNorm, userId);
            }

            if (userId != null && realmRole != null && !realmRole.isBlank()) {
                asignarRolEnKeycloak(token, userId, realmRole.trim());
            }
            return userId != null;
        } catch (Exception e) {
            log.warn("No se pudo sincronizar usuario '{}' en Keycloak (continuando con respaldo local): {}", userNorm, e.getMessage());
            return false;
        }
    }

    /**
     * Asigna un rol del realm a un usuario ya existente en Keycloak (útil tras primer login Google SSO).
     */
    public boolean asignarRolPorEmail(String email, String realmRole) {
        if (email == null || email.isBlank() || realmRole == null || realmRole.isBlank()) {
            return false;
        }
        String token = obtenerAdminToken();
        if (token == null) return false;
        try {
            String emailNorm = email.trim().toLowerCase(Locale.ROOT);
            String userId = buscarUserIdEnKeycloak(token, emailNorm, emailNorm);
            if (userId != null) {
                asignarRolEnKeycloak(token, userId, realmRole.trim());
                return true;
            }
        } catch (Exception e) {
            log.debug("No se pudo asignar rol {} en Keycloak a {}: {}", realmRole, email, e.getMessage());
        }
        return false;
    }

    /**
     * Elimina un usuario del realm de Keycloak (ej. al revocar una cuenta de chofer).
     */
    public boolean eliminarUsuario(String username) {
        if (username == null || username.isBlank()) return false;
        String token = obtenerAdminToken();
        if (token == null) return false;
        try {
            String userNorm = username.trim().toLowerCase(Locale.ROOT);
            String userId = buscarUserIdEnKeycloak(token, userNorm, userNorm);
            if (userId == null) return false;
            restTemplate.exchange(
                    keycloakUrl + "/admin/realms/" + realm + "/users/" + userId,
                    HttpMethod.DELETE,
                    new HttpEntity<>(crearHeadersAdmin(token)),
                    Void.class
            );
            log.info("Usuario '{}' eliminado de Keycloak (id={})", userNorm, userId);
            return true;
        } catch (Exception e) {
            log.warn("No se pudo eliminar usuario '{}' en Keycloak: {}", username, e.getMessage());
            return false;
        }
    }

    /**
     * Construye la URL de autorización OIDC (Authorization Code Flow) hacia Keycloak.
     * Si idpHint es "google", redirige directo a Google Identity Provider en Keycloak.
     */
    public String construirUrlLoginOidc(String state, String idpHint) {
        String redirectUri = frontendPublicUrl + "/oauth2/callback";
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(keycloakPublicUrl + "/realms/" + realm + "/protocol/openid-connect/auth")
                .queryParam("client_id", clientId)
                .queryParam("response_type", "code")
                .queryParam("scope", "openid profile email")
                .queryParam("redirect_uri", redirectUri)
                .queryParam("state", state);
        if (idpHint != null && !idpHint.isBlank()) {
            builder.queryParam("kc_idp_hint", idpHint.trim().toLowerCase(Locale.ROOT));
            builder.queryParam("prompt", "login");
        }
        return builder.build().encode().toUriString();
    }

    /**
     * Construye la URL de cierre de sesión OIDC (Single Logout / End-Session Endpoint) en Keycloak
     * para destruir también la cookie SSO de Keycloak y volver limpio a /login.
     */
    public String construirUrlLogoutOidc(String idTokenHint) {
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(keycloakPublicUrl + "/realms/" + realm + "/protocol/openid-connect/logout")
                .queryParam("client_id", clientId)
                .queryParam("post_logout_redirect_uri", frontendPublicUrl + "/login?logout=sso");
        if (idTokenHint != null && !idTokenHint.isBlank()) {
            builder.queryParam("id_token_hint", idTokenHint);
        }
        return builder.build().encode().toUriString();
    }

    /**
     * Intercambia el authorization code recibido en /oauth2/callback por tokens OIDC (access_token, id_token).
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> intercambiarCodigoPorTokens(String code) {
        if (code == null || code.isBlank()) return null;
        try {
            String tokenUrl = keycloakUrl + "/realms/" + realm + "/protocol/openid-connect/token";
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "authorization_code");
            form.add("client_id", clientId);
            form.add("code", code);
            form.add("redirect_uri", frontendPublicUrl + "/oauth2/callback");

            return restTemplate.postForObject(tokenUrl, new HttpEntity<>(form, headers), Map.class);
        } catch (Exception e) {
            log.error("Error intercambiando código OIDC en Keycloak: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Verifica si el proveedor de identidad "google" está habilitado en el realm de Keycloak.
     */
    @SuppressWarnings("unchecked")
    public boolean estaGoogleIdpHabilitado() {
        String token = obtenerAdminToken();
        if (token == null) return false;
        try {
            ResponseEntity<Map> res = restTemplate.exchange(
                    keycloakUrl + "/admin/realms/" + realm + "/identity-provider/instances/google",
                    HttpMethod.GET,
                    new HttpEntity<>(crearHeadersAdmin(token)),
                    Map.class
            );
            Map<String, Object> body = res.getBody();
            return body != null && Boolean.TRUE.equals(body.get("enabled"));
        } catch (Exception e) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private String obtenerAdminToken() {
        try {
            String url = keycloakUrl + "/realms/master/protocol/openid-connect/token";
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("client_id", "admin-cli");
            form.add("grant_type", "password");
            form.add("username", adminUser);
            form.add("password", adminPassword);

            Map<String, Object> res = restTemplate.postForObject(url, new HttpEntity<>(form, headers), Map.class);
            if (res != null && res.get("access_token") != null) {
                return res.get("access_token").toString();
            }
        } catch (Exception e) {
            log.debug("Keycloak Admin API no disponible en {}: {}", keycloakUrl, e.getMessage());
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private String buscarUserIdEnKeycloak(String token, String username, String email) {
        HttpHeaders headers = crearHeadersAdmin(token);
        try {
            URI byUser = UriComponentsBuilder.fromUriString(keycloakUrl + "/admin/realms/" + realm + "/users")
                    .queryParam("username", username)
                    .queryParam("exact", "true")
                    .build().encode().toUri();
            ResponseEntity<List> res = restTemplate.exchange(byUser, HttpMethod.GET, new HttpEntity<>(headers), List.class);
            if (res.getBody() != null && !res.getBody().isEmpty()) {
                Object first = res.getBody().get(0);
                if (first instanceof Map<?, ?> m && m.get("id") != null) {
                    return m.get("id").toString();
                }
            }
            if (email != null && !email.isBlank() && !email.equalsIgnoreCase(username)) {
                URI byEmail = UriComponentsBuilder.fromUriString(keycloakUrl + "/admin/realms/" + realm + "/users")
                        .queryParam("email", email)
                        .queryParam("exact", "true")
                        .build().encode().toUri();
                ResponseEntity<List> resEmail = restTemplate.exchange(byEmail, HttpMethod.GET, new HttpEntity<>(headers), List.class);
                if (resEmail.getBody() != null && !resEmail.getBody().isEmpty()) {
                    Object first = resEmail.getBody().get(0);
                    if (first instanceof Map<?, ?> m && m.get("id") != null) {
                        return m.get("id").toString();
                    }
                }
            }
        } catch (Exception e) {
            log.debug("Error buscando usuario '{}' en Keycloak: {}", username, e.getMessage());
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private void asignarRolEnKeycloak(String token, String userId, String roleName) {
        try {
            HttpHeaders headers = crearHeadersAdmin(token);
            ResponseEntity<Map> roleRes = restTemplate.exchange(
                    keycloakUrl + "/admin/realms/" + realm + "/roles/" + roleName,
                    HttpMethod.GET,
                    new HttpEntity<>(headers),
                    Map.class
            );
            Map<String, Object> roleObj = roleRes.getBody();
            if (roleObj != null && roleObj.get("id") != null) {
                Map<String, Object> roleMapping = Map.of(
                        "id", roleObj.get("id"),
                        "name", roleObj.get("name")
                );
                restTemplate.exchange(
                        keycloakUrl + "/admin/realms/" + realm + "/users/" + userId + "/role-mappings/realm",
                        HttpMethod.POST,
                        new HttpEntity<>(List.of(roleMapping), headers),
                        Void.class
                );
            }
        } catch (Exception e) {
            log.warn("No se pudo asignar rol '{}' en Keycloak al usuario {}: {}", roleName, userId, e.getMessage());
        }
    }

    private HttpHeaders crearHeadersAdmin(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }
}
