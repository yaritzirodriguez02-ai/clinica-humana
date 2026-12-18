package com.clinicahumana.clinica_humana.config;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.multipart.support.MultipartFilter;
import com.clinicahumana.clinica_humana.service.BitacoraService;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new EncoderCompatible();
    }

    /**
     * Encoder tolerante: el DelegatingPasswordEncoder de Spring exige que la contraseña
     * guardada lleve prefijo ({bcrypt}). Las cuentas sembradas por versiones
     * anteriores quedaron en la BD con el hash bcrypt "pelado" ($2a$10$...), que se sigue
     * aceptando. Las contraseñas en texto plano ya NO se aceptan: las heredadas se
     * migraron a BCrypt al arrancar (DataInitializer).
     */
    static class EncoderCompatible implements PasswordEncoder {

        private final PasswordEncoder delegating = PasswordEncoderFactories.createDelegatingPasswordEncoder();
        private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();

        @Override
        public String encode(CharSequence rawPassword) {
            // Las cuentas nuevas se guardan con prefijo {bcrypt}
            return delegating.encode(rawPassword);
        }

        @Override
        public boolean matches(CharSequence rawPassword, String encodedPassword) {
            if (rawPassword == null || encodedPassword == null) {
                return false;
            }
            String guardada = encodedPassword.trim();
            if (guardada.startsWith("{")) {
                return delegating.matches(rawPassword, guardada);
            }
            if (guardada.matches("^\\$2[aby]\\$\\d{2}\\$.*")) {
                return bcrypt.matches(rawPassword, guardada);
            }
            // Contraseña en texto plano (legada): ya no se acepta
            return false;
        }
    }

    /**
     * Procesa los formularios multipart (subida de fotos) ANTES de la seguridad,
     * para que el token CSRF viaje dentro del formulario sin ser rechazado.
     */
    @Bean
    public FilterRegistrationBean<MultipartFilter> multipartFilter() {
        FilterRegistrationBean<MultipartFilter> registro = new FilterRegistrationBean<>(new MultipartFilter());
        // -101: justo antes de la cadena de Spring Security (orden -100)
        registro.setOrder(-101);
        return registro;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, BitacoraService bitacoraService) throws Exception {
        http
            .authorizeHttpRequests(auth -> auth
                // Portada de entrada (elección de panel: Pediatría / Odontología) y recursos estáticos
                .requestMatchers("/", "/entrar/**", "/img/**", "/css/**", "/js/**", "/images/**", "/portal-citas/**").permitAll()
                // Página de error: nunca debe exigir sesión (si no, un fallo se convierte en 403)
                .requestMatchers("/error").permitAll()

                // Portal Público de Citas para Tutores (agendamiento en línea SIN sesión):
                // incluye /public/agendar-cita y sus endpoints JSON de médicos y horarios ocupados
                .requestMatchers("/public/**").permitAll()
                // Panel de administración y gestión de personal: EXCLUSIVO de ADMIN
                .requestMatchers("/admin/**", "/empleados/**").hasRole("ADMIN")

                // Módulo CU01 (Pacientes y Tutores): Acceso para todos los roles autorizados
                .requestMatchers("/pacientes/**").hasAnyRole("RECEPCIONISTA", "ADMIN", "PEDIATRA", "ODONTOLOGIA")
                
                // Módulo CU02 (Citas / Agenda): Acceso por rol, sin cruce entre paneles clínicos
                .requestMatchers("/citas/**").hasAnyRole("PEDIATRA", "ODONTOLOGIA", "RECEPCIONISTA", "ADMIN")
                
                // Módulo CU03 (Consulta Pediátrica): Pediatra y Admin
                .requestMatchers("/consultas/pediatria/**").hasAnyRole("PEDIATRA", "ADMIN")
                
                // Módulo CU04 (Consulta Odontológica): Odontóloga/CISO y Admin
                .requestMatchers("/consultas/odontologia/**").hasAnyRole("ODONTOLOGIA", "ADMIN")
                
                // Apertura de expediente desde la agenda (/consultas/atender/{id}): solo personal médico
                .requestMatchers("/consultas/atender/**").hasAnyRole("PEDIATRA", "ODONTOLOGIA", "ADMIN")

                // Recetas médicas: solo personal médico (Recepción no emite recetas)
                .requestMatchers("/recetas/**").hasAnyRole("PEDIATRA", "ODONTOLOGIA", "ADMIN")

                // Informes en hoja membretada de CISO: la odontóloga/CISO los redacta,
                // recepción los consulta/imprime y el administrador tiene acceso total
                .requestMatchers("/informes/**").hasAnyRole("ODONTOLOGIA", "ADMIN")

                // Carnet de citas del consultorio (CISO): lo imprime la odontóloga/CISO,
                // recepción y el administrador también pueden reimprimirlo
                .requestMatchers("/carnets/**").hasAnyRole("ODONTOLOGIA", "ADMIN")

                // Limpieza de registros por área: odontología/CISO y recepción comparten el
                // área dental, pediatría administra la suya y el admin controla ambas
                .requestMatchers("/registros/**").hasAnyRole("ODONTOLOGIA", "PEDIATRA", "ADMIN")

                // Catálogo de medicamentos (Vademécum interno): personal médico y admin
                .requestMatchers("/medicamentos/**").hasAnyRole("PEDIATRA", "ODONTOLOGIA", "ADMIN")

                // Módulo CU06 (Cobros, Caja y Corte): cada panel maneja sus propios cobros.
                // Pediatra cobra dentro de su panel; recepción solo odontología; admin ve todo (con filtro).
                .requestMatchers("/pagos/**").hasAnyRole("RECEPCIONISTA", "PEDIATRA", "ODONTOLOGIA", "ADMIN")

                // Horarios: las doctoras bloquean y desbloquean su disponibilidad; el admin supervisa
                .requestMatchers("/horarios/**").hasAnyRole("PEDIATRA", "ODONTOLOGIA", "ADMIN")
                
                // El resto de rutas requiere sesión iniciada
                .anyRequest().authenticated()
            )
            .formLogin(login -> login
                .loginPage("/login")
                .successHandler((request, response, authentication) -> {
                    // Verifica que el usuario corresponda al panel desde el que intenta entrar.
                    // Así, un médico de otra especialidad no puede iniciar sesión en la tarjeta equivocada.
                    String panel = request.getParameter("panel");
                    java.util.Set<String> roles = authentication.getAuthorities().stream()
                            .map(a -> a.getAuthority().replace("ROLE_", "").toUpperCase())
                            .collect(java.util.stream.Collectors.toSet());
                    boolean isPediatra = roles.contains("PEDIATRA");
                    boolean isOdontologia = roles.contains("ODONTOLOGIA");
                    boolean isRecepcion = roles.contains("RECEPCIONISTA");
                    boolean isAdmin = roles.contains("ADMIN");

                    boolean permitido;
                    if ("PEDIATRIA".equalsIgnoreCase(panel)) {
                        permitido = isPediatra;
                    } else if ("ODONTOLOGIA".equalsIgnoreCase(panel)) {
                        permitido = isOdontologia || isRecepcion;
                    } else if ("ADMIN".equalsIgnoreCase(panel)) {
                        permitido = isAdmin;
                    } else if ("RECEPCION".equalsIgnoreCase(panel)) {
                        permitido = isRecepcion;
                    } else {
                        permitido = true;
                    }

                    if (!permitido) {
                        // Cierra la sesión recién creada y vuelve a la tarjeta correcta con aviso
                        SecurityContextHolder.clearContext();
                        jakarta.servlet.http.HttpSession sesion = request.getSession(false);
                        if (sesion != null) {
                            sesion.invalidate();
                        }
                        String destino;
                        if ("ODONTOLOGIA".equalsIgnoreCase(panel)) {
                            destino = "/entrar/ODONTOLOGIA";
                        } else if ("PEDIATRIA".equalsIgnoreCase(panel)) {
                            destino = "/entrar/PEDIATRIA";
                        } else if ("ADMIN".equalsIgnoreCase(panel)) {
                            destino = "/entrar/admin";
                        } else {
                            destino = "/entrar/recepcion";
                        }
                        response.sendRedirect(destino + "?equivocada=1");
                        return;
                    }

                    if (isAdmin) {
                        bitacoraService.registrarPara(authentication.getName(),
                                roles.contains("ADMIN") ? "ADMIN" : String.join(",", roles),
                                "INICIO_SESION", "Inicio de sesión en el panel ADMIN");
                        response.sendRedirect("/admin/dashboard");
                    } else {
                        bitacoraService.registrarPara(authentication.getName(), String.join(",", roles),
                                "INICIO_SESION", "Inicio de sesión en panel "
                                        + (panel == null || panel.isBlank() ? "PRINCIPAL" : panel.toUpperCase()));
                        response.sendRedirect("/citas");
                    }
                })
                .failureHandler((request, response, exception) -> {
                    // Un login fallido vuelve al mismo panel desde el que se intentó entrar
                    String panel = request.getParameter("panel");
                    try {
                        String usuarioFallido = request.getParameter("username");
                        bitacoraService.registrarPara(usuarioFallido, null, "INICIO_FALLIDO",
                                "Intento fallido de inicio de sesión");
                    } catch (Exception ignored) {
                    }
                    String destino;
                    if ("ODONTOLOGIA".equalsIgnoreCase(panel)) {
                        destino = "/entrar/ODONTOLOGIA";
                    } else if ("PEDIATRIA".equalsIgnoreCase(panel)) {
                        destino = "/entrar/PEDIATRIA";
                    } else if ("ADMIN".equalsIgnoreCase(panel)) {
                        destino = "/entrar/admin";
                    } else if ("RECEPCION".equalsIgnoreCase(panel)) {
                        destino = "/entrar/recepcion";
                    } else {
                        destino = "/entrar/recepcion";
                    }
                    response.sendRedirect(destino + "?error");
                })
                .permitAll()
            )
            .logout(logout -> logout
                .logoutUrl("/logout")
                .logoutSuccessUrl("/")
                .permitAll()
            )
            // CSRF activo para el área autenticada. El portal público (/public/**) se exime
            // porque es anónimo y sus endpoints JSON provocan rotación del token CSRF, lo que
            // dejaba obsoleto el token del formulario y generaba 403 al enviar la cita.
            .csrf(csrf -> csrf.ignoringRequestMatchers("/public/**"))
            .headers(headers -> headers.frameOptions(frame -> frame.disable()));

        return http.build();
    }
}