package suwayomi.tachidesk.server.user

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Job
import org.eclipse.jetty.websocket.api.Session
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import suwayomi.tachidesk.global.model.table.UserAccountTable
import suwayomi.tachidesk.graphql.server.subscriptions.ApolloSubscriptionSessionState
import suwayomi.tachidesk.graphql.server.subscriptions.SubscriptionOperationMessage
import suwayomi.tachidesk.test.GraphQLTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UserWebSocketsTest : GraphQLTest() {
    private fun openSession(): Session =
        mockk<Session>(relaxUnitFun = true).also { session ->
            every { session.isOpen } returns true
        }

    @Test
    fun deletingAccountClosesOnlyItsAuthenticatedSocketsAndRejectsLateRegistration() {
        val target = UserType.User(createTestUser("ws-target"), emptyList())
        val other = UserType.User(createTestUser("ws-other"), emptyList())
        val handshake = openSession()
        val payload = openSession()
        val disconnected = openSession()
        val survivor = openSession()
        val late = openSession()
        try {
            assertTrue(UserWebSockets.register(handshake, target))
            assertTrue(UserWebSockets.register(payload, UserType.Visitor))
            assertTrue(UserWebSockets.register(payload, target))
            assertTrue(UserWebSockets.register(disconnected, target))
            UserWebSockets.unregister(disconnected)
            assertTrue(UserWebSockets.register(survivor, other))

            graphql("mutation { deleteUser(input: { userId: ${target.id} }) { clientMutationId } }").assertNoErrors()

            verify(exactly = 1) { handshake.close(4401, any(), any()) }
            verify(exactly = 1) { payload.close(4401, any(), any()) }
            verify(exactly = 0) { survivor.close(any(), any(), any()) }
            verify(exactly = 0) { disconnected.close(any(), any(), any()) }
            assertFalse(UserWebSockets.register(late, target))
            verify(exactly = 1) { late.close(4401, any(), any()) }
        } finally {
            listOf(handshake, payload, disconnected, survivor, late).forEach(UserWebSockets::unregister)
            transaction { UserAccountTable.deleteWhere { id inList listOf(target.id, other.id) } }
        }
    }

    @Test
    fun disconnectOnlyCancelsSubscriptionsOnThatSocket() {
        val state = ApolloSubscriptionSessionState()
        val target = openSession()
        val other = openSession()
        val message = SubscriptionOperationMessage("subscribe", id = "1")
        val first = Job()
        val second = Job()
        try {
            state.saveOperation(target, message, first)
            assertFalse(state.doesOperationExist(other, message))
            state.saveOperation(other, message, second)
            state.releaseSession(target)
            assertTrue(first.isCancelled)
            assertTrue(second.isActive)
            assertTrue(state.doesOperationExist(other, message))
        } finally {
            state.releaseSession(target)
            state.releaseSession(other)
        }
    }
}
