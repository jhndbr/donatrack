package com.donatrack.frontend.controller;

import com.donatrack.frontend.security.AuthInterceptor;
import com.donatrack.frontend.security.UserSession;
import com.donatrack.frontend.service.ApiClientService;
import com.donatrack.frontend.service.TrackingVisibilityService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Controller
@RequestMapping("/donante")
public class DonanteWebController {

    private final ApiClientService apiClient;
    private final TrackingVisibilityService trackingVisibilityService;

    public DonanteWebController(ApiClientService apiClient,
                                TrackingVisibilityService trackingVisibilityService) {
        this.apiClient = apiClient;
        this.trackingVisibilityService = trackingVisibilityService;
    }

    private Long resolveDonanteId(HttpSession session, Long paramDonanteId) {
        if (session != null) {
            UserSession userSession = (UserSession) session.getAttribute(AuthInterceptor.SESSION_USER_KEY);
            if (userSession != null && userSession.getDonanteId() != null) {
                Long id = userSession.getDonanteId();
                // Verificación de sincronización con el backend
                Map<String, Object> verif = apiClient.obtenerDonante(id);
                if (verif == null && userSession.getEmail() != null) {
                    Map<String, Object> sincronizado = apiClient.buscarDonantePorEmail(userSession.getEmail());
                    if (sincronizado != null && sincronizado.get("id") instanceof Number num) {
                        Long nuevoId = num.longValue();
                        userSession.setDonanteId(nuevoId);
                        return nuevoId;
                    }
                }
                return id;
            }
        }
        return paramDonanteId != null ? paramDonanteId : 1L;
    }

    @GetMapping
    public String dashboard(Model model,
                            @RequestParam(value = "donanteId", required = false) Long donanteId,
                            HttpSession session) {
        Long resolvedId = resolveDonanteId(session, donanteId);
        List<Map<String, Object>> donaciones = apiClient.listarDonaciones(null, resolvedId);
        Map<String, Object> metricas = apiClient.obtenerMetricasDonante(resolvedId);
        List<Map<String, Object>> insignias = apiClient.listarInsigniasDonante(resolvedId);

        if (metricas == null || metricas.isEmpty() || !metricas.containsKey("totalDonaciones")) {
            metricas = new HashMap<>();
            metricas.put("totalDonaciones", donaciones.size());
            double totalBienes = donaciones.stream()
                    .filter(d -> d.get("cantidad") instanceof Number)
                    .mapToDouble(d -> ((Number) d.get("cantidad")).doubleValue())
                    .sum();
            metricas.put("totalBienesDonados", totalBienes);
            metricas.put("categoria", "COLABORADOR");
        }

        Map<String, Object> donanteInfo = apiClient.obtenerDonante(resolvedId);
        String canalPreferidoActual = "EMAIL";
        if (donanteInfo != null && donanteInfo.get("medioContactoPredeterminado") instanceof Map<?, ?> medioMap && medioMap.get("tipo") != null) {
            canalPreferidoActual = String.valueOf(medioMap.get("tipo"));
        }

        model.addAttribute("donanteId", resolvedId);
        model.addAttribute("donaciones", donaciones);
        model.addAttribute("metricas", metricas);
        model.addAttribute("insignias", insignias);
        model.addAttribute("canalPreferidoActual", canalPreferidoActual);

        return "donante/dashboard";
    }

    @GetMapping("/nueva-donacion")
    public String nuevaDonacionForm(RedirectAttributes redirectAttrs) {
        redirectAttrs.addFlashAttribute("mensajeInfo",
                "Según el funcionamiento de DonaTrack, las donaciones se registran exclusivamente en el Depósito Central por una persona administradora al momento de recibir los bienes.");
        return "redirect:/donante";
    }

    @PostMapping("/donar")
    public String registrarDonacion(RedirectAttributes redirectAttrs) {
        redirectAttrs.addFlashAttribute("mensajeInfo",
                "Las donaciones no se autogestionan desde el portal del donante. Acercá los bienes al Depósito Central indicando tu correo o DNI para que administración registre la carga a tu nombre.");
        return "redirect:/donante";
    }

    @GetMapping("/donaciones")
    public String donaciones(Model model,
                             @RequestParam(value = "donanteId", required = false) Long donanteId,
                             @RequestParam(value = "estado", required = false) String estado,
                             @RequestParam(value = "categoria", required = false) String categoria,
                             @RequestParam(value = "subcategoria", required = false) String subcategoria,
                             @RequestParam(value = "page", defaultValue = "0") int page,
                             @RequestParam(value = "size", defaultValue = "8") int size,
                             HttpSession session) {
        Long resolvedId = resolveDonanteId(session, donanteId);
        Map<String, Object> pageData = (categoria != null && !categoria.isBlank())
                ? apiClient.listarDonacionesPaginadas(page, size, estado, resolvedId, subcategoria, categoria)
                : apiClient.listarDonacionesPaginadas(page, size, estado, resolvedId, subcategoria);

        List<Map<String, Object>> donaciones;
        int totalPaginas = 1;
        long totalElementos = 0;
        int paginaActual = page;

        if (pageData != null && pageData.containsKey("content")) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> contentList = (List<Map<String, Object>>) pageData.get("content");
            donaciones = contentList;
            totalPaginas = ((Number) pageData.getOrDefault("totalPages", 1)).intValue();
            totalElementos = ((Number) pageData.getOrDefault("totalElements", 0)).longValue();
            paginaActual = ((Number) pageData.getOrDefault("number", page)).intValue();
        } else {
            // Fallback
            List<Map<String, Object>> misDonaciones = apiClient.listarDonaciones(estado, resolvedId);
            if (categoria != null && !categoria.isBlank()) {
                misDonaciones = misDonaciones.stream()
                        .filter(d -> categoria.equalsIgnoreCase((String) d.get("categoria")))
                        .toList();
            }
            if (subcategoria != null && !subcategoria.isBlank()) {
                misDonaciones = misDonaciones.stream()
                        .filter(d -> subcategoria.equalsIgnoreCase((String) d.get("subcategoria")))
                        .toList();
            }
            totalElementos = misDonaciones.size();
            totalPaginas = (int) Math.ceil((double) totalElementos / size);
            if (totalPaginas < 1) totalPaginas = 1;
            int start = Math.min(page * size, misDonaciones.size());
            int end = Math.min(start + size, misDonaciones.size());
            donaciones = misDonaciones.subList(start, end);
        }

        model.addAttribute("donanteId", resolvedId);
        model.addAttribute("donaciones", donaciones);
        model.addAttribute("estadoSeleccionado", estado);
        model.addAttribute("categoriaSeleccionada", categoria);
        model.addAttribute("subcategoriaSeleccionada", subcategoria);
        model.addAttribute("paginaActual", paginaActual);
        model.addAttribute("totalPaginas", totalPaginas);
        model.addAttribute("totalElementos", totalElementos);
        model.addAttribute("size", size);

        return "donante/donaciones";
    }

    @GetMapping("/incentivos")
    public String incentivos(Model model,
                             @RequestParam(value = "donanteId", required = false) Long donanteId,
                             HttpSession session) {
        Long resolvedId = resolveDonanteId(session, donanteId);
        Map<String, Object> metricas = apiClient.obtenerMetricasDonante(resolvedId);
        if (metricas == null) {
            metricas = Collections.emptyMap();
        }
        Map<String, Object> analitica = apiClient.obtenerAnaliticaDonante(resolvedId);
        if (analitica == null || analitica.isEmpty()) {
            analitica = new HashMap<>();
            analitica.put("organizacionesAyudadas", metricas.getOrDefault("organizacionesAyudadas", 0));
            analitica.put("posicionRanking", metricas.getOrDefault("posicionRanking", 0));
            analitica.put("misionesMesActual", metricas.getOrDefault("misionesCompletadas", 0));
            analitica.put("misionesMesAnterior", 0);
            analitica.put("evolucionMensual", Collections.emptyList());
        }
        List<Map<String, Object>> misionesProgreso = apiClient.listarMisionesDonante(resolvedId);
        List<Map<String, Object>> insignias = apiClient.listarInsigniasDonante(resolvedId);
        List<Map<String, Object>> ranking = apiClient.obtenerRankingMensual(null, null);

        model.addAttribute("donanteId", resolvedId);
        model.addAttribute("metricas", metricas);
        model.addAttribute("analitica", analitica);
        model.addAttribute("misiones", misionesProgreso);
        model.addAttribute("insignias", insignias);
        model.addAttribute("ranking", ranking);

        return "donante/incentivos";
    }

    @GetMapping("/tracking")
    public String tracking(Model model,
                           @RequestParam(value = "donanteId", required = false) Long donanteId,
                           @RequestParam(value = "donacionId", required = false) Long donacionId,
                           HttpSession session) {
        Long resolvedId = resolveDonanteId(session, donanteId);
        List<Map<String, Object>> misDonaciones = apiClient.listarDonaciones(null, resolvedId);

        java.util.Set<Long> misDonacionIds = misDonaciones.stream()
                .filter(d -> d.get("id") instanceof Number)
                .map(d -> ((Number) d.get("id")).longValue())
                .collect(java.util.stream.Collectors.toSet());

        // Visibilidad estricta: el donante solo ve los camiones con ruta EN_CURSO que transportan sus donaciones activas
        List<Map<String, Object>> camionesEnTraslado = trackingVisibilityService.flotaVisibleParaDonante(resolvedId, misDonaciones);
        Map<Long, String> patentePorDonacion = trackingVisibilityService.patentesEnCursoPorDonacion(misDonacionIds);

        model.addAttribute("donanteId", resolvedId);
        model.addAttribute("donacionIdSeleccionada", donacionId);
        model.addAttribute("misDonaciones", misDonaciones);
        model.addAttribute("flotaEnVivo", camionesEnTraslado);
        model.addAttribute("patentePorDonacion", patentePorDonacion);

        return "donante/tracking";
    }

    @GetMapping("/entidades")
    public String entidades(Model model) {
        List<Map<String, Object>> entidades = apiClient.listarEntidades();
        model.addAttribute("entidades", entidades);
        return "donante/entidades";
    }

    @GetMapping("/donaciones/{id}/historial")
    @ResponseBody
    public org.springframework.http.ResponseEntity<List<Map<String, Object>>> obtenerHistorialDonacion(
            @PathVariable("id") Long id,
            HttpSession session) {
        UserSession userSession = session != null ? (UserSession) session.getAttribute(AuthInterceptor.SESSION_USER_KEY) : null;
        if (userSession != null && !userSession.isAdmin() && userSession.getDonanteId() != null) {
            Map<String, Object> donacion = apiClient.obtenerDonacion(id);
            if (donacion != null && !donacion.isEmpty()) {
                Long ownerId = null;
                if (donacion.get("donante") instanceof Map<?, ?> donMap && donMap.get("id") instanceof Number num) {
                    ownerId = num.longValue();
                } else if (donacion.get("donanteId") instanceof Number num) {
                    ownerId = num.longValue();
                }
                if (ownerId != null && !ownerId.equals(userSession.getDonanteId())) {
                    return org.springframework.http.ResponseEntity
                            .status(org.springframework.http.HttpStatus.FORBIDDEN)
                            .body(Collections.emptyList());
                }
            }
        }
        return org.springframework.http.ResponseEntity.ok(apiClient.obtenerHistorialDonacion(id));
    }

    @PostMapping("/insignias/{id}/visibilidad")
    public String alternarVisibilidadInsignia(@PathVariable("id") Long id,
                                             @RequestParam("visible") boolean visible,
                                             HttpSession session,
                                             RedirectAttributes redirectAttrs) {
        Long resolvedId = resolveDonanteId(session, null);
        UserSession userSession = session != null ? (UserSession) session.getAttribute(AuthInterceptor.SESSION_USER_KEY) : null;
        if (userSession == null || !userSession.isAdmin()) {
            List<Map<String, Object>> misInsignias = apiClient.listarInsigniasDonante(resolvedId);
            if (misInsignias != null && !misInsignias.isEmpty()) {
                boolean pertenece = misInsignias.stream()
                        .anyMatch(ins -> ins.get("id") instanceof Number num && id.equals(num.longValue()));
                if (!pertenece) {
                    redirectAttrs.addFlashAttribute("mensajeError", "No tiene permisos para modificar una insignia que no pertenece a su perfil.");
                    return "redirect:/donante/incentivos";
                }
            }
        }
        boolean ok = apiClient.alternarVisibilidadInsignia(id, visible);
        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito", "Visibilidad de la insignia actualizada a: " + (visible ? "PÚBLICA" : "PRIVADA"));
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo actualizar la visibilidad de la insignia.");
        }
        return "redirect:/donante/incentivos";
    }

    @GetMapping("/notificaciones")
    public String notificaciones(Model model,
                                 @RequestParam(value = "donanteId", required = false) Long donanteId,
                                 HttpSession session) {
        Long resolvedId = resolveDonanteId(session, donanteId);
        Map<String, Object> donante = apiClient.obtenerDonante(resolvedId);
        String emailDonante = "";
        if (donante != null && donante.get("emailPrincipal") != null) {
            emailDonante = String.valueOf(donante.get("emailPrincipal"));
        } else if (session != null) {
            UserSession userSession = (UserSession) session.getAttribute(AuthInterceptor.SESSION_USER_KEY);
            if (userSession != null && userSession.getEmail() != null) {
                emailDonante = userSession.getEmail();
            }
        }

        List<Map<String, Object>> notificaciones = (emailDonante != null && !emailDonante.isBlank())
                ? apiClient.listarNotificaciones(emailDonante)
                : Collections.emptyList();
        List<Map<String, Object>> listaFinal = notificaciones != null ? notificaciones : Collections.emptyList();
        long noLeidasEnLista = listaFinal.stream()
                .filter(n -> !Boolean.TRUE.equals(n.get("leida")))
                .count();

        String canalPreferidoActual = "EMAIL";
        String contactoPreferidoActual = emailDonante != null ? emailDonante : "";
        if (donante != null && donante.get("medioContactoPredeterminado") instanceof Map<?, ?> medioMap) {
            if (medioMap.get("tipo") != null) {
                canalPreferidoActual = String.valueOf(medioMap.get("tipo"));
            }
            if (medioMap.get("valor") != null) {
                contactoPreferidoActual = String.valueOf(medioMap.get("valor"));
            }
        }

        model.addAttribute("donanteId", resolvedId);
        model.addAttribute("emailDonante", emailDonante);
        model.addAttribute("canalPreferidoActual", canalPreferidoActual);
        model.addAttribute("contactoPreferidoActual", contactoPreferidoActual);
        model.addAttribute("notificaciones", listaFinal);
        model.addAttribute("notificacionesNoLeidasVista", noLeidasEnLista);
        if (noLeidasEnLista > 0) {
            model.addAttribute("notificacionesNoLeidasCount", noLeidasEnLista);
        }
        return "donante/notificaciones";
    }

    @PostMapping("/notificaciones/canal-preferido")
    public String actualizarCanalPreferido(@RequestParam("canal") String canal,
                                           @RequestParam(value = "contacto", required = false) String contacto,
                                           @RequestParam(value = "donanteId", required = false) Long donanteId,
                                           HttpSession session,
                                           RedirectAttributes redirectAttrs) {
        Long resolvedId = resolveDonanteId(session, donanteId);
        String canalNorm = (canal != null && !canal.isBlank()) ? canal.trim().toUpperCase() : "EMAIL";
        if (!List.of("EMAIL", "SMS", "WHATSAPP", "NINGUNO").contains(canalNorm)) {
            redirectAttrs.addFlashAttribute("mensajeError", "Canal de notificación inválido. Elegí Email, SMS, WhatsApp o Solo en portal.");
            return "redirect:/donante/notificaciones" + (donanteId != null ? "?donanteId=" + donanteId : "");
        }
        if (("SMS".equals(canalNorm) || "WHATSAPP".equals(canalNorm)) && (contacto == null || contacto.isBlank())) {
            redirectAttrs.addFlashAttribute("mensajeError", "Para recibir notificaciones por " + canalNorm + " debés indicar un número de teléfono.");
            return "redirect:/donante/notificaciones" + (donanteId != null ? "?donanteId=" + donanteId : "");
        }
        boolean ok = apiClient.actualizarContactoPreferidoDonante(resolvedId, canalNorm, "NINGUNO".equals(canalNorm) ? null : contacto);
        if (ok) {
            String etiqueta = "NINGUNO".equals(canalNorm)
                    ? "Solo en el portal (sin envíos externos por email ni teléfono)"
                    : canalNorm;
            redirectAttrs.addFlashAttribute("mensajeExito", "Preferencia de notificaciones actualizada a: " + etiqueta + ".");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo actualizar tu preferencia de canal de notificaciones.");
        }
        return "redirect:/donante/notificaciones" + (donanteId != null ? "?donanteId=" + donanteId : "");
    }

    @PostMapping("/notificaciones/probar")
    public String enviarNotificacionPruebaDonante(@RequestParam(value = "donanteId", required = false) Long donanteId,
                                                  HttpSession session,
                                                  RedirectAttributes redirectAttrs) {
        Long resolvedId = resolveDonanteId(session, donanteId);
        Map<String, Object> donante = apiClient.obtenerDonante(resolvedId);
        String canal = "EMAIL";
        String destinatario = null;
        if (donante != null && donante.get("medioContactoPredeterminado") instanceof Map<?, ?> medioMap) {
            if (medioMap.get("tipo") != null) canal = String.valueOf(medioMap.get("tipo"));
            if (medioMap.get("valor") != null) destinatario = String.valueOf(medioMap.get("valor"));
        }
        if ((destinatario == null || destinatario.isBlank()) && donante != null && donante.get("emailPrincipal") != null) {
            destinatario = String.valueOf(donante.get("emailPrincipal"));
        }
        if ((destinatario == null || destinatario.isBlank()) && session != null) {
            UserSession us = (UserSession) session.getAttribute(AuthInterceptor.SESSION_USER_KEY);
            if (us != null) destinatario = us.getEmail();
        }
        if ("NINGUNO".equalsIgnoreCase(canal)) {
            redirectAttrs.addFlashAttribute("mensajeExito",
                    "Tu cuenta está configurada en modo 'Solo en el portal'. Cambiá el canal a Email, SMS o WhatsApp si querés recibir envíos externos.");
            return "redirect:/donante/notificaciones" + (donanteId != null ? "?donanteId=" + donanteId : "");
        }
        boolean ok = apiClient.enviarNotificacionPrueba(
                canal,
                destinatario,
                "Prueba de notificaciones DonaTrack",
                "¡Hola! Confirmamos que tus notificaciones de DonaTrack están activas por el canal " + canal + " (" + destinatario + ")."
        );
        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito",
                    "Notificación de prueba enviada por " + canal + " a " + destinatario + ". Si usás Mailpit local, revisá http://localhost:8025.");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo enviar la notificación de prueba en este momento.");
        }
        return "redirect:/donante/notificaciones" + (donanteId != null ? "?donanteId=" + donanteId : "");
    }

    @PostMapping("/incentivos/insignias/{id}/publicar")
    public String publicarInsigniaRedSocial(@PathVariable("id") Long id,
                                            @RequestParam(value = "redSocial", defaultValue = "N8N") String redSocial,
                                            @RequestParam(value = "donanteId", required = false) Long donanteId,
                                            RedirectAttributes redirectAttrs) {
        Map<String, Object> res = apiClient.publicarInsigniaEnRedSocial(id, redSocial);
        if (res != null && !res.isEmpty()) {
            boolean n8nOk = Boolean.TRUE.equals(res.get("webhookN8nEnviado"));
            String estadoN8n = n8nOk
                    ? " (Webhook n8n ejecutado y registrado en http://localhost:5678)."
                    : " (n8n no respondió en este momento; podés verificar que el perfil observability esté activo).";
            redirectAttrs.addFlashAttribute("mensajeExito",
                    "Insignia difundida (" + redSocial + "): " + res.getOrDefault("mensajeDifusion", "¡Publicada!") + estadoN8n);
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo publicar la insignia en " + redSocial + ".");
        }
        return "redirect:/donante/incentivos" + (donanteId != null ? "?donanteId=" + donanteId : "");
    }

    @PostMapping("/notificaciones/{id}/leer")
    public String marcarNotificacionLeida(@PathVariable("id") Long id,
                                          @RequestParam(value = "donanteId", required = false) Long donanteId,
                                          RedirectAttributes redirectAttrs) {
        apiClient.marcarNotificacionLeida(id);
        redirectAttrs.addFlashAttribute("mensajeExito", "Notificación marcada como leída.");
        return "redirect:/donante/notificaciones" + (donanteId != null ? "?donanteId=" + donanteId : "");
    }

    @PostMapping("/notificaciones/leer-todas")
    public String marcarTodasNotificacionesLeidas(@RequestParam(value = "destinatario", required = false) String destinatario,
                                                  @RequestParam(value = "donanteId", required = false) Long donanteId,
                                                  HttpSession session,
                                                  RedirectAttributes redirectAttrs) {
        String email = null;
        UserSession userSession = session != null ? (UserSession) session.getAttribute(AuthInterceptor.SESSION_USER_KEY) : null;
        if (userSession != null && !userSession.isAdmin()) {
            // Prevención de IDOR: un donante solo puede marcar sus propias notificaciones
            email = userSession.getEmail();
        } else {
            email = (destinatario != null && !destinatario.isBlank()) ? destinatario : (userSession != null ? userSession.getEmail() : null);
        }
        if (email != null && !email.isBlank()) {
            apiClient.marcarTodasNotificacionesLeidas(email);
        }
        redirectAttrs.addFlashAttribute("mensajeExito", "Todas tus notificaciones han sido marcadas como leídas.");
        return "redirect:/donante/notificaciones" + (donanteId != null ? "?donanteId=" + donanteId : "");
    }
}
