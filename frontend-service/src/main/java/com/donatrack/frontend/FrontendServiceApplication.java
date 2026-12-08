package com.donatrack.frontend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.RestTemplate;

@SpringBootApplication
public class FrontendServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(FrontendServiceApplication.class, args);
    }

    @Bean
    public RestTemplate restTemplate() {
        org.springframework.http.client.JdkClientHttpRequestFactory factory =
                new org.springframework.http.client.JdkClientHttpRequestFactory();
        factory.setReadTimeout(java.time.Duration.ofSeconds(8));
        RestTemplate rt = new RestTemplate(factory);
        rt.getInterceptors().add((request, body, execution) -> {
            String correlationId = org.slf4j.MDC.get("correlationId");
            String traceId = org.slf4j.MDC.get("traceId");
            if (correlationId != null && !correlationId.isBlank() && !request.getHeaders().containsKey("X-Correlation-Id")) {
                request.getHeaders().set("X-Correlation-Id", correlationId);
            }
            if (traceId != null && !traceId.isBlank() && !request.getHeaders().containsKey("X-Trace-Id")) {
                request.getHeaders().set("X-Trace-Id", traceId);
            }
            try {
                org.springframework.web.context.request.ServletRequestAttributes attrs =
                        (org.springframework.web.context.request.ServletRequestAttributes)
                                org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
                if (attrs != null) {
                    jakarta.servlet.http.HttpSession session = attrs.getRequest().getSession(false);
                    if (session != null) {
                        com.donatrack.frontend.security.UserSession userSession =
                                (com.donatrack.frontend.security.UserSession) session.getAttribute(
                                        com.donatrack.frontend.security.AuthInterceptor.SESSION_USER_KEY);
                        if (userSession != null) {
                            if (userSession.getAccessToken() != null && !userSession.getAccessToken().isBlank()
                                    && !request.getHeaders().containsKey(org.springframework.http.HttpHeaders.AUTHORIZATION)) {
                                request.getHeaders().setBearerAuth(userSession.getAccessToken());
                            }
                            if (!request.getHeaders().containsKey("X-User-Id") && userSession.getUsername() != null) {
                                request.getHeaders().set("X-User-Id", userSession.getUsername());
                            }
                            if (!request.getHeaders().containsKey("X-User-Roles") && userSession.getRole() != null) {
                                request.getHeaders().set("X-User-Roles", userSession.getRole());
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
                // Sin contexto HTTP (por ejemplo llamadas en background o tests)
            }
            return execution.execute(request, body);
        });
        return rt;
    }
}
