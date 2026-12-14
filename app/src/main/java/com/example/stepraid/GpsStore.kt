package com.example.stepraid

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class GpsStore(ctx: Context) : SQLiteOpenHelper(ctx, "gps.db", null, 1) {
    data class Waypoint(val id: Long, val name: String, val point: GpsPoint) {
        override fun toString() = name
    }
    data class Walk(val id: Long, val name: String, val count: Int) {
        override fun toString() = "$name ($count samples; may be partial)"
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE waypoint(id INTEGER PRIMARY KEY, name TEXT NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL)")
        db.execSQL("CREATE TABLE walk(id INTEGER PRIMARY KEY, name TEXT NOT NULL)")
        db.execSQL("CREATE TABLE sample(walk_id INTEGER NOT NULL, ms INTEGER NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, PRIMARY KEY(walk_id, ms))")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
        error("Unsupported GPS database upgrade")

    fun addWaypoint(name: String, point: GpsPoint): Long {
        require(name.isNotBlank()) { "Name is required" }
        return writableDatabase.insertOrThrow("waypoint", null, ContentValues().apply {
            put("name", name.trim()); put("lat", point.lat); put("lon", point.lon)
        })
    }

    fun waypoints(): List<Waypoint> = readableDatabase.rawQuery("SELECT id,name,lat,lon FROM waypoint ORDER BY id", null).use {
        buildList { while (it.moveToNext()) add(Waypoint(it.getLong(0), it.getString(1), GpsPoint(it.getDouble(2), it.getDouble(3)))) }
    }

    fun startWalk(name: String): Long {
        require(name.isNotBlank()) { "Name is required" }
        return writableDatabase.insertOrThrow("walk", null, ContentValues().apply { put("name", name.trim()) })
    }

    fun addSample(walkId: Long, sample: GpsSample) {
        writableDatabase.insertOrThrow("sample", null, ContentValues().apply {
            put("walk_id", walkId); put("ms", sample.ms); put("lat", sample.point.lat); put("lon", sample.point.lon)
        })
    }

    fun walks(): List<Walk> = readableDatabase.rawQuery(
        "SELECT walk.id,walk.name,COUNT(sample.ms) FROM walk LEFT JOIN sample ON walk.id=sample.walk_id GROUP BY walk.id ORDER BY walk.id", null
    ).use {
        buildList { while (it.moveToNext()) add(Walk(it.getLong(0), it.getString(1), it.getInt(2))) }
    }

    fun route(id: Long): GpsRoute = readableDatabase.rawQuery(
        "SELECT lat,lon,ms FROM sample WHERE walk_id=? ORDER BY ms", arrayOf(id.toString())
    ).use {
        GpsRoute(buildList { while (it.moveToNext()) add(GpsSample(GpsPoint(it.getDouble(0), it.getDouble(1)), it.getLong(2))) })
    }
}
