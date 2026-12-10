package com.donatrack.frontend.controller;

import com.donatrack.frontend.service.ApiClientService;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Map;

@Controller
@RequestMapping("/admin")
public class AdminWebController {

    private final ApiClientService apiClient;
    private final RestTemplate restTemplate;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.donatrack.frontend.security.AuthService authService;

    public AdminWebController(ApiClientService apiClient, RestTemplate restTemplate) {
        this.apiClient = apiClient;
        this.restTemplate = restTemplate;
    }

    @GetMapping
    public String dashboard(Model model) {
        List<Map<String, Object>> donaciones = apiClient.listarDonaciones(null);
        List<Map<String, Object>> camiones = apiClient.listarCamiones();
        List<Map<String, Object>> entidades = apiClient.listarEntidades();
        List<Map<String, Object>> donantes = apiClient.listarDonantes();
        List<Map<String, Object>> flotaEnVivo = apiClient.obtenerFlotaEnVivo();
        List<Map<String, Object>> rutas = apiClient.listarRutas();
        List<Map<String, Object>> rutasActivas = rutas != null ? rutas.stream()
                .filter(r -> "EN_CURSO".equals(r.get("estado")) || "PLANIFICADA".equals(r.get("estado")))
                .toList() : List.of();

        model.addAttribute("totalDonaciones", donaciones.size());
        model.addAttribute("totalCamiones", camiones.size());
        model.addAttribute("totalChoferes", authService != null ? authService.listarChoferes().size() : 0);
        model.addAttribute("totalEntidades", entidades.size());
        model.addAttribute("totalDonantes", donantes.size());
        model.addAttribute("flotaEnVivo", (flotaEnVivo != null && !flotaEnVivo.isEmpty()) ? flotaEnVivo : camiones);
        model.addAttribute("rutasActivas", rutasActivas);
        model.addAttribute("donacionesPendientes", donaciones.stream()
                .filter(d -> "EN_DEPOSITO".equals(d.get("estado")))
                .toList());
        model.addAttribute("donacionesFallidas", donaciones.stream()
                .filter(d -> "ENTREGA_FALLIDA".equals(d.get("estado")))
                .toList());

        return "admin/dashboard";
    }

    @GetMapping("/camiones")
    public String camiones(Model model,
                           @RequestParam(value = "tab", required = false) String tab) {
        List<Map<String, Object>> lista = apiClient.listarCamiones();
        List<Map<String, String>> choferesBase = authService != null ? authService.listarChoferes() : List.of();
        List<Map<String, Object>> choferes = choferesBase.stream().map(ch -> {
            Map<String, Object> item = new java.util.HashMap<>(ch);
            String usuario = ch.get("usuario");
            List<String> patentesAsignadas = lista.stream()
                    .filter(c -> usuario != null && usuario.equalsIgnoreCase(String.valueOf(c.get("choferUsuario"))))
                    .map(c -> String.valueOf(c.get("patente")))
                    .toList();
            item.put("patentesAsignadas", patentesAsignadas);
            return item;
        }).toList();

        long camionesActivos = lista.stream()
                .filter(c -> c.get("activo") == null || Boolean.TRUE.equals(c.get("activo")))
                .count();
        long camionesSinChofer = lista.stream()
                .filter(c -> c.get("choferUsuario") == null || String.valueOf(c.get("choferUsuario")).isBlank())
                .count();
        long choferesSinCamion = choferes.stream()
                .filter(ch -> ch.get("patentesAsignadas") instanceof List<?> pats && pats.isEmpty())
                .count();

        if (!model.containsAttribute("activeTab")) {
            String activeTab = "choferes".equalsIgnoreCase(tab) ? "choferes" : "camiones";
            model.addAttribute("activeTab", activeTab);
        }

        model.addAttribute("camiones", lista);
        model.addAttribute("choferes", choferes);
        model.addAttribute("camionesActivos", camionesActivos);
        model.addAttribute("camionesSinChofer", camionesSinChofer);
        model.addAttribute("choferesSinCamion", choferesSinCamion);
        return "admin/camiones";
    }

    @PostMapping("/choferes")
    public String registrarChoferIndependiente(@RequestParam("choferNombre") String choferNombre,
                                                @RequestParam("choferUsuario") String choferUsuario,
                                                @RequestParam(value = "choferPassword", required = false) String choferPassword,
                                                @RequestParam(value = "camionId", required = false) String camionId,
                                                RedirectAttributes redirectAttrs) {
        String nombreNorm = choferNombre != null ? choferNombre.trim() : "";
        String usuarioNorm = choferUsuario != null ? choferUsuario.trim().toLowerCase() : "";
        redirectAttrs.addFlashAttribute("activeTab", "choferes");
        if (nombreNorm.isBlank() || usuarioNorm.isBlank()) {
            redirectAttrs.addFlashAttribute("mensajeError",
                    "Debe ingresar el nombre completo y el usuario o correo electrónico del chofer.");
            return "redirect:/admin/camiones";
        }

        String passwordFinal = (choferPassword != null && !choferPassword.isBlank())
                ? choferPassword.trim()
                : "chofer123";

        if (authService != null) {
            authService.registrarChofer(usuarioNorm, passwordFinal, nombreNorm);
        }

        String detalleAsignacion = "";
        if (camionId != null && !camionId.isBlank()) {
            List<Map<String, Object>> camiones = apiClient.listarCamiones();
            Map<String, Object> camionEncontrado = camiones.stream()
                    .filter(c -> camionId.equals(String.valueOf(c.get("id"))) || camionId.equalsIgnoreCase(String.valueOf(c.get("patente"))))
                    .findFirst()
                    .orElse(null);
            if (camionEncontrado != null) {
                Map<String, Object> body = new java.util.HashMap<>();
                body.put("patente", camionEncontrado.get("patente"));
                if (camionEncontrado.get("marcaModelo") != null) body.put("marcaModelo", camionEncontrado.get("marcaModelo"));
                body.put("capacidadVolumenM3", camionEncontrado.get("capacidadVolumenM3"));
                body.put("alturaM", camionEncontrado.get("alturaM"));
                body.put("capacidadPesoKg", camionEncontrado.get("capacidadPesoKg"));
                body.put("choferNombre", nombreNorm);
                body.put("choferUsuario", usuarioNorm);
                if (apiClient.actualizarCamion(String.valueOf(camionEncontrado.get("id") != null ? camionEncontrado.get("id") : camionId), body)) {
                    detalleAsignacion = " y asignado al camión " + camionEncontrado.get("patente");
                }
            }
        }

        redirectAttrs.addFlashAttribute("mensajeExito",
                "Chofer " + nombreNorm + " registrado" + detalleAsignacion + ". Credenciales para /login → Usuario: "
                        + usuarioNorm + " | Contraseña: " + passwordFinal);
        redirectAttrs.addFlashAttribute("credencialesCopia", "Usuario: " + usuarioNorm + " | Contraseña: " + passwordFinal);
        return "redirect:/admin/camiones";
    }

    @PostMapping("/choferes/password")
    public String cambiarPasswordChofer(@RequestParam("usuario") String usuario,
                                        @RequestParam("nuevaPassword") String nuevaPassword,
                                        RedirectAttributes redirectAttrs) {
        redirectAttrs.addFlashAttribute("activeTab", "choferes");
        String usuarioNorm = usuario != null ? usuario.trim().toLowerCase() : "";
        String passNorm = nuevaPassword != null ? nuevaPassword.trim() : "";
        if (usuarioNorm.isBlank() || passNorm.isBlank()) {
            redirectAttrs.addFlashAttribute("mensajeError", "Debe indicar un usuario válido y la nueva contraseña.");
            return "redirect:/admin/camiones";
        }
        if (authService != null && authService.existeChofer(usuarioNorm)) {
            String nombreExistente = authService.listarChoferes().stream()
                    .filter(ch -> usuarioNorm.equals(ch.get("usuario")))
                    .map(ch -> ch.get("nombre"))
                    .findFirst()
                    .orElse(null);
            authService.registrarChofer(usuarioNorm, passNorm, nombreExistente);
            redirectAttrs.addFlashAttribute("mensajeExito",
                    "Contraseña actualizada para " + usuarioNorm + ".");
            redirectAttrs.addFlashAttribute("credencialesCopia", "Usuario: " + usuarioNorm + " | Contraseña: " + passNorm);
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se encontró el chofer " + usuarioNorm + ".");
        }
        return "redirect:/admin/camiones";
    }

    @PostMapping("/choferes/eliminar")
    public String eliminarChofer(@RequestParam("usuario") String usuario,
                                 RedirectAttributes redirectAttrs) {
        redirectAttrs.addFlashAttribute("activeTab", "choferes");
        boolean ok = authService != null && authService.eliminarChofer(usuario);
        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito", "Cuenta de chofer " + usuario + " revocada correctamente.");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo revocar la cuenta " + usuario + " (puede ser una cuenta base protegida o inexistente).");
        }
        return "redirect:/admin/camiones";
    }

    @PostMapping("/camiones/{id}/asignar-chofer")
    public String asignarChoferACamion(@PathVariable("id") String id,
                                       @RequestParam("choferUsuario") String choferUsuario,
                                       RedirectAttributes redirectAttrs) {
        redirectAttrs.addFlashAttribute("activeTab", "camiones");
        String usuarioNorm = choferUsuario != null ? choferUsuario.trim().toLowerCase() : "";
        if (usuarioNorm.isBlank()) {
            redirectAttrs.addFlashAttribute("mensajeError", "Seleccione un chofer de la lista para asignar.");
            return "redirect:/admin/camiones";
        }
        List<Map<String, Object>> camiones = apiClient.listarCamiones();
        Map<String, Object> camion = camiones.stream()
                .filter(c -> id.equals(String.valueOf(c.get("id"))) || id.equalsIgnoreCase(String.valueOf(c.get("patente"))))
                .findFirst()
                .orElse(null);
        if (camion == null) {
            redirectAttrs.addFlashAttribute("mensajeError", "No se encontró el camión seleccionado.");
            return "redirect:/admin/camiones";
        }

        String nombreChofer = (authService != null ? authService.listarChoferes() : List.<Map<String, String>>of()).stream()
                .filter(ch -> usuarioNorm.equalsIgnoreCase(ch.get("usuario")))
                .map(ch -> ch.get("nombre"))
                .findFirst()
                .orElse(usuarioNorm);

        Map<String, Object> body = new java.util.HashMap<>();
        body.put("patente", camion.get("patente"));
        if (camion.get("marcaModelo") != null) body.put("marcaModelo", camion.get("marcaModelo"));
        body.put("capacidadVolumenM3", camion.get("capacidadVolumenM3"));
        body.put("alturaM", camion.get("alturaM"));
        body.put("capacidadPesoKg", camion.get("capacidadPesoKg"));
        body.put("choferNombre", nombreChofer);
        body.put("choferUsuario", usuarioNorm);

        String targetId = camion.get("id") != null ? String.valueOf(camion.get("id")) : id;
        if (apiClient.actualizarCamion(targetId, body)) {
            redirectAttrs.addFlashAttribute("mensajeExito",
                    "Chofer " + nombreChofer + " asignado a la unidad " + camion.get("patente") + ".");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError",
                    "No se pudo asignar el chofer al camión " + camion.get("patente") + ".");
        }
        return "redirect:/admin/camiones";
    }

    @PostMapping("/camiones")
    public String registrarCamion(@RequestParam("patente") String patente,
                                  @RequestParam(value = "marcaModelo", required = false) String marcaModelo,
                                  @RequestParam("capacidadVolumenM3") double capacidadVolumenM3,
                                  @RequestParam("alturaM") double alturaM,
                                  @RequestParam("capacidadPesoKg") double capacidadPesoKg,
                                  @RequestParam(value = "choferNombre", required = false) String choferNombre,
                                  @RequestParam(value = "choferUsuario", required = false) String choferUsuario,
                                  @RequestParam(value = "choferPassword", required = false) String choferPassword,
                                  RedirectAttributes redirectAttrs) {
        redirectAttrs.addFlashAttribute("activeTab", "camiones");
        String patenteNorm = patente != null ? patente.trim().toUpperCase().replaceAll("\\s+", "") : "";
        String usuarioNorm = (choferUsuario != null && !choferUsuario.isBlank())
                ? choferUsuario.trim().toLowerCase()
                : null;
        String nombreNorm = (choferNombre != null && !choferNombre.isBlank())
                ? choferNombre.trim()
                : null;

        if (usuarioNorm != null && nombreNorm == null && authService != null) {
            nombreNorm = authService.listarChoferes().stream()
                    .filter(ch -> usuarioNorm.equalsIgnoreCase(ch.get("usuario")))
                    .map(ch -> ch.get("nombre"))
                    .findFirst()
                    .orElse("Chofer " + patenteNorm);
        }

        Map<String, Object> body = new java.util.HashMap<>();
        body.put("patente", patenteNorm);
        if (marcaModelo != null && !marcaModelo.isBlank()) body.put("marcaModelo", marcaModelo.trim());
        body.put("capacidadVolumenM3", capacidadVolumenM3);
        body.put("alturaM", alturaM);
        body.put("capacidadPesoKg", capacidadPesoKg);
        if (nombreNorm != null) body.put("choferNombre", nombreNorm);
        if (usuarioNorm != null) body.put("choferUsuario", usuarioNorm);

        boolean ok = apiClient.registrarCamion(body);
        if (ok) {
            if (usuarioNorm != null && authService != null) {
                boolean choferExistente = authService.existeChofer(usuarioNorm);
                boolean passwordExplicita = choferPassword != null && !choferPassword.isBlank();
                String passwordFinal = passwordExplicita ? choferPassword.trim() : "chofer123";
                if (!choferExistente || passwordExplicita) {
                    authService.registrarChofer(usuarioNorm, passwordFinal, nombreNorm);
                    redirectAttrs.addFlashAttribute("mensajeExito",
                            "Camión " + patenteNorm + " registrado. Cuenta de chofer lista — Usuario: " + usuarioNorm + " | Contraseña: " + passwordFinal);
                    redirectAttrs.addFlashAttribute("credencialesCopia", "Usuario: " + usuarioNorm + " | Contraseña: " + passwordFinal);
                } else {
                    redirectAttrs.addFlashAttribute("mensajeExito",
                            "Camión " + patenteNorm + " registrado y vinculado al chofer " + (nombreNorm != null ? nombreNorm : usuarioNorm) + ".");
                }
            } else {
                redirectAttrs.addFlashAttribute("mensajeExito",
                        "Camión " + patenteNorm + " registrado correctamente. Podés asignarle un chofer desde la tabla cuando quieras.");
            }
        } else {
            redirectAttrs.addFlashAttribute("mensajeError",
                    "No se pudo registrar el camión " + patenteNorm + ". Verifique el formato de patente (6 a 10 caracteres alfanuméricos, ej. AE789XY) o si ya existe.");
        }
        return "redirect:/admin/camiones";
    }

    @PostMapping("/camiones/{id}/baja")
    public String darDeBajaCamion(@PathVariable("id") String id,
                                  @RequestParam(value = "motivo", defaultValue = "Baja técnica de unidad de transporte") String motivo,
                                  RedirectAttributes redirectAttrs) {
        boolean ok = apiClient.darDeBajaCamion(id, motivo);
        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito", "Camión " + id + " dado de baja exitosamente en la flota de logística.");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo dar de baja el camión " + id + ". Verifique si posee rutas activas.");
        }
        return "redirect:/admin/camiones";
    }

    @PostMapping("/camiones/{id}/actualizar")
    public String actualizarCamion(@PathVariable("id") String id,
                                   @RequestParam(value = "patente", required = false) String patente,
                                   @RequestParam(value = "marcaModelo", required = false) String marcaModelo,
                                   @RequestParam(value = "capacidadVolumenM3", required = false) Double capacidadVolumenM3,
                                   @RequestParam(value = "alturaM", required = false) Double alturaM,
                                   @RequestParam(value = "capacidadPesoKg", required = false) Double capacidadPesoKg,
                                   @RequestParam(value = "choferNombre", required = false) String choferNombre,
                                   @RequestParam(value = "choferUsuario", required = false) String choferUsuario,
                                   @RequestParam(value = "choferPassword", required = false) String choferPassword,
                                   @RequestParam(value = "activo", required = false) Boolean activo,
                                   @RequestParam(value = "estado", required = false) String estado,
                                   RedirectAttributes redirectAttrs) {
        Map<String, Object> body = new java.util.HashMap<>();
        String patenteNorm = (patente != null && !patente.isBlank()) ? patente.trim().toUpperCase().replaceAll("\\s+", "") : null;
        String usuarioNorm = (choferUsuario != null && !choferUsuario.isBlank()) ? choferUsuario.trim().toLowerCase() : null;
        String nombreNorm = (choferNombre != null && !choferNombre.isBlank()) ? choferNombre.trim() : null;

        if (patenteNorm != null) body.put("patente", patenteNorm);
        if (marcaModelo != null && !marcaModelo.isBlank()) body.put("marcaModelo", marcaModelo.trim());
        if (capacidadVolumenM3 != null) body.put("capacidadVolumenM3", capacidadVolumenM3);
        if (alturaM != null) body.put("alturaM", alturaM);
        if (capacidadPesoKg != null) body.put("capacidadPesoKg", capacidadPesoKg);
        if (nombreNorm != null) body.put("choferNombre", nombreNorm);
        if (usuarioNorm != null) body.put("choferUsuario", usuarioNorm);
        if (activo != null) body.put("activo", activo);
        if (estado != null && !estado.isBlank()) body.put("estado", estado);

        boolean ok = apiClient.actualizarCamion(id, body);
        if (ok) {
            String detalleCredenciales = "";
            if (authService != null && usuarioNorm != null) {
                boolean tienePasswordNueva = choferPassword != null && !choferPassword.isBlank();
                if (tienePasswordNueva) {
                    authService.registrarChofer(usuarioNorm, choferPassword.trim(), nombreNorm);
                    detalleCredenciales = " Credenciales de chofer actualizadas (" + usuarioNorm + ").";
                } else if (!authService.existeChofer(usuarioNorm)) {
                    authService.registrarChofer(usuarioNorm, "chofer123", nombreNorm);
                    detalleCredenciales = " Cuenta de chofer creada — Usuario: " + usuarioNorm + " | Contraseña: chofer123.";
                }
            }
            String estadoTxt = Boolean.TRUE.equals(activo) ? "reactivado"
                    : (Boolean.FALSE.equals(activo) ? "desactivado" : "actualizado");
            redirectAttrs.addFlashAttribute("mensajeExito",
                    "Camión " + (patenteNorm != null ? patenteNorm : id) + " " + estadoTxt + " exitosamente." + detalleCredenciales);
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo actualizar el camión " + (patenteNorm != null ? patenteNorm : id) + ". Verifique si tiene rutas activas.");
        }
        return "redirect:/admin/camiones";
    }

    @GetMapping("/matchmaking")
    public String matchmaking(Model model, @RequestParam(value = "donacionId", required = false) Long donacionId) {
        List<Map<String, Object>> pendientes = apiClient.listarDonaciones("EN_DEPOSITO");
        List<Map<String, Object>> asignadas = apiClient.listarDonaciones("ASIGNACION_REALIZADA");
        List<Map<String, Object>> entidades = apiClient.listarEntidades();

        model.addAttribute("donacionesPendientes", pendientes);
        model.addAttribute("donacionesAsignadas", asignadas);
        model.addAttribute("entidades", entidades);

        if (donacionId != null) {
            Map<String, Object> evaluacion = apiClient.evaluarMatchmaking(donacionId);
            Map<String, Object> donacionDetalle = apiClient.obtenerDonacion(donacionId);
            model.addAttribute("donacionSeleccionada", donacionId);
            model.addAttribute("donacionDetalle", donacionDetalle);
            model.addAttribute("evaluacion", evaluacion);
        }

        return "admin/matchmaking";
    }

    @PostMapping("/matchmaking/asignar")
    public String asignarDonacion(@RequestParam("donacionId") Long donacionId,
                                  @RequestParam("entidadId") Long entidadId,
                                  @RequestParam(value = "necesidadId", required = false) Long necesidadId,
                                  RedirectAttributes redirectAttrs) {
        boolean ok = (necesidadId != null)
                ? (apiClient.asignarDonacion(donacionId, entidadId, necesidadId) || apiClient.asignarDonacion(donacionId, entidadId))
                : apiClient.asignarDonacion(donacionId, entidadId);
        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito", "¡Donación DON-" + String.format("%04d", donacionId) + " asignada exitosamente a la entidad seleccionada!");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo asignar la donación DON-" + String.format("%04d", donacionId) +
                    ". Es posible que el motor automático ya la haya asignado a otra entidad o no se encuentre en depósito.");
        }
        return "redirect:/admin/matchmaking";
    }

    @PostMapping("/matchmaking/desasignar")
    public String desasignarDonacion(@RequestParam("donacionId") Long donacionId,
                                     @RequestParam(value = "motivo", required = false) String motivo,
                                     RedirectAttributes redirectAttrs) {
        boolean ok = apiClient.desasignarDonacion(donacionId, motivo != null ? motivo : "Reingreso a depósito para reasignación");
        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito", "¡Donación DON-" + String.format("%04d", donacionId) + " desasignada exitosamente y reingresada a depósito!");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo desasignar la donación DON-" + String.format("%04d", donacionId) + ".");
        }
        return "redirect:/admin/matchmaking";
    }

    @GetMapping("/importar-csv")
    public String importarCsvForm() {
        return "admin/importar_csv";
    }

    @PostMapping("/importar-csv")
    public String procesarCsv(@RequestParam("file") MultipartFile file, Model model) {
        try {
            Map<String, Object> resumen = apiClient.importarCsvDonantes(file);
            if (resumen == null) {
                HttpHeaders headers = apiClient.buildAuthHeaders();
                if (headers == null) {
                    headers = new HttpHeaders();
                }
                headers.setContentType(MediaType.MULTIPART_FORM_DATA);

                MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
                body.add("file", file.getResource());

                HttpEntity<MultiValueMap<String, Object>> requestEntity = new HttpEntity<>(body, headers);
                String url = apiClient.getGatewayUrl() + "/api/v1/donantes/importar-csv";
                @SuppressWarnings("unchecked")
                Map<String, Object> fallbackResumen = restTemplate.postForObject(url, requestEntity, Map.class);
                resumen = fallbackResumen;
            }

            model.addAttribute("resumen", resumen);
            model.addAttribute("exito", true);
        } catch (Exception e) {
            model.addAttribute("error", "Error procesando el archivo CSV: " + e.getMessage());
        }
        return "admin/importar_csv";
    }

    @GetMapping("/rankings")
    public String rankings(Model model,
                           @RequestParam(value = "anio", required = false) Integer anio,
                           @RequestParam(value = "mes", required = false) Integer mes) {
        java.time.LocalDate hoy = java.time.LocalDate.now();
        int anioFinal = anio != null ? anio : hoy.getYear();
        int mesFinal = mes != null ? mes : hoy.getMonthValue();
        List<Map<String, Object>> ranking = apiClient.obtenerRankingMensual(anioFinal, mesFinal);
        model.addAttribute("rankings", ranking);
        model.addAttribute("anio", anioFinal);
        model.addAttribute("mes", mesFinal);
        return "admin/rankings";
    }

    @PostMapping("/rankings/calcular")
    public String calcularRankingAhora(@RequestParam(value = "anio", required = false) Integer anio,
                                       @RequestParam(value = "mes", required = false) Integer mes,
                                       RedirectAttributes redirectAttrs) {
        java.time.LocalDate hoy = java.time.LocalDate.now();
        int anioFinal = anio != null ? anio : hoy.getYear();
        int mesFinal = mes != null ? mes : hoy.getMonthValue();
        List<Map<String, Object>> resultado = apiClient.forzarCalculoRankingMensual(anioFinal, mesFinal);
        redirectAttrs.addFlashAttribute("mensajeExito",
                "Ranking mensual recalculado para " + mesFinal + "/" + anioFinal + " (" + resultado.size() + " participantes).");
        return "redirect:/admin/rankings?anio=" + anioFinal + "&mes=" + mesFinal;
    }

    @GetMapping("/donaciones/nueva")
    public String nuevaDonacionForm(Model model) {
        model.addAttribute("donantes", apiClient.listarDonantes());
        return "admin/nueva_donacion";
    }

    @PostMapping("/donantes/registrar")
    public String registrarDonanteDesdeAdmin(@RequestParam(value = "tipoDonante", defaultValue = "HUMANA") String tipoDonante,
                                             @RequestParam(value = "nombre", required = false) String nombre,
                                             @RequestParam(value = "apellido", required = false) String apellido,
                                             @RequestParam(value = "dni", required = false) String dni,
                                             @RequestParam(value = "edad", defaultValue = "30") Integer edad,
                                             @RequestParam(value = "razonSocial", required = false) String razonSocial,
                                             @RequestParam(value = "cuit", required = false) String cuit,
                                             @RequestParam(value = "tipoOrganizacion", defaultValue = "Empresa") String tipoOrganizacion,
                                             @RequestParam(value = "rubro", defaultValue = "General") String rubro,
                                             @RequestParam(value = "representante", required = false) String representante,
                                             @RequestParam("email") String email,
                                             @RequestParam(value = "telefono", required = false) String telefono,
                                             @RequestParam(value = "direccion", required = false) String direccion,
                                             RedirectAttributes redirectAttrs) {
        java.util.List<Map<String, Object>> mediosContacto = new java.util.ArrayList<>();
        mediosContacto.add(Map.of("tipo", "EMAIL", "valor", email, "esPredeterminado", true));
        if (telefono != null && !telefono.trim().isEmpty()) {
            mediosContacto.add(Map.of("tipo", "SMS", "valor", telefono.trim(), "esPredeterminado", false));
        }
        String dirFinal = (direccion != null && !direccion.isBlank()) ? direccion.trim() : "Sin dirección";

        Map<String, Object> creado;
        if ("JURIDICA".equalsIgnoreCase(tipoDonante)) {
            Map<String, Object> body = new java.util.HashMap<>();
            body.put("razonSocial", razonSocial != null ? razonSocial : "Organización Donante");
            body.put("cuit", cuit != null ? cuit : "");
            body.put("tipo", tipoOrganizacion);
            body.put("rubro", rubro);
            body.put("direccion", dirFinal);
            body.put("mediosContacto", mediosContacto);
            if (representante != null && !representante.trim().isEmpty()) {
                body.put("representantes", List.of(representante.trim()));
            }
            creado = apiClient.crearDonanteJuridica(body);
        } else {
            Map<String, Object> body = Map.of(
                    "nombre", nombre != null ? nombre : "Donante",
                    "apellido", apellido != null ? apellido : "",
                    "nroDocumento", dni != null ? dni : "",
                    "edad", edad != null ? edad : 30,
                    "genero", "No especificado",
                    "direccion", dirFinal,
                    "mediosContacto", mediosContacto
            );
            creado = apiClient.crearDonanteHumana(body);
        }

        if (creado != null) {
            if (authService != null && email != null && !email.isBlank()) {
                String nombreDisplay = "JURIDICA".equalsIgnoreCase(tipoDonante)
                        ? (razonSocial != null ? razonSocial : "Organización Donante")
                        : ((nombre != null ? nombre : "Donante") + " " + (apellido != null ? apellido : "")).trim();
                authService.registrarCredencial(email, "donante123", nombreDisplay, "ROLE_DONANTE");
            }
            redirectAttrs.addFlashAttribute("mensajeExito", "Donante registrado exitosamente y sincronizado con Keycloak (clave inicial: donante123).");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo registrar el donante. Verifique los datos.");
        }
        return "redirect:/admin/donaciones/nueva";
    }

    @PostMapping("/donaciones/nueva")
    public String guardarDonacionSegmentada(@RequestParam("donanteId") Long donanteId,
                                            @RequestParam(value = "descripcionGeneral", required = false) String descripcionGeneral,
                                            jakarta.servlet.http.HttpServletRequest request,
                                            RedirectAttributes redirectAttrs) {
        String[] descripciones = request.getParameterValues("descripcion");
        if (descripciones == null || descripciones.length == 0) {
            descripciones = request.getParameterValues("nombreBien");
        }
        String[] categorias = request.getParameterValues("categoria");
        String[] subcategorias = request.getParameterValues("subcategoria");
        String[] cantidadesRaw = request.getParameterValues("cantidad");
        String[] unidadesMedida = request.getParameterValues("unidadMedida");
        String[] esUsadosRaw = request.getParameterValues("esUsado");
        String[] fechasVencimiento = request.getParameterValues("fechaVencimiento");
        String[] fotosUrl = request.getParameterValues("fotoUrl");

        java.util.List<Map<String, Object>> listaBienes = new java.util.ArrayList<>();
        int totalItems = subcategorias != null ? subcategorias.length : 0;
        if (totalItems == 0) {
            redirectAttrs.addFlashAttribute("mensajeError", "Debe consignar al menos un bien con subcategoría para registrar la donación.");
            return "redirect:/admin/donaciones/nueva";
        }

        java.time.LocalDate hoy = java.time.LocalDate.now();
        for (int i = 0; i < totalItems; i++) {
            String subcat = subcategorias[i] != null ? subcategorias[i].trim() : "";
            if (subcat.isBlank()) {
                redirectAttrs.addFlashAttribute("mensajeError", "La subcategoría es obligatoria en el ítem #" + (i + 1) + ".");
                return "redirect:/admin/donaciones/nueva";
            }

            String cat = (categorias != null && i < categorias.length && categorias[i] != null && !categorias[i].isBlank())
                    ? categorias[i].trim()
                    : "Bienes Generales";
            String nombre = (descripciones != null && i < descripciones.length && descripciones[i] != null)
                    ? descripciones[i].trim()
                    : "";

            double cant;
            try {
                String cantStr = (cantidadesRaw != null && i < cantidadesRaw.length && cantidadesRaw[i] != null)
                        ? cantidadesRaw[i].trim().replace(',', '.')
                        : "";
                cant = Double.parseDouble(cantStr);
            } catch (NumberFormatException ex) {
                redirectAttrs.addFlashAttribute("mensajeError", "La cantidad del ítem #" + (i + 1) + " debe ser un número válido mayor a cero.");
                return "redirect:/admin/donaciones/nueva";
            }
            if (cant <= 0) {
                redirectAttrs.addFlashAttribute("mensajeError", "La cantidad del ítem #" + (i + 1) + " debe ser mayor a cero.");
                return "redirect:/admin/donaciones/nueva";
            }

            String unidad = (unidadesMedida != null && i < unidadesMedida.length && unidadesMedida[i] != null && !unidadesMedida[i].isBlank())
                    ? unidadesMedida[i].trim()
                    : "unidades";
            boolean usado = (esUsadosRaw != null && i < esUsadosRaw.length && Boolean.parseBoolean(esUsadosRaw[i]));
            String fechaVenc = (fechasVencimiento != null && i < fechasVencimiento.length && fechasVencimiento[i] != null)
                    ? fechasVencimiento[i].trim()
                    : null;
            if (fechaVenc != null && !fechaVenc.isBlank()) {
                try {
                    java.time.LocalDate parsed = java.time.LocalDate.parse(fechaVenc);
                    if (parsed.isBefore(hoy)) {
                        redirectAttrs.addFlashAttribute("mensajeError",
                                "La fecha de vencimiento del ítem #" + (i + 1) + " no puede ser anterior a hoy.");
                        return "redirect:/admin/donaciones/nueva";
                    }
                } catch (java.time.format.DateTimeParseException ex) {
                    redirectAttrs.addFlashAttribute("mensajeError",
                            "La fecha de vencimiento del ítem #" + (i + 1) + " no tiene un formato válido (AAAA-MM-DD).");
                    return "redirect:/admin/donaciones/nueva";
                }
            }

            String foto = (fotosUrl != null && i < fotosUrl.length && fotosUrl[i] != null)
                    ? fotosUrl[i].trim()
                    : null;

            String descItem = !nombre.isBlank() ? nombre : (subcat + " (" + cant + " " + unidad + ")");
            if (descripcionGeneral != null && !descripcionGeneral.isBlank() && !descItem.contains(descripcionGeneral.trim())) {
                descItem = descItem + " - " + descripcionGeneral.trim();
            }

            Map<String, Object> bien = new java.util.HashMap<>();
            bien.put("descripcion", descItem);
            bien.put("categoria", cat);
            bien.put("subcategoria", subcat);
            bien.put("cantidad", cant);
            bien.put("unidadMedida", unidad);
            bien.put("esUsado", usado);
            if (fechaVenc != null && !fechaVenc.isBlank()) {
                bien.put("fechaVencimiento", fechaVenc);
            }
            if (foto != null && !foto.isBlank()) {
                bien.put("fotoUrl", foto);
            }
            listaBienes.add(bien);
        }

        ApiClientService.OperacionResult res = apiClient.crearDonacionSegmentadaConDetalle(donanteId, listaBienes, null);
        boolean ok = (res != null) ? res.exitoso() : apiClient.crearDonacionSegmentada(donanteId, listaBienes);
        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito", "Carga de donación registrada y segmentada en depósito (" + listaBienes.size() + " ítem(s)).");
            return "redirect:/admin";
        } else {
            String detalleError = (res != null && res.mensaje() != null && !res.mensaje().isBlank())
                    ? res.mensaje()
                    : "No se pudo registrar la donación en el servicio de donaciones. Verifique los datos ingresados.";
            redirectAttrs.addFlashAttribute("mensajeError", detalleError);
            return "redirect:/admin/donaciones/nueva";
        }
    }

    @PostMapping("/donantes/{id}/baja")
    public String darDeBajaDonante(@PathVariable("id") Long id,
                                   @RequestParam(value = "motivo", defaultValue = "Baja solicitada por administración") String motivo,
                                   org.springframework.web.servlet.mvc.support.RedirectAttributes redirectAttrs) {
        boolean ok = apiClient.darDeBajaDonante(id, motivo);
        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito", "Donante #" + id + " dado de baja lógicamente con éxito.");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo dar de baja al donante #" + id + ". Verifique si posee donaciones activas.");
        }
        return "redirect:/admin";
    }

    @PostMapping("/entidades/{id}/baja")
    public String darDeBajaEntidad(@PathVariable("id") Long id,
                                   @RequestParam(value = "motivo", defaultValue = "Baja administrativa") String motivo,
                                   org.springframework.web.servlet.mvc.support.RedirectAttributes redirectAttrs) {
        boolean ok = apiClient.darDeBajaEntidad(id, motivo);
        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito", "Entidad #" + id + " dada de baja lógicamente con éxito.");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo dar de baja a la entidad #" + id + ". Verifique si posee donaciones en tránsito.");
        }
        return "redirect:/admin";
    }

    @PostMapping("/donaciones/{id}/reingresar")
    public String reingresarDonacion(@PathVariable("id") Long id,
                                     @RequestParam(value = "motivo", defaultValue = "Reingreso físico a depósito tras entrega fallida") String motivo,
                                     org.springframework.web.servlet.mvc.support.RedirectAttributes redirectAttrs) {
        apiClient.replanificarEntregaPorDonacion(id, motivo);
        boolean ok = apiClient.actualizarEstadoDonacion(id, "EN_DEPOSITO", motivo);
        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito", "Donación DON-" + String.format("%04d", id) + " reingresada exitosamente a depósito (CU-45).");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo reingresar la donación DON-" + String.format("%04d", id) + ".");
        }
        return "redirect:/admin";
    }

    @PostMapping("/donaciones/{id}/marcar-vencida")
    public String marcarDonacionVencida(@PathVariable("id") Long id,
                                        @RequestParam(value = "motivo", defaultValue = "Vencimiento o caducidad del bien") String motivo,
                                        RedirectAttributes redirectAttrs) {
        boolean ok = apiClient.actualizarEstadoDonacion(id, "VENCIDA", motivo);
        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito", "Donación DON-" + String.format("%04d", id) + " marcada como VENCIDA exitosamente.");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError", "No se pudo marcar como vencida la donación DON-" + String.format("%04d", id) + ".");
        }
        return "redirect:/admin";
    }

    @PostMapping("/matchmaking/ejecutar")
    public String ejecutarMatchmakingManual(org.springframework.web.servlet.mvc.support.RedirectAttributes redirectAttrs) {
        Map<String, Object> res = apiClient.ejecutarMatchmakingBatch();
        Object asignadas = (res != null && res.containsKey("donacionesAsignadas")) ? res.get("donacionesAsignadas") : "0";
        redirectAttrs.addFlashAttribute("mensajeExito",
                "¡Proceso de Matchmaking ejecutado exitosamente! Donaciones asignadas en esta corrida: " + asignadas + ".");
        return "redirect:/admin";
    }

    @GetMapping("/notificaciones")
    public String notificaciones(Model model,
                                 @RequestParam(value = "destinatario", required = false) String destinatario) {
        Map<String, Object> estadisticas = apiClient.obtenerEstadisticasNotificaciones();
        List<Map<String, Object>> notificaciones = apiClient.listarNotificaciones(destinatario);
        List<Map<String, Object>> listaFinal = notificaciones != null ? notificaciones : List.of();
        long noLeidasEnLista = listaFinal.stream()
                .filter(n -> !Boolean.TRUE.equals(n.get("leida")))
                .count();

        model.addAttribute("estadisticas", estadisticas);
        model.addAttribute("notificaciones", listaFinal);
        model.addAttribute("destinatarioFiltro", destinatario != null ? destinatario : "");
        model.addAttribute("notificacionesNoLeidasVista", noLeidasEnLista);
        if (noLeidasEnLista > 0) {
            model.addAttribute("notificacionesNoLeidasCount", noLeidasEnLista);
        }
        return "admin/notificaciones";
    }

    @PostMapping("/notificaciones/{id}/leer")
    public String marcarNotificacionLeida(@PathVariable("id") Long id,
                                          @RequestParam(value = "destinatario", required = false) String destinatario,
                                          RedirectAttributes redirectAttrs) {
        apiClient.marcarNotificacionLeida(id);
        redirectAttrs.addFlashAttribute("mensajeExito", "Registro de notificación #" + id + " marcado como leído.");
        return "redirect:/admin/notificaciones" + (destinatario != null && !destinatario.isBlank() ? "?destinatario=" + destinatario : "");
    }

    @PostMapping("/notificaciones/leer-todas")
    public String marcarTodasNotificacionesLeidas(@RequestParam(value = "destinatario", required = false) String destinatario,
                                                  RedirectAttributes redirectAttrs) {
        apiClient.marcarTodasNotificacionesLeidas(destinatario);
        redirectAttrs.addFlashAttribute("mensajeExito", "Todas las notificaciones seleccionadas han sido marcadas como leídas.");
        return "redirect:/admin/notificaciones" + (destinatario != null && !destinatario.isBlank() ? "?destinatario=" + destinatario : "");
    }

    @PostMapping("/notificaciones/test")
    public String enviarNotificacionPrueba(@RequestParam("canal") String canal,
                                           @RequestParam("destinatario") String destinatario,
                                           @RequestParam("asunto") String asunto,
                                           @RequestParam("mensaje") String mensaje,
                                           RedirectAttributes redirectAttrs) {
        boolean ok = apiClient.enviarNotificacionPrueba(canal, destinatario, asunto, mensaje);
        if (ok) {
            redirectAttrs.addFlashAttribute("mensajeExito",
                    "Notificación de prueba enviada exitosamente por canal " + canal + " a " + destinatario + ". Revise Mailpit (:8025) y la tabla de auditoría.");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError",
                    "Error al enviar notificación de prueba a " + destinatario + ".");
        }
        return "redirect:/admin/notificaciones";
    }

    @PostMapping("/notificaciones/inactivos")
    public String detectarDonantesInactivos(RedirectAttributes redirectAttrs) {
        Map<String, Object> res = apiClient.detectarDonantesInactivos();
        if (res != null && !res.isEmpty()) {
            redirectAttrs.addFlashAttribute("mensajeExito",
                    "Barrido de donantes inactivos ejecutado (CU-19). Se publicaron los eventos donante.inactivo correspondientes en el Outbox.");
        } else {
            redirectAttrs.addFlashAttribute("mensajeError",
                    "No se pudo completar el barrido de donantes inactivos.");
        }
        return "redirect:/admin/notificaciones";
    }
}
