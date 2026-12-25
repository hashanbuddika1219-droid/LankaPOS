package com.lankapos.app

import android.app.Application
import com.lankapos.app.data.LankaPosRepository
import com.lankapos.app.data.cloud.CloudSyncEngine
import com.lankapos.app.data.cloud.ShopRegistryManager
import com.lankapos.app.data.local.AppPreferences
import com.lankapos.app.data.local.LankaPosDatabase

class LankaPosApp : Application() {
    lateinit var database: LankaPosDatabase
        private set
    lateinit var repository: LankaPosRepository
        private set
    lateinit var preferences: AppPreferences
        private set
    lateinit var syncEngine: CloudSyncEngine
        private set
    lateinit var registryManager: ShopRegistryManager
        private set

    override fun onCreate() {
        super.onCreate()
        database = LankaPosDatabase.get(this)
        repository = LankaPosRepository(database)
        preferences = AppPreferences(this)
        syncEngine = CloudSyncEngine(this, database, preferences)
        registryManager = ShopRegistryManager(this, preferences)
    }
}
