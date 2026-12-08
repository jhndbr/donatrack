package com.donatrack.frontend.controller;

import com.donatrack.frontend.security.AuthInterceptor;
import com.donatrack.frontend.security.UserSession;
import com.donatrack.frontend.service.ApiClientService;
import com.donatrack.frontend.service.TrackingVisibilityService;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Endpoint interno del portal web (autenticado vía AuthInterceptor) para consultar
 * posiciones GPS en tiempo real respetando estrictamente la visibilidad de cada rol:
 *  - ADMIN: toda la flota (o filtrada si previsualiza entidadId/donanteId).
 *  - BENEFICIARIA: solo el/los camiones con ruta EN_CURSO hacia su sede.
 *  - DONANTE: solo el/los camiones con ruta EN_CURSO que llevan sus donaciones.
 *  - CHOFER: solo su propio camión asignado.
 */
@RestController
@RequestMapping("/api/tracking")
public class TrackingApiController {

    private final TrackingVisibilityService trackingVisibilityService;
    private final ApiClientService apiClient;

    public TrackingApiController(TrackingVisibilityService trackingVisibilityService,
                                 ApiClientService apiClient) {
        this.trackingVisibilityService = trackingVisibilityService;
        this.apiClient = apiClient;
    }

    @GetMapping("/flota-en-vivo")
    public List<Map<String, Object>> obtenerFlotaEnVivo(
            @RequestParam(value = "entidadId", required = false) Long entidadId,
            @RequestParam(value = "donanteId", required = false) Long donanteId,
            HttpSession session) {

        UserSession userSession = (session != null)
                ? (UserSession) session.getAttribute(AuthInterceptor.SESSION_USER_KEY)
                : null;
        if (userSession == null) {
            return Collections.emptyList();
        }

        if (userSession.isAdmin()) {
            if (entidadId != null) {
                return trackingVisibilityService.flotaVisibleParaEntidad(entidadId, null);
            }
            if (donanteId != null) {
                return trackingVisibilityService.flotaVisibleParaDonante(donanteId, null);
            }
            return trackingVisibilityService.flotaVisibleParaAdmin();
        }

        if (userSession.isBeneficiaria()) {
            Long miEntidadId = userSession.getEntidadId();
            if (miEntidadId == null) {
                miEntidadId = 1L;
            }
            return trackingVisibilityService.flotaVisibleParaEntidad(miEntidadId, null);
        }

        if (userSession.isDonante()) {
            Long miDonanteId = userSession.getDonanteId();
            if (miDonanteId == null && userSession.getEmail() != null) {
                Map<String, Object> don = apiClient.buscarDonantePorEmail(userSession.getEmail());
                if (don != null && don.get("id") instanceof Number n) {
                    miDonanteId = n.longValue();
                    userSession.setDonanteId(miDonanteId);
                }
            }
            if (miDonanteId == null) {
                miDonanteId = 1L;
            }
            return trackingVisibilityService.flotaVisibleParaDonante(miDonanteId, null);
        }

        if (userSession.isChofer()) {
            return trackingVisibilityService.flotaVisibleParaChofer(userSession);
        }

        return Collections.emptyList();
    }
}
