/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package suwayomi.tachidesk.graphql.server.subscriptions

import graphql.GraphQLContext
import io.javalin.websocket.WsContext
import kotlinx.coroutines.Job
import org.eclipse.jetty.websocket.api.Session
import org.eclipse.jetty.websocket.core.CloseStatus
import suwayomi.tachidesk.graphql.server.toGraphQLContext
import java.util.concurrent.ConcurrentHashMap

internal class ApolloSubscriptionSessionState {
    // Operation IDs are unique within a connection in graphql-transport-ws.
    private val activeOperations = mutableMapOf<Session, MutableMap<String, Job>>()

    private val cachedGraphQLContext = ConcurrentHashMap<Session, GraphQLContext>()

    /**
     * Save the context created from the factory and possibly updated in the onConnect hook.
     * This allows us to include some initial state to be used when handling all the messages.
     * This will be removed in [releaseSession].
     */
    @Synchronized
    fun saveContext(
        context: WsContext,
        graphQLContext: GraphQLContext,
    ) {
        if (context.session.isOpen) cachedGraphQLContext[context.session] = graphQLContext
    }

    /**
     * Return the graphQL context for this session.
     */
    fun getGraphQLContext(context: WsContext): GraphQLContext =
        cachedGraphQLContext[context.session] ?: emptyMap<Any, Any>().toGraphQLContext()

    /**
     * Save the operation that is sending data to the client.
     * This will override values without cancelling the subscription so it is the responsibility of the consumer to cancel.
     * These messages will be stopped on [completeOperation].
     */
    @Synchronized
    fun saveOperation(
        session: Session,
        operationMessage: SubscriptionOperationMessage,
        subscription: Job,
    ) {
        val id = operationMessage.id ?: return
        if (session.isOpen) {
            activeOperations.getOrPut(session) { mutableMapOf() }[id] = subscription
        } else {
            subscription.cancel()
        }
    }

    fun completeOperation(
        session: Session,
        operationMessage: SubscriptionOperationMessage,
    ) {
        val operation = synchronized(this) { activeOperations[session]?.remove(operationMessage.id) }
        operation?.cancel()
    }

    /**
     * Terminate the session, cancelling the keep alive messages and all operations active for this session.
     */
    fun terminateSession(
        context: WsContext,
        code: CloseStatus,
    ) {
        releaseSession(context.session)
        context.closeSession(code)
    }

    fun releaseSession(session: Session) {
        val operations =
            synchronized(this) {
                cachedGraphQLContext.remove(session)
                activeOperations.remove(session)
            }
        operations?.values?.forEach { it.cancel() }
    }

    @Synchronized
    fun doesOperationExist(
        session: Session,
        operationMessage: SubscriptionOperationMessage,
    ): Boolean = activeOperations[session]?.containsKey(operationMessage.id) == true
}
