package com.clinicahumana.clinica_humana.controller;

import com.clinicahumana.clinica_humana.model.DisponibilidadHorario;
import com.clinicahumana.clinica_humana.model.Usuario;
import com.clinicahumana.clinica_humana.service.BitacoraService;
import com.clinicahumana.clinica_humana.service.CitaService;
import com.clinicahumana.clinica_humana.service.UsuarioService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Pantalla /horarios: las doctoras ven, bloquean y desbloquean sus horarios.
 * El administrador puede supervisar y bloquear para cualquier doctora.
 */
@Controller
@RequestMapping("/horarios")
public class HorarioController {

    @Autowired
    private CitaService citaService;

    @Autowired
    private UsuarioService usuarioService;

    @Autowired
    private BitacoraService bitacoraService;

    @GetMapping
    public String listar(@RequestParam(name = "fecha", required = false)
                         @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha,
                         @RequestParam(name = "idMedico", required = false) Long idMedicoFiltro,
                         Principal principal,
                         Model model) {
        Usuario actual = usuarioService.buscarPorUsername(principal.getName()).orElse(null);
        boolean esAdmin = actual != null && "ADMIN".equalsIgnoreCase(actual.getRol());
        boolean esDoctora = actual != null && ("PEDIATRA".equalsIgnoreCase(actual.getRol())
                || "ODONTOLOGIA".equalsIgnoreCase(actual.getRol()));

        Long medicoFijo = esDoctora ? actual.getIdUsuario() : null;
        Long idMedico = medicoFijo != null ? medicoFijo : idMedicoFiltro;

        List<Usuario> medicos = esAdmin
                ? usuarioService.listarTodos().stream()
                    .filter(u -> u.getRol() != null
                            && ("PEDIATRA".equalsIgnoreCase(u.getRol()) || "ODONTOLOGIA".equalsIgnoreCase(u.getRol())))
                    .filter(u -> Boolean.TRUE.equals(u.getActivo()))
                    .sorted(Comparator.comparing(Usuario::getNombreCompleto, String.CASE_INSENSITIVE_ORDER))
                    .toList()
                : (actual != null ? List.of(actual) : List.of());

        List<DisponibilidadHorario> bloques = new ArrayList<>(citaService.listarTodosLosBloqueos().stream()
                .filter(b -> b.getEstado() == null || "BLOQUEADO".equalsIgnoreCase(b.getEstado()))
                .filter(b -> idMedico == null || (b.getMedico() != null
                        && idMedico.equals(b.getMedico().getIdUsuario())))
                .filter(b -> fecha == null || fecha.equals(b.getFecha()))
                .toList());
        bloques.sort(Comparator.comparing(DisponibilidadHorario::getFecha,
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(DisponibilidadHorario::getHoraInicio,
                        Comparator.nullsLast(Comparator.naturalOrder())));

        model.addAttribute("bloques", bloques);
        model.addAttribute("medicos", medicos);
        model.addAttribute("esAdmin", esAdmin);
        model.addAttribute("usuarioActual", actual);
        model.addAttribute("filtroFecha", fecha);
        model.addAttribute("filtroMedico", idMedico);
        model.addAttribute("hoy", LocalDate.now());
        return "horarios/index";
    }

    @PostMapping("/bloquear")
    public String bloquear(@RequestParam("fecha") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha,
                           @RequestParam("horaInicio") LocalTime horaInicio,
                           @RequestParam("horaFin") LocalTime horaFin,
                           @RequestParam(value = "motivo", required = false) String motivo,
                           @RequestParam(value = "idMedico", required = false) Long idMedico,
                           Principal principal,
                           RedirectAttributes redirectAttributes) {
        Usuario actual = usuarioService.buscarPorUsername(principal.getName()).orElse(null);
        if (actual == null) {
            return "redirect:/horarios";
        }
        boolean esAdmin = "ADMIN".equalsIgnoreCase(actual.getRol());
        boolean esDoctora = "PEDIATRA".equalsIgnoreCase(actual.getRol())
                || "ODONTOLOGIA".equalsIgnoreCase(actual.getRol());

        Usuario medico;
        if (esDoctora) {
            medico = actual;
        } else if (esAdmin) {
            medico = idMedico != null ? usuarioService.buscarPorId(idMedico).orElse(null) : null;
        } else {
            medico = null;
        }
        if (medico == null) {
            redirectAttributes.addFlashAttribute("mensajeError", "Seleccione la doctora para la que desea bloquear el horario.");
            return "redirect:/horarios";
        }
        if (fecha == null || fecha.isBefore(LocalDate.now())) {
            redirectAttributes.addFlashAttribute("mensajeError", "La fecha a bloquear debe ser hoy o una fecha futura.");
            return "redirect:/horarios";
        }
        if (fecha.getDayOfWeek() == java.time.DayOfWeek.SUNDAY) {
            redirectAttributes.addFlashAttribute("mensajeError", "Los domingos la clínica descansa; no es necesario bloquear ese día.");
            return "redirect:/horarios";
        }
        if (horaInicio == null || horaFin == null || !horaInicio.isBefore(horaFin)) {
            redirectAttributes.addFlashAttribute("mensajeError", "La hora de inicio debe ser menor que la hora de fin.");
            return "redirect:/horarios?fecha=" + fecha;
        }
        if (horaInicio.isBefore(CitaService.APERTURA) || horaFin.isAfter(CitaService.CIERRE)) {
            redirectAttributes.addFlashAttribute("mensajeError", "El horario clínico es de 07:00 a 21:00 hrs.");
            return "redirect:/horarios?fecha=" + fecha;
        }

        // Evita traslapar dos bloqueos del mismo médico en la misma fecha
        for (DisponibilidadHorario b : citaService.listarDisponibilidadPorMedicoYFecha(medico.getIdUsuario(), fecha)) {
            if ("BLOQUEADO".equalsIgnoreCase(b.getEstado())
                    && horaInicio.isBefore(b.getHoraFin()) && b.getHoraInicio().isBefore(horaFin)) {
                redirectAttributes.addFlashAttribute("mensajeError",
                        "Ya existe un bloqueo que se traslapa con ese rango horario.");
                return "redirect:/horarios?fecha=" + fecha;
            }
        }

        DisponibilidadHorario bloqueo = new DisponibilidadHorario();
        bloqueo.setMedico(medico);
        bloqueo.setFecha(fecha);
        bloqueo.setHoraInicio(horaInicio);
        bloqueo.setHoraFin(horaFin);
        bloqueo.setEstado("BLOQUEADO");
        String motivoLimpio = motivo != null && !motivo.isBlank() ? motivo.trim() : "Horario bloqueado";
        if (motivoLimpio.length() > 255) {
            motivoLimpio = motivoLimpio.substring(0, 255);
        }
        bloqueo.setMotivoBloqueo(motivoLimpio);
        citaService.bloquearHorario(bloqueo);

        bitacoraService.registrar("HORARIO_BLOQUEADO",
                "Horario bloqueado para " + medico.getNombreCompleto() + " el " + fecha
                        + " de " + horaInicio + " a " + horaFin + " (" + bloqueo.getMotivoBloqueo() + ")",
                "disponibilidad", String.valueOf(bloqueo.getIdDisponibilidad()));
        redirectAttributes.addFlashAttribute("mensajeExito", "Horario bloqueado correctamente.");
        return "redirect:/horarios?fecha=" + fecha;
    }

    @PostMapping("/desbloquear/{id}")
    public String desbloquear(@PathVariable("id") Long id,
                              Principal principal,
                              RedirectAttributes redirectAttributes) {
        Usuario actual = usuarioService.buscarPorUsername(principal.getName()).orElse(null);
        DisponibilidadHorario bloqueo = citaService.listarTodosLosBloqueos().stream()
                .filter(b -> b.getIdDisponibilidad().equals(id))
                .findFirst().orElse(null);
        if (bloqueo == null) {
            redirectAttributes.addFlashAttribute("mensajeError", "El bloqueo ya no existe.");
            return "redirect:/horarios";
        }
        boolean esAdmin = actual != null && "ADMIN".equalsIgnoreCase(actual.getRol());
        boolean esDueno = actual != null && bloqueo.getMedico() != null
                && actual.getIdUsuario().equals(bloqueo.getMedico().getIdUsuario());
        if (!esAdmin && !esDueno) {
            redirectAttributes.addFlashAttribute("mensajeError", "Solo la especialista o el administrador pueden desbloquear este horario.");
            return "redirect:/horarios";
        }
        citaService.desbloquearHorario(id);
        bitacoraService.registrar("HORARIO_DESBLOQUEADO",
                "Horario desbloqueado para " + (bloqueo.getMedico() != null ? bloqueo.getMedico().getNombreCompleto() : "")
                        + " el " + bloqueo.getFecha() + " de " + bloqueo.getHoraInicio() + " a " + bloqueo.getHoraFin(),
                "disponibilidad", String.valueOf(id));
        redirectAttributes.addFlashAttribute("mensajeExito", "Horario desbloqueado: vuelve a estar disponible.");
        return "redirect:/horarios";
    }
}
