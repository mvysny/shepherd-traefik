package com.github.mvysny.shepherd.web.security

import com.github.mvysny.shepherd.web.AbstractAppTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import kotlin.io.path.div
import kotlin.io.path.getPosixFilePermissions
import kotlin.io.path.readText
import kotlin.test.expect

class UserRegistryTest : AbstractAppTest() {
    @Test fun createPasswordlessUserWorks() {
        val user = User("foo@bar.baz", "John Doe", setOf(UserRoles.USER))
        UserRegistry.get().create(user)
        UserRegistry.get().delete("mavi@vaadin.com")
        UserRegistry.get().delete("user@vaadin.com")
        expect(listOf(user)) { UserRegistry.get().getUsers() }
        expect(user) { UserRegistry.get().findByEmail("foo@bar.baz") }
    }

    @Test fun createExistingUserFails() {
        UserRegistry.get().create(User("twice@vaadin.com", "Twice", setOf(UserRoles.USER)))
        try {
            val ex = assertThrows<IllegalArgumentException> {
                UserRegistry.get().create(User("twice@vaadin.com", "Twice", setOf(UserRoles.USER)))
            }
            expect("User twice@vaadin.com already exists.") { ex.message }
        } finally {
            UserRegistry.get().delete("twice@vaadin.com")
        }
    }

    @Test fun persistsToFile(@TempDir dir: Path) {
        val file = dir / "users.json"
        val seed = { User("boss@vaadin.com", "Boss", setOf(UserRoles.USER, UserRoles.ADMIN)) }
        val registry = UserRegistry(file, seed)
        expect(listOf("boss@vaadin.com")) { registry.getUsers().map { it.email } } // the seeded admin

        registry.create(User("foo@bar.baz", "Foo", setOf(UserRoles.USER)))
        registry.update(User("foo@bar.baz", "Bar", setOf(UserRoles.USER, UserRoles.ADMIN)))
        val reloaded = UserRegistry(file, seed).findByEmail("foo@bar.baz")!!
        expect("Bar") { reloaded.name }
        expect(true) { reloaded.isAdmin }
        expect(setOf("boss@vaadin.com", "foo@bar.baz")) { UserRegistry(file, seed).getUsers().map { it.email }.toSet() }

        registry.delete("foo@bar.baz")
        expect(null) { UserRegistry(file, seed).findByEmail("foo@bar.baz") }
    }

    @Test fun `a box's empty registry seeds the admin with a random password`(@TempDir dir: Path) {
        val passwordFile = dir / "admin-password"
        val registry = UserRegistry(dir / "users.json", randomPasswordAdmin("boss@vaadin.com", passwordFile))
        val admin = registry.findByEmail("boss@vaadin.com")!!
        expect(true) { admin.isAdmin }
        expect(setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)) { passwordFile.getPosixFilePermissions() }
        val password = passwordFile.readText().trim()
        expect(40) { password.length }
        expect(true) { admin.passwordMatches(password) }
        expect(false) { admin.passwordMatches("admin") }

        // saved at once: a restart keeps the admin and its password, and seeds nothing
        val restarted = UserRegistry(dir / "users.json") { error("seeded twice") }
        expect(true) { restarted.findByEmail("boss@vaadin.com")!!.passwordMatches(password) }
        expect("$password\n") { passwordFile.readText() }
    }

    @Test fun `two seeds make two passwords`(@TempDir dir: Path) {
        UserRegistry(dir / "a.json", randomPasswordAdmin("boss@vaadin.com", dir / "a"))
        UserRegistry(dir / "b.json", randomPasswordAdmin("boss@vaadin.com", dir / "b"))
        expect(false) { (dir / "a").readText() == (dir / "b").readText() }
    }
}
