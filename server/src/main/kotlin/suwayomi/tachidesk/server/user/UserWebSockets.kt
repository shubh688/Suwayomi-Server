package suwayomi.tachidesk.server.user

import com.auth0.jwt.exceptions.JWTVerificationException
import io.github.oshai.kotlinlogging.KotlinLogging
import org.eclipse.jetty.websocket.api.Callback
import org.eclipse.jetty.websocket.api.Session

internal object UserWebSockets {
    private val logger = KotlinLogging.logger {}
    private val owners = mutableMapOf<Session, Int>()

    fun register(
        session: Session,
        user: UserType,
    ): Boolean {
        if (user == UserType.Visitor) return true
        val userId = user.requireUser()
        if (userId == 1) return true

        synchronized(owners) {
            if (!session.isOpen) return false
            // The account may have been deleted since this connection's token was authenticated.
            try {
                SessionVersion.current(userId)
                owners[session] = userId
                return true
            } catch (_: JWTVerificationException) {
                // Close outside the lock so a disconnect callback can unregister the socket.
            }
        }
        close(session)
        return false
    }

    fun unregister(session: Session) {
        synchronized(owners) { owners.remove(session) }
    }

    fun closeForUser(userId: Int) {
        val sessions =
            synchronized(owners) {
                val owned = owners.filterValues { it == userId }.keys
                owners.keys.removeAll(owned)
                owned
            }
        sessions.forEach(::close)
    }

    private fun close(session: Session) {
        try {
            session.close(4401, "Account deleted", Callback.NOOP)
        } catch (e: Exception) {
            logger.warn(e) { "Failed to close a deleted user's WebSocket" }
            runCatching { session.disconnect() }
        }
    }
}
