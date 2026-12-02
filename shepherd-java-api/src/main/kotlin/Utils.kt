package com.github.mvysny.shepherd.api

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import org.zeroturnaround.exec.MessageLogger
import org.zeroturnaround.exec.MessageLoggers
import org.zeroturnaround.exec.ProcessExecutor
import org.zeroturnaround.exec.ProcessResult
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import kotlin.io.path.deleteIfExists
import kotlin.io.path.inputStream
import kotlin.io.path.name

/**
 * Runs given [command], awaits until the command succeeds, then returns stdout. Fails with an exception on non-zero exit code.
 *
 * Example: `exec("ls", "-la")`
 * @throws ExecException if the command fails
 */
internal fun exec(vararg command: String): String = exec(command.toList(), command.toList(), MessageLoggers.DEBUG)

/**
 * Runs [command] as [exec] does, for a command line that carries secrets: a failure reports
 * [shownCommand] instead, and zt-exec doesn't log the command line at all.
 *
 * Example: `execSecret(listOf("docker", "run", "-e", "DB_PASSWORD=x", …), listOf("docker", "run", "-e", "DB_PASSWORD=***", …))`
 * @throws ExecException if the command fails
 */
internal fun execSecret(command: List<String>, shownCommand: List<String>): String =
    exec(command, shownCommand, MessageLoggers.NOP)

/**
 * Runs [command] as [exec] does, with [stdin] piped into the command's standard input up to its end.
 *
 * Example: `exec(listOf("docker", "run", "-i", "shepherd-runtime", "tar", "-x", "-C", "/"), slug)`
 * @throws ExecException if the command fails
 */
internal fun exec(command: List<String>, stdin: InputStream): String =
    exec(command, command, MessageLoggers.DEBUG, stdin)

private fun exec(command: List<String>, shownCommand: List<String>, messageLogger: MessageLogger, stdin: InputStream? = null): String {
    val executor = ProcessExecutor().command(command)
        .setMessageLogger(messageLogger)
        .readOutput(true)
    if (stdin != null) {
        executor.redirectInput(stdin)
    }
    val result: ProcessResult = executor.execute()
    if (result.exitValue != 0) {
        throw ExecException(shownCommand, result.exitValue, result.outputString())
    }
    return result.outputString()
}

/**
 * @property command the command that was run, secrets redacted (see [execSecret])
 * @property exitValue [ProcessResult.exitValue]
 * @property output [ProcessResult.outputString]. Will include both stdout and stderr.
 */
public class ExecException(public val command: List<String>, public val exitValue: Int, public val output: String) : IOException("${command.joinToString(" ")} failed with exit code $exitValue: $output")

private val whitespaces = "\\s+".toRegex()

internal fun String.splitByWhitespaces(): List<String> =
    split(whitespaces)

/**
 * JSON serialization/deserialization utility class.
 */
@OptIn(ExperimentalSerializationApi::class)
public object JsonUtils {
    private val jsonPrettyPrint = Json { prettyPrint = true }
    public fun getJson(prettyPrint: Boolean): Json = if (prettyPrint) jsonPrettyPrint else Json

    public inline fun <reified T> fromJson(json: String): T = Json.decodeFromString(json)

    public inline fun <reified T> fromFile(file: Path): T = try {
        file.inputStream().use {
            Json.decodeFromStream<T>(it.buffered())
        }
    } catch (e: SerializationException) {
        throw IOException("Failed to decode $file as JSON: '${file.toFile().readText()}'", e)
    }

    /**
     * Saves [obj] as a JSON to given [file], atomically (see [writeAtomically]). Pretty-prints the
     * JSON by default; override via the [prettyPrint] parameter.
     */
    public inline fun <reified T> saveToFile(obj: T, file: Path, prettyPrint: Boolean = true) {
        writeAtomically(file, getJson(prettyPrint).encodeToString<T>(obj).toByteArray())
    }

    /**
     * Replaces [file] with [content] so that a reader sees either the old file or the new one,
     * never a torn one, even across a crash: the content goes to a temp file beside [file], is
     * flushed to disk, then renamed over [file]. The file ends up `rw-------`.
     *
     * The temp file is named `.<name>.<random>.tmp`, never `*.json`, so a [ProjectFolder] listing
     * skips it.
     */
    @PublishedApi
    internal fun writeAtomically(file: Path, content: ByteArray) {
        val tmp = Files.createTempFile(file.toAbsolutePath().parent, ".${file.name}.", ".tmp")
        try {
            FileChannel.open(tmp, StandardOpenOption.WRITE).use { channel ->
                val buffer = ByteBuffer.wrap(content)
                while (buffer.hasRemaining()) {
                    channel.write(buffer)
                }
                channel.force(true)
            }
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: Throwable) {
            tmp.deleteIfExists()
            throw e
        }
    }

    public inline fun <reified T> toJson(obj: T, prettyPrint: Boolean = true): String =
        getJson(prettyPrint).encodeToString<T>(obj)
}

public fun String.containsWhitespaces(): Boolean = any { it.isWhitespace() }
