package com.github.mvysny.shepherd.web.backend

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.expect

class MailTest {
    @Test fun rfc822() {
        val mail = Mail(setOf("mavi@vaadin.com", "foo@vaadin.com"), "[v-herd.app] my-app: build #12 failed", "Line one\nLine two")
        expect("To: mavi@vaadin.com, foo@vaadin.com\r\n" +
                "Subject: [v-herd.app] my-app: build #12 failed\r\n" +
                "MIME-Version: 1.0\r\n" +
                "Content-Type: text/plain; charset=UTF-8\r\n" +
                "Content-Transfer-Encoding: 8bit\r\n" +
                "\r\n" +
                "Line one\r\nLine two") { mail.toRfc822() }
    }

    @Test fun nonAsciiSubjectIsAnEncodedWord() {
        val mail = Mail(setOf("mavi@vaadin.com"), "Žltá", "Body: Žltá")
        expect(true) { "\r\nSubject: =?UTF-8?B?xb1sdMOh?=\r\n" in mail.toRfc822() }
        expect(true) { mail.toRfc822().endsWith("Body: Žltá") }
    }

    @Test fun headerInjectionIsRefused() {
        assertThrows<IllegalArgumentException> { Mail(setOf(), "s", "b") }
        assertThrows<IllegalArgumentException> { Mail(setOf("a@b.c\r\nBcc: x@y.z"), "s", "b") }
        assertThrows<IllegalArgumentException> { Mail(setOf("a@b.c, x@y.z"), "s", "b") }
        assertThrows<IllegalArgumentException> { Mail(setOf("a@b.c"), "s\nBcc: x@y.z", "b") }
    }
}
