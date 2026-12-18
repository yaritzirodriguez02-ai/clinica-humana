package com.clinicahumana.clinica_humana.validation;

/**
 * Regla única de contraseñas del sistema:
 * mínimo 8 caracteres, al menos una letra, un número y un símbolo.
 */
public final class PasswordPolicy {

    public static final String MENSAJE =
            "La contraseña debe tener al menos 8 caracteres y incluir una letra, un número y un símbolo.";

    private PasswordPolicy() {
    }

    public static boolean esValida(String password) {
        if (password == null || password.length() < 8) {
            return false;
        }
        boolean letra = false;
        boolean numero = false;
        boolean simbolo = false;
        for (char c : password.toCharArray()) {
            if (Character.isLetter(c)) {
                letra = true;
            } else if (Character.isDigit(c)) {
                numero = true;
            } else if (!Character.isWhitespace(c)) {
                simbolo = true;
            }
        }
        return letra && numero && simbolo;
    }
}
