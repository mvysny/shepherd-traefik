package com.github.mvysny.shepherd.web.backend

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.createDirectories
import kotlin.io.path.div
import kotlin.io.path.getPosixFilePermissions
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.writeText
import kotlin.test.expect

class UtilsTest {
    @Test fun exec() {
        val stdout = exec("ls", "-la")
        expect(true, stdout) { stdout.contains("build.gradle.kts") }
    }

    @Test fun execFailure() {
        val ex = assertThrows<ExecException> { exec("ls", "no-such-file") }
        expect(listOf("ls", "no-such-file")) { ex.command }
        expect(2) { ex.exitValue }
        expect(true, ex.output) { ex.output.contains("no-such-file") }
    }

    @Test fun execSecretFailureShowsTheRedactedCommand() {
        val ex = assertThrows<ExecException> { execSecret(listOf("ls", "s3cret"), listOf("ls", "***")) }
        expect(listOf("ls", "***")) { ex.command }
        expect(false, ex.message) { ex.message!!.substringBefore(" failed with").contains("s3cret") }
    }

    @Test fun jsonFileRoundTrip(@TempDir dir: Path) {
        val file = dir / "project.json"
        JsonUtils.saveToFile(fakeProject, file, prettyPrint = false)
        expect(fakeProject.toJson()) { file.toFile().readText() }
        expect(fakeProject) { JsonUtils.fromFile<Project>(file) }
        expect(fakeProject) { JsonUtils.fromJson<Project>(JsonUtils.toJson(fakeProject)) }
    }

    @Test fun saveToFileReplacesAtomically(@TempDir dir: Path) {
        val file = dir / "project.json"
        file.writeText("old content, longer than the new one".repeat(100))
        JsonUtils.saveToFile(fakeProject, file)
        expect(fakeProject) { JsonUtils.fromFile<Project>(file) }
        expect(listOf("project.json")) { dir.listDirectoryEntries().map { it.name } } // no temp file left behind
        expect("rw-------") { PosixFilePermissions.toString(file.getPosixFilePermissions()) }
    }

    @Test fun saveToFileLeavesNoTempFileOnFailure(@TempDir dir: Path) {
        val file = dir / "project.json"
        file.createDirectories() // a non-empty directory can't be replaced by a file
        (file / "child").writeText("")
        assertThrows<IOException> { JsonUtils.saveToFile(fakeProject, file) }
        expect(listOf("project.json")) { dir.listDirectoryEntries().map { it.name } }
    }

    @Test fun invalidJsonFile(@TempDir dir: Path) {
        val file = dir / "project.json"
        file.writeText("{\"id\": ")
        val ex = assertThrows<IOException> { JsonUtils.fromFile<Project>(file) }
        expect("Failed to decode $file as JSON: '{\"id\": '") { ex.message }
    }

    @Test fun containsWhitespaces() {
        expect(false) { "foo".containsWhitespaces() }
        expect(true) { "foo bar".containsWhitespaces() }
        expect(listOf("a", "b", "c")) { "a  b\tc".splitByWhitespaces() }
    }
}
