package com.donatrack.frontend.controller;

import com.donatrack.common.enums.PeriodoNecesidad;
import com.donatrack.frontend.security.AuthInterceptor;
import com.donatrack.frontend.security.UserSession;
import com.donatrack.frontend.service.ApiClientService;
import com.donatrack.frontend.service.TrackingVisibilityService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Collections;
import java.util.List;
import java.util.Map;

@Controller
@RequestMapping("/beneficiaria")
public class BeneficiariaWebController {

    private final ApiClientService apiClient;
    private final TrackingVisibilityService trackingVisibilityService;

    public BeneficiariaWebController(ApiClientService apiClient,
                                     TrackingVisibilityService trackingVisibilityService) {
        this.apiClient = apiClient;
        this.trackingVisibilityService = trackingVisibilityService;
    }

    private Long resolveEntidadId(HttpSession session, Long paramEntidadId) {
        if (session != null) {
            UserSession userSession = (UserSession) session.getAttribute(AuthInterceptor.SESSION_USER_KEY);
            if (userSession != null) {
                // Si es administrador, permitirle gestionar y visualizar cualquier entidad
                if (userSession.isAdmin()) {
                    return paramEntidadId != null ? paramEntidadId : 1L;
                }
                if (userSession.getEntidadId() != null) {
                    return userSession.getEntidadId();
                }
            }
        }
        return paramEntidadId != null ? paramEntidadId : 1L;
    }

    /**
     * Construye el mapa de estados logísticos de paradas/entregas por donación,
     * sincronizando tanto desde Hoja de Ruta como desde Documentos de Entrega en MongoDB.
     * Soporta claves Long, Integer y String para garantizar interoperabilidad 100% con Thymeleaf.
     */
    private Map<Object, String> construirMapaEstadoParadas() {
        Map<Object, String> mapa = new java.util.HashMap<>();

        // 1. Sincronizar desde Hoja de Ruta (MongoDB)
        List<Map<String, Object>> rutas = apiClient.listarRutas();
        if (rutas != null) {
            for (Map<String, Object> r : rutas) {
                if (r.get("paradas") instanceof List<?> paradasList) {
                    for (Object pObj : paradasList) {
                        if (pObj instanceof Map<?, ?> pMap && pMap.get("idDonacion") instanceof Number donNum) {
                            String estParada = pMap.get("estadoParada") != null ? String.valueOf(pMap.get("estadoParada")) : "PENDIENTE";
                            long dId = donNum.longValue();
                            mapa.put(dId, estParada);
                            mapa.put((int) dId, estParada);
                            mapa.put(String.valueOf(dId), estParada);
                        }
                    }
                }
            }
        }

        // 2. Sincronizar directamente desde Entregas (MongoDB) para máxima resiliencia
        List<Map<String, Object>> entregas = apiClient.listarEntregas();
        if (entregas != null) {
            for (Map<String, Object> ent : entregas) {
                if (ent.get("idDonacion") instanceof Number donNum) {
                    long dId = donNum.longValue();
                    String etapaOp = ent.get("etapaOperativa") != null ? String.valueOf(ent.get("etapaOperativa")) : null;
                    String estEnt = ent.get("estado") != null ? String.valueOf(ent.get("estado")) : null;
                    if ("EN_PUERTA_SEDE".equals(etapaOp)) {
                        mapa.put(dId, "EN_PUERTA_SEDE");
                        mapa.put((int) dId, "EN_PUERTA_SEDE");
                        mapa.put(String.valueOf(dId), "EN_PUERTA_SEDE");
                    } else if ("ENTREGADA".equals(estEnt)) {
                        mapa.put(dId, "ENTREGADA");
                        mapa.put((int) dId, "ENTREGADA");
                        mapa.put(String.valueOf(dId), "ENTREGADA");
                    } else if ("NO_RECIBIDA".equals(estEnt)) {
                        mapa.put(dId, "FALLIDA");
                        mapa.put((int) dId, "FALLIDA");
                        mapa.put(String.valueOf(dId), "FALLIDA");
                    }
                }
            }
        }
        return mapa;
    }

    @GetMapping
    public String dashboard(Model model,
                            @RequestParam(value = "entidadId", required = false) Long entidadId,
                            HttpSession session) {
        Long resolvedId = resolveEntidadId(session, entidadId);
        List<Map<String, Object>> entidades = apiClient.listarEntidades();
        List<Map<String, Object>> todas = apiClient.listarDonaciones(null);

        // Donaciones asignadas a esta entidad
        List<Map<String, Object>> donacionesAsignadas = todas.stream()
                .filter(d -> {
                    Object ent = d.get("entidadAsignada");
                    if (ent instanceof Map<?, ?> m) {
                        Object idVal = m.get("id");
                        return idVal != null && resolvedId.equals(((Number) idVal).longValue());
                    }
                    return false;
                })
                .toList();

        Map<Object, String> estadoParadaPorDonacion = construirMapaEstadoParadas();

        List<Map<String, Object>> donacionesEnPuerta = donacionesAsignadas.stream()
                .filter(d -> {
                    if ("ENTREGADA".equals(d.get("estado"))) return false;
                    Object idObj = d.get("id");
                    if (idObj != null) {
                        return "EN_PUERTA_SEDE".equals(estadoParadaPorDonacion.get(idObj));
                    }
                    return false;
                })
                .toList();

        String nombreEntidad = entidades.stream()
                .filter(e -> {
                    Object idVal = e.get("id");
                    return idVal != null && resolvedId.equals(((Number) idVal).longValue());
                })
                .map(e -> String.valueOf(e.get("razonSocial")))
                .findFirst().orElse("Mi Entidad Beneficiaria");

        model.addAttribute("entidadId", resolvedId);
        model.addAttribute("nombreEntidad", nombreEntidad);
        model.addAttribute("entidades", entidades);
        model.addAttribute("donacionesAsignadas", donacionesAsignadas);
        model.addAttribute("estadoParadaPorDonacion", estadoParadaPorDonacion);
        model.addAttribute("donacionesEnPuerta", donacionesEnPuerta);

        return "beneficiaria/dashboard";
    }

    @GetMapping("/notificaciones")
    public String notificaciones(Model model,
                                 @RequestParam(value = "entidadId", required = false) Long entidadId,
                                 HttpSession session) {
        Long resolvedId = resolveEntidadId(session, entidadId);
        List<Map<String, Object>> entidades = apiClient.listarEntidades();
        String emailEntidad = entidades.stream()
                .filter(e -> {
                    Object idVal = e.get("id");
                    return idVal != null && resolvedId.equals(((Number) idVal).longValue());
                })
                .map(e -> {
                    if (e.get("emailPrincipal") != null && !String.valueOf(e.get("emailPrincipal")).isBlank()) {
                        return String.valueOf(e.get("emailPrincipal"));
                    }
                    if (e.get("emailsRepresentantes") instanceof List<?> list && !list.isEmpty()) {
                        return String.valueOf(list.get(0));
                    }
                    return "";
                })
                .findFirst().orElse("");

        List<Map<String, Object>> notificaciones = (!emailEntidad.isBlank())
                ? apiClient.listarNotificaciones(emailEntidad)
                : Collections.emptyList();
        List<Map<String, Object>> listaFinal = notificaciones != null ? notificaciones : Collections.emptyList();
        long noLeidasEnLista = listaFinal.stream()
                .filter(n -> !Boolean.TRUE.equals(n.get("leida")))
                .count();

        String canalPreferidoActual = "EMAIL";
        String contactoPreferidoActual = emailEntidad != null ? emailEntidad : "";
        Map<String, Object> entidadActualNotif = entidades.stream()
                .filter(e -> e.get("id") != null && resolvedId.equals(((Number) e.get("id")).longValue()))
                .findFirst().orElse(Collections.emptyMap());
        if (entidadActualNotif.get("canalNotificacionPreferido") != null) {
            canalPreferidoActual = String.valueOf(entidadActualNotif.get("canalNotificacionPreferido"));
        }
        if (entidadActualNotif.get("contactoPreferido") != null && !String.valueOf(entidadActualNotif.get("contactoPreferido")).isBlank()) {
            contactoPreferidoActual = String.valueOf(entidadActualNotif.get("contactoPreferido"));
        } else if (!"EMAIL".equalsIgnoreCase(canalPreferidoActual) && entidadActualNotif.get("telefono") != null) {
            contactoPreferidoActual = String.valueOf(entidadActualNotif.get("telefono"));
        }

        model.addAttribute("entidadId", resolvedId);
        model.addAttribute("entidades", entidades);
        model.addAttribute("notificaciones", listaFinal);
        model.addAttribute("emailEntidad", emailEntidad);
        model.addAttribute("canalPreferidoActual", canalPreferidoActual);
        model.addAttribute("contactoPreferidoActual", contactoPreferidoActual);
        model.addAttribute("notificacionesNoLeidasVista", noLeidasEnLista);
        if (noLeidasEnLista > 0) {
            model.addAttribute("notificacionesNoLeidasCount", noLeidasEnLista);
        }
        return "beneficiaria/notificaciones";
    }

    @PostMapping("/notificaciones/canal-preferido")
    public String actualizarCanalPreferido(@RequestParam("canal") String canal,
                                           @RequestParam(value = "contacto", required = false) String contacto,
                                           @RequestParam(value = "entidadId", required = false) Long entidadId,
                                           HttpSession session,
                                           RedirectAttributes redirectAttrs) {
        Long resolvedId = resolveEntidadId(session, entidadId);
        String canalNorm = (canal != null && !canal.isBlank()) ? canal.trim().toUpperCase() : "EMAIL";
        if (!List.of("EMAIL", "SMS", "WHATSAPP").contains(canalNorm)) {
            redirectAttrs.addFlashAttribute("mensajeError", "Canal de notificación inválido. Elegí Email, SMS o WhatsApp.");
            return "redirect:/beneficiaria/notificaciones" + (entidadId != null ? "?entidadId=" + entidadId : "");
        }
        if (("SMS".equals(canalNorm) || "WHATSAPP".equals(canalNorm)) && (contacto == null || contacto.isBlank())) {
            redirectAttrs.addFlashAttribute("mensajeError", "Para recibir notificaciones por " + canalNorm + " debés indicar un número de teléfono.");
            return "redirect:/beneficiaria/notificaciones" + (entidadId != null ? "?entidadId=" + entidadId : "");
        }
        boolean ok = apiClient.actualizarContactoPreferidoEntidad(resolvedId, canalNorm, contacto);
        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito", "Canal preferido de notificaciones de la entidad actualizado a " + canalNorm + ".");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo actualizar el canal de notificaciones de la entidad.");
        }
        return "redirect:/beneficiaria/notificaciones" + (entidadId != null ? "?entidadId=" + entidadId : "");
    }

    @PostMapping("/notificaciones/{id}/leer")
    public String marcarNotificacionLeida(@PathVariable("id") Long id,
                                          @RequestParam(value = "entidadId", required = false) Long entidadId,
                                          RedirectAttributes redirectAttrs) {
        apiClient.marcarNotificacionLeida(id);
        redirectAttrs.addFlashAttribute("mensajeExito", "Notificación marcada como leída.");
        return "redirect:/beneficiaria/notificaciones" + (entidadId != null ? "?entidadId=" + entidadId : "");
    }

    @PostMapping("/notificaciones/leer-todas")
    public String marcarTodasNotificacionesLeidas(@RequestParam(value = "destinatario", required = false) String destinatario,
                                                  @RequestParam(value = "entidadId", required = false) Long entidadId,
                                                  HttpSession session,
                                                  RedirectAttributes redirectAttrs) {
        String email = null;
        UserSession userSession = session != null ? (UserSession) session.getAttribute(AuthInterceptor.SESSION_USER_KEY) : null;
        if (userSession != null && !userSession.isAdmin()) {
            // Prevención de IDOR: la entidad solo puede marcar sus propias notificaciones
            email = userSession.getEmail();
        } else {
            email = (destinatario != null && !destinatario.isBlank()) ? destinatario : (userSession != null ? userSession.getEmail() : null);
        }
        if (email != null && !email.isBlank()) {
            apiClient.marcarTodasNotificacionesLeidas(email);
        }
        redirectAttrs.addFlashAttribute("mensajeExito", "Todas las notificaciones de la entidad han sido marcadas como leídas.");
        return "redirect:/beneficiaria/notificaciones" + (entidadId != null ? "?entidadId=" + entidadId : "");
    }

    @GetMapping("/necesidades")
    @SuppressWarnings("unchecked")
    public String necesidadesForm(Model model,
                                  @RequestParam(value = "entidadId", required = false) Long entidadId,
                                  HttpSession session) {
        Long resolvedId = resolveEntidadId(session, entidadId);
        List<Map<String, Object>> entidades = apiClient.listarEntidades();
        Map<String, Object> entidadActual = entidades.stream()
                .filter(e -> {
                    Object idVal = e.get("id");
                    return idVal != null && resolvedId.equals(((Number) idVal).longValue());
                })
                .findFirst().orElse(Collections.emptyMap());

        String nombreEntidad = entidadActual.get("razonSocial") != null
                ? String.valueOf(entidadActual.get("razonSocial"))
                : "Mi Entidad Beneficiaria";

        List<Map<String, Object>> necesidades = apiClient.listarNecesidadesEntidad(resolvedId);
        if ((necesidades == null || necesidades.isEmpty()) && entidadActual.get("necesidades") instanceof List<?> list) {
            necesidades = (List<Map<String, Object>>) list;
        }

        List<String> subcategoriasSugeridas = List.of(
                "fideos", "arroz", "leche", "harina", "aceite", "azucar", "lentejas",
                "polenta", "yerba", "puré de tomate", "frazadas", "camperas", "calzado",
                "pañales", "lavandina", "jabon", "cuadernos", "utiles escolares", "colchones"
        );

        model.addAttribute("entidadId", resolvedId);
        model.addAttribute("nombreEntidad", nombreEntidad);
        model.addAttribute("entidades", entidades);
        model.addAttribute("necesidades", necesidades != null ? necesidades : Collections.emptyList());
        model.addAttribute("periodosPermitidos", PeriodoNecesidad.values());
        model.addAttribute("subcategoriasSugeridas", subcategoriasSugeridas);
        return "beneficiaria/necesidades";
    }

    @PostMapping("/necesidades")
    public String registrarNecesidad(@RequestParam(value = "entidadId", required = false) Long entidadId,
                                     @RequestParam("subcategoria") String subcategoria,
                                     @RequestParam("descripcion") String descripcion,
                                     @RequestParam("tipo") String tipo,
                                     @RequestParam("cantidadSolicitada") double cantidadSolicitada,
                                     @RequestParam("unidadMedida") String unidadMedida,
                                     @RequestParam(value = "periodo", required = false) String periodo,
                                     @RequestParam(value = "redirectTo", required = false) String redirectTo,
                                     HttpSession session,
                                     RedirectAttributes redirectAttrs) {
        Long resolvedId = resolveEntidadId(session, entidadId);
        String targetRedirect = (redirectTo != null && !redirectTo.isBlank()) ? redirectTo : "/beneficiaria";

        String periodoNormalizado = "";
        if ("RECURRENTE".equalsIgnoreCase(tipo)) {
            if (periodo == null || periodo.isBlank()) {
                redirectAttrs.addFlashAttribute("mensajeError",
                        "Para necesidades de tipo RECURRENTE es obligatorio seleccionar una periodicidad válida.");
                return "redirect:/beneficiaria/necesidades";
            }
            try {
                periodoNormalizado = PeriodoNecesidad.fromString(periodo).name();
            } catch (IllegalArgumentException e) {
                redirectAttrs.addFlashAttribute("mensajeError", e.getMessage());
                return "redirect:/beneficiaria/necesidades";
            }
        }

        Map<String, Object> body = Map.of(
                "subcategoria", subcategoria != null ? subcategoria.trim() : "",
                "descripcion", descripcion != null ? descripcion.trim() : "",
                "tipo", tipo,
                "cantidadSolicitada", cantidadSolicitada,
                "unidadMedida", unidadMedida,
                "periodo", periodoNormalizado
        );

        boolean ok = apiClient.crearNecesidad(resolvedId, body);
        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito",
                    "¡Necesidad material de " + cantidadSolicitada + " " + unidadMedida + " de " + subcategoria +
                            " (" + tipo + (periodoNormalizado.isEmpty() ? "" : " - " + periodoNormalizado) +
                            ") registrada correctamente! Ha sido ingresada para el algoritmo de Matchmaking.");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo registrar la necesidad. Verifique que la entidad se encuentre activa y los datos sean válidos.");
        }

        return "redirect:" + targetRedirect;
    }

    @PostMapping("/necesidades/{id}/editar")
    public String editarNecesidad(@PathVariable("id") Long id,
                                  @RequestParam(value = "entidadId", required = false) Long entidadId,
                                  @RequestParam(value = "subcategoria", required = false) String subcategoria,
                                  @RequestParam(value = "descripcion", required = false) String descripcion,
                                  @RequestParam(value = "tipo", defaultValue = "EXTRAORDINARIA") String tipo,
                                  @RequestParam(value = "cantidadSolicitada", defaultValue = "10.0") double cantidadSolicitada,
                                  @RequestParam(value = "unidadMedida", defaultValue = "kg") String unidadMedida,
                                  @RequestParam(value = "periodo", required = false) String periodo,
                                  HttpSession session,
                                  RedirectAttributes redirectAttrs) {
        Long resolvedId = resolveEntidadId(session, entidadId);

        String periodoNormalizado = "";
        if ("RECURRENTE".equalsIgnoreCase(tipo)) {
            if (periodo == null || periodo.isBlank()) {
                redirectAttrs.addFlashAttribute("mensajeError",
                        "No se pudo actualizar la necesidad #" + id + ": Para tipo RECURRENTE debe elegir una periodicidad del menú.");
                return "redirect:/beneficiaria/necesidades";
            }
            try {
                periodoNormalizado = PeriodoNecesidad.fromString(periodo).name();
            } catch (IllegalArgumentException e) {
                redirectAttrs.addFlashAttribute("mensajeError", e.getMessage());
                return "redirect:/beneficiaria/necesidades";
            }
        }

        Map<String, Object> body = new java.util.HashMap<>();
        if (subcategoria != null && !subcategoria.isBlank()) body.put("subcategoria", subcategoria.trim());
        if (descripcion != null && !descripcion.isBlank()) body.put("descripcion", descripcion.trim());
        body.put("tipo", tipo);
        body.put("cantidadSolicitada", cantidadSolicitada);
        body.put("unidadMedida", unidadMedida);
        body.put("periodo", periodoNormalizado);

        boolean ok = apiClient.actualizarNecesidad(id, body) || apiClient.actualizarNecesidad(resolvedId, id, body);
        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito",
                    "Necesidad #" + id + " actualizada correctamente (" + cantidadSolicitada + " " + unidadMedida +
                            (subcategoria != null && !subcategoria.isBlank() ? " de " + subcategoria : "") + ").");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError",
                    "No se pudo actualizar la necesidad #" + id + ". Recuerde que la nueva cantidad solicitada no puede ser menor a la cantidad ya cubierta por donaciones.");
        }
        return "redirect:/beneficiaria/necesidades";
    }

    @PostMapping("/necesidades/{id}/eliminar")
    public String eliminarNecesidad(@PathVariable("id") Long id,
                                    @RequestParam(value = "entidadId", required = false) Long entidadId,
                                    @RequestParam(value = "motivo", required = false) String motivo,
                                    HttpSession session,
                                    RedirectAttributes redirectAttrs) {
        Long resolvedId = resolveEntidadId(session, entidadId);
        boolean ok;
        if (motivo != null && !motivo.isBlank()) {
            ok = apiClient.eliminarNecesidad(resolvedId, id, motivo) || apiClient.eliminarNecesidad(id) || apiClient.eliminarNecesidad(resolvedId, id);
        } else {
            ok = apiClient.eliminarNecesidad(id) || apiClient.eliminarNecesidad(resolvedId, id);
        }
        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito", "Necesidad #" + id + " eliminada / cerrada formalmente.");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo eliminar la necesidad #" + id + ".");
        }
        return "redirect:/beneficiaria/necesidades";
    }

    @GetMapping("/confirmar")
    public String confirmarForm(Model model,
                                @RequestParam(value = "donacionId", required = false) Long donacionId,
                                @RequestParam(value = "entidadId", required = false) Long entidadId,
                                HttpSession session) {
        Long resolvedId = resolveEntidadId(session, entidadId);
        List<Map<String, Object>> entidades = apiClient.listarEntidades();
        List<Map<String, Object>> todas = apiClient.listarDonaciones(null);

        // Donaciones asignadas exclusivamente a esta entidad que aún no están entregadas
        List<Map<String, Object>> donacionesConfirmables = todas.stream()
                .filter(d -> {
                    if ("ENTREGADA".equals(d.get("estado"))) return false;
                    Object ent = d.get("entidadAsignada");
                    if (ent instanceof Map<?, ?> m) {
                        Object idVal = m.get("id");
                        return idVal != null && resolvedId.equals(((Number) idVal).longValue());
                    }
                    return false;
                })
                .toList();

        Map<Object, String> estadoParadaPorDonacion = construirMapaEstadoParadas();
        List<Map<String, Object>> rutas = apiClient.listarRutas();

        // Si no se pasó donacionId, auto-seleccionar donación que ya esté en puerta (o la única confirmable)
        if (donacionId == null && !donacionesConfirmables.isEmpty()) {
            for (Map<String, Object> d : donacionesConfirmables) {
                Object idObj = d.get("id");
                if (idObj != null && "EN_PUERTA_SEDE".equals(estadoParadaPorDonacion.get(idObj))) {
                    donacionId = ((Number) idObj).longValue();
                    break;
                }
            }
            if (donacionId == null && donacionesConfirmables.size() == 1) {
                Object idObj = donacionesConfirmables.get(0).get("id");
                if (idObj instanceof Number n) {
                    donacionId = n.longValue();
                }
            }
        }

        model.addAttribute("entidadId", resolvedId);
        model.addAttribute("entidades", entidades);
        model.addAttribute("donacionesConfirmables", donacionesConfirmables);
        model.addAttribute("donacionIdSeleccionada", donacionId);
        model.addAttribute("rutas", rutas);
        model.addAttribute("estadoParadaPorDonacion", estadoParadaPorDonacion);

        return "beneficiaria/confirmar";
    }

    @PostMapping("/confirmar")
    public String confirmarRecepcion(@RequestParam(value = "donacionId", required = false) Long donacionId,
                                     @RequestParam(value = "entidadId", required = false) Long entidadId,
                                     @RequestParam(value = "idEntrega", required = false) String idEntrega,
                                     @RequestParam(value = "fotoUrl", required = false) String fotoUrl,
                                     @RequestParam(value = "fotoFile", required = false) org.springframework.web.multipart.MultipartFile fotoFile,
                                     @RequestParam(value = "observaciones", required = false) String observaciones,
                                     @RequestParam(value = "receptorNombre", required = false) String receptorNombre,
                                     @RequestParam(value = "receptorDni", required = false) String receptorDni,
                                     HttpSession session,
                                     RedirectAttributes redirectAttrs) {
        Long resolvedId = resolveEntidadId(session, entidadId);
        UserSession userSession = session != null ? (UserSession) session.getAttribute(AuthInterceptor.SESSION_USER_KEY) : null;

        if (donacionId != null) {
            Map<String, Object> donacion = apiClient.obtenerDonacion(donacionId);
            if (donacion != null && !donacion.isEmpty() && donacion.get("entidadAsignada") instanceof Map<?, ?> entMap) {
                Object idVal = entMap.get("id");
                if (idVal instanceof Number entNum && (userSession == null || !userSession.isAdmin())) {
                    if (!resolvedId.equals(entNum.longValue())) {
                        redirectAttrs.addFlashAttribute("mensajeError", "No tiene permisos para operar sobre una donación asignada a otra entidad.");
                        return "redirect:/beneficiaria" + (entidadId != null ? "?entidadId=" + entidadId : "");
                    }
                }
            }
        }

        String urlImagenFinal = fotoUrl;
        if (fotoFile != null && !fotoFile.isEmpty()) {
            String urlSubida = apiClient.subirImagenDonacion(fotoFile);
            if (urlSubida != null) {
                urlImagenFinal = urlSubida;
            }
        }

        if (urlImagenFinal == null || urlImagenFinal.isBlank()) {
            urlImagenFinal = "https://images.unsplash.com/photo-1593113598332-cd288d649433?auto=format&fit=crop&w=600&q=80";
        }

        boolean ok = false;
        if (donacionId != null) {
            if ((receptorNombre != null && !receptorNombre.isBlank()) || (receptorDni != null && !receptorDni.isBlank())) {
                ok = apiClient.confirmarEntregaPorDonacion(donacionId, urlImagenFinal, observaciones, receptorNombre, receptorDni, resolvedId);
            }
            if (!ok) {
                ok = apiClient.confirmarEntregaPorDonacion(donacionId, urlImagenFinal, observaciones, null, null, resolvedId);
            }
            if (!ok && idEntrega != null && !idEntrega.isBlank()) {
                ok = apiClient.confirmarEntrega(idEntrega, List.of(urlImagenFinal));
            }
            if (!ok && userSession != null && userSession.isAdmin()) {
                ok = apiClient.entregarDonacion(donacionId, urlImagenFinal);
            }
        } else if (idEntrega != null && !idEntrega.isBlank()) {
            ok = apiClient.confirmarEntrega(idEntrega, List.of(urlImagenFinal));
        }

        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito",
                    "¡Recepción confirmada con éxito! La donación ha sido registrada como ENTREGADA. " +
                            "Se emitió el comprobante de trazabilidad y la fotografía ya es visible públicamente en DonaTrack.");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError",
                    "No se pudo confirmar la recepción. Verifique que el camión haya notificado su arribo en la puerta de su sede ('En Puerta') y que los datos sean correctos.");
        }

        return "redirect:/beneficiaria" + (entidadId != null ? "?entidadId=" + entidadId : "");
    }

    @GetMapping("/tracking")
    public String tracking(Model model,
                           @RequestParam(value = "entidadId", required = false) Long entidadId,
                           @RequestParam(value = "donacionId", required = false) Long donacionId,
                           HttpSession session) {
        Long resolvedId = resolveEntidadId(session, entidadId);
        List<Map<String, Object>> entidades = apiClient.listarEntidades();
        List<Map<String, Object>> todas = apiClient.listarDonaciones(null);
        Map<Object, String> estadoParadaPorDonacion = construirMapaEstadoParadas();

        Map<String, Object> entidadActual = entidades.stream()
                .filter(e -> {
                    Object idVal = e.get("id");
                    return idVal != null && resolvedId.equals(((Number) idVal).longValue());
                })
                .findFirst().orElse(Collections.emptyMap());

        List<Map<String, Object>> misDonaciones = todas.stream()
                .filter(d -> {
                    Object ent = d.get("entidadAsignada");
                    if (ent instanceof Map<?, ?> m) {
                        Object idVal = m.get("id");
                        return idVal != null && resolvedId.equals(((Number) idVal).longValue());
                    }
                    return false;
                })
                .toList();

        // Visibilidad estricta: la entidad solo ve camiones con ruta EN_CURSO que llevan una donación hacia su sede
        List<Map<String, Object>> flotaEnCamino = trackingVisibilityService.flotaVisibleParaEntidad(resolvedId, misDonaciones);

        model.addAttribute("entidadId", resolvedId);
        model.addAttribute("entidadActual", entidadActual);
        model.addAttribute("entidades", entidades);
        model.addAttribute("misDonaciones", misDonaciones);
        model.addAttribute("donacionIdSeleccionada", donacionId);
        model.addAttribute("flotaEnVivo", flotaEnCamino);
        model.addAttribute("estadoParadaPorDonacion", estadoParadaPorDonacion);
        return "beneficiaria/tracking";
    }

    @PostMapping("/fallida")
    public String registrarEntregaFallida(@RequestParam(value = "donacionId", required = false) Long donacionId,
                                          @RequestParam(value = "entidadId", required = false) Long entidadId,
                                          @RequestParam(value = "idEntrega", required = false) String idEntrega,
                                          @RequestParam("motivo") String motivo,
                                          @RequestParam(value = "replanificable", defaultValue = "true") boolean replanificable,
                                          HttpSession session,
                                          RedirectAttributes redirectAttrs) {
        Long resolvedId = resolveEntidadId(session, entidadId);
        UserSession userSession = session != null ? (UserSession) session.getAttribute(AuthInterceptor.SESSION_USER_KEY) : null;

        if (donacionId != null) {
            Map<String, Object> donacion = apiClient.obtenerDonacion(donacionId);
            if (donacion != null && !donacion.isEmpty() && donacion.get("entidadAsignada") instanceof Map<?, ?> entMap) {
                Object idVal = entMap.get("id");
                if (idVal instanceof Number entNum && (userSession == null || !userSession.isAdmin())) {
                    if (!resolvedId.equals(entNum.longValue())) {
                        redirectAttrs.addFlashAttribute("mensajeError", "No tiene permisos para operar sobre una donación asignada a otra entidad.");
                        return "redirect:/beneficiaria";
                    }
                }
            }
        }

        boolean ok = false;
        String detalle = "";

        if (donacionId != null) {
            boolean okDon = apiClient.registrarEntregaFallidaPorDonacion(donacionId, motivo, replanificable);
            if (!okDon && idEntrega != null && !idEntrega.isBlank()) {
                okDon = apiClient.registrarEntregaFallida(idEntrega, motivo, replanificable);
            }
            if (!okDon) {
                okDon = apiClient.actualizarEstadoDonacion(donacionId, "ENTREGA_FALLIDA", "Rechazo de entidad: " + motivo);
            }
            if (okDon) {
                ok = true;
                detalle = "Donación DON-" + String.format("%04d", donacionId);
            }
        } else if (idEntrega != null && !idEntrega.isBlank()) {
            boolean okLog = apiClient.registrarEntregaFallida(idEntrega, motivo, replanificable);
            if (okLog) {
                ok = true;
                detalle = "Lote " + idEntrega;
            }
        }

        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito",
                    "Incidencia registrada formalmente (" + detalle + "): Reportada como ENTREGA FALLIDA / RECHAZADA. " +
                            "El bien queda a disposición del Administrador para su reingreso físico a depósito (CU-45).");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo registrar la entrega fallida. Verifique que seleccionó una donación válida.");
        }
        return "redirect:/beneficiaria";
    }

    @GetMapping("/comprobante/{idEntrega}")
    @ResponseBody
    public Map<String, Object> obtenerComprobante(@PathVariable("idEntrega") String idEntrega) {
        return apiClient.obtenerComprobanteEntrega(idEntrega);
    }

    @GetMapping("/comprobante/donacion/{idDonacion}")
    @ResponseBody
    public Map<String, Object> obtenerComprobantePorDonacion(@PathVariable("idDonacion") Long idDonacion) {
        return apiClient.obtenerComprobanteEntregaPorDonacion(idDonacion);
    }
}
