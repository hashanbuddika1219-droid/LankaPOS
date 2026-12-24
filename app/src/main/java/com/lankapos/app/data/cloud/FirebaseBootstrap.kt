package com.lankapos.app.data.cloud

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

/**
 * Safely checks whether Firebase is configured (i.e., google-services.json was bundled).
 * When absent, LankaPOS operates 100% seamlessly in instant offline Room SQLite mode
 * with zero crashes and zero startup delays.
 */
object FirebaseBootstrap {
    const val FIRESTORE_DATABASE_ID = "lankapos-db"

    fun isConfigured(context: Context): Boolean {
        return try {
            FirebaseApp.getApps(context).isNotEmpty() || FirebaseApp.initializeApp(context) != null
        } catch (_: Exception) {
            false
        }
    }

    fun authOrNull(context: Context): FirebaseAuth? =
        if (isConfigured(context)) runCatching { FirebaseAuth.getInstance() }.getOrNull() else null

    fun firestoreOrNull(context: Context): FirebaseFirestore? =
        if (isConfigured(context)) runCatching {
            FirebaseFirestore.getInstance(FirebaseApp.getInstance(), FIRESTORE_DATABASE_ID)
        }.getOrNull() else null
}
