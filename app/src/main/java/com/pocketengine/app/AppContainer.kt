package com.pocketengine.app

import android.content.Context
import com.pocketengine.app.data.AndroidSqlDatabase
import com.pocketengine.core.Engine
import com.pocketengine.core.db.AuditLog

/**
 * Manual dependency injection root. One instance per process.
 */
class AppContainer(context: Context) {

    val database: AndroidSqlDatabase = AndroidSqlDatabase(context.applicationContext)

    val engine: Engine by lazy { Engine(database) }

    val audit: AuditLog by lazy { AuditLog(database) }

    companion object {
        @Volatile
        private var instance: AppContainer? = null

        fun init(context: Context): AppContainer {
            return instance ?: synchronized(this) {
                instance ?: AppContainer(context).also { instance = it }
            }
        }

        fun require(): AppContainer = instance
            ?: error("AppContainer chưa được khởi tạo")
    }
}
