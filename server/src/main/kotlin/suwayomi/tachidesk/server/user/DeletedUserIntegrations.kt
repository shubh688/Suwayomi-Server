package suwayomi.tachidesk.server.user

import android.content.SharedPreferences
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import suwayomi.tachidesk.global.impl.sync.SyncManager
import suwayomi.tachidesk.global.model.table.UserAccountTable
import suwayomi.tachidesk.manga.impl.sync.KoreaderSyncService
import suwayomi.tachidesk.manga.impl.track.tracker.TrackerManager
import suwayomi.tachidesk.manga.impl.track.tracker.TrackerPreferences

/** Release local integration state after the user's account has been deleted. */
internal suspend fun clearDeletedUserIntegrations(userId: Int) {
    SyncManager.removeUser(userId)
    KoreaderSyncService.removeUser(userId)
    TrackerManager.services.forEach { it.clearUserCache(userId) }
    TrackerPreferences.removeUser(userId)
}

/** A late login or token refresh must not restore credentials after deletion. */
internal fun SharedPreferences.Editor.applyForExistingUser(userId: Int) {
    transaction {
        val account =
            UserAccountTable
                .select(UserAccountTable.id)
                .where { UserAccountTable.id eq userId }
                .forUpdate()
                .singleOrNull()
        if (account != null) this@applyForExistingUser.apply()
    }
}
