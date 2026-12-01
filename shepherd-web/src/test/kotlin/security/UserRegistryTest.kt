package com.github.mvysny.shepherd.web.security

import com.github.mvysny.shepherd.web.AbstractAppTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.div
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
        val file = dir / "webadmin-users.json"
        val registry = UserRegistry(file)
        expect(listOf("mavi@vaadin.com")) { registry.getUsers().map { it.email } } // the default admin

        registry.create(User("foo@bar.baz", "Foo", setOf(UserRoles.USER)))
        registry.update(User("foo@bar.baz", "Bar", setOf(UserRoles.USER, UserRoles.ADMIN)))
        val reloaded = UserRegistry(file).findByEmail("foo@bar.baz")!!
        expect("Bar") { reloaded.name }
        expect(true) { reloaded.isAdmin }
        expect(setOf("mavi@vaadin.com", "foo@bar.baz")) { UserRegistry(file).getUsers().map { it.email }.toSet() }

        registry.delete("foo@bar.baz")
        expect(null) { UserRegistry(file).findByEmail("foo@bar.baz") }
    }
}
