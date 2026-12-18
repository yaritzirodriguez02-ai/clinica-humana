package com.clinicahumana.clinica_humana.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * Genera un volcado SQL (.sql) de toda la base de datos usando JDBC:
 * estructura (CREATE TABLE) y datos (INSERT). No depende de herramientas externas.
 */
@Service
public class RespaldoService {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    public String generarNombreArchivo() {
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        return "respaldo_clinica_humana_" + stamp + ".sql";
    }

    public byte[] generarRespaldo() throws Exception {
        StringBuilder sql = new StringBuilder();
        sql.append("-- Respaldo generado por Clínica Humana\n");
        sql.append("-- Fecha: ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))).append("\n");
        sql.append("-- Restauración manual: phpMyAdmin > Importar > seleccionar este archivo\n\n");
        sql.append("SET FOREIGN_KEY_CHECKS = 0;\n");
        sql.append("SET NAMES utf8mb4;\n\n");

        List<String> tablas = jdbcTemplate.query(
                "SHOW FULL TABLES WHERE Table_type = 'BASE TABLE'",
                (rs, rowNum) -> rs.getString(1));

        // Se ordena para que el volcado sea reproducible
        tablas.sort(String.CASE_INSENSITIVE_ORDER);

        for (String tabla : tablas) {
            String tablaSegura = tabla.replace("`", "``");
            Map<String, Object> createRow = jdbcTemplate.queryForMap("SHOW CREATE TABLE `" + tablaSegura + "`");
            Object createSql = createRow.values().stream()
                    .filter(v -> v instanceof String s && s.toUpperCase().startsWith("CREATE TABLE"))
                    .findFirst().orElse(null);
            sql.append("-- ----------------------------------------------------------\n");
            sql.append("-- Tabla: ").append(tabla).append("\n");
            sql.append("-- ----------------------------------------------------------\n");
            sql.append("DROP TABLE IF EXISTS `").append(tablaSegura).append("`;\n");
            if (createSql != null) {
                sql.append(createSql).append(";\n\n");
            }

            volcarDatos(tabla, sql);
            sql.append("\n");
        }

        sql.append("SET FOREIGN_KEY_CHECKS = 1;\n");
        return sql.toString().getBytes(StandardCharsets.UTF_8);
    }

    private void volcarDatos(String tabla, StringBuilder sql) throws Exception {
        String tablaSegura = tabla.replace("`", "``");
        try (Connection con = dataSource.getConnection();
             Statement st = con.createStatement();
             ResultSet rs = st.executeQuery("SELECT * FROM `" + tablaSegura + "`")) {
            ResultSetMetaData meta = rs.getMetaData();
            int columnas = meta.getColumnCount();

            StringBuilder cabecera = new StringBuilder();
            for (int i = 1; i <= columnas; i++) {
                if (i > 1) {
                    cabecera.append(", ");
                }
                cabecera.append("`").append(meta.getColumnName(i).replace("`", "``")).append("`");
            }

            while (rs.next()) {
                StringBuilder insert = new StringBuilder();
                insert.append("INSERT INTO `").append(tablaSegura).append("` (")
                        .append(cabecera).append(") VALUES (");
                for (int i = 1; i <= columnas; i++) {
                    if (i > 1) {
                        insert.append(", ");
                    }
                    insert.append(valorSql(rs.getObject(i)));
                }
                insert.append(");\n");
                sql.append(insert);
            }
        }
    }

    private String valorSql(Object valor) {
        if (valor == null) {
            return "NULL";
        }
        if (valor instanceof Number) {
            return valor.toString();
        }
        if (valor instanceof byte[] bytes) {
            StringBuilder hex = new StringBuilder("0x");
            for (byte b : bytes) {
                hex.append(String.format("%02X", b));
            }
            return hex.toString();
        }
        if (valor instanceof Boolean b) {
            return b ? "1" : "0";
        }
        String texto = valor.toString();
        texto = texto.replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\u0000", "\\0");
        return "'" + texto + "'";
    }
}
