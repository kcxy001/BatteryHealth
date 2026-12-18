package com.abanana.abattery.data.db

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID

/** Instrumentation executes with the target UID; isolate paths/names within its writable directory. */
class IsolatedTestContext : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
    private val identity=UUID.randomUUID().toString()
    private val root=File(baseContext.filesDir,"feature-tests/$identity").apply {check(mkdirs())}
    private val preferences=mutableSetOf<String>()
    override fun getApplicationContext():Context=this
    override fun getFilesDir():File=directory("files")
    override fun getCacheDir():File=directory("cache")
    override fun getNoBackupFilesDir():File=directory("no-backup")
    override fun getDataDir():File=root
    override fun getDatabasePath(name:String):File {
        require(name.isNotEmpty() && '/' !in name && '\\' !in name && name!="." && name!="..")
        return File(directory("databases"),name)
    }
    override fun openOrCreateDatabase(name:String,mode:Int,factory:SQLiteDatabase.CursorFactory?):SQLiteDatabase =
        SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name),factory)
    override fun openOrCreateDatabase(name:String,mode:Int,factory:SQLiteDatabase.CursorFactory?,errorHandler:DatabaseErrorHandler?):SQLiteDatabase =
        SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).path,factory,errorHandler)
    override fun deleteDatabase(name:String):Boolean=SQLiteDatabase.deleteDatabase(getDatabasePath(name))
    override fun databaseList():Array<String> = directory("databases").list()?.map {it}.orEmpty().toTypedArray()
    override fun getSharedPreferences(name:String,mode:Int):SharedPreferences {
        val isolated="feature-test-$identity-$name"
        synchronized(preferences) {preferences+=isolated}
        return baseContext.getSharedPreferences(isolated,mode)
    }
    fun cleanUp() {
        synchronized(preferences) {for(name in preferences) baseContext.deleteSharedPreferences(name);preferences.clear()}
        root.deleteRecursively()
    }
    private fun directory(name:String):File=File(root,name).apply {check(isDirectory || mkdirs())}
}
