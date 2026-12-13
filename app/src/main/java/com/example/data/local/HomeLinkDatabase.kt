package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.model.DiagnosticRunEntity
import com.example.data.model.SteamHostEntity

@Database(
    entities = [SteamHostEntity::class, DiagnosticRunEntity::class],
    version = 1,
    exportSchema = false
)
abstract class HomeLinkDatabase : RoomDatabase() {
    abstract fun homeLinkDao(): HomeLinkDao

    companion object {
        @Volatile
        private var INSTANCE: HomeLinkDatabase? = null

        fun getInstance(context: Context): HomeLinkDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    HomeLinkDatabase::class.java,
                    "homelink_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
