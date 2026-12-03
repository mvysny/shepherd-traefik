package com.github.mvysny.shepherd.api

import java.io.IOException
import java.util.Base64

/**
 * A plain-text mail, which [toRfc822] renders for [MailSender.send]:
 *
 * ```
 * Mail(setOf("mavi@vaadin.com"), "[v-herd.app] my-app: build #12 failed", "Build #12 of my-app failed…")
 * ```
 *
 * @property to one address per element, bare: `mavi@vaadin.com`, never `Martin <mavi@vaadin.com>`.
 * @throws IllegalArgumentException if [to] is empty, or a header value would break the header: a line
 * break anywhere, or a comma in an address, which would add a recipient.
 */
public data class Mail(val to: Set<String>, val subject: String, val body: String) {
    init {
        require(to.isNotEmpty()) { "a mail needs a recipient" }
        require(to.none { ',' in it || it.hasLineBreak() }) { "not a bare address: $to" }
        require(!subject.hasLineBreak()) { "the subject holds a line break: $subject" }
    }

    /**
     * The message as Gmail's `users.messages.send` takes it: headers, a blank line and the body, CRLF
     * line ends. The sender's own account fills in `From`.
     */
    public fun toRfc822(): String = listOf(
        "To: ${to.joinToString(", ")}",
        "Subject: ${encodedSubject()}",
        "MIME-Version: 1.0",
        "Content-Type: text/plain; charset=UTF-8",
        "Content-Transfer-Encoding: 8bit",
        "",
        body.lines().joinToString("\r\n"),
    ).joinToString("\r\n")

    /** A header carries ASCII alone; anything else goes as an RFC 2047 encoded word. */
    private fun encodedSubject(): String = if (subject.all { it.code < 128 }) subject else
        "=?UTF-8?B?" + Base64.getEncoder().encodeToString(subject.toByteArray()) + "?="

    private companion object {
        private fun String.hasLineBreak(): Boolean = '\r' in this || '\n' in this
    }
}

/**
 * Sends a [Mail]; [GmailSender] is the box's.
 */
public fun interface MailSender {
    /**
     * Sends [mail], blocking the calling thread until it is handed over.
     * @throws MailRejectedException if the mail service refused the message itself: sending it again
     * fails the same way.
     * @throws IOException if sending failed for any other reason, such as the network or a lapsed
     * token: sending it again may work.
     */
    public fun send(mail: Mail)
}

/**
 * The mail service refused the message itself, say an address it can't parse: sending it again fails
 * the same way.
 */
public class MailRejectedException(message: String) : IOException(message)
