package com.paulolevill.listen.mobile.ui.auth

/**
 * Validação local básica dos formulários de autenticação.
 *
 * Espelha os mínimos do contrato real da Listen-Api (AuthService):
 * nome com pelo menos 2 caracteres, e-mail válido com até 200
 * caracteres, senha com pelo menos 6 caracteres contendo letra e
 * número e confirmação idêntica. A validação definitiva é sempre
 * feita pelo servidor; aqui o objetivo é evitar requisições óbvias.
 */
object AuthValidation {

    fun validateLogin(email: String, password: String): String? {
        if (!isValidEmail(email)) return "Informe um e-mail válido."
        if (password.isEmpty()) return "Informe sua senha."
        return null
    }

    fun validateRegister(
        name: String,
        email: String,
        password: String,
        confirmPassword: String
    ): String? {
        if (name.trim().length < MIN_NAME_LENGTH) {
            return "Informe um nome com pelo menos $MIN_NAME_LENGTH caracteres."
        }

        if (!isValidEmail(email)) return "Informe um e-mail válido."

        if (password.length < MIN_PASSWORD_LENGTH) {
            return "A senha deve ter pelo menos $MIN_PASSWORD_LENGTH caracteres."
        }

        if (password.none { it.isLetter() } || password.none { it.isDigit() }) {
            return "A senha deve conter pelo menos uma letra e um número."
        }

        if (password != confirmPassword) {
            return "A confirmação de senha não confere."
        }

        return null
    }

    private fun isValidEmail(email: String): Boolean {
        val trimmed = email.trim()

        if (trimmed.isEmpty() || trimmed.length > MAX_EMAIL_LENGTH) return false

        val atIndex = trimmed.indexOf('@')
        if (atIndex <= 0 || atIndex != trimmed.lastIndexOf('@')) return false

        val domain = trimmed.substring(atIndex + 1)

        return domain.contains('.') &&
            !domain.startsWith('.') &&
            !domain.endsWith('.')
    }

    private const val MIN_NAME_LENGTH = 2
    private const val MIN_PASSWORD_LENGTH = 6
    private const val MAX_EMAIL_LENGTH = 200
}