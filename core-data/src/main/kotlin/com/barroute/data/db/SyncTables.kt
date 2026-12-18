package com.barroute.data.db

import com.barroute.engine.model.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName="sync_meta",primaryKeys=["tableName","entityId"])
data class SyncMetaRow(val tableName:String,val entityId:String,val updatedAt:Long,val contentHash:String)
@Entity(tableName="sync_tombstones",primaryKeys=["tableName","entityId"])
data class SyncTombstoneRow(val tableName:String,val entityId:String,val deletedAt:Long,val originDeviceId:String)
@Entity(tableName="paired_devices")
data class PairedDeviceRow(@PrimaryKey val deviceId:String,val deviceName:String,val platform:String,val lastHost:String,val lastPort:Int,val encryptedSecret:String,
    @ColumnInfo(defaultValue="0") val autoSyncEnabled:Boolean=false,@ColumnInfo(defaultValue="0") val syncIncludeKeys:Boolean=false,
    @ColumnInfo(defaultValue="1") val syncIncludePrefs:Boolean=true,@ColumnInfo(defaultValue="0") val lastSyncAt:Long=0,val pairedAt:Long)

@Dao interface SyncDao{
    @Query("SELECT * FROM sync_meta") fun meta():List<SyncMetaRow>
    @Query("SELECT * FROM sync_tombstones") fun dead():List<SyncTombstoneRow>
    @Query("SELECT * FROM paired_devices") fun peers():List<PairedDeviceRow>
    @Query("SELECT * FROM paired_devices") fun observe():Flow<List<PairedDeviceRow>>
    @Query("DELETE FROM paired_devices WHERE deviceId=:id") suspend fun forget(id:String)
    @Query("UPDATE paired_devices SET lastSyncAt=:ts WHERE deviceId=:id") suspend fun synced(id:String,ts:Long)
    @Upsert suspend fun save(peer:PairedDeviceRow)
    @Upsert fun putMeta(rows:List<SyncMetaRow>)
    @Upsert fun putDead(rows:List<SyncTombstoneRow>)
    @Query("DELETE FROM sync_meta WHERE tableName=:t AND entityId=:id") fun unmark(t:String,id:String)
    @Query("DELETE FROM sync_tombstones WHERE tableName=:t AND entityId=:id") fun revive(t:String,id:String)
    @Query("DELETE FROM sync_tombstones WHERE deletedAt<:ts") fun expire(ts:Long)
    @Query("DELETE FROM sync_meta") fun clearMeta()
    @Query("DELETE FROM sync_tombstones") fun clearDead()
}
val MIGRATION_1_2=object:Migration(1,2){
    override fun migrate(db:SupportSQLiteDatabase){
        db.execSQL("CREATE TABLE IF NOT EXISTS sync_meta (tableName TEXT NOT NULL, entityId TEXT NOT NULL, updatedAt INTEGER NOT NULL, contentHash TEXT NOT NULL, PRIMARY KEY(tableName,entityId))")
        db.execSQL("CREATE TABLE IF NOT EXISTS sync_tombstones (tableName TEXT NOT NULL, entityId TEXT NOT NULL, deletedAt INTEGER NOT NULL, originDeviceId TEXT NOT NULL, PRIMARY KEY(tableName,entityId))")
        db.execSQL("CREATE TABLE IF NOT EXISTS paired_devices (deviceId TEXT NOT NULL PRIMARY KEY, deviceName TEXT NOT NULL, platform TEXT NOT NULL, lastHost TEXT NOT NULL, lastPort INTEGER NOT NULL, encryptedSecret TEXT NOT NULL, autoSyncEnabled INTEGER NOT NULL DEFAULT 0, syncIncludeKeys INTEGER NOT NULL DEFAULT 0, syncIncludePrefs INTEGER NOT NULL DEFAULT 1, lastSyncAt INTEGER NOT NULL DEFAULT 0, pairedAt INTEGER NOT NULL)")
    }
}
