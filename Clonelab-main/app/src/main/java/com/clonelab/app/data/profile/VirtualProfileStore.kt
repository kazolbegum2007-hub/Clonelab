package com.clonelab.app.data.profile

import android.content.Context
import java.util.UUID

/**
 * Stores CloneLab-owned profile metadata. These values are app-level test identifiers;
 * they do not alter Android hardware identifiers or biometric hardware.
 */
object VirtualProfileStore {
    private const val PREFS = "virtual_profile_store"

    data class Profile(
        val userId: Int,
        val profileId: String,
        val testToken: String,
        val createdAt: Long
    )

    @Synchronized
    fun getOrCreate(context: Context, userId: Int): Profile {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "user_$userId"
        val profileId = prefs.getString("${key}_profile_id", null) ?: UUID.randomUUID().toString()
        val token = prefs.getString("${key}_test_token", null) ?: UUID.randomUUID().toString()
        val created = prefs.getLong("${key}_created_at", 0L).let { if (it == 0L) System.currentTimeMillis() else it }
        val saved = prefs.edit()
            .putString("${key}_profile_id", profileId)
            .putString("${key}_test_token", token)
            .putLong("${key}_created_at", created)
            .commit()
        check(saved) { "Unable to persist virtual profile metadata" }
        return Profile(userId, profileId, token, created)
    }

    @Synchronized
    fun createFresh(context: Context, userId: Int): Profile {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "user_$userId"
        val now = System.currentTimeMillis()
        val profile = Profile(userId, UUID.randomUUID().toString(), UUID.randomUUID().toString(), now)
        val saved = prefs.edit()
            .putString("${key}_profile_id", profile.profileId)
            .putString("${key}_test_token", profile.testToken)
            .putLong("${key}_created_at", now)
            .commit()
        check(saved) { "Unable to persist fresh virtual profile metadata" }
        return profile
    }
}
