package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ConversationEntity::class, MessageEntity::class],
    version = 3,
    exportSchema = false
)
abstract class SignWaveDatabase : RoomDatabase() {
    abstract fun inboxDao(): InboxDao

    fun runIncrementalVacuum() {
        runCatching {
            openHelper.writableDatabase.query("PRAGMA incremental_vacuum(32)").close()
        }
    }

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
                    .addCallback(
                        object : Callback() {
                            override fun onOpen(db: SupportSQLiteDatabase) {
                                super.onOpen(db)
                                runCatching {
                                    db.query("PRAGMA auto_vacuum = INCREMENTAL").close()
                                }
                            }
                        }
                    )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
