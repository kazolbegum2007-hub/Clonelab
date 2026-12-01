package com.clonelab.app.data.profile

import android.content.Context
import java.util.UUID

/**
 * Stores one stable identity per virtual user. The profileId is not a
 * device identifier and is never sent to the engine or to a cloned app.
 * Its one real job is backup ownership: an app-data backup is stamped
 * with the profileId of the virtual user it belongs to, and a restore
 * only accepts a backup whose stamp matches the current profileId.
 * Choosing "Fresh profile next install" regenerates the profileId, so
 * an old backup can no longer be restored into the fresh profile.
 * Older installs stored an extra "test_token" value that nothing used;
 * it is no longer written or read.
 */
object VirtualProfileStore {
    private const val PREFS = "virtual_profile_store"

    data class Profile(
        val userId: Int,
        val profileId: String,
        val createdAt: Long
    )

    @Synchronized
    fun getOrCreate(context: Context, userId: Int): Profile {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "user_$userId"
        val profileId = prefs.getString("${key}_profile_id", null) ?: UUID.randomUUID().toString()
        val created = prefs.getLong("${key}_created_at", 0L).let { if (it == 0L) System.currentTimeMillis() else it }
        val saved = prefs.edit()
            .putString("${key}_profile_id", profileId)
            .putLong("${key}_created_at", created)
            .remove("${key}_test_token")
            .commit()
        check(saved) { "Unable to persist virtual profile metadata" }
        return Profile(userId, profileId, created)
    }

    @Synchronized
    fun createFresh(context: Context, userId: Int): Profile {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "user_$userId"
        val now = System.currentTimeMillis()
        val profile = Profile(userId, UUID.randomUUID().toString(), now)
        val saved = prefs.edit()
            .putString("${key}_profile_id", profile.profileId)
            .putLong("${key}_created_at", now)
            .remove("${key}_test_token")
            .commit()
        check(saved) { "Unable to persist fresh virtual profile metadata" }
        return profile
    }
}
