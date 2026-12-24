package com.clinicahumana.clinica_humana.controller;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.net.URI;

/**
 * Manejador del error de tamaño de subida (413). En lugar de la página
 * "Whitelabel Error Page", devuelve al usuario a la pantalla de origen con el
 * mensaje de la condición de la imagen (máximo 8 MB).
 */
@Controller
public class ErrorUploadController implements ErrorController {

    private static final String MENSAJE_LIMITE =
            "La imagen supera el límite de 8 MB. Redúcela e inténtalo de nuevo.";

    @RequestMapping("/error")
    public String manejarError(HttpServletRequest request, RedirectAttributes redirectAttributes) {
        Object status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        int codigo = status instanceof Integer ? (Integer) status : 0;

        if (codigo == 413) {
            redirectAttributes.addFlashAttribute("mensajeError", MENSAJE_LIMITE);
            return "redirect:" + destinoReferer(request);
        }

        // Otros errores: página simple con opción de volver
        return "error";
    }

    /** Toma solo la ruta del Referer si pertenece a la misma aplicación. */
    private String destinoReferer(HttpServletRequest request) {
        String referer = request.getHeader("Referer");
        if (referer != null && !referer.isBlank()) {
            try {
                URI uri = URI.create(referer);
                String ruta = uri.getRawPath();
                if (ruta != null && ruta.startsWith("/") && !ruta.startsWith("//")) {
                    String query = uri.getRawQuery();
                    return query != null && !query.isBlank() ? ruta + "?" + query : ruta;
                }
            } catch (IllegalArgumentException ignored) {
                // Referer inválido: se usa el destino por defecto
            }
        }
        return "/pacientes";
    }
}
