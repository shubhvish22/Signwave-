package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ConversationEntity::class, MessageEntity::class],
    version = 1,
    exportSchema = false
)
abstract class SignWaveDatabase : RoomDatabase() {
    abstract fun inboxDao(): InboxDao

    companion object {
        @Volatile
        private var INSTANCE: SignWaveDatabase? = null

        fun getInstance(context: Context): SignWaveDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SignWaveDatabase::class.java,
                    "signwave_inbox.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
