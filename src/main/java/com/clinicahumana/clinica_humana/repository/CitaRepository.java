package com.clinicahumana.clinica_humana.repository;

import com.clinicahumana.clinica_humana.model.Cita;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@Repository
public interface CitaRepository extends JpaRepository<Cita, Long> {
    // Para evitar citas duplicadas en el mismo horario con el mismo especialista
    boolean existsByMedicoIdUsuarioAndFechaAndHoraAndEstadoNot(Long idUsuarioMedico, LocalDate fecha, LocalTime hora, String estado);

    // Variante que excluye la propia cita (para reprogramaciones sin choque consigo misma)
    boolean existsByMedicoIdUsuarioAndFechaAndHoraAndEstadoNotAndIdCitaNot(Long idUsuarioMedico, LocalDate fecha, LocalTime hora, String estado, Long idCita);

    // Para saber si un usuario médico tiene historial de citas (CRUD de personal)
    boolean existsByMedicoIdUsuario(Long idUsuarioMedico);

    List<Cita> findByFechaAndEspecialidad(LocalDate fecha, String especialidad);
    List<Cita> findByMedicoIdUsuarioAndFecha(Long idUsuarioMedico, LocalDate fecha);
    List<Cita> findByPacienteIdPaciente(Long idPaciente);
    List<Cita> findByEstado(String estado);

    // Listados ordenados para la agenda (a partir de una fecha)
    List<Cita> findByFechaGreaterThanEqualOrderByFechaAscHoraAsc(java.time.LocalDate fechaDesde);

    List<Cita> findByMedicoIdUsuarioAndFechaGreaterThanEqualOrderByFechaAscHoraAsc(Long idUsuarioMedico, java.time.LocalDate fechaDesde);

    List<Cita> findByEspecialidadAndFechaGreaterThanEqualOrderByFechaAscHoraAsc(String especialidad, java.time.LocalDate fechaDesde);

    List<Cita> findByFechaOrderByHoraAsc(java.time.LocalDate fecha);

    long countByFecha(java.time.LocalDate fecha);

    // Citas completadas pendientes de cobro por área/especialidad
    List<Cita> findByEspecialidadAndEstadoOrderByFechaAscHoraAsc(String especialidad, String estado);
    long countByEspecialidadAndEstado(String especialidad, String estado);

    // Depuración de registros por área clínica (odontología / pediatría)
    List<Cita> findByEspecialidadIn(java.util.List<String> especialidades);

    List<Cita> findByPacienteIdPacienteAndEspecialidadIn(Long idPaciente, java.util.List<String> especialidades);

    boolean existsByPacienteIdPacienteAndEspecialidadIn(Long idPaciente, java.util.List<String> especialidades);

    // Citas que llegaron desde el portal en línea, de la más reciente a la más antigua
    List<Cita> findByOrigenOrderByFechaCreacionDesc(String origen);
}