package com.paulolevill.listen.mobile.ui.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthValidationTest {

    @Test
    fun validateLogin_acceptsValidCredentials() {
        assertNull(AuthValidation.validateLogin("paulo@listen.com", "senha123"))
    }

    @Test
    fun validateLogin_trimsEmailBeforeValidating() {
        assertNull(AuthValidation.validateLogin("  paulo@listen.com  ", "senha123"))
    }

    @Test
    fun validateLogin_rejectsBlankEmail() {
        assertEquals(
            "Informe um e-mail válido.",
            AuthValidation.validateLogin("", "senha123")
        )
    }

    @Test
    fun validateLogin_rejectsEmailWithoutAt() {
        assertEquals(
            "Informe um e-mail válido.",
            AuthValidation.validateLogin("paulo.listen.com", "senha123")
        )
    }

    @Test
    fun validateLogin_rejectsEmailWithLeadingAt() {
        assertEquals(
            "Informe um e-mail válido.",
            AuthValidation.validateLogin("@listen.com", "senha123")
        )
    }

    @Test
    fun validateLogin_rejectsEmailWithoutDomainDot() {
        assertEquals(
            "Informe um e-mail válido.",
            AuthValidation.validateLogin("paulo@listen", "senha123")
        )
    }

    @Test
    fun validateLogin_rejectsEmailWithDoubleAt() {
        assertEquals(
            "Informe um e-mail válido.",
            AuthValidation.validateLogin("pa@ulo@listen.com", "senha123")
        )
    }

    @Test
    fun validateLogin_rejectsBlankPassword() {
        assertEquals(
            "Informe sua senha.",
            AuthValidation.validateLogin("paulo@listen.com", "")
        )
    }

    @Test
    fun validateRegister_acceptsValidData() {
        assertNull(
            AuthValidation.validateRegister(
                name = "Paulo Levi",
                email = "paulo@listen.com",
                password = "senha123",
                confirmPassword = "senha123"
            )
        )
    }

    @Test
    fun validateRegister_trimsName() {
        assertNull(
            AuthValidation.validateRegister(
                name = "  Paulo  ",
                email = "paulo@listen.com",
                password = "senha123",
                confirmPassword = "senha123"
            )
        )
    }

    @Test
    fun validateRegister_rejectsShortName() {
        assertEquals(
            "Informe um nome com pelo menos 2 caracteres.",
            AuthValidation.validateRegister(
                name = "P",
                email = "paulo@listen.com",
                password = "senha123",
                confirmPassword = "senha123"
            )
        )
    }

    @Test
    fun validateRegister_rejectsInvalidEmail() {
        assertEquals(
            "Informe um e-mail válido.",
            AuthValidation.validateRegister(
                name = "Paulo",
                email = "invalido",
                password = "senha123",
                confirmPassword = "senha123"
            )
        )
    }

    @Test
    fun validateRegister_rejectsShortPassword() {
        assertEquals(
            "A senha deve ter pelo menos 6 caracteres.",
            AuthValidation.validateRegister(
                name = "Paulo",
                email = "paulo@listen.com",
                password = "abc12",
                confirmPassword = "abc12"
            )
        )
    }

    @Test
    fun validateRegister_rejectsPasswordWithoutLetter() {
        assertEquals(
            "A senha deve conter pelo menos uma letra e um número.",
            AuthValidation.validateRegister(
                name = "Paulo",
                email = "paulo@listen.com",
                password = "123456",
                confirmPassword = "123456"
            )
        )
    }

    @Test
    fun validateRegister_rejectsPasswordWithoutDigit() {
        assertEquals(
            "A senha deve conter pelo menos uma letra e um número.",
            AuthValidation.validateRegister(
                name = "Paulo",
                email = "paulo@listen.com",
                password = "senhaabc",
                confirmPassword = "senhaabc"
            )
        )
    }

    @Test
    fun validateRegister_rejectsConfirmationMismatch() {
        assertEquals(
            "A confirmação de senha não confere.",
            AuthValidation.validateRegister(
                name = "Paulo",
                email = "paulo@listen.com",
                password = "senha123",
                confirmPassword = "senha124"
            )
        )
    }
}