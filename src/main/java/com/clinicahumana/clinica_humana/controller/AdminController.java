package com.clinicahumana.clinica_humana.controller;

import com.clinicahumana.clinica_humana.model.Bitacora;
import com.clinicahumana.clinica_humana.model.Pago;
import com.clinicahumana.clinica_humana.model.Usuario;
import com.clinicahumana.clinica_humana.repository.BitacoraRepository;
import com.clinicahumana.clinica_humana.repository.CitaRepository;
import com.clinicahumana.clinica_humana.repository.EmpleadoRepository;
import com.clinicahumana.clinica_humana.repository.PacienteRepository;
import com.clinicahumana.clinica_humana.repository.PagoRepository;
import com.clinicahumana.clinica_humana.repository.UsuarioRepository;
import com.clinicahumana.clinica_humana.service.BitacoraService;
import com.clinicahumana.clinica_humana.service.ReporteService;
import com.clinicahumana.clinica_humana.service.RespaldoService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/admin")
public class AdminController {

    @Autowired
    private EmpleadoRepository empleadoRepo;

    @Autowired
    private PacienteRepository pacienteRepo;

    @Autowired
    private CitaRepository citaRepo;

    @Autowired
    private PagoRepository pagoRepo;

    @Autowired
    private UsuarioRepository usuarioRepo;

    @Autowired
    private BitacoraRepository bitacoraRepo;

    @Autowired
    private BitacoraService bitacoraService;

    @Autowired
    private ReporteService reporteService;

    @Autowired
    private RespaldoService respaldoService;

    @GetMapping("/dashboard")
    public String dashboard(Model model) {
        LocalDate hoy = LocalDate.now();
        long totalEmpleados = empleadoRepo.count();
        long totalPacientes = pacienteRepo.count();
        long citasHoy = citaRepo.countByFecha(hoy);

        List<Pago> pagosHoy = pagoRepo.findByFechaPagoBetween(hoy.atStartOfDay(), hoy.atTime(23, 59, 59));

        BigDecimal ingresosHoy = pagosHoy.stream()
                .map(Pago::getMontoTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        model.addAttribute("totalEmpleados", totalEmpleados);
        model.addAttribute("totalPacientes", totalPacientes);
        model.addAttribute("citasHoy", citasHoy);
        model.addAttribute("ingresosHoy", ingresosHoy);
        model.addAttribute("empleados", empleadoRepo.findAll());

        // Auditoría de agenda: citas de hoy y próximas citas de la clínica
        model.addAttribute("fechaHoy", hoy);
        model.addAttribute("citasHoyLista", citaRepo.findByFechaOrderByHoraAsc(hoy));
        model.addAttribute("proximasCitas",
                citaRepo.findByFechaGreaterThanEqualOrderByFechaAscHoraAsc(hoy).stream().limit(10).toList());

        return "admin/dashboard";
    }

    // ===================== BITÁCORA =====================

    @GetMapping("/bitacora")
    public String bitacora(@RequestParam(name = "desde", required = false)
                           @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                           @RequestParam(name = "hasta", required = false)
                           @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
                           @RequestParam(name = "usuario", required = false) String usuario,
                           Model model) {
        LocalDateTime inicio = desde != null ? desde.atStartOfDay() : null;
        LocalDateTime fin = hasta != null ? hasta.atTime(23, 59, 59) : null;

        List<Bitacora> eventos = bitacoraRepo.findAllByOrderByFechaHoraDesc().stream()
                .filter(b -> inicio == null || (b.getFechaHora() != null && !b.getFechaHora().isBefore(inicio)))
                .filter(b -> fin == null || (b.getFechaHora() != null && !b.getFechaHora().isAfter(fin)))
                .filter(b -> usuario == null || usuario.isBlank()
                        || (b.getUsername() != null && b.getUsername().equalsIgnoreCase(usuario.trim())))
                .limit(1000)
                .collect(Collectors.toList());

        List<String> usuarios = bitacoraRepo.findAllByOrderByFechaHoraDesc().stream()
                .map(Bitacora::getUsername)
                .filter(u -> u != null && !u.isBlank())
                .distinct()
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .collect(Collectors.toList());

        model.addAttribute("eventos", eventos);
        model.addAttribute("usuarios", usuarios);
        model.addAttribute("filtroDesde", desde);
        model.addAttribute("filtroHasta", hasta);
        model.addAttribute("filtroUsuario", usuario);
        return "admin/bitacora";
    }

    // ===================== REPORTES =====================

    @GetMapping("/reportes")
    public String reportes(@RequestParam(name = "desde", required = false)
                           @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                           @RequestParam(name = "hasta", required = false)
                           @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
                           @RequestParam(name = "idMedico", required = false) Long idMedico,
                           Model model) {
        ReporteService.ResumenReporte resumen = reporteService.generar(desde, hasta, idMedico);

        List<Usuario> medicos = usuarioRepo.findAll().stream()
                .filter(u -> u.getRol() != null
                        && ("PEDIATRA".equalsIgnoreCase(u.getRol()) || "ODONTOLOGIA".equalsIgnoreCase(u.getRol())))
                .sorted(Comparator.comparing(Usuario::getNombreCompleto, String.CASE_INSENSITIVE_ORDER))
                .toList();

        model.addAttribute("resumen", resumen);
        model.addAttribute("medicos", medicos);
        model.addAttribute("filtroDesde", resumen.desde());
        model.addAttribute("filtroHasta", resumen.hasta());
        model.addAttribute("filtroMedico", idMedico);
        return "admin/reportes";
    }

    // ===================== RESPALDO =====================

    @GetMapping("/respaldo")
    public String respaldo() {
        return "admin/respaldo";
    }

    @GetMapping("/respaldo/descargar")
    public ResponseEntity<byte[]> descargarRespaldo(RedirectAttributes redirectAttributes) {
        try {
            byte[] archivo = respaldoService.generarRespaldo();
            String nombre = respaldoService.generarNombreArchivo();
            bitacoraService.registrar("RESPALDO_DESCARGADO", "Descarga de respaldo SQL de la base de datos");
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + nombre + "\"")
                    .contentType(MediaType.parseMediaType("application/sql"))
                    .body(archivo);
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("mensajeError",
                    "No se pudo generar el respaldo: " + e.getMessage());
            return ResponseEntity.status(302).header(HttpHeaders.LOCATION, "/admin/respaldo").build();
        }
    }
}
