package com.clinicahumana.clinica_humana.service;

import com.clinicahumana.clinica_humana.model.Bitacora;
import com.clinicahumana.clinica_humana.model.Usuario;
import com.clinicahumana.clinica_humana.repository.BitacoraRepository;
import com.clinicahumana.clinica_humana.repository.UsuarioRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;

/**
 * Guarda los eventos de auditoría en la tabla bitacora.
 * Nunca interrumpe la operación principal: si el registro falla, solo se ignora.
 */
@Service
public class BitacoraService {

    @Autowired
    private BitacoraRepository bitacoraRepository;

    @Autowired
    private UsuarioRepository usuarioRepository;

    public void registrar(String accion, String detalle) {
        registrar(accion, detalle, null, null);
    }

    public void registrar(String accion, String detalle, String entidad, String idEntidad) {
        String username = null;
        String rol = null;
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated()
                    && auth.getName() != null && !"".equals(auth.getName())
                    && !"anonymousUser".equals(auth.getName())) {
                username = auth.getName();
                Usuario u = usuarioRepository.findByUsername(username).orElse(null);
                rol = u != null ? u.getRol() : null;
            }
        } catch (Exception ignored) {
        }
        registrarPara(username, rol, accion, detalle, entidad, idEntidad);
    }

    public void registrarPara(String username, String rol, String accion, String detalle) {
        registrarPara(username, rol, accion, detalle, null, null);
    }

    public void registrarPara(String username, String rol, String accion, String detalle,
                              String entidad, String idEntidad) {
        try {
            Bitacora b = new Bitacora();
            b.setFechaHora(LocalDateTime.now());
            b.setUsername(username);
            b.setRol(rol);
            b.setAccion(accion);
            b.setDetalle(detalle != null && detalle.length() > 500 ? detalle.substring(0, 500) : detalle);
            b.setEntidad(entidad);
            b.setIdEntidad(idEntidad);
            b.setIp(ipActual());
            bitacoraRepository.save(b);
        } catch (Exception ignored) {
            // La auditoría nunca debe bloquear la operación del usuario
        }
    }

    private String ipActual() {
        try {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
                HttpServletRequest request = attrs.getRequest();
                String forwarded = request.getHeader("X-Forwarded-For");
                if (forwarded != null && !forwarded.isBlank()) {
                    return forwarded.split(",")[0].trim();
                }
                return request.getRemoteAddr();
            }
        } catch (Exception ignored) {
        }
        return null;
    }
}
