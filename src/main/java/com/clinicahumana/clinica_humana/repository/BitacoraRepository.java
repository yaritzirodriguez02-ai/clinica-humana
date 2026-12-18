package com.clinicahumana.clinica_humana.repository;

import com.clinicahumana.clinica_humana.model.Bitacora;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface BitacoraRepository extends JpaRepository<Bitacora, Long> {
    List<Bitacora> findAllByOrderByFechaHoraDesc();

    List<Bitacora> findByUsernameOrderByFechaHoraDesc(String username);

    List<Bitacora> findByFechaHoraBetweenOrderByFechaHoraDesc(LocalDateTime inicio, LocalDateTime fin);

    List<Bitacora> findByUsernameAndFechaHoraBetweenOrderByFechaHoraDesc(
            String username, LocalDateTime inicio, LocalDateTime fin);
}
