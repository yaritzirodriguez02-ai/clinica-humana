package com.clinicahumana.clinica_humana.config;

import com.clinicahumana.clinica_humana.model.Cita;
import com.clinicahumana.clinica_humana.model.Usuario;
import com.clinicahumana.clinica_humana.service.CitaService;
import com.clinicahumana.clinica_humana.service.UsuarioService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.security.Principal;
import java.util.List;

/**
 * Pone en el modelo las citas en línea pendientes del panel del usuario,
 * para que la campana de notificaciones aparezca en todas las pantallas.
 */
@ControllerAdvice
public class NotificacionesEnLineaAdvice {

    @Autowired
    private CitaService citaService;

    @Autowired
    private UsuarioService usuarioService;

    @ModelAttribute
    public void agregarNotificaciones(Model model, Principal principal) {
        if (principal == null) {
            return;
        }
        Usuario usuario = usuarioService.buscarPorUsername(principal.getName()).orElse(null);
        if (usuario == null) {
            return;
        }
        List<Cita> visibles = citaService.listarEnLinea().stream()
                .filter(c -> CitaService.puedeVerEnLinea(usuario, c))
                .toList();
        List<Cita> pendientes = visibles.stream()
                .filter(CitaService::estaPendienteEnLinea)
                .toList();
        model.addAttribute("notifEnLineaPendientes", pendientes);
        model.addAttribute("notifEnLineaCount", pendientes.size());
        model.addAttribute("notifEnLineaRecientes", pendientes.stream().limit(5).toList());
    }
}
