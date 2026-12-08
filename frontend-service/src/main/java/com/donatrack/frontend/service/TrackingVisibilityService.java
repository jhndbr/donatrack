package com.donatrack.frontend.service;

import com.donatrack.frontend.security.UserSession;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Servicio centralizado de visibilidad de telemetría GPS por rol.
 * Garantiza principio de mínimo privilegio (Req. 9 / CU-42):
 *  - ADMIN: visualiza toda la flota activa.
 *  - BENEFICIARIA: visualiza ÚNICAMENTE los vehículos con una ruta EN_CURSO que llevan
 *    una donación activa (pendiente de entrega) hacia su propia sede.
 *  - DONANTE: visualiza ÚNICAMENTE los vehículos con una ruta EN_CURSO que transportan
 *    una donación suya actualmente en traslado.
 *  - CHOFER: visualiza ÚNICAMENTE su propia unidad asignada.
 */
@Service
public class TrackingVisibilityService {

    private final ApiClientService apiClient;

    public TrackingVisibilityService(ApiClientService apiClient) {
        this.apiClient = apiClient;
    }

    public List<Map<String, Object>> flotaVisibleParaAdmin() {
        List<Map<String, Object>> flota = apiClient.obtenerFlotaEnVivo();
        if (flota != null && !flota.isEmpty()) {
            return flota;
        }
        List<Map<String, Object>> camiones = apiClient.listarCamiones();
        return camiones != null ? camiones : Collections.emptyList();
    }

    public List<Map<String, Object>> flotaVisibleParaChofer(UserSession userSession) {
        if (userSession == null) {
            return Collections.emptyList();
        }
        String uName = userSession.getUsername() != null ? userSession.getUsername().trim().toLowerCase(Locale.ROOT) : "";
        String uEmail = userSession.getEmail() != null ? userSession.getEmail().trim().toLowerCase(Locale.ROOT) : "";
        if (uName.isBlank() && uEmail.isBlank()) {
            return Collections.emptyList();
        }

        List<Map<String, Object>> camiones = apiClient.listarCamiones();
        Set<String> misPatentes = new HashSet<>();
        Set<String> misIds = new HashSet<>();
        if (camiones != null) {
            for (Map<String, Object> c : camiones) {
                Object chUser = c.get("choferUsuario");
                if (chUser != null) {
                    String chStr = chUser.toString().trim().toLowerCase(Locale.ROOT);
                    if ((!uName.isBlank() && chStr.equals(uName)) || (!uEmail.isBlank() && chStr.equals(uEmail))) {
                        if (c.get("patente") != null) misPatentes.add(String.valueOf(c.get("patente")).trim().toUpperCase(Locale.ROOT));
                        if (c.get("id") != null) misIds.add(String.valueOf(c.get("id")));
                    }
                }
            }
        }
        if (misPatentes.isEmpty() && misIds.isEmpty()) {
            return Collections.emptyList();
        }
        return filtrarFlotaPorIdentificadores(misPatentes, misIds);
    }

    /**
     * Retorna únicamente los vehículos con ruta EN_CURSO que tienen al menos una parada
     * pendiente/en traslado destinada a la entidad beneficiaria indicada.
     */
    public List<Map<String, Object>> flotaVisibleParaEntidad(Long entidadId, List<Map<String, Object>> misDonacionesOpt) {
        if (entidadId == null) {
            return Collections.emptyList();
        }
        List<Map<String, Object>> misDonaciones = misDonacionesOpt;
        if (misDonaciones == null) {
            List<Map<String, Object>> todas = apiClient.listarDonaciones(null);
            misDonaciones = (todas != null) ? todas.stream()
                    .filter(d -> {
                        Object ent = d.get("entidadAsignada");
                        if (ent instanceof Map<?, ?> m && m.get("id") instanceof Number num) {
                            return entidadId.equals(num.longValue());
                        }
                        return false;
                    })
                    .toList() : Collections.emptyList();
        }

        Set<Long> donacionesActivasIds = extraerIdsDonacionesNoCerradas(misDonaciones);
        Set<Long> donacionesCerradasIds = extraerIdsDonacionesCerradas(misDonaciones);

        List<Map<String, Object>> rutas = apiClient.listarRutas();
        if (rutas == null || rutas.isEmpty()) {
            return Collections.emptyList();
        }

        Set<String> patentesAutorizadas = new HashSet<>();
        Set<String> idCamionesAutorizados = new HashSet<>();

        for (Map<String, Object> ruta : rutas) {
            if (!"EN_CURSO".equals(String.valueOf(ruta.get("estado")))) {
                continue;
            }
            if (!(ruta.get("paradas") instanceof List<?> paradas)) {
                continue;
            }
            boolean llevaEnvioActivoParaEntidad = false;
            for (Object pObj : paradas) {
                if (!(pObj instanceof Map<?, ?> parada)) continue;
                if (!esParadaActivaEnTraslado(parada)) continue;

                Long idDonParada = (parada.get("idDonacion") instanceof Number n) ? n.longValue() : null;
                Long idEntParada = (parada.get("idEntidadBeneficiaria") instanceof Number n) ? n.longValue() : null;

                if (idDonParada != null && donacionesCerradasIds.contains(idDonParada)) {
                    continue;
                }
                boolean coincideEntidad = entidadId.equals(idEntParada);
                boolean coincideDonacion = idDonParada != null && donacionesActivasIds.contains(idDonParada);

                if (coincideDonacion || coincideEntidad) {
                    llevaEnvioActivoParaEntidad = true;
                    break;
                }
            }
            if (llevaEnvioActivoParaEntidad) {
                registrarCamionDeRuta(ruta, patentesAutorizadas, idCamionesAutorizados);
            }
        }

        if (patentesAutorizadas.isEmpty() && idCamionesAutorizados.isEmpty()) {
            return Collections.emptyList();
        }
        return filtrarFlotaPorIdentificadores(patentesAutorizadas, idCamionesAutorizados);
    }

    /**
     * Retorna únicamente los vehículos con ruta EN_CURSO que transportan al menos una
     * donación activa perteneciente al donante indicado.
     */
    public List<Map<String, Object>> flotaVisibleParaDonante(Long donanteId, List<Map<String, Object>> misDonacionesOpt) {
        if (donanteId == null) {
            return Collections.emptyList();
        }
        List<Map<String, Object>> misDonaciones = (misDonacionesOpt != null)
                ? misDonacionesOpt
                : apiClient.listarDonaciones(null, donanteId);
        if (misDonaciones == null || misDonaciones.isEmpty()) {
            return Collections.emptyList();
        }

        Set<Long> donacionesActivasIds = extraerIdsDonacionesNoCerradas(misDonaciones);
        if (donacionesActivasIds.isEmpty()) {
            return Collections.emptyList();
        }

        List<Map<String, Object>> rutas = apiClient.listarRutas();
        if (rutas == null || rutas.isEmpty()) {
            return Collections.emptyList();
        }

        Set<String> patentesAutorizadas = new HashSet<>();
        Set<String> idCamionesAutorizados = new HashSet<>();

        for (Map<String, Object> ruta : rutas) {
            if (!"EN_CURSO".equals(String.valueOf(ruta.get("estado")))) {
                continue;
            }
            if (!(ruta.get("paradas") instanceof List<?> paradas)) {
                continue;
            }
            boolean llevaEnvioActivoDelDonante = false;
            for (Object pObj : paradas) {
                if (!(pObj instanceof Map<?, ?> parada)) continue;
                if (!esParadaActivaEnTraslado(parada)) continue;

                Long idDonParada = (parada.get("idDonacion") instanceof Number n) ? n.longValue() : null;
                if (idDonParada != null && donacionesActivasIds.contains(idDonParada)) {
                    llevaEnvioActivoDelDonante = true;
                    break;
                }
            }
            if (llevaEnvioActivoDelDonante) {
                registrarCamionDeRuta(ruta, patentesAutorizadas, idCamionesAutorizados);
            }
        }

        if (patentesAutorizadas.isEmpty() && idCamionesAutorizados.isEmpty()) {
            return Collections.emptyList();
        }
        return filtrarFlotaPorIdentificadores(patentesAutorizadas, idCamionesAutorizados);
    }

    /**
     * Mapea únicamente donaciones con ruta EN_CURSO y parada activa hacia la patente del camión.
     */
    public Map<Long, String> patentesEnCursoPorDonacion(Set<Long> donacionIds) {
        if (donacionIds == null || donacionIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Map<String, Object>> rutas = apiClient.listarRutas();
        if (rutas == null || rutas.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, String> resultado = new HashMap<>();
        for (Map<String, Object> ruta : rutas) {
            if (!"EN_CURSO".equals(String.valueOf(ruta.get("estado")))) {
                continue;
            }
            String patente = ruta.get("patenteCamion") != null ? String.valueOf(ruta.get("patenteCamion")).trim() : null;
            if (patente == null || patente.isBlank()) continue;
            if (ruta.get("paradas") instanceof List<?> paradas) {
                for (Object pObj : paradas) {
                    if (pObj instanceof Map<?, ?> parada && esParadaActivaEnTraslado(parada)
                            && parada.get("idDonacion") instanceof Number n) {
                        long idDon = n.longValue();
                        if (donacionIds.contains(idDon)) {
                            resultado.put(idDon, patente);
                        }
                    }
                }
            }
        }
        return resultado;
    }

    private boolean esParadaActivaEnTraslado(Map<?, ?> parada) {
        if (Boolean.TRUE.equals(parada.get("completada"))) {
            return false;
        }
        String est = parada.get("estadoParada") != null
                ? String.valueOf(parada.get("estadoParada")).trim().toUpperCase(Locale.ROOT)
                : "PENDIENTE";
        return !"ENTREGADA".equals(est) && !"FALLIDA".equals(est) && !"NO_RECIBIDA".equals(est);
    }

    private Set<Long> extraerIdsDonacionesNoCerradas(List<Map<String, Object>> donaciones) {
        Set<Long> ids = new HashSet<>();
        if (donaciones == null) return ids;
        for (Map<String, Object> d : donaciones) {
            if (!(d.get("id") instanceof Number n)) continue;
            String est = d.get("estado") != null ? String.valueOf(d.get("estado")).trim().toUpperCase(Locale.ROOT) : "";
            if (!"ENTREGADA".equals(est) && !"ENTREGA_FALLIDA".equals(est) && !"VENCIDA".equals(est)) {
                ids.add(n.longValue());
            }
        }
        return ids;
    }

    private Set<Long> extraerIdsDonacionesCerradas(List<Map<String, Object>> donaciones) {
        Set<Long> ids = new HashSet<>();
        if (donaciones == null) return ids;
        for (Map<String, Object> d : donaciones) {
            if (!(d.get("id") instanceof Number n)) continue;
            String est = d.get("estado") != null ? String.valueOf(d.get("estado")).trim().toUpperCase(Locale.ROOT) : "";
            if ("ENTREGADA".equals(est) || "ENTREGA_FALLIDA".equals(est) || "VENCIDA".equals(est)) {
                ids.add(n.longValue());
            }
        }
        return ids;
    }

    private void registrarCamionDeRuta(Map<String, Object> ruta, Set<String> patentes, Set<String> ids) {
        if (ruta.get("patenteCamion") != null) {
            String pat = String.valueOf(ruta.get("patenteCamion")).trim().toUpperCase(Locale.ROOT);
            if (!pat.isBlank()) patentes.add(pat);
        }
        if (ruta.get("idCamion") != null) {
            String id = String.valueOf(ruta.get("idCamion")).trim();
            if (!id.isBlank()) ids.add(id);
        }
    }

    private List<Map<String, Object>> filtrarFlotaPorIdentificadores(Set<String> patentes, Set<String> ids) {
        List<Map<String, Object>> fuente = apiClient.obtenerFlotaEnVivo();
        if (fuente == null || fuente.isEmpty()) {
            fuente = apiClient.listarCamiones();
        }
        if (fuente == null || fuente.isEmpty()) {
            return Collections.emptyList();
        }
        return fuente.stream()
                .filter(c -> {
                    String pat = c.get("patente") != null ? String.valueOf(c.get("patente")).trim().toUpperCase(Locale.ROOT) : "";
                    String idCam = c.get("idCamion") != null ? String.valueOf(c.get("idCamion")).trim()
                            : (c.get("id") != null ? String.valueOf(c.get("id")).trim() : "");
                    return (!pat.isBlank() && patentes.contains(pat)) || (!idCam.isBlank() && ids.contains(idCam));
                })
                .toList();
    }
}
