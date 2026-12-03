package com.github.mvysny.shepherd.web.security

import com.github.mvysny.shepherd.web.backend.JsonUtils
import com.github.mvysny.shepherd.web.Services
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.writeText

/**
 * Manages list of users. The list of users is persisted as a JSON file, `/var/opt/shepherd/admin/users.json` on the box
 * ([com.github.mvysny.shepherd.web.backend.StateFolder.users]).
 *
 * An empty registry is never left empty: [seedAdmin] makes its first user, an `ADMIN`, which is saved at
 * once. On the box that is [randomPasswordAdmin]:
 *
 * ```
 * UserRegistry(state.users, randomPasswordAdmin(config.adminEmail, state.adminPassword))
 * ```
 */
class UserRegistry(val configFile: Path, private val seedAdmin: () -> User) {
    companion object {
        @JvmStatic
        private val log = LoggerFactory.getLogger(UserRegistry::class.java)
        fun get() = Services.get().userRegistry
    }

    private fun init() {
        if (configFile.exists()) {
            users.addAll(JsonUtils.fromFile<Users>(configFile).users)
        }
        if (users.isEmpty()) {
            users.add(seedAdmin())
            save()
        }
    }

    fun deleteAll() {
        configFile.deleteIfExists()
        users.clear()
        init()
    }

    private fun save() {
        JsonUtils.saveToFile(Users(users.toList()), configFile, false)
    }

    private val users = CopyOnWriteArraySet<User>()

    init {
        init()
    }

    /**
     * Returns a deep copy of all users. Changes to the user objects will not be reflected to the actual internal user list.
     */
    fun getUsers(): List<User> = users.map { it.copy() }

    fun findByEmail(email: String): User? = users.find { it.email == email }

    /**
     * Deletes user with given [email] from the registry.
     */
    fun delete(email: String) {
        if (users.removeIf { it.email == email }) {
            save()
        }
    }

    fun update(user: User) {
        users.removeIf { it.email == user.email }
        users.add(user.copy())
        save()
    }

    fun create(user: User) {
        require(findByEmail(user.email) == null) { "User ${user.email} already exists." }
        users.add(user.copy())
        save()
    }
}

/**
 * Seeds an empty [UserRegistry] on a box: [email] becomes the `ADMIN`, with a random password written
 * to [passwordFile], mode 0600, for `sudo cat` (D_admin_login in design/decisions.md). The log names
 * the file, never the password.
 */
fun randomPasswordAdmin(email: String, passwordFile: Path): () -> User = {
    val bytes = ByteArray(30).also { SecureRandom().nextBytes(it) }
    val password = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    // Created 0600 and renamed into place, so the password is never readable by others, nor half-written.
    val tmp = Files.createTempFile(passwordFile.parent, ".admin-password", "",
        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
    tmp.writeText("$password\n")
    Files.move(tmp, passwordFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    LoggerFactory.getLogger(UserRegistry::class.java)
        .warn("No users: created the admin $email, with the password in $passwordFile")
    User(email, "Admin", setOf(UserRoles.USER, UserRoles.ADMIN)).apply { setPassword(password) }
}