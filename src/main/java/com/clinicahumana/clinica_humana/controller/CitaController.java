package com.clinicahumana.clinica_humana.controller;

import com.clinicahumana.clinica_humana.model.AreaClinica;
import com.clinicahumana.clinica_humana.model.Cita;
import com.clinicahumana.clinica_humana.model.Usuario;
import com.clinicahumana.clinica_humana.service.BitacoraService;
import com.clinicahumana.clinica_humana.service.CitaService;
import com.clinicahumana.clinica_humana.service.PacienteService;
import com.clinicahumana.clinica_humana.service.UsuarioService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@Controller
@RequestMapping("/citas")
public class CitaController {

    @Autowired
    private CitaService citaService;

    @Autowired
    private PacienteService pacienteService;

    @Autowired
    private UsuarioService usuarioService;

    @Autowired
    private BitacoraService bitacoraService;

    // Listado general de la agenda de citas filtrado por rol
    @GetMapping
    public String listarCitas(@RequestParam(name = "especialidad", required = false) String especialidad,
                              @RequestParam(name = "fecha", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha,
                              Principal principal,
                              Model model) {

        List<Cita> lista;
        String username = principal.getName();
        Usuario usuarioConectado = usuarioService.buscarPorUsername(username).orElse(null);
        String rol = usuarioConectado != null ? usuarioConectado.getRol() : "";

        LocalDate hoy = LocalDate.now();

        // 1. PEDIATRA (autónoma): sus propias citas — próximas por defecto, o de una fecha específica
        if ("PEDIATRA".equals(rol)) {
            lista = (fecha != null)
                    ? citaService.listarPorMedicoYFecha(usuarioConectado.getIdUsuario(), fecha)
                    : citaService.listarProximasPorMedico(usuarioConectado.getIdUsuario(), hoy);
        }
        // 2. ODONTOLOGIA: sus propias citas — próximas por defecto
        else if ("ODONTOLOGIA".equals(rol)) {
            lista = (fecha != null)
                    ? citaService.listarPorMedicoYFecha(usuarioConectado.getIdUsuario(), fecha)
                    : citaService.listarProximasPorMedico(usuarioConectado.getIdUsuario(), hoy);
        }
        // 3. RECEPCIONISTA: exclusivamente agenda de Odontología — próximas por defecto
        else if ("RECEPCIONISTA".equals(rol)) {
            lista = (fecha != null)
                    ? citaService.listarPorEspecialidadYFecha("ODONTOLOGIA", fecha)
                    : citaService.listarProximasPorEspecialidad("ODONTOLOGIA", hoy);
        }
        // 4. ADMIN: vista global — próximas por defecto, con filtros opcionales de fecha y especialidad
        else {
            if (fecha != null && especialidad != null && !especialidad.isEmpty()) {
                lista = citaService.listarPorEspecialidadYFecha(especialidad, fecha);
            } else if (fecha != null) {
                lista = citaService.listarPorFecha(fecha);
            } else if (especialidad != null && !especialidad.isEmpty()) {
                lista = citaService.listarProximasPorEspecialidad(especialidad, hoy);
            } else {
                lista = citaService.listarProximas(hoy);
            }
        }

        model.addAttribute("citas", lista);
        model.addAttribute("usuarioActual", usuarioConectado);
        model.addAttribute("filtroEspecialidad", especialidad);
        model.addAttribute("filtroFecha", fecha);
        model.addAttribute("vistaFutura", fecha == null);
        model.addAttribute("esAdmin", "ADMIN".equals(rol));

        // Citas en línea pendientes visibles para el panel del usuario
        long solicitudesEnLinea = citaService.listarEnLinea().stream()
                .filter(c -> CitaService.puedeVerEnLinea(usuarioConectado, c))
                .filter(CitaService::estaPendienteEnLinea)
                .count();
        model.addAttribute("solicitudesEnLinea", solicitudesEnLinea);
        return "citas/agenda";
    }

    // Apartado de citas que llegaron en línea (portal público y portal del tutor),
    // para cualquier especialidad, según el panel del usuario
    @GetMapping("/en-linea")
    public String citasEnLinea(Principal principal, Model model) {
        Usuario usuarioConectado = principal != null
                ? usuarioService.buscarPorUsername(principal.getName()).orElse(null) : null;
        List<Cita> visibles = citaService.listarEnLinea().stream()
                .filter(c -> CitaService.puedeVerEnLinea(usuarioConectado, c))
                .toList();
        List<Cita> pendientes = visibles.stream()
                .filter(CitaService::estaPendienteEnLinea)
                .toList();
        List<Cita> historial = visibles.stream()
                .filter(c -> !CitaService.estaPendienteEnLinea(c))
                .toList();
        model.addAttribute("pendientes", pendientes);
        model.addAttribute("historial", historial);
        model.addAttribute("usuarioActual", usuarioConectado);
        return "citas/en-linea";
    }

    // Formulario para agendar nueva cita con restricciones por rol
    @GetMapping("/nueva")
    public String formularioNuevaCita(Principal principal, Model model) {
        String username = principal.getName();
        Usuario usuarioConectado = usuarioService.buscarPorUsername(username).orElse(null);
        String rol = usuarioConectado != null ? usuarioConectado.getRol() : "";

        Cita cita = new Cita();
        List<Usuario> medicosPermitidos;

        // RECEPCIONISTA o ODONTOLOGIA: Solo Odontología
        if ("RECEPCIONISTA".equals(rol) || "ODONTOLOGIA".equals(rol)) {
            cita.setEspecialidad("ODONTOLOGIA");
            medicosPermitidos = usuarioService.listarTodos().stream()
                    .filter(u -> "ODONTOLOGIA".equals(u.getRol()))
                    .toList();
            if ("ODONTOLOGIA".equals(rol)) {
                cita.setMedico(usuarioConectado);
            } else if ("RECEPCIONISTA".equals(rol)) {
                // Recepción agenda en nombre del odontólogo asignado, no como su propio médico.
            }
        }
        // PEDIATRA: Solo Pediatría asignada a ella misma
        else if ("PEDIATRA".equals(rol)) {
            cita.setEspecialidad("PEDIATRIA");
            cita.setMedico(usuarioConectado);
            medicosPermitidos = usuarioService.listarTodos().stream()
                    .filter(u -> "PEDIATRA".equals(u.getRol()))
                    .toList();
        }
        // ADMIN: Ambas especialidades disponibles
        else {
            medicosPermitidos = usuarioService.listarTodos().stream()
                    .filter(u -> "PEDIATRA".equals(u.getRol()) || "ODONTOLOGIA".equals(u.getRol()))
                    .toList();
        }

        // El combo de pacientes sólo muestra los del área del panel (el admin, que supervisa ambas, ve todos)
        AreaClinica areaPacientes = AreaClinica.paraRol(rol);

        model.addAttribute("cita", cita);
        model.addAttribute("pacientes", pacienteService.listarPorArea(areaPacientes));
        model.addAttribute("medicos", medicosPermitidos);
        model.addAttribute("rolUsuario", rol);
        model.addAttribute("esAdmin", areaPacientes == null);

        return "citas/formulario";
    }
// Guardar la cita con validaciones clínicas estrictas
    @PostMapping("/guardar")
    public String guardarCita(@Valid @ModelAttribute("cita") Cita cita,
                              BindingResult result,
                              Principal principal,
                              Model model,
                              RedirectAttributes redirectAttributes) {

        String username = principal != null ? principal.getName() : "";
        Usuario usuarioConectado = usuarioService.buscarPorUsername(username).orElse(null);
        String rol = usuarioConectado != null ? usuarioConectado.getRol() : "";

        // Asignación de seguridad según el rol
        if ("RECEPCIONISTA".equals(rol) || "ODONTOLOGIA".equals(rol)) {
            cita.setEspecialidad("ODONTOLOGIA");
            if (cita.getMedico() == null || cita.getMedico().getIdUsuario() == null) {
                cita.setMedico(usuarioConectado);
            }
        } else if ("PEDIATRA".equals(rol)) {
            cita.setEspecialidad("PEDIATRIA");
            if (cita.getMedico() == null || cita.getMedico().getIdUsuario() == null) {
                cita.setMedico(usuarioConectado);
            }
        }

        AreaClinica areaPacientes = AreaClinica.paraRol(rol);

        Runnable recargarCombos = () -> {
            model.addAttribute("pacientes", pacienteService.listarPorArea(areaPacientes));
            model.addAttribute("esAdmin", areaPacientes == null);
            List<Usuario> medicos;
            if ("RECEPCIONISTA".equals(rol) || "ODONTOLOGIA".equals(rol)) {
                medicos = usuarioService.listarTodos().stream()
                        .filter(u -> "ODONTOLOGIA".equals(u.getRol()))
                        .toList();
            } else if ("PEDIATRA".equals(rol)) {
                medicos = usuarioService.listarTodos().stream()
                        .filter(u -> "PEDIATRA".equals(u.getRol()))
                        .toList();
            } else {
                medicos = usuarioService.listarTodos().stream()
                        .filter(u -> "PEDIATRA".equals(u.getRol()) || "ODONTOLOGIA".equals(u.getRol()))
                        .toList();
            }
            model.addAttribute("medicos", medicos);
            model.addAttribute("rolUsuario", rol);
        };

        // El paciente debe pertenecer al área de la especialidad agendada: no se mezclan los paneles
        AreaClinica areaCita = AreaClinica.paraEspecialidad(cita.getEspecialidad());
        if (cita.getPaciente() != null && cita.getPaciente().getIdPaciente() != null && areaCita != null) {
            var paciente = pacienteService.buscarPorId(cita.getPaciente().getIdPaciente()).orElse(null);
            if (paciente == null) {
                recargarCombos.run();
                model.addAttribute("errorHorario", "El paciente seleccionado no existe. Regístrelo primero en su panel.");
                return "citas/formulario";
            }
            if (paciente.getArea() != null && paciente.getArea() != areaCita) {
                recargarCombos.run();
                model.addAttribute("errorHorario", "El paciente pertenece al área de "
                        + paciente.getArea().getEtiqueta() + ". Regístrelo también en "
                        + areaCita.getEtiqueta() + " para atenderlo en esa especialidad.");
                return "citas/formulario";
            }
            cita.setPaciente(paciente);
        }

        // Si hay errores de validación de Bean Validation (campos obligatorios)
        if (result.hasErrors()) {
            recargarCombos.run();
            // Tomamos el primer mensaje de error para que la alerta roja diga exactamente qué falló
            String primerError = result.getAllErrors().get(0).getDefaultMessage();
            model.addAttribute("errorHorario", primerError != null ? primerError : "Por favor, complete todos los campos obligatorios.");
            return "citas/formulario";
        }

        LocalDate hoy = LocalDate.now();
        LocalDate fechaCita = cita.getFecha();
        LocalTime horaCita = cita.getHora();
        String motivo = cita.getMotivo() != null ? cita.getMotivo().trim() : "";

        // 1. REGLA: No permitir fechas pasadas
        if (fechaCita == null || fechaCita.isBefore(hoy)) {
            recargarCombos.run();
            model.addAttribute("errorHorario", "Fecha inválida: Las consultas deben programarse a partir de hoy (" + hoy + ") en adelante.");
            return "citas/formulario";
        }

        // 2. REGLA: Horario clínico oficial (07:00 a 21:00 hrs) y descanso los domingos
        if (fechaCita.getDayOfWeek() == java.time.DayOfWeek.SUNDAY) {
            recargarCombos.run();
            model.addAttribute("errorHorario", CitaService.MENSAJE_DOMINGO);
            return "citas/formulario";
        }
        if (horaCita == null || horaCita.isBefore(CitaService.APERTURA) || horaCita.isAfter(CitaService.CIERRE)) {
            recargarCombos.run();
            model.addAttribute("errorHorario", CitaService.MENSAJE_HORARIO_FUERA);
            return "citas/formulario";
        }

        // 3. REGLA: Motivo clínico coherente
        if (motivo.length() < 10) {
            recargarCombos.run();
            model.addAttribute("errorHorario", "Motivo no válido: Especifique una descripción clínica de al menos 10 caracteres.");
            return "citas/formulario";
        }

        String[] palabras = motivo.split("\\s+");
        boolean esTextoInvalido = false;

        if (palabras.length < 2) {
            esTextoInvalido = true;
        } else {
            for (String p : palabras) {
                if (p.length() > 22 || p.matches(".*(.)\\1{3,}.*")) {
                    esTextoInvalido = true;
                    break;
                }
            }
        }

        if (esTextoInvalido) {
            recargarCombos.run();
            model.addAttribute("errorHorario", "Motivo no válido: Debe describir una causa clínica real con palabras coherentes (ej. 'Revisión por dolor dental', 'Control de niño sano').");
            return "citas/formulario";
        }

        try {
            Cita guardada = citaService.agendarCita(cita);
            bitacoraService.registrar("CITA_CREADA",
                    "Cita #" + guardada.getIdCita() + " para " + pacienteNombre(guardada)
                            + " con " + (guardada.getMedico() != null ? guardada.getMedico().getNombreCompleto() : "")
                            + " el " + guardada.getFecha() + " a las " + guardada.getHora(),
                    "cita", String.valueOf(guardada.getIdCita()));
            redirectAttributes.addFlashAttribute("mensajeExito", "¡Cita agendada exitosamente!");
            return "redirect:/citas";
        } catch (IllegalStateException e) {
            recargarCombos.run();
            model.addAttribute("errorHorario", e.getMessage());
            return "citas/formulario";
        }
    }

    // Aceptar una cita solicitada en línea: la especialista asignada, recepción de
    // Odontología (si la doctora aún no la ha recibido) o el administrador
    @PostMapping("/aceptar")
    public String aceptarCita(@RequestParam("idCita") Long idCita,
                              Principal principal,
                              RedirectAttributes redirectAttributes) {
        Cita cita = citaService.buscarPorId(idCita).orElse(null);
        if (cita == null) {
            redirectAttributes.addFlashAttribute("mensajeError", "La cita no existe.");
            return "redirect:/citas";
        }

        Usuario usuarioActual = principal != null
                ? usuarioService.buscarPorUsername(principal.getName()).orElse(null) : null;
        boolean esAdmin = usuarioActual != null && "ADMIN".equalsIgnoreCase(usuarioActual.getRol());
        boolean esAsignada = usuarioActual != null && cita.getMedico() != null
                && usuarioActual.getIdUsuario().equals(cita.getMedico().getIdUsuario());
        // Recepción sólo recibe solicitudes en línea de Odontología: nunca de Pediatría
        boolean esRecepcionOdonto = usuarioActual != null
                && "RECEPCIONISTA".equalsIgnoreCase(usuarioActual.getRol())
                && "ODONTOLOGIA".equalsIgnoreCase(cita.getEspecialidad());
        if (!esAdmin && !esAsignada && !esRecepcionOdonto) {
            redirectAttributes.addFlashAttribute("mensajeError",
                    "Solo la especialista asignada, recepción de Odontología (o el administrador) puede aceptarla.");
            return "redirect:/citas";
        }

        try {
            citaService.aceptarCita(idCita);
            redirectAttributes.addFlashAttribute("mensajeExito",
                    "Cita en línea aceptada: ya quedó confirmada en la agenda de la especialista.");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("mensajeError", "No se pudo aceptar la cita: " + e.getMessage());
        }
        return "redirect:/citas";
    }

    // Cancelar cita con motivo
    @PostMapping("/cancelar")
    public String cancelarCita(@RequestParam("idCita") Long idCita,
                               @RequestParam("motivoCancelacion") String motivoCancelacion,
                               RedirectAttributes redirectAttributes) {
        try {
            citaService.cancelarCita(idCita, motivoCancelacion);
            bitacoraService.registrar("CITA_CANCELADA",
                    "Cita #" + idCita + " cancelada. Motivo: "
                            + (motivoCancelacion == null ? "" : motivoCancelacion),
                    "cita", String.valueOf(idCita));
            redirectAttributes.addFlashAttribute("mensajeExito", "Cita cancelada correctamente.");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("mensajeError", "Error al cancelar la cita: " + e.getMessage());
        }
        return "redirect:/citas";
    }
    // Pasar una cita PROGRAMADA a EN_CONSULTA desde la agenda
    @PostMapping("/en-consulta")
    public String marcarEnConsulta(@RequestParam("idCita") Long idCita,
                                   Principal principal,
                                   RedirectAttributes redirectAttributes) {
        Cita cita = citaService.buscarPorId(idCita).orElse(null);
        if (cita == null) {
            redirectAttributes.addFlashAttribute("mensajeError", "La cita no existe.");
            return "redirect:/citas";
        }
        Usuario usuarioActual = principal != null
                ? usuarioService.buscarPorUsername(principal.getName()).orElse(null) : null;
        boolean esAdmin = usuarioActual != null && "ADMIN".equalsIgnoreCase(usuarioActual.getRol());
        boolean esAsignada = usuarioActual != null && cita.getMedico() != null
                && usuarioActual.getIdUsuario().equals(cita.getMedico().getIdUsuario());
        if (!esAdmin && !esAsignada) {
            redirectAttributes.addFlashAttribute("mensajeError",
                    "Solo la especialista asignada o el administrador pueden pasar la cita a EN_CONSULTA.");
            return "redirect:/citas";
        }
        if (!"PROGRAMADA".equalsIgnoreCase(cita.getEstado())) {
            redirectAttributes.addFlashAttribute("mensajeError",
                    "Solo una cita PROGRAMADA puede pasar a EN_CONSULTA.");
            return "redirect:/citas";
        }
        try {
            citaService.marcarEnConsulta(idCita);
            bitacoraService.registrar("CITA_EN_CONSULTA", "Cita #" + idCita + " marcada como EN_CONSULTA",
                    "cita", String.valueOf(idCita));
            redirectAttributes.addFlashAttribute("mensajeExito", "La cita pasó a estado EN_CONSULTA.");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("mensajeError", "Error al actualizar la cita: " + e.getMessage());
        }
        return "redirect:/citas";
    }

    // Marcar Inasistencia (No Asistió)
    @PostMapping("/no-asistio")
    public String marcarNoAsistio(@RequestParam("idCita") Long idCita,
                                  RedirectAttributes redirectAttributes) {
        try {
            // Se marca directamente como NO_ASISTIO (agendarCita forzaría estado PROGRAMADA)
            citaService.marcarNoAsistio(idCita);
            bitacoraService.registrar("CITA_NO_ASISTIO", "Cita #" + idCita + " marcada como NO ASISTIÓ",
                    "cita", String.valueOf(idCita));
            redirectAttributes.addFlashAttribute("mensajeExito", "La cita se registró como 'No Asistió'.");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("mensajeError", "Error al actualizar la cita: " + e.getMessage());
        }
        return "redirect:/citas";
    }

    // Reprogramar Fecha y Hora
    @PostMapping("/reprogramar")
    public String reprogramarCita(@RequestParam("idCita") Long idCita,
                                  @RequestParam("nuevaFecha") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate nuevaFecha,
                                  @RequestParam("nuevaHora") LocalTime nuevaHora,
                                  RedirectAttributes redirectAttributes) {
        try {
            LocalDate hoy = LocalDate.now();
            if (nuevaFecha.isBefore(hoy)) {
                redirectAttributes.addFlashAttribute("mensajeError", "La fecha para reagendar debe ser a partir de hoy.");
                return "redirect:/citas";
            }
            if (nuevaFecha.getDayOfWeek() == java.time.DayOfWeek.SUNDAY) {
                redirectAttributes.addFlashAttribute("mensajeError", CitaService.MENSAJE_DOMINGO);
                return "redirect:/citas";
            }
            if (nuevaHora.isBefore(CitaService.APERTURA) || nuevaHora.isAfter(CitaService.CIERRE)) {
                redirectAttributes.addFlashAttribute("mensajeError", CitaService.MENSAJE_HORARIO_FUERA);
                return "redirect:/citas";
            }

            Cita cita = citaService.buscarPorId(idCita).orElse(null);
            if (cita != null) {
                cita.setFecha(nuevaFecha);
                cita.setHora(nuevaHora);
                cita.setEstado("PROGRAMADA");
                citaService.agendarCita(cita);
                bitacoraService.registrar("CITA_REPROGRAMADA",
                        "Cita #" + idCita + " reagendada para " + nuevaFecha + " a las " + nuevaHora,
                        "cita", String.valueOf(idCita));
                redirectAttributes.addFlashAttribute("mensajeExito", "Cita reagendada con éxito para el " + nuevaFecha + " a las " + nuevaHora + " hrs.");
            }
        } catch (IllegalStateException e) {
            redirectAttributes.addFlashAttribute("mensajeError", e.getMessage());
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("mensajeError", "Error al reagendar la cita: " + e.getMessage());
        }
        return "redirect:/citas";
    }

    private String pacienteNombre(Cita cita) {
        return cita.getPaciente() != null
                ? cita.getPaciente().getNombre() + " " + cita.getPaciente().getApellidos() : "";
    }
}