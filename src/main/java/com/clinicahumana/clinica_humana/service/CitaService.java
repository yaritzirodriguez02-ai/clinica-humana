package com.clinicahumana.clinica_humana.service;

import com.clinicahumana.clinica_humana.model.AreaClinica;
import com.clinicahumana.clinica_humana.model.Cita;
import com.clinicahumana.clinica_humana.model.DisponibilidadHorario;
import com.clinicahumana.clinica_humana.repository.CitaRepository;
import com.clinicahumana.clinica_humana.repository.DisponibilidadHorarioRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Service
public class CitaService {

    /** Mensaje único de choque de horario solicitado para todos los paneles. */
    public static final String MENSAJE_HORARIO_OCUPADO =
            "El horario seleccionado ya se encuentra ocupado para este médico. Por favor, elija otra hora o fecha.";

    /** Horario clínico oficial de la clínica: 07:00 a 21:00 hrs, de lunes a sábado. */
    public static final java.time.LocalTime APERTURA = java.time.LocalTime.of(7, 0);
    public static final java.time.LocalTime CIERRE = java.time.LocalTime.of(21, 0);
    public static final String MENSAJE_DOMINGO =
            "Los domingos la clínica descansa. Si necesita atención ese día, comuníquese por teléfono para consultar disponibilidad con las especialistas.";
    public static final String MENSAJE_HORARIO_FUERA =
            "Horario no permitido: la atención clínica es de 07:00 a 21:00 hrs.";


    @Autowired
    private CitaRepository citaRepository;

    @Autowired
    private DisponibilidadHorarioRepository disponibilidadRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    /**
     * Candado de la agenda: serializa la verificación de horario y el INSERT.
     * Evita que dos envíos simultáneos del mismo formulario (doble clic) pasen
     * ambos la validación y creen la cita por duplicado.
     */
    private final Object candadoAgenda = new Object();

    public List<Cita> listarTodas() {
        return citaRepository.findAll();
    }

    public Optional<Cita> buscarPorId(Long id) {
        return citaRepository.findById(id);
    }

    public List<Cita> listarPorEspecialidadYFecha(String especialidad, LocalDate fecha) {
        return citaRepository.findByFechaAndEspecialidad(fecha, especialidad);
    }

    public List<Cita> listarPorMedicoYFecha(Long idMedico, LocalDate fecha) {
        return citaRepository.findByMedicoIdUsuarioAndFecha(idMedico, fecha);
    }

    public List<Cita> listarPorPaciente(Long idPaciente) {
        return citaRepository.findByPacienteIdPaciente(idPaciente);
    }

    // ============ Listados de agenda (próximas citas a partir de hoy) ============

    // ============ Citas que llegaron desde el portal en línea ============

    public List<Cita> listarEnLinea() {
        return citaRepository.findByOrigenOrderByFechaCreacionDesc("EN_LINEA");
    }

    /** ¿El usuario puede ver esta cita en línea según su panel? */
    public static boolean puedeVerEnLinea(com.clinicahumana.clinica_humana.model.Usuario u, Cita c) {
        if (u == null || c == null) return false;
        String rol = u.getRol() == null ? "" : u.getRol().toUpperCase();
        if ("ADMIN".equals(rol)) return true;
        if ("PEDIATRA".equals(rol)) return "PEDIATRIA".equalsIgnoreCase(c.getEspecialidad());
        if ("ODONTOLOGIA".equals(rol) || "RECEPCIONISTA".equals(rol)) return "ODONTOLOGIA".equalsIgnoreCase(c.getEspecialidad());
        return false;
    }

    /** ¿Está pendiente de aceptar? */
    public static boolean estaPendienteEnLinea(Cita c) {
        return c != null && !Boolean.TRUE.equals(c.getAceptada())
                && !"CANCELADA".equalsIgnoreCase(c.getEstado());
    }

    public List<Cita> listarProximas(LocalDate fechaDesde) {
        return citaRepository.findByFechaGreaterThanEqualOrderByFechaAscHoraAsc(fechaDesde);
    }

    public List<Cita> listarProximasPorMedico(Long idMedico, LocalDate fechaDesde) {
        return citaRepository.findByMedicoIdUsuarioAndFechaGreaterThanEqualOrderByFechaAscHoraAsc(idMedico, fechaDesde);
    }

    public List<Cita> listarProximasPorEspecialidad(String especialidad, LocalDate fechaDesde) {
        return citaRepository.findByEspecialidadAndFechaGreaterThanEqualOrderByFechaAscHoraAsc(especialidad, fechaDesde);
    }

    public List<Cita> listarPorFecha(LocalDate fecha) {
        return citaRepository.findByFechaOrderByHoraAsc(fecha);
    }

    public Cita agendarCita(Cita cita) {
        // La transacción se ejecuta dentro del candado para que el COMMIT ocurra
        // antes de liberar el bloqueo (y el siguiente envío ya vea la cita guardada).
        synchronized (candadoAgenda) {
            return new TransactionTemplate(transactionManager).execute(status -> guardarCitaValidada(cita));
        }
    }

    /** Valida el horario clínico oficial: 07:00 a 21:00 hrs y sin domingos. */
    public void validarHorarioClinico(LocalDate fecha, java.time.LocalTime hora) {
        if (fecha == null || hora == null) {
            throw new IllegalStateException("La fecha y la hora de la cita son obligatorias.");
        }
        if (fecha.getDayOfWeek() == java.time.DayOfWeek.SUNDAY) {
            throw new IllegalStateException(MENSAJE_DOMINGO);
        }
        if (hora.isBefore(APERTURA) || hora.isAfter(CIERRE)) {
            throw new IllegalStateException(MENSAJE_HORARIO_FUERA);
        }
    }

    private Cita guardarCitaValidada(Cita cita) {
        validarHorarioClinico(cita.getFecha(), cita.getHora());

        // Pediatría solo atiende pacientes de 0 a 15 años
        if ("PEDIATRIA".equalsIgnoreCase(cita.getEspecialidad()) && cita.getPaciente() != null) {
            java.time.LocalDate fn = cita.getPaciente().getFechaNacimiento();
            java.time.LocalDate hoy = java.time.LocalDate.now();
            if (fn == null || fn.isAfter(hoy)
                    || java.time.Period.between(fn, hoy).getYears() > 15) {
                throw new IllegalStateException("El panel de Pediatría solo atiende pacientes de 0 a 15 años.");
            }
        }

        // Los paneles no se mezclan: el paciente debe estar registrado en el área de la especialidad
        AreaClinica areaCita = AreaClinica.paraEspecialidad(cita.getEspecialidad());
        if (areaCita != null && cita.getPaciente() != null
                && cita.getPaciente().getArea() != null
                && cita.getPaciente().getArea() != areaCita) {
            throw new IllegalStateException("El paciente está registrado en el área de "
                    + cita.getPaciente().getArea().getEtiqueta() + ". Regístrelo también en "
                    + areaCita.getEtiqueta() + " para atenderlo en esa especialidad.");
        }

        // Regla de Negocio: Validar que no exista choque de citas en la misma fecha y hora con el mismo médico
        Long idMedico = cita.getMedico().getIdUsuario();
        boolean horarioOcupado = (cita.getIdCita() == null)
                ? citaRepository.existsByMedicoIdUsuarioAndFechaAndHoraAndEstadoNot(
                        idMedico, cita.getFecha(), cita.getHora(), "CANCELADA")
                : citaRepository.existsByMedicoIdUsuarioAndFechaAndHoraAndEstadoNotAndIdCitaNot(
                        idMedico, cita.getFecha(), cita.getHora(), "CANCELADA", cita.getIdCita());

        if (horarioOcupado) {
            throw new IllegalStateException(MENSAJE_HORARIO_OCUPADO);
        }
        validarHorarioNoBloqueado(idMedico, cita.getFecha(), cita.getHora());

        cita.setEstado("PROGRAMADA");
        return citaRepository.save(cita);
    }

    /** Rechaza la cita si la especialista bloqueó ese rango horario. */
    public void validarHorarioNoBloqueado(Long idMedico, LocalDate fecha, java.time.LocalTime hora) {
        for (DisponibilidadHorario b : disponibilidadRepository.findByMedicoIdUsuarioAndFecha(idMedico, fecha)) {
            if ("BLOQUEADO".equalsIgnoreCase(b.getEstado())
                    && !hora.isBefore(b.getHoraInicio()) && hora.isBefore(b.getHoraFin())) {
                throw new IllegalStateException(
                        "El horario seleccionado está bloqueado por la especialista. Por favor, elija otra hora o fecha.");
            }
        }
    }

    @Transactional
    public Cita reprogramarCita(Long idCita, LocalDate nuevaFecha, java.time.LocalTime nuevaHora) {
        validarHorarioClinico(nuevaFecha, nuevaHora);
        Cita cita = citaRepository.findById(idCita)
                .orElseThrow(() -> new IllegalArgumentException("Cita no encontrada con ID: " + idCita));

        boolean horarioOcupado = citaRepository.existsByMedicoIdUsuarioAndFechaAndHoraAndEstadoNotAndIdCitaNot(
                cita.getMedico().getIdUsuario(),
                nuevaFecha,
                nuevaHora,
                "CANCELADA",
                cita.getIdCita()
        );

        if (horarioOcupado) {
            throw new IllegalStateException(MENSAJE_HORARIO_OCUPADO);
        }
        validarHorarioNoBloqueado(cita.getMedico().getIdUsuario(), nuevaFecha, nuevaHora);

        cita.setFecha(nuevaFecha);
        cita.setHora(nuevaHora);
        cita.setEstado("PROGRAMADA");
        return citaRepository.save(cita);
    }

    // Al abrir la consulta, una cita PROGRAMADA pasa a EN_CONSULTA
    @Transactional
    public Cita marcarEnConsulta(Long idCita) {
        Cita cita = citaRepository.findById(idCita)
                .orElseThrow(() -> new IllegalArgumentException("Cita no encontrada con ID: " + idCita));
        if ("PROGRAMADA".equalsIgnoreCase(cita.getEstado())) {
            cita.setEstado("EN_CONSULTA");
            return citaRepository.save(cita);
        }
        return cita;
    }

    // Marca la cita como NO_ASISTIO sin pasar por agendarCita (que fuerza estado PROGRAMADA)
    @Transactional
    public Cita marcarNoAsistio(Long idCita) {
        Cita cita = citaRepository.findById(idCita)
                .orElseThrow(() -> new IllegalArgumentException("Cita no encontrada con ID: " + idCita));
        cita.setEstado("NO_ASISTIO");
        return citaRepository.save(cita);
    }

    // Acepta una cita solicitada en línea (la integra a la agenda de la especialista)
    @Transactional
    public Cita aceptarCita(Long idCita) {
        Cita cita = citaRepository.findById(idCita)
                .orElseThrow(() -> new IllegalArgumentException("Cita no encontrada con ID: " + idCita));
        cita.setAceptada(Boolean.TRUE);
        return citaRepository.save(cita);
    }

    @Transactional
    public void cancelarCita(Long idCita, String motivoCancelacion) {
        Cita cita = citaRepository.findById(idCita)
                .orElseThrow(() -> new IllegalArgumentException("Cita no encontrada con ID: " + idCita));

        String estado = cita.getEstado() == null ? "" : cita.getEstado().trim().toUpperCase();
        if ("COMPLETADA".equals(estado) || "CANCELADA".equals(estado) || "NO_ASISTIO".equals(estado)) {
            throw new IllegalStateException("No se puede cancelar una cita con estado " + estado + ".");
        }

        String motivoLimpio = motivoCancelacion == null ? "" : motivoCancelacion.trim();
        if (motivoLimpio.length() < 5) {
            throw new IllegalArgumentException("El motivo de cancelación es obligatorio y debe tener al menos 5 caracteres.");
        }

        cita.setEstado("CANCELADA");
        cita.setMotivoCancelacion(motivoLimpio.length() > 255 ? motivoLimpio.substring(0, 255) : motivoLimpio);
        citaRepository.save(cita);
    }

    // CU05: Bloqueos y Horarios
    @Transactional
    public DisponibilidadHorario bloquearHorario(DisponibilidadHorario bloqueo) {
        bloqueo.setEstado("BLOQUEADO");
        return disponibilidadRepository.save(bloqueo);
    }

    public List<DisponibilidadHorario> listarDisponibilidadPorMedicoYFecha(Long idMedico, LocalDate fecha) {
        return disponibilidadRepository.findByMedicoIdUsuarioAndFecha(idMedico, fecha);
    }

    public List<DisponibilidadHorario> listarTodosLosBloqueos() {
        return disponibilidadRepository.findAll();
    }

    @Transactional
    public void desbloquearHorario(Long idDisponibilidad) {
        disponibilidadRepository.deleteById(idDisponibilidad);
    }
}