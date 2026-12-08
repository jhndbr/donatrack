package com.donatrack.gateway.filter;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Filtro global de seguridad perimetral en API Gateway (CORR-003, SEG-01).
 * 1. Limpia cualquier cabecera interna falsificada (X-Authenticated-User, X-Gateway-Verified, X-User-Id, X-User-Roles).
 * 2. Si la petición incluye Authorization: Bearer <token>, valida criptográficamente la firma:
 *    - HS256 con secreto HMAC configurado.
 *    - RS256 contra la clave pública RSA obtenida del JWKS de Keycloak (sin aceptar firmas arbitrarias).
 *    Verifica expiración (exp obligatorio en modo estricto), nbf y propaga X-User-Id, X-User-Roles y X-Gateway-Verified.
 * 3. Rechaza tokens con firma inválida o con 'alg: none'.
 * 4. Cuando enforce-strict-jwt=true, exige token válido en rutas no públicas (401) y aplica RBAC por ruta (403).
 */
@Component
public class AuthenticationGatewayFilter implements GlobalFilter, Ordered {

    private static final String BEARER_PREFIX = "Bearer ";
    private static final long JWKS_CACHE_TTL_MS = 300_000L; // 5 minutos

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();
    private final Map<String, PublicKey> jwksCache = new ConcurrentHashMap<>();
    private volatile long jwksLastLoadedAt = 0L;

    @Value("${donatrack.gateway.security.enabled:true}")
    private boolean securityEnabled = true;

    @Value("${donatrack.gateway.security.enforce-strict-jwt:false}")
    private boolean enforceStrictJwt = false;

    @Value("${donatrack.gateway.security.jwt-secret:donatrack-default-super-secret-key-32-chars!}")
    private String jwtSecret = "donatrack-default-super-secret-key-32-chars!";

    @Value("${donatrack.gateway.security.verify-signature:true}")
    private boolean verifySignature = true;

    @Value("${donatrack.gateway.security.jwks-uri:http://localhost:8081/realms/donatrack/protocol/openid-connect/certs}")
    private String jwksUri = "http://localhost:8081/realms/donatrack/protocol/openid-connect/certs";

    public AuthenticationGatewayFilter() {
    }

    public AuthenticationGatewayFilter(boolean securityEnabled, boolean enforceStrictJwt) {
        this.securityEnabled = securityEnabled;
        this.enforceStrictJwt = enforceStrictJwt;
    }

    public AuthenticationGatewayFilter(boolean securityEnabled, boolean enforceStrictJwt, String jwtSecret, boolean verifySignature) {
        this.securityEnabled = securityEnabled;
        this.enforceStrictJwt = enforceStrictJwt;
        this.jwtSecret = jwtSecret;
        this.verifySignature = verifySignature;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!securityEnabled) {
            return chain.filter(exchange);
        }

        ServerHttpRequest request = exchange.getRequest();
        String path = request.getURI().getPath();
        HttpMethod method = request.getMethod();

        // 1. Limpiar todas las cabeceras de identidad/seguridad internas para impedir suplantación (header spoofing)
        ServerHttpRequest.Builder mutatedRequest = request.mutate()
                .headers(headers -> {
                    headers.remove("X-Authenticated-User");
                    headers.remove("X-Gateway-Verified");
                    headers.remove("X-User-Id");
                    headers.remove("X-User-Roles");
                });

        String authHeader = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        boolean hasBearer = authHeader != null && authHeader.startsWith(BEARER_PREFIX);

        if (hasBearer) {
            String token = authHeader.substring(BEARER_PREFIX.length()).trim();
            JwtClaims claims = parseAndValidateJwt(token);
            if (claims != null) {
                if (enforceStrictJwt && !isAuthorizedForRoute(method, path, claims.rolesCsv)) {
                    return forbidden(exchange.getResponse(), "Permisos insuficientes para acceder a este recurso.");
                }
                mutatedRequest.header("X-Gateway-Verified", "true");
                if (claims.sub != null && !claims.sub.isBlank()) {
                    mutatedRequest.header("X-User-Id", claims.sub);
                    mutatedRequest.header("X-Authenticated-User", claims.sub);
                }
                if (claims.rolesCsv != null && !claims.rolesCsv.isBlank()) {
                    mutatedRequest.header("X-User-Roles", claims.rolesCsv);
                }
                return chain.filter(exchange.mutate().request(mutatedRequest.build()).build());
            } else if (enforceStrictJwt && !isPublicRoute(method, path)) {
                return unauthorized(exchange.getResponse(), "Token JWT inválido o expirado.");
            }
        } else if (enforceStrictJwt && !isPublicRoute(method, path)) {
            return unauthorized(exchange.getResponse(), "Se requiere autenticación Bearer JWT para acceder a este recurso.");
        }

        return chain.filter(exchange.mutate().request(mutatedRequest.build()).build());
    }

    public boolean isPublicRoute(HttpMethod method, String path) {
        if (path == null) {
            return false;
        }
        if (HttpMethod.OPTIONS.equals(method)) {
            return true;
        }
        if (path.startsWith("/api/v1/donaciones/publico/") || path.equals("/api/v1/donaciones/publico")
                || path.startsWith("/api/v1/direcciones/") || path.equals("/api/v1/direcciones")
                || path.startsWith("/api/v1/donaciones/direcciones/") || path.equals("/api/v1/donaciones/direcciones")
                || path.equals("/actuator/health") || path.startsWith("/actuator/health/")
                || path.equals("/actuator/prometheus") || path.equals("/actuator/info")) {
            return true;
        }
        if (HttpMethod.GET.equals(method) && path.equals("/api/v1/donaciones/saludo")) {
            return true;
        }
        if (HttpMethod.POST.equals(method)) {
            if (path.equals("/api/v1/donantes/humana") || path.equals("/api/v1/donantes/juridica")
                    || path.equals("/api/v1/personas-donantes/humana") || path.equals("/api/v1/personas-donantes/juridica")
                    || path.equals("/api/v1/entidades")) {
                return true;
            }
        }
        return false;
    }

    public boolean isAuthorizedForRoute(HttpMethod method, String path, String rolesCsv) {
        if (path == null || isPublicRoute(method, path)) {
            return true;
        }
        Set<String> roles = rolesCsv == null || rolesCsv.isBlank()
                ? Set.of()
                : Arrays.stream(rolesCsv.split(","))
                        .map(String::trim)
                        .map(String::toUpperCase)
                        .collect(Collectors.toSet());

        if (roles.contains("ROLE_ADMIN") || roles.contains("ADMIN")) {
            return true;
        }
        // Rutas exclusivamente administrativas
        if (path.startsWith("/api/v1/donaciones/matchmaking")
                || path.startsWith("/api/v1/notificaciones/test")
                || path.endsWith("/baja")
                || path.endsWith("/reactivar")
                || path.contains("/importar-csv")) {
            return false;
        }
        if (path.startsWith("/api/v1/logistica/camiones") && !HttpMethod.GET.equals(method)) {
            return false;
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private JwtClaims parseAndValidateJwt(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        if (!verifyTokenSignature(token)) {
            return null;
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3 || parts[0].isBlank() || parts[1].isBlank() || parts[2].isBlank()) {
            return null;
        }
        try {
            byte[] decodedPayload = Base64.getUrlDecoder().decode(parts[1]);
            Map<String, Object> payload = objectMapper.readValue(decodedPayload, new TypeReference<Map<String, Object>>() {});

            // Verificar expiración (exp en segundos epoch — obligatorio en modo estricto)
            Object expObj = payload.get("exp");
            if (expObj instanceof Number expNum) {
                long expEpochSeconds = expNum.longValue();
                if (expEpochSeconds < Instant.now().getEpochSecond()) {
                    return null;
                }
            } else if (enforceStrictJwt) {
                return null;
            }

            // Verificar not-before si está presente
            Object nbfObj = payload.get("nbf");
            if (nbfObj instanceof Number nbfNum) {
                long nbfEpochSeconds = nbfNum.longValue();
                if (nbfEpochSeconds > Instant.now().getEpochSecond()) {
                    return null;
                }
            }

            String sub = null;
            if (payload.get("sub") != null) {
                sub = payload.get("sub").toString();
            } else if (payload.get("preferred_username") != null) {
                sub = payload.get("preferred_username").toString();
            }

            String rolesCsv = null;
            Object realmAccess = payload.get("realm_access");
            if (realmAccess instanceof Map<?, ?> realmMap) {
                Object rolesObj = realmMap.get("roles");
                if (rolesObj instanceof Collection<?> rolesCol) {
                    rolesCsv = rolesCol.stream()
                            .filter(r -> r != null && !r.toString().isBlank())
                            .map(Object::toString)
                            .collect(Collectors.joining(","));
                }
            }
            if ((rolesCsv == null || rolesCsv.isBlank()) && payload.get("roles") instanceof Collection<?> topRoles) {
                rolesCsv = topRoles.stream()
                        .filter(r -> r != null && !r.toString().isBlank())
                        .map(Object::toString)
                        .collect(Collectors.joining(","));
            }

            return new JwtClaims(sub, rolesCsv);
        } catch (Exception e) {
            return null;
        }
    }

    public boolean verifyTokenSignature(String token) {
        if (!verifySignature) {
            return true;
        }
        if (token == null || token.isBlank()) {
            return false;
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            return false;
        }
        try {
            byte[] headerBytes = Base64.getUrlDecoder().decode(parts[0]);
            Map<String, Object> header = objectMapper.readValue(headerBytes, new TypeReference<Map<String, Object>>() {});
            String alg = (String) header.get("alg");
            if (alg == null || "none".equalsIgnoreCase(alg)) {
                return false;
            }

            if ("HS256".equalsIgnoreCase(alg)) {
                Mac mac = Mac.getInstance("HmacSHA256");
                SecretKeySpec secretKey = new SecretKeySpec(jwtSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
                mac.init(secretKey);
                byte[] expected = mac.doFinal((parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8));
                byte[] actual = Base64.getUrlDecoder().decode(parts[2]);
                return MessageDigest.isEqual(expected, actual);
            }
            if ("RS256".equalsIgnoreCase(alg)) {
                String kid = header.get("kid") != null ? header.get("kid").toString() : null;
                PublicKey publicKey = resolveRsaPublicKey(kid);
                if (publicKey == null) {
                    return false;
                }
                Signature signature = Signature.getInstance("SHA256withRSA");
                signature.initVerify(publicKey);
                signature.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8));
                byte[] sigBytes = Base64.getUrlDecoder().decode(parts[2]);
                return signature.verify(sigBytes);
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    public void registerPublicKey(String kid, PublicKey publicKey) {
        if (kid != null && publicKey != null) {
            jwksCache.put(kid, publicKey);
            jwksLastLoadedAt = System.currentTimeMillis();
        }
    }

    @SuppressWarnings("unchecked")
    private PublicKey resolveRsaPublicKey(String kid) {
        if (kid != null && jwksCache.containsKey(kid)
                && (System.currentTimeMillis() - jwksLastLoadedAt) < JWKS_CACHE_TTL_MS) {
            return jwksCache.get(kid);
        }
        refreshJwksCache();
        if (kid != null && jwksCache.containsKey(kid)) {
            return jwksCache.get(kid);
        }
        if (kid == null && jwksCache.size() == 1) {
            return jwksCache.values().iterator().next();
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private synchronized void refreshJwksCache() {
        if (jwksUri == null || jwksUri.isBlank()) {
            return;
        }
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(jwksUri))
                    .timeout(Duration.ofSeconds(3))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                return;
            }
            Map<String, Object> body = objectMapper.readValue(resp.body(), new TypeReference<Map<String, Object>>() {});
            Object keysObj = body.get("keys");
            if (!(keysObj instanceof List<?> keysList)) {
                return;
            }
            KeyFactory keyFactory = KeyFactory.getInstance("RSA");
            for (Object item : keysList) {
                if (!(item instanceof Map<?, ?> keyMap)) continue;
                if (!"RSA".equals(keyMap.get("kty"))) continue;
                Object nObj = keyMap.get("n");
                Object eObj = keyMap.get("e");
                Object keyIdObj = keyMap.get("kid");
                if (nObj != null && eObj != null && keyIdObj != null) {
                    BigInteger modulus = new BigInteger(1, Base64.getUrlDecoder().decode(nObj.toString()));
                    BigInteger exponent = new BigInteger(1, Base64.getUrlDecoder().decode(eObj.toString()));
                    PublicKey pubKey = keyFactory.generatePublic(new RSAPublicKeySpec(modulus, exponent));
                    jwksCache.put(keyIdObj.toString(), pubKey);
                }
            }
            jwksLastLoadedAt = System.currentTimeMillis();
        } catch (Exception ignored) {
            // Si Keycloak no responde, no se aceptan claves inválidas (fail-closed)
        }
    }

    private Mono<Void> forbidden(ServerHttpResponse response, String message) {
        response.setStatusCode(HttpStatus.FORBIDDEN);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"status\":403,\"error\":\"Forbidden\",\"message\":\"" + message + "\"}";
        DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    public String signToken(String payloadJson) {
        String header = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec key = new SecretKeySpec(jwtSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(key);
            byte[] sigBytes = mac.doFinal((header + "." + payload).getBytes(StandardCharsets.UTF_8));
            String signature = Base64.getUrlEncoder().withoutPadding().encodeToString(sigBytes);
            return header + "." + payload + "." + signature;
        } catch (Exception e) {
            throw new RuntimeException("Error signing JWT", e);
        }
    }

    private Mono<Void> unauthorized(ServerHttpResponse response, String message) {
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer realm=\"donatrack\"");
        String body = "{\"status\":401,\"error\":\"Unauthorized\",\"message\":\"" + message + "\"}";
        DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    public boolean isSecurityEnabled() {
        return securityEnabled;
    }

    public void setSecurityEnabled(boolean securityEnabled) {
        this.securityEnabled = securityEnabled;
    }

    public boolean isEnforceStrictJwt() {
        return enforceStrictJwt;
    }

    public void setEnforceStrictJwt(boolean enforceStrictJwt) {
        this.enforceStrictJwt = enforceStrictJwt;
    }

    public String getJwtSecret() {
        return jwtSecret;
    }

    public void setJwtSecret(String jwtSecret) {
        this.jwtSecret = jwtSecret;
    }

    public boolean isVerifySignature() {
        return verifySignature;
    }

    public void setVerifySignature(boolean verifySignature) {
        this.verifySignature = verifySignature;
    }

    private record JwtClaims(String sub, String rolesCsv) {
    }
}
