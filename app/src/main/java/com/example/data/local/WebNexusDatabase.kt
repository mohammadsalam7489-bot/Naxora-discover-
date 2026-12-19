package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [WebsiteEntity::class],
    version = 3,
    exportSchema = false
)
abstract class WebNexusDatabase : RoomDatabase() {
    abstract fun dao(): WebNexusDao

    companion object {
        @Volatile
        private var INSTANCE: WebNexusDatabase? = null

        fun getInstance(context: Context): WebNexusDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WebNexusDatabase::class.java,
                    "webnexus.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
