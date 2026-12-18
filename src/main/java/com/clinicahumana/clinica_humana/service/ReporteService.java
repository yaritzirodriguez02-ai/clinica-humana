package com.clinicahumana.clinica_humana.service;

import com.clinicahumana.clinica_humana.model.Cita;
import com.clinicahumana.clinica_humana.model.ExpedienteOdontopediatrico;
import com.clinicahumana.clinica_humana.model.ExpedientePediatrico;
import com.clinicahumana.clinica_humana.model.Pago;
import com.clinicahumana.clinica_humana.repository.CitaRepository;
import com.clinicahumana.clinica_humana.repository.ExpedienteOdontopediatricoRepository;
import com.clinicahumana.clinica_humana.repository.ExpedientePediatricoRepository;
import com.clinicahumana.clinica_humana.repository.PagoRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Cifras para el módulo de reportes del administrador:
 * citas por estado, consultas atendidas, ingresos y diagnósticos más frecuentes.
 */
@Service
public class ReporteService {

    public record DiagnosticoConteo(String diagnostico, long total) {
    }

    public record ResumenReporte(LocalDate desde, LocalDate hasta, Long idMedico,
                                 Map<String, Long> citasPorEstado, long totalCitas,
                                 long consultasAtendidas, BigDecimal ingresos,
                                 List<DiagnosticoConteo> diagnosticosFrecuentes,
                                 List<Cita> citas) {
    }

    @Autowired
    private CitaRepository citaRepo;

    @Autowired
    private PagoRepository pagoRepo;

    @Autowired
    private ExpedientePediatricoRepository expPedRepo;

    @Autowired
    private ExpedienteOdontopediatricoRepository expOdontoRepo;

    public ResumenReporte generar(LocalDate desde, LocalDate hasta, Long idMedico) {
        LocalDate inicio = desde != null ? desde : LocalDate.now().withDayOfMonth(1);
        LocalDate fin = hasta != null ? hasta : LocalDate.now();
        if (inicio.isAfter(fin)) {
            LocalDate tmp = inicio;
            inicio = fin;
            fin = tmp;
        }
        final LocalDate d = inicio;
        final LocalDate h = fin;

        List<Cita> citas = citaRepo.findAll().stream()
                .filter(c -> c.getFecha() != null && !c.getFecha().isBefore(d) && !c.getFecha().isAfter(h))
                .filter(c -> idMedico == null
                        || (c.getMedico() != null && idMedico.equals(c.getMedico().getIdUsuario())))
                .sorted(Comparator.comparing(Cita::getFecha).thenComparing(Cita::getHora))
                .toList();

        Map<String, Long> porEstado = new LinkedHashMap<>();
        for (String e : List.of("PROGRAMADA", "EN_CONSULTA", "COMPLETADA", "CANCELADA", "NO_ASISTIO")) {
            porEstado.put(e, 0L);
        }
        for (Cita c : citas) {
            String estado = c.getEstado() == null ? "SIN_ESTADO" : c.getEstado().toUpperCase();
            porEstado.merge(estado, 1L, Long::sum);
        }

        List<ExpedientePediatrico> ped = expPedRepo.findAll().stream()
                .filter(e -> e.getFechaAtencion() != null)
                .filter(e -> {
                    LocalDate f = e.getFechaAtencion().toLocalDate();
                    return !f.isBefore(d) && !f.isAfter(h);
                })
                .filter(e -> idMedico == null
                        || (e.getMedico() != null && idMedico.equals(e.getMedico().getIdUsuario())))
                .toList();

        List<ExpedienteOdontopediatrico> odonto = expOdontoRepo.findAll().stream()
                .filter(e -> e.getFechaAtencion() != null)
                .filter(e -> {
                    LocalDate f = e.getFechaAtencion().toLocalDate();
                    return !f.isBefore(d) && !f.isAfter(h);
                })
                .filter(e -> idMedico == null
                        || (e.getMedico() != null && idMedico.equals(e.getMedico().getIdUsuario())))
                .toList();

        long consultasAtendidas = ped.size() + odonto.size();

        Map<String, Long> conteoDiag = new LinkedHashMap<>();
        for (ExpedientePediatrico e : ped) {
            sumarDiagnostico(conteoDiag, e.getDiagnostico());
        }
        for (ExpedienteOdontopediatrico e : odonto) {
            sumarDiagnostico(conteoDiag, e.getDiagnosticoDental());
        }
        List<DiagnosticoConteo> topDiag = new ArrayList<>();
        conteoDiag.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed()
                        .thenComparing(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER)))
                .limit(10)
                .forEach(en -> topDiag.add(new DiagnosticoConteo(en.getKey(), en.getValue())));

        BigDecimal ingresos = pagoRepo.findAll().stream()
                .filter(p -> p.getFechaPago() != null)
                .filter(p -> {
                    LocalDate f = p.getFechaPago().toLocalDate();
                    return !f.isBefore(d) && !f.isAfter(h);
                })
                .filter(p -> idMedico == null
                        || (p.getMedico() != null && idMedico.equals(p.getMedico().getIdUsuario())))
                .map(Pago::getMontoTotal)
                .filter(m -> m != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return new ResumenReporte(inicio, fin, idMedico, porEstado, citas.size(),
                consultasAtendidas, ingresos, topDiag, citas);
    }

    private void sumarDiagnostico(Map<String, Long> mapa, String diagnostico) {
        if (diagnostico == null) {
            return;
        }
        String clave = diagnostico.trim().replaceAll("\\s+", " ");
        if (clave.isEmpty()) {
            return;
        }
        if (clave.length() > 120) {
            clave = clave.substring(0, 120) + "…";
        }
        mapa.merge(clave, 1L, Long::sum);
    }
}
